/** Partner codes use the website ledger. Buyers use game accounts. Money is whole IDR. */
export const HOLD_MS = 30 * 86400000;
export const MIN_PAYOUT = 50_000;
export const PARTNER_SCHEMA = [
  `CREATE TABLE IF NOT EXISTS partner_payouts (
    id TEXT PRIMARY KEY, partner TEXT NOT NULL, amount INTEGER NOT NULL CHECK(amount >= 50000),
    method TEXT NOT NULL CHECK(method IN ('bank','wallet')), provider TEXT NOT NULL,
    last4 TEXT NOT NULL, destination TEXT, created INTEGER NOT NULL, updated INTEGER NOT NULL,
    status TEXT NOT NULL CHECK(status IN ('pending','processing','paid','rejected','cancelled')),
    reference TEXT UNIQUE COLLATE NOCASE, proof TEXT, reason TEXT, verified_at INTEGER)`,
  `CREATE UNIQUE INDEX IF NOT EXISTS partner_one_payout ON partner_payouts(partner)
    WHERE status IN ('pending','processing')`,
  `CREATE INDEX IF NOT EXISTS partner_payout_history ON partner_payouts(partner,created)`,
  `CREATE TABLE IF NOT EXISTS uji_promos (
    code TEXT PRIMARY KEY, person_id TEXT NOT NULL UNIQUE, created_at TEXT NOT NULL)`,
  `CREATE TABLE IF NOT EXISTS partner_refs (
    buyer TEXT PRIMARY KEY, partner TEXT NOT NULL, joined INTEGER NOT NULL)`,
  `CREATE INDEX IF NOT EXISTS partner_by_owner ON partner_refs(partner)`,
  `CREATE TABLE IF NOT EXISTS partner_orders (
    store TEXT NOT NULL, order_id TEXT NOT NULL, buyer TEXT NOT NULL, product TEXT NOT NULL,
    purchased INTEGER NOT NULL, state TEXT NOT NULL DEFAULT 'pending', net INTEGER,
    commission INTEGER, reviewed INTEGER, PRIMARY KEY(store, order_id))`,
  `CREATE TABLE IF NOT EXISTS partner_renewals (
    store TEXT NOT NULL, order_id TEXT NOT NULL, original TEXT NOT NULL, sequence INTEGER,
    PRIMARY KEY(store,order_id), UNIQUE(store,original,sequence))`,
  `CREATE INDEX IF NOT EXISTS partner_by_buyer ON partner_orders(buyer,purchased)`,
];

// Remove the game account link on deletion. Keep only a random ledger reference for
// orders already being reconciled, so deletion cannot erase a partner's earnings.
export function detachBuyer(db: D1Database, buyer: string) {
  const detached = crypto.randomUUID();
  return [
    db.prepare(`UPDATE partner_refs SET buyer=? WHERE buyer=?
      AND EXISTS (SELECT 1 FROM partner_orders WHERE buyer=?)`).bind(detached, buyer, buyer),
    db.prepare("UPDATE partner_orders SET buyer=? WHERE buyer=?").bind(detached, buyer),
    db.prepare("DELETE FROM partner_refs WHERE buyer=?").bind(buyer),
  ];
}

export function partnerCode(raw: unknown): string {
  const code = String(raw ?? "").trim().toUpperCase().replace(/^KR-?/, "");
  return /^[A-HJ-NP-Z2-9]{6}$/.test(code) ? "KR-" + code : "";
}

// Use only in the transaction that inserts a new game account. On login the proposed
// random ID is unused; an existing account goes through attachPartner instead.
export function attribution(db: D1Database, newId: string, partner: string, now: number) {
  return db.prepare(`INSERT OR IGNORE INTO partner_refs (buyer,partner,joined)
    SELECT id, ?, ? FROM users WHERE id = ?`).bind(partner, now, newId);
}

export type ClaimResult = "ok" | "invalid_partner" | "already_attributed" | "already_purchased";

