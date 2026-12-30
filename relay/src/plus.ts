/**
 * Krida Plus subscription verification. Status is authoritative on the relay: clients
 * post a purchase token / original transaction id after buy or restore; Play RTDN and
 * App Store Server Notifications keep the row fresh. A store receipt alone never
 * means the Shop card says "You're on Plus".
 */
import { readTrial, startTrial } from "./trial";
import { moneyFromApple, moneyFromPlayOrder, recordOrder, reverseOrder, type OrderMoney } from "./orders";
import { recordSale, reverseSale, type Sale } from "./partner";
import type { Env } from "./index";
import { logError, logFailure } from "./log";
import { verifyAppleJws, verifyGooglePush } from "./webhook-auth";

export const PLUS_PRODUCT_ID = "krida_plus_monthly";
export const YEARLY_PRODUCT_ID = "krida_plus_yearly";
export const PLUS_MONTHLY_STARS = 100;
export const PLUS_ITEMS = ["frame_plus", "emotes_plus", "dice_ocean", "dice_orchid"];
const isPlus = (id?: string) => id === PLUS_PRODUCT_ID || id === YEARLY_PRODUCT_ID;

export const PLUS_SCHEMA = [
  `CREATE TABLE IF NOT EXISTS plus (
     user_id TEXT PRIMARY KEY,
     status TEXT NOT NULL,
     store TEXT NOT NULL,
     original_id TEXT NOT NULL,
     product_id TEXT NOT NULL,
     period_end INTEGER,
     updated_at INTEGER NOT NULL,
     stars_period TEXT,
     test INTEGER)`,
  `CREATE UNIQUE INDEX IF NOT EXISTS plus_original ON plus (store, original_id)`,
];

/** `test` is 1 for a Sandbox, TestFlight or Play license-tester purchase, null until known. */
export async function ensurePlusTest(db: D1Database) {
  const cols = (await db.prepare("PRAGMA table_info(plus)").all<{ name: string }>()).results ?? [];
  if (cols.length && !cols.some((r) => r.name === "test")) {
    await db.prepare("ALTER TABLE plus ADD COLUMN test INTEGER").run();
  }
}

type PlusStatus = "none" | "active" | "grace" | "expired" | "refunded";
type Store = "play" | "apple";

type User = { id: string; name: string; avatar: string; picture: string | null };

type PlusRow = {
  user_id: string;
  status: string;
  store: string;
  original_id: string;
  product_id: string;
  period_end: number | null;
  updated_at: number;
  stars_period: string | null;
};

type Verified = {
  status: Exclude<PlusStatus, "none">;
  store: Store;
  test: boolean;
  originalId: string;
  productId: string;
  periodEnd: number | null;
  starsPeriod: string | null;
  purchaseStart?: number;
  sale?: Sale;
  money?: OrderMoney | null;
};

const GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token";
const PLAY_SCOPE = "https://www.googleapis.com/auth/androidpublisher";
const APPLE_AUD = "appstoreconnect-v1";
const APPLE_PROD = "https://api.storekit.itunes.apple.com";
const APPLE_SANDBOX = "https://api.storekit-sandbox.itunes.apple.com";

let playAccess: { at: number; token: string } | undefined;
let appleJwt: { at: number; value: string; kid: string } | undefined;

/** Routes under /v1/plus. Caller already ensured schema. */
export async function routePlus(
  env: Env,
  db: D1Database,
  user: User | null,
  request: Request,
  path: string,
  method: string,
  input: Record<string, unknown>,
): Promise<Response> {
  if (path === "/v1/plus/play-rtdn" && method === "POST") {
    return playRtdn(env, db, request, input);
  }
  if (path === "/v1/plus/apple" && method === "POST") {
    return appleNotify(env, db, input);
  }
  if (!user) return fail(401, "unauthorized");
  if (path === "/v1/plus" && method === "GET") return getPlus(db, user);
  if (path === "/v1/plus/trial" && method === "POST") return beginTrial(db, user);
  if (path === "/v1/plus/verify" && method === "POST") return verifyPlus(env, db, user, input);
  return fail(404, "not_found");
}

async function getPlus(db: D1Database, user: User): Promise<Response> {
  return json(await fullPlus(db, user));
}

/** `status` is the store's alone; the free days come beside it, so an app that doesn't know them is unchanged. */
async function fullPlus(db: D1Database, user: User) {
  const plus = publicPlus(await loadPlus(db, user.id));
  return plus.status === "active" || plus.status === "grace" ? plus : { ...plus, ...await readTrial(db, user.id) };
}

async function beginTrial(db: D1Database, user: User): Promise<Response> {
  const { status } = publicPlus(await loadPlus(db, user.id));
  if (status === "active" || status === "grace") return fail(409, "already_plus");
  if (!await startTrial(db, user.id)) return fail(409, "trial_used");
  return json(await fullPlus(db, user));
}

