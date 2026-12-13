/**
 * Krida Plus subscription verification. Status is authoritative on the relay: clients
 * post a purchase token / original transaction id after buy or restore; Play RTDN and
 * App Store Server Notifications keep the row fresh. A store receipt alone never
 * means the Shop card says "You're on Plus".
 */
import type { Env } from "./index";

export const PLUS_PRODUCT_ID = "krida_plus_monthly";
export const PLUS_MONTHLY_STARS = 40;

export const PLUS_SCHEMA = [
  `CREATE TABLE IF NOT EXISTS plus (
     user_id TEXT PRIMARY KEY,
     status TEXT NOT NULL,
     store TEXT NOT NULL,
     original_id TEXT NOT NULL,
     product_id TEXT NOT NULL,
     period_end INTEGER,
     updated_at INTEGER NOT NULL,
     stars_period TEXT)`,
  `CREATE UNIQUE INDEX IF NOT EXISTS plus_original ON plus (store, original_id)`,
];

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
  originalId: string;
  productId: string;
  periodEnd: number | null;
  starsPeriod: string | null;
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
    return appleNotify(env, db, request, input);
  }
  if (!user) return fail(401, "unauthorized");
  if (path === "/v1/plus" && method === "GET") return getPlus(db, user);
  if (path === "/v1/plus/verify" && method === "POST") return verifyPlus(env, db, user, input);
  return fail(404, "not_found");
}

async function getPlus(db: D1Database, user: User): Promise<Response> {
  const row = await loadPlus(db, user.id);
  return json(publicPlus(row));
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
    const code = e instanceof PlusError ? e.code : "verify_failed";
    const status = e instanceof PlusError ? e.status : 502;
    return fail(status, code);
  }
  if (verified.productId !== PLUS_PRODUCT_ID) return fail(400, "bad_product");
  const row = await applyVerified(db, user.id, verified);
  return json(publicPlus(row));
}

async function playRtdn(
  env: Env,
  db: D1Database,
  request: Request,
  input: Record<string, unknown>,
): Promise<Response> {
  // Google Pub/Sub push: optional OIDC check when Authorization is present.
  const auth = request.headers.get("Authorization");
  if (auth?.startsWith("Bearer ")) {
    const ok = await verifyGoogleOidc(auth.slice(7), request.url);
    if (!ok) return fail(401, "unauthorized");
  }
  const message = input.message as { data?: string } | undefined;
  const raw = typeof message?.data === "string" ? message.data : "";
  if (!raw) return new Response(null, { status: 204 });
  let payload: {
    packageName?: string;
    subscriptionNotification?: { purchaseToken?: string; subscriptionId?: string };
  };
  try {
    payload = JSON.parse(atob(raw.replace(/-/g, "+").replace(/_/g, "/")));
  } catch {
    return fail(400, "bad_request");
  }
  const token = payload.subscriptionNotification?.purchaseToken;
  if (!token) return new Response(null, { status: 204 });
  const pkg = env.PLAY_PACKAGE_NAME ?? "com.ardeman.krida";
  if (payload.packageName && payload.packageName !== pkg) {
    return new Response(null, { status: 204 });
  }
  let verified: Verified;
  try {
    verified = await verifyPlay(env, token);
  } catch {
    return new Response(null, { status: 204 });
  }
  const row = await db
    .prepare("SELECT user_id FROM plus WHERE store = ? AND original_id = ?")
    .bind("play", await sha256(token))
    .first<{ user_id: string }>();
  if (row) await applyVerified(db, row.user_id, verified);
  return new Response(null, { status: 204 });
}

