import { PARTNER_SCHEMA, attachPartner, attribution, canClaimPartner, claimPartner, detachBuyer, ownerForCode, partnerCode } from "./partner";
/**
 * Accounts (online steps 10a–10d): sign in with Apple or Google, a session token, sign out,
 * account deletion, the friends list, invites, and the player's name and avatar. Users,
 * sessions and friends live in D1. Only the provider's user id, a display name, the chosen
 * avatar and (for Google) the picture URL are stored; no email. Endpoints are documented
 * under "Accounts" in docs/protocol.md.
 *
 * Google runs as a browser flow through the relay (the client secret stays here), bound to
 * the app with a PKCE-style challenge so another app catching the krida:// redirect cannot
 * use the code. Apple sends the identity token from the native sheet, verified against
 * Apple's keys. The website signs in with Apple through the same relay (a Services ID
 * grouped under the app's App ID, so Apple gives the same user id as in the app).
 */
import { googlePicture, resolvedAvatar, shownAvatar, stillAvatar } from "./avatar";
import type { Env } from "./index";
import { INVITE_MS, type Invite } from "./inbox";
import { logError } from "./log";
import { PUSH_SCHEMA, pushInvite, savePushToken } from "./push";
import { INVITE_STARS_SCHEMA, settleFriend } from "./invite-stars";
import { merch, MERCH_SCHEMA } from "./merch";
import { CUPS_SCHEMA, TITLE_CUP, prizePointsBalance, routeCups, weeklyCup } from "./cups";
import { ORDER_SCHEMA } from "./orders";
import { hasPlus, TRIAL_SCHEMA } from "./trial";
import { ensurePlusTest, verifyRemoveAds, PLUS_ITEMS, PLUS_SCHEMA, routePlus, syncAnnualBonus } from "./plus";
import { RANKED_SCHEMA, routeRanked } from "./ranked";
import { SEASON_FRAME, SEASON_TITLE } from "./season";
import {
  ACHIEVEMENT_STARS, OPENED_ITEMS, OPENED_STARS, STARS_SCHEMA, type Credit, grantFor, readBook, settle, writeBook,
} from "./stars";
import { TESTER_FRAME, UJI_REDEEM_SCHEMA, issueLinkCode, noteGoogleEmail, testerGameUser } from "./uji-redeem";
import { tellOwner } from "./testers";
import { INSTALL_TTL_MS, INSTALLS_SCHEMA, saveInstall } from "./installs";
import { appPlatform, browserDevice, ensureDeviceColumns, parseDevice, saveDevice } from "./users";

