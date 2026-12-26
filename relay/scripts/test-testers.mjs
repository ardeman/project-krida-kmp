import { test } from "node:test";
import assert from "node:assert/strict";
import { fileURLToPath } from "node:url";
import { build } from "esbuild";

const compiled = (await build({
  entryPoints: [fileURLToPath(new URL("../src/testers.ts", import.meta.url))], bundle: true, write: false, format: "esm",
  external: ["node:*", "cloudflare:*"],
})).outputFiles[0].text;
const testers = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString("base64")}`);

test("a tester needs a name, an email and a password of 8 or more", () => {
  assert.equal(testers.cleanName("  Sari "), "Sari");
  assert.equal(testers.cleanContact("Sari@Example.com"), "sari@example.com");
  assert.equal(testers.cleanContact("not-an-email"), "");
  assert.equal(testers.cleanPassword("short"), "");
  assert.equal(testers.cleanPassword("long-enough"), "long-enough");
  assert.equal(testers.passwordsMatch("long-enough", "long-enough"), true);
  assert.equal(testers.passwordsMatch("long-enough", "other-pass"), false);
});

test("note ids stay in the unambiguous alphabet", () => {
  assert.match(testers.noteId(8), /^[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{8}$/);
  assert.match(testers.noteId(32), /^[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{32}$/);
});

test("the same password and salt hash the same way", async () => {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const hash = await testers.hashPassword("long-enough", salt);
  assert.equal(await testers.hashPassword("long-enough", salt), hash);
  assert.notEqual(await testers.hashPassword("other-pass", salt), hash);
});

test("founding membership freezes once without changing points or exposing pending names", async () => {
  const { DatabaseSync } = await import("node:sqlite");
  const raw = new DatabaseSync(":memory:");
  const DB = {
    prepare(sql) {
      const query = (...args) => ({
        first: () => raw.prepare(sql).get(...args),
        all: () => ({ results: raw.prepare(sql).all(...args) }),
        run: () => raw.prepare(sql).run(...args),
      });
      return { ...query(), bind: query };
    },
    batch: statements => statements.map(s => s.run()),
  };
  const get = async (worker, token) => {
    const url = new URL("https://example.org/v1/testers" + (token ? "/me" : ""));
    const headers = token ? { authorization: "Bearer " + token.repeat(32) } : {};
    const res = await worker.handleTesters(new Request(url, { headers }), { DB }, url);
    assert.equal(res.status, 200);
    return res.json();
  };
  // Create a legacy database, then simulate a new worker starting twice.
  await get(testers);
  raw.exec("DROP TABLE uji_founding");
  const start = key => import(`data:text/javascript;base64,${Buffer.from(compiled).toString("base64")}#${key}`);
  const person = (key, points, status) => {
    raw.prepare("INSERT INTO uji_people (id,name,contact,points,created_at) VALUES (?,?,?,?,datetime('now'))")
      .run(key, key, key + "@example.org", points);
    raw.prepare("INSERT INTO uji_sessions (token,person_id,created_at) VALUES (?,?,datetime('now'))").run(key.repeat(32), key);
    if (status) raw.prepare("INSERT INTO uji_reports (id,person_id,device,summary,detail,image_type,status,created_at) VALUES (?,?,'android','title','text',NULL,?,datetime('now'))")
      .run(key, key, status);
    if (status === "verified") raw.prepare("INSERT INTO uji_credits VALUES (?,?,datetime('now'))").run(key, key);
  };
  person("A", 12, "verified");
  person("B", 0, "pending");
  person("C", 1, null);
  const first = await start(1);
  assert.deepEqual(await get(first), { names: ["A"], foundingNames: ["A"] });
  assert.equal((await get(first, "B")).founding, true);
  assert.equal((await get(first, "C")).founding, false);
  person("D", 1, "verified");
  const second = await start(2);
  assert.deepEqual(await get(second), { names: ["A", "D"], foundingNames: ["A"] });
  assert.equal((await get(second, "A")).points, 12);
  assert.equal((await get(second, "A")).founding, true);
  assert.equal((await get(second, "D")).founding, false);
  raw.close();
});

