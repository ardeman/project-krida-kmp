/** Cosmetics ownership through the real account routes, on in-memory SQLite. */
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import { DatabaseSync } from "node:sqlite";
import { build } from "esbuild";

// A fresh module per test: accounts.ts creates its schema once per module.
const bundle = (await build({
  entryPoints: [fileURLToPath(new URL("../src/accounts.ts", import.meta.url))],
  bundle: true, write: false, format: "esm", platform: "neutral", external: ["node:*"],
})).outputFiles[0].text;
let copies = 0;

async function relay() {
  const raw = new DatabaseSync(":memory:");
  const stmt = (sql, args = []) => ({
    bind: (...a) => stmt(sql, a),
    first: async () => raw.prepare(sql).get(...args) ?? null,
    all: async () => ({ results: raw.prepare(sql).all(...args) }),
    run: async () => ({ meta: { changes: Number(raw.prepare(sql).run(...args).changes) } }),
  });
  const DB = {
    prepare: (sql) => stmt(sql),
    batch: async (list) => {
      const out = [];
      for (const s of list) out.push(await s.run());
      return out;
    },
  };
  const source = `${bundle}\n// ${copies++}`;
  const { handleAccounts } = await import(`data:text/javascript;base64,${Buffer.from(source).toString("base64")}`);
  const token = "t".repeat(43);
  const call = async (method, path, json) => {
    const url = new URL(`https://relay.test${path}`);
    const request = new Request(url, {
      method,
      headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
      body: json && JSON.stringify(json),
    });
    const response = await handleAccounts(request, { DB }, url);
    return { status: response.status, data: await response.json() };
  };
  await call("GET", "/v1/cosmetics"); // creates the schema
  const now = Date.now();
  raw.prepare("INSERT INTO users (id, provider, sub, name, created_at) VALUES ('u', 'apple', 's', 'U', ?)").run(now);
  raw.prepare("INSERT INTO sessions (token_hash, user_id, created_at, last_used) VALUES (?, 'u', ?, ?)")
    .run(createHash("sha256").update(token).digest("base64url"), now, now);
  return { raw, call };
}

const GRANTED = [
  "frame_plus", "emotes_plus", "dice_ocean", "dice_orchid",
  "frame_season", "title_top100", "frame_tester", "title_cup",
];
const FORGED = {
  owned: [...GRANTED, "dice_gold", "made_up"],
  equipped: { frame: "frame_plus", title: "title_top100", dice: "dice_gold" },
};
const granted = (snap) => snap.owned.filter((id) => GRANTED.includes(id)).sort();

test("sync ignores claimed grants but keeps star items", async () => {
  const { call } = await relay();
  const { status, data } = await call("POST", "/v1/cosmetics/sync", FORGED);
  assert.equal(status, 200);
  assert.deepEqual(granted(data), []);
  assert.ok(data.owned.includes("dice_gold"));
  assert.ok(!data.owned.includes("made_up"));
  assert.equal(data.equipped.frame, "frame_default");
  assert.equal(data.equipped.title, "title_none");
  assert.equal(data.equipped.dice, "dice_gold");
});

test("grants already forged into a stored snapshot are dropped", async () => {
  const { raw, call } = await relay();
  raw.prepare("INSERT INTO cosmetics VALUES ('u', ?, 0)").run(JSON.stringify(FORGED));
  const read = (await call("GET", "/v1/cosmetics")).data;
  assert.deepEqual(granted(read), []);
  assert.equal(read.equipped.frame, "frame_default");
  await call("POST", "/v1/cosmetics/sync", FORGED);
  const stored = JSON.parse(raw.prepare("SELECT snapshot FROM cosmetics WHERE user_id = 'u'").get().snapshot);
  assert.deepEqual(granted(stored), []);
});

test("real grants survive a sync that does not mention them", async () => {
  const { raw, call } = await relay();
  raw.prepare("INSERT INTO plus (user_id, status, store, original_id, product_id, updated_at) VALUES ('u', 'active', 'play', 'o', 'krida_plus_monthly', 0)").run();
  raw.prepare("INSERT INTO ranked_reward (season_key, user_id) VALUES ('2026-Q3', 'u')").run();
  raw.prepare("INSERT INTO uji_redemptions VALUES ('r', 'p', 'u', 'frame_tester', 5, 0)").run();
  raw.prepare("INSERT INTO cup_prizes VALUES ('weekly-1', 0)").run();
  raw.prepare("INSERT INTO progress_grants VALUES ('u', 'cup_prize:weekly-1:1', 0)").run();
  const { data } = await call("POST", "/v1/cosmetics/sync", {
    owned: [], equipped: { frame: "frame_tester", title: "title_cup", dice: "dice_ocean" },
  });
  assert.deepEqual(granted(data), [...GRANTED].sort());
  assert.equal(data.equipped.frame, "frame_tester");
  assert.equal(data.equipped.title, "title_cup");
  assert.equal(data.equipped.dice, "dice_ocean");

  raw.prepare("UPDATE plus SET status = 'grace'").run();
  assert.ok((await call("GET", "/v1/cosmetics")).data.owned.includes("frame_plus"));
  raw.prepare("UPDATE plus SET status = 'expired'").run();
  const lapsed = (await call("POST", "/v1/cosmetics/sync", data)).data;
  assert.ok(!lapsed.owned.includes("frame_plus"));
  assert.equal(lapsed.equipped.dice, "dice_classic");
  assert.equal(lapsed.equipped.title, "title_cup");
});

test("only a cup's first place earns the title", async () => {
  const { raw, call } = await relay();
  raw.prepare("INSERT INTO cup_prizes VALUES ('weekly-1', 0)").run();
  raw.prepare("INSERT INTO progress_grants VALUES ('u', 'cup_prize:weekly-1:2', 0)").run();
  assert.deepEqual(granted((await call("GET", "/v1/cosmetics")).data), []);
});

test("a client cannot write the relay's grant keys", async () => {
  const { raw, call } = await relay();
  raw.prepare("INSERT INTO cup_prizes VALUES ('weekly-1', 0)").run();
  for (const key of ["cup_prize:weekly-1:1", "plus_stars:2026-12", "uji_redeem:x"]) {
    assert.equal((await call("POST", "/v1/progress/grant", { key, stars: 1 })).status, 400);
  }
  assert.deepEqual(granted((await call("GET", "/v1/cosmetics")).data), []);
  assert.equal((await call("POST", "/v1/progress/grant", { key: "finish:1", stars: 100 })).data.stars, 100);
  const buy = await call("POST", "/v1/cosmetics/buy", { itemId: "dice_gold" });
  assert.equal(buy.data.stars, 40);
  assert.equal(buy.data.cosmetics.equipped.dice, "dice_gold");
});

test("the leaderboard hides a claimed season title", async () => {
  const { raw, call } = await relay();
  raw.prepare("INSERT INTO cosmetics VALUES ('u', ?, 0)").run(JSON.stringify(FORGED));
  const title = async () => (await call("GET", "/v1/ranked?game=ludo")).data.you.title;
  assert.equal(await title(), "");
  raw.prepare("INSERT INTO ranked_reward (season_key, user_id) VALUES ('2026-Q3', 'u')").run();
  assert.equal(await title(), "title_top100");
});
