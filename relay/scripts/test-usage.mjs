/** App usage for the owner: totals only, per Jakarta day (src/usage.ts, src/stats.ts). */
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
const { usageReport, wibDay } = await load("usage");
const { Stats } = await load("stats");
const { handleTesters } = await load("testers");

const DAY = 86_400_000;
const NOW = Date.parse("2026-12-15T18:00:00Z"); // 16 December, 01.00 in Jakarta.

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

/** The storage calls Stats makes, over a sorted Map. */
function storage(map = new Map()) {
  return {
    map,
    get: async (key) => Array.isArray(key) ? new Map(key.filter((k) => map.has(k)).map((k) => [k, map.get(k)])) : map.get(key),
    put: async (key, value) => { for (const [k, v] of typeof key === "string" ? [[key, value]] : Object.entries(key)) map.set(k, v); },
    delete: async (keys) => { for (const k of [keys].flat()) map.delete(k); },
    list: async ({ prefix, start = "", limit = Infinity }) =>
      new Map([...map].filter(([k]) => k.startsWith(prefix) && k >= start).sort(([a], [b]) => (a < b ? -1 : 1)).slice(0, limit)),
  };
}

test("days start at midnight in Jakarta", () => {
  assert.equal(wibDay(Date.parse("2026-12-15T16:59:59Z")), "2026-12-15");
  assert.equal(wibDay(Date.parse("2026-12-15T17:00:00Z")), "2026-12-16");
});

test("accounts and Plus are counted once, and a broken part does not hide the rest", async () => {
  const raw = new DatabaseSync(":memory:");
  raw.exec(`CREATE TABLE users (id TEXT, created_at INTEGER);
    CREATE TABLE sessions (user_id TEXT, created_at INTEGER, last_used INTEGER, model TEXT, app TEXT);
    CREATE TABLE plus (store TEXT, status TEXT, period_end INTEGER, test INTEGER)`);
  const user = raw.prepare("INSERT INTO users VALUES (?,?)");
  user.run("a", NOW - 100 * DAY); user.run("b", NOW - DAY); user.run("c", NOW - 60_000);
  const session = raw.prepare("INSERT INTO sessions (user_id,created_at,last_used) VALUES (?,?,?)");
  session.run("a", NOW - 100 * DAY, NOW - 20 * DAY);
  session.run("b", NOW - DAY, null); session.run("b", NOW - DAY, NOW); // Two phones, one person.
  session.run("c", NOW - 60 * DAY, NOW - 50 * DAY);
  // Only on an emulator: left out everywhere. "b" also has one, next to real phones: still counted.
  user.run("emu", NOW - DAY);
  const emulator = raw.prepare("INSERT INTO sessions VALUES (?,?,?,?,?)");
  emulator.run("emu", NOW - DAY, NOW, "Google sdk_gphone64_arm64", "1.0.24"); emulator.run("emu", NOW - DAY, NOW, "iPhone Simulator", "1.0.24");
  emulator.run("b", NOW - DAY, NOW, "Android Emulator", null);
  user.run("debug", NOW - DAY); // A debug build on a real phone is a test too.
  emulator.run("debug", NOW - DAY, NOW, "Google Pixel 9a", "1.0.24-debug");
  const plus = raw.prepare("INSERT INTO plus VALUES (?,?,?,?)");
  plus.run("play", "active", NOW + DAY, null); plus.run("play", "active", NOW - DAY, 0);
  plus.run("apple", "grace", NOW + DAY, 0); plus.run("apple", "refunded", NOW + DAY, 0);
  plus.run("apple", "active", NOW + DAY, 1); plus.run("play", "active", NOW + DAY, 1); // TestFlight and license tester.

  const real = console.error;
  console.error = () => {};
  const report = await usageReport(d1(raw), async () => { throw new Error("down"); }, NOW).finally(() => { console.error = real; });
  assert.equal(report.today, "2026-12-16");
  assert.equal(report.games, null);
  assert.deepEqual(report.plus, { play: 1, apple: 1, test: 2 });
  assert.deepEqual(JSON.parse(JSON.stringify(report.accounts)), {
    total: 3, active7: 1, active30: 2,
    created: [{ day: "2026-12-15", count: 1 }, { day: "2026-12-16", count: 1 }],
  });
});

