/** The owner's list of registered players and the phone each session reports (src/users.ts). */
import assert from "node:assert/strict";
import { test } from "node:test";
import { DatabaseSync } from "node:sqlite";
import { fileURLToPath } from "node:url";
import { build } from "esbuild";

async function load(name) {
  const source = (await build({
    entryPoints: [fileURLToPath(new URL(`../src/${name}.ts`, import.meta.url))], bundle: true, write: false, format: "esm",
    external: ["node:*", "cloudflare:*"],
  })).outputFiles[0].text;
  return import(`data:text/javascript;base64,${Buffer.from(source).toString("base64")}`);
}
const { appPlatform, browserDevice, parseDevice, ensureDeviceColumns, saveDevice, usersPage, USERS_PAGE, USERS_COUNT_MAX } = await load("users");
const { INSTALLS_SCHEMA, INSTALL_TTL_MS, saveInstall } = await load("installs");
const { handleTesters } = await load("testers");
const { cleanUpAccounts, handleAccounts } = await load("accounts");

const DAY = 86_400_000;
const NOW = Date.parse("2026-12-24T12:00:00Z");

function d1(raw) {
  return {
    prepare(sql) {
      const query = (...args) => ({
        first: async () => raw.prepare(sql).get(...args) ?? null,
        all: async () => ({ results: raw.prepare(sql).all(...args) }),
        run: async () => raw.prepare(sql).run(...args),
      });
      return { ...query(), bind: query };
    },
    batch: (statements) => Promise.all(statements.map((s) => s.run())),
  };
}

const TABLES = `CREATE TABLE users (id TEXT PRIMARY KEY, name TEXT, provider TEXT, created_at INTEGER, avatar TEXT DEFAULT '', picture TEXT);
  CREATE TABLE sessions (token_hash TEXT PRIMARY KEY, user_id TEXT, created_at INTEGER, last_used INTEGER);
  CREATE INDEX sessions_user ON sessions (user_id);
  CREATE INDEX users_created ON users (created_at);
  CREATE TABLE push_tokens (token TEXT, user_id TEXT);
  CREATE INDEX push_tokens_user ON push_tokens (user_id);
  CREATE TABLE plus (user_id TEXT PRIMARY KEY, status TEXT, period_end INTEGER, test INTEGER);
  CREATE TABLE plus_trials (id TEXT PRIMARY KEY, user_id TEXT, started_at INTEGER, ends_at INTEGER);
  CREATE TABLE progress (user_id TEXT PRIMARY KEY, snapshot TEXT, updated_at INTEGER);`;

async function database() {
  const raw = new DatabaseSync(":memory:");
  raw.exec(TABLES);
  INSTALLS_SCHEMA.forEach((sql) => raw.exec(sql));
  const db = d1(raw);
  await ensureDeviceColumns(db);
  await ensureDeviceColumns(db); // Safe to run again.
  return { raw, db };
}

test("the device header is read strictly", () => {
  assert.deepEqual(parseDevice("ios;iPhone18,3;27.2.1;1.0.22"), { platform: "ios", model: "iPhone 17", os: "27.2.1", app: "1.0.22" });
  assert.deepEqual(parseDevice("android;Google Pixel 9a;16;1.0.22-debug"), { platform: "android", model: "Google Pixel 9a", os: "16", app: "1.0.22-debug" });
  assert.equal(parseDevice("android;Xiaomi 25053PC47G;16;1.0.25").model, "Poco F7");
  assert.equal(parseDevice("android;OnePlus8Pro;11;1.0.26").model, "OnePlus 8 Pro");
  assert.equal(parseDevice("android;Unknown ZX-1;16;1.0.25").model, "Unknown ZX-1");
  assert.equal(parseDevice("ios;iPhone99,1;30.0;2.0").model, "iPhone99,1");
  for (const model of ["Google sdk_gphone64_arm64", "Google sdk_gphone16k_arm64", "Google sdk_gtablet_arm64", "Google Android SDK built for x86"]) {
    assert.equal(parseDevice(`android;${model};16;1.0.24`).model, "Android Emulator", model);
  }
  assert.equal(parseDevice("ios;iPhone18,5 Simulator;27.2;1.0.24").model, "iPhone Simulator");
  assert.equal(parseDevice("ios;iPad16,3 Simulator;27.2;1.0.24").model, "iPad Simulator");
  for (const bad of [null, "", "ios", "web;Mac;1;1", "ios;;27;1", "ios;a;b;c", "ios;a;27;1;x", "android;" + "x".repeat(300) + ";16;1"]) {
    assert.equal(parseDevice(bad), null, String(bad));
  }
});

