/** Unit tests for Plus status mapping (no store network). */
import assert from "node:assert/strict";
import { test } from "node:test";
import { readFile } from "node:fs/promises";
import ts from "typescript";

const source = await readFile(new URL("../src/plus.ts", import.meta.url), "utf8");
const compiled = ts.transpileModule(source, {
  compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ES2022 },
}).outputText;
const plus = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString("base64")}`);

test("plus constants", () => {
  assert.equal(plus.PLUS_PRODUCT_ID, "krida_plus_monthly");
  assert.equal(plus.PLUS_MONTHLY_STARS, 40);
});

test("maps Play subscription states", () => {
  assert.equal(plus.mapPlaySubscriptionState("SUBSCRIPTION_STATE_ACTIVE"), "active");
  assert.equal(plus.mapPlaySubscriptionState("SUBSCRIPTION_STATE_CANCELED"), "active");
  assert.equal(plus.mapPlaySubscriptionState("SUBSCRIPTION_STATE_IN_GRACE_PERIOD"), "grace");
  assert.equal(plus.mapPlaySubscriptionState("SUBSCRIPTION_STATE_EXPIRED"), "expired");
  assert.equal(plus.mapPlaySubscriptionState("SUBSCRIPTION_STATE_ON_HOLD"), "expired");
});

test("maps Apple subscription statuses", () => {
  assert.equal(plus.mapAppleStatus(1), "active");
  assert.equal(plus.mapAppleStatus(3), "grace");
  assert.equal(plus.mapAppleStatus(4), "grace");
  assert.equal(plus.mapAppleStatus(5), "refunded");
  assert.equal(plus.mapAppleStatus(2), "expired");
});