test("manual withdrawals reserve approved IDR, protect destinations and release once", async () => {
  const { DatabaseSync } = await import("node:sqlite");
  const raw = new DatabaseSync(":memory:");
  const worker = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString("base64")}#payout`);
  const DB = {
    prepare(sql) {
      const bind = (...args) => ({
        first: () => raw.prepare(sql).get(...args),
        all: () => ({ results: raw.prepare(sql).all(...args) }),
        run: () => ({ meta: raw.prepare(sql).run(...args) }),
      });
      return { ...bind(), bind };
    },
    batch: statements => statements.map(stmt => stmt.run()),
  };
  const env = { DB, PARTNER_PAYOUT_KEY: "1a".repeat(32) };
  const call = async (who, body, otp = false) => {
    const url = new URL("https://example.org/v1/testers/" + (body ? "payout" : "me"));
    const req = new Request(url, {
      method: body ? "POST" : "GET",
      headers: { authorization: "Bearer " + who.repeat(32), "x-uji-stepup": otp ? "K".repeat(24) : "" },
      body: body && JSON.stringify(body),
    });
    const res = await worker.handleTesters(req, env, url);
    return { status: res.status, ...await res.json() };
  };
  assert.equal((await call("A")).status, 401);
  const password = "test-password";
  const hash = await worker.hashPassword(password, new Uint8Array(16));
  raw.prepare(`INSERT INTO uji_people (id,name,contact,pass_hash,pass_salt,created_at)
    VALUES ('a','Partner','partner@example.org',?,?,'now')`).run(hash, "00".repeat(16));
  raw.exec(`INSERT INTO uji_people (id,name,contact,created_at) VALUES ('b','Other','other@example.org','now');
    INSERT INTO uji_promos VALUES ('KR-ABC234','a','now');
    INSERT INTO partner_refs VALUES ('buyer','a',1);
    INSERT INTO partner_orders(store,order_id,buyer,product,purchased,state,commission)
      VALUES('play','order','buyer','hapus_iklan',2,'approved',125000);
    INSERT INTO uji_admin_stepups VALUES ('${"K".repeat(24)}','owner',datetime('now'))`);
  for (const [k, who] of [["A","a"],["B","b"],["O","owner"]]) {
    raw.prepare("INSERT INTO uji_sessions (token,person_id,created_at) VALUES (?,?,datetime('now'))").run(k.repeat(32), who);
  }
  const id = crypto.randomUUID();
  const input = { id, action: "request", amount: 50000, method: "bank", number: "0012345678",
    holder: "Sari Example", provider: "Bank Test", adult: true, password };
  for (const v of [{amount:49999},{amount:50000.5},{adult:false},{number:"12"},{method:"cash"}]) {
    assert.equal((await call("A", { ...input,...v })).status, 400);
  }
  assert.equal((await call("A", { ...input,password:"wrong-pass" })).status, 403);
  assert.equal((await call("A", { ...input,amount:125001 })).status, 409);
  assert.equal((await call("A", input)).status, 200);
  raw.exec("DELETE FROM uji_rate_limits");
  assert.equal((await call("A", { ...input, id:crypto.randomUUID() })).status, 409);
  assert.deepEqual((await call("A")).payout.balance, { available:75000, shortfall:0, held:50000, paid:0 });
  for (const who of ["A","O","B"]) assert.ok(!JSON.stringify(await call(who)).includes(input.number));
  assert.ok(!raw.prepare("SELECT destination FROM partner_payouts").get().destination.includes(input.holder));
  assert.equal((await call("B", { id, action:"cancel" })).status, 409);
  const start = { id, action:"start", verified:true };
  assert.equal((await call("A", start, true)).status, 403);
  assert.equal((await call("O", start)).error, "step_up");
  raw.exec("UPDATE partner_orders SET state='reversed'");
  assert.equal((await call("O", start, true)).status, 409);
  raw.exec("UPDATE partner_orders SET state='approved'");
  assert.equal((await call("O", start, true)).number, input.number);
  assert.equal((await call("O", start, true)).status, 409);
  assert.equal((await call("A", { id, action:"cancel" })).status, 409);
  const proof = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=";
  const paid = { id, action:"paid", confirmed:true, reference:"BANK-001", proof };
  assert.equal((await call("O", { ...paid, proof:"data:text/html;base64,dGVzdA==" }, true)).status, 400);
  assert.equal((await call("O", paid, true)).status, 200);
  assert.equal((await call("O", paid, true)).status, 409);
  assert.equal((await call("B", { id, action:"proof" })).status, 404);
  assert.equal((await call("A", { id, action:"proof" })).proof, proof);
  assert.equal(raw.prepare("SELECT destination FROM partner_payouts").get().destination, null);
  const wallet = { ...input, id:crypto.randomUUID(), amount:75000, method:"wallet", number:"081234567890", provider:"Wallet" };
  assert.equal((await call("A", wallet)).status, 200);
  assert.equal((await call("A", { id:wallet.id, action:"cancel" })).status, 200);
  assert.equal((await call("A", wallet)).status, 409);
  wallet.id = crypto.randomUUID();
  assert.equal((await call("A", wallet)).status, 200);
  assert.equal((await call("O", { ...start,id:wallet.id }, true)).number, wallet.number);
  assert.equal((await call("O", { ...paid,id:wallet.id }, true)).status, 409);
  assert.equal((await call("O", { id:wallet.id,action:"reject",reason:"Invalid recipient",confirmed:true }, true)).status, 200);
  assert.deepEqual((await call("A")).payout.balance, { available:75000, shortfall:0, held:0, paid:50000 });
  raw.exec("UPDATE partner_orders SET state='reversed'");
  assert.equal((await call("A")).payout.balance.shortfall,50000);
  raw.close();
});

