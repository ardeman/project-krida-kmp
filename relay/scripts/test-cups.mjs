/** Unit tests for the Cups catalogue (no Worker). */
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

test("GET /v1/cups JSON shape", async () => {
  const res = await cups.routeCups(new Request("https://x/v1/cups"), "/v1/cups", "GET");
  assert.equal(res.status, 200);
  const body = await res.json();
  assert.ok(body.weekly?.id);
  assert.ok(Array.isArray(body.plus));
  assert.ok(body.weekly.prizes[0].place === 1);
});
