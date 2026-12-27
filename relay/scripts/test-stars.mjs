/** The relay counts the stars: amounts, caps and payment, through the real routes. */
import assert from "node:assert/strict";
import { test } from "node:test";
import { relay } from "./account-relay.mjs";

const today = new Date().toISOString().slice(0, 10);
const sync = (call, stars, more = {}) => call("POST", "/v1/progress/sync", { stars, dayKey: today, ...more });
const grant = (call, key, more = {}) => call("POST", "/v1/progress/grant", { key, ...more });
const win = (call, n, stars = 5) => grant(call, `finish:ludo:game-${String(n).padStart(6, "0")}`, { xp: 25, stars });
const items = (call, owned) => call("POST", "/v1/cosmetics/sync", { owned, equipped: { dice: "dice_classic" } });
const balance = async (call) => (await call("GET", "/v1/progress")).data.stars;
/** An account that signed in long ago, with `stars` on the relay. */
const old = (raw, stars, more = {}) => raw.prepare("INSERT INTO progress VALUES ('u', ?, 0)")
  .run(JSON.stringify({ totalXp: 0, stars, dayKey: "2026-12-01", ...more }));
/** Moves today's credits to an earlier day. */
const nextDay = (raw) => raw.prepare("UPDATE star_log SET day = '2000-01-01'").run();

test("a finished kata berantai game is worth stars like any other", async () => {
  const { raw, call } = await relay();
  old(raw, 0);
  assert.equal((await grant(call, "finish:kata_berantai:game-000001", { xp: 25, stars: 5 })).status, 200);
  assert.equal((await grant(call, `claim:win_kata_1:${today}`)).status, 200);
  assert.equal((await grant(call, "finish:urut_angka:game-000002", { xp: 25, stars: 5 })).status, 200);
  assert.equal((await grant(call, `claim:win_urut_1:${today}`)).status, 200);
});

test("a finished penyusup game is worth stars like any other", async () => {
  const { call } = await relay();
  await sync(call, 0);
  const before = await balance(call);
  assert.equal((await grant(call, "finish:penyusup:game-000001", { xp: 25, stars: 5 })).status, 200);
  assert.equal(await balance(call), before + 5);
});

test("a first sign-in brings guest stars up to the caps, then one day at a time", async () => {
  const { raw, call } = await relay();
  assert.equal((await sync(call, 1_000_000)).data.stars, 775); // 500 + 275
  assert.equal((await sync(call, 1_000_000)).data.stars, 775);
  nextDay(raw);
  assert.equal((await sync(call, 1_000_000)).data.stars, 1050);
});

test("honest guest stars arrive whole and the opening is used once", async () => {
  const { raw, call } = await relay();
  assert.equal((await sync(call, 180)).data.stars, 180);
  nextDay(raw);
  assert.equal((await sync(call, 5000)).data.stars, 455);
});

test("an account from before the ledger keeps its balance and gets no opening", async () => {
  const { raw, call } = await relay();
  old(raw, 900);
  assert.equal((await sync(call, 10)).data.stars, 900);
  assert.equal((await sync(call, 5000)).data.stars, 1175);
});

test("the relay sets the amount of a grant", async () => {
  const { raw, call } = await relay();
  old(raw, 0);
  assert.equal((await win(call, 1)).data.stars, 5);
  assert.equal((await win(call, 1)).data.stars, 5, "once per key");
  const loss = await grant(call, "finish:gaple:game-lost", { xp: 10, stars: 0 });
  assert.equal(loss.data.stars, 5);
  assert.equal(loss.data.totalXp, 35);
  assert.equal((await grant(call, `claim:play_any_1:${today}`, { stars: 9999 })).data.stars, 15);
  assert.equal((await grant(call, `ad:${today}:1`, { stars: 9999 })).data.stars, 25);
  assert.equal((await grant(call, "double:game-000001", { stars: 5 })).data.stars, 30);
  const xp = await grant(call, "finish:ludo:game-xp0001", { xp: 10_000, stars: 5 });
  assert.equal(xp.data.totalXp, 60);
});

test("unknown, undated and excess grants are refused", async () => {
  const { raw, call } = await relay();
  old(raw, 0);
  for (const key of [
    "", "free", "finish:1", "finish:chess:game-000001", "claim:made_up:" + today,
    "claim:play_any_1:2020-01-01", "ad:2020-01-01:1", `ad:${today}:4`, `ad:${today}:0`, "opening:stars",
  ]) assert.equal((await grant(call, key, { xp: 25, stars: 50 })).status, 400, key);
  for (const id of ["play_any_1", "win_kata_1", "roll_six_3", "capture_3"]) await grant(call, `claim:${id}:${today}`);
  assert.equal(await balance(call), 30, "three missions a day");
});

test("the streak pays once per day, and rewards earned offline arrive late", async () => {
  const { raw, call } = await relay();
  old(raw, 0);
  const daysAgo = (n) => new Date(Date.now() - n * 86_400_000).toISOString().slice(0, 10);
  assert.equal((await grant(call, `streak:${today}`, { stars: 2 })).data.stars, 2);
  assert.equal((await grant(call, `streak:${today}`, { stars: 15 })).data.stars, 2);
  assert.equal((await grant(call, `streak:${daysAgo(1)}`, { stars: 35 })).data.stars, 37, "week bonus and its achievement");
  assert.equal((await grant(call, `streak:${daysAgo(2)}`, { stars: 9999 })).data.stars <= 37 + 15 + 240, true, "the day's 13 achievements, one already paid");
  const before = await balance(call);
  assert.equal((await grant(call, `claim:play_any_1:${daysAgo(5)}`)).data.stars, before + 10);
  for (const key of [`streak:${daysAgo(40)}`, `streak:${daysAgo(-3)}`]) {
    assert.equal((await grant(call, key, { stars: 2 })).status, 400, key);
  }
});