test("a signed-in tester can rename; guests and blank names cannot", async () => {
  const { DatabaseSync } = await import("node:sqlite");
  const raw = new DatabaseSync(":memory:");
  const worker = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString("base64")}#rename`);
  const DB = {
    prepare(sql) {
      const bind = (...args) => ({
        first: () => raw.prepare(sql).get(...args),
        all: () => ({ results: raw.prepare(sql).all(...args) }),
        run: () => ({ meta: raw.prepare(sql).run(...args) }),
      });
      return { ...bind(), bind };
    },
    batch: statements => statements.map(stmt => stmt.run()),
  };
  const env = { DB };
  const url = new URL("https://example.org/v1/testers/name");
  const call = async (who, body) => {
    const headers = { "content-type": "application/json" };
    if (who) headers.authorization = "Bearer " + who.repeat(32);
    const res = await worker.handleTesters(new Request(url, { method: "POST", headers, body: JSON.stringify(body) }), env, url);
    return { status: res.status, ...await res.json() };
  };
  assert.equal((await call("", { name: "Nobody" })).status, 401);
  raw.exec(`INSERT INTO uji_people (id,name,contact,created_at) VALUES ('a','Sari','sari@example.org','now')`);
  raw.prepare("INSERT INTO uji_sessions (token,person_id,created_at) VALUES (?,?,datetime('now'))").run("A".repeat(32), "a");
  assert.equal((await call("A", { name: "   " })).status, 400);
  const out = await call("A", { name: "  Sari   Wulan " });
  assert.equal(out.status, 200);
  assert.equal(out.name, "Sari Wulan");
  assert.equal(raw.prepare("SELECT name FROM uji_people WHERE id = 'a'").get().name, "Sari Wulan");
});

test("a site sign-in lasts while it is used, up to 90 days", async () => {
  const { DatabaseSync } = await import("node:sqlite");
  const raw = new DatabaseSync(":memory:");
  const worker = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString("base64")}#idle`);
  const DB = {
    prepare(sql) {
      const bind = (...args) => ({
        first: () => raw.prepare(sql).get(...args),
        all: () => ({ results: raw.prepare(sql).all(...args) }),
        run: () => ({ meta: raw.prepare(sql).run(...args) }),
      });
      return { ...bind(), bind };
    },
    batch: statements => statements.map(stmt => stmt.run()),
  };
  const env = { DB };
  const url = new URL("https://example.org/v1/testers/name");
  const call = async (who) => {
    const headers = { "content-type": "application/json", authorization: "Bearer " + who.repeat(32) };
    const res = await worker.handleTesters(new Request(url, { method: "POST", headers, body: JSON.stringify({ name: "Sari" }) }), env, url);
    return res.status;
  };
  assert.equal(await call("Z"), 401); // creates the schema
  const session = (who, created, seen) => {
    raw.exec(`INSERT INTO uji_people (id,name,contact,created_at) VALUES ('${who}','${who}','${who}@example.org','now')`);
    raw.prepare(`INSERT INTO uji_sessions (token,person_id,created_at,seen_at)
      VALUES (?,?,datetime('now', ?),${seen ? "datetime('now', ?)" : "NULL"})`)
      .run(...[who.repeat(32), who, created, ...(seen ? [seen] : [])]);
  };
  session("A", "-10 days");
  session("B", "-40 days", "-2 days");
  session("C", "-40 days");
  session("D", "-91 days", "-1 hours");
  const seen = (who) => raw.prepare("SELECT seen_at FROM uji_sessions WHERE token = ?").get(who.repeat(32))?.seen_at;
  assert.equal(await call("A"), 200);
  assert.ok(seen("A"), "use moves seen_at");
  assert.equal(await call("B"), 200, "used within 30 days");
  assert.equal(await call("C"), 401, "unused for 40 days");
  assert.equal(await call("D"), 401, "past the 90-day limit");
  const quiet = console.error;
  console.error = () => {};
  try { await worker.cleanUpTesters(env); } finally { console.error = quiet; }
  const left = raw.prepare("SELECT person_id FROM uji_sessions ORDER BY person_id").all().map(r => r.person_id);
  assert.deepEqual(left, ["A", "B"]);
});

