/**
 * Store orders the owner dashboard can total: one row per verified purchase or renewal.
 * Amounts are thousandths of the currency unit, as Apple already reports them. A missing
 * amount stays null; the dashboard does not fill it with a list price.
 */
export const ORDER_SCHEMA = [
  `CREATE TABLE IF NOT EXISTS store_orders (
     store TEXT NOT NULL,
     order_id TEXT NOT NULL,
     product TEXT NOT NULL,
     purchased INTEGER NOT NULL,
     state TEXT NOT NULL DEFAULT 'owned',
     currency TEXT,
     gross INTEGER,
     tax INTEGER,
     proceeds INTEGER,
     PRIMARY KEY (store, order_id))`,
];

export type OrderMoney = {
  currency: string;
  gross: number;
  tax: number | null;
  proceeds: number | null;
};

export type StoreOrder = {
  store: "play" | "apple";
  order: string;
  product: string;
  purchased: number;
  money?: OrderMoney | null;
};

/** Play and Apple both send money as a decimal. Keep thousandths so IDR and USD share one integer. */
export function milliFromMoney(value: { currencyCode?: string; units?: string | number; nanos?: number } | undefined): number | null {
  if (!value?.currencyCode) return null;
  const units = typeof value.units === "string" ? Number(value.units) : value.units;
  const nanos = value.nanos ?? 0;
  if (!Number.isFinite(units) || !Number.isSafeInteger(units) || !Number.isSafeInteger(nanos)) return null;
  const milli = units! * 1000 + Math.round(nanos / 1_000_000);
  return Number.isSafeInteger(milli) ? milli : null;
}

export function moneyFromPlayOrder(order: {
  total?: { currencyCode?: string; units?: string | number; nanos?: number };
  tax?: { currencyCode?: string; units?: string | number; nanos?: number };
  developerRevenueInBuyerCurrency?: { currencyCode?: string; units?: string | number; nanos?: number };
}): OrderMoney | null {
  const currency = order.total?.currencyCode;
  const gross = milliFromMoney(order.total);
  if (!currency || gross == null || gross <= 0) return null;
  const tax = order.tax?.currencyCode === currency ? milliFromMoney(order.tax) : null;
  const proceeds = order.developerRevenueInBuyerCurrency?.currencyCode === currency
    ? milliFromMoney(order.developerRevenueInBuyerCurrency) : null;
  return { currency, gross, tax, proceeds };
}

/** Apple `price` is already thousandths of `currency`. Tax and proceeds are not in that receipt. */
export function moneyFromApple(price: unknown, currency: unknown): OrderMoney | null {
  if (typeof currency !== "string" || !/^[A-Z]{3}$/.test(currency)) return null;
  if (typeof price !== "number" || !Number.isSafeInteger(price) || price <= 0) return null;
  return { currency, gross: price, tax: null, proceeds: null };
}

export async function ensureOrders(db: D1Database) {
  for (const sql of ORDER_SCHEMA) await db.prepare(sql).run();
}

export async function recordOrder(db: D1Database, order: StoreOrder) {
  if (!order.order || !order.product || !Number.isSafeInteger(order.purchased)) return;
  await ensureOrders(db);
  const money = order.money ?? null;
  await db.prepare(
    `INSERT INTO store_orders (store, order_id, product, purchased, state, currency, gross, tax, proceeds)
     VALUES (?, ?, ?, ?, 'owned', ?, ?, ?, ?)
     ON CONFLICT(store, order_id) DO UPDATE SET
       product = excluded.product,
       currency = COALESCE(excluded.currency, store_orders.currency),
       gross = COALESCE(excluded.gross, store_orders.gross),
       tax = COALESCE(excluded.tax, store_orders.tax),
       proceeds = COALESCE(excluded.proceeds, store_orders.proceeds)`,
  ).bind(
    order.store, order.order, order.product, order.purchased,
    money?.currency ?? null, money?.gross ?? null, money?.tax ?? null, money?.proceeds ?? null,
  ).run();
}

export async function reverseOrder(db: D1Database, store: string, order: string) {
  if (!order) return;
  await ensureOrders(db);
  await db.prepare(
    `UPDATE store_orders SET state = 'reversed' WHERE store = ? AND order_id = ? AND state != 'reversed'`,
  ).bind(store, order).run();
}

