/** Stars for inviting friends, through the real game routes where the payment happens. */
import assert from "node:assert/strict";
import { test } from "node:test";
import { relay } from "./account-relay.mjs";
import * as invite from "../src/invite-stars.ts";
import { staffPromos } from "../src/partner.ts";

const DAY = 86_400_000;
const now = Date.now();
const rows = (raw, sql, ...args) => raw.prepare(sql).all(...args).map((r) => ({ ...r }));

/** Same database as the routes, as the D1 object that the functions take. */
function d1(raw) {
  const stmt = (sql, args = []) => ({
    bind: (...a) => stmt(sql, a),
    first: async () => raw.prepare(sql).get(...args) ?? null,
    all: async () => ({ results: raw.prepare(sql).all(...args) }),
    now: () => ({ meta: { changes: Number(raw.prepare(sql).run(...args).changes) } }),
    run: async () => stmt(sql, args).now(),
  });
  return {
    prepare: (sql) => stmt(sql),
    batch: async (list) => {
      raw.exec("BEGIN");
      try { const out = list.map((s) => s.now()); raw.exec("COMMIT"); return out; } catch (e) { raw.exec("ROLLBACK"); throw e; }
    },
  };
}

async function setup() {
  const { raw, call } = await relay();
  raw.exec(`CREATE TABLE uji_people (id TEXT PRIMARY KEY, name TEXT, contact TEXT, points INTEGER);
    INSERT INTO uji_people VALUES ('p', 'P', 'p@example.org', 0);
    INSERT INTO uji_promos VALUES ('KR-ABC234', 'p', '2026-01-01');
    INSERT INTO users (id, provider, sub, name, created_at) VALUES ('host', 'google', 'h', 'H', 0)`);
  return { raw, call, db: d1(raw), link: () => raw.prepare("INSERT INTO uji_links VALUES ('p', 'host', 1)").run() };
}
const stars = (raw, id) => JSON.parse(raw.prepare("SELECT snapshot FROM progress WHERE user_id = ?").get(id)?.snapshot ?? '{"stars":0}').stars;
const play = (call, n = 1) => call("POST", "/v1/progress/grant", { key: `finish:ludo:game-00000${n}`, xp: 25, stars: 5 });

test("the third day pays both sides once, through a finished game", async () => {
  const { raw, call, link } = await setup();
  link();
  // The real clock runs here, so the code was entered five days ago, or on the launch date.
  const joined = Math.max(invite.INVITE_STARS_FROM, now - 5 * DAY);
  raw.prepare("UPDATE users SET created_at = ? WHERE id = 'u'").run(joined);
  raw.prepare("INSERT INTO partner_refs VALUES ('u', 'p', ?)").run(joined);
  for (const [i, t] of [joined + 1000, joined + 2000].entries()) {
    raw.prepare("INSERT INTO progress_grants VALUES ('u', ?, ?)").run(`finish:ludo:same-day${i}`, t);
  }
  assert.equal((await play(call, 1)).data.stars, 5, "not three days yet");
  const db = d1(raw);
  raw.prepare("INSERT INTO progress_grants VALUES ('u', 'finish:ludo:second-day', ?)").run(joined + DAY);
  raw.prepare("INSERT INTO progress_grants VALUES ('u', 'finish:ludo:third-day0', ?)").run(joined + 2 * DAY);
  const out = await play(call, 2);
  assert.equal(out.data.stars, 5 + 5 + 30, "the game's answer already has the bonus");
  assert.equal(stars(raw, "host"), 50);
  await play(call, 3);
  assert.equal(stars(raw, "u"), 45);
  assert.equal(stars(raw, "host"), 50);
  assert.equal(await invite.settleFriend(db, "u"), false);
  assert.deepEqual(rows(raw, "SELECT user_id, amount FROM star_log WHERE kind = 'invite' ORDER BY amount"),
    [{ user_id: "u", amount: 30 }, { user_id: "host", amount: 50 }]);
});

/** From here the clock is passed in, well after the launch date. */
const T = invite.INVITE_STARS_FROM + 60 * DAY;
function pal(raw, id, days, { joined = T - 10 * DAY, created = joined, partner = "p" } = {}) {
  raw.prepare("INSERT INTO users (id, provider, sub, name, created_at) VALUES (?, 'apple', ?, ?, ?)").run(id, id, id, created);
  raw.prepare("INSERT INTO partner_refs VALUES (?, ?, ?)").run(id, partner, joined);
  days.forEach((d, i) => raw.prepare("INSERT INTO progress_grants VALUES (?, ?, ?)").run(id, `finish:ludo:d${i}0000000`, joined + d * DAY));
}

test("who does not count", async () => {
  const { raw, db, link } = await setup();
  link();
  pal(raw, "twodays", [0, 0.1, 1]);
  pal(raw, "before", [-2, -1, 1, 2]);
  pal(raw, "oldaccount", [0, 1, 2], { created: T - 18 * DAY });
  pal(raw, "expired", [0, 1, 2], { joined: T - 31 * DAY });
  pal(raw, "prelaunch", [0, 1, 2], { joined: invite.INVITE_STARS_FROM - 1 });
  raw.prepare("INSERT INTO partner_refs VALUES ('host', 'p', ?)").run(T - DAY);
  raw.prepare("UPDATE users SET created_at = ? WHERE id = 'host'").run(T - DAY);
  for (const d of [0, 0.4, 0.9]) raw.prepare("INSERT INTO progress_grants VALUES ('host', ?, ?)").run(`finish:ludo:${d}`, T - DAY + d * DAY);
  for (const id of ["twodays", "before", "oldaccount", "expired", "host", "nobody"]) {
    assert.equal(await invite.settleFriend(db, id, T), false, id);
  }
  assert.equal(await invite.settleFriend(db, "prelaunch", invite.INVITE_STARS_FROM + 5 * DAY), false);
  assert.equal(rows(raw, "SELECT * FROM invite_rewards").length, 0);
});