async function verifyPlus(
  env: Env,
  db: D1Database,
  user: User,
  input: Record<string, unknown>,
): Promise<Response> {
  const store = input.store === "play" || input.store === "apple" ? input.store : "";
  if (!store) return fail(400, "bad_request");
  let verified: Verified;
  try {
    if (store === "play") {
      const token = typeof input.purchaseToken === "string" ? input.purchaseToken : "";
      if (!token) return fail(400, "bad_request");
      verified = await verifyPlay(env, token);
    } else {
      const original =
        typeof input.originalTransactionId === "string"
          ? input.originalTransactionId
          : typeof input.originalTransactionId === "number"
            ? String(input.originalTransactionId)
            : "";
      if (!original) return fail(400, "bad_request");
      verified = await verifyApple(env, original);
    }
  } catch (e) {
    if (!(e instanceof PlusError)) logError("plus.verify", e);
    const code = e instanceof PlusError ? e.code : "verify_failed";
    const status = e instanceof PlusError ? e.status : 502;
    return fail(status, code);
  }
  if (!isPlus(verified.productId)) return fail(400, "bad_product");
  const row = await applyVerified(env, db, user.id, verified);
  return json(publicPlus(row));
}

async function playRtdn(
  env: Env,
  db: D1Database,
  request: Request,
  input: Record<string, unknown>,
): Promise<Response> {
  const auth = request.headers.get("Authorization");
  if (!env.PLAY_RTDN_PUSH_EMAIL || !env.PLAY_RTDN_AUDIENCE ||
      !auth?.startsWith("Bearer ") ||
      !await verifyGooglePush(auth.slice(7), env.PLAY_RTDN_AUDIENCE, env.PLAY_RTDN_PUSH_EMAIL)) {
    return fail(401, "unauthorized");
  }
  const message = input.message as { data?: string } | undefined;
  const raw = typeof message?.data === "string" ? message.data : "";
  if (!raw) return new Response(null, { status: 204 });
  let payload: {
    packageName?: string;
    voidedPurchaseNotification?: { orderId?: string };
    subscriptionNotification?: { purchaseToken?: string; subscriptionId?: string };
  };
  try {
    payload = JSON.parse(atob(raw.replace(/-/g, "+").replace(/_/g, "/")));
  } catch {
    return fail(400, "bad_request");
  }
  const voided = payload.voidedPurchaseNotification?.orderId;
  if (voided && payload.packageName === (env.PLAY_PACKAGE_NAME ?? "com.ardeman.krida")) {
    await reverseSale(db, "play", voided);
    await reverseOrder(db, "play", voided);
    return new Response(null, { status: 204 });
  }
  const token = payload.subscriptionNotification?.purchaseToken;
  if (!token) return new Response(null, { status: 204 });
  const pkg = env.PLAY_PACKAGE_NAME ?? "com.ardeman.krida";
  if (payload.packageName !== pkg) {
    return new Response(null, { status: 204 });
  }
  let verified: Verified;
  try {
    verified = await verifyPlay(env, token);
  } catch (error) {
    if (error instanceof PlusError && error.code === "invalid_purchase") return new Response(null, { status: 204 });
    if (!(error instanceof PlusError)) logError("plus.playRtdn", error);
    return fail(503, "play_unavailable");
  }
  const row = await db
    .prepare("SELECT user_id FROM plus WHERE store = ? AND original_id = ?")
    .bind("play", await sha256(token))
    .first<{ user_id: string }>();
  if (row) await applyVerified(env, db, row.user_id, verified);
  else if (verified.sale) await rememberSale(env, db, verified.sale, verified.money);
  return new Response(null, { status: 204 });
}

async function appleNotify(
  env: Env,
  db: D1Database,
  input: Record<string, unknown>,
): Promise<Response> {
  const signed = typeof input.signedPayload === "string" ? input.signedPayload : "";
  if (!signed) return fail(400, "bad_request");
  let original: string;
  let notifiedSale: Sale | undefined;
  let notifiedMoney: OrderMoney | null = null;
  let environment: "Production" | "Sandbox";
  try {
    const notification = await verifyAppleJws<{
      notificationType?: string;
      data?: { signedTransactionInfo?: string; bundleId?: string; appAppleId?: number; environment?: string };
    }>(signed);
    const data = notification.data;
    if (!data) return new Response(null, { status: 204 });
    if (!env.APPLE_BUNDLE_ID || data.bundleId !== env.APPLE_BUNDLE_ID ||
        (data.environment !== "Production" && data.environment !== "Sandbox") ||
        (data.environment === "Production" && (!env.APPLE_APP_ID || String(data.appAppleId) !== env.APPLE_APP_ID))) {
      return fail(401, "unauthorized");
    }
    if (!data.signedTransactionInfo) return new Response(null, { status: 204 });
    const tx = await verifyAppleJws<AppleTransaction>(data.signedTransactionInfo);
    if (tx.bundleId !== data.bundleId || tx.environment !== data.environment) return fail(401, "unauthorized");
    if (tx.environment === "Production" && tx.transactionId &&
        (notification.notificationType === "REFUND" || notification.notificationType === "REVOKE")) {
      await reverseSale(db, "apple", tx.transactionId);
      await reverseOrder(db, "apple", tx.transactionId);
      if (tx.originalTransactionId && tx.originalTransactionId !== tx.transactionId) {
        await reverseOrder(db, "apple", tx.originalTransactionId);
      }
    }
    if (!isPlus(tx.productId) || !tx.originalTransactionId) return new Response(null, { status: 204 });
    if (notification.notificationType === "DID_RENEW") {
      notifiedSale = appleSale(tx);
      notifiedMoney = moneyFromApple(tx.price, tx.currency);
    }
    original = tx.originalTransactionId;
    environment = data.environment;
  } catch {
    return fail(401, "unauthorized");
  }
  let verified: Verified;
  try {
    verified = await verifyApple(env, original, environment);
  } catch (error) {
    if (error instanceof PlusError && error.code === "invalid_purchase") return new Response(null, { status: 204 });
    if (!(error instanceof PlusError)) logError("plus.appleNotify", error);
    return fail(503, "apple_iap_unavailable");
  }
  const row = await db
    .prepare("SELECT user_id FROM plus WHERE store = ? AND original_id = ?")
    .bind("apple", original)
    .first<{ user_id: string }>();
  if (row) {
    // A delayed notification can describe an earlier month than the latest status.
    if (notifiedSale) {
      await recordSale(db, row.user_id, notifiedSale);
      await rememberSale(env, db, notifiedSale, notifiedMoney);
    }
    await applyVerified(env, db, row.user_id, verified);
  } else if (notifiedSale) {
    await rememberSale(env, db, notifiedSale, notifiedMoney);
  }
  return new Response(null, { status: 204 });
}

