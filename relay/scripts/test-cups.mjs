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
  const late = cups.catalogue(Date.UTC(2026, 11, 13, 14)).plus[0];
  assert.equal(late.checkInAt, Date.UTC(2026, 11, 14, 13));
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
  assert.ok(cups.CUPS_SCHEMA.some((s) => s.includes("cup_match_reports")));
  assert.ok(cups.CUPS_SCHEMA.some((s) => s.includes("prize_points")));
  assert.equal(cups.TITLE_CUP, "title_cup");
});