test("only finished games make a day", async () => {
  const { raw, db } = await setup();
  pal(raw, "streaks", [0, 1]);
  raw.prepare("INSERT INTO progress_grants VALUES ('streaks', 'streak:2027-02-01', ?)").run(T - 5 * DAY);
  assert.equal(await invite.settleFriend(db, "streaks", T), false);
});

test("the sixth friend of a month pays the friend, not the inviter; a new month starts again", async () => {
  const { raw, db, link } = await setup();
  link();
  for (let i = 1; i <= 7; i++) pal(raw, `f${i}`, [0, 1, 2]);
  for (let i = 1; i <= 6; i++) assert.equal(await invite.settleFriend(db, `f${i}`, T), true);
  assert.equal(stars(raw, "host"), 250);
  assert.equal(stars(raw, "f6"), 30);
  const view = await invite.inviteStarsView(db, "p", T);
  assert.deepEqual(view, { active: 6, onWay: 1, received: 250, waiting: 0, month: 5, monthMax: 5, stopped: false });
  const month = new Date(T + 7 * 3_600_000);
  const next = Date.UTC(month.getUTCFullYear(), month.getUTCMonth() + 1, 1) - 7 * 3_600_000;
  raw.prepare("UPDATE partner_refs SET joined = ? WHERE buyer = 'f7'").run(next - 10 * DAY);
  raw.prepare("UPDATE users SET created_at = ? WHERE id = 'f7'").run(next - 10 * DAY);
  raw.prepare("DELETE FROM progress_grants WHERE user_id = 'f7'").run();
  for (const d of [1, 2, 3]) raw.prepare("INSERT INTO progress_grants VALUES ('f7', ?, ?)").run(`finish:ludo:n${d}`, next - d * DAY);
  assert.equal(await invite.settleFriend(db, "f7", next), true);
  assert.equal(stars(raw, "host"), 300);
});

test("without a linked game account the stars wait, then arrive once", async () => {
  const { raw, db, link } = await setup();
  pal(raw, "f1", [0, 1, 2]);
  pal(raw, "f2", [0, 1, 2]);
  await invite.settleFriend(db, "f1", T);
  await invite.settleFriend(db, "f2", T);
  assert.equal((await invite.inviteStarsView(db, "p", T)).waiting, 100);
  link();
  await Promise.all([invite.payInviter(db, "p", T), invite.payInviter(db, "p", T)]);
  await invite.payInviter(db, "p", T);
  assert.equal(stars(raw, "host"), 100);
  const view = await invite.inviteStarsView(db, "p", T);
  assert.equal(view.received, 100);
  assert.equal(view.waiting, 0);
});

test("the daily cap does not take invite stars, and they do not use it up", async () => {
  const { raw, call, db } = await setup();
  raw.prepare("INSERT INTO progress VALUES ('u', ?, 0)").run(JSON.stringify({ totalXp: 0, stars: 0, dayKey: "2026-12-01" }));
  raw.prepare("INSERT INTO uji_links VALUES ('p', 'u', 1)").run();
  pal(raw, "f1", [0, 1, 2]);
  await invite.settleFriend(db, "f1", T);
  raw.prepare("UPDATE star_log SET day = ?").run(new Date().toISOString().slice(0, 10));
  const out = await call("POST", "/v1/progress/sync", { stars: 1_000_000, dayKey: new Date().toISOString().slice(0, 10) });
  assert.equal(out.data.stars, 50 + 275);
});

test("staff stop and resume one code", async () => {
  const { raw, db, link } = await setup();
  link();
  pal(raw, "f1", [0, 1, 2]);
  assert.equal(await invite.stopInviteStars(db, "KR-ZZZZZZ", true), null);
  await (await invite.stopInviteStars(db, "KR-ABC234", true)).run();
  assert.equal(await invite.settleFriend(db, "f1", T), false);
  assert.equal((await staffPromos(db))[0].stopped, 1);
  await (await invite.stopInviteStars(db, "KR-ABC234", false)).run();
  assert.equal(await invite.settleFriend(db, "f1", T), true);
  const [row] = await staffPromos(db);
  assert.deepEqual([row.active, row.stars, row.stopped], [1, 50, 0]);
});

test("deleting the friend's account keeps the inviter's count without the friend's id", async () => {
  const { raw, call, db } = await setup();
  raw.prepare("INSERT INTO invite_rewards VALUES ('u', 'p', '2027-02', 50, 1, 'c', NULL)").run();
  await call("DELETE", "/v1/me").catch(() => {}); // 204 has no body to read
  const [row] = rows(raw, "SELECT friend FROM invite_rewards");
  assert.notEqual(row.friend, "u");
  assert.equal((await invite.inviteStarsView(db, "p", T)).active, 1);
});