test("public launch guards: legacy accounts, floods, renames and the public list", async () => {
  const { DatabaseSync } = await import("node:sqlite");
  const raw = new DatabaseSync(":memory:");
  const worker = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString("base64")}#launch`);
  const DB = {
    prepare(sql) {
      const bind = (...args) => ({
        first: () => raw.prepare(sql).get(...args),
        all: () => ({ results: raw.prepare(sql).all(...args) }),
        run: () => ({ meta: raw.prepare(sql).run(...args) }),
      });
      return { ...bind(), bind };
    },
    batch: statements => statements.map(stmt => stmt.run()),
  };
  const ADMIN = "admin-token-for-tests";
  const env = { DB, ADMIN_TOKEN: ADMIN };
  let ip = 0;
  const call = async (path, body, auth) => {
    const url = new URL("https://example.org/v1/testers/" + path);
    const headers = { "content-type": "application/json", "cf-connecting-ip": "10.0.0." + (ip++ % 200) };
    if (auth) headers.authorization = "Bearer " + auth;
    const res = await worker.handleTesters(new Request(url, { method: "POST", headers, body: JSON.stringify(body) }), env, url);
    return { ...await res.json(), status: res.status };
  };
  const report = (extra, auth) => call("reports", {
    name: "Sari", contact: "sari@example.org", device: "android", phone_brand: "Pixel", phone_model: "9a",
    summary: "Board freezes", detail: "After the third move", password: "long-enough", password_confirm: "long-enough", ...extra,
  }, auth);

  // Warm the schema, then plant a legacy account that never had a password.
  await call("name", { name: "x" });
  raw.exec(`INSERT INTO uji_people (id,name,contact,points,role,created_at) VALUES ('old','Old','old@example.org',0,'user','now')`);
  const claim = await report({ contact: "old@example.org" });
  assert.equal(claim.status, 401);
  assert.equal(claim.error, "reset_needed");
  assert.equal(raw.prepare("SELECT pass_hash FROM uji_people WHERE id='old'").get().pass_hash, null);
  assert.equal((await call("promo", { name: "Old", contact: "old@example.org", password: "long-enough" })).error, "reset_needed");

  // A new tester; ten waiting reports are the most one person can queue.
  const first = await report({});
  assert.equal(first.status, 200);
  const token = first.token;
  raw.exec("DELETE FROM uji_rate_limits");
  for (let i = 1; i < 10; i++) {
    if (i % 5 === 0) raw.exec("DELETE FROM uji_rate_limits");
    assert.equal((await report({}, token)).status, 200);
  }
  raw.exec("DELETE FROM uji_rate_limits");
  assert.equal((await report({}, token)).error, "too_many_pending");

  // Renames are logged, capped per day, and never rewrite an approved credit.
  const pending = raw.prepare("SELECT id FROM uji_reports WHERE status='pending' ORDER BY id LIMIT 2").all();
  assert.equal((await call("review", { id: pending[0].id, status: "verified", name: "Sari" }, ADMIN)).status, 200);
  assert.equal((await call("name", { name: "Sari W" }, token)).status, 200);
  assert.equal(raw.prepare("SELECT detail FROM uji_admin_audit WHERE action='rename'").get().detail, "Sari");
  assert.deepEqual(raw.prepare("SELECT name FROM uji_credits").all().map(r => r.name), ["Sari"]);
  const stale = await call("review", { id: pending[1].id, status: "verified", name: "Sari" }, ADMIN);
  assert.equal(stale.status, 409);
  assert.equal(stale.error, "renamed");
  assert.equal((await call("name", { name: "Sari X" }, token)).status, 200);
  assert.equal((await call("name", { name: "Sari Y" }, token)).status, 200);
  assert.equal((await call("name", { name: "Sari Z" }, token)).error, "rename_limit");

  // The owner can clear one person's queue and take a name off the public list.
  const all = await call("review", { id: pending[1].id, status: "rejected", all: true }, ADMIN);
  assert.equal(all.count, 9);
  assert.equal(raw.prepare("SELECT COUNT(*) AS n FROM uji_reports WHERE status='pending'").get().n, 0);
  assert.equal((await call("credit/hide", { name: "Sari" }, ADMIN)).status, 200);
  assert.equal(raw.prepare("SELECT COUNT(*) AS n FROM uji_credits").get().n, 0);
  assert.equal(raw.prepare("SELECT points FROM uji_people WHERE contact='sari@example.org'").get().points, 1);
  // Shipping addresses are for the owner alone, not for admins or the admin token.
  assert.equal((await call("merch", { id: crypto.randomUUID(), status: "shipped" }, ADMIN)).error, "owner_only");
});