type MoneyRow = { currency: string; gross: number; tax: number | null; proceeds: number | null; orders: number; taxed: number; proceeded: number };

export async function salesReport(db: D1Database) {
  await ensureOrders(db);
  const owned = await db.prepare(
    `SELECT
       SUM(CASE WHEN product = 'hapus_iklan' AND store = 'play' AND state != 'reversed' THEN 1 ELSE 0 END) AS removePlay,
       SUM(CASE WHEN product = 'hapus_iklan' AND store = 'apple' AND state != 'reversed' THEN 1 ELSE 0 END) AS removeApple,
       SUM(CASE WHEN state = 'reversed' THEN 1 ELSE 0 END) AS refunded,
       SUM(CASE WHEN state != 'reversed' AND gross IS NULL THEN 1 ELSE 0 END) AS missingMoney
     FROM store_orders`,
  ).first<{ removePlay: number | null; removeApple: number | null; refunded: number | null; missingMoney: number | null }>();
  const money = await db.prepare(
    `SELECT currency,
       SUM(gross) AS gross,
       SUM(tax) AS tax,
       SUM(proceeds) AS proceeds,
       COUNT(*) AS orders,
       SUM(CASE WHEN tax IS NOT NULL THEN 1 ELSE 0 END) AS taxed,
       SUM(CASE WHEN proceeds IS NOT NULL THEN 1 ELSE 0 END) AS proceeded
     FROM store_orders
     WHERE state != 'reversed' AND gross IS NOT NULL AND currency IS NOT NULL
     GROUP BY currency
     ORDER BY orders DESC, currency`,
  ).all<MoneyRow>();
  const products = await db.prepare(
    `SELECT product, currency, SUM(gross) AS gross, COUNT(*) AS orders
     FROM store_orders
     WHERE state != 'reversed' AND gross IS NOT NULL AND currency IS NOT NULL
     GROUP BY product, currency
     ORDER BY gross DESC, product`,
  ).all<{ product: string; currency: string; gross: number; orders: number }>();
  return {
    removeAds: { play: owned?.removePlay ?? 0, apple: owned?.removeApple ?? 0 },
    refunded: owned?.refunded ?? 0,
    missingMoney: owned?.missingMoney ?? 0,
    money: money.results.map((row) => ({
      currency: row.currency,
      gross: row.gross,
      tax: row.taxed === row.orders ? row.tax : null,
      proceeds: row.proceeded === row.orders ? row.proceeds : null,
      orders: row.orders,
      taxed: row.taxed,
      proceeded: row.proceeded,
    })),
    products: products.results.map((row) => ({
      product: row.product, currency: row.currency, gross: row.gross, orders: row.orders,
    })),
  };
}

export async function partnerMoney(db: D1Database) {
  const orders = await db.prepare(
    `SELECT
       SUM(CASE WHEN state = 'pending' THEN 1 ELSE 0 END) AS pending,
       SUM(CASE WHEN state = 'approved' THEN 1 ELSE 0 END) AS approved,
       SUM(CASE WHEN state = 'reversed' THEN 1 ELSE 0 END) AS reversed,
       COALESCE(SUM(CASE WHEN state = 'approved' THEN commission ELSE 0 END), 0) AS commission,
       COALESCE(SUM(CASE WHEN state = 'approved' THEN net ELSE 0 END), 0) AS net
     FROM partner_orders`,
  ).first<{ pending: number | null; approved: number | null; reversed: number | null; commission: number; net: number }>();
  const payouts = await db.prepare(
    `SELECT
       COALESCE(SUM(CASE WHEN status = 'paid' THEN amount ELSE 0 END), 0) AS paid,
       COALESCE(SUM(CASE WHEN status IN ('pending', 'processing') THEN amount ELSE 0 END), 0) AS held
     FROM partner_payouts`,
  ).first<{ paid: number; held: number }>();
  return {
    pending: orders?.pending ?? 0,
    approved: orders?.approved ?? 0,
    reversed: orders?.reversed ?? 0,
    commission: orders?.commission ?? 0,
    net: orders?.net ?? 0,
    paid: payouts?.paid ?? 0,
    held: payouts?.held ?? 0,
  };
}