test("sales totals skip refunds and leave tax empty when a store did not send it", async () => {
  const { salesReport, partnerMoney, recordOrder, reverseOrder } = await load("orders");
  const raw = new DatabaseSync(":memory:");
  const db = d1(raw);
  const { ensureOrders } = await load("orders");
  await ensureOrders(db);
  await recordOrder(db, { store: "play", order: "GPA.1", product: "hapus_iklan", purchased: NOW, money: { currency: "IDR", gross: 16650000, tax: 1650000, proceeds: 12750000 } });
  await recordOrder(db, { store: "apple", order: "2", product: "krida_plus_yearly", purchased: NOW, money: { currency: "IDR", gross: 149000000, tax: null, proceeds: null } });
  await recordOrder(db, { store: "play", order: "GPA.2", product: "hapus_iklan", purchased: NOW, money: { currency: "IDR", gross: 16650000, tax: 1650000, proceeds: 12750000 } });
  await reverseOrder(db, "play", "GPA.2");
  const sales = await salesReport(db);
  assert.deepEqual(sales.removeAds, { play: 1, apple: 0 });
  assert.equal(sales.refunded, 1);
  assert.equal(sales.money[0].gross, 165650000);
  assert.equal(sales.money[0].tax, null);
  assert.equal(sales.money[0].proceeds, null);
  assert.deepEqual(sales.products, [
    { product: "krida_plus_yearly", currency: "IDR", gross: 149000000, orders: 1 },
    { product: "hapus_iklan", currency: "IDR", gross: 16650000, orders: 1 },
  ]);
  raw.exec(`CREATE TABLE partner_orders (state TEXT, commission INTEGER, net INTEGER);
    CREATE TABLE partner_payouts (status TEXT, amount INTEGER);
    INSERT INTO partner_orders VALUES ('pending', NULL, NULL), ('approved', 2000, 10000), ('reversed', NULL, NULL);
    INSERT INTO partner_payouts VALUES ('paid', 50000), ('pending', 50000)`);
  assert.deepEqual(await partnerMoney(db), { pending: 1, approved: 1, reversed: 1, commission: 2000, net: 10000, paid: 50000, held: 50000 });
});

test("played games add to the total and the day; the public answer has no days", async () => {
  const today = wibDay(Date.now());
  const store = storage(new Map([["played:ludo", 10], ["day:2020-01-01", { ludo: 10 }]]));
  const stats = new Stats({ storage: store });
  const play = (games) => stats.fetch(new Request("https://internal/played", { method: "POST", body: JSON.stringify({ games }) }));
  assert.equal((await play({ ludo: 2, balok: 1 })).status, 200);
  assert.equal((await play({ ludo: 3 })).status, 200);
  assert.deepEqual(await (await stats.fetch(new Request("https://internal/"))).json(), { games: {}, played: { balok: 1, ludo: 15 } });
  assert.deepEqual(await (await stats.fetch(new Request("https://internal/usage"))).json(), {
    online: {}, played: { balok: 1, ludo: 15 }, days: [{ day: today, games: { ludo: 5, balok: 1 } }], since: "2020-01-01",
  });
});