test("staff can undo a wrong tester link, and only the link they saw", async () => {
  const { DatabaseSync } = await import("node:sqlite");
  const raw = new DatabaseSync(":memory:");
  const worker = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString("base64")}#unlink`);
  const DB = {
    prepare(sql) {
      const bind = (...args) => ({
        first: () => raw.prepare(sql).get(...args),
        all: () => ({ results: raw.prepare(sql).all(...args) }),
        run: () => ({ meta: raw.prepare(sql).run(...args) }),
      });
      return { ...bind(), bind };
    },
    batch: statements => statements.map(stmt => stmt.run()),
  };
  const ADMIN = "admin-token-for-tests";
  const call = async (path, body, auth) => {
    const url = new URL("https://example.org/v1/testers/" + path);
    const headers = { "content-type": "application/json" };
    if (auth) headers.authorization = "Bearer " + auth;
    const init = body ? { method: "POST", headers, body: JSON.stringify(body) } : { headers };
    const res = await worker.handleTesters(new Request(url, init), { DB, ADMIN_TOKEN: ADMIN }, url);
    return { ...await res.json(), status: res.status };
  };
  await call("name", { name: "x" }); // creates the schema
  const session = (token, person) => raw.prepare(
    "INSERT INTO uji_sessions (token, person_id, created_at) VALUES (?, ?, datetime('now'))",
  ).run(token, person);
  raw.exec(`
    INSERT INTO uji_people (id,name,contact,points,role,created_at) VALUES
      ('p','Sari','sari@example.org',3,'user','now'), ('s','Staff','staff@example.org',0,'admin','now');`);
  const staffToken = "S".repeat(32), userToken = "U".repeat(32);
  session(staffToken, "s");
  session(userToken, "p");

  // No game accounts yet: the staff page still loads.
  assert.deepEqual((await call("me", null, staffToken)).links, []);
  raw.exec(`
    CREATE TABLE users (id TEXT PRIMARY KEY, name TEXT NOT NULL, provider TEXT NOT NULL);
    INSERT INTO users VALUES ('wrong','Budi','google');
    INSERT INTO uji_links VALUES ('p','wrong',1000);
    INSERT INTO uji_redemptions VALUES ('r','p','wrong','frame_tester',5,1500);`);
  assert.deepEqual((await call("me", null, staffToken)).links, [
    { contact: "sari@example.org", name: "Sari", game: "Budi", provider: "google", linkedAt: 1000, redeemed: 1 },
  ]);
  assert.equal((await call("me", null, userToken)).links, undefined);

  const body = { contact: "sari@example.org", linkedAt: 1000 };
  const links = () => raw.prepare("SELECT COUNT(*) AS n FROM uji_links").get().n;
  assert.equal((await call("unlink", body)).status, 401);
  assert.equal((await call("unlink", body, userToken)).status, 401);
  assert.equal((await call("unlink", body, staffToken)).error, "step_up");
  assert.equal((await call("unlink", { contact: body.contact }, ADMIN)).error, "incomplete");
  assert.equal((await call("unlink", { ...body, linkedAt: 999 }, ADMIN)).error, "missing");
  assert.equal(links(), 1);

  assert.equal((await call("unlink", body, ADMIN)).status, 200);
  assert.equal(links(), 0);
  assert.equal((await call("unlink", body, ADMIN)).status, 404);
  const audit = raw.prepare("SELECT target, detail FROM uji_admin_audit WHERE action = 'tester_unlink'").all();
  assert.deepEqual(audit.map(a => ({ ...a })), [{ target: "sari@example.org", detail: "wrong · Budi" }]);
  // The ledger stays, so a once-only reward cannot be redeemed again on another account.
  assert.equal(raw.prepare("SELECT COUNT(*) AS n FROM uji_redemptions").get().n, 1);
  assert.equal(raw.prepare("SELECT points FROM uji_people WHERE id = 'p'").get().points, 3);
});