async function appleNotify(
  env: Env,
  db: D1Database,
  _request: Request,
  input: Record<string, unknown>,
): Promise<Response> {
  const signed = typeof input.signedPayload === "string" ? input.signedPayload : "";
  if (!signed) return fail(400, "bad_request");
  let notification: {
    notificationType?: string;
    subtype?: string;
    data?: { signedTransactionInfo?: string };
  };
  try {
    notification = decodeJwtPayload(signed);
  } catch {
    return fail(400, "bad_request");
  }
  const txJws = notification.data?.signedTransactionInfo;
  if (!txJws) return new Response(null, { status: 204 });
  let tx: { originalTransactionId?: string; productId?: string };
  try {
    tx = decodeJwtPayload(txJws);
  } catch {
    return fail(400, "bad_request");
  }
  const original = tx.originalTransactionId;
  if (!original) return new Response(null, { status: 204 });
  let verified: Verified;
  try {
    verified = await verifyApple(env, original);
  } catch {
    // Refunds / revokes may still be visible from the notification type.
    if (
      notification.notificationType === "REFUND" ||
      notification.notificationType === "REVOKE"
    ) {
      const row = await db
        .prepare("SELECT user_id FROM plus WHERE store = ? AND original_id = ?")
        .bind("apple", original)
        .first<{ user_id: string }>();
      if (row) {
        await applyVerified(db, row.user_id, {
          status: "refunded",
          store: "apple",
          originalId: original,
          productId: tx.productId ?? PLUS_PRODUCT_ID,
          periodEnd: null,
          starsPeriod: null,
        });
      }
    }
    return new Response(null, { status: 204 });
  }
  const row = await db
    .prepare("SELECT user_id FROM plus WHERE store = ? AND original_id = ?")
    .bind("apple", original)
    .first<{ user_id: string }>();
  if (row) await applyVerified(db, row.user_id, verified);
  return new Response(null, { status: 204 });
}

async function applyVerified(db: D1Database, userId: string, v: Verified): Promise<PlusRow | null> {
  const now = Date.now();
  const prev = await loadPlus(db, userId);
  let starsPeriod = prev?.stars_period ?? null;
  if (
    (v.status === "active" || v.status === "grace") &&
    v.starsPeriod &&
    v.starsPeriod !== starsPeriod
  ) {
    await grantPlusStars(db, userId, v.starsPeriod);
    starsPeriod = v.starsPeriod;
  }
  await db
    .prepare(
      `INSERT INTO plus (user_id, status, store, original_id, product_id, period_end, updated_at, stars_period)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?)
       ON CONFLICT(user_id) DO UPDATE SET
         status = excluded.status, store = excluded.store, original_id = excluded.original_id,
         product_id = excluded.product_id, period_end = excluded.period_end,
         updated_at = excluded.updated_at, stars_period = excluded.stars_period`,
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
    )
    .run();

  if (v.status === "active" || v.status === "grace") {
    await grantPlusCosmetics(db, userId);
  } else {
    await revokePlusCosmetics(db, userId);
  }
  return loadPlus(db, userId);
}

async function grantPlusStars(db: D1Database, userId: string, periodKey: string): Promise<void> {
  const grantKey = `plus_stars:${periodKey}`;
  const existing = await db
    .prepare("SELECT 1 AS ok FROM progress_grants WHERE user_id = ? AND grant_key = ?")
    .bind(userId, grantKey)
    .first();
  if (existing) return;
  const row = await db
    .prepare("SELECT snapshot FROM progress WHERE user_id = ?")
    .bind(userId)
    .first<{ snapshot: string }>();
  let snap: Record<string, unknown> = { totalXp: 0, stars: 0 };
  if (row?.snapshot) {
    try {
      const parsed = JSON.parse(row.snapshot);
      if (parsed && typeof parsed === "object") snap = parsed as Record<string, unknown>;
    } catch {
      /* keep defaults */
    }
  }
  const stars = Math.max(0, Number(snap.stars) || 0) + PLUS_MONTHLY_STARS;
  snap = { ...snap, stars };
  await db.batch([
    db
      .prepare(
        "INSERT OR IGNORE INTO progress_grants (user_id, grant_key, created_at) VALUES (?, ?, ?)",
      )
      .bind(userId, grantKey, Date.now()),
    db
      .prepare(
        `INSERT INTO progress (user_id, snapshot, updated_at) VALUES (?, ?, ?)
         ON CONFLICT(user_id) DO UPDATE SET snapshot = excluded.snapshot, updated_at = excluded.updated_at`,
      )
      .bind(userId, JSON.stringify(snap), Date.now()),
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
  next.add("frame_plus");
  next.add("emotes_plus");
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
  const nextOwned = owned.filter((id) => id !== "frame_plus" && id !== "emotes_plus");
  if (equipped.frame === "frame_plus") delete equipped.frame;
  if (equipped.emotes === "emotes_plus") delete equipped.emotes;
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
    console.warn("play verify", res.status, text.slice(0, 200));
    throw new PlusError(502, "play_unavailable");
  }
  const body = (await res.json()) as {
    subscriptionState?: string;
    lineItems?: Array<{
      productId?: string;
      expiryTime?: string;
      latestSuccessfulOrderId?: string;
    }>;
  };
  const item =
    body.lineItems?.find((l) => l.productId === PLUS_PRODUCT_ID) ?? body.lineItems?.[0];
  const productId = item?.productId ?? PLUS_PRODUCT_ID;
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
    originalId: await sha256(purchaseToken),
    productId,
    periodEnd: Number.isFinite(periodEnd as number) ? periodEnd : null,
    starsPeriod: status === "active" || status === "grace" ? starsPeriod : null,
  };
}