const TOKEN_RE = /^[A-Za-z0-9_-]{43}$/;
const STATE_MS = 10 * 60_000;
const CODE_MS = 2 * 60_000;
const NAME_MAX = 24;
const APP_REDIRECT = "krida://auth";
const DEBUG_APP_REDIRECT = "krida-debug://auth";
const GOOGLE_AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth";
const GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token";
const GOOGLE_ISSUERS = ["https://accounts.google.com", "accounts.google.com"];
const APPLE_ISSUER = "https://appleid.apple.com";
const APPLE_AUTH_URL = "https://appleid.apple.com/auth/authorize";
const APPLE_JWKS_URL = "https://appleid.apple.com/auth/keys";
const APPLE_TOKEN_URL = "https://appleid.apple.com/auth/token";
const APPLE_REVOKE_URL = "https://appleid.apple.com/auth/revoke";
const JWKS_TTL_MS = 60 * 60_000;
/** Same alphabet as RoomCode in shared/; friend codes are 8 chars. */
const CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
const FRIEND_CODE_RE = /^[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{8}$/;
const FRIENDS_MAX = 100;
/** Adds by code per account in one window, so codes cannot be guessed in bulk. */
const ADD_TRIES = 20;
const ADD_WINDOW_MS = 10 * 60_000;
/** Invites per account in one window. */
const INVITE_TRIES = 30;
const INVITE_WINDOW_MS = 10 * 60_000;
/** Same shapes as the room router in src/index.ts. */
const ROOM_CODE_RE = /^[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{6}$/;
const HOST_KEY_RE = /^[A-Za-z0-9_-]{16,64}$/;

const SCHEMA = [
  `CREATE TABLE IF NOT EXISTS users (
     id TEXT PRIMARY KEY, provider TEXT NOT NULL, sub TEXT NOT NULL, name TEXT NOT NULL,
     avatar TEXT NOT NULL DEFAULT '', picture TEXT, apple_refresh TEXT,
     created_at INTEGER NOT NULL, UNIQUE (provider, sub))`,
  `CREATE TABLE IF NOT EXISTS sessions (
     token_hash TEXT PRIMARY KEY, user_id TEXT NOT NULL, created_at INTEGER NOT NULL, last_used INTEGER)`,
  `CREATE INDEX IF NOT EXISTS sessions_user ON sessions (user_id)`,
  `CREATE TABLE IF NOT EXISTS auth_pending (
     id TEXT PRIMARY KEY, kind TEXT NOT NULL, challenge TEXT NOT NULL, user_id TEXT,
     expires INTEGER NOT NULL)`,
  `CREATE TABLE IF NOT EXISTS friend_codes (code TEXT PRIMARY KEY, user_id TEXT NOT NULL UNIQUE)`,
  // One row per pair, a < b.
  `CREATE TABLE IF NOT EXISTS friends (
     a TEXT NOT NULL, b TEXT NOT NULL, created_at INTEGER NOT NULL, PRIMARY KEY (a, b))`,
  `CREATE INDEX IF NOT EXISTS friends_b ON friends (b)`,
  `CREATE TABLE IF NOT EXISTS friend_tries (user_id TEXT PRIMARY KEY, started INTEGER NOT NULL, count INTEGER NOT NULL)`,
  `CREATE TABLE IF NOT EXISTS invite_tries (user_id TEXT PRIMARY KEY, started INTEGER NOT NULL, count INTEGER NOT NULL)`,
  // Phase 2 stars / XP snapshot (JSON ProgressState) and idempotent grant keys.
  `CREATE TABLE IF NOT EXISTS progress (
     user_id TEXT PRIMARY KEY, snapshot TEXT NOT NULL, updated_at INTEGER NOT NULL)`,
  `CREATE TABLE IF NOT EXISTS progress_grants (
     user_id TEXT NOT NULL, grant_key TEXT NOT NULL, created_at INTEGER NOT NULL,
     PRIMARY KEY (user_id, grant_key))`,
  // Phase 3 cosmetics ownership + equipped loadout (JSON CosmeticsState).
  `CREATE TABLE IF NOT EXISTS cosmetics (
     user_id TEXT PRIMARY KEY, snapshot TEXT NOT NULL, updated_at INTEGER NOT NULL)`,
  ...INSTALLS_SCHEMA,
  ...PUSH_SCHEMA,
  ...RANKED_SCHEMA,
  ...PARTNER_SCHEMA,
  ...PLUS_SCHEMA,
  ...TRIAL_SCHEMA,
  ...ORDER_SCHEMA,
  ...CUPS_SCHEMA,
  ...MERCH_SCHEMA,
  ...UJI_REDEEM_SCHEMA,
  ...STARS_SCHEMA,
  ...INVITE_STARS_SCHEMA,
];

interface User {
  id: string;
  name: string;
  provider: string;
  avatar: string;
  picture: string | null;
}

const DAY_MS = 24 * 60 * 60 * 1000;
const WEB_PROTOCOL = "krida";
/** A session unused this long ends (docs/decisions.md, accounts). */
/** A session's last use is written again only after this long. */
const LAST_USED_STEP_MS = 10 * 60 * 1000;
const SESSION_TTL_MS = 180 * DAY_MS;

let schemaReady: Promise<unknown> | undefined;
let appleKeys: { at: number; url: string; keys: JsonWebKey[] } | undefined;

/** Handles the account routes; null when the path is not one of them. */
export async function handleAccounts(request: Request, env: Env, url: URL): Promise<Response | null> {
  const path = url.pathname;
  const friends = path === "/v1/friends" || path.startsWith("/v1/friends/");
  const invites = path === "/v1/inbox" || path === "/v1/invites" || path === "/v1/push-token";
  const progress = path === "/v1/progress" || path.startsWith("/v1/progress/");
  const cosmetics = path === "/v1/cosmetics" || path.startsWith("/v1/cosmetics/");
  const ranked = path === "/v1/ranked" || path.startsWith("/v1/ranked/");
  const plus = path === "/v1/plus" || path.startsWith("/v1/plus/");
  const cups = path === "/v1/cups" || path.startsWith("/v1/cups/");
  if (path !== "/v1/me" && path !== "/v1/install" && !path.startsWith("/v1/auth/") && !friends && !invites && !progress && !cosmetics && !ranked && !plus && !cups && path !== "/v1/merch" && path !== "/v1/partner/remove-ads" && path !== "/v1/remove-ads" && path !== "/v1/partner/claim" && path !== "/v1/uji-link/code") return null;
  const db = env.DB;
  if (!db) return fail(503, "accounts_unavailable");
  try {
    schemaReady ??= ensureSchema(db);
    await schemaReady;
  } catch (e) {
    schemaReady = undefined;
    throw e;
  }

  const method = request.method;
  if (path === "/v1/install" && method === "POST") {
    // The phone of a player without an account (src/installs.ts).
    return await saveInstall(db, await body(request), request.headers.get("X-Krida-Device")) ? json({ ok: true }) : fail(400, "bad_request");
  }
  if (path === "/v1/auth/google/start" && method === "GET") return googleStart(env, db, url);
  if (path === "/v1/auth/google/callback" && method === "GET") return googleCallback(env, db, url);
  if (path === "/v1/auth/exchange" && method === "POST") return exchange(db, await body(request));
  if (path === "/v1/auth/apple" && method === "POST") return appleSignIn(env, db, await body(request));
  if (path === "/v1/auth/apple/start" && method === "GET") return appleWebStart(env, db, url);
  if (path === "/v1/auth/apple/callback" && method === "POST") return appleWebCallback(env, db, request);
  if (path === "/v1/auth/signout" && method === "POST") return signOut(db, request);
  if (path === "/v1/me" && method === "GET") {
    const user = await authed(db, request);
    if (!user) return fail(401, "unauthorized");
    // The apps name their phone here, at launch and after sign-in; the browser game says it is
    // one, unlike the account pages, which use the same session (src/users.ts).
    const device = parseDevice(request.headers.get("X-Krida-Device"))
      ?? (url.searchParams.get("from") === "play" ? browserDevice(request.headers.get("User-Agent")) : null);
    if (device) {
      try {
        await saveDevice(db, await sha256(bearer(request)!), device);
      } catch (e) {
        logError("device", e);
      }
    }
    const prizePoints = await prizePointsBalance(db, user.id);
    // partnerOpen: the account can still take a Krida Partner code before buying.
    return json({ user: publicUser(user), prizePoints, partnerOpen: await canClaimPartner(db, user.id) });
  }
  if (path === "/v1/me" && method === "PATCH") return patchMe(db, request, await body(request));
  if (path === "/v1/me" && method === "DELETE") return deleteAccount(env, db, request);
  if (path === "/v1/partner/remove-ads" && method === "POST") {
    const user = await authed(db, request);
    if (!user) return fail(401, "unauthorized");
    return verifyRemoveAds(env, db, user.id, await body(request));
  }
  if (path === "/v1/remove-ads" && method === "POST") {
    return verifyRemoveAds(env, db, null, await body(request));
  }
  if (path === "/v1/partner/claim" && method === "POST") {
    const user = await authed(db, request);
    if (!user) return fail(401, "unauthorized");
    const result = await claimPartner(db, user.id, (await body(request)).partner);
    return result === "ok" ? json({ ok: true }) : fail(result === "invalid_partner" ? 400 : 409, result);
  }
  if (path === "/v1/uji-link/code" && method === "POST") {
    // Game versions up to 1.0.14 show this code; the tester types it on /uji/ (src/uji-redeem.ts).
    const user = await authed(db, request);
    if (!user) return fail(401, "unauthorized");
    return json(await issueLinkCode(db, user.id));
  }
  if (path === "/v1/merch") {
    const user = await authed(db, request);
    if (!user && method === "GET") {
      // Signed in on the site by email: the linked account's points and orders, to look at only.
      const token = (request.headers.get("Authorization") ?? "").replace(/^Bearer /, "");
      const linked = await testerGameUser(db, token).catch(() => null); // no tester tables yet
      if (linked === "unlinked") return fail(409, "not_linked");
      if (linked) {
        const view = await merch(db, linked.id, env.MERCH_ENABLED === "true", "GET", {});
        return json({ ...(await view.json<Record<string, unknown>>()), view: { name: linked.name, provider: linked.provider } });
      }
    }
    if (!user) return fail(401, "unauthorized");
    const input = method === "POST" ? await body(request) : {};
    const response = await merch(db, user.id, env.MERCH_ENABLED === "true", method, input);
    if (method === "POST" && input.action === "redeem" && response.ok) {
      try {
        await tellOwner(env, "Pesanan merch baru", { main: user.name, sub: String(input.sku || "") }, "/merch/");
      } catch (e) {
        logError("merch.mail", e);
      }
    }
    return response;
  }
  if (friends) {
    const user = await authed(db, request);
    if (!user) return fail(401, "unauthorized");
    if (path === "/v1/friends" && method === "GET") return listFriends(db, user);
    if (path === "/v1/friends" && method === "POST") return addFriend(db, user, await body(request));
    const id = path.slice("/v1/friends/".length);
    if (path !== "/v1/friends" && method === "DELETE") return removeFriend(db, user, id);
  }
  if (invites) {
    // A browser can't set headers on a WebSocket, so it offers its token as a second protocol.
    const [protocol, offered] = (request.headers.get("Sec-WebSocket-Protocol") ?? "").split(",").map((p) => p.trim());
    const browser = path === "/v1/inbox" && protocol === WEB_PROTOCOL;
    const user = await authed(db, browser ? new Request(request.url, { headers: { Authorization: `Bearer ${offered}` } }) : request);
    if (!user) return fail(401, "unauthorized");
    if (path === "/v1/invites" && method === "POST") return sendInvite(env, db, user, await body(request));
    if (path === "/v1/push-token" && method === "POST") {
      const saved = await savePushToken(db, user.id, await sha256(bearer(request) ?? ""), await body(request), env.APPLE_BUNDLE_ID);
      return saved ? new Response(null, { status: 204 }) : fail(400, "bad_request");
    }
    if (path === "/v1/inbox" && method === "GET") {
      if (request.headers.get("Upgrade") !== "websocket") return fail(426, "expected_websocket");
      const opened = await inbox(env, user.id).fetch(request);
      // Only the name is answered, never the token.
      return browser ? new Response(null, { status: 101, webSocket: opened.webSocket, headers: { "Sec-WebSocket-Protocol": WEB_PROTOCOL } }) : opened;
    }
  }
  if (progress) {
    const user = await authed(db, request);
    if (!user) return fail(401, "unauthorized");
    if (path === "/v1/progress" && method === "GET") return getProgress(db, user);
    if (path === "/v1/progress/sync" && method === "POST") return syncProgress(db, user, await body(request));
    if (path === "/v1/progress/grant" && method === "POST") return grantProgress(db, user, await body(request));
  }
  if (cosmetics) {
    const user = await authed(db, request);
    if (!user) return fail(401, "unauthorized");
    if (path === "/v1/cosmetics" && method === "GET") return getCosmetics(db, user);
    if (path === "/v1/cosmetics/sync" && method === "POST") return syncCosmetics(db, user, await body(request));
    if (path === "/v1/cosmetics/buy" && method === "POST") return buyCosmetic(db, user, await body(request));
  }
  if (ranked) {
    const user = await authed(db, request);
    if (!user) return fail(401, "unauthorized");
    return routeRanked(db, user, request, path, method, method === "POST" ? await body(request) : {});
  }
  if (plus) {
    // Webhooks have no session; the rest need Bearer.
    const needsAuth = path === "/v1/plus" || path === "/v1/plus/verify" || path === "/v1/plus/trial";
    const user = needsAuth ? await authed(db, request) : null;
    if (needsAuth && !user) return fail(401, "unauthorized");
    return routePlus(env, db, user, request, path, method, method === "POST" ? await body(request) : {});
  }
  if (cups) {
    // Browse is public; enter / check-in / cancel / report need a session.
    const user = await authed(db, request);
    if (method === "POST" && !user) return fail(401, "unauthorized");
    const input = method === "POST" ? await body(request) : {};
    return routeCups(db, user, request, path, method, input);
  }
  return fail(404, "not_found");
}

// Google

async function googleStart(env: Env, db: D1Database, url: URL): Promise<Response> {
  if (!env.GOOGLE_CLIENT_ID || !env.GOOGLE_CLIENT_SECRET) return fail(503, "google_unavailable");
  const challenge = url.searchParams.get("challenge") ?? "";
  if (!TOKEN_RE.test(challenge)) return fail(400, "bad_challenge");
  const now = Date.now();
  const state = randomToken();
  const target = siteTarget(url);
  const referral = target ? "" : partnerCode(url.searchParams.get("partner"));
  if (!target && url.searchParams.get("partner") && (!referral ||
      !await db.prepare("SELECT 1 FROM uji_promos WHERE code=?").bind(referral).first())) {
    return backToApp({error: "invalid_partner"}, url.searchParams.get("app") === "debug");
  }
  const debug = !target && url.searchParams.get("app") === "debug";
  const prefix = (debug ? "debug:" : "") + (target ? target + ":" : referral ? referral + ":" : "");
  await db.batch([
    db.prepare("DELETE FROM auth_pending WHERE expires < ?").bind(now),
    db.prepare("INSERT INTO auth_pending (id, kind, challenge, expires) VALUES (?, 'state', ?, ?)")
      .bind(state, prefix + challenge, now + STATE_MS),
  ]);
  const to = new URL(GOOGLE_AUTH_URL);
  to.searchParams.set("client_id", env.GOOGLE_CLIENT_ID);
  to.searchParams.set("redirect_uri", googleRedirect(url));
  to.searchParams.set("response_type", "code");
  // The site compares this email with the site account. The app does not ask for it.
  to.searchParams.set("scope", (target || referral) ? "openid profile email" : "openid profile");
  to.searchParams.set("state", state);
  to.searchParams.set("prompt", "select_account");
  return Response.redirect(to.toString(), 302);
}

async function googleCallback(env: Env, db: D1Database, url: URL): Promise<Response> {
  const code = url.searchParams.get("code");
  const state = url.searchParams.get("state") ?? "";
  if (!TOKEN_RE.test(state)) return backToApp({ error: "cancelled" });
  const pending = await takePending(db, state, "state");
  if (!pending) return backToApp({ error: "expired" });

  const debug = pending.challenge.startsWith("debug:");
  const stored = debug ? pending.challenge.slice(6) : pending.challenge;
  const target = /^((?:en|id)-[a-z]+):/.exec(stored)?.[1];
  const finish = (params: Record<string, string>) => target ? backToSite(target, params) : backToApp(params, debug);
  if (!code) return finish({ error: "cancelled" });
  const reply = await fetch(env.GOOGLE_TOKEN_URL ?? GOOGLE_TOKEN_URL, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      code,
      client_id: env.GOOGLE_CLIENT_ID ?? "",
      client_secret: env.GOOGLE_CLIENT_SECRET ?? "",
      redirect_uri: googleRedirect(url),
      grant_type: "authorization_code",
    }),
  });
  if (!reply.ok) return finish({ error: "failed" });
  // The token comes straight from Google over TLS, so its signature needs no second check.
  const idToken = ((await reply.json()) as { id_token?: string }).id_token;
  const claims = idToken ? jwtPart(idToken, 1) : null;
  if (
    !claims || typeof claims.sub !== "string" || claims.aud !== env.GOOGLE_CLIENT_ID ||
    !GOOGLE_ISSUERS.includes(String(claims.iss))
  ) {
    return finish({ error: "failed" });
  }
  const referral = stored.split(":").length === 2 ? partnerCode(stored.split(":")[0]) : "";
  const partner = await ownerForCode(db, referral, claims.email);
  if (referral && !partner) return finish({ error: "invalid_partner" });
  const user = await upsertUser(db, "google", claims.sub, claims.given_name ?? claims.name, claims.picture, partner);
  // Compared, then only a hash is kept for a few minutes. Never written onto the game account.
  if (claims.email_verified === true) await noteGoogleEmail(db, user.id, claims.email);
  return finish({ code: await issueAppCode(db, stored.split(":").pop()!, user.id) });
}