test("limits count by fingerprint only, and old counters are dropped", async () => {
  const { DatabaseSync } = await import("node:sqlite");
  const raw = new DatabaseSync(":memory:");
  const worker = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString("base64")}#limits`);
  const DB = {
    prepare(sql) {
      const bind = (...args) => ({
        first: () => Promise.resolve(raw.prepare(sql).get(...args)),
        all: () => Promise.resolve({ results: raw.prepare(sql).all(...args) }),
        run: () => Promise.resolve({ meta: raw.prepare(sql).run(...args) }),
      });
      return { ...bind(), bind };
    },
    batch: (statements) => Promise.all(statements.map((stmt) => stmt.run())),
  };
  const url = new URL("https://example.org/v1/testers/login");
  const login = async (env, contact, ip = "203.0.113.7") => (await worker.handleTesters(new Request(url, {
    method: "POST", headers: { "cf-connecting-ip": ip }, body: JSON.stringify({ contact, password: "wrong-pass" }),
  }), env, url)).status;
  const keys = () => raw.prepare("SELECT key FROM uji_rate_limits ORDER BY key").all().map((row) => row.key);

  const env = { DB, PARTNER_PAYOUT_KEY: "1a".repeat(32) };
  for (let i = 0; i < 10; i++) assert.notEqual(await login(env, "sari@example.com"), 429);
  assert.equal(await login(env, "sari@example.com"), 429);
  assert.notEqual(await login(env, "budi@example.com", "203.0.113.8"), 429);
  assert.equal(keys().length, 4);
  for (const key of keys()) assert.match(key, /^login(-mail)?:[0-9a-f]{32}$/);

  // Another secret gives other fingerprints, so the table alone does not reveal an address.
  const before = keys();
  raw.exec("DELETE FROM uji_rate_limits");
  await login({ DB, PARTNER_PAYOUT_KEY: "2b".repeat(32) }, "sari@example.com");
  assert.ok(keys().every((key) => !before.includes(key)));

  // Counters written before fingerprints go the same way once their day is over.
  const day = 24 * 60 * 60 * 1000;
  raw.exec("DELETE FROM uji_rate_limits");
  raw.prepare("INSERT INTO uji_rate_limits VALUES ('login:203.0.113.7', ?, 3), ('rename:now', ?, 1)")
    .run(Date.now() - day - 1000, Date.now() - day + 60_000);
  await worker.cleanUpTesters(env);
  assert.deepEqual(keys(), ["rename:now"]);
  raw.close();
});