test("search, filters and the newest phone", async () => {
  const { raw, db } = await database();
  const user = raw.prepare("INSERT INTO users (id,name,provider,created_at) VALUES (?,?,?,?)");
  user.run("a", "Ayu", "google", NOW - 3 * DAY);
  user.run("b", "Budi 100%", "google", NOW - 2 * DAY);
  user.run("c", "Citra", "apple", NOW - 90 * DAY);
  user.run("d", "Dewi", "google", NOW - 80 * DAY);
  const session = raw.prepare("INSERT INTO sessions (token_hash,user_id,created_at,last_used) VALUES (?,?,?,?)");
  session.run("a1", "a", NOW - 3 * DAY, NOW - 2 * DAY);
  session.run("a2", "a", NOW - 3 * DAY, NOW);
  session.run("b1", "b", NOW - 2 * DAY, null);
  session.run("c1", "c", NOW - 90 * DAY, NOW - 40 * DAY);
  await saveDevice(db, "a1", parseDevice("ios;iPhone18,3;27.1;1.0.22"));
  await saveDevice(db, "a2", parseDevice("android;Google Pixel 9a;16;1.0.22"));
  raw.exec("INSERT INTO push_tokens VALUES ('t','c')");
  raw.prepare("INSERT INTO plus VALUES (?,?,?,?)").run("b", "active", NOW + DAY, 0);
  raw.prepare("INSERT INTO plus VALUES (?,?,?,?)").run("c", "active", NOW - DAY, 0);
  raw.prepare("INSERT INTO plus VALUES (?,?,?,?)").run("d", "active", NOW + DAY, 1);

  const names = async (input) => (await usersPage(db, input, NOW)).users.map((u) => u.name);
  const all = await usersPage(db, {}, NOW);
  assert.deepEqual([all.total, all.more, all.next], [4, false, null]);
  assert.deepEqual(all.users[1], {
    name: "Ayu", provider: "google", created: NOW - 3 * DAY, active: NOW,
    platform: "android", model: "Google Pixel 9a", os: "16", app: "1.0.22", avatar: "1-8-0", online: false, playing: false, plus: false, plusTest: false, games: {},
  });
  assert.deepEqual(await names({}), ["Budi 100%", "Ayu", "Dewi", "Citra"]);
  assert.deepEqual(await names({ q: "AY" }), ["Ayu"]);
  assert.deepEqual(await names({ q: "pixel" }), ["Ayu"]);
  assert.deepEqual(await names({ q: "%" }), ["Budi 100%"]);
  assert.deepEqual(await names({ q: "_" }), []);
  assert.deepEqual(await names({ platform: "ios" }), ["Citra"]);
  assert.deepEqual(await names({ platform: "android" }), ["Ayu"]);
  assert.deepEqual(await names({ platform: "unknown" }), ["Budi 100%", "Dewi"]);
  assert.deepEqual(await names({ provider: "apple" }), ["Citra"]);
  assert.deepEqual(await names({ activity: "7" }), ["Budi 100%", "Ayu"]);
  assert.deepEqual(await names({ activity: "idle" }), ["Dewi", "Citra"]);
  assert.deepEqual(await names({ plus: true }), ["Budi 100%"]); // Not Dewi, whose Plus is a store test.
  assert.deepEqual(all.users.map((u) => [u.plus, u.plusTest]), [[true, false], [false, false], [false, true], [false, false]]);
  assert.deepEqual(await names({ provider: "google", activity: "7", q: "a" }), ["Ayu"]);
  assert.deepEqual(await names({ sort: "joined_asc" }), ["Citra", "Dewi", "Ayu", "Budi 100%"]);
  assert.deepEqual(await names({ sort: "active" }), ["Ayu", "Budi 100%", "Citra", "Dewi"]);
  assert.deepEqual(await names({ sort: "active_asc" }), ["Dewi", "Citra", "Budi 100%", "Ayu"]);
  assert.deepEqual(await names({ sort: "name" }), ["Ayu", "Budi 100%", "Citra", "Dewi"]);
  assert.deepEqual(await names({ sort: "name_desc", provider: "google" }), ["Dewi", "Budi 100%", "Ayu"]);
  for (const bad of [{ sort: "id" }, { sort: "constructor" }, { sort: "active", cursor: "x.a" }, { platform: "desktop" }, { provider: "x" }, { activity: "9" }, { cursor: "1' OR 1" }]) {
    assert.equal(await usersPage(db, bad, NOW), null);
  }
});