// An existing account may still take a code before its first paid purchase
// (docs/decisions.md, Krida Partner). Plus is the only purchase the relay sees for
// every account; the apps hide the field once Remove Ads is owned, and recordSale
// only counts orders made after `joined`.
const CLAIM_OPEN = `NOT EXISTS (SELECT 1 FROM partner_refs WHERE buyer=?1)
  AND NOT EXISTS (SELECT 1 FROM partner_orders WHERE buyer=?1)
  AND NOT EXISTS (SELECT 1 FROM plus WHERE user_id=?1)`;

export async function canClaimPartner(db: D1Database, buyer: string) {
  return !!await db.prepare(`SELECT 1 AS ok WHERE ${CLAIM_OPEN}`).bind(buyer).first();
}

// Attaches a resolved partner to an existing account while CLAIM_OPEN holds. Never
// replaces a partner, and refuses the partner's own game account (tester link).
export function attachPartner(db: D1Database, buyer: string, partner: string, now: number) {
  return db.prepare(`INSERT OR IGNORE INTO partner_refs (buyer,partner,joined)
    SELECT id,?2,?3 FROM users WHERE id=?1 AND ${CLAIM_OPEN}
      AND NOT EXISTS (SELECT 1 FROM uji_links WHERE person_id=?2 AND user_id=?1)`).bind(buyer, partner, now);
}

export async function claimPartner(db: D1Database, buyer: string, raw: unknown, now = Date.now()): Promise<ClaimResult> {
  // No email on a game account: a partner's own code is refused through the tester link.
  const partner = await ownerForCode(db, partnerCode(raw), "");
  if (!partner || await db.prepare("SELECT 1 AS ok FROM uji_links WHERE person_id=? AND user_id=?")
    .bind(partner, buyer).first()) return "invalid_partner";
  const out = await attachPartner(db, buyer, partner, now).run();
  if (out.meta.changes) return "ok";
  return await db.prepare("SELECT 1 AS ok FROM partner_refs WHERE buyer=?").bind(buyer).first()
    ? "already_attributed" : "already_purchased";
}

export async function ownerForCode(db: D1Database, code: string, email: unknown) {
  if (!code) return null;
  const promo = await db.prepare("SELECT person_id FROM uji_promos WHERE code=?").bind(code).first<{ person_id: string }>();
  if (!promo) return null;
  const row = await db.prepare("SELECT id, contact FROM uji_people WHERE id=?")
    .bind(promo.person_id).first<{ id: string; contact: string }>();
  return row && row.contact.toLowerCase() !== String(email ?? "").trim().toLowerCase() ? row.id : null;
}

export type Sale = { store: "apple" | "play"; order: string; product: string; purchased: number;
  renewal?: { original: string; sequence?: number };
};

export async function recordSale(db: D1Database, buyer: string, sale: Sale) {
  if (!sale.order || !Number.isSafeInteger(sale.purchased) || sale.purchased > Date.now()) return;
  const insert = db.prepare(`INSERT OR IGNORE INTO partner_orders (store,order_id,buyer,product,purchased)
    SELECT ?,?,?,?,? FROM partner_refs WHERE buyer = ? AND joined <= ?`)
    .bind(sale.store, sale.order, buyer, sale.product, sale.purchased, buyer, sale.purchased);
  if (!sale.renewal) {
    await insert.run();
    return;
  }
  const { original, sequence } = sale.renewal;
  if (sale.product !== "krida_plus_monthly" || !original || original === sale.order) return;
  if (sale.store === "play" && (!sequence || ![1, 2, 3].includes(sequence))) return;
  // Commit the classification with the order. A renewal must never qualify at 20%.
  await db.batch([
    insert,
    db.prepare(`INSERT INTO partner_renewals (store,order_id,original,sequence)
      SELECT store,order_id,?,? FROM partner_orders WHERE store=? AND order_id=? AND buyer=?
      ON CONFLICT(store,order_id) DO NOTHING`)
      .bind(original, sequence ?? null, sale.store, sale.order, buyer),
  ]);
}

export async function reverseSale(db: D1Database, store: string, order: string) {
  await db.prepare(`UPDATE partner_orders SET state='reversed', reviewed=?
    WHERE store=? AND order_id=? AND state!='reversed'`).bind(Date.now(), store, order).run();
}

