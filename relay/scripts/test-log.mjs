/** The error log names the place and the fault, never a player (src/log.ts). */
import assert from "node:assert/strict";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import { build } from "esbuild";

const source = (await build({
  entryPoints: [fileURLToPath(new URL("../src/log.ts", import.meta.url))], bundle: true, write: false, format: "esm",
})).outputFiles[0].text;
const { logError, logFailure, logThrows, route, scrub } = await import(`data:text/javascript;base64,${Buffer.from(source).toString("base64")}`);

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