async function exchange(db: D1Database, input: Record<string, unknown>): Promise<Response> {
  const code = String(input.code ?? "");
  const verifier = String(input.verifier ?? "");
  if (!TOKEN_RE.test(code) || !TOKEN_RE.test(verifier)) return fail(400, "bad_request");
  const pending = await takePending(db, code, "code");
  if (!pending || !pending.user_id || (await sha256(verifier)) !== pending.challenge) {
    return fail(401, "bad_code");
  }
  const user = await db.prepare(
    `SELECT u.id, u.name, u.provider, ${shownAvatar("u")} AS avatar, u.picture FROM users u WHERE u.id = ?`,
  ).bind(pending.user_id).first<User>();
  return user ? json({ token: await newSession(db, user.id), user: publicUser(user) }) : fail(401, "bad_code");
}

/** Site pages that sign in with Google or Apple, by language. */
const SITE_PAGES: Record<string, string> = {
  "id-merch": "merch/", "en-merch": "en/merch/",
  "id-login": "masuk/", "en-login": "en/login/",
  "id-settings": "pengaturan/", "en-settings": "en/settings/",
  "id-play": "main/", "en-play": "en/play/",
};

/** The site page a sign-in starts from (`?merch=id`, `?login=en`, …), or "" for the app. */
function siteTarget(url: URL): string {
  for (const page of ["merch", "login", "settings", "play"]) {
    const target = `${url.searchParams.get(page)}-${page}`;
    if (Object.hasOwn(SITE_PAGES, target)) return target;
  }
  return "";
}

/** Back to the site page the sign-in started from, with the result in the fragment. */
function backToSite(target: string, params: Record<string, string>): Response {
  return Response.redirect("https://krida.ardeman.com/" + (SITE_PAGES[target] ?? "merch/") +
    "#" + new URLSearchParams(params), 302);
}

/** Gives the page a one-time code bound to its challenge, as the Google flow does. */
async function issueAppCode(db: D1Database, challenge: string, userId: string): Promise<string> {
  const appCode = randomToken();
  await db.prepare("INSERT INTO auth_pending (id, kind, challenge, user_id, expires) VALUES (?, 'code', ?, ?, ?)")
    .bind(appCode, challenge, userId, Date.now() + CODE_MS).run();
  return appCode;
}

function googleRedirect(url: URL): string {
  return `${url.origin}/v1/auth/google/callback`;
}

