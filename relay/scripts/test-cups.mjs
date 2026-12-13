/** Unit tests for Cups catalogue, paths, pairing helpers (no Worker / D1). */
import assert from "node:assert/strict";
import { test } from "node:test";
import { readFile } from "node:fs/promises";
import ts from "typescript";

const source = await readFile(new URL("../src/cups.ts", import.meta.url), "utf8");
const compiled = ts.transpileModule(source, {
  compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ES2022 },
}).outputText;
const cups = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString("base64")}`);

test("utc week key is stable within a week", () => {
  const a = cups.utcWeekKey(Date.UTC(2026, 11, 14, 12));
  const b = cups.utcWeekKey(Date.UTC(2026, 11, 16, 12));
  assert.equal(a, b);
  assert.match(a, /^\d{4}-W\d{2}$/);
});

test("catalogue has weekly and plus cups", () => {
  const now = Date.UTC(2026, 11, 13, 10);
  const { weekly, plus } = cups.catalogue(now);
  assert.equal(weekly.kind, "weekly");
  assert.equal(weekly.entryStars, 10);
  assert.equal(plus.length, 7);
});

test("plus check-in opens at 13:00 UTC (20.00 WIB)", () => {
  const now = Date.UTC(2026, 11, 13, 10);
  const { plus } = cups.catalogue(now);
  assert.equal(new Date(plus[0].checkInAt).getUTCHours(), 13);
  assert.equal(plus[0].id.endsWith("-2026-12-13"), true);
  // After check-in the day's cup goes live (not on to tomorrow); the next day brings a new cup.
  const late = cups.catalogue(Date.UTC(2026, 11, 13, 14)).plus[0];
  assert.equal(late.checkInAt, Date.UTC(2026, 11, 13, 13));
  assert.equal(late.status, "live");
  const next = cups.catalogue(Date.UTC(2026, 11, 14, 1)).plus[0];
  assert.equal(next.status, "upcoming");
  assert.equal(next.id.endsWith("-2026-12-14"), true);
});

test("weekly cup goes live after check-in and stays live through Sunday", () => {
  const sat = Date.UTC(2026, 11, 19, 14);
  const at = (t) => cups.catalogue(t).weekly;
  assert.equal(at(Date.UTC(2026, 11, 14, 9)).checkInAt, sat);
  assert.equal(at(Date.UTC(2026, 11, 14, 9)).status, "upcoming");
  assert.equal(at(sat + 5 * 60_000).status, "check_in");
  assert.equal(at(sat + 30 * 60_000).status, "live");
  assert.equal(at(sat + 30 * 60_000).checkInAt, sat);
  const sunday = at(Date.UTC(2026, 11, 20, 23));
  assert.equal(sunday.status, "live");
  assert.equal(sunday.id, at(sat).id);
  const monday = at(Date.UTC(2026, 11, 21, 1));
  assert.equal(monday.status, "upcoming");
  assert.equal(monday.checkInAt, Date.UTC(2026, 11, 26, 14));
});

test("minimum field is 4, or a full werewolf table", () => {
  assert.equal(cups.minField("ludo"), 4);
  assert.equal(cups.minField("congklak"), 4);
  assert.equal(cups.minField("werewolf"), 5);
});

/** A small D1 stand-in over node:sqlite, enough for the cups queries. */
async function memoryDb() {
  const { DatabaseSync } = await import("node:sqlite");
  const raw = new DatabaseSync(":memory:");
  for (const sql of [
    ...cups.CUPS_SCHEMA,
    `CREATE TABLE progress (user_id TEXT PRIMARY KEY, snapshot TEXT NOT NULL, updated_at INTEGER NOT NULL)`,
    `CREATE TABLE progress_grants (user_id TEXT NOT NULL, grant_key TEXT NOT NULL, created_at INTEGER NOT NULL, PRIMARY KEY (user_id, grant_key))`,
    `CREATE TABLE users (id TEXT PRIMARY KEY, name TEXT NOT NULL)`,
  ]) raw.exec(sql);
  const stmt = (sql, args = []) => ({
    bind: (...a) => stmt(sql, a),
    first: async () => raw.prepare(sql).get(...args) ?? null,
    all: async () => ({ results: raw.prepare(sql).all(...args) }),
    run: async () => ({ meta: { changes: Number(raw.prepare(sql).run(...args).changes) } }),
  });
  return {
    raw,
    prepare: (sql) => stmt(sql),
    batch: async (list) => Promise.all(list.map((s) => s.run())),
  };
}

async function weeklyWith(checkedIn) {
  const db = await memoryDb();
  const opened = Date.UTC(2026, 11, 19, 14, 5); // Saturday, check-in open
  const cup = cups.catalogue(opened).weekly;
  for (const id of checkedIn) {
    db.raw.prepare(`INSERT INTO users (id, name) VALUES (?, ?)`).run(id, id);
    db.raw.prepare(
      `INSERT INTO cup_entries (cup_id, user_id, kind, entered_at, checked_in_at, stars_spent) VALUES (?, ?, 'weekly', ?, ?, 10)`,
    ).run(cup.id, id, opened - 60_000, opened);
    db.raw.prepare(`INSERT INTO progress (user_id, snapshot, updated_at) VALUES (?, ?, 0)`).run(id, JSON.stringify({ stars: 5 }));
  }
  const live = cup.checkInAt + 21 * 60_000;
  const realNow = Date.now;
  const get = async (userId) => {
    Date.now = () => live;
    try {
      const res = await cups.routeCups(db, { id: userId, name: userId, avatar: "", picture: null }, new Request("https://x"), `/v1/cups/${cup.id}`, "GET");
      return res.json();
    } finally {
      Date.now = realNow;
    }
  };
  const stars = (id) => JSON.parse(db.raw.prepare(`SELECT snapshot FROM progress WHERE user_id = ?`).get(id).snapshot).stars;
  return { db, cup, get, stars };
}

test("a cup with too few check-ins is called off and refunds once", async () => {
  const { get, stars } = await weeklyWith(["a", "b", "c"]);
  const view = await get("a");
  assert.equal(view.calledOff, true);
  assert.equal(view.me.refunded, 10);
  assert.equal(view.me.match, undefined);
  assert.equal(stars("a"), 15);
  await get("b");
  await get("a");
  assert.deepEqual(["a", "b", "c"].map(stars), [15, 15, 15]);
});

test("a cup with enough check-ins pairs tables and keeps entry stars", async () => {
  const { get, stars } = await weeklyWith(["a", "b", "c", "d"]);
  const view = await get("a");
  assert.equal(view.calledOff, undefined);
  assert.equal(view.me.match.role === "bye", false);
  assert.equal(stars("a"), 5);
});

test("cancel refunds stars only before check-in opens", () => {
  assert.equal(cups.cancelRefund("upcoming", 10), 10);
  assert.equal(cups.cancelRefund("check_in", 10), 0);
  assert.equal(cups.cancelRefund("live", 10), 0);
  assert.equal(cups.cancelRefund("upcoming", 0), 0);
});

test("parseCupPath covers list, detail, actions and match report", () => {
  assert.deepEqual(cups.parseCupPath("/v1/cups"), { kind: "list" });
  assert.deepEqual(cups.parseCupPath("/v1/cups/weekly-2026-W50"), {
    kind: "cup",
    id: "weekly-2026-W50",
    action: null,
  });
  assert.deepEqual(cups.parseCupPath("/v1/cups/weekly-2026-W50/enter"), {
    kind: "cup",
    id: "weekly-2026-W50",
    action: "enter",
  });
  assert.deepEqual(cups.parseCupPath("/v1/cups/weekly-2026-W50/standings"), {
    kind: "cup",
    id: "weekly-2026-W50",
    action: "standings",
  });
  assert.deepEqual(cups.parseCupPath("/v1/cups/matches/m-weekly-1-0/report"), {
    kind: "match",
    matchId: "m-weekly-1-0",
    action: "report",
  });
  assert.equal(cups.parseCupPath("/v1/other"), null);
});

test("splitTables and advanceIds", () => {
  assert.deepEqual(cups.splitTables(["a", "b", "c"], 2), {
    tables: [["a", "b"]],
    byes: ["c"],
  });
  assert.deepEqual(
    cups.advanceIds([
      { status: "done", winner_user_id: "a", bye_user_id: null },
      { status: "void", winner_user_id: null, bye_user_id: null },
      { status: "done", winner_user_id: "c", bye_user_id: "c" },
    ]),
    ["a", "c"],
  );
});

test("digestPlaces matches ranked FNV shape", () => {
  const d = cups.digestPlaces("congklak", [1, 2]);
  assert.match(d, /^[0-9a-f]{8}$/);
  assert.equal(cups.digestPlaces("congklak", [1, 2]), d);
  assert.notEqual(cups.digestPlaces("congklak", [2, 1]), d);
});

test("plusThird picks earlier check-in among semi losers", () => {
  const third = cups.plusThird(["champ", "second"], "champ", ["s1", "s2"], ["s2", "champ", "s1", "second"]);
  assert.equal(third, "s2");
});

test("CUPS_SCHEMA includes reports and prize_points", () => {
  assert.ok(cups.CUPS_SCHEMA.some((s) => s.includes("cup_calloffs")));
  assert.ok(cups.CUPS_SCHEMA.some((s) => s.includes("cup_match_reports")));
  assert.ok(cups.CUPS_SCHEMA.some((s) => s.includes("prize_points")));
  assert.equal(cups.TITLE_CUP, "title_cup");
});