// Rank by purchase time, not webhook arrival. Keep reversals in the ranking so
// refunding one month never makes a fourth renewal eligible. Play supplies an
// exact sequence; Apple identifies the original transaction and the purchase date.
// `buyers` narrows the orders, so one partner's page doesn't read everyone's.
const eligible = (buyers = "1") => `WITH initial AS (
    SELECT o.*, ROW_NUMBER() OVER (PARTITION BY buyer ORDER BY purchased, store, order_id) AS purchase_no
    FROM partner_orders o LEFT JOIN partner_renewals m USING(store,order_id)
    WHERE m.order_id IS NULL AND ${buyers}
  ), renewals AS (
    SELECT o.*, COALESCE(m.sequence, ROW_NUMBER() OVER (
      PARTITION BY o.buyer ORDER BY o.purchased, o.order_id)) AS renewal
    FROM partner_orders o JOIN partner_renewals m USING(store,order_id)
    JOIN initial i ON i.purchase_no=1 AND i.buyer=o.buyer AND i.store=o.store
      AND i.order_id=m.original AND i.product='krida_plus_monthly' AND o.purchased>i.purchased
    WHERE ${buyers}
  ), eligible AS (
    SELECT store,order_id,buyer,0 AS renewal FROM initial WHERE purchase_no=1
    UNION ALL SELECT store,order_id,buyer,renewal FROM renewals WHERE renewal BETWEEN 1 AND 3
  )`;
const ELIGIBLE = eligible();
/** Only the buyers of the partner bound as ?1. */
const ELIGIBLE_OWN = eligible("o.buyer IN (SELECT buyer FROM partner_refs WHERE partner=?1)");
/** Most rows in the owner's review and payout lists; what still waits comes first. */
export const PARTNER_ROWS = 100;

export function commission(net: number, renewal = false): number {
  if (!Number.isSafeInteger(net) || net <= 0) throw new RangeError("invalid_net");
  return Math.floor(net / (renewal ? 20 : 5));
}

export async function reviewPartner(db: D1Database, input: Record<string, unknown>, now = Date.now()) {
  const { action, store, order, net } = input;
  if ((store !== "play" && store !== "apple") || typeof order !== "string" || !order) return false;
  if (action === "reverse") {
    const result = await db.prepare(`UPDATE partner_orders SET state='reversed', reviewed=?
      WHERE store=? AND order_id=? AND state!='reversed'`).bind(now, store, order).run();
    return !!result.meta.changes;
  }
  if (action !== "approve" || typeof net !== "number" || !Number.isSafeInteger(net) || net <= 0) return false;
  const result = await db.prepare(`${ELIGIBLE}
    UPDATE partner_orders AS o SET state='approved', net=?,
      commission=CASE WHEN e.renewal=0 THEN ? ELSE ? END, reviewed=?
    FROM eligible e WHERE e.store=o.store AND e.order_id=o.order_id
      AND o.store=? AND o.order_id=? AND o.state='pending' AND o.purchased <= ?`)
    .bind(net, commission(net), commission(net, true), now, store, order, now - HOLD_MS).run();
  return !!result.meta.changes;
}

export async function partnerSummary(db: D1Database, partner: string) {
  return db.prepare(`${ELIGIBLE_OWN}
    SELECT COUNT(DISTINCT r.buyer) AS joined, COUNT(CASE WHEN e.renewal=0 AND COALESCE(o.state,'')!='reversed' THEN 1 END) AS purchases,
    COUNT(CASE WHEN e.renewal>0 AND COALESCE(o.state,'')!='reversed' THEN 1 END) AS renewals,
    COUNT(CASE WHEN o.state='pending' THEN 1 END) AS pending,
    COUNT(CASE WHEN o.state='reversed' THEN 1 END) AS reversed,
    COALESCE(SUM(CASE WHEN o.state='approved' THEN o.commission ELSE 0 END),0) AS approved
    FROM partner_refs r LEFT JOIN eligible e ON e.buyer=r.buyer
    LEFT JOIN partner_orders o ON o.store=e.store AND o.order_id=e.order_id WHERE r.partner=?1`)
    .bind(partner).first();
}

