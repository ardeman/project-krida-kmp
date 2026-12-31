/** The error log names the place and the fault, never a player (src/log.ts). */
import assert from "node:assert/strict";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import { build } from "esbuild";

const source = (await build({
  entryPoints: [fileURLToPath(new URL("../src/log.ts", import.meta.url))], bundle: true, write: false, format: "esm",
})).outputFiles[0].text;
const { logError, logFailure, logThrows, route, scrub, takeProblems } = await import(`data:text/javascript;base64,${Buffer.from(source).toString("base64")}`);

/** What [run] wrote to the log, parsed. */
async function logged(run) {
  const lines = [];
  const real = console.error;
  console.error = (line) => lines.push(line);
  try { await run(); } finally { console.error = real; }
  return lines.map((line) => JSON.parse(line));
}

test("routes keep their words and lose ids, codes and junk", () => {
  assert.equal(route("/v1/progress/sync"), "/v1/progress/sync");
  assert.equal(route("/v1/rooms/ABC234"), "/v1/rooms/*");
  assert.equal(route("/v1/match/ular_tangga/4"), "/v1/match/ular_tangga/*");
  assert.equal(route("/v1/friends/5f0c1c9e-7d0b-4c5e-9a55-0d8a3f1b2c3d"), "/v1/friends/*");
  assert.equal(route("/v1/x@y.z/Budi%20S"), "/v1/*/*");
});

test("messages lose emails, addresses, ids and tokens but stay readable", () => {
  assert.equal(scrub("D1_ERROR: UNIQUE constraint failed: users.id"), "D1_ERROR: UNIQUE constraint failed: users.id");
  assert.equal(scrub("no mail to budi@example.com from 10.0.0.1 or 2001:db8::1:2"), "no mail to [email] from [ip] or [ip]");
  assert.equal(scrub("token ya29.a0AfH6SMBx1234567890 refused"), "token [id] refused");
  assert.equal(scrub("x ".repeat(500)).length, 300);
});

test("a JSON error does not quote what the player sent", async () => {
  const [line] = await logged(() => {
    try { JSON.parse('Budi "S" secret'); } catch (e) { logError("inbox", e); }
  });
  assert.equal(line.where, "inbox");
  assert.equal(line.name, "SyntaxError");
  assert.doesNotMatch(JSON.stringify(line), /Budi|secret/);
});

test("a stack line stays short when the module was loaded from a data URL", async () => {
  const error = new Error("no such table: users");
  error.stack = `Error: no such table: users\n    at inviteStarsView (data:text/javascript;base64,${"A".repeat(5000)})`;
  const [line] = await logged(() => logError("testers.inviteStars", error));
  assert.equal(line.stack.length, 1);
  assert.equal(line.stack[0].length, 200);
  assert.match(line.stack[0], /^at inviteStarsView/);
});

test("anything thrown can be logged, and failures carry a status", async () => {
  const lines = await logged(() => { logError("a", undefined); logFailure("play verify", 503, "for budi@example.com"); });
  assert.equal(lines[0].message, "undefined");
  assert.deepEqual(lines[1], { event: "failure", where: "play verify", status: 503, detail: "for [email]" });
});

test("object handlers log and still throw, and keep their result", async () => {
  class Thing {
    value = 7;
    async fetch() { return this.value; }
    async alarm() { throw new Error("storage lost"); }
  }
  logThrows(Thing, "Thing");
  const thing = new Thing();
  assert.equal(await thing.fetch(), 7);
  const lines = await logged(() => assert.rejects(thing.alarm(), /storage lost/));
  assert.equal(lines.length, 1);
  assert.equal(lines[0].where, "Thing.alarm");
});

test("every problem is counted once, also in an object", async () => {
  takeProblems();
  class Thing {
    env = { name: "env" };
    async alarm() { throw new Error("storage lost"); }
  }
  const seen = [];
  logThrows(Thing, "Thing", async (env) => { seen.push([env.name, takeProblems()]); });
  await logged(async () => {
    logError("a", new Error("x"));
    logFailure("b", 503);
    assert.equal(takeProblems(), 2);
    assert.equal(takeProblems(), 0);
    await assert.rejects(new Thing().alarm(), /storage lost/);
  });
  assert.deepEqual(seen, [["env", 1]]);
});

test("problems add up for half an hour, then drop out", async (t) => {
  const code = (await build({
    entryPoints: [fileURLToPath(new URL("../src/stats.ts", import.meta.url))], bundle: true, write: false, format: "esm",
  })).outputFiles[0].text;
  const { Stats } = await import(`data:text/javascript;base64,${Buffer.from(code).toString("base64")}`);
  let now = 1_800_000_000_000;
  t.mock.method(Date, "now", () => now);
  const kept = new Map();
  const stats = new Stats({ storage: { get: async (k) => structuredClone(kept.get(k)), put: async (k, v) => void kept.set(k, v) } });
  const add = async (n) => (await (await stats.fetch(new Request("https://internal/problems", { method: "POST", body: String(n) }))).json()).problems;
  assert.equal(await add(0), 0);
  assert.equal(await add(3), 3);
  assert.equal(await add(1), 4);
  now += 20 * 60_000;
  assert.equal(await add(2), 6);
  now += 15 * 60_000;
  assert.equal(await add(0), 2);
  now += 30 * 60_000;
  assert.equal(await add(0), 0);
});