test("pages neither repeat nor skip, and stay quick with 20,000 players", async () => {
  const { raw, db } = await database();
  raw.exec("BEGIN");
  const user = raw.prepare("INSERT INTO users (id,name,provider,created_at) VALUES (?,?,?,?)");
  const session = raw.prepare("INSERT INTO sessions (token_hash,user_id,created_at,last_used,platform,model) VALUES (?,?,?,?,?,?)");
  for (let i = 0; i < 20_000; i++) {
    // Many share a millisecond, so the id has to break ties.
    user.run(`u${i}`, `Player ${i}`, "google", NOW - Math.floor(i / 7) * 1000);
    session.run(`s${i}`, `u${i}`, NOW, null, i % 2 ? "ios" : "android", i % 2 ? "iPhone 17" : "Pixel 9a");
  }
  raw.exec("COMMIT");
  const seen = new Set();
  let cursor;
  for (let i = 0; i < 10; i++) {
    const page = await usersPage(db, { cursor }, NOW);
    assert.equal(page.users.length, USERS_PAGE);
    assert.equal("total" in page, i === 0);
    if (!i) assert.deepEqual([page.total, page.more], [USERS_COUNT_MAX, true]);
    page.users.forEach((u) => seen.add(u.name));
    cursor = page.next;
    user.run(`new${i}`, `New ${i}`, "google", NOW + i); // Someone signs up in between.
  }
  assert.equal(seen.size, 10 * USERS_PAGE);
  const started = performance.now();
  assert.equal((await usersPage(db, { q: "Player 19999" }, NOW)).users.length, 1);
  await usersPage(db, { platform: "ios", activity: "7" }, NOW);
  assert.ok(performance.now() - started < 2000);
  const plan = raw.prepare("EXPLAIN QUERY PLAN SELECT id FROM users u WHERE (u.created_at, u.id) < (1, 'a') ORDER BY u.created_at DESC, u.id DESC LIMIT 51").all();
  assert.match(plan.map((r) => r.detail).join(), /users_created/);
});

test("every sort pages through everyone once, in order", async () => {
  const { raw, db } = await database();
  for (let i = 0; i < 173; i++) {
    // Shared names in mixed case, a dot and a leading space, shared times, and some signed out.
    raw.prepare("INSERT INTO users (id,name,provider,created_at) VALUES (?,?,?,?)").run(`u${i}`, [" a.b", "Ayu", "ayu", "BUDI", "citra"][i % 5], "google", NOW - (i % 9) * DAY);
    if (i % 4) raw.prepare("INSERT INTO sessions (token_hash,user_id,created_at) VALUES (?,?,?)").run(`s${i}`, `u${i}`, NOW - (i % 6) * DAY);
  }
  for (const [sort, value] of [["joined", (u) => u.created], ["active", (u) => u.active ?? 0], ["name", (u) => u.name.toLowerCase()]]) {
    for (const down of [false, true]) {
      const name = sort === "name" ? (down ? "name_desc" : "name") : down ? sort : `${sort}_asc`;
      const all = [];
      let cursor;
      do {
        const page = await usersPage(db, { sort: name, cursor }, NOW);
        all.push(...page.users);
        cursor = page.next;
      } while (cursor);
      assert.equal(all.length, 173, name);
      const values = all.map(value);
      const sorted = [...values].sort((a, b) => (a < b ? -1 : a > b ? 1 : 0));
      assert.deepEqual(values, down ? sorted.reverse() : sorted, name);
    }
  }
});

