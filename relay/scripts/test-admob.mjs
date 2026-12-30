/** AdMob earnings on the owner dashboard (src/admob.ts), against a fake Google. */
import assert from "node:assert/strict";
import { test } from "node:test";
import { DatabaseSync } from "node:sqlite";
import { fileURLToPath } from "node:url";
import { build } from "esbuild";

const source = (await build({
  entryPoints: [fileURLToPath(new URL("../src/admob.ts", import.meta.url))], bundle: true, write: false, format: "esm",
})).outputFiles[0].text;
const { adReport, adDay } = await import(`data:text/javascript;base64,${Buffer.from(source).toString("base64")}`);

const HOUR = 3_600_000;
const NOW = Date.parse("2026-12-31T05:00:00Z"); // Still 30 December in Los Angeles.
const ENV = { ADMOB_CLIENT_ID: "id", ADMOB_CLIENT_SECRET: "secret", ADMOB_REFRESH_TOKEN: "refresh" };
const ANDROID = "ca-app-pub-4887874546732768~5902194713";
const IOS = "ca-app-pub-4887874546732768~9588102946";

function d1() {
  const raw = new DatabaseSync(":memory:");
  return { prepare: (sql) => ({ bind: (...args) => ({
    first: async () => raw.prepare(sql).get(...args) ?? null,
    run: async () => raw.prepare(sql).run(...args),
  }) }) };
}
const row = (day, app, micros, impressions, requests, matched) => ({ row: {
  dimensionValues: { DATE: { value: day }, APP: { value: app } },
  metricValues: {
    ESTIMATED_EARNINGS: { microsValue: micros }, IMPRESSIONS: { integerValue: impressions },
    AD_REQUESTS: { integerValue: requests }, MATCHED_REQUESTS: { integerValue: matched },
  },
} });

async function withGoogle(answer, run) {
  const calls = [];
  const [realFetch, realError] = [globalThis.fetch, console.error];
  globalThis.fetch = async (url, init) => {
    calls.push({ url: String(url), body: init.body, auth: init.headers.authorization });
    return answer(String(url));
  };
  console.error = () => {};
  try { await run(calls); } finally { globalThis.fetch = realFetch; console.error = realError; }
}
const good = (url) => url.includes("oauth2") ? Response.json({ access_token: "access" }) : Response.json([
  { header: { localizationSettings: { currencyCode: "IDR" } } },
  row("20261230", ANDROID, "1500000", "10", "20", "15"),
  row("20261229", IOS, "250000", "2", "4", "4"),
  row("20261230", IOS, "500000", "5", "10", "5"),
  { footer: { matchingRowCount: "3" } },
]);

test("days follow Los Angeles", () => assert.equal(adDay(NOW), "2026-12-30"));

test("without secrets nothing is asked", () => withGoogle(good, async (calls) => {
  assert.deepEqual(await adReport(d1(), {}, NOW), { connected: false });
  assert.equal(calls.length, 0);
}));

test("rows add up per day and platform, only for Krida's apps, and are kept for an hour", () => withGoogle(good, async (calls) => {
  const db = d1();
  const report = await adReport(db, ENV, NOW);
  assert.deepEqual(report, {
    connected: true, today: "2026-12-30", currency: "IDR", fetched: NOW,
    days: [
      { day: "2026-12-29", earnings: { android: 0, ios: 250 }, impressions: 2, requests: 4, matched: 4 },
      { day: "2026-12-30", earnings: { android: 1500, ios: 500 }, impressions: 15, requests: 30, matched: 20 },
    ],
  });
  const { reportSpec } = JSON.parse(calls[1].body);
  assert.deepEqual(reportSpec.dateRange, { startDate: { year: 2026, month: 12, day: 1 }, endDate: { year: 2026, month: 12, day: 30 } });
  assert.deepEqual(reportSpec.dimensionFilters[0].matchesAny.values, [ANDROID, IOS]);
  assert.equal(calls[1].auth, "Bearer access");
  assert.deepEqual(await adReport(db, ENV, NOW + HOUR - 1), report);
  assert.equal(calls.length, 2);
  await adReport(db, ENV, NOW + HOUR);
  assert.equal(calls.length, 4);
}));

test("when Google fails the last answer stands in; without one the part fails", async () => {
  const db = d1();
  await withGoogle(good, () => adReport(db, ENV, NOW));
  await withGoogle(() => Response.json({ error: "invalid_grant" }, { status: 400 }), async () => {
    assert.equal((await adReport(db, ENV, NOW + 2 * HOUR)).fetched, NOW);
    await assert.rejects(adReport(d1(), ENV, NOW), /invalid_grant/);
  });
});