test("a report keeps up to four pictures, and an older table learns how many", async () => {
  const { DatabaseSync } = await import("node:sqlite");
  const raw = new DatabaseSync(":memory:");
  const worker = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString("base64")}#shots`);
  const DB = {
    prepare(sql) {
      const bind = (...args) => ({
        first: () => raw.prepare(sql).get(...args),
        all: () => ({ results: raw.prepare(sql).all(...args) }),
        run: () => ({ meta: raw.prepare(sql).run(...args) }),
      });
      return { ...bind(), bind };
    },
    batch: (statements) => statements.map((stmt) => stmt.run()),
  };
  const ADMIN = "admin-token-for-shots";
  const env = { DB, ADMIN_TOKEN: ADMIN };
  raw.exec(`CREATE TABLE uji_reports (
    id TEXT PRIMARY KEY, person_id TEXT NOT NULL, device TEXT NOT NULL,
    summary TEXT NOT NULL, detail TEXT NOT NULL, image_type TEXT,
    status TEXT NOT NULL, created_at TEXT NOT NULL)`);
  raw.prepare(`INSERT INTO uji_reports (id, person_id, device, summary, detail, image_type, status, created_at)
    VALUES ('AAAAAAAA', 'old', 'android', 't', 'd', 'image/png', 'pending', 'now')`).run();
  raw.prepare(`INSERT INTO uji_reports (id, person_id, device, summary, detail, image_type, status, created_at)
    VALUES ('BBBBBBBB', 'old', 'android', 't', 'd', NULL, 'pending', 'now')`).run();

  const wake = new URL("https://example.org/v1/testers");
  assert.equal((await worker.handleTesters(new Request(wake), env, wake)).status, 200);
  assert.equal(raw.prepare("SELECT image_count FROM uji_reports WHERE id = 'AAAAAAAA'").get().image_count, 1);
  assert.equal(raw.prepare("SELECT image_count FROM uji_reports WHERE id = 'BBBBBBBB'").get().image_count, 0);

  const png = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==", "base64");
  const jpeg = Uint8Array.from([0xff, 0xd8, 0xff, 0xd9]);
  const pngFile = (name) => new File([png], name, { type: "image/png" });
  const post = async (files, contact = "sari@example.org") => {
    const form = new FormData();
    const fields = {
      name: "Sari", contact, device: "android", phone_brand: "Pixel", phone_model: "9a",
      summary: "Board freezes", detail: "After the third move", password: "long-enough", password_confirm: "long-enough",
    };
    for (const [key, value] of Object.entries(fields)) form.set(key, value);
    for (const file of files) form.append("shot", file);
    const url = new URL("https://example.org/v1/testers/reports");
    const res = await worker.handleTesters(new Request(url, {
      method: "POST", headers: { "cf-connecting-ip": "203.0.113.40" }, body: form,
    }), env, url);
    return { http: res.status, ...(await res.json()) };
  };

  const sent = await post([pngFile("a.png"), new File([jpeg], "b.jpg", { type: "image/jpeg" })]);
  assert.equal(sent.http, 200);
  const row = raw.prepare("SELECT image_type, image_count FROM uji_reports WHERE id = ?").get(sent.id);
  assert.equal(row.image_type, "image/png");
  assert.equal(row.image_count, 2);
  assert.equal(raw.prepare("SELECT mime FROM uji_shots WHERE report_id = ?").get(sent.id).mime, "image/png");
  assert.equal(raw.prepare("SELECT n, mime FROM uji_shot_extra WHERE report_id = ?").get(sent.id).mime, "image/jpeg");

  const shot = async (n) => {
    const url = new URL("https://example.org/v1/testers/shot?id=" + sent.id + (n == null ? "" : "&n=" + n));
    return worker.handleTesters(new Request(url, { headers: { authorization: "Bearer " + ADMIN } }), env, url);
  };
  const first = await shot();
  assert.equal(first.headers.get("content-type"), "image/png");
  assert.equal(new Uint8Array(await first.arrayBuffer())[0], 0x89);
  const second = await shot(1);
  assert.equal(second.headers.get("content-type"), "image/jpeg");
  assert.equal(new Uint8Array(await second.arrayBuffer())[0], 0xff);
  assert.equal((await shot(2)).status, 404);
  assert.equal((await shot("nope")).status, 400);
  const hidden = new URL("https://example.org/v1/testers/shot?id=" + sent.id);
  assert.equal((await worker.handleTesters(new Request(hidden), env, hidden)).status, 401);

  assert.equal((await post(Array.from({ length: 5 }, (_, i) => pngFile(i + ".png")), "lima@example.org")).error, "shot_count");
  assert.equal((await post([new File(["hello"], "a.txt", { type: "text/plain" })], "teks@example.org")).error, "shot_type");
  const big = new Uint8Array(1_500_001);
  big[0] = 0x89; big[1] = 0x50; big[2] = 0x4e; big[3] = 0x47;
  assert.equal((await post([new File([big], "big.png", { type: "image/png" })], "besar@example.org")).error, "shot_large");
  const half = new Uint8Array(800_000);
  half.set(png.subarray(0, 8), 0);
  assert.equal((await post([
    new File([half], "one.png", { type: "image/png" }),
    new File([half], "two.png", { type: "image/png" }),
  ], "penuh@example.org")).error, "shot_large");
  raw.close();
});