test("online and playing come from the inbox, asked only for recent players", async () => {
  const { raw, db } = await database();
  for (const [id, days] of [["now", 0], ["today", 0.5], ["old", 3], ["out", null]]) {
    raw.prepare("INSERT INTO users (id,name,provider,created_at) VALUES (?,?,?,?)").run(id, id, "google", NOW - 9 * DAY);
    if (days !== null) raw.prepare("INSERT INTO sessions (token_hash,user_id,created_at) VALUES (?,?,?)").run(id, id, NOW - days * DAY);
  }
  const asked = [];
  const page = await usersPage(db, { sort: "name" }, NOW, async (id) => (asked.push(id), { online: id === "now", playing: id === "now" }));
  assert.deepEqual(page.users.map((u) => [u.name, u.online, u.playing]), [["now", true, true], ["old", false, false], ["out", false, false], ["today", false, false]]);
  assert.deepEqual(asked.sort(), ["now", "today"]);

  const { Inbox } = await load("inbox");
  globalThis.WebSocket ??= { OPEN: 1 };
  const socket = (readyState) => {
    let kept = null;
    return { readyState, serializeAttachment: (value) => (kept = structuredClone(value)), deserializeAttachment: () => kept };
  };
  const inbox = (...sockets) => new Inbox({ getWebSockets: () => sockets });
  const presence = async (...sockets) => (await inbox(...sockets).fetch(new Request("https://internal/online"))).json();
  assert.deepEqual(await presence(), { online: false, playing: false });
  assert.deepEqual(await presence(socket(3)), { online: false, playing: false });
  assert.deepEqual(await presence(socket(3), socket(1)), { online: true, playing: false });

  const say = (ws, value) => inbox(ws).webSocketMessage(ws, JSON.stringify(value));
  const phone = socket(1);
  await say(phone, { type: "status", playing: true });
  assert.deepEqual(await presence(socket(1), phone), { online: true, playing: true });
  await say(phone, { type: "status", playing: "no" });
  assert.equal((await presence(phone)).playing, true);
  await say(phone, { type: "status", playing: false });
  assert.deepEqual(await presence(phone), { online: true, playing: false });
  const closed = socket(3);
  await say(closed, { type: "status", playing: true });
  assert.deepEqual(await presence(closed), { online: false, playing: false });
});

test("only the owner reads the list", async () => {
  const raw = new DatabaseSync(":memory:");
  raw.exec(TABLES);
  raw.exec("ALTER TABLE users ADD COLUMN extra TEXT");
  const env = { DB: d1(raw) };
  const post = async (token, body = "{}") => {
    const url = new URL("https://example.org/v1/testers/users");
    return handleTesters(new Request(url, { method: "POST", body, headers: token ? { authorization: `Bearer ${token}` } : {} }), env, url);
  };
  assert.equal((await post()).status, 401);
  raw.exec(`INSERT INTO uji_people (id,name,contact,points,created_at,role) VALUES ('P','P','p@example.org',0,datetime('now'),'admin')`);
  const session = raw.prepare("INSERT INTO uji_sessions (token,person_id,created_at) VALUES (?,?,datetime('now'))");
  session.run("A".repeat(32), "P");
  session.run("B".repeat(32), "owner");
  assert.equal((await post("A".repeat(32))).status, 403);
  assert.equal((await post("B".repeat(32), "nope")).status, 400);
  const answer = await post("B".repeat(32));
  assert.equal(answer.status, 200);
  assert.deepEqual(await answer.json(), { users: [], next: null, total: 0, more: false });
});

// The accounts module creates its tables once, so these tests share a database.
const raw = new DatabaseSync(":memory:");
const env = { DB: d1(raw) };
test("GET /v1/me saves the phone with the session, and works without the header", async () => {
  const url = new URL("https://example.org/v1/me");
  const token = "T".repeat(43);
  const me = (headers = {}) => handleAccounts(new Request(url, { headers: { Authorization: `Bearer ${token}`, ...headers } }), env, url);
  assert.equal((await me({ "X-Krida-Device": "ios;iPhone18,3;27.2;1.0.22" })).status, 401);
  raw.prepare("INSERT INTO users (id,provider,sub,name,created_at) VALUES ('u','google','s','Ayu',?)").run(NOW);
  const hash = Buffer.from(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(token)));
  for (const form of [hash.toString("hex"), hash.toString("base64url"), hash.toString("base64")]) {
    raw.prepare("INSERT OR IGNORE INTO sessions (token_hash,user_id,created_at,last_used) VALUES (?,'u',?,?)").run(form, Date.now(), Date.now());
  }
  const phone = () => raw.prepare("SELECT model, os FROM sessions WHERE platform IS NOT NULL").all().map((r) => ({ ...r }));
  assert.equal((await me()).status, 200);
  assert.deepEqual(phone(), []);
  assert.equal((await me({ "X-Krida-Device": "ios;iPhone18,3;27.2;1.0.22" })).status, 200);
  assert.deepEqual(phone(), [{ model: "iPhone 17", os: "27.2" }]);
  assert.equal((await me()).status, 200); // An older app does not erase it.
  assert.deepEqual(phone(), [{ model: "iPhone 17", os: "27.2" }]);
});