export type StaffPromo = {
  code: string;
  name: string;
  contact: string;
  points: number;
  joined: number;
  purchases: number;
  renewals: number;
  pending: number;
  reversed: number;
  approved: number;
  /** Invite stars (invite-stars.ts): active friends, stars given or waiting, stopped by staff. */
  active: number;
  stars: number;
  stopped: number;
};

/** Staff Invite list: newest codes with the same counts as each partner's results card. */
export async function staffPromos(db: D1Database, limit = 40): Promise<StaffPromo[]> {
  const rows = await db.prepare(`${ELIGIBLE}
    SELECT pr.code, p.name, p.contact, p.points,
      COALESCE(s.joined, 0) AS joined, COALESCE(s.purchases, 0) AS purchases,
      COALESCE(s.renewals, 0) AS renewals, COALESCE(s.pending, 0) AS pending,
      COALESCE(s.reversed, 0) AS reversed, COALESCE(s.approved, 0) AS approved,
      (SELECT COUNT(*) FROM invite_rewards i WHERE i.partner = pr.person_id) AS active,
      (SELECT COALESCE(SUM(i.stars), 0) FROM invite_rewards i WHERE i.partner = pr.person_id) AS stars,
      EXISTS (SELECT 1 FROM invite_stars_stopped x WHERE x.partner = pr.person_id) AS stopped
    FROM uji_promos pr JOIN uji_people p ON p.id = pr.person_id
    LEFT JOIN (
      SELECT r.partner AS person_id,
        COUNT(DISTINCT r.buyer) AS joined,
        COUNT(CASE WHEN e.renewal = 0 AND COALESCE(o.state, '') != 'reversed' THEN 1 END) AS purchases,
        COUNT(CASE WHEN e.renewal > 0 AND COALESCE(o.state, '') != 'reversed' THEN 1 END) AS renewals,
        COUNT(CASE WHEN o.state = 'pending' THEN 1 END) AS pending,
        COUNT(CASE WHEN o.state = 'reversed' THEN 1 END) AS reversed,
        COALESCE(SUM(CASE WHEN o.state = 'approved' THEN o.commission ELSE 0 END), 0) AS approved
      FROM partner_refs r
      LEFT JOIN eligible e ON e.buyer = r.buyer
      LEFT JOIN partner_orders o ON o.store = e.store AND o.order_id = e.order_id
      GROUP BY r.partner
    ) s ON s.person_id = pr.person_id
    ORDER BY pr.created_at DESC LIMIT ?1`).bind(limit).all<StaffPromo>();
  return rows.results ?? [];
}

export async function reviewQueue(db: D1Database) {
  return (await db.prepare(`${ELIGIBLE} SELECT c.code,e.renewal,o.store,o.order_id,o.product,o.purchased,o.state,o.net,o.commission
    FROM partner_refs r JOIN uji_promos c ON c.person_id=r.partner
    JOIN eligible e ON e.buyer=r.buyer JOIN partner_orders o ON o.store=e.store AND o.order_id=e.order_id
    ORDER BY o.state='pending' DESC, CASE WHEN o.state='pending' THEN o.purchased ELSE -o.purchased END
    LIMIT ${PARTNER_ROWS}`).all()).results.map(row => ({
      ...row, rate: row.renewal ? 5 : 20, readyAt: Number(row.purchased) + HOLD_MS,
    }));
}

// Recompute from the same eligible commissions as the dashboard. A refund after
// payment reduces future availability rather than editing the transfer history.
const BALANCE = `${ELIGIBLE_OWN}, balance AS (
  SELECT
    COALESCE((SELECT SUM(o.commission) FROM partner_refs r JOIN eligible e ON e.buyer=r.buyer
      JOIN partner_orders o ON o.store=e.store AND o.order_id=e.order_id
      WHERE r.partner=?1 AND o.state='approved'),0) AS earned,
    COALESCE(SUM(CASE WHEN status IN ('pending','processing') THEN amount END),0) AS held,
    COALESCE(SUM(CASE WHEN status='paid' THEN amount END),0) AS paid
  FROM partner_payouts WHERE partner=?1
)`;