/** A page that sends the browser back to the app, with a button in case it does not go by itself. */
function backToApp(params: Record<string, string>, debug = false): Response {
  const link = `${debug ? DEBUG_APP_REDIRECT : APP_REDIRECT}?${new URLSearchParams(params)}`;
  const html = `<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Krida</title>
<body style="font:600 18px system-ui;display:grid;place-items:center;height:90vh;margin:0;background:#fbf3e4">
<a href="${link}" style="padding:14px 24px;border-radius:14px;background:#c2553a;color:#fff;text-decoration:none">Kembali ke Krida · Back to Krida</a>
<script>location.replace(${JSON.stringify(link)})</script>`;
  return new Response(html, { headers: { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store" } });
}

// Apple

async function appleSignIn(env: Env, db: D1Database, input: Record<string, unknown>): Promise<Response> {
  if (!env.APPLE_BUNDLE_ID) return fail(503, "apple_unavailable");
  const claims = await verifyAppleToken(env, String(input.identityToken ?? ""));
  if (!claims) return fail(401, "bad_token");
  const code = partnerCode(input.partner);
  const partner = await ownerForCode(db, code, claims.email);
  if (input.partner && !partner) return fail(400, "invalid_partner");
  const user = await upsertUser(db, "apple", claims.sub, input.name, undefined, partner);
  // With the Sign in with Apple key configured, keep a refresh token so deleting the
  // account can revoke the app's access at Apple, as the App Store asks.
  const authCode = typeof input.authorizationCode === "string" ? input.authorizationCode : "";
  if (authCode && appleKeyConfigured(env)) {
    try {
      const reply = await fetch(APPLE_TOKEN_URL, {
        method: "POST",
        headers: { "Content-Type": "application/x-www-form-urlencoded" },
        body: new URLSearchParams({
          client_id: claims.aud,
          client_secret: await appleClientSecret(env, claims.aud),
          code: authCode,
          grant_type: "authorization_code",
        }),
      });
      const refresh = reply.ok ? ((await reply.json()) as { refresh_token?: string }).refresh_token : undefined;
      if (refresh) await db.prepare("UPDATE users SET apple_refresh = ? WHERE id = ?").bind(refresh, user.id).run();
    } catch (e) {
      // Sign-in still succeeds; only the revoke on deletion is skipped.
      logError("apple token", e);
    }
  }
  return json({ token: await newSession(db, user.id), user: publicUser(user) });
}

/**
 * Sign in with Apple on the website. No scope is asked, so Apple sends no name or
 * email; the id token comes back in a form POST. Its nonce must equal the state, which
 * ties the token to this one start, and the state is spent on first use.
 */
async function appleWebStart(env: Env, db: D1Database, url: URL): Promise<Response> {
  const target = siteTarget(url) || "id-merch";
  if (!env.APPLE_SERVICES_ID) return backToSite(target, { error: "apple_unavailable" });
  const challenge = url.searchParams.get("challenge") ?? "";
  if (!TOKEN_RE.test(challenge)) return fail(400, "bad_challenge");
  const now = Date.now();
  const state = randomToken();
  await db.batch([
    db.prepare("DELETE FROM auth_pending WHERE expires < ?").bind(now),
    db.prepare("INSERT INTO auth_pending (id, kind, challenge, expires) VALUES (?, 'apple_state', ?, ?)")
      .bind(state, target + ":" + challenge, now + STATE_MS),
  ]);
  const to = new URL(APPLE_AUTH_URL);
  to.searchParams.set("client_id", env.APPLE_SERVICES_ID);
  to.searchParams.set("redirect_uri", `${url.origin}/v1/auth/apple/callback`);
  to.searchParams.set("response_type", "code id_token");
  to.searchParams.set("response_mode", "form_post");
  to.searchParams.set("state", state);
  to.searchParams.set("nonce", state);
  return Response.redirect(to.toString(), 302);
}

async function appleWebCallback(env: Env, db: D1Database, request: Request): Promise<Response> {
  let form: FormData;
  try {
    form = await request.formData();
  } catch {
    return fail(400, "bad_request");
  }
  const state = String(form.get("state") ?? "");
  if (!TOKEN_RE.test(state)) return backToSite("id-merch", { error: "cancelled" });
  const pending = await takePending(db, state, "apple_state");
  if (!pending) return backToSite("id-merch", { error: "expired" });
  const [target, challenge] = pending.challenge.split(":");
  if (form.get("error") || !env.APPLE_SERVICES_ID) return backToSite(target, { error: "cancelled" });
  const claims = await verifyAppleToken(env, String(form.get("id_token") ?? ""), env.APPLE_SERVICES_ID);
  if (!claims || claims.nonce !== state) return backToSite(target, { error: "failed" });
  const user = await upsertUser(db, "apple", claims.sub, "");
  return backToSite(target, { code: await issueAppCode(db, challenge, user.id) });
}

async function verifyAppleToken(
  env: Env, token: string, audience = env.APPLE_BUNDLE_ID,
): Promise<{ sub: string; email?: unknown; nonce?: unknown; aud: string } | null> {
  const parts = token.split(".");
  if (parts.length !== 3) return null;
  const header = jwtPart(token, 0);
  const claims = jwtPart(token, 1);
  if (!header || !claims || header.alg !== "RS256" || typeof header.kid !== "string") return null;
  const jwk = (await appleJwks(env)).find((k) => (k as { kid?: string }).kid === header.kid);
  if (!jwk) return null;
  const algorithm = { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" };
  const key = await crypto.subtle.importKey("jwk", jwk, algorithm, false, ["verify"]);
  const signed = new TextEncoder().encode(`${parts[0]}.${parts[1]}`);
  if (!(await crypto.subtle.verify(algorithm, key, fromBase64Url(parts[2]), signed))) return null;
  const audiences = Array.isArray(claims.aud) ? claims.aud : [claims.aud];
  const allowed = !audience ? [] : audience === env.APPLE_BUNDLE_ID
    ? [audience, `${audience}.debug`]
    : [audience];
  const matched = allowed.find((id) => audiences.includes(id));
  if (
    claims.iss !== APPLE_ISSUER || !matched ||
    typeof claims.exp !== "number" || claims.exp * 1000 < Date.now() ||
    typeof claims.sub !== "string" || !claims.sub
  ) {
    return null;
  }
  return { sub: claims.sub, email: claims.email, nonce: claims.nonce, aud: matched };
}

async function appleJwks(env: Env): Promise<JsonWebKey[]> {
  const url = env.APPLE_JWKS_URL ?? APPLE_JWKS_URL;
  if (appleKeys && appleKeys.url === url && Date.now() - appleKeys.at < JWKS_TTL_MS) return appleKeys.keys;
  const reply = await fetch(url);
  if (!reply.ok) return appleKeys?.keys ?? [];
  const keys = ((await reply.json()) as { keys?: JsonWebKey[] }).keys ?? [];
  appleKeys = { at: Date.now(), url, keys };
  return keys;
}

function appleKeyConfigured(env: Env): boolean {
  return Boolean(env.APPLE_TEAM_ID && env.APPLE_KEY_ID && env.APPLE_PRIVATE_KEY);
}

/** The short-lived ES256 JWT Apple takes as a client secret, signed with the .p8 key. */
async function appleClientSecret(env: Env, bundleId = env.APPLE_BUNDLE_ID): Promise<string> {
  const pem = (env.APPLE_PRIVATE_KEY ?? "").replace(/-----[A-Z ]+-----/g, "").replace(/\s+/g, "");
  const algorithm = { name: "ECDSA", namedCurve: "P-256" };
  const key = await crypto.subtle.importKey("pkcs8", Uint8Array.from(atob(pem), (c) => c.charCodeAt(0)), algorithm, false, ["sign"]);
  const now = Math.floor(Date.now() / 1000);
  const encode = (value: unknown) => toBase64Url(new TextEncoder().encode(JSON.stringify(value)));
  const head = encode({ alg: "ES256", kid: env.APPLE_KEY_ID });
  const claims = encode({ iss: env.APPLE_TEAM_ID, iat: now, exp: now + 300, aud: APPLE_ISSUER, sub: bundleId });
  const signature = await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, key, new TextEncoder().encode(`${head}.${claims}`));
  return `${head}.${claims}.${toBase64Url(new Uint8Array(signature))}`;
}

// Sessions and users

async function signOut(db: D1Database, request: Request): Promise<Response> {
  const token = bearer(request);
  if (token) {
    const hash = await sha256(token);
    await db.batch([
      db.prepare("DELETE FROM sessions WHERE token_hash = ?").bind(hash),
      db.prepare("DELETE FROM push_tokens WHERE session = ?").bind(hash),
    ]);
  }
  return new Response(null, { status: 204 });
}

async function deleteAccount(env: Env, db: D1Database, request: Request): Promise<Response> {
  const user = await authed(db, request);
  if (!user) return fail(401, "unauthorized");
  if (user.provider === "apple" && env.APPLE_BUNDLE_ID && appleKeyConfigured(env)) {
    const row = await db.prepare("SELECT apple_refresh FROM users WHERE id = ?").bind(user.id).first<{ apple_refresh: string | null }>();
    if (row?.apple_refresh) {
      // The refresh token belongs to whichever app signed in: the store id or the debug id.
      for (const bundleId of [env.APPLE_BUNDLE_ID, `${env.APPLE_BUNDLE_ID}.debug`]) {
        try {
          const reply = await fetch(APPLE_REVOKE_URL, {
            method: "POST",
            headers: { "Content-Type": "application/x-www-form-urlencoded" },
            body: new URLSearchParams({
              client_id: bundleId,
              client_secret: await appleClientSecret(env, bundleId),
              token: row.apple_refresh,
              token_type_hint: "refresh_token",
            }),
          });
          if (reply.ok) break;
        } catch (e) {
          // The account is still deleted here; the player can also revoke in iOS Settings.
          logError("apple revoke", e);
        }
      }
    }
  }
  await db.batch([
    db.prepare("DELETE FROM sessions WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM auth_pending WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM friends WHERE a = ? OR b = ?").bind(user.id, user.id),
    db.prepare("DELETE FROM friend_codes WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM friend_tries WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM invite_tries WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM push_tokens WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM progress_grants WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM progress WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM star_log WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM cosmetics WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM ranked_rating WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM ranked_report WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM ranked_delta WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM ranked_reward WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM plus WHERE user_id = ?").bind(user.id),
    // The hash stays, detached, so a new account gets no second free week.
    db.prepare("UPDATE plus_trials SET user_id = NULL WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM merch_orders WHERE user_id = ?").bind(user.id),
    // Contact hashes stay, detached, so a deleted account cannot free its phone or address.
    db.prepare("UPDATE merch_contacts SET user_id = 'deleted' WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM prize_point_log WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM cup_checkin_ips WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM prize_points WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM uji_links WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM uji_link_codes WHERE user_id = ?").bind(user.id),
    db.prepare("DELETE FROM uji_email_codes WHERE user_id = ?").bind(user.id),
    // The inviter keeps the stars; the friend's id is replaced by a random one.
    db.prepare("UPDATE invite_rewards SET friend = ? WHERE friend = ?").bind(crypto.randomUUID(), user.id),
    ...detachBuyer(db, user.id),
    db.prepare("DELETE FROM users WHERE id = ?").bind(user.id),
  ]);
  await inbox(env, user.id).fetch(new Request("https://internal/clear", { method: "POST" })).catch((e) => logError("inbox clear", e));
  return new Response(null, { status: 204 });
}

async function authed(db: D1Database, request: Request): Promise<User | null> {
  const token = bearer(request);
  if (!token) return null;
  const hash = await sha256(token);
  const row = await db.prepare(
    `SELECT u.id, u.name, u.provider, ${shownAvatar("u")} AS avatar, u.picture, COALESCE(s.last_used, s.created_at) AS used, s.platform
     FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.token_hash = ?`,
  ).bind(hash).first<User & { used: number; platform: string | null }>();
  if (!row) return null;
  // Last access, for the expiry clock and the owner's list, without a write per request.
  const now = Date.now();
  if (now - row.used > LAST_USED_STEP_MS) await db.prepare("UPDATE sessions SET last_used = ? WHERE token_hash = ?").bind(now, hash).run();
  // Apps up to 1.0.21 don't name their phone; their HTTP client still tells its platform.
  const platform = row.platform ? null : appPlatform(request.headers.get("User-Agent"));
  if (platform) {
    try {
      await db.prepare("UPDATE sessions SET platform = ? WHERE token_hash = ? AND platform IS NULL").bind(platform, hash).run();
    } catch (e) {
      logError("platform", e);
    }
  }
  const { used: _used, platform: _platform, ...user } = row;
  return user;
}

/**
 * Daily cron (wrangler.toml): ends sessions unused for SESSION_TTL_MS, with their push
 * tokens, and drops expired sign-in challenges. Another sign-in starts a new session.
 */
export async function cleanUpAccounts(env: Env): Promise<void> {
  const db = env.DB;
  if (!db) return;
  schemaReady ??= ensureSchema(db);
  await schemaReady;
  const now = Date.now();
  const ttl = Number(env.SESSION_TTL_MS) || SESSION_TTL_MS;
  await db.batch([
    db.prepare("DELETE FROM sessions WHERE COALESCE(last_used, created_at) < ?").bind(now - ttl),
    db.prepare("DELETE FROM installs WHERE seen < ?").bind(now - INSTALL_TTL_MS),
    db.prepare("DELETE FROM push_tokens WHERE session NOT IN (SELECT token_hash FROM sessions)"),
    db.prepare("DELETE FROM auth_pending WHERE expires < ?").bind(now),
    db.prepare("DELETE FROM uji_email_codes WHERE expires < ?").bind(now),
    // Check-in IPs matter only until a weekly cup's prizes are out; awards and call-offs
    // clear their own, and this drops any older than last week's cup.
    db.prepare("DELETE FROM cup_checkin_ips WHERE cup_id NOT IN (?, ?)")
      .bind(weeklyCup(now).id, weeklyCup(now - 7 * 24 * 60 * 60 * 1000).id),
  ]);
}

/** Saves name and/or avatar; both are optional. Empty name is refused. */
async function patchMe(db: D1Database, request: Request, input: Record<string, unknown>): Promise<Response> {
  const user = await authed(db, request);
  if (!user) return fail(401, "unauthorized");
  const hasName = Object.prototype.hasOwnProperty.call(input, "name");
  const hasAvatar = Object.prototype.hasOwnProperty.call(input, "avatar");
  if (!hasName && !hasAvatar) return fail(400, "bad_request");

  let name = user.name;
  if (hasName) {
    name = cleanName(input.name);
    if (!name) return fail(400, "bad_name");
  }

  // Null keeps the stored one: `user.avatar` is what others see, not what is stored.
  let avatar: string | null = null;
  if (hasAvatar) {
    const raw = input.avatar;
    if (raw === "g") {
      if (user.provider !== "google" || !googlePicture(user.picture)) return fail(400, "bad_avatar");
      avatar = "g";
    } else if (typeof raw === "string" && stillAvatar(raw)) {
      avatar = stillAvatar(raw);
    } else {
      return fail(400, "bad_avatar");
    }
  }

  const row = await db.prepare(
    `UPDATE users SET name = ?, avatar = COALESCE(?, avatar) WHERE id = ?
     RETURNING id, name, provider, ${shownAvatar("users")} AS avatar, picture`,
  ).bind(name, avatar, user.id).first<User>();
  return row ? json({ user: publicUser(row) }) : fail(500, "failed");
}

function bearer(request: Request): string | null {
  const token = (request.headers.get("Authorization") ?? "").replace(/^Bearer /, "");
  return TOKEN_RE.test(token) ? token : null;
}

/** Only the token's hash is stored, so a copy of the database cannot sign in as anyone. */
async function newSession(db: D1Database, userId: string): Promise<string> {
  const token = randomToken();
  const now = Date.now();
  await db.prepare("INSERT INTO sessions (token_hash, user_id, created_at, last_used) VALUES (?, ?, ?, ?)")
    .bind(await sha256(token), userId, now, now).run();
  return token;
}

async function upsertUser(
  db: D1Database, provider: string, sub: string, rawName: unknown, rawPicture?: unknown, partner: string | null = null,
): Promise<User> {
  const name = cleanName(rawName);
  const picture = provider === "google" ? googlePicture(rawPicture) : null;
  const candidate = randomToken(16);
  const now = Date.now();
  const upsert = db.prepare(
    `INSERT INTO users (id, provider, sub, name, avatar, picture, created_at) VALUES (?, ?, ?, ?, '', ?, ?)
     ON CONFLICT (provider, sub) DO UPDATE SET
       name = CASE WHEN excluded.name != '' THEN excluded.name ELSE users.name END,
       picture = CASE WHEN excluded.picture IS NOT NULL THEN excluded.picture ELSE users.picture END
     RETURNING id, name, provider, ${shownAvatar("users")} AS avatar, picture`,
  ).bind(candidate, provider, sub, name, picture, now);
  const user = partner
    ? (await db.batch<User>([upsert, attribution(db, candidate, partner, now)]))[0].results[0]
    : await upsert.first<User>();
  if (!user) throw new Error("user upsert returned nothing");
  // Signing in again with a code still counts before the first purchase, same rule as
  // POST /v1/partner/claim; otherwise the code is ignored and the sign-in goes on.
  if (partner && user.id !== candidate) await attachPartner(db, user.id, partner, now).run();
  return user;
}

async function takePending(db: D1Database, id: string, kind: string): Promise<{ challenge: string; user_id: string | null } | null> {
  const row = await db.prepare("DELETE FROM auth_pending WHERE id = ? AND kind = ? RETURNING challenge, user_id, expires")
    .bind(id, kind).first<{ challenge: string; user_id: string | null; expires: number }>();
  return row && row.expires >= Date.now() ? row : null;
}

// Friends

interface FriendRow {
  id: string;
  name: string;
  avatar: string;
  picture: string | null;
}

async function listFriends(db: D1Database, user: User): Promise<Response> {
  const rows = await db.prepare(
    `SELECT u.id, u.name, ${shownAvatar("u")} AS avatar, u.picture FROM friends f JOIN users u ON u.id = CASE WHEN f.a = ?1 THEN f.b ELSE f.a END
     WHERE f.a = ?1 OR f.b = ?1 ORDER BY u.name COLLATE NOCASE, u.id`,
  ).bind(user.id).all<FriendRow>();
  return json({
    code: await friendCode(db, user.id),
    friends: (rows.results ?? []).map(publicFriend),
  });
}

/** Adding is instant and mutual: one row makes each player the other's friend. */
async function addFriend(db: D1Database, user: User, input: Record<string, unknown>): Promise<Response> {
  const code = typeof input.code === "string" ? input.code.toUpperCase().replace(/[\s-]/g, "") : "";
  if (!FRIEND_CODE_RE.test(code)) return fail(404, "code_not_found");
  const now = Date.now();
  const tries = await db.prepare(
    `INSERT INTO friend_tries (user_id, started, count) VALUES (?1, ?2, 1)
     ON CONFLICT (user_id) DO UPDATE SET
       count = CASE WHEN started < ?3 THEN 1 ELSE count + 1 END,
       started = CASE WHEN started < ?3 THEN ?2 ELSE started END
     RETURNING count`,
  ).bind(user.id, now, now - ADD_WINDOW_MS).first<{ count: number }>();
  if ((tries?.count ?? 0) > ADD_TRIES) return fail(429, "too_many_tries");

  const friend = await db.prepare(
    `SELECT u.id, u.name, ${shownAvatar("u")} AS avatar, u.picture FROM friend_codes c JOIN users u ON u.id = c.user_id WHERE c.code = ?`,
  ).bind(code).first<FriendRow>();
  if (!friend) return fail(404, "code_not_found");
  if (friend.id === user.id) return fail(400, "own_code");
  const [a, b] = user.id < friend.id ? [user.id, friend.id] : [friend.id, user.id];
  if (await db.prepare("SELECT 1 FROM friends WHERE a = ? AND b = ?").bind(a, b).first()) return fail(409, "already_friends");
  const counts = await db.prepare(
    `SELECT (SELECT COUNT(*) FROM friends WHERE a = ?1 OR b = ?1) AS mine,
            (SELECT COUNT(*) FROM friends WHERE a = ?2 OR b = ?2) AS theirs`,
  ).bind(user.id, friend.id).first<{ mine: number; theirs: number }>();
  if (!counts || counts.mine >= FRIENDS_MAX || counts.theirs >= FRIENDS_MAX) return fail(409, "friends_full");
  await db.prepare("INSERT OR IGNORE INTO friends (a, b, created_at) VALUES (?, ?, ?)").bind(a, b, now).run();
  return json({ friend: publicFriend(friend) });
}

/** Removes the pair for both players; removing someone who is not a friend also answers 204. */
async function removeFriend(db: D1Database, user: User, id: string): Promise<Response> {
  const [a, b] = user.id < id ? [user.id, id] : [id, user.id];
  await db.prepare("DELETE FROM friends WHERE a = ? AND b = ?").bind(a, b).run();
  return new Response(null, { status: 204 });
}

/** The account's friend code, made on first use and never changed. */
async function friendCode(db: D1Database, userId: string): Promise<string> {
  for (let attempt = 0; attempt < 5; attempt++) {
    const code = Array.from(crypto.getRandomValues(new Uint8Array(8)), (n) => CODE_ALPHABET[n % CODE_ALPHABET.length]).join("");
    // A taken code leaves nothing inserted and the read finds no row; an existing row wins.
    await db.prepare("INSERT OR IGNORE INTO friend_codes (code, user_id) VALUES (?, ?)").bind(code, userId).run();
    const row = await db.prepare("SELECT code FROM friend_codes WHERE user_id = ?").bind(userId).first<{ code: string }>();
    if (row) return row.code;
  }
  throw new Error("no free friend code");
}

// Invites

function inbox(env: Env, userId: string): DurableObjectStub {
  return env.INBOXES.get(env.INBOXES.idFromName(userId));
}

/**
 * The host of an open online room invites a friend. The room checks the host key and the
 * open seat, and allows one live invite per friend; the invite then goes to the friend's
 * inbox for two minutes, and to their iPhones as a notification (src/push.ts).
 */
async function sendInvite(env: Env, db: D1Database, user: User, input: Record<string, unknown>): Promise<Response> {
  const friendId = typeof input.friendId === "string" ? input.friendId : "";
  const code = typeof input.code === "string" ? input.code : "";
  const key = typeof input.key === "string" ? input.key : "";
  if (!friendId || !ROOM_CODE_RE.test(code) || !HOST_KEY_RE.test(key)) return fail(400, "bad_request");
  const now = Date.now();
  const tries = await db.prepare(
    `INSERT INTO invite_tries (user_id, started, count) VALUES (?1, ?2, 1)
     ON CONFLICT (user_id) DO UPDATE SET
       count = CASE WHEN started < ?3 THEN 1 ELSE count + 1 END,
       started = CASE WHEN started < ?3 THEN ?2 ELSE started END
     RETURNING count`,
  ).bind(user.id, now, now - INVITE_WINDOW_MS).first<{ count: number }>();
  if ((tries?.count ?? 0) > INVITE_TRIES) return fail(429, "too_many_invites");
  const [a, b] = user.id < friendId ? [user.id, friendId] : [friendId, user.id];
  if (!(await db.prepare("SELECT 1 FROM friends WHERE a = ? AND b = ?").bind(a, b).first())) return fail(403, "not_friends");

  const id = randomToken(16);
  const reply = await env.ROOMS.get(env.ROOMS.idFromName(code)).fetch(new Request("https://internal/invite", {
    method: "POST", body: JSON.stringify({ key, id, to: friendId }),
  }));
  const room = (await reply.json()) as { error?: string; game: string; seats: number; players: number };
  if (room.error) return fail(room.error === "not_host" ? 403 : 409, room.error);
  const from = publicFriend(user);
  const invite: Invite = {
    id, from: { id: from.id, name: from.name, ...(from.avatar ? { avatar: from.avatar } : {}) }, code,
    game: room.game, seats: room.seats, players: room.players, expires: now + INVITE_MS,
  };
  await inbox(env, friendId).fetch(new Request("https://internal/deliver", { method: "POST", body: JSON.stringify(invite) }));
  await pushInvite(env, db, friendId, invite);
  return json({ id, ttlMs: INVITE_MS });
}

// Progress (phase 2)

type ProgressSnap = Record<string, unknown>;

const EMPTY_PROGRESS: ProgressSnap = {
  totalXp: 0, stars: 0, streak: 0, streakDayKey: "", dayKey: "",
  missionIds: [], missionCounts: {}, missionClaimed: [], achievements: [],
  lifetimeWins: {}, lifetimePlayed: [], dayFinished: 0, dayWins: 0,
  dayWinsByGame: {}, daySixes: 0, dayClears: 0, dayCaptures: 0,
  dayOnlineFinished: 0, dayAdStars: 0, hadStreak7: false,
};

async function getProgress(db: D1Database, user: User): Promise<Response> {
  await syncAnnualBonus(db, user.id);
  const row = await db.prepare("SELECT snapshot FROM progress WHERE user_id = ?").bind(user.id).first<{ snapshot: string }>();
  return json(parseSnap(row?.snapshot) ?? EMPTY_PROGRESS);
}

async function syncProgress(db: D1Database, user: User, input: Record<string, unknown>): Promise<Response> {
  await syncAnnualBonus(db, user.id);
  const local = asSnap(input) ?? EMPTY_PROGRESS;
  return json(await settle(async () => {
    const now = Date.now();
    const book = await readBook(db, user.id, now);
    const remote = parseSnap(book.progress ?? undefined) ?? EMPTY_PROGRESS;
    const balance = num(remote.stars);
    // The phone's total is only a claim: it can raise the balance by what is still allowed.
    let claim = Math.max(0, Math.floor(num(local.stars)) - balance);
    const credits: Credit[] = [];
    const take = (kind: Credit["kind"], most: number) => {
      const amount = Math.min(claim, most);
      if (amount <= 0) return;
      credits.push({ kind, amount });
      claim -= amount;
    };
    // A snapshot with a day came from a phone, so accounts older than the ledger are open.
    const opened = book.starsOpened || str(remote.dayKey) !== "";
    if (!opened) take("opening", book.openingLeft);
    take("daily", book.dailyLeft);
    const known = new Set(strList(remote.achievements));
    const fresh = new Set(strList(local.achievements).filter((id) => !known.has(id))).size;
    take("achievement", Math.min(book.achievementsLeft, fresh * ACHIEVEMENT_STARS));
    const merged = {
      ...mergeProgress(local, remote),
      stars: balance + credits.reduce((sum, c) => sum + c.amount, 0),
    };
    const done = await writeBook(db, user.id, book, {
      progress: JSON.stringify(merged), credits, keys: book.starsOpened ? [] : [OPENED_STARS],
    }, now);
    return { done, value: merged };
  }));
}

async function grantProgress(db: D1Database, user: User, input: Record<string, unknown>): Promise<Response> {
  const key = typeof input.key === "string" ? input.key.slice(0, 120) : "";
  const now = Date.now();
  const grant = grantFor(key, num(input.xp), Math.max(0, num(input.stars)), now);
  if (!grant) return fail(400, "bad_request");
  const snapshot = await settle(async () => {
    const book = await readBook(db, user.id, now);
    const snap = parseSnap(book.progress ?? undefined) ?? { ...EMPTY_PROGRESS };
    const seen = await db.prepare(
      "SELECT 1 AS ok FROM progress_grants WHERE user_id = ? AND grant_key = ?",
    ).bind(user.id, key).first();
    if (seen) return { done: true, value: snap };
    if (grant.limit) {
      const used = await db.prepare(
        "SELECT COUNT(*) AS n FROM progress_grants WHERE user_id = ? AND grant_key LIKE ?",
      ).bind(user.id, grant.limit.like).first<{ n: number }>();
      if (Number(used?.n ?? 0) >= grant.limit.max) return { done: true, value: snap };
    }
    const daily = Math.min(grant.daily, book.dailyLeft);
    const achievement = Math.min(grant.achievements, book.achievementsLeft);
    if (grant.xp + daily + achievement <= 0) return { done: true, value: snap };
    const next = { ...snap, totalXp: num(snap.totalXp) + grant.xp, stars: num(snap.stars) + daily + achievement };
    const done = await writeBook(db, user.id, book, {
      progress: JSON.stringify(next),
      credits: [{ kind: "daily", amount: daily }, { kind: "achievement", amount: achievement }],
      keys: [key],
    }, now);
    return { done, value: next };
  });
  // An invited friend's game may be the one that earns the invite stars. A problem there
  // must not cost the player the game's own reward.
  if (key.startsWith("finish:")) {
    try {
      if (await settleFriend(db, user.id, now)) {
        return json(parseSnap((await readBook(db, user.id, now)).progress ?? undefined) ?? snapshot);
      }
    } catch (e) {
      logError("invite stars", e);
    }
  }
  return json(snapshot);
}

function parseSnap(raw: string | undefined): ProgressSnap | null {
  if (!raw) return null;
  try {
    const v = JSON.parse(raw);
    return asSnap(v);
  } catch {
    return null;
  }
}

function asSnap(v: unknown): ProgressSnap | null {
  if (!v || typeof v !== "object") return null;
  return v as ProgressSnap;
}

function num(v: unknown): number {
  return typeof v === "number" && Number.isFinite(v) ? v : 0;
}

function str(v: unknown): string {
  return typeof v === "string" ? v : "";
}

function strList(v: unknown): string[] {
  return Array.isArray(v) ? v.filter((x): x is string => typeof x === "string") : [];
}

function numMap(v: unknown): Record<string, number> {
  if (!v || typeof v !== "object") return {};
  const out: Record<string, number> = {};
  for (const [k, val] of Object.entries(v as Record<string, unknown>)) {
    if (typeof val === "number" && Number.isFinite(val)) out[k] = val;
  }
  return out;
}

/** Max-merge matching shared ProgressEngine.merge. */
function mergeProgress(local: ProgressSnap, remote: ProgressSnap): ProgressSnap {
  const localDay = str(local.dayKey);
  const remoteDay = str(remote.dayKey);
  const dayKey = localDay >= remoteDay ? localDay : remoteDay;
  const primary = localDay >= remoteDay ? local : remote;
  const sameDay = localDay === remoteDay && localDay.length > 0;
  const maxMap = (a: Record<string, number>, b: Record<string, number>) => {
    const keys = new Set([...Object.keys(a), ...Object.keys(b)]);
    const out: Record<string, number> = {};
    for (const k of keys) out[k] = Math.max(a[k] ?? 0, b[k] ?? 0);
    return out;
  };
  return {
    totalXp: Math.max(num(local.totalXp), num(remote.totalXp)),
    stars: Math.max(num(local.stars), num(remote.stars)),
    streak: Math.max(num(local.streak), num(remote.streak)),
    streakDayKey: str(local.streakDayKey) >= str(remote.streakDayKey) ? str(local.streakDayKey) : str(remote.streakDayKey),
    dayKey,
    missionIds: strList(primary.missionIds).length === 3 ? strList(primary.missionIds) : strList(local.missionIds),
    missionCounts: sameDay ? maxMap(numMap(local.missionCounts), numMap(remote.missionCounts)) : numMap(primary.missionCounts),
    missionClaimed: sameDay
      ? [...new Set([...strList(local.missionClaimed), ...strList(remote.missionClaimed)])]
      : strList(primary.missionClaimed),
    achievements: [...new Set([...strList(local.achievements), ...strList(remote.achievements)])],
    matchCounts: maxMap(numMap(local.matchCounts), numMap(remote.matchCounts)),
    lifetimeWins: maxMap(numMap(local.lifetimeWins), numMap(remote.lifetimeWins)),
    lifetimePlayed: [...new Set([...strList(local.lifetimePlayed), ...strList(remote.lifetimePlayed)])],
    dayFinished: sameDay ? Math.max(num(local.dayFinished), num(remote.dayFinished)) : num(primary.dayFinished),
    dayWins: sameDay ? Math.max(num(local.dayWins), num(remote.dayWins)) : num(primary.dayWins),
    dayWinsByGame: sameDay ? maxMap(numMap(local.dayWinsByGame), numMap(remote.dayWinsByGame)) : numMap(primary.dayWinsByGame),
    daySixes: sameDay ? Math.max(num(local.daySixes), num(remote.daySixes)) : num(primary.daySixes),
    dayClears: sameDay ? Math.max(num(local.dayClears), num(remote.dayClears)) : num(primary.dayClears),
    dayCaptures: sameDay ? Math.max(num(local.dayCaptures), num(remote.dayCaptures)) : num(primary.dayCaptures),
    dayOnlineFinished: sameDay ? Math.max(num(local.dayOnlineFinished), num(remote.dayOnlineFinished)) : num(primary.dayOnlineFinished),
    dayAdStars: sameDay ? Math.max(num(local.dayAdStars), num(remote.dayAdStars)) : num(primary.dayAdStars),
    hadStreak7: Boolean(local.hadStreak7) || Boolean(remote.hadStreak7),
  };
}

// Cosmetics (phase 3)

const DEFAULT_OWNED = [
  "frame_default", "emotes_default", "dice_classic",
  "congklak_board_teak", "congklak_seeds_classic",
  "ludo_pawn_classic", "ular_board_classic", "gaple_tile_classic",
  "kapal_ship_classic", "balok_classic", "werewolf_village_classic",
  "title_none",
];

/** Star prices for purchasable items (matches shared Cosmetics catalog). */
const COSMETIC_PRICES: Record<string, { stars: number; slot: string }> = {
  frame_gold: { stars: 60, slot: "frame" },
  frame_seed: { stars: 80, slot: "frame" },
  emotes_ramai: { stars: 100, slot: "emotes" },
  dice_gold: { stars: 60, slot: "dice" },
  congklak_board_ebony: { stars: 120, slot: "congklakBoard" },
  congklak_seeds_jade: { stars: 80, slot: "congklakSeeds" },
  ludo_pawn_clay: { stars: 100, slot: "ludoPawns" },
  ular_board_batik: { stars: 120, slot: "ularBoard" },
  gaple_tile_ivory: { stars: 100, slot: "gapleTiles" },
  kapal_ship_pinisi: { stars: 100, slot: "kapalShips" },
  balok_candy: { stars: 80, slot: "balokPieces" },
  werewolf_village_dusk: { stars: 120, slot: "werewolfRing" },
};

type CosmeticsSnap = { owned: string[]; equipped: Record<string, string> };

const EMPTY_COSMETICS: CosmeticsSnap = {
  owned: [...DEFAULT_OWNED],
  equipped: {
    frame: "frame_default",
    title: "title_none",
    emotes: "emotes_default",
    dice: "dice_classic",
    congklakBoard: "congklak_board_teak",
    congklakSeeds: "congklak_seeds_classic",
    ludoPawns: "ludo_pawn_classic",
    ularBoard: "ular_board_classic",
    gapleTiles: "gaple_tile_classic",
    kapalShips: "kapal_ship_classic",
    balokPieces: "balok_classic",
    werewolfRing: "werewolf_village_classic",
  },
};

async function getCosmetics(db: D1Database, user: User): Promise<Response> {
  return json(await loadCosmetics(db, user.id));
}

async function syncCosmetics(db: D1Database, user: User, input: Record<string, unknown>): Promise<Response> {
  const sent = asCosmetics(input) ?? EMPTY_COSMETICS;
  return json(await settle(async () => {
    const now = Date.now();
    const book = await readBook(db, user.id, now);
    const remote = await cosmeticsFrom(db, user.id, book.cosmetics);
    const progress = parseSnap(book.progress ?? undefined) ?? { ...EMPTY_PROGRESS };
    // Star items the relay has not sold yet: guest purchases on the first sync, after that
    // purchases whose request got lost. They are paid for here, or not kept.
    const opened = book.itemsOpened || hasLoadout(book.cosmetics);
    const credits: Credit[] = [];
    const paid: string[] = [];
    let { openingLeft, dailyLeft } = book;
    let stars = num(progress.stars);
    const claims = [...new Set(sent.owned)]
      .filter((id) => isStarItem(id) && !remote.owned.includes(id))
      .sort((a, b) => COSMETIC_PRICES[a]!.stars - COSMETIC_PRICES[b]!.stars);
    for (const id of claims) {
      const price = COSMETIC_PRICES[id]!.stars;
      if (!opened && price <= openingLeft) {
        openingLeft -= price;
        credits.push({ kind: "opening", amount: price });
      } else {
        // Stars earned and spent offline never reached the balance: today's allowance covers them.
        const short = Math.max(0, price - stars);
        if (short > dailyLeft) continue;
        dailyLeft -= short;
        stars += short - price;
        credits.push({ kind: "daily", amount: short });
      }
      credits.push({ kind: "spend", amount: -price });
      paid.push(id);
    }
    const merged = mergeCosmetics({ ...sent, owned: paid }, remote);
    const done = await writeBook(db, user.id, book, {
      cosmetics: JSON.stringify(merged),
      progress: stars === num(progress.stars) ? undefined : JSON.stringify({ ...progress, stars }),
      credits,
      keys: book.itemsOpened ? [] : [OPENED_ITEMS],
    }, now);
    return { done, value: merged };
  }));
}

/** A loadout is only stored by a phone's sync; relay grants leave it empty. */
function hasLoadout(raw: string | null): boolean {
  const snap = raw ? JSON.parse(raw) as { equipped?: Record<string, unknown> } : null;
  return !!snap?.equipped && Object.keys(snap.equipped).length > 0;
}

async function buyCosmetic(db: D1Database, user: User, input: Record<string, unknown>): Promise<Response> {
  const itemId = typeof input.itemId === "string" ? input.itemId.slice(0, 64) : "";
  if (!isStarItem(itemId)) return fail(400, "bad_request");
  const price = COSMETIC_PRICES[itemId]!;
  const bought = await settle(async () => {
    const now = Date.now();
    const book = await readBook(db, user.id, now);
    const cos = await cosmeticsFrom(db, user.id, book.cosmetics);
    const progress = parseSnap(book.progress ?? undefined) ?? { ...EMPTY_PROGRESS };
    const stars = num(progress.stars);
    if (cos.owned.includes(itemId)) return { done: true, value: { cosmetics: cos, stars } };
    if (stars < price.stars) return { done: true, value: null };
    const cosmetics: CosmeticsSnap = {
      owned: [...cos.owned, itemId], equipped: { ...cos.equipped, [price.slot]: itemId },
    };
    const left = stars - price.stars;
    const done = await writeBook(db, user.id, book, {
      cosmetics: JSON.stringify(cosmetics),
      progress: JSON.stringify({ ...progress, stars: left }),
      credits: [{ kind: "spend", amount: -price.stars }],
    }, now);
    return { done, value: { cosmetics, stars: left } };
  });
  return bought ? json(bought) : fail(400, "insufficient_stars");
}

/** Stored snapshot with granted items taken from the relay's records, not from `owned`. */
async function loadCosmetics(db: D1Database, userId: string): Promise<CosmeticsSnap> {
  const row = await db.prepare("SELECT snapshot FROM cosmetics WHERE user_id = ?").bind(userId).first<{ snapshot: string }>();
  return cosmeticsFrom(db, userId, row?.snapshot ?? null);
}

async function cosmeticsFrom(db: D1Database, userId: string, raw: string | null): Promise<CosmeticsSnap> {
  const snap = asCosmetics(raw ? JSON.parse(raw) : null) ?? EMPTY_COSMETICS;
  const owned = [...new Set([
    ...DEFAULT_OWNED, ...snap.owned.filter(isStarItem), ...await grantedCosmetics(db, userId),
  ])];
  return { owned, equipped: ownedLoadout(snap.equipped, owned) };
}

function isStarItem(id: string): boolean {
  return Object.hasOwn(COSMETIC_PRICES, id);
}

/**
 * Items that are granted, never bought with stars. A new one needs its record read here,
 * or sync drops it.
 */
async function grantedCosmetics(db: D1Database, userId: string): Promise<string[]> {
  const row = await db.prepare(
    `SELECT
       ${hasPlus("?1")} AS plus,
       EXISTS (SELECT 1 FROM ranked_reward WHERE user_id = ?1) AS season,
       EXISTS (SELECT 1 FROM uji_redemptions WHERE user_id = ?1 AND reward = 'frame_tester') AS tester,
       EXISTS (SELECT 1 FROM progress_grants g
               JOIN cup_prizes p ON g.grant_key = 'cup_prize:' || p.cup_id || ':1'
               WHERE g.user_id = ?1) AS cup`,
  ).bind(userId).first<{ plus: number; season: number; tester: number; cup: number }>();
  return [
    ...(row?.plus ? PLUS_ITEMS : []),
    ...(row?.season ? [SEASON_FRAME, SEASON_TITLE] : []),
    ...(row?.tester ? [TESTER_FRAME] : []),
    ...(row?.cup ? [TITLE_CUP] : []),
  ];
}

/** Puts a slot back to its default when the equipped item is not owned. */
function ownedLoadout(equipped: Record<string, string>, owned: string[]): Record<string, string> {
  const out: Record<string, string> = { ...EMPTY_COSMETICS.equipped };
  for (const k of Object.keys(out)) {
    const id = equipped[k];
    if (id && owned.includes(id)) out[k] = id;
  }
  return out;
}

function asCosmetics(v: unknown): CosmeticsSnap | null {
  if (!v || typeof v !== "object") return null;
  const o = v as Record<string, unknown>;
  const owned = strList(o.owned);
  const eq = (o.equipped && typeof o.equipped === "object") ? o.equipped as Record<string, unknown> : {};
  const equipped: Record<string, string> = { ...EMPTY_COSMETICS.equipped };
  for (const k of Object.keys(equipped)) {
    if (typeof eq[k] === "string" && (eq[k] as string).length > 0) equipped[k] = eq[k] as string;
  }
  return { owned: [...new Set([...DEFAULT_OWNED, ...owned])], equipped };
}

function mergeCosmetics(local: CosmeticsSnap, remote: CosmeticsSnap): CosmeticsSnap {
  const owned = [...new Set([...local.owned, ...remote.owned, ...DEFAULT_OWNED])];
  const localPaid = local.owned.filter((id) => COSMETIC_PRICES[id]).length;
  const remotePaid = remote.owned.filter((id) => COSMETIC_PRICES[id]).length;
  const base = remotePaid > localPaid ? remote : local;
  return { owned, equipped: ownedLoadout(base.equipped, owned) };
}

// Helpers

/** Creates tables, then adds columns that older D1 databases predate. */
async function ensureSchema(db: D1Database): Promise<void> {
  await db.batch(SCHEMA.map((sql) => db.prepare(sql)));
  const info = await db.prepare("PRAGMA table_info(users)").all<{ name: string }>();
  const cols = new Set((info.results ?? []).map((r) => r.name));
  if (!cols.has("avatar")) await db.prepare("ALTER TABLE users ADD COLUMN avatar TEXT NOT NULL DEFAULT ''").run();
  if (!cols.has("picture")) await db.prepare("ALTER TABLE users ADD COLUMN picture TEXT").run();
  const pushInfo = await db.prepare("PRAGMA table_info(push_tokens)").all<{ name: string }>();
  if (!(pushInfo.results ?? []).some((r) => r.name === "bundle")) {
    await db.prepare("ALTER TABLE push_tokens ADD COLUMN bundle TEXT NOT NULL DEFAULT ''").run();
  }
  const sessionInfo = await db.prepare("PRAGMA table_info(sessions)").all<{ name: string }>();
  if (!(sessionInfo.results ?? []).some((r) => r.name === "last_used")) {
    await db.prepare("ALTER TABLE sessions ADD COLUMN last_used INTEGER").run();
  }
  await ensureDeviceColumns(db);
  await ensurePlusTest(db);
  // For the daily clean-up and the owner's usage page (usage.ts); after the column exists.
  await db.batch([
    db.prepare("CREATE INDEX IF NOT EXISTS sessions_active ON sessions (COALESCE(last_used, created_at), user_id)"),
    db.prepare("CREATE INDEX IF NOT EXISTS users_created ON users (created_at)"),
    db.prepare("CREATE INDEX IF NOT EXISTS users_name ON users (name COLLATE NOCASE, id)"),
  ]);
}

/** API shape for the signed-in user: resolved avatar, plus picture for the Google picker. */
function publicUser(user: User): Record<string, string> {
  const out: Record<string, string> = { id: user.id, name: user.name, provider: user.provider };
  const avatar = resolvedAvatar(user.avatar, user.picture, user.id);
  if (avatar) out.avatar = avatar;
  const picture = googlePicture(user.picture);
  if (user.provider === "google" && picture) out.picture = picture;
  return out;
}

/** Friend / invite `from`: id, name, and resolved avatar when set. */
function publicFriend(row: { id: string; name: string; avatar?: string; picture?: string | null }): { id: string; name: string; avatar?: string } {
  const out: { id: string; name: string; avatar?: string } = { id: row.id, name: row.name };
  const avatar = resolvedAvatar(row.avatar ?? "", row.picture ?? null, row.id);
  if (avatar) out.avatar = avatar;
  return out;
}

function cleanName(raw: unknown): string {
  if (typeof raw !== "string") return "";
  return [...raw.replace(/[\u0000-\u001f\u007f]/g, "").trim()].slice(0, NAME_MAX).join("");
}

async function body(request: Request): Promise<Record<string, unknown>> {
  try {
    const value = await request.json();
    return value && typeof value === "object" ? (value as Record<string, unknown>) : {};
  } catch {
    return {};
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

function randomToken(bytes = 32): string {
  return toBase64Url(crypto.getRandomValues(new Uint8Array(bytes)));
}

async function sha256(text: string): Promise<string> {
  return toBase64Url(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text))));
}

function toBase64Url(bytes: Uint8Array): string {
  let binary = "";
  for (const b of bytes) binary += String.fromCharCode(b);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function fromBase64Url(text: string): Uint8Array {
  const binary = atob(text.replace(/-/g, "+").replace(/_/g, "/"));
  return Uint8Array.from(binary, (c) => c.charCodeAt(0));
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
function jwtPart(token: string, index: number): Record<string, any> | null {
  try {
    const value = JSON.parse(new TextDecoder().decode(fromBase64Url(token.split(".")[index] ?? "")));
    return value && typeof value === "object" ? value : null;
  } catch {
    return null;
  }
}
