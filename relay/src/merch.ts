// Keep debits and refunds atomic even when fulfilment is done directly in D1.
export const MERCH_SCHEMA = [
  `CREATE TABLE IF NOT EXISTS merch_orders (
    id TEXT PRIMARY KEY, user_id TEXT NOT NULL, sku TEXT NOT NULL, cost INTEGER NOT NULL,
    shipping TEXT, consent TEXT NOT NULL, created INTEGER NOT NULL,
    status TEXT NOT NULL DEFAULT 'pending' CHECK(status IN ('pending','cancelled','shipped')))`,
  "CREATE INDEX IF NOT EXISTS merch_owner ON merch_orders(user_id,created)",
  `CREATE TRIGGER IF NOT EXISTS merch_debit AFTER INSERT ON merch_orders BEGIN
    UPDATE prize_points SET balance=balance-NEW.cost, updated_at=NEW.created WHERE user_id=NEW.user_id;
  END`,
  `CREATE TRIGGER IF NOT EXISTS merch_close AFTER UPDATE OF status ON merch_orders
    WHEN OLD.status='pending' AND NEW.status!='pending' BEGIN
    UPDATE prize_points SET balance=balance+OLD.cost, updated_at=unixepoch()*1000
      WHERE user_id=OLD.user_id AND NEW.status='cancelled';
    UPDATE merch_orders SET shipping=NULL WHERE id=OLD.id;
  END`,
];

const prices = new Map([["stickers", 100], ["shirt", 500]]);
const uuid = /^[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}$/;
const error = (code: string, status = 400) => Response.json({ error: code }, { status });

export async function merch(db: D1Database, user: string, enabled: boolean, method: string,
  input: Record<string, unknown>): Promise<Response> {
  if (method === "POST") {
    const { id, sku, size, recipient, address, postal, phone, consent } = input;
    if (typeof id !== "string" || !uuid.test(id)) return error("invalid");
    if (input.action === "cancel") {
      const result = await db.prepare(
        "UPDATE merch_orders SET status='cancelled' WHERE id=? AND user_id=? AND status='pending'"
      ).bind(id, user).run();
      if (!result.meta.changes) return error("closed", 409);
    } else {
      if (!enabled) return error("paused", 403);
      const cost = typeof sku === "string" && prices.get(sku);
      if (input.action !== "redeem" || !cost || input.country !== "ID" ||
          (consent !== "adult" && consent !== "guardian") ||
          typeof recipient !== "string" || recipient.trim().length < 2 || recipient.length > 80 ||
          typeof address !== "string" || address.trim().length < 15 || address.length > 400 ||
          typeof postal !== "string" || !/^[1-9]\d{4}$/.test(postal) ||
          typeof phone !== "string" || !/^(?:0|\+62)8\d{8,11}$/.test(phone) ||
          (sku === "shirt" && (typeof size !== "string" || !["S","M","L","XL"].includes(size))))
        return error("invalid");
      const shipping = JSON.stringify({ country: "ID", recipient, address, postal, phone, size: sku === "shirt" ? size : undefined });
      const result = await db.prepare(`INSERT INTO merch_orders(id,user_id,sku,cost,shipping,consent,created)
        SELECT ?,user_id,?,?,?,?,? FROM prize_points WHERE user_id=? AND balance>=?
        ON CONFLICT(id) DO NOTHING`).bind(id, sku, cost, shipping, consent, Date.now(), user, cost).run();
      if (!result.meta.changes) return error("check_orders", 409);
    }
  } else if (method !== "GET") return error("method", 405);

  const [points, orders] = await db.batch<Record<string, unknown>>([
    db.prepare("SELECT balance FROM prize_points WHERE user_id=?").bind(user),
    db.prepare(`SELECT id,sku,cost,status,created FROM merch_orders WHERE user_id=? ORDER BY created DESC`).bind(user),
  ]);
  return Response.json({ enabled, prices: Object.fromEntries(prices), balance: points.results[0]?.balance ?? 0,
    orders: orders.results }, { headers: { "Cache-Control": "no-store" } });
}