test("only the owner may read usage", async () => {
  const raw = new DatabaseSync(":memory:");
  const env = { DB: d1(raw), STATS: { idFromName: () => "global", get: () => new Stats({ storage: storage() }) } };
  const get = async (token) => {
    const url = new URL("https://example.org/v1/testers/usage");
    return handleTesters(new Request(url, { headers: token ? { authorization: `Bearer ${token}` } : {} }), env, url);
  };
  assert.equal((await get()).status, 401);
  raw.exec(`INSERT INTO uji_people (id,name,contact,points,created_at,role) VALUES ('P','P','p@example.org',0,datetime('now'),'admin')`);
  raw.prepare("INSERT INTO uji_sessions (token,person_id,created_at) VALUES (?,?,datetime('now'))").run("A".repeat(32), "P");
  raw.prepare("INSERT INTO uji_sessions (token,person_id,created_at) VALUES (?,?,datetime('now'))").run("B".repeat(32), "owner");
  assert.equal((await get("A".repeat(32))).status, 403);
  const real = console.error;
  console.error = () => {}; // This database has no game accounts.
  const owner = await get("B".repeat(32)).finally(() => { console.error = real; });
  assert.equal(owner.status, 200);
  assert.deepEqual((await owner.json()).games, { online: {}, played: {}, days: [], since: null });
});

test("partner lists are capped with waiting rows first, and totals stay per partner", async () => {
  const { PARTNER_SCHEMA, PARTNER_ROWS, partnerSummary, staffPromos, payoutBalance, payoutHistory, reviewQueue } = await load("partner");
  const raw = new DatabaseSync(":memory:");
  const { INVITE_STARS_SCHEMA } = await load("invite-stars");
  for (const sql of [...PARTNER_SCHEMA, ...INVITE_STARS_SCHEMA]) raw.exec(sql);
  raw.exec(`CREATE TABLE uji_people (id TEXT PRIMARY KEY, name TEXT NOT NULL, contact TEXT NOT NULL, points INTEGER NOT NULL DEFAULT 0);
    INSERT INTO uji_people VALUES ('a','Ada','a@example.org',0),('b','Budi','b@example.org',0);
    INSERT INTO uji_promos VALUES ('KR-A','a','x'),('KR-B','b','y')`);
  const ref = raw.prepare("INSERT INTO partner_refs VALUES (?,?,0)");
  const order = raw.prepare("INSERT INTO partner_orders VALUES ('play',?,?,'krida_plus_monthly',?,?,10000,2000,NULL)");
  const total = PARTNER_ROWS + 50;
  for (let i = 0; i < total; i++) {
    ref.run(`u${i}`, i < 10 ? "a" : "b");
    order.run(`o${i}`, `u${i}`, i + 1, i >= total - 3 ? "pending" : "approved");
  }
  const payout = raw.prepare("INSERT INTO partner_payouts VALUES (?,'b',50000,'bank','BCA','1234',NULL,?,0,?,NULL,NULL,NULL,NULL)");
  for (let i = 0; i < total; i++) payout.run(`w${i}`, i, i ? "rejected" : "pending");
  const db = d1(raw);
  const queue = await reviewQueue(db);
  assert.equal(queue.length, PARTNER_ROWS);
  assert.deepEqual(queue.slice(0, 4).map((r) => r.order_id), [`o${total - 3}`, `o${total - 2}`, `o${total - 1}`, `o${total - 4}`]);
  assert.equal((await payoutHistory(db)).length, PARTNER_ROWS);
  assert.equal((await payoutHistory(db))[0].id, "w0");
  const a = await partnerSummary(db, "a");
  assert.deepEqual([a.joined, a.purchases, a.pending, a.approved], [10, 10, 0, 20000]);
  const b = await partnerSummary(db, "b");
  assert.deepEqual([b.joined, b.pending, b.approved], [total - 10, 3, (total - 13) * 2000]);
  assert.equal((await payoutBalance(db, "a")).available, 20000);
  const list = await staffPromos(db);
  assert.equal(list.length, 2);
  assert.deepEqual(list.map((r) => r.code), ["KR-B", "KR-A"]);
  assert.deepEqual([list[1].joined, list[1].purchases, list[1].approved, list[1].name], [10, 10, 20000, "Ada"]);
  assert.equal(list[0].pending, 3);
});