async function applyVerified(env: Env, db: D1Database, userId: string, v: Verified): Promise<PlusRow | null> {
  const now = Date.now();
  const prev = await loadPlus(db, userId);
  let starsPeriod = prev?.stars_period ?? null;
  if (v.status !== "refunded" && prev?.product_id === YEARLY_PRODUCT_ID && (prev.period_end !== v.periodEnd || v.status === "expired")) {
    starsPeriod = await creditAnnualMonths(db, prev, now);
  }
  if (v.productId === YEARLY_PRODUCT_ID) {
    // Accelerated sandbox terms must not look like eleven missed monthly grants.
    if (v.purchaseStart && v.periodEnd && v.periodEnd - v.purchaseStart < 300 * DAY_MS &&
        v.starsPeriod && v.starsPeriod !== starsPeriod) {
      await grantPlusStars(db, userId, v.starsPeriod);
      starsPeriod = v.starsPeriod;
    }
    starsPeriod = await creditAnnualMonths(db, {
      user_id: userId, status: v.status, product_id: v.productId, period_end: v.periodEnd, stars_period: starsPeriod,
    }, now);
  } else if (
    (v.status === "active" || v.status === "grace") &&
    v.starsPeriod &&
    v.starsPeriod !== starsPeriod
  ) {
    await grantPlusStars(db, userId, v.starsPeriod);
    starsPeriod = v.starsPeriod;
  }
  await db
    .prepare(
      `INSERT INTO plus (user_id, status, store, original_id, product_id, period_end, updated_at, stars_period, test)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
       ON CONFLICT(user_id) DO UPDATE SET
         status = excluded.status, store = excluded.store, original_id = excluded.original_id,
         product_id = excluded.product_id, period_end = excluded.period_end,
         updated_at = excluded.updated_at, stars_period = excluded.stars_period, test = excluded.test`,
    )
    .bind(
      userId,
      v.status,
      v.store,
      v.originalId,
      v.productId,
      v.periodEnd,
      now,
      starsPeriod,
      v.test ? 1 : 0,
    )
    .run();

  if (v.status === "active" || v.status === "grace") {
    await grantPlusCosmetics(db, userId);
  } else {
    await revokePlusCosmetics(db, userId);
  }
  if (v.sale && v.status === "active") await recordSale(db, userId, v.sale);
  if (v.sale) await rememberSale(env, db, v.sale, v.money);
  if (v.sale && v.status === "refunded") await reverseOrder(db, v.sale.store, v.sale.order);
  return loadPlus(db, userId);
}

// Derive each anniversary independently so a short February never shifts March.
export function annualPeriods(end: number, now: number): string[] {
  const expiry = new Date(end);
  const boundary = (offset: number) => {
    const d = new Date(end);
    d.setUTCMonth(expiry.getUTCMonth() - offset, 1);
    const last = Date.UTC(d.getUTCFullYear(), d.getUTCMonth() + 1, 0);
    d.setUTCDate(Math.min(expiry.getUTCDate(), new Date(last).getUTCDate()));
    return d.getTime();
  };
  const keys: string[] = [];
  for (let i = 12; i > 0 && boundary(i) <= now; i--) {
    keys.push(periodKeyFromEnd(boundary(i - 1)));
  }
  return keys;
}

type BonusRow = Pick<PlusRow, "user_id" | "status" | "product_id" | "period_end" | "stars_period">;

async function creditAnnualMonths(db: D1Database, row: BonusRow, now: number) {
  let last = row.stars_period;
  if (!row.period_end || row.product_id !== YEARLY_PRODUCT_ID ||
      (row.status !== "active" && row.status !== "grace")) return last;
  for (const key of annualPeriods(row.period_end, now)) {
    if (last && key <= last) continue;
    await grantPlusStars(db, row.user_id, key);
    last = key;
  }
  return last;
}

