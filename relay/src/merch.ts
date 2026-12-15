// Keep debits and refunds atomic even when fulfilment is done directly in D1.
export const MERCH_SCHEMA = [
  `CREATE TABLE IF NOT EXISTS merch_orders (
    id TEXT PRIMARY KEY, user_id TEXT NOT NULL, sku TEXT NOT NULL, cost INTEGER NOT NULL,
    shipping TEXT, consent TEXT NOT NULL, created INTEGER NOT NULL,
    status TEXT NOT NULL DEFAULT 'pending' CHECK(status IN ('pending','cancelled','shipped')))`,
  "CREATE INDEX IF NOT EXISTS merch_owner ON merch_orders(user_id,created)",
  "CREATE INDEX IF NOT EXISTS merch_waiting ON merch_orders(status,created)",
  `CREATE TRIGGER IF NOT EXISTS merch_debit AFTER INSERT ON merch_orders BEGIN
    UPDATE prize_points SET balance=balance-NEW.cost, updated_at=NEW.created WHERE user_id=NEW.user_id;
  END`,
  `CREATE TRIGGER IF NOT EXISTS merch_close AFTER UPDATE OF status ON merch_orders
    WHEN OLD.status='pending' AND NEW.status!='pending' BEGIN
    UPDATE prize_points SET balance=balance+OLD.cost, updated_at=unixepoch()*1000
      WHERE user_id=OLD.user_id AND NEW.status='cancelled';
    UPDATE merch_orders SET shipping=NULL WHERE id=OLD.id;
  END`,
  // One phone and one address per account (owner, 2026-12-14). Only hashes, kept after the
  // order closes and after account deletion, so many accounts cannot feed one destination.
  `CREATE TABLE IF NOT EXISTS merch_contacts (
    kind TEXT NOT NULL, hash TEXT NOT NULL, user_id TEXT NOT NULL, PRIMARY KEY (kind, hash))`,
];

/** Phone in one shape: digits only, +62 / 62 written as a leading 0. */
export function phoneKey(phone: string): string {
  const digits = phone.replace(/\D/g, "");
  return digits.startsWith("62") ? "0" + digits.slice(2) : digits;
}

/** Address in one shape: letters and digits only, lowercase, plus the postal code. */
export function addressKey(address: string, postal: string): string {
  return address.toLowerCase().normalize("NFKD").replace(/[^a-z0-9]/g, "") + "|" + postal;
}

async function sha256(text: string): Promise<string> {
  const bytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode("krida-merch|" + text));
  return [...new Uint8Array(bytes)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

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
      const phoneHash = await sha256(phoneKey(phone));
      const addressHash = await sha256(addressKey(address, postal));
      const owners = await db.prepare(
        `SELECT user_id FROM merch_contacts WHERE (kind='phone' AND hash=?) OR (kind='address' AND hash=?)`
      ).bind(phoneHash, addressHash).all<{ user_id: string }>();
      if ((owners.results ?? []).some((row) => row.user_id !== user)) return error("contact_taken", 409);
      const shipping = JSON.stringify({ country: "ID", recipient, address, postal, phone, size: sku === "shirt" ? size : undefined });
      const result = await db.prepare(`INSERT INTO merch_orders(id,user_id,sku,cost,shipping,consent,created)
        SELECT ?,user_id,?,?,?,?,? FROM prize_points WHERE user_id=? AND balance>=?
        ON CONFLICT(id) DO NOTHING`).bind(id, sku, cost, shipping, consent, Date.now(), user, cost).run();
      if (!result.meta.changes) return error("check_orders", 409);
      await db.batch([
        db.prepare("INSERT OR IGNORE INTO merch_contacts (kind, hash, user_id) VALUES ('phone', ?, ?)").bind(phoneHash, user),
        db.prepare("INSERT OR IGNORE INTO merch_contacts (kind, hash, user_id) VALUES ('address', ?, ?)").bind(addressHash, user),
      ]);
    }
  } else if (method !== "GET") return error("method", 405);

  const [points, orders] = await db.batch<Record<string, unknown>>([
    db.prepare("SELECT balance FROM prize_points WHERE user_id=?").bind(user),
    db.prepare(`SELECT id,sku,cost,status,created FROM merch_orders WHERE user_id=? ORDER BY created DESC`).bind(user),
  ]);
  return Response.json({ enabled, prices: Object.fromEntries(prices), balance: points.results[0]?.balance ?? 0,
    orders: orders.results }, { headers: { "Cache-Control": "no-store" } });
}

export type MerchQueueRow = {
  id: string; sku: string; cost: number; created: number; shipping: unknown;
  user: string; name: string; accountDays: number; balance: number;
  wins: { cup: string; place: number; points: number; field: number; sharedIp: boolean }[];
};

/** Pending orders for the owner, with what to check before shipping. Owner only: has addresses. */
export async function merchQueue(db: D1Database, now = Date.now()): Promise<MerchQueueRow[]> {
  const orders = (await db.prepare(
    `SELECT o.id, o.sku, o.cost, o.created, o.shipping, o.user_id, u.name, u.created_at, p.balance
     FROM merch_orders o LEFT JOIN users u ON u.id = o.user_id LEFT JOIN prize_points p ON p.user_id = o.user_id
     WHERE o.status = 'pending' ORDER BY o.created ASC LIMIT 50`
  ).bind().all<Record<string, unknown>>()).results ?? [];
  return Promise.all(orders.map(async (o): Promise<MerchQueueRow> => {
    const wins = (await db.prepare(
      `SELECT cup_id, place, points, field, shared_ip FROM prize_point_log WHERE user_id = ? ORDER BY created_at DESC LIMIT 20`
    ).bind(o.user_id).all<Record<string, unknown>>()).results ?? [];
    let shipping: unknown = null;
    try { shipping = JSON.parse(String(o.shipping ?? "null")); } catch { shipping = null; }
    return {
      id: String(o.id), sku: String(o.sku), cost: Number(o.cost), created: Number(o.created), shipping,
      user: String(o.user_id), name: String(o.name ?? ""), balance: Number(o.balance ?? 0),
      accountDays: o.created_at == null ? -1 : Math.floor((now - Number(o.created_at)) / 86_400_000),
      wins: wins.map((w) => ({
        cup: String(w.cup_id), place: Number(w.place), points: Number(w.points),
        field: Number(w.field), sharedIp: Number(w.shared_ip) === 1,
      })),
    };
  }));
}

/** Owner closes a pending order; the triggers refund a cancel and drop the address either way. */
export async function closeOrder(db: D1Database, id: string, status: "shipped" | "cancelled"): Promise<boolean> {
  const done = await db.prepare(`UPDATE merch_orders SET status = ? WHERE id = ? AND status = 'pending'`)
    .bind(status, id).run();
  return Number(done.meta?.changes ?? 0) > 0;
}