export async function payoutBalance(db: D1Database, partner: string) {
  return db.prepare(`${BALANCE} SELECT MAX(0,earned-held-paid) AS available,
    MAX(0,paid+held-earned) AS shortfall, held, paid FROM balance`).bind(partner).first();
}

export async function payoutHistory(db: D1Database, partner?: string) {
  return (await db.prepare(`SELECT p.id,p.amount,p.method,p.provider,p.last4,p.created,p.updated,
      p.status,p.reference,p.reason,p.proof IS NOT NULL AS hasProof,c.code
    FROM partner_payouts p JOIN uji_promos c ON c.person_id=p.partner
    WHERE (?1 IS NULL OR p.partner=?1)
    ORDER BY p.status IN ('pending','processing') DESC,p.created DESC LIMIT ${PARTNER_ROWS}`).bind(partner ?? null).all()).results;
}

type Withdrawal = {
  id: string; amount: number; method: string; provider: string; number: string; holder: string;
};

export function validWithdrawal(v: Withdrawal) {
  return Number.isSafeInteger(v.amount) && v.amount >= MIN_PAYOUT &&
    typeof v.provider === "string" && /^[\p{L}\d][\p{L}\d .&-]{1,39}$/u.test(v.provider) &&
    typeof v.holder === "string" && /^[\p{L}][\p{L}\p{M} .,'’-]{0,79}$/u.test(v.holder) &&
    typeof v.number === "string" && !/^0+$/.test(v.number) &&
    ((v.method === "bank" && /^\d{6,24}$/.test(v.number)) ||
     (v.method === "wallet" && /^(?:08|628)\d{8,12}$/.test(v.number)));
}

export async function requestPayout(db: D1Database, partner: string, v: Withdrawal, encrypted: string) {
  if (!validWithdrawal(v) || !encrypted) return false;
  const now = Date.now();
  const out = await db.prepare(`${BALANCE}
    INSERT OR IGNORE INTO partner_payouts
      (partner,id,amount,method,provider,last4,destination,status,created,updated)
    SELECT ?1,?2,?3,?4,?5,?6,?7,'pending',?8,?8 FROM balance
    WHERE held=0 AND earned-paid>=?3 AND EXISTS(SELECT 1 FROM uji_promos WHERE person_id=?1)`)
    .bind(partner, v.id, v.amount, v.method, v.provider, v.number.slice(-4), encrypted, now).run();
  return !!out.meta.changes;
}

export async function cancelPayout(db: D1Database, partner: string, id: string) {
  const out = await db.prepare(`UPDATE partner_payouts SET status='cancelled',destination=NULL,updated=?
    WHERE id=? AND partner=? AND status='pending'`).bind(Date.now(), id, partner).run();
  return !!out.meta.changes;
}

export async function startPayout(db: D1Database, id: string, partner: string) {
  // Acquire the transfer before showing the destination. A simultaneous second
  // session cannot start a transfer, and a pending reversal blocks the first.
  const out = await db.prepare(`${BALANCE}
    UPDATE partner_payouts SET status='processing',verified_at=?2,updated=?2
    WHERE id=?3 AND partner=?1 AND status='pending'
      AND EXISTS(SELECT 1 FROM balance WHERE earned>=held+paid)`).bind(partner, Date.now(), id).run();
  return !!out.meta.changes;
}

export async function closePayout(db: D1Database, id: string, action: "paid" | "reject", text: string, proof?: string) {
  if (action === "paid") {
    if (!/^[A-Za-z0-9][A-Za-z0-9._/-]{3,79}$/.test(text)) return false;
    const out = await db.prepare(`UPDATE OR IGNORE partner_payouts SET status='paid',reference=?,
      proof=?,destination=NULL,updated=? WHERE id=? AND status='processing'`)
      .bind(text, proof ?? null, Date.now(), id).run();
    return !!out.meta.changes;
  }
  if (action !== "reject" || !text.trim() || text.length > 200) return false;
  const out = await db.prepare(`UPDATE partner_payouts SET status='rejected',reason=?,destination=NULL,
    updated=? WHERE id=? AND status IN ('pending','processing')`).bind(text.trim(), Date.now(), id).run();
  return !!out.meta.changes;
}