export async function syncAnnualBonus(db: D1Database, userId: string, now = Date.now()) {
  const row = await loadPlus(db, userId);
  if (!row || row.product_id !== YEARLY_PRODUCT_ID) return;
  const last = await creditAnnualMonths(db, row, now);
  if (last && last !== row.stars_period) {
    await db.prepare(`UPDATE plus SET stars_period = ? WHERE user_id = ? AND period_end = ?
      AND (stars_period IS NULL OR stars_period < ?)`).bind(last, userId, row.period_end, last).run();
  }
}

async function grantPlusStars(db: D1Database, userId: string, periodKey: string): Promise<void> {
  const grantKey = `plus_stars:${periodKey}`;
  const now = Date.now();
  // Check the grant and increment inside one D1 transaction, including concurrent restores.
  await db.batch([
    db.prepare(`INSERT INTO progress (user_id, snapshot, updated_at)
      SELECT ?, json_object('totalXp', 0, 'stars', ?), ?
      WHERE NOT EXISTS (SELECT 1 FROM progress_grants WHERE user_id = ? AND grant_key = ?)
      ON CONFLICT(user_id) DO UPDATE SET snapshot = json_set(progress.snapshot, '$.stars',
        max(0, coalesce(json_extract(progress.snapshot, '$.stars'), 0)) + ?), updated_at = excluded.updated_at`)
      .bind(userId, PLUS_MONTHLY_STARS, now, userId, grantKey, PLUS_MONTHLY_STARS),
    db.prepare("INSERT OR IGNORE INTO progress_grants (user_id, grant_key, created_at) VALUES (?, ?, ?)")
      .bind(userId, grantKey, now),
  ]);
}

async function grantPlusCosmetics(db: D1Database, userId: string): Promise<void> {
  const row = await db
    .prepare("SELECT snapshot FROM cosmetics WHERE user_id = ?")
    .bind(userId)
    .first<{ snapshot: string }>();
  let owned: string[] = [];
  let equipped: Record<string, string> = {};
  if (row?.snapshot) {
    try {
      const parsed = JSON.parse(row.snapshot) as { owned?: string[]; equipped?: Record<string, string> };
      if (Array.isArray(parsed.owned)) owned = parsed.owned;
      if (parsed.equipped && typeof parsed.equipped === "object") equipped = parsed.equipped;
    } catch {
      /* empty */
    }
  }
  const next = new Set(owned);
  for (const id of PLUS_ITEMS) next.add(id);
  const snap = JSON.stringify({ owned: [...next], equipped });
  await db
    .prepare(
      `INSERT INTO cosmetics (user_id, snapshot, updated_at) VALUES (?, ?, ?)
       ON CONFLICT(user_id) DO UPDATE SET snapshot = excluded.snapshot, updated_at = excluded.updated_at`,
    )
    .bind(userId, snap, Date.now())
    .run();
}

async function revokePlusCosmetics(db: D1Database, userId: string): Promise<void> {
  const row = await db
    .prepare("SELECT snapshot FROM cosmetics WHERE user_id = ?")
    .bind(userId)
    .first<{ snapshot: string }>();
  if (!row?.snapshot) return;
  let owned: string[] = [];
  let equipped: Record<string, string> = {};
  try {
    const parsed = JSON.parse(row.snapshot) as { owned?: string[]; equipped?: Record<string, string> };
    if (Array.isArray(parsed.owned)) owned = parsed.owned;
    if (parsed.equipped && typeof parsed.equipped === "object") equipped = { ...parsed.equipped };
  } catch {
    return;
  }
  const nextOwned = owned.filter((id) => !PLUS_ITEMS.includes(id));
  for (const [slot, id] of Object.entries(equipped)) {
    if (PLUS_ITEMS.includes(id)) delete equipped[slot];
  }
  await db
    .prepare(
      `UPDATE cosmetics SET snapshot = ?, updated_at = ? WHERE user_id = ?`,
    )
    .bind(JSON.stringify({ owned: nextOwned, equipped }), Date.now(), userId)
    .run();
}

async function loadPlus(db: D1Database, userId: string): Promise<PlusRow | null> {
  return (
    (await db
      .prepare(
        "SELECT user_id, status, store, original_id, product_id, period_end, updated_at, stars_period FROM plus WHERE user_id = ?",
      )
      .bind(userId)
      .first<PlusRow>()) ?? null
  );
}

function publicPlus(row: PlusRow | null): {
  status: PlusStatus;
  periodEnd?: number;
  store?: Store;
} {
  if (!row) return { status: "none" };
  const status = (["active", "grace", "expired", "refunded"].includes(row.status)
    ? row.status
    : "none") as PlusStatus;
  const out: { status: PlusStatus; periodEnd?: number; store?: Store } = { status };
  if (row.period_end != null) out.periodEnd = Number(row.period_end);
  if (row.store === "play" || row.store === "apple") out.store = row.store;
  return out;
}

