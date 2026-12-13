/** Unit tests for the Cups catalogue and path parsing (no Worker / D1). */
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
  const a = cups.utcWeekKey(Date.UTC(2026, 11, 14, 12)); // Mon
  const b = cups.utcWeekKey(Date.UTC(2026, 11, 16, 12)); // Wed
  assert.equal(a, b);
  assert.match(a, /^\d{4}-W\d{2}$/);
});

test("catalogue has weekly and plus cups", () => {
  const now = Date.UTC(2026, 11, 13, 10);
  const { weekly, plus } = cups.catalogue(now);
  assert.equal(weekly.kind, "weekly");
  assert.equal(weekly.entryStars, 10);
  assert.ok(weekly.id.startsWith("weekly-"));
  assert.ok(["upcoming", "check_in", "live", "ended"].includes(weekly.status));
  assert.equal(plus.length, 7);
  assert.ok(plus.every((c) => c.kind === "plus" && c.entryStars === 0));
});

test("cupById finds weekly and plus", () => {
  const now = Date.UTC(2026, 11, 13, 10);
  const { weekly, plus } = cups.catalogue(now);
  assert.deepEqual(cups.cupById(weekly.id, now), weekly);
  assert.deepEqual(cups.cupById(plus[0].id, now), plus[0]);
  assert.equal(cups.cupById("missing", now), null);
});

test("parseCupPath covers list, detail and actions", () => {
  assert.deepEqual(cups.parseCupPath("/v1/cups"), { id: null, action: null });
  assert.deepEqual(cups.parseCupPath("/v1/cups/weekly-2026-W50"), {
    id: "weekly-2026-W50",
    action: null,
  });
  assert.deepEqual(cups.parseCupPath("/v1/cups/weekly-2026-W50/enter"), {
    id: "weekly-2026-W50",
    action: "enter",
  });
  assert.deepEqual(cups.parseCupPath("/v1/cups/plus-ludo-2026-W50/check-in"), {
    id: "plus-ludo-2026-W50",
    action: "check-in",
  });
  assert.deepEqual(cups.parseCupPath("/v1/cups/weekly-2026-W50/cancel"), {
    id: "weekly-2026-W50",
    action: "cancel",
  });
  assert.deepEqual(cups.parseCupPath("/v1/cups/weekly-2026-W50/standings"), {
    id: "weekly-2026-W50",
    action: "standings",
  });
  assert.equal(cups.parseCupPath("/v1/cups/x/y/z"), null);
  assert.equal(cups.parseCupPath("/v1/other"), null);
});

test("splitTables pairs and leaves byes", () => {
  assert.deepEqual(cups.splitTables(["a", "b", "c", "d"], 2), {
    tables: [["a", "b"], ["c", "d"]],
    byes: [],
  });
  assert.deepEqual(cups.splitTables(["a", "b", "c"], 2), {
    tables: [["a", "b"]],
    byes: ["c"],
  });
  assert.equal(cups.tableSize("werewolf"), 5);
  assert.equal(cups.tableSize("congklak"), 2);
});

test("CUPS_SCHEMA creates cup_entries and matches", () => {
  assert.ok(Array.isArray(cups.CUPS_SCHEMA));
  assert.ok(cups.CUPS_SCHEMA.some((s) => s.includes("cup_entries")));
  assert.ok(cups.CUPS_SCHEMA.some((s) => s.includes("cup_matches")));
});