test("the browser game names its browser, the account pages don't", async () => {
  const token = "W".repeat(43);
  const agent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36";
  raw.prepare("INSERT INTO users (id,provider,sub,name,created_at) VALUES ('w','google','sw','Wulan',?)").run(NOW);
  const hash = Buffer.from(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(token)));
  for (const form of [hash.toString("hex"), hash.toString("base64url"), hash.toString("base64")]) {
    raw.prepare("INSERT OR IGNORE INTO sessions (token_hash,user_id,created_at,last_used) VALUES (?,'w',?,?)").run(form, Date.now(), Date.now());
  }
  const me = async (query) => (await handleAccounts(new Request(`https://example.org/v1/me${query}`, {
    headers: { Authorization: `Bearer ${token}`, "User-Agent": agent },
  }), env, new URL(`https://example.org/v1/me${query}`))).status;
  const listed = async (filter) => (await usersPage(env.DB, filter, NOW)).users.filter((u) => u.name === "Wulan").map((u) => [u.platform, u.model, u.os]);
  assert.equal(await me(""), 200);
  assert.deepEqual(await listed({}), [[null, null, null]]);
  assert.equal(await me("?from=play"), 200);
  assert.deepEqual(await listed({}), [["web", "Chrome", "macOS"]]);
  assert.equal((await listed({ platform: "web" })).length, 1);
  assert.equal((await listed({ platform: "unknown" })).length, 0);
  raw.exec("DELETE FROM sessions WHERE user_id = 'w'; DELETE FROM users WHERE id = 'w'");
});

test("the browser game's browser is read by name", () => {
  const mac = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36";
  const read = (agent) => { const d = browserDevice(agent); return d && [d.platform, d.model, d.os, d.app].join("|"); };
  assert.equal(read(mac), "web|Chrome|macOS|");
  assert.equal(read(mac + " Edg/143.0.0.0"), "web|Edge|macOS|");
  assert.equal(read("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/27.2 Safari/605.1.15"), "web|Safari|macOS|");
  assert.equal(read("Mozilla/5.0 (iPhone; CPU iPhone OS 18_7 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) CriOS/143.0 Mobile/15E148 Safari/604.1"), "web|Chrome|iOS|");
  assert.equal(read("Mozilla/5.0 (Linux; Android 16; K) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/29.0 Chrome/136.0 Mobile Safari/537.36"), "web|Samsung Internet|Android|");
  assert.equal(read("Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:146.0) Gecko/20100101 Firefox/146.0"), "web|Firefox|Windows|");
  assert.equal(read("Mozilla/5.0 something"), "web|Browser||");
  for (const other of [null, "", "okhttp/4.12.0", "Krida/125 CFNetwork/1568 Darwin/24.0.0", "node"]) assert.equal(browserDevice(other), null);
});

test("any signed-in request notes the access and an older app's platform", async () => {
  assert.equal(appPlatform("okhttp/4.12.0"), "android");
  assert.equal(appPlatform("Krida/125 CFNetwork/1568.100.1 Darwin/24.0.0"), "ios");
  for (const other of [null, "", "Mozilla/5.0 (Linux; Android 16) Chrome/140", "node"]) assert.equal(appPlatform(other), null);

  const token = "T".repeat(43);
  const get = (path, headers) => {
    const url = new URL(`https://example.org${path}`);
    return handleAccounts(new Request(url, { headers: { Authorization: `Bearer ${token}`, ...headers } }), env, url);
  };
  raw.prepare("INSERT OR IGNORE INTO users (id,provider,sub,name,created_at) VALUES ('u','google','s','Ayu',?)").run(NOW);
  const hash = Buffer.from(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(token)));
  const set = (used) => {
    raw.exec("DELETE FROM sessions");
    for (const form of [hash.toString("hex"), hash.toString("base64url"), hash.toString("base64")]) {
      raw.prepare("INSERT OR IGNORE INTO sessions (token_hash,user_id,created_at,last_used) VALUES (?,'u',?,?)").run(form, used, used);
    }
  };
  const latest = () => raw.prepare("SELECT last_used, platform, model FROM sessions ORDER BY last_used DESC, platform DESC LIMIT 1").get();

  const recent = Date.now() - 5 * 60_000;
  set(recent);
  assert.equal((await get("/v1/friends", { "User-Agent": "Mozilla/5.0" })).status, 200);
  assert.deepEqual({ ...latest() }, { last_used: recent, platform: null, model: null });
  set(Date.now() - 11 * 60_000);
  assert.equal((await get("/v1/friends", { "User-Agent": "okhttp/4.12.0" })).status, 200);
  assert.ok(Date.now() - latest().last_used < 60_000);
  assert.equal(latest().platform, "android");
  // The full details still replace it, and a later plain request keeps them.
  await get("/v1/me", { "User-Agent": "okhttp/4.12.0", "X-Krida-Device": "android;Google Pixel 9a;16;1.0.24" });
  await get("/v1/friends", { "User-Agent": "okhttp/4.12.0" });
  assert.equal(raw.prepare("SELECT model FROM sessions WHERE platform IS NOT NULL").get().model, "Google Pixel 9a");
});