test("a sync without stars claims none and keeps the relay's balance", async () => {
  const { raw, call } = await relay();
  old(raw, 120);
  assert.equal((await sync(call, 0, { totalXp: 80, achievements: ["first_ludo"] })).data.stars, 120);
  assert.equal((await call("GET", "/v1/progress")).data.totalXp, 80);
});

test("seven first wins and play-all on one day are all paid", async () => {
  const { raw, call } = await relay();
  old(raw, 0);
  for (let i = 0; i < 6; i++) await win(call, i, 25);
  assert.equal((await win(call, 6, 45)).data.stars, 7 * 5 + 8 * 20);
});

test("a day tops out at 275, over grants and sync together", async () => {
  const { raw, call } = await relay();
  old(raw, 0);
  for (let i = 0; i < 60; i++) await win(call, i);
  const full = await call("GET", "/v1/progress");
  assert.equal(full.data.stars, 275);
  assert.equal(full.data.totalXp, 60 * 25, "XP still counts");
  assert.equal((await sync(call, 9999)).data.stars, 275);
});

test("achievements pay beside the day, once each", async () => {
  const { raw, call } = await relay();
  old(raw, 0);
  for (let i = 0; i < 55; i++) await win(call, i);
  assert.equal((await win(call, 900, 25)).data.stars, 295);
  const ids = ["first_ludo", "wins10_ludo"];
  assert.equal((await sync(call, 9999, { achievements: ids })).data.stars, 335);
  assert.equal((await sync(call, 9999, { achievements: ids })).data.stars, 335);
  for (let d = 0; d < 10; d++) {
    nextDay(raw);
    await sync(call, 99_999, { achievements: Array.from({ length: 50 }, (_, i) => `fake_${d}_${i}`) });
  }
  const paid = raw.prepare("SELECT SUM(amount) AS n FROM star_log WHERE kind = 'achievement'").get().n;
  assert.equal(paid, 440, "never more than all 22");
});

test("a first sign-in keeps items bought as a guest", async () => {
  const { call } = await relay();
  await sync(call, 40);
  const { data } = await items(call, ["dice_gold"]);
  assert.ok(data.owned.includes("dice_gold"));
  assert.equal(await balance(call), 40, "the price was already paid on the phone");
});

test("claimed items are paid for or not kept", async () => {
  const { raw, call } = await relay();
  old(raw, 100);
  raw.prepare("INSERT INTO cosmetics VALUES ('u', ?, 0)")
    .run(JSON.stringify({ owned: [], equipped: { dice: "dice_classic" } }));
  // A purchase whose request got lost: the balance pays.
  assert.ok((await items(call, ["dice_gold"])).data.owned.includes("dice_gold"));
  assert.equal(await balance(call), 40);
  assert.equal((await items(call, ["dice_gold"])).data.owned.filter((i) => i === "dice_gold").length, 1);
  assert.equal(await balance(call), 40, "and only once");
  for (let i = 0; i < 60; i++) await win(call, i);
  raw.prepare("UPDATE progress SET snapshot = json_set(snapshot, '$.stars', 10)").run();
  const all = (await call("GET", "/v1/cosmetics")).data.owned.length;
  const forged = await items(call, ["dice_gold", "frame_gold", "emotes_ramai", "ludo_pawn_clay"]);
  assert.equal(forged.data.owned.length, all, "no stars and no allowance left: nothing is added");
  assert.equal(await balance(call), 10);
});

test("the whole catalogue cannot be claimed at once", async () => {
  const { raw, call } = await relay();
  const { readFile } = await import("node:fs/promises");
  const source = await readFile(new URL("../src/accounts.ts", import.meta.url), "utf8");
  const ids = [...source.matchAll(/^\s+(\w+): \{ stars: (\d+), slot: "\w+" \}/gm)];
  assert.ok(ids.length >= 10, "reads the price list");
  const price = Object.fromEntries(ids.map((m) => [m[1], +m[2]]));
  const { data } = await items(call, Object.keys(price));
  const worth = data.owned.reduce((sum, id) => sum + (price[id] ?? 0), 0);
  assert.ok(worth > 0 && worth <= 775, `got ${worth}`);
  assert.equal(await balance(call), 0);
  assert.equal(raw.prepare("SELECT SUM(amount) AS n FROM star_log").get().n, 0);
});

test("requests at the same moment cannot use one allowance twice", async () => {
  const { raw, call } = await relay();
  old(raw, 0);
  await Promise.all([sync(call, 9999), sync(call, 9999), win(call, 1), win(call, 2)]);
  assert.equal(await balance(call), 275);
  raw.prepare("UPDATE progress SET snapshot = json_set(snapshot, '$.stars', 60)").run();
  const buys = await Promise.all([1, 2].map(() => call("POST", "/v1/cosmetics/buy", { itemId: "dice_gold" })));
  assert.deepEqual(buys.map((b) => b.data.stars), [0, 0], "paid once");
});

test("buying, then a stale phone total, gives back at most the day's rest", async () => {
  const { raw, call } = await relay();
  old(raw, 400);
  for (let i = 0; i < 55; i++) await win(call, i);
  await call("POST", "/v1/cosmetics/buy", { itemId: "dice_gold" });
  assert.equal((await sync(call, 675)).data.stars, 615);
});

test("deleting the account deletes its ledger", async () => {
  const { raw, call } = await relay();
  await sync(call, 50);
  await call("DELETE", "/v1/me").catch(() => undefined); // 204 has no body
  assert.equal(raw.prepare("SELECT COUNT(*) AS n FROM star_log").get().n, 0);
});
