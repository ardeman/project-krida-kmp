/** The seven free days of Plus through the real account routes, on in-memory SQLite. */
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { test } from "node:test";
import { relay } from "./account-relay.mjs";

const WEEK = 7 * 24 * 60 * 60 * 1000;
const PLUS_LOOKS = ["dice_ocean", "dice_orchid", "emotes_plus", "frame_plus"];
const looks = async (call) => (await call("GET", "/v1/cosmetics")).data.owned.filter((id) => PLUS_LOOKS.includes(id)).sort();
const subscribe = (raw, status) => raw.prepare(
  "INSERT INTO plus (user_id, status, store, original_id, product_id, updated_at) VALUES ('u', ?, 'play', 'o', 'krida_plus_monthly', 0)").run(status);

test("the free days start once, open Plus without stars, and end by themselves", async () => {
  const { raw, call } = await relay();
  raw.exec("UPDATE users SET avatar = 'e3-2'");
  assert.deepEqual((await call("GET", "/v1/plus")).data, { status: "none", trialAvailable: true });
  assert.deepEqual(await looks(call), []);

  const before = Date.now(), started = await call("POST", "/v1/plus/trial");
  assert.equal(started.status, 200);
  assert.equal(started.data.status, "none", "apps that only know `status` see no subscription");
  assert.ok(started.data.trialEnd >= before + WEEK && started.data.trialEnd <= Date.now() + WEEK);
  assert.deepEqual((await call("GET", "/v1/plus")).data, started.data);
  assert.deepEqual(await looks(call), PLUS_LOOKS);
  assert.equal((await call("GET", "/v1/me")).data.user.avatar, "a3-2", "the avatar moves");
  await call("GET", "/v1/progress");
  assert.equal(raw.prepare("SELECT COUNT(*) AS n FROM progress_grants WHERE grant_key LIKE 'plus_stars%'").get().n, 0);
  assert.equal(raw.prepare("SELECT COUNT(*) AS n FROM plus").get().n, 0);
  assert.deepEqual(await call("POST", "/v1/plus/trial"), { status: 409, data: { error: "trial_used" } });

  raw.prepare("UPDATE plus_trials SET ends_at = ?").run(Date.now() - 2000); // SQL counts whole seconds.
  assert.deepEqual((await call("GET", "/v1/plus")).data, { status: "none" });
  assert.deepEqual(await looks(call), []);
  assert.equal((await call("GET", "/v1/me")).data.user.avatar, "e3-2");
  assert.equal((await call("POST", "/v1/plus/trial")).status, 409);
});

test("a subscriber has no trial, a former one may take it", async () => {
  const { raw, call } = await relay();
  subscribe(raw, "active");
  assert.deepEqual((await call("GET", "/v1/plus")).data, { status: "active", store: "play" });
  assert.deepEqual(await call("POST", "/v1/plus/trial"), { status: 409, data: { error: "already_plus" } });
  raw.exec("UPDATE plus SET status = 'expired'");
  assert.equal((await call("GET", "/v1/plus")).data.trialAvailable, true);
  const { data } = await call("POST", "/v1/plus/trial");
  assert.equal(data.status, "expired");
  assert.ok(data.trialEnd > Date.now());
});

test("a Plus cup takes a player on the free days", async (t) => {
  // Before the day's cup opens at 13:00 UTC; later in the day it is live or over.
  const morning = new Date().setUTCHours(6, 0, 0, 0);
  t.mock.method(Date, "now", () => morning);
  const { call } = await relay();
  const { id } = (await call("GET", "/v1/cups")).data.plus[0];
  assert.deepEqual(await call("POST", `/v1/cups/${id}/enter`), { status: 403, data: { error: "plus_required" } });
  await call("POST", "/v1/plus/trial");
  const entered = await call("POST", `/v1/cups/${id}/enter`);
  assert.notEqual(entered.data.error, "plus_required");
});

test("deleting the account does not give new free days", async () => {
  const { raw, call } = await relay();
  await call("POST", "/v1/plus/trial");
  await call("DELETE", "/v1/me").catch(() => {}); // Answers without a body.
  assert.equal(raw.prepare("SELECT COUNT(*) AS n FROM users").get().n, 0);
  assert.equal(raw.prepare("SELECT user_id FROM plus_trials").get().user_id, null);
  const hash = raw.prepare("SELECT token_hash FROM sessions").get();
  assert.equal(hash, undefined);
  raw.exec("INSERT INTO users (id, provider, sub, name, created_at) VALUES ('new', 'apple', 's', 'U', 0)");
  raw.prepare("INSERT INTO sessions (token_hash, user_id, created_at, last_used) VALUES (?, 'new', ?, ?)")
    .run(createHash("sha256").update("t".repeat(43)).digest("base64url"), Date.now(), Date.now());
  assert.deepEqual((await call("GET", "/v1/plus")).data, { status: "none" });
  assert.equal((await call("POST", "/v1/plus/trial")).data.error, "trial_used");
});