test("emulators, simulators and debug builds show only when asked for", async () => {
  const { raw, db } = await database();
  const user = raw.prepare("INSERT INTO users (id,name,provider,created_at) VALUES (?,?,'google',?)");
  const session = raw.prepare("INSERT INTO sessions (token_hash,user_id,created_at,platform,model) VALUES (?,?,?,?,?)");
  ["emulator", "debug", "both", "unnamed", "real", "signedout"].forEach((name) => user.run(name, name, NOW));
  session.run("1", "emulator", NOW - DAY, "android", "Google sdk_gphone64_arm64");
  session.run("2", "emulator", NOW, "ios", "iPhone Simulator");
  session.run("3", "both", NOW, "android", "Android Emulator");
  session.run("4", "both", NOW - DAY, "android", "Google Pixel 9a");
  session.run("5", "unnamed", NOW, "android", "Android Emulator");
  session.run("6", "unnamed", NOW, null, null);
  session.run("7", "real", NOW, "ios", "iPhone 17");
  raw.prepare("INSERT INTO sessions (token_hash,user_id,created_at,platform,model,app) VALUES ('8','debug',?,'android','Google Pixel 9a','1.0.25-debug')").run(NOW);
  const install = raw.prepare("INSERT INTO installs (id,created_at,seen,platform,model,os,app,games) VALUES (?,?,?,?,?,'16','1.0.25','{}')");
  install.run("old-simulator", NOW, NOW, "ios", "iPhone Simulator");
  install.run("phone", NOW, NOW, "ios", "iPhone 17");
  const ids = async (input) => {
    const page = await usersPage(db, input, NOW);
    assert.equal(page.total, page.users.length);
    return page.users.map((u) => u.name || u.tag).sort();
  };
  assert.deepEqual(await ids({}), ["PHON", "both", "real", "signedout", "unnamed"]);
  assert.deepEqual(await ids({ platform: "test" }), ["OLD-", "debug", "emulator"]);
  assert.deepEqual(await ids({ platform: "android" }), ["both", "unnamed"]);
  assert.deepEqual(await ids({ q: "simulator" }), []);
  assert.deepEqual(await ids({ q: "simulator", platform: "test" }), ["OLD-", "emulator"]);

  const id = "11111111-1111-4111-8111-111111111111";
  assert.equal(await saveInstall(db, { id }, "ios;iPhone18,3 Simulator;27.2;1.0.25", NOW), true);
  assert.equal(await saveInstall(db, { id }, "ios;iPhone18,3;27.2;1.0.25-debug", NOW), true);
  assert.equal(raw.prepare("SELECT COUNT(*) AS n FROM installs WHERE id = ?").get(id).n, 0);
});

test("an emulator stored under its build name reads as one", async () => {
  const { raw, db } = await database();
  raw.prepare("INSERT INTO users (id,name,provider,created_at) VALUES ('e','Eka','google',?)").run(NOW);
  raw.prepare("INSERT INTO sessions (token_hash,user_id,created_at,platform,model) VALUES ('e1','e',?,'android','Google sdk_gphone64_arm64')").run(NOW);
  assert.equal((await usersPage(db, { platform: "test" }, NOW)).users[0].model, "Android Emulator");
});

