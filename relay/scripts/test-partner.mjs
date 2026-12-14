import { test } from "node:test";
import assert from "node:assert/strict";
import { DatabaseSync } from "node:sqlite";
import { PARTNER_SCHEMA, HOLD_MS, attachPartner, attribution, canClaimPartner, claimPartner, detachBuyer, ownerForCode, partnerCode, commission,
  recordSale, reverseSale, partnerSummary, reviewQueue, reviewPartner } from "../src/partner.ts";

function fixture() {
  const raw = new DatabaseSync(":memory:");
  PARTNER_SCHEMA.forEach(sql => raw.exec(sql));
  raw.exec(`CREATE TABLE users (id TEXT PRIMARY KEY);
    CREATE TABLE uji_people (id TEXT PRIMARY KEY,contact TEXT);
    CREATE TABLE uji_links (person_id TEXT PRIMARY KEY,user_id TEXT);
    CREATE TABLE plus (user_id TEXT PRIMARY KEY);
    INSERT INTO users VALUES ('a'),('b'),('c'),('d'),('own');
    INSERT INTO uji_links VALUES ('p','own');
    INSERT INTO uji_people VALUES ('p','test@example.org');
    INSERT INTO uji_promos VALUES ('KR-ABC234','p','2026-01-01')`);
  const db = { batch: list => list.map(q => q.run()), prepare(sql) {
    const bind = (...args) => ({
      run: () => ({ meta: raw.prepare(sql).run(...args) }),
      first: () => raw.prepare(sql).get(...args),
      all: () => ({ results: raw.prepare(sql).all(...args) }),
    });
    return { bind, ...bind() };
  } };
  attribution(db, "a", "p", 1000).run();
  return db;
}

const sale = { store: "play", order: "GPA.1", product: "krida_plus_yearly", purchased: 2000 };
const approve = { action: "approve", store: "play", order: sale.order, net: 126653 };
test("one partner per new account and no matching email", async () => {
  const db = fixture();
  assert.equal(partnerCode(" kr-abc234 "), "KR-ABC234");
  assert.equal(partnerCode("KR-000000"), "");
  assert.equal(await ownerForCode(db, "KR-ABC234", "Test@example.org"), null);
  assert.equal(await ownerForCode(db, "KR-ABC234", "other@example.org"), "p");
  attribution(db, "a", "someone", 2000).run();
  attribution(db, "unused-id", "p", 2000).run();
  assert.equal((await partnerSummary(db, "p")).joined, 1);
});
test("first paid order only, 30 days, integer net proceeds and owner review", async () => {
  const db = fixture();
  await recordSale(db, "a", { ...sale, purchased: 999 });
  assert.equal((await reviewQueue(db)).length, 0);
  await recordSale(db, "a", { ...sale, order: "later", purchased: 3000 });
  await recordSale(db, "a", sale);
  await recordSale(db, "a", sale);
  const due = sale.purchased + HOLD_MS;
  assert.equal((await reviewQueue(db))[0].readyAt, due);
  assert.equal(await reviewPartner(db, approve, due - 1), false);
  assert.equal(await reviewPartner(db, { ...approve, order: "later" }, due), false);
  for (const net of [0, -1, 2.5, "200", Infinity]) {
    assert.equal(await reviewPartner(db, { ...approve, net }, due), false);
  }
  assert.equal(await reviewPartner(db, approve, due), true);
  assert.equal(await reviewPartner(db, approve, due), false);
  assert.equal(commission(126653), 25330);
  assert.equal((await partnerSummary(db, "p")).approved, 25330);
  await reverseSale(db, sale.store, sale.order);
  await recordSale(db, "a", sale);
  assert.equal(await reviewPartner(db, { ...approve, order: "later" }, due + 5000), false);
  assert.deepEqual({ ...await partnerSummary(db, "p") }, { joined: 1, purchases: 1, renewals: 0, pending: 0, reversed: 1, approved: 0 });
});
test("one receipt cannot earn on two accounts", async () => {
  const db = fixture();
  attribution(db, "b", "p", 1500).run();
  for (const buyer of ["a", "b"]) await recordSale(db, buyer, { ...sale, store: "apple", product: "hapus_iklan" });
  assert.equal((await partnerSummary(db, "p")).purchases, 1);
});

test("deleting a buyer detaches their account without wiping earned commission", async () => {
  const db = fixture();
  await recordSale(db, "a", sale);
  assert.ok(await reviewPartner(db, approve));
  for (const statement of detachBuyer(db, "a")) statement.run();
  assert.equal(db.prepare("SELECT 1 FROM partner_refs WHERE buyer='a'").first(), undefined);
  assert.equal(db.prepare("SELECT 1 FROM partner_orders WHERE buyer='a'").first(), undefined);
  assert.equal((await partnerSummary(db, "p")).approved, 25330);
  await reverseSale(db, sale.store, sale.order);
  assert.equal((await partnerSummary(db, "p")).approved, 0);
});

