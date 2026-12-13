import { DatabaseSync } from "node:sqlite";
import assert from "node:assert/strict";
import { test } from "node:test";
import { merch, MERCH_SCHEMA } from "../src/merch.ts";

test("redeem once, refund only pending orders and never return shipping details", async () => {
  const sql = new DatabaseSync(":memory:");
  sql.exec("CREATE TABLE prize_points(user_id TEXT PRIMARY KEY,balance INTEGER,updated_at INTEGER); INSERT INTO prize_points VALUES('a',600,0)");
  MERCH_SCHEMA.forEach(statement => sql.exec(statement));
  const db = {
    prepare: statement => ({ bind: (...args) => ({
      run: () => ({ meta: sql.prepare(statement).run(...args) }),
      all: () => ({ results: sql.prepare(statement).all(...args) }),
    }) }),
    batch: statements => statements.map(s => s.all()),
  };
  const order = { action:"redeem", id:crypto.randomUUID(), sku:"shirt", size:"M", consent:"guardian",
    recipient:"Test", address:"Example street 123", postal:"12345", phone:"081234567890", country:"ID", cost:1 };
  const post = (input, user = "a", enabled = true) => merch(db, user, enabled, "POST", input);
  assert.equal((await post(order, "a", false)).status, 403);
  for (const bad of [{ consent:null }, { country:"US" }, { size:"" }, { sku:"other" }])
    assert.equal((await post({ ...order, ...bad })).status, 400);
  const first = await (await post(order)).json();
  assert.equal(first.balance, 100);
  assert.equal(JSON.stringify(first).includes(order.address), false);
  assert.equal((await post({ ...order, id:crypto.randomUUID() })).status, 409);
  const sticker = { ...order, id:crypto.randomUUID(), sku:"stickers" };
  assert.equal((await post(sticker)).status, 200);
  const cancel = { action:"cancel", id:order.id };
  assert.equal((await post(cancel,"b")).status, 409);
  assert.equal((await (await post(cancel,"a",false)).json()).balance, 500);
  assert.equal((await post(cancel)).status, 409);
  assert.equal((await post(order)).status, 409);
  sql.exec("UPDATE merch_orders SET status='shipped' WHERE status='pending'");
  assert.equal((await post({ ...cancel, id:sticker.id })).status, 409);
  assert.equal(sql.prepare("SELECT balance FROM prize_points").get().balance, 500);
  assert.equal(sql.prepare("SELECT count(shipping) AS n FROM merch_orders").get().n, 0);
  sql.close();
});
