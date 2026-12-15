/** Size and rate limits in front of every route (src/limits.ts). */
import assert from "node:assert/strict";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import { build } from "esbuild";

const source = (await build({
  entryPoints: [fileURLToPath(new URL("../src/limits.ts", import.meta.url))], bundle: true, write: false, format: "esm",
})).outputFiles[0].text;
const { addressKey, capBody, checkLimits } = await import(`data:text/javascript;base64,${Buffer.from(source).toString("base64")}`);

/** A binding that allows [max] calls per key. */
const limiter = (max) => {
  const seen = new Map();
  return { seen, limit: async ({ key }) => { seen.set(key, (seen.get(key) ?? 0) + 1); return { success: seen.get(key) <= max }; } };
};
const ask = (path, { ip = "203.0.113.7", method = "GET", body, headers = {} } = {}) =>
  new Request(`https://relay.test${path}`, { method, body, headers: { ...(ip && { "CF-Connecting-IP": ip }), ...headers } });
const run = (env, path, options) => checkLimits(ask(path, options), env, path);
const quiet = async (work) => {
  const { warn, error } = console, lines = [];
  console.warn = console.error = (line) => lines.push(line);
  try { await work(); } finally { Object.assign(console, { warn, error }); }
  return lines;
};

test("an address over the limit gets a readable 429, others go on", async () => {
  const env = { REQUEST_LIMIT: limiter(2) };
  const lines = await quiet(async () => {
    for (let i = 0; i < 2; i++) assert.ok(await run(env, "/v1/stats") instanceof Request);
    const no = await run(env, "/v1/friends/5f0c1c9e");
    assert.equal(no.status, 429);
    assert.equal(no.headers.get("Retry-After"), "60");
    assert.equal(no.headers.get("Access-Control-Allow-Origin"), "*");
    assert.deepEqual(await no.json(), { error: "slow_down" });
    await run(env, "/v1/stats");
    assert.ok(await run(env, "/v1/stats", { ip: "203.0.113.8" }) instanceof Request);
  });
  assert.deepEqual(lines.map((line) => JSON.parse(line)), [{ event: "limited", limit: "requests", where: "/v1/friends/*" }]);
});

test("only sign-in and store checks count as costly", async () => {
  const env = { COSTLY_LIMIT: limiter(1) };
  await quiet(async () => {
    for (const path of ["/v1/progress/sync", "/v1/plus", "/v1/plus/apple"]) await run(env, path);
    assert.equal(env.COSTLY_LIMIT.seen.size, 0);
    assert.ok(await run(env, "/v1/auth/google/start") instanceof Request);
    assert.equal((await run(env, "/v1/plus/verify")).status, 429);
  });
});

test("preflights do not count, and a missing or broken counter lets players in", async () => {
  const env = { REQUEST_LIMIT: limiter(0) };
  assert.ok(await run(env, "/v1/testers/login", { method: "OPTIONS" }) instanceof Request);
  assert.ok(await run({}, "/v1/me") instanceof Request);
  await quiet(async () => {
    assert.ok(await run({ REQUEST_LIMIT: { limit: async () => { throw new Error("down"); } } }, "/v1/me") instanceof Request);
  });
});

test("one IPv6 home is one address", () => {
  assert.equal(addressKey("203.0.113.7"), "203.0.113.7");
  assert.equal(addressKey("2001:db8:1:2:aaaa::1"), addressKey("2001:0DB8:0001:0002:1:2:3:4"));
  assert.notEqual(addressKey("2001:db8:1:2::1"), addressKey("2001:db8:1:3::1"));
  assert.equal(addressKey("2001:db8::1"), "2001:db8:0:0::/64");
});

test("a declared length over the route's size is refused before reading", async () => {
  const send = (path, length) => checkLimits(ask(path, { method: "POST", body: "{}", headers: { "Content-Length": String(length) } }), {}, path);
  assert.equal((await send("/v1/progress/sync", 65_537)).status, 413);
  assert.ok(await send("/v1/progress/sync", 65_536) instanceof Request);
  assert.ok(await send("/v1/plus/apple", 200_000) instanceof Request);
  assert.ok(await send("/v1/testers/reports", 1_600_000) instanceof Request);
  assert.equal((await send("/v1/testers/reports", 2_000_000)).status, 413);
});

test("a body without a length is counted, and arrives whole when it fits", async () => {
  const stream = (parts) => new Request("https://relay.test/", {
    method: "POST", duplex: "half", headers: { "Content-Type": "application/json" },
    body: new ReadableStream({ start(c) { for (const p of parts) c.enqueue(new TextEncoder().encode(p)); c.close(); } }),
  });
  assert.equal((await capBody(stream(["12345", "67890", "1"]), 10)).status, 413);
  const ok = await capBody(stream(['{"a"', ":1}"]), 10);
  assert.equal(ok.headers.get("Content-Type"), "application/json");
  assert.deepEqual(await ok.json(), { a: 1 });
});