/** Exported for unit tests. */
export function mapPlaySubscriptionState(state: string, expiryTime?: string | null): Exclude<PlusStatus, "none"> {
  switch (state) {
    case "SUBSCRIPTION_STATE_ACTIVE":
    case "SUBSCRIPTION_STATE_CANCELED":
      return "active";
    case "SUBSCRIPTION_STATE_IN_GRACE_PERIOD":
      return "grace";
    case "SUBSCRIPTION_STATE_EXPIRED":
    case "SUBSCRIPTION_STATE_ON_HOLD":
    case "SUBSCRIPTION_STATE_PAUSED":
      return "expired";
    default:
      if (expiryTime && Date.parse(expiryTime) > Date.now()) return "active";
      return "expired";
  }
}

/** Exported for unit tests. */
export function mapAppleStatus(status: number | string): Exclude<PlusStatus, "none"> {
  const n = typeof status === "string" ? Number(status) : status;
  // 1 Active, 2 Expired, 3 Billing Retry, 4 Billing Grace, 5 Revoked
  if (n === 1) return "active";
  if (n === 4 || n === 3) return "grace";
  if (n === 5) return "refunded";
  return "expired";
}

// A subscription's startTime stays fixed across Play renewals. Use the order
// timestamp, or start the hold conservatively at first observation if unavailable.
async function playRenewal(pkg: string, access: string, order: string): Promise<Sale | undefined> {
  const match = /^(.+)\.\.([012])$/.exec(order);
  if (!match) return;
  let purchased = Date.now();
  try {
    const url = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/" +
      `${encodeURIComponent(pkg)}/orders/${encodeURIComponent(order)}`;
    const res = await fetch(url, { headers: { Authorization: "Bearer " + access } });
    if (res.ok) {
      const details = await res.json<{ createTime?: string; orderId?: string }>();
      const created = Date.parse(details.createTime ?? "");
      if (details.orderId === order && Number.isFinite(created)) purchased = created;
    }
  } catch (e) {
    // An order lookup must not block subscription access.
    logError("play order", e);
  }
  return { store: "play", order, product: PLUS_PRODUCT_ID, purchased,
    renewal: { original: match[1], sequence: Number(match[2]) + 1 } };
}

type AppleTransaction = {
  productId?: string; originalTransactionId?: string; environment?: string;
  transactionId?: string; price?: number; currency?: string; purchaseDate?: number; expiresDate?: number;
  transactionReason?: string; revocationDate?: number; bundleId?: string;
  inAppOwnershipType?: string;
};

function appleSale(tx: AppleTransaction): Sale | undefined {
  const { productId: product, transactionId: order, originalTransactionId: original, purchaseDate: purchased } = tx;
  if (!product || !isPlus(product) || !order || !original || !purchased || tx.environment !== "Production" ||
      tx.price === 0 || tx.revocationDate) return;
  if (order === original) return { store: "apple", order, product, purchased };
  if (product === PLUS_PRODUCT_ID && tx.transactionReason === "RENEWAL") {
    return { store: "apple", order, product, purchased, renewal: { original } };
  }
}

async function verifyPlay(env: Env, purchaseToken: string): Promise<Verified> {
  const pkg = env.PLAY_PACKAGE_NAME ?? "com.ardeman.krida";
  const access = await playAccessToken(env);
  const url =
    `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/` +
    `${encodeURIComponent(pkg)}/purchases/subscriptionsv2/tokens/${encodeURIComponent(purchaseToken)}`;
  const res = await fetch(url, { headers: { Authorization: `Bearer ${access}` } });
  if (!res.ok) {
    const text = await res.text();
    if (res.status === 404 || res.status === 400) throw new PlusError(400, "invalid_purchase");
    logFailure("play verify", res.status, text);
    throw new PlusError(502, "play_unavailable");
  }
  const body = (await res.json()) as {
    testPurchase?: unknown;
    latestOrderId?: string;
    startTime?: string;
    subscriptionState?: string;
    lineItems?: Array<{
      productId?: string;
      expiryTime?: string;
      latestSuccessfulOrderId?: string;
      offerDetails?: { basePlanId?: string; offerId?: string };
    }>;
  };
  const item =
    body.lineItems?.find((l) => l.productId === PLUS_PRODUCT_ID) ?? body.lineItems?.[0];
  if (item?.productId !== PLUS_PRODUCT_ID) throw new PlusError(400, "invalid_purchase");
  // Both Play base plans share a SKU. Normalize the yearly plan to the Apple ID in D1.
  const productId = item.offerDetails?.basePlanId === "yearly" ? YEARLY_PRODUCT_ID : PLUS_PRODUCT_ID;
  const order = item.latestSuccessfulOrderId ?? body.latestOrderId;
  let sale: Sale | undefined;
  if (order && !body.testPurchase && !item.offerDetails?.offerId) {
    if (order.includes("..")) {
      if (productId === PLUS_PRODUCT_ID) sale = await playRenewal(pkg, access, order);
    } else if (body.startTime) {
      sale = { store: "play", order, product: productId, purchased: Date.parse(body.startTime) };
    }
  }
  const expiry = item?.expiryTime ?? null;
  const status = mapPlaySubscriptionState(body.subscriptionState ?? "", expiry);
  const periodEnd = expiry ? Date.parse(expiry) : null;
  const starsPeriod =
    periodEnd && Number.isFinite(periodEnd)
      ? periodKeyFromEnd(periodEnd)
      : periodKeyFromEnd(Date.now() + 30 * DAY_MS);
  return {
    status,
    store: "play",
    test: !!body.testPurchase,
    sale,
    money: sale ? await playOrderMoney(env, sale.order) : null,
    purchaseStart: body.startTime ? Date.parse(body.startTime) : undefined,
    originalId: await sha256(purchaseToken),
    productId,
    periodEnd: Number.isFinite(periodEnd as number) ? periodEnd : null,
    starsPeriod: status === "active" || status === "grace" ? starsPeriod : null,
  };
}