test("the owner digest is sent only when something is new", async () => {
  const { DatabaseSync } = await import("node:sqlite");
  const raw = new DatabaseSync(":memory:");
  const worker = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString("base64")}#digest`);
  const DB = {
    prepare(sql) {
      const bind = (...args) => ({
        first: () => raw.prepare(sql).get(...args) ?? null,
        all: () => ({ results: raw.prepare(sql).all(...args) }),
        run: () => ({ meta: raw.prepare(sql).run(...args) }),
      });
      return { ...bind(), bind };
    },
    batch: statements => statements.map(stmt => stmt.run()),
  };
  const sent = [];
  const env = {
    DB, OWNER_EMAIL: "owner@example.org", EMAIL_FROM: "uji@example.org",
    EMAIL: { send: async (message) => { sent.push(message); } },
  };
  const credits = new URL("https://example.org/v1/testers");
  assert.equal((await worker.handleTesters(new Request(credits), env, credits)).status, 200);

  const quiet = Date.now();
  await worker.sendOwnerReport(env, quiet);
  assert.equal(sent.length, 0);
  assert.equal(raw.prepare("SELECT at_ms FROM uji_owner_report WHERE id = 1").get().at_ms, quiet);

  raw.exec(`INSERT INTO uji_people (id,name,contact,created_at) VALUES ('a','Sari','sari@example.org','now')`);
  const later = quiet + 2000;
  const stamp = new Date(later).toISOString().slice(0, 19).replace("T", " ");
  raw.prepare(`INSERT INTO uji_promos (code, person_id, created_at) VALUES ('KR-ABC234', 'a', ?)`).run(stamp);
  await worker.sendOwnerReport(env, later + 1000);
  assert.equal(sent.length, 1);
  assert.equal(sent[0].subject, "Laporan harian Krida");
  assert.match(sent[0].text, /KR-ABC234/);
  assert.match(sent[0].text, /sari@example.org/);

  await worker.sendOwnerReport(env, later + 2000);
  assert.equal(sent.length, 1);

  raw.prepare(`INSERT INTO uji_reports (id, person_id, device, summary, detail, status, created_at)
    VALUES ('r1', 'a', 'android', 'Papan <b>macet', 'Setelah langkah ketiga', 'pending', ?)`).run(
    new Date(later + 3000).toISOString().slice(0, 19).replace("T", " "),
  );
  await worker.sendOwnerReport(env, later + 4000);
  assert.equal(sent.length, 2);
  assert.match(sent[1].text, /Papan <b>macet/);
  assert.match(sent[1].text, /Masih menunggu\n- Laporan uji: 1/);
  assert.match(sent[1].html, /Papan &lt;b&gt;macet/);
  assert.doesNotMatch(sent[1].html, /<b>|<a /);
  assert.doesNotMatch(sent[1].text, /https?:/);

  await worker.tellOwner(env, "Pesanan merch baru", { main: "Sari <i>", sub: "mug" }, "/merch/");
  assert.equal(sent[2].text, "Pesanan merch baru\n\nSari <i> · mug\n\nhttps://krida.ardeman.com/merch/");
  assert.match(sent[2].html, /Sari &lt;i&gt;/);
  for (const mail of sent) assert.match(mail.html, /<img src="https:\/\/krida\.ardeman\.com\/apple-touch-icon\.png"[^>]* alt="Krida"/);
  assert.match(sent[2].html, /href="https:\/\/krida\.ardeman\.com\/merch\/"/);

  const mime = worker.mailMime("a@example.org", "b@example.org", "Halo", "teks é", "<p>é</p>");
  const parts = mime.split(/--krida-[0-9a-f-]+(?:--)?\r\n/).slice(1, 3)
    .map((part) => Buffer.from(part.split("\r\n\r\n")[1], "base64").toString());
  assert.deepEqual(parts, ["teks é", "<p>é</p>"]);
  const plain = worker.mailMime("a@example.org", "b@example.org", "Halo", "teks é");
  assert.match(plain, /Content-Type: text\/plain/);
  assert.equal(Buffer.from(plain.split("\r\n\r\n")[1], "base64").toString(), "teks é");
  raw.close();
});