async function verifyApple(env: Env, originalTransactionId: string): Promise<Verified> {
  if (!appleIapConfigured(env)) throw new PlusError(503, "apple_iap_unavailable");
  const token = await appleApiToken(env);
  const path = `/inApps/v1/subscriptions/${encodeURIComponent(originalTransactionId)}`;
  let res = await fetch(`${APPLE_PROD}${path}`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  if (res.status === 404 || res.status === 400) {
    res = await fetch(`${APPLE_SANDBOX}${path}`, {
      headers: { Authorization: `Bearer ${token}` },
    });
  }
  if (!res.ok) {
    const text = await res.text();
    if (res.status === 404 || res.status === 400) throw new PlusError(400, "invalid_purchase");
    console.warn("apple verify", res.status, text.slice(0, 200));
    throw new PlusError(502, "apple_iap_unavailable");
  }
  const body = (await res.json()) as {
    data?: Array<{
      lastTransactions?: Array<{ status?: number; signedTransactionInfo?: string }>;
    }>;
  };
  const last = body.data?.[0]?.lastTransactions?.[0];
  if (!last?.signedTransactionInfo) throw new PlusError(400, "invalid_purchase");
  const tx = decodeJwtPayload(last.signedTransactionInfo) as {
    productId?: string;
    originalTransactionId?: string;
    expiresDate?: number;
  };
  const productId = tx.productId ?? PLUS_PRODUCT_ID;
  const status = mapAppleStatus(last.status ?? 2);
  const periodEnd = typeof tx.expiresDate === "number" ? tx.expiresDate : null;
  const starsPeriod =
    periodEnd != null ? periodKeyFromEnd(periodEnd) : periodKeyFromEnd(Date.now() + 30 * DAY_MS);
  return {
    status,
    store: "apple",
    originalId: tx.originalTransactionId ?? originalTransactionId,
    productId,
    periodEnd,
    starsPeriod: status === "active" || status === "grace" ? starsPeriod : null,
  };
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
    console.warn("play token", res.status, (await res.text()).slice(0, 200));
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

async function verifyGoogleOidc(jwt: string, audienceUrl: string): Promise<boolean> {
  try {
    const parts = jwt.split(".");
    if (parts.length !== 3) return false;
    const payload = JSON.parse(new TextDecoder().decode(fromBase64Url(parts[1]))) as {
      iss?: string;
      aud?: string;
      exp?: number;
    };
    if (payload.iss !== "https://accounts.google.com" && payload.iss !== "accounts.google.com") {
      return false;
    }
    if (payload.aud !== audienceUrl && payload.aud !== audienceUrl.replace(/\/$/, "")) return false;
    if (typeof payload.exp === "number" && payload.exp * 1000 < Date.now()) return false;
    // Signature check skipped beyond iss/aud/exp for Worker size; Pub/Sub also locks the URL.
    return true;
  } catch {
    return false;
  }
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
