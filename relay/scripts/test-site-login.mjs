/** One sign-in for the site: Google or Apple opens the tester pages, email opens merch to look. */
import { test } from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { fileURLToPath } from "node:url";
import { DatabaseSync } from "node:sqlite";
import { build } from "esbuild";

const bundle = (await build({
  stdin: {
    contents: `export { handleAccounts } from "./accounts"; export { handleTesters } from "./testers"; export { noteGoogleEmail } from "./uji-redeem";`,
    resolveDir: fileURLToPath(new URL("../src", import.meta.url)), loader: "ts",
  },
  bundle: true, write: false, format: "esm", platform: "neutral", external: ["node:*", "cloudflare:*"],
})).outputFiles[0].text;
let copies = 0;

async function site() {
  const raw = new DatabaseSync(":memory:");
  const DB = {
    prepare(sql) {
      const bind = (...args) => ({
        first: async () => raw.prepare(sql).get(...args) ?? null,
        all: async () => ({ results: raw.prepare(sql).all(...args) }),
        run: async () => ({ meta: { changes: Number(raw.prepare(sql).run(...args).changes) } }),
        now: () => /^\s*SELECT/i.test(sql) ? { results: raw.prepare(sql).all(...args) } : raw.prepare(sql).run(...args),
      });
      return { ...bind(), bind };
    },
    batch: async (list) => list.map((s) => s.now()),
  };
  const worker = await import(`data:text/javascript;base64,${Buffer.from(`${bundle}\n// ${copies++}`).toString("base64")}`);
  const env = { DB, OWNER_EMAIL: "owner@example.org", APPLE_SERVICES_ID: "web", GOOGLE_CLIENT_ID: "g", GOOGLE_CLIENT_SECRET: "s" };
  const call = async (method, path, token, body, extra) => {
    const url = new URL("https://relay.test/v1/" + path);
    const request = new Request(url, {
      method, headers: { ...(token ? { authorization: "Bearer " + token } : {}), ...extra }, body: body && JSON.stringify(body),
    });
    const res = await worker.handleTesters(request, env, url) ?? await worker.handleAccounts(request, env, url);
    const text = await res.text();
    return { status: res.status, location: res.headers.get("location"), ...(text ? JSON.parse(text) : {}) };
  };
  await call("GET", "cosmetics");
  await call("GET", "testers");
  /** A game account with a session, as after Google sign-in. */
  const game = (id) => {
    const token = id.repeat(43).slice(0, 43);
    raw.prepare("INSERT INTO users (id, provider, sub, name, created_at) VALUES (?, 'google', ?, ?, 1)").run(id, id, "Game " + id);
    raw.prepare("INSERT INTO sessions (token_hash, user_id, created_at, last_used) VALUES (?, ?, ?, ?)")
      .run(createHash("sha256").update(token).digest("base64url"), id, Date.now(), Date.now());
    return token;
  };
  /** Mail is off here, so put a known code where the mailed one is. */
  const mailed = async (token, id, contact) => {
    assert.equal((await call("POST", "testers/social/email", token, { contact })).status, 503);
    raw.prepare("UPDATE uji_email_codes SET code_hash = ? WHERE user_id = ?")
      .run(createHash("sha256").update(id + ":123456").digest("hex"), id);
  };
  const signUp = async (contact) => (await call("POST", "testers/promo", "", {
    name: "Sari", contact, password: "long-enough", password_confirm: "long-enough" })).token;
  const noteGoogle = (userId, email) => worker.noteGoogleEmail(DB, userId, email);
  return { raw, call, game, mailed, signUp, noteGoogle };
}

test("a Google account without a link proves an email once, then signs straight in", async () => {
  const { raw, call, game, mailed } = await site();
  const g = game("a");
  assert.equal((await call("POST", "testers/social", "x".repeat(43))).status, 401);
  const first = await call("POST", "testers/social", g);
  assert.deepEqual([first.linked, first.name, first.played, first.token], [false, "Game a", false, undefined]);

  assert.equal((await call("POST", "testers/social/email", g, { contact: "owner@example.org" })).status, 403);
  await mailed(g, "a", "new@example.org");
  assert.equal(raw.prepare("SELECT COUNT(*) n FROM uji_people").get().n, 0, "nothing is made before the code");
  assert.equal((await call("POST", "testers/social/verify", g, { name: "Sari", code: "000000" })).status, 401);
  const done = await call("POST", "testers/social/verify", g, { name: "Sari", code: "123456" });
  assert.equal(done.status, 200);
  assert.equal(done.passwordCleared, false);
  const me = await call("GET", "testers/me", done.token);
  assert.deepEqual([me.name, me.contact, me.hasPassword, me.linked.name], ["Sari", "new@example.org", false, "Game a"]);
  assert.equal((await call("POST", "testers/social/verify", g, { name: "Sari", code: "123456" })).status, 401, "single use");

  const again = await call("POST", "testers/social", g);
  assert.equal(again.linked, true);
  assert.equal((await call("GET", "testers/me", again.token)).contact, "new@example.org");

  // No password yet: the first one needs no current one, the next does.
  const set = await call("POST", "testers/password", again.token, { next: "first-pass", confirm: "first-pass" });
  assert.equal(set.status, 200);
  assert.equal((await call("POST", "testers/password", set.token, { next: "other-pass", confirm: "other-pass" })).status, 401);
  assert.equal((await call("POST", "testers/login", "", { contact: "new@example.org", password: "first-pass" })).status, 200);
});

test("five wrong guesses end a code", async () => {
  const { call, game, mailed } = await site();
  const g = game("a");
  await mailed(g, "a", "new@example.org");
  for (let i = 0; i < 5; i++) await call("POST", "testers/social/verify", g, { name: "S", code: "00000" + i });
  assert.equal((await call("POST", "testers/social/verify", g, { name: "S", code: "123456" })).status, 401);
});

test("the first proof of an email removes what a squatter set up on it", async () => {
  const { raw, call, game, mailed, signUp } = await site();
  const squatter = await signUp("real@example.org");
  const g = game("a");
  await mailed(g, "a", "real@example.org");
  const done = await call("POST", "testers/social/verify", g, { name: "Real", code: "123456" });
  assert.equal(done.status, 200);
  assert.equal(done.passwordCleared, true);
  const me = await call("GET", "testers/me", done.token);
  assert.equal(me.linked.name, "Game a");
  assert.match(me.code, /^KR-/, "points and codes stay with the email");
  assert.equal((await call("GET", "testers/me", squatter)).status, 401);
  assert.equal((await call("POST", "testers/login", "", { contact: "real@example.org", password: "long-enough" })).status, 401);

  // Once proven, another game account cannot take the email over, and nothing is cleared.
  const c = game("c");
  await mailed(c, "c", "real@example.org");
  assert.equal((await call("POST", "testers/social/verify", c, { name: "C", code: "123456" })).error, "already_linked");
  assert.equal((await call("GET", "testers/me", done.token)).linked.name, "Game a");
  assert.equal(raw.prepare("SELECT COUNT(*) n FROM uji_links").get().n, 1);
});

const reset = async (raw, call, contact) => {
  const token = "R".repeat(32);
  raw.prepare("INSERT INTO uji_resets SELECT ?, id, datetime('now') FROM uji_people WHERE contact = ?")
    .run(createHash("sha256").update(token).digest("hex"), contact);
  return call("POST", "testers/password/reset", "", { token, next: "brand-new-pass", confirm: "brand-new-pass" });
};

test("an email linked to another game account is refused, and only a reset frees it", async () => {
  const { raw, call, game, mailed, signUp } = await site();
  const first = await signUp("one@example.org");
  const apple = game("b");
  await call("POST", "testers/link", first, { game: apple });
  const g = game("a");
  await mailed(g, "a", "one@example.org");
  assert.equal((await call("POST", "testers/social/verify", g, { name: "S", code: "123456" })).error, "already_linked");
  // Nothing was touched: same session, password and link.
  assert.equal((await call("GET", "testers/me", first)).linked.name, "Game b");
  assert.equal((await call("POST", "testers/login", "", { contact: "one@example.org", password: "long-enough" })).status, 200);
  assert.equal((await call("POST", "testers/social", apple)).contact, "one@example.org");

  const done = await reset(raw, call, "one@example.org");
  assert.equal(done.unlinked, true);
  assert.equal((await call("POST", "testers/social", apple)).linked, false, "the unproven link no longer signs in");
  assert.equal((await call("GET", "testers/me", first)).status, 401);
  assert.equal((await call("POST", "testers/link", done.token, { game: g })).status, 200);
  raw.exec("DELETE FROM uji_resets");
  assert.equal((await reset(raw, call, "one@example.org")).unlinked, false, "later resets keep the link");
  assert.equal((await call("POST", "testers/social", g)).linked, true);
});

test("an old email account joins by its password, or by code when proven, keeping the password", async () => {
  const { raw, call, game, mailed, signUp } = await site();
  await signUp("old@example.org");
  const g = game("a");
  const login = await call("POST", "testers/login", "", { contact: "old@example.org", password: "long-enough" });
  assert.equal((await call("POST", "testers/link", login.token, { game: g })).status, 200);
  assert.equal((await call("POST", "testers/social", g)).contact, "old@example.org");

  await signUp("proven@example.org");
  await reset(raw, call, "proven@example.org");
  const h = game("h");
  await mailed(h, "h", "proven@example.org");
  const done = await call("POST", "testers/social/verify", h, { name: "P", code: "123456" });
  assert.equal(done.passwordCleared, false);
  assert.equal((await call("POST", "testers/login", "", { contact: "proven@example.org", password: "brand-new-pass" })).status, 200);
  assert.equal(raw.prepare("SELECT COUNT(*) n FROM uji_people").get().n, 2, "no second account");
});

test("a staff unlink keeps the email account and lets it link again", async () => {
  const { raw, call, game, mailed, signUp } = await site();
  const tester = await signUp("one@example.org");
  const g = game("a");
  await call("POST", "testers/link", tester, { game: g });
  raw.exec("DELETE FROM uji_links");
  assert.equal((await call("GET", "testers/me", tester)).linked, null);
  assert.equal((await call("POST", "testers/social", g)).linked, false);
  await mailed(g, "a", "one@example.org");
  assert.equal((await call("POST", "testers/social/verify", g, { name: "S", code: "123456" })).contact, "one@example.org");
});

test("guest forms tell an account without a password how to get in", async () => {
  const { call, game, mailed } = await site();
  const g = game("a");
  await mailed(g, "a", "new@example.org");
  await call("POST", "testers/social/verify", g, { name: "S", code: "123456" });
  const body = { name: "X", contact: "new@example.org", password: "long-enough", password_confirm: "long-enough" };
  assert.equal((await call("POST", "testers/promo", "", body)).error, "reset_needed");
  assert.equal((await call("POST", "testers/login", "", body)).status, 401);
});

test("Settings verifies the site email without touching the game link", async () => {
  const { raw, call, game, signUp } = await site();
  const token = await signUp("site@example.org");
  const g = game("a");
  assert.equal((await call("POST", "testers/link", token, { game: g })).status, 200);
  assert.equal((await call("GET", "testers/me", token)).proven, false);
  assert.equal((await call("POST", "testers/email/send", token)).status, 503);
  const person = raw.prepare("SELECT id FROM uji_people WHERE contact = 'site@example.org'").get().id;
  raw.prepare("UPDATE uji_prove_codes SET code_hash = ? WHERE person_id = ?")
    .run(createHash("sha256").update(person + ":123456").digest("hex"), person);
  assert.equal((await call("POST", "testers/email/verify", token, { code: "000000" })).status, 401);
  assert.equal((await call("POST", "testers/email/verify", token, { code: "123456" })).proven, true);
  const me = await call("GET", "testers/me", token);
  assert.equal(me.proven, true);
  assert.equal(me.linked.name, "Game a");
  assert.equal(me.hasPassword, true);
  assert.equal((await call("POST", "testers/login", "", { contact: "site@example.org", password: "long-enough" })).status, 200);
  assert.equal((await call("POST", "testers/email/verify", token, { code: "123456" })).proven, true, "already proven");
});

test("settings links a signed-in tester, one account each way", async () => {
  const { call, game, signUp } = await site();
  const one = await signUp("one@example.org");
  const two = await signUp("two@example.org");
  const g = game("a");
  assert.equal((await call("POST", "testers/link", one, { game: "bad" })).error, "game_session");
  assert.equal((await call("POST", "testers/link", one, { game: g })).status, 200);
  assert.equal((await call("POST", "testers/link", one, { game: g })).status, 200, "a repeat is harmless");
  assert.equal((await call("POST", "testers/link", two, { game: g })).error, "account_taken");
  assert.equal((await call("POST", "testers/link", one, { game: game("b") })).error, "already_linked");
});

test("a tester session sees merch but cannot order or act as the game account", async () => {
  const { raw, call, game, signUp } = await site();
  const tester = await signUp("one@example.org");
  assert.equal((await call("GET", "merch", tester)).error, "not_linked");
  await call("POST", "testers/link", tester, { game: game("a") });
  raw.prepare("INSERT INTO prize_points (user_id, balance, updated_at) VALUES ('a', 70, 1)").run();
  const shop = await call("GET", "merch", tester);
  assert.deepEqual([shop.status, shop.balance, shop.view.name], [200, 70, "Game a"]);
  assert.equal((await call("POST", "merch", tester, { action: "cancel" })).status, 401);
  assert.equal((await call("GET", "me", tester)).status, 401);
  assert.equal((await call("DELETE", "me", tester)).status, 401);
  assert.equal((await call("GET", "merch", "Z".repeat(32))).status, 401);
});

test("sign-in returns only to known site pages", async () => {
  const { call } = await site();
  const back = async (query) => {
    const start = await call("GET", "auth/google/start?challenge=" + "c".repeat(43) + query);
    const state = new URL(start.location).searchParams.get("state");
    return (await call("GET", "auth/google/callback?state=" + state)).location;
  };
  assert.equal(await back("&login=id"), "https://krida.ardeman.com/masuk/#error=cancelled");
  assert.equal(await back("&settings=en"), "https://krida.ardeman.com/en/settings/#error=cancelled");
  assert.equal(await back("&merch=id"), "https://krida.ardeman.com/merch/#error=cancelled");
});

test("only the owner makes admins, and only from a proven email", async () => {
  const { raw, call, game, mailed, signUp } = await site();
  const staff = (token, person) => {
    raw.prepare("INSERT INTO uji_sessions (token, person_id, created_at) VALUES (?, ?, datetime('now'))").run(token, person);
    raw.prepare("INSERT INTO uji_admin_stepups VALUES (?, ?, datetime('now'))").run(token.slice(0, 24), person);
  };
  staff("W".repeat(32), "owner");
  // The step-up token goes in its own header.
  const role = (token, contact, value) => call("POST", "testers/role", token, { contact, role: value }, { "x-uji-stepup": token.slice(0, 24) });
  const owner = "W".repeat(32);
  await signUp("plain@example.org");
  assert.equal((await role(owner, "nobody@example.org", "admin")).error, "missing");
  assert.equal((await role(owner, "plain@example.org", "admin")).error, "unproven");
  const g = game("a");
  await mailed(g, "a", "new@example.org");
  await call("POST", "testers/social/verify", g, { name: "S", code: "123456" });
  assert.equal((await role(owner, "new@example.org", "admin")).status, 200, "no password needed");
  assert.equal((await call("POST", "testers/social", g)).owner, true);
  staff("V".repeat(32), raw.prepare("SELECT id FROM uji_people WHERE contact = 'new@example.org'").get().id);
  assert.equal((await role("V".repeat(32), "plain@example.org", "user")).error, "owner_required");
  const list = async (token, body) => call("POST", "testers/people", token, body);
  const mails = async (body) => (await list(owner, body)).people.map((row) => row.contact).sort();
  assert.deepEqual(await mails({}), ["new@example.org", "plain@example.org"]);
  assert.deepEqual(await mails({ kind: "admin" }), ["new@example.org"]);
  assert.deepEqual(await mails({ kind: "partner" }), ["plain@example.org"]);
  assert.deepEqual(await mails({ search: "PLAIN@" }), ["plain@example.org"]);
  assert.deepEqual(await mails({ search: "%" }), [], "a wildcard is plain text");
  assert.deepEqual((await list(owner, { search: "plain" })).people.map((row) => [row.admin, row.proven]), [[false, false]]);
  assert.equal((await list("V".repeat(32), {})).error, "owner_required");
  assert.equal((await list("", {})).error, "login");
  // An admin keeps what they have as a player and partner, but cannot pass their own report.
  const admin = "V".repeat(32);
  const id = raw.prepare("SELECT id FROM uji_people WHERE contact = 'new@example.org'").get().id;
  raw.prepare("UPDATE uji_people SET points = 7 WHERE id = ?").run(id);
  raw.prepare(`INSERT INTO uji_reports (id, person_id, device, summary, detail, status, created_at)
    VALUES ('ABCDEFGH', ?, 'iphone', 'Mine', 'x', 'pending', datetime('now'))`).run(id);
  // Two pages at once: one invite code, made without asking, and no point for it.
  const [me, twin] = await Promise.all([call("GET", "testers/me", admin), call("GET", "testers/me", admin)]);
  assert.match(me.code, /^KR-[A-Z2-9]{6}$/);
  assert.equal(twin.code, me.code);
  const again = await call("GET", "testers/me", admin);
  assert.deepEqual([again.code, again.points], [me.code, 7]);
  assert.deepEqual([me.owner, me.canPassword, me.ownReports.length, me.reports[0].contact, !!me.payout, me.merchOrders],
    [true, true, 1, "new@example.org", true, undefined]);
  const act = (token, path, body) => call("POST", "testers/" + path, token, body, { "x-uji-stepup": token.slice(0, 24) });
  const pass = (token) => act(token, "review", { id: "ABCDEFGH", status: "verified" });
  assert.equal((await pass(admin)).error, "own");
  assert.equal((await act(admin, "review", { id: "ABCDEFGH", status: "rejected" })).error, "own");
  assert.equal((await act(admin, "review", { id: "ABCDEFGH", status: "rejected", all: true })).error, "own");
  assert.equal((await act(admin, "unlink", { contact: "new@example.org", linkedAt: me.links[0].linkedAt })).error, "own");
  const peer = raw.prepare("SELECT id FROM uji_people WHERE contact = 'plain@example.org'").get().id;
  raw.prepare("UPDATE uji_people SET role = 'admin' WHERE id = ?").run(peer);
  staff("U".repeat(32), peer);
  raw.prepare(`INSERT INTO uji_reports (id, person_id, device, summary, detail, status, created_at)
    VALUES ('BBCDEFGH', ?, 'iphone', 'Two', 'x', 'pending', datetime('now'))`).run(id);
  assert.equal((await act("U".repeat(32), "review", { id: "BBCDEFGH", status: "verified" })).status, "verified", "another admin may");
  assert.equal((await pass(owner)).status, "verified");
  assert.equal((await role(owner, "new@example.org", "user")).status, 200);
  assert.equal((await call("POST", "testers/social", g)).owner, false);
});

test("a verified Google email that matches the site email is verified", async () => {
  const { call, game, signUp, noteGoogle } = await site();
  const token = await signUp("same@example.org");
  const g = game("a");
  await call("POST", "testers/link", token, { game: g });
  assert.equal((await call("GET", "testers/me", token)).proven, false);
  await noteGoogle("a", "other@example.org");
  assert.equal((await call("GET", "testers/me", token)).proven, false, "a different address does not count");
  await noteGoogle("a", "Same@Example.org");
  const me = await call("GET", "testers/me", token);
  assert.equal(me.proven, true);
  assert.equal(me.hasPassword, true);
  assert.equal(me.linked.name, "Game a");
  assert.equal((await call("POST", "testers/login", "", { contact: "same@example.org", password: "long-enough" })).status, 200);

  // Not linked yet: the same address signs in without a code and clears a squatter's password.
  const squatter = await signUp("real@example.org");
  const h = game("h");
  await noteGoogle("h", "real@example.org");
  const done = await call("POST", "testers/social/email", h, { contact: "real@example.org", name: "Real" });
  assert.equal(done.passwordCleared, true);
  assert.equal(done.linked, true);
  const proved = await call("GET", "testers/me", done.token);
  assert.equal(proved.proven, true);
  assert.equal(proved.linked.name, "Game h");
  assert.equal((await call("GET", "testers/me", squatter)).status, 401);

  // A brand-new address is linked and verified, still without a letter.
  const n = game("n");
  await noteGoogle("n", "new@example.org");
  const fresh = await call("POST", "testers/social/email", n, { contact: "new@example.org", name: "Sari" });
  assert.equal(fresh.passwordCleared, false);
  assert.equal((await call("GET", "testers/me", fresh.token)).proven, true);
  assert.equal((await call("POST", "testers/social/email", n, { contact: "other@example.org", name: "S" })).status, 503);

  // Already linked to someone else: Google does not take the email or mark it verified.
  const held = await signUp("held@example.org");
  const apple = game("b");
  await call("POST", "testers/link", held, { game: apple });
  const other = game("c");
  await noteGoogle("c", "held@example.org");
  assert.equal((await call("POST", "testers/social/email", other, { contact: "held@example.org", name: "H" })).error, "already_linked");
  const still = await call("GET", "testers/me", held);
  assert.equal(still.proven, false);
  assert.equal(still.linked.name, "Game b");
  assert.equal((await call("POST", "testers/login", "", { contact: "held@example.org", password: "long-enough" })).status, 200);

  // Settings: linking the matching Google account verifies and keeps the password.
  const siteToken = await signUp("site@example.org");
  const s = game("s");
  await noteGoogle("s", "site@example.org");
  assert.equal((await call("POST", "testers/link", siteToken, { game: s })).proven, true);
  const linked = await call("GET", "testers/me", siteToken);
  assert.equal(linked.proven, true);
  assert.equal(linked.hasPassword, true);
  assert.equal((await call("POST", "testers/login", "", { contact: "site@example.org", password: "long-enough" })).status, 200);
});

test("site Google sign-in asks for the email and the app does not", async () => {
  const { call } = await site();
  const start = await call("GET", "auth/google/start?challenge=" + "c".repeat(43) + "&login=id");
  assert.equal(new URL(start.location).searchParams.get("scope"), "openid profile email");
  const app = await call("GET", "auth/google/start?challenge=" + "d".repeat(43));
  assert.equal(new URL(app.location).searchParams.get("scope"), "openid profile");
});