test("a stored Android code reads as the shop name, and search finds that name", async () => {
  const { raw, db } = await database();
  raw.prepare("INSERT INTO users (id,name,provider,created_at) VALUES ('x','Xia','google',?)").run(NOW);
  raw.prepare("INSERT INTO sessions (token_hash,user_id,created_at,platform,model,os,app) VALUES ('x1','x',?,'android','Xiaomi 25053PC47G','16','1.0.25')").run(NOW);
  raw.prepare("INSERT INTO users (id,name,provider,created_at) VALUES ('o','Ona','google',?)").run(NOW - 1);
  raw.prepare("INSERT INTO sessions (token_hash,user_id,created_at,platform,model,os,app) VALUES ('o1','o',?,'android','OnePlus8Pro','11','1.0.26')").run(NOW);
  const page = await usersPage(db, {}, NOW);
  assert.deepEqual(page.users.map((u) => [u.name, u.model]), [["Xia", "Poco F7"], ["Ona", "OnePlus 8 Pro"]]);
  assert.deepEqual((await usersPage(db, { q: "poco" }, NOW)).users.map((u) => u.name), ["Xia"]);
  assert.deepEqual((await usersPage(db, { q: "25053" }, NOW)).users.map((u) => u.name), ["Xia"]);
  assert.deepEqual((await usersPage(db, { q: "8 Pro" }, NOW)).users.map((u) => u.name), ["Ona"]);
});

test("each player comes with the avatar the app shows", async () => {
  const { raw, db } = await database();
  const user = raw.prepare("INSERT INTO users (id,name,provider,created_at,avatar,picture) VALUES (?,?,'google',?,?,?)");
  const photo = "https://lh3.googleusercontent.com/a/x=s96-c";
  user.run("mix", "Mix", NOW, "3-1-13", photo);
  user.run("photo", "Photo", NOW - 1, "g", photo);
  user.run("user-abc", "None", NOW - 2, "", photo);
  user.run("user-xyz", "Bad", NOW - 3, "g", "https://example.com/x.png");
  const { users } = await usersPage(db, {}, NOW);
  // The last two match Avatar.defaultMix in shared/ (AvatarTest).
  assert.deepEqual(users.map((u) => u.avatar), ["3-1-13", photo, "0-0-12", "9-0-2"]);
  assert.ok(users.every((u) => !("picture" in u) && !("id" in u)));
});

test("avatars move while their owner has Plus", async () => {
  const { raw, db } = await database();
  const user = raw.prepare("INSERT INTO users (id,name,provider,created_at,avatar) VALUES (?,?,'google',?,?)");
  user.run("none", "None", NOW, "e3-1");
  user.run("plus", "Plus", NOW - 1, "e35-1");
  user.run("ended", "Ended", NOW - 2, "e3-1");
  user.run("shape", "Shape", NOW - 3, "11-4-13");
  user.run("user-abc", "Never picked", NOW - 4, "");
  user.run("user-xyz", "Unknown", NOW - 5, "e178-0");
  raw.exec("INSERT INTO plus (user_id,status) VALUES ('plus','grace'),('ended','expired'),('shape','active'),('user-abc','active')");
  const { users } = await usersPage(db, {}, NOW);
  assert.deepEqual(users.map((u) => u.avatar), ["e3-1", "a35-1", "e3-1", "011-4-13", "00-0-12", "9-0-2"]);
});

const PHONE = "00000000-0000-4000-8000-000000000001";
const id = (n) => `${n.toString(16).padStart(4, "0")}0000-0000-4000-8000-000000000000`;