async function verifyApple(
  env: Env,
  originalTransactionId: string,
  environment?: "Production" | "Sandbox",
): Promise<Verified> {
  if (!appleIapConfigured(env)) throw new PlusError(503, "apple_iap_unavailable");
  const token = await appleApiToken(env);
  const path = `/inApps/v1/subscriptions/${encodeURIComponent(originalTransactionId)}`;
  const origin = environment === "Sandbox" ? APPLE_SANDBOX : APPLE_PROD;
  let res = await fetch(`${origin}${path}`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  if (!environment && (res.status === 404 || res.status === 400)) {
    res = await fetch(`${APPLE_SANDBOX}${path}`, {
      headers: { Authorization: `Bearer ${token}` },
    });
  }
  if (!res.ok) {
    const text = await res.text();
    if (res.status === 404 || res.status === 400) throw new PlusError(400, "invalid_purchase");
    logFailure("apple verify", res.status, text);
    throw new PlusError(502, "apple_iap_unavailable");
  }
  const body = (await res.json()) as {
    data?: Array<{
      lastTransactions?: Array<{ status?: number; signedTransactionInfo?: string }>;
    }>;
  };
  const last = body.data?.[0]?.lastTransactions?.[0];
  if (!last?.signedTransactionInfo) throw new PlusError(400, "invalid_purchase");
  const tx = decodeJwtPayload(last.signedTransactionInfo) as AppleTransaction;
  const productId = tx.productId;
  if (!productId || !isPlus(productId)) throw new PlusError(400, "invalid_purchase");
  const status = mapAppleStatus(last.status ?? 2);
  const periodEnd = typeof tx.expiresDate === "number" ? tx.expiresDate : null;
  const starsPeriod =
    periodEnd != null ? periodKeyFromEnd(periodEnd) : periodKeyFromEnd(Date.now() + 30 * DAY_MS);
  return {
    status,
    store: "apple",
    test: tx.environment !== "Production",
    sale: appleSale(tx),
    money: moneyFromApple(tx.price, tx.currency),
    purchaseStart: tx.purchaseDate,
    originalId: tx.originalTransactionId ?? originalTransactionId,
    productId,
    periodEnd,
    starsPeriod: status === "active" || status === "grace" ? starsPeriod : null,
  };
}

/** Remove Ads ownership stays native. The store response is what the dashboard counts. */
export async function verifyRemoveAds(env: Env, db: D1Database, buyer: string | null, input: Record<string, unknown>) {
  const receipt = input.receipt;
  if ((input.store !== "play" && input.store !== "apple") || typeof receipt !== "string" || !receipt || receipt.length > 2000) {
    return fail(400, "bad_request");
  }
  const sale = await readRemoveAds(env, input);
  if (!sale) return fail(400, "invalid_purchase");
  await rememberSale(env, db, sale.sale, sale.money);
  if (buyer && await db.prepare("SELECT 1 FROM partner_refs WHERE buyer=?").bind(buyer).first()) {
    await recordSale(db, buyer, sale.sale);
  }
  return json({ ok: true });
}

async function readRemoveAds(env: Env, input: Record<string, unknown>): Promise<{ sale: Sale; money: OrderMoney | null } | null> {
  const { store, receipt } = input;
  if (typeof receipt !== "string" || !receipt || receipt.length > 2000) return null;
  const product = "hapus_iklan";
  if (store === "play") {
    const pkg = env.PLAY_PACKAGE_NAME ?? "com.ardeman.krida";
    const url = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${encodeURIComponent(pkg)}` +
      `/purchases/products/${product}/tokens/${encodeURIComponent(receipt)}`;
    const res = await fetch(url, { headers: { Authorization: "Bearer " + await playAccessToken(env) } });
    if (!res.ok) return null;
    const tx = await res.json<{ orderId?: string; purchaseTimeMillis?: string; purchaseState?: number; purchaseType?: number }>();
    if (!tx.orderId || tx.purchaseState !== 0 || tx.purchaseType != null) return null;
    const sale = { store, product, order: tx.orderId, purchased: Number(tx.purchaseTimeMillis) } as Sale;
    return { sale, money: await playOrderMoney(env, sale.order) };
  }
  if (store === "apple" && /^\d{1,30}$/.test(receipt)) {
    const res = await fetch(`${APPLE_PROD}/inApps/v1/transactions/${receipt}`, {
      headers: { Authorization: "Bearer " + await appleApiToken(env) },
    });
    if (!res.ok) return null;
    const info = await res.json<{ signedTransactionInfo?: string }>();
    if (!info.signedTransactionInfo) return null;
    const tx = decodeJwtPayload(info.signedTransactionInfo) as AppleTransaction;
    if (tx.bundleId === env.APPLE_BUNDLE_ID && tx.environment === "Production" &&
        tx.productId === product && tx.transactionId === receipt && !tx.revocationDate &&
        tx.inAppOwnershipType === "PURCHASED" && tx.price !== 0 && tx.purchaseDate) {
      return {
        sale: { store, product, order: receipt, purchased: Number(tx.purchaseDate) },
        money: moneyFromApple(tx.price, tx.currency),
      };
    }
  }
  return null;
}

async function rememberSale(env: Env, db: D1Database, sale: Sale, money?: OrderMoney | null) {
  const amounts = money ?? (sale.store === "play" ? await playOrderMoney(env, sale.order) : null);
  await recordOrder(db, { store: sale.store, order: sale.order, product: sale.product, purchased: sale.purchased, money: amounts });
}

async function playOrderMoney(env: Env, order: string): Promise<OrderMoney | null> {
  try {
    const pkg = env.PLAY_PACKAGE_NAME ?? "com.ardeman.krida";
    const url = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/" +
      `${encodeURIComponent(pkg)}/orders/${encodeURIComponent(order)}`;
    const res = await fetch(url, { headers: { Authorization: "Bearer " + await playAccessToken(env) } });
    if (!res.ok) return null;
    return moneyFromPlayOrder(await res.json());
  } catch (e) {
    logError("play order money", e);
    return null;
  }
}

/** Partner rows already store the Play order id, so the dashboard can fill those amounts. */
export async function backfillPlayOrders(env: Env, db: D1Database) {
  if (!env.PLAY_SERVICE_ACCOUNT_JSON) return;
  const rows = await db.prepare(
    `SELECT order_id AS id, product, purchased, state FROM partner_orders
     WHERE store = 'play' AND order_id NOT IN (SELECT order_id FROM store_orders WHERE store = 'play')
     LIMIT 20`,
  ).all<{ id: string; product: string; purchased: number; state: string }>();
  for (const row of rows.results) {
    try {
      const money = await playOrderMoney(env, row.id);
      if (!money) continue;
      await recordOrder(db, { store: "play", order: row.id, product: row.product, purchased: row.purchased, money });
      if (row.state === "reversed") await reverseOrder(db, "play", row.id);
    } catch (e) {
      logError("play order backfill", e);
    }
  }
}

/** Existing Apple Plus rows already store the transaction id, so the dashboard can fill their amounts. */
export async function backfillAppleOrders(env: Env, db: D1Database) {
  if (!appleIapConfigured(env)) return;
  const rows = await db.prepare(
    `SELECT original_id AS id, product_id AS product FROM plus WHERE store = 'apple' AND COALESCE(test, 0) = 0
     AND original_id NOT IN (SELECT order_id FROM store_orders WHERE store = 'apple')`,
  ).all<{ id: string; product: string }>();
  for (const row of rows.results.slice(0, 20)) {
    try {
      const res = await fetch(`${APPLE_PROD}/inApps/v1/transactions/${encodeURIComponent(row.id)}`, {
        headers: { Authorization: "Bearer " + await appleApiToken(env) },
      });
      if (!res.ok) continue;
      const info = await res.json<{ signedTransactionInfo?: string }>();
      if (!info.signedTransactionInfo) continue;
      const tx = decodeJwtPayload(info.signedTransactionInfo) as AppleTransaction;
      if (tx.environment !== "Production" || tx.productId !== row.product || !tx.purchaseDate) continue;
      // A renewal's amount belongs to the renewal notification, not this first-purchase row.
      if (tx.transactionReason === "RENEWAL") continue;
      await recordOrder(db, {
        store: "apple", order: row.id, product: row.product, purchased: tx.purchaseDate,
        money: moneyFromApple(tx.price, tx.currency),
      });
      if (tx.revocationDate) await reverseOrder(db, "apple", row.id);
    } catch (e) {
      logError("apple order backfill", e);
    }
  }
}

/** Apple rows saved before `test` existed. Play rows keep only a token hash, so they stay unknown. */
export async function backfillPlusTests(env: Env, db: D1Database) {
  if (!appleIapConfigured(env)) return;
  const rows = await db.prepare(
    `SELECT user_id, original_id FROM plus WHERE store = 'apple' AND test IS NULL LIMIT 20`,
  ).all<{ user_id: string; original_id: string }>();
  for (const row of rows.results) {
    try {
      const v = await verifyApple(env, row.original_id);
      await db.prepare("UPDATE plus SET test = ? WHERE user_id = ? AND test IS NULL")
        .bind(v.test ? 1 : 0, row.user_id).run();
    } catch (e) {
      if (!(e instanceof PlusError)) logError("plus test backfill", e);
    }
  }
}

async function playAccessToken(env: Env): Promise<string> {
  const raw = env.PLAY_SERVICE_ACCOUNT_JSON;
  if (!raw) throw new PlusError(503, "play_unavailable");
  const now = Date.now();
  if (playAccess && now - playAccess.at < 50 * 60_000) return playAccess.token;
  let sa: { client_email: string; private_key: string; token_uri?: string };
  try {
    sa = JSON.parse(raw);
  } catch {
    throw new PlusError(503, "play_unavailable");
  }
  const iat = Math.floor(now / 1000);
  const claim = {
    iss: sa.client_email,
    scope: PLAY_SCOPE,
    aud: sa.token_uri ?? GOOGLE_TOKEN_URL,
    iat,
    exp: iat + 3600,
  };
  const assertion = await signRs256(sa.private_key, { alg: "RS256", typ: "JWT" }, claim);
  const res = await fetch(sa.token_uri ?? GOOGLE_TOKEN_URL, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });
  if (!res.ok) {
    logFailure("play token", res.status, await res.text());
    throw new PlusError(503, "play_unavailable");
  }
  const body = (await res.json()) as { access_token?: string };
  if (!body.access_token) throw new PlusError(503, "play_unavailable");
  playAccess = { at: now, token: body.access_token };
  return body.access_token;
}

function appleIapConfigured(env: Env): boolean {
  return !!(env.APPLE_IAP_ISSUER_ID && env.APPLE_IAP_KEY_ID && env.APPLE_IAP_PRIVATE_KEY && env.APPLE_BUNDLE_ID);
}

async function appleApiToken(env: Env): Promise<string> {
  const now = Date.now();
  if (
    appleJwt &&
    appleJwt.kid === env.APPLE_IAP_KEY_ID &&
    now - appleJwt.at < 40 * 60_000
  ) {
    return appleJwt.value;
  }
  const pem = (env.APPLE_IAP_PRIVATE_KEY ?? "").replace(/-----[A-Z ]+-----/g, "").replace(/\s+/g, "");
  const key = await crypto.subtle.importKey(
    "pkcs8",
    Uint8Array.from(atob(pem), (c) => c.charCodeAt(0)),
    { name: "ECDSA", namedCurve: "P-256" },
    false,
    ["sign"],
  );
  const iat = Math.floor(now / 1000);
  const head = base64Url(new TextEncoder().encode(JSON.stringify({ alg: "ES256", kid: env.APPLE_IAP_KEY_ID, typ: "JWT" })));
  const claims = base64Url(
    new TextEncoder().encode(
      JSON.stringify({
        iss: env.APPLE_IAP_ISSUER_ID,
        iat,
        exp: iat + 50 * 60,
        aud: APPLE_AUD,
        bid: env.APPLE_BUNDLE_ID,
      }),
    ),
  );
  const signed = `${head}.${claims}`;
  const signature = await crypto.subtle.sign(
    { name: "ECDSA", hash: "SHA-256" },
    key,
    new TextEncoder().encode(signed),
  );
  const value = `${signed}.${base64Url(new Uint8Array(signature))}`;
  appleJwt = { at: now, kid: env.APPLE_IAP_KEY_ID!, value };
  return value;
}

async function signRs256(
  privateKeyPem: string,
  header: Record<string, string>,
  claims: Record<string, unknown>,
): Promise<string> {
  const pem = privateKeyPem.replace(/-----[A-Z ]+-----/g, "").replace(/\s+/g, "");
  const key = await crypto.subtle.importKey(
    "pkcs8",
    Uint8Array.from(atob(pem), (c) => c.charCodeAt(0)),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const head = base64Url(new TextEncoder().encode(JSON.stringify(header)));
  const body = base64Url(new TextEncoder().encode(JSON.stringify(claims)));
  const signed = `${head}.${body}`;
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(signed));
  return `${signed}.${base64Url(new Uint8Array(signature))}`;
}

function decodeJwtPayload(token: string): Record<string, unknown> {
  const parts = token.split(".");
  if (parts.length < 2) throw new Error("bad_jws");
  const value = JSON.parse(new TextDecoder().decode(fromBase64Url(parts[1])));
  if (!value || typeof value !== "object") throw new Error("bad_jws");
  return value as Record<string, unknown>;
}

function periodKeyFromEnd(periodEndMs: number): string {
  // Key the paid month by the UTC month that contains (periodEnd - 1 day).
  const d = new Date(periodEndMs - DAY_MS);
  const y = d.getUTCFullYear();
  const m = String(d.getUTCMonth() + 1).padStart(2, "0");
  return `${y}-${m}`;
}

const DAY_MS = 24 * 60 * 60 * 1000;

class PlusError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
  ) {
    super(code);
  }
}

function json(value: unknown, status = 200): Response {
  return new Response(JSON.stringify(value), {
    status,
    headers: { "Content-Type": "application/json", "Cache-Control": "no-store" },
  });
}

function fail(status: number, error: string): Response {
  return json({ error }, status);
}

async function sha256(text: string): Promise<string> {
  return base64Url(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text))));
}

function base64Url(bytes: Uint8Array): string {
  let binary = "";
  for (const b of bytes) binary += String.fromCharCode(b);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function fromBase64Url(text: string): Uint8Array {
  const binary = atob(text.replace(/-/g, "+").replace(/_/g, "/"));
  return Uint8Array.from(binary, (c) => c.charCodeAt(0));
}
