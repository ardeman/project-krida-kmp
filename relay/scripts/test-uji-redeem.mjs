import { test } from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { DatabaseSync } from "node:sqlite";
import ts from "typescript";

const source = await readFile(new URL("../src/uji-redeem.ts", import.meta.url), "utf8");
const compiled = ts.transpileModule(source, {
  compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ES2022 },
}).outputText;
const uji = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString("base64")}`);

/** A D1-shaped wrapper over in-memory SQLite; batch runs as one transaction. */
function freshDb() {
  const raw = new DatabaseSync(":memory:");
  raw.exec(`
    CREATE TABLE users (id TEXT PRIMARY KEY, name TEXT NOT NULL);
    CREATE TABLE uji_reports (id TEXT PRIMARY KEY, person_id TEXT NOT NULL, status TEXT NOT NULL);
    CREATE TABLE progress (user_id TEXT PRIMARY KEY, snapshot TEXT NOT NULL, updated_at INTEGER NOT NULL);
    CREATE TABLE progress_grants (user_id TEXT NOT NULL, grant_key TEXT NOT NULL, created_at INTEGER NOT NULL,
      PRIMARY KEY (user_id, grant_key));
    CREATE TABLE cosmetics (user_id TEXT PRIMARY KEY, snapshot TEXT NOT NULL, updated_at INTEGER NOT NULL);
  `);
  for (const sql of uji.UJI_REDEEM_SCHEMA) raw.exec(sql);
  const stmt = (sql, args = []) => ({
    bind: (...a) => stmt(sql, a),
    first: async () => raw.prepare(sql).get(...args) ?? null,
    all: async () => ({ results: raw.prepare(sql).all(...args) }),
    run: async () => raw.prepare(sql).run(...args),
    _run: () => raw.prepare(sql).run(...args),
  });
  const db = {
    prepare: (sql) => stmt(sql),
    batch: async (list) => {
      raw.exec("BEGIN");
      try {
        const out = list.map((s) => s._run());
        raw.exec("COMMIT");
        return out;
      } catch (e) {
        raw.exec("ROLLBACK");
        throw e;
      }
    },
  };
  return { raw, db };
}

function seed(raw, person, verified, other = 0) {
  for (let i = 0; i < verified; i++) {
    raw.prepare("INSERT INTO uji_reports VALUES (?, ?, 'verified')").run(`${person}-v${i}`, person);
  }
  for (let i = 0; i < other; i++) {
    raw.prepare("INSERT INTO uji_reports VALUES (?, ?, 'pending')").run(`${person}-p${i}`, person);
  }
}

test("link codes are 8 unambiguous characters and typing is forgiving", () => {
  assert.match(uji.linkCode(), /^[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{8}$/);
  assert.equal(uji.cleanLinkCode(" abcd-efgh "), "ABCDEFGH");
  assert.equal(uji.cleanLinkCode("ABCDEFG0"), "");
  assert.equal(uji.cleanLinkCode("short"), "");
});

test("a code links one tester to one game account, once, before it expires", async () => {
  const { raw, db } = freshDb();
  raw.prepare("INSERT INTO users VALUES ('u1', 'Sari'), ('u2', 'Budi')").run();
  const now = 1_000_000;
  const first = await uji.issueLinkCode(db, "u1", now);
  assert.equal(first.linked, false);
  assert.equal(first.expiresIn, 600);

  // Expired codes fail.
  assert.deepEqual(await uji.redeemLinkCode(db, "pA", first.code, now + uji.LINK_CODE_MS + 1),
    { ok: false, error: "bad_code" });
  // A new code replaces the old one.
  const second = await uji.issueLinkCode(db, "u1", now);
  assert.deepEqual(await uji.redeemLinkCode(db, "pA", first.code, now), { ok: false, error: "bad_code" });
  assert.deepEqual(await uji.redeemLinkCode(db, "pA", second.code, now), { ok: true, name: "Sari" });
  // Single use, and the game now reports the link instead of a code.
  assert.deepEqual(await uji.redeemLinkCode(db, "pB", second.code, now), { ok: false, error: "bad_code" });
  assert.deepEqual(await uji.issueLinkCode(db, "u1", now), { code: "", expiresIn: 0, linked: true });

  // A linked tester cannot take a second game account.
  const other = await uji.issueLinkCode(db, "u2", now);
  assert.deepEqual(await uji.redeemLinkCode(db, "pA", other.code, now), { ok: false, error: "already_linked" });
  assert.deepEqual(await uji.redeemLinkCode(db, "pB", other.code, now), { ok: true, name: "Budi" });
});

test("only verified report points are spendable, and spending never touches lifetime points", async () => {
  const { raw, db } = freshDb();
  raw.prepare("INSERT INTO users VALUES ('u1', 'Sari')").run();
  seed(raw, "pA", 3, 4);
  let view = await uji.rewardsView(db, "pA");
  assert.equal(view.balance, 3);
  assert.equal(view.linked, null);
  assert.deepEqual(await uji.redeem(db, "pA", "stars_50"), { ok: false, error: "not_linked" });

  const { code } = await uji.issueLinkCode(db, "u1");
  await uji.redeemLinkCode(db, "pA", code);
  assert.deepEqual((await uji.redeem(db, "pA", "stars_50")), { ok: true, reward: "stars_50", balance: 1 });
  assert.equal(JSON.parse(raw.prepare("SELECT snapshot FROM progress WHERE user_id = 'u1'").get().snapshot).stars, 50);
  assert.equal(raw.prepare("SELECT COUNT(*) AS n FROM progress_grants WHERE user_id = 'u1'").get().n, 1);

  // 1 point left: neither reward goes through, and nothing is granted.
  assert.deepEqual(await uji.redeem(db, "pA", "stars_50"), { ok: false, error: "insufficient_points" });
  assert.deepEqual(await uji.redeem(db, "pA", "frame_tester"), { ok: false, error: "insufficient_points" });
  assert.equal(JSON.parse(raw.prepare("SELECT snapshot FROM progress WHERE user_id = 'u1'").get().snapshot).stars, 50);
  assert.equal(raw.prepare("SELECT COUNT(*) AS n FROM cosmetics").get().n, 0);
  assert.deepEqual(await uji.redeem(db, "pA", "cash"), { ok: false, error: "bad_reward" });
  assert.deepEqual(await uji.redeem(db, "pA", "__proto__"), { ok: false, error: "bad_reward" });
  view = await uji.rewardsView(db, "pA");
  assert.equal(view.balance, 1);
  assert.deepEqual(view.linked, { name: "Sari" });
});

test("stars add to an existing snapshot without losing other fields", async () => {
  const { raw, db } = freshDb();
  raw.prepare("INSERT INTO users VALUES ('u1', 'Sari')").run();
  raw.prepare("INSERT INTO progress VALUES ('u1', ?, 0)").run(JSON.stringify({ totalXp: 120, stars: 7, streak: 3 }));
  seed(raw, "pA", 2);
  const { code } = await uji.issueLinkCode(db, "u1");
  await uji.redeemLinkCode(db, "pA", code);
  assert.equal((await uji.redeem(db, "pA", "stars_50")).ok, true);
  assert.deepEqual(JSON.parse(raw.prepare("SELECT snapshot FROM progress WHERE user_id = 'u1'").get().snapshot),
    { totalXp: 120, stars: 57, streak: 3 });
});

test("the tester frame is added to owned once per tester and per game account", async () => {
  const { raw, db } = freshDb();
  raw.prepare("INSERT INTO users VALUES ('u1', 'Sari')").run();
  raw.prepare("INSERT INTO cosmetics VALUES ('u1', ?, 0)").run(JSON.stringify({
    owned: ["frame_gold"], equipped: { frame: "frame_gold" },
  }));
  seed(raw, "pA", 12);
  const { code } = await uji.issueLinkCode(db, "u1");
  await uji.redeemLinkCode(db, "pA", code);
  assert.deepEqual(await uji.redeem(db, "pA", "frame_tester"), { ok: true, reward: "frame_tester", balance: 7 });
  assert.deepEqual(JSON.parse(raw.prepare("SELECT snapshot FROM cosmetics WHERE user_id = 'u1'").get().snapshot), {
    owned: ["frame_gold", "frame_tester"], equipped: { frame: "frame_gold" },
  });
  assert.deepEqual(await uji.redeem(db, "pA", "frame_tester"), { ok: false, error: "already_redeemed" });
  assert.equal((await uji.rewardsView(db, "pA")).balance, 7);
  const view = await uji.rewardsView(db, "pA");
  assert.deepEqual(view.rewards.find((r) => r.id === "frame_tester"), { id: "frame_tester", cost: 5, available: false });

  // A fresh game account with no cosmetics row gets one.
  raw.prepare("DELETE FROM uji_links").run();
  raw.prepare("DELETE FROM cosmetics").run();
  raw.prepare("INSERT INTO users VALUES ('u2', 'Budi')").run();
  seed(raw, "pB", 5);
  const next = await uji.issueLinkCode(db, "u2");
  await uji.redeemLinkCode(db, "pB", next.code);
  assert.equal((await uji.redeem(db, "pB", "frame_tester")).ok, true);
  assert.deepEqual(JSON.parse(raw.prepare("SELECT snapshot FROM cosmetics WHERE user_id = 'u2'").get().snapshot).owned,
    ["frame_tester"]);
});

test("two redeems at once cannot spend the same points twice", async () => {
  const { raw, db } = freshDb();
  raw.prepare("INSERT INTO users VALUES ('u1', 'Sari')").run();
  seed(raw, "pA", 3);
  const { code } = await uji.issueLinkCode(db, "u1");
  await uji.redeemLinkCode(db, "pA", code);
  const results = await Promise.all([uji.redeem(db, "pA", "stars_50"), uji.redeem(db, "pA", "stars_50")]);
  assert.deepEqual(results.map((r) => r.ok).sort(), [false, true]);
  assert.equal(JSON.parse(raw.prepare("SELECT snapshot FROM progress WHERE user_id = 'u1'").get().snapshot).stars, 50);
  assert.equal((await uji.rewardsView(db, "pA")).balance, 1);
});