for (const store of ["apple", "play"]) {
  test(store + " pays 20% once and 5% for only three monthly renewals, including reversed slots", async () => {
    const db = fixture();
    const initial = { ...sale, store, product: "krida_plus_monthly" };
    const month = n => ({ ...initial, order: "renew-" + n, purchased: initial.purchased + n * HOLD_MS,
      renewal: { original: initial.order, sequence: store === "play" ? n : undefined } });
    for (const n of [3, 1, 4, 2, 1]) await recordSale(db, "a", month(n));
    assert.equal((await reviewQueue(db)).length, 0);
    await recordSale(db, "a", initial);
    await recordSale(db, "a", { ...initial, order: "annual", product: "krida_plus_yearly", purchased: 5000 });
    const queue = await reviewQueue(db);
    assert.deepEqual(queue.map(r => [r.renewal, r.rate]), [[0, 20], [1, 5], [2, 5], [3, 5]]);
    for (const row of queue) {
      const input = { ...approve, store, order: row.order_id, net: 16159, rate: 100 };
      assert.equal(await reviewPartner(db, input, row.readyAt - 1), false);
      assert.equal(await reviewPartner(db, input, row.readyAt), true);
      assert.equal(await reviewPartner(db, input, row.readyAt), false);
    }
    assert.equal((await partnerSummary(db, "p")).approved, 3231 + 3 * 807);
    await reverseSale(db, store, month(2).order);
    assert.equal(await reviewPartner(db, { ...approve, store, order: month(4).order }), false);
    assert.deepEqual({ ...await partnerSummary(db, "p") },
      { joined: 1, purchases: 1, renewals: 3, pending: 0, reversed: 1, approved: 3231 + 2 * 807 });
  });
}

test("annual or Remove Ads first never unlocks a later monthly renewal", async () => {
  for (const product of ["krida_plus_yearly", "hapus_iklan"]) {
    const db = fixture();
    await recordSale(db, "a", { ...sale, product });
    await recordSale(db, "a", { ...sale, product: "krida_plus_monthly", order: "monthly", purchased: 3000 });
    await recordSale(db, "a", { ...sale, product: "krida_plus_monthly", order: "monthly..0", purchased: 4000,
      renewal: { original: "monthly", sequence: 1 } });
    assert.deepEqual((await reviewQueue(db)).map(row => row.rate), [20]);
  }
});

test("signing in again attaches a code only while the account is open", async () => {
  const db = fixture();
  await attachPartner(db, "b", "p", 5000).run();
  assert.equal(await canClaimPartner(db, "b"), false);
  await attachPartner(db, "a", "q", 5000).run();
  assert.equal(db.prepare("SELECT partner FROM partner_refs WHERE buyer='a'").first().partner, "p");
  db.prepare("INSERT INTO plus VALUES ('c')").run();
  await attachPartner(db, "c", "p", 5000).run();
  assert.equal(db.prepare("SELECT 1 FROM partner_refs WHERE buyer='c'").first(), undefined);
  await attachPartner(db, "own", "p", 5000).run();
  assert.equal(db.prepare("SELECT 1 FROM partner_refs WHERE buyer='own'").first(), undefined);
  await attachPartner(db, "nobody", "p", 5000).run();
  assert.equal(db.prepare("SELECT 1 FROM partner_refs WHERE buyer='nobody'").first(), undefined);
});

test("an existing account takes a code only before its first purchase", async () => {
  const db = fixture();
  assert.equal(await claimPartner(db, "b", "KR-ZZZZZZ"), "invalid_partner");
  assert.equal(await claimPartner(db, "own", "KR-ABC234"), "invalid_partner");
  assert.equal(await canClaimPartner(db, "a"), false);
  assert.equal(await claimPartner(db, "a", "KR-ABC234"), "already_attributed");
  db.prepare("INSERT INTO plus VALUES ('c')").run();
  assert.equal(await canClaimPartner(db, "c"), false);
  assert.equal(await claimPartner(db, "c", "KR-ABC234"), "already_purchased");
  assert.equal(await canClaimPartner(db, "b"), true);
  assert.equal(await claimPartner(db, "b", " kr-abc234 ", 5000), "ok");
  assert.equal(await canClaimPartner(db, "b"), false);
  assert.equal(await claimPartner(db, "b", "KR-ABC234"), "already_attributed");
  assert.equal((await partnerSummary(db, "p")).joined, 2);
  await recordSale(db, "b", { ...sale, purchased: 4999 });
  await recordSale(db, "b", { ...sale, order: "GPA.2", purchased: 6000 });
  assert.deepEqual((await reviewQueue(db)).map(r => r.order_id), ["GPA.2"]);
});
