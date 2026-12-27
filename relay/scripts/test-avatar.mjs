/** Emoji avatars: valid values, and that they move only with Plus (src/avatar.ts, PATCH /v1/me). */
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { test } from "node:test";
import { DatabaseSync } from "node:sqlite";
import { fileURLToPath } from "node:url";
import { build } from "esbuild";

async function load(name) {
  const source = (await build({
    entryPoints: [fileURLToPath(new URL(`../src/${name}.ts`, import.meta.url))], bundle: true, write: false, format: "esm",
    external: ["node:*", "cloudflare:*"],
  })).outputFiles[0].text;
  return import(`data:text/javascript;base64,${Buffer.from(source).toString("base64")}`);
}
const { resolvedAvatar, stillAvatar } = await load("avatar");
const { handleAccounts } = await load("accounts");

function d1(raw) {
  return {
    prepare(sql) {
      const query = (...args) => ({
        first: async () => raw.prepare(sql).get(...args) ?? null,
        all: async () => ({ results: raw.prepare(sql).all(...args) }),
        run: async () => raw.prepare(sql).run(...args),
      });
      return { ...query(), bind: query };
    },
    batch: async (statements) => { for (const s of statements) await s.run(); },
  };
}

const raw = new DatabaseSync(":memory:");
const env = { DB: d1(raw) };
const tokens = { ayu: "a".repeat(43), budi: "b".repeat(43) };
async function call(who, method, path, json) {
  const request = new Request(`https://relay.test${path}`, {
    method, headers: { Authorization: `Bearer ${tokens[who]}` }, ...(json ? { body: JSON.stringify(json) } : {}),
  });
  const reply = await handleAccounts(request, env, new URL(request.url));
  return { status: reply.status, ...(await reply.json()) };
}
await call("ayu", "GET", "/v1/me"); // creates the tables
for (const [id, token] of Object.entries(tokens)) {
  raw.prepare("INSERT INTO users (id,provider,sub,name,avatar,created_at) VALUES (?,'google',?,?,'',1)").run(id, id, id);
  raw.prepare("INSERT INTO sessions (token_hash,user_id,created_at,last_used) VALUES (?,?,?,?)")
    .run(createHash("sha256").update(token).digest("base64url"), id, Date.now(), Date.now());
}
const stored = (id) => raw.prepare("SELECT avatar FROM users WHERE id = ?").get(id).avatar;

test("values are stored still", () => {
  for (const [value, still] of [["e45-13", "e45-13"], ["a45-0", "e45-0"], ["a177-0", "e177-0"], ["3-4-13", "3-4-13"], ["03-4-13", "3-4-13"], ["0-4-13", "0-4-13"], ["00-4-13", "0-4-13"], ["011-4-13", "11-4-13"]]) {
    assert.equal(stillAvatar(value), still, value);
  }
  for (const bad of ["e178-0", "a178-0", "e0-14", "e0", "x0-0", "e-1-0", "e0-1-2", "", "012-0-1", "3-4-4"]) assert.equal(stillAvatar(bad), null, bad);
  assert.equal(resolvedAvatar("a1-2", null, "x"), "a1-2");
  assert.equal(resolvedAvatar("e999-2", null, "x"), undefined);
});

test("an avatar moves with Plus and stands still without", async () => {
  // A client can't make its own avatar move.
  assert.equal((await call("ayu", "PATCH", "/v1/me", { avatar: "a3-1" })).user.avatar, "e3-1");
  assert.equal((await call("ayu", "PATCH", "/v1/me", { avatar: "e178-1" })).error, "bad_avatar");
  // Remove ads does not count.
  raw.exec("INSERT INTO store_orders (store,order_id,product,purchased,state) VALUES ('play','GPA.9','hapus_iklan',1,'owned')");
  assert.equal((await call("ayu", "GET", "/v1/me")).user.avatar, "e3-1");

  raw.exec("INSERT INTO plus (user_id,status,store,original_id,product_id,updated_at) VALUES ('ayu','active','play','o','krida_plus_monthly',1)");
  assert.equal((await call("ayu", "GET", "/v1/me")).user.avatar, "a3-1");
  assert.equal((await call("ayu", "PATCH", "/v1/me", { name: "Ayu W" })).user.avatar, "a3-1");
  assert.equal(stored("ayu"), "e3-1");
  // A shape picked in an older app moves too, in a form that app still reads.
  assert.equal((await call("ayu", "PATCH", "/v1/me", { avatar: "3-4-13" })).user.avatar, "03-4-13");
  assert.equal(stored("ayu"), "3-4-13");
  raw.exec("INSERT INTO friends (a,b,created_at) VALUES ('ayu','budi',1)");
  assert.equal((await call("budi", "GET", "/v1/friends")).friends[0].avatar, "03-4-13");

  raw.exec("UPDATE plus SET status = 'expired'");
  assert.equal((await call("ayu", "GET", "/v1/me")).user.avatar, "3-4-13");
  assert.equal((await call("budi", "GET", "/v1/friends")).friends[0].avatar, "3-4-13");
  assert.equal((await call("budi", "GET", "/v1/me")).user.avatar, undefined);
});