test("players without an account are listed with their phone and games", async () => {
  const { raw, db } = await database();
  raw.prepare("INSERT INTO users (id,name,provider,created_at) VALUES ('a','Ayu','google',?)").run(NOW - 9 * DAY);
  raw.prepare("INSERT INTO sessions (token_hash,user_id,created_at) VALUES ('s','a',?)").run(NOW - DAY);
  raw.prepare("INSERT INTO progress VALUES ('a',?,0)").run(JSON.stringify({
    lifetimePlayed: ["ludo", "balok", "chess"], matchCounts: { "ludo:local:win": 2, "ludo:online:other": 3, "chess:local:win": 1 } }));
  const phone = "android;Google Pixel 9a;16;1.0.25";
  assert.equal(await saveInstall(db, { id: id(0xab12), games: { congklak: 4, chess: 2, ludo: -1, balok: 1.5 } }, phone, NOW - 2 * DAY), true);
  assert.equal(await saveInstall(db, { id: id(2), games: {} }, "ios;iPhone18,3;27.2;1.0.25", NOW - 40 * DAY), true);
  const page = await usersPage(db, { sort: "active" }, NOW, async (user) => (assert.equal(user, "a"), { online: true, playing: false }));
  assert.deepEqual(page.users.map((u) => [u.name, u.provider, u.tag, u.platform, u.model, u.games, u.online]), [
    ["Ayu", "google", undefined, null, null, { ludo: 5, balok: 0 }, true],
    ["", "none", "AB12", "android", "Google Pixel 9a", { congklak: 4 }, false],
    ["", "none", "0002", "ios", "iPhone 17", {}, false],
  ]);
  const tags = async (input) => (await usersPage(db, input, NOW)).users.map((u) => u.tag ?? u.name);
  assert.deepEqual(await tags({ provider: "none", sort: "active" }), ["AB12", "0002"]);
  assert.deepEqual(await tags({ provider: "account" }), ["Ayu"]);
  assert.deepEqual(await tags({ q: "ab12" }), ["AB12"]);
  assert.deepEqual(await tags({ q: "pixel" }), ["AB12"]);
  assert.deepEqual(await tags({ platform: "ios" }), ["0002"]);
  assert.deepEqual(await tags({ activity: "7", sort: "active" }), ["Ayu", "AB12"]);
  assert.deepEqual(await tags({ activity: "idle" }), ["0002"]);
  assert.equal((await tags({ sort: "name" }))[0], "Ayu");
  assert.equal((await tags({ sort: "name_desc" })).at(-1), "Ayu");
  assert.deepEqual(await tags({ plus: true }), []);
});

test("accounts and players without one page together, in every sort", async () => {
  const { raw, db } = await database();
  for (let i = 0; i < 90; i++) {
    raw.prepare("INSERT INTO users (id,name,provider,created_at) VALUES (?,?,'google',?)").run(`u${i}`, `P${i % 7}`, NOW - (i % 9) * DAY);
    await saveInstall(db, { id: id(i), games: {} }, "ios;iPhone18,3;27.2;1.0.25", NOW - (i % 9) * DAY);
  }
  for (const sort of ["joined", "joined_asc", "active", "active_asc", "name", "name_desc"]) {
    let cursor, count = 0;
    const tags = new Set();
    do {
      const page = await usersPage(db, { sort, cursor }, NOW);
      for (const u of page.users) { count++; if (u.tag) tags.add(u.tag); }
      cursor = page.next;
    } while (cursor);
    assert.deepEqual([count, tags.size], [180, 90], sort);
  }
});

test("POST /v1/install keeps one row per app, and signing in or time removes it", async () => {
  const url = new URL("https://example.org/v1/install");
  const post = async (value, device = "android;Google Pixel 9a;16;1.0.25") => (await handleAccounts(new Request(url, {
    method: "POST", body: JSON.stringify(value), headers: device ? { "X-Krida-Device": device } : {},
  }), env, url)).status;
  const rows = () => raw.prepare("SELECT id, games FROM installs").all().map((r) => ({ ...r }));
  assert.equal(await post({ id: PHONE, games: { ludo: 1 } }), 200);
  assert.equal(await post({ id: PHONE, games: { ludo: 2 } }), 200);
  assert.deepEqual(rows(), [{ id: PHONE, games: '{"ludo":2}' }]);
  const seen = () => raw.prepare("SELECT seen FROM installs").get().seen;
  const before = seen();
  await new Promise((r) => setTimeout(r, 5));
  await post({ id: PHONE, games: { ludo: 2 } }); // Nothing new so soon: not written.
  assert.equal(seen(), before);
  for (const bad of [{}, { id: "x" }, { id: 5 }, { id: PHONE.toUpperCase() + "'" }]) assert.equal(await post(bad), 400);
  assert.equal(await post({ id: PHONE }, null), 400);
  assert.equal(await post({ id: PHONE, gone: true }, null), 200);
  assert.deepEqual(rows(), []);

  await saveInstall(env.DB, { id: id(1) }, "ios;iPhone18,3;27.2;1.0.25", Date.now() - INSTALL_TTL_MS - 1000);
  await saveInstall(env.DB, { id: id(2) }, "ios;iPhone18,3;27.2;1.0.25", Date.now() - INSTALL_TTL_MS + 60_000);
  await cleanUpAccounts(env);
  assert.deepEqual(rows().map((r) => r.id), [id(2)]);
});
