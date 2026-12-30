import type { Presence } from "./inbox";
import {
  PARTNER_SCHEMA, partnerCode, partnerSummary, reviewPartner, reviewQueue, staffPromos, MIN_PAYOUT, HOLD_MS,
  payoutBalance, payoutHistory, validWithdrawal, requestPayout, cancelPayout, startPayout, closePayout,
} from "./partner";
import { INVITE_STARS_SCHEMA, inviteStarsView, payInviter, stopInviteStars } from "./invite-stars";
import { logError } from "./log";
import { closeOrder, merchQueue } from "./merch";
import {
  UJI_REDEEM_SCHEMA, cleanLinkCode, gameUser, googleEmailMatches, linkAccounts, liveSession, redeem, redeemLinkCode, type GameUser, rewardsView, staffLinks, unlink,
} from "./uji-redeem";
import { backfillAppleOrders, backfillPlayOrders, backfillPlusTests, ensurePlusTest } from "./plus";
import { ensureOrders } from "./orders";
import type { AdmobEnv } from "./admob";
import { usageReport, type GameUsage } from "./usage";
import { INSTALLS_SCHEMA } from "./installs";
import { ensureDeviceColumns, usersPage } from "./users";
/**
 * Tester ledger for the marketing site (`/uji/`, `/ajak/`, and the EN paths).
 *
 * An account is an email plus a password, or an email plus a linked game account: the
 * site then signs in with Google or Apple and swaps that game session for a tester one. Sending a report creates the account
 * when it is new, and a passed report adds one point and the public name.
 * Every account gets one invite code (`KR-…`); it adds no points. Report points buy
 * in-game rewards for a linked game account (src/uji-redeem.ts). Cash referral stays later
 * (see docs/decisions.md).
 *
 * The site and the relay are different hosts, so a new session returns its
 * token in the JSON body. The page keeps it and sends `Authorization: Bearer`.
 */

export interface TesterEnv extends AdmobEnv {
  DB?: D1Database;
  /** Games played and players online (src/stats.ts), for the owner's usage view. */
  STATS?: DurableObjectNamespace;
  /** Invites inboxes (src/inbox.ts), whose open sockets tell who is online. */
  INBOXES?: DurableObjectNamespace;
  /** Owner login. Password is a secret (`wrangler secret put OWNER_PASSWORD`). */
  OWNER_EMAIL?: string;
  OWNER_PASSWORD?: string;
  PARTNER_PAYOUT_KEY?: string;
  /** Optional bearer that can review reports without a session. */
  ADMIN_TOKEN?: string;
  EMAIL_FROM?: string;
  /** Public site origin used in the password-reset letter. */
  SITE_ORIGIN?: string;
  EMAIL?: { send(message: unknown): Promise<unknown> };
  PLAY_PACKAGE_NAME?: string;
  PLAY_SERVICE_ACCOUNT_JSON?: string;
  APPLE_BUNDLE_ID?: string;
  APPLE_IAP_ISSUER_ID?: string;
  APPLE_IAP_KEY_ID?: string;
  APPLE_IAP_PRIVATE_KEY?: string;
}

const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const REPORT_POINTS = 1;
const HOUR = 60 * 60 * 1000;
const DAY = 24 * HOUR;
/** Abuse limits sized for a public launch; carrier NAT shares one IP among many people. */
const SIGNUPS_PER_IP = 10;
const MAX_PENDING = 10;
const SHOTS_PER_DAY = 300;
/** One report can carry several pictures. Together they stay inside the 1.5 MB row the site already used for one. */
const MAX_SHOTS = 4;
const MAX_SHOT_BYTES = 1_500_000;
const RENAMES_PER_DAY = 3;
const REPORT_LINES = 12;
const SITE = "https://krida.ardeman.com";
const OTP_MINUTES = 10;
const STEP_UP_MINUTES = 15;
const EMAIL_CODE_TRIES = 5;

let schemaReady: Promise<void> | undefined;
let devicesReady: Promise<void> | undefined;

export function cleanName(raw: unknown): string {
  return String(raw ?? "")
    .replace(/[\u0000-\u001f]/g, " ")
    .replace(/\s+/g, " ")
    .trim()
    .slice(0, 40);
}

export function cleanText(raw: unknown, max: number): string {
  return String(raw ?? "")
    .replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f]/g, " ")
    .trim()
    .slice(0, max);
}

export function cleanContact(raw: unknown): string {
  const s = String(raw ?? "").trim().toLowerCase();
  if (!EMAIL.test(s) || s.length > 80) return "";
  return s;
}

export function cleanPassword(raw: unknown): string {
  const s = String(raw ?? "");
  if (s.length < 8 || s.length > 72) return "";
  return s;
}

export function passwordsMatch(password: string, confirm: unknown): boolean {
  return !!password && sameHex(password, String(confirm ?? ""));
}

function sameHex(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

export function noteId(n: number): string {
  const bytes = new Uint8Array(n);
  crypto.getRandomValues(bytes);
  let out = "";
  for (let i = 0; i < n; i++) out += ALPHABET[bytes[i] % ALPHABET.length];
  return out;
}

export async function hashPassword(password: string, salt: Uint8Array): Promise<string> {
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(password), "PBKDF2", false, [
    "deriveBits",
  ]);
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", salt: salt as BufferSource, iterations: 60000, hash: "SHA-256" },
    key,
    256,
  );
  return hex(new Uint8Array(bits));
}

function hex(bytes: Uint8Array): string {
  return [...bytes].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function hexToBytes(value: string): Uint8Array {
  const out = new Uint8Array(value.length / 2);
  for (let i = 0; i < out.length; i++) out[i] = parseInt(value.slice(i * 2, i * 2 + 2), 16);
  return out;
}

async function sha256hex(text: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return hex(new Uint8Array(digest));
}

async function personId(contact: string): Promise<string> {
  return (await sha256hex(contact)).slice(0, 16);
}

/**
 * Who a limit counts, as a fingerprint: the table never holds an address or an email. It is
 * keyed with the payout secret, because the few possible IPv4 addresses of a plain hash can
 * simply be tried one by one.
 */
async function limitKey(env: TesterEnv, bucket: string, id: string): Promise<string> {
  const text = "rate|" + bucket + "|" + id;
  if (!env.PARTNER_PAYOUT_KEY) return bucket + ":" + (await sha256hex(text)).slice(0, 32);
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(env.PARTNER_PAYOUT_KEY),
    { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const mac = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(text));
  return bucket + ":" + hex(new Uint8Array(mac)).slice(0, 32);
}

/** Daily cron: drops ended sessions, and counters whose window is over (a day at most). */
export async function cleanUpTesters(env: TesterEnv): Promise<void> {
  if (!env.DB) return;
  await ensureSchema(env);
  await env.DB.prepare(`DELETE FROM uji_rate_limits WHERE window_start < ?1`).bind(Date.now() - DAY).run();
  // sessionActor already refuses these.
  await env.DB.prepare(`DELETE FROM uji_sessions WHERE NOT (${liveSession()})`).run();
  try {
    await sendOwnerReport(env);
  } catch (e) {
    logError("owner.report", e);
  }
}

/** Fixed-window rate limit in D1 (survives isolate restarts; shared across edges). */
async function limited(
  env: TesterEnv,
  id: string,
  bucket: string,
  max: number,
  windowMs: number,
): Promise<boolean> {
  if (!env.DB) return false;
  const key = await limitKey(env, bucket, String(id || "unknown"));
  const now = Date.now();
  const row = await env.DB.prepare(`SELECT window_start, count FROM uji_rate_limits WHERE key = ?1`)
    .bind(key)
    .first<{ window_start: number; count: number }>();
  if (!row || now - Number(row.window_start) >= windowMs) {
    await env.DB.prepare(
      `INSERT INTO uji_rate_limits (key, window_start, count)
       VALUES (?1, ?2, 1)
       ON CONFLICT(key) DO UPDATE SET window_start = ?2, count = 1`,
    )
      .bind(key, now)
      .run();
    return false;
  }
  if (Number(row.count) >= max) return true;
  await env.DB.prepare(`UPDATE uji_rate_limits SET count = count + 1 WHERE key = ?1`).bind(key).run();
  return false;
}

function clientIp(request: Request): string {
  return request.headers.get("cf-connecting-ip") || "local";
}

function json(data: unknown, status: number, extra?: Record<string, string>): Response {
  const headers: Record<string, string> = {
    "content-type": "application/json; charset=utf-8",
    "access-control-allow-origin": "*",
    "access-control-allow-headers": "content-type, authorization, x-uji-stepup",
    "access-control-allow-methods": "GET, POST, OPTIONS",
    "cache-control": "no-store",
  };
  if (extra) Object.assign(headers, extra);
  return new Response(JSON.stringify(data), { status, headers });
}

function readToken(request: Request): string {
  const auth = request.headers.get("authorization") || "";
  if (auth.startsWith("Bearer ")) {
    const token = auth.slice(7).trim();
    if (/^[A-Z2-9]{32}$/.test(token)) return token;
  }
  const header = request.headers.get("cookie") || "";
  for (const part of header.split(";")) {
    const bit = part.trim();
    if (bit.startsWith("uji_session=")) {
      const token = bit.slice("uji_session=".length);
      if (/^[A-Z2-9]{32}$/.test(token)) return token;
    }
  }
  return "";
}

function bearerOk(request: Request, env: TesterEnv): boolean {
  const expected = env.ADMIN_TOKEN || "";
  if (expected.length < 16) return false;
  const auth = request.headers.get("authorization") || "";
  return auth === "Bearer " + expected;
}

type Person = {
  id: string;
  name: string;
  contact: string;
  points: number;
  role: string;
  pass_hash: string | null;
  pass_salt: string | null;
};

type Actor = Person | { owner: true; role: "admin" };

function isStaff(actor: Actor | null): boolean {
  if (!actor) return false;
  if ("owner" in actor && actor.owner) return true;
  return "role" in actor && actor.role === "admin";
}

function readNamedCookie(request: Request, name: string): string {
  const header = request.headers.get("cookie") || "";
  const prefix = name + "=";
  for (const part of header.split(";")) {
    const bit = part.trim();
    if (bit.startsWith(prefix)) return bit.slice(prefix.length);
  }
  return "";
}

function readStepUpToken(request: Request): string {
  const header = (request.headers.get("x-uji-stepup") || "").trim();
  if (/^[A-Z2-9]{24}$/.test(header)) return header;
  const cookie = readNamedCookie(request, "uji_stepup");
  if (/^[A-Z2-9]{24}$/.test(cookie)) return cookie;
  return "";
}

function staffPersonKey(actor: Actor): string {
  if ("owner" in actor && actor.owner) return "owner";
  return String((actor as Person).id || "");
}

function staffLabel(env: TesterEnv, actor: Actor): string {
  if ("owner" in actor && actor.owner) return ownerEmail(env) || "owner";
  return String((actor as Person).contact || (actor as Person).id || "");
}

function staffMailTo(env: TesterEnv, actor: Actor): string {
  return staffLabel(env, actor);
}

function otpDigits(): string {
  const bytes = new Uint8Array(3);
  crypto.getRandomValues(bytes);
  const n = ((bytes[0]! << 16) | (bytes[1]! << 8) | bytes[2]!) % 1_000_000;
  return String(n).padStart(6, "0");
}

const CODE_WARNING: [string, string] = [
  "Kalau bukan kamu, abaikan surat ini. Jangan bagikan kodenya.",
  "If this was not you, ignore this letter. Do not share the code.",
];

function codeLetter(title: [string, string], code: string, notes: [string, string][] = []): Letter {
  return {
    title,
    lead: [["Berlaku " + OTP_MINUTES + " menit.", "Valid for " + OTP_MINUTES + " minutes."]],
    code,
    notes: [...notes, CODE_WARNING],
  };
}

function stepUpLetter(code: string): Letter {
  return codeLetter(["Kode konfirmasi admin", "Admin confirmation code"], code);
}

function emailCodeLetter(code: string): Letter {
  return codeLetter(["Kode masuk ke situs Krida", "Your code to sign in to the Krida site"], code, [[
    "Kode ini menautkan akun Google atau Apple ke email ini.",
    "This code links a Google or Apple account to this email.",
  ]]);
}

function proveCodeLetter(code: string): Letter {
  return codeLetter(["Kode verifikasi email", "Your code to verify your email"], code, [[
    "Kode ini membuktikan kamu punya email akun situs. Email Google atau Apple di game bisa berbeda.",
    "This code proves you own the site account email. Your Google or Apple game email may be different.",
  ]]);
}

async function hasStepUp(request: Request, env: TesterEnv, personKey: string): Promise<boolean> {
  const token = readStepUpToken(request);
  if (!token || !personKey) return false;
  const row = await env.DB!.prepare(
    `SELECT person_key FROM uji_admin_stepups
     WHERE token = ?1
       AND person_key = ?2
       AND created_at >= datetime('now', '-${STEP_UP_MINUTES} minutes')`,
  )
    .bind(token, personKey)
    .first();
  return !!row;
}

/** Accounts per page in the owner's list. */
const PEOPLE_PAGE = 20;

type StepActor = { key: string; label: string; owner: boolean; id?: string };

async function writeAudit(
  env: TesterEnv,
  actor: StepActor,
  action: string,
  target: string,
  detail?: string,
): Promise<void> {
  await env.DB!.prepare(
    `INSERT INTO uji_admin_audit (id, actor_key, actor_label, action, target, detail, created_at)
     VALUES (?1, ?2, ?3, ?4, ?5, ?6, datetime('now'))`,
  )
    .bind(
      noteId(10),
      actor.key,
      String(actor.label || "").slice(0, 80),
      String(action || "").slice(0, 40),
      String(target || "").slice(0, 80),
      String(detail || "").slice(0, 200),
    )
    .run();
}

/** Session staff need a fresh email code for mutations. Bearer ADMIN_TOKEN skips OTP. */
async function requireStepUp(
  request: Request,
  env: TesterEnv,
): Promise<{ actor: StepActor } | { error: Response }> {
  if (bearerOk(request, env)) {
    return { actor: { key: "token", label: "admin-token", owner: false } };
  }
  const actor = await sessionActor(request, env);
  if (!isStaff(actor)) return { error: json({ error: "unauthorized" }, 401) };
  const key = staffPersonKey(actor!);
  if (!(await hasStepUp(request, env, key))) {
    return { error: json({ error: "step_up" }, 403) };
  }
  return {
    actor: {
      key,
      label: staffLabel(env, actor!),
      owner: "owner" in actor! && !!actor!.owner,
      id: "owner" in actor! && actor!.owner ? "owner" : (actor as Person).id,
    },
  };
}

async function postAdminStepUp(request: Request, env: TesterEnv): Promise<Response> {
  if (!(await staff(request, env))) return json({ error: "unauthorized" }, 401);
  if (bearerOk(request, env)) return json({ ok: true, via: "token" }, 200);
  const actor = await sessionActor(request, env);
  if (!isStaff(actor)) return json({ error: "unauthorized" }, 401);
  const key = staffPersonKey(actor!);
  const to = staffMailTo(env, actor!);
  if (!to || !EMAIL.test(to)) return json({ error: "account" }, 400);
  const body = (await request.json().catch(() => ({}))) as Record<string, unknown>;
  const code = String(body.code || "").replace(/\s+/g, "");
  if (!code) {
    if (await limited(env, key, "stepup-send", 4, 15 * 60 * 1000)) {
      return json({ error: "slow_down" }, 429);
    }
    if (await limited(env, clientIp(request), "stepup-ip", 12, 15 * 60 * 1000)) {
      return json({ error: "slow_down" }, 429);
    }
    const otp = otpDigits();
    const codeHash = await sha256hex(otp);
    await env.DB!.batch([
      env.DB!.prepare(
        `DELETE FROM uji_admin_otps
         WHERE person_key = ?1 OR created_at < datetime('now', '-${OTP_MINUTES} minutes')`,
      ).bind(key),
      env.DB!.prepare(
        `INSERT INTO uji_admin_otps (person_key, code_hash, created_at)
         VALUES (?1, ?2, datetime('now'))`,
      ).bind(key, codeHash),
    ]);
    const ok = await deliverLetter(env, to, "Krida: kode admin", stepUpLetter(otp));
    await logMail(env, "Kode admin", ok);
    if (!ok) return json({ error: "mail" }, 503);
    return json({ sent: true }, 200);
  }
  if (!/^\d{6}$/.test(code)) return json({ error: "code" }, 400);
  if (await limited(env, key, "stepup-check", 12, 15 * 60 * 1000)) {
    return json({ error: "slow_down" }, 429);
  }
  const row = await env.DB!.prepare(
    `SELECT code_hash FROM uji_admin_otps
     WHERE person_key = ?1
       AND created_at >= datetime('now', '-${OTP_MINUTES} minutes')`,
  )
    .bind(key)
    .first<{ code_hash: string }>();
  if (!row || !sameHex(await sha256hex(code), row.code_hash)) {
    return json({ error: "code" }, 401);
  }
  const token = noteId(24);
  await env.DB!.batch([
    env.DB!.prepare(`DELETE FROM uji_admin_otps WHERE person_key = ?1`).bind(key),
    env.DB!.prepare(
      `DELETE FROM uji_admin_stepups
       WHERE person_key = ?1 OR created_at < datetime('now', '-${STEP_UP_MINUTES} minutes')`,
    ).bind(key),
    env.DB!.prepare(
      `INSERT INTO uji_admin_stepups (token, person_key, created_at)
       VALUES (?1, ?2, datetime('now'))`,
    ).bind(token, key),
  ]);
  return json({ ok: true, token }, 200);
}

async function ensureSchema(env: TesterEnv): Promise<void> {
  if (!env.DB) return;
  if (!schemaReady) {
    schemaReady = (async () => {
      await env.DB!.batch([
        env.DB!.prepare(
          `CREATE TABLE IF NOT EXISTS uji_people (
             id TEXT PRIMARY KEY, name TEXT NOT NULL, contact TEXT NOT NULL UNIQUE,
             points INTEGER NOT NULL DEFAULT 0, role TEXT NOT NULL DEFAULT 'user',
             pass_hash TEXT, pass_salt TEXT, created_at TEXT NOT NULL)`,
        ),
        env.DB!.prepare(
          `CREATE TABLE IF NOT EXISTS uji_reports (
             id TEXT PRIMARY KEY, person_id TEXT NOT NULL, device TEXT NOT NULL,
             summary TEXT NOT NULL, detail TEXT NOT NULL, image_type TEXT,
             image_count INTEGER NOT NULL DEFAULT 0,
             status TEXT NOT NULL, created_at TEXT NOT NULL)`,
        ),
        env.DB!.prepare(
          // Snapshot once, before the first community request. Later cold starts
          // must never add new reporters, even when the original list was empty.
          `CREATE TABLE IF NOT EXISTS uji_founding AS SELECT DISTINCT person_id FROM uji_reports`,
        ),
        env.DB!.prepare(
          `CREATE TABLE IF NOT EXISTS uji_shots (
             report_id TEXT PRIMARY KEY, mime TEXT NOT NULL, bytes BLOB NOT NULL)`,
        ),
        // Pictures after the first. `n` starts at 1; the first stays in uji_shots so older pages still load it.
        env.DB!.prepare(
          `CREATE TABLE IF NOT EXISTS uji_shot_extra (
             report_id TEXT NOT NULL, n INTEGER NOT NULL, mime TEXT NOT NULL, bytes BLOB NOT NULL,
             PRIMARY KEY (report_id, n))`,
        ),
        env.DB!.prepare(
          `CREATE TABLE IF NOT EXISTS uji_credits (
             name TEXT PRIMARY KEY, report_id TEXT NOT NULL, created_at TEXT NOT NULL)`,
        ),
        env.DB!.prepare(
          `CREATE TABLE IF NOT EXISTS uji_sessions (
             token TEXT PRIMARY KEY, person_id TEXT NOT NULL, created_at TEXT NOT NULL, seen_at TEXT)`,
        ),
        env.DB!.prepare(
          `CREATE TABLE IF NOT EXISTS uji_resets (
             token_hash TEXT PRIMARY KEY, person_id TEXT NOT NULL, created_at TEXT NOT NULL)`,
        ),
        env.DB!.prepare(
          `CREATE TABLE IF NOT EXISTS uji_mail (
             id TEXT PRIMARY KEY, subject TEXT NOT NULL, ok INTEGER NOT NULL, created_at TEXT NOT NULL)`,
        ),
        // Last owner digest. A quiet day sends nothing and still moves this mark.
        env.DB!.prepare(
          `CREATE TABLE IF NOT EXISTS uji_owner_report (
             id INTEGER PRIMARY KEY CHECK (id = 1), at_ms INTEGER NOT NULL, at_text TEXT NOT NULL)`,
        ),
        ...PARTNER_SCHEMA.map(sql => env.DB!.prepare(sql)),
        ...UJI_REDEEM_SCHEMA.map(sql => env.DB!.prepare(sql)),
        ...INVITE_STARS_SCHEMA.map(sql => env.DB!.prepare(sql)),
        env.DB!.prepare(
          `CREATE TABLE IF NOT EXISTS uji_rate_limits (
             key TEXT PRIMARY KEY, window_start INTEGER NOT NULL, count INTEGER NOT NULL)`,
        ),
        env.DB!.prepare(
          `CREATE TABLE IF NOT EXISTS uji_admin_otps (
             person_key TEXT PRIMARY KEY, code_hash TEXT NOT NULL, created_at TEXT NOT NULL)`,
        ),
        env.DB!.prepare(
          `CREATE TABLE IF NOT EXISTS uji_admin_stepups (
             token TEXT PRIMARY KEY, person_key TEXT NOT NULL, created_at TEXT NOT NULL)`,
        ),
        env.DB!.prepare(
          `CREATE TABLE IF NOT EXISTS uji_admin_audit (
             id TEXT PRIMARY KEY, actor_key TEXT NOT NULL, actor_label TEXT NOT NULL,
             action TEXT NOT NULL, target TEXT NOT NULL, detail TEXT NOT NULL DEFAULT '',
             created_at TEXT NOT NULL)`,
        ),
        // The lists on the site read a page of rows, however long these tables get.
        ...[
          `CREATE INDEX IF NOT EXISTS uji_reports_person ON uji_reports (person_id, created_at)`,
          `CREATE INDEX IF NOT EXISTS uji_reports_status ON uji_reports (status, created_at)`,
          `CREATE INDEX IF NOT EXISTS uji_reports_newest ON uji_reports (created_at)`,
          `CREATE INDEX IF NOT EXISTS uji_mail_newest ON uji_mail (created_at)`,
          `CREATE INDEX IF NOT EXISTS uji_audit_newest ON uji_admin_audit (created_at)`,
          `CREATE INDEX IF NOT EXISTS uji_promos_newest ON uji_promos (created_at)`,
          `CREATE INDEX IF NOT EXISTS uji_admins ON uji_people (name) WHERE role = 'admin'`,
        ].map(sql => env.DB!.prepare(sql)),
      ]);
      // Phone brand and model came later; older databases predate the columns.
      const info = await env.DB!.prepare("PRAGMA table_info(uji_reports)").all<{ name: string }>();
      const cols = new Set((info.results ?? []).map((r) => r.name));
      if (!cols.has("phone_brand")) {
        await env.DB!.prepare("ALTER TABLE uji_reports ADD COLUMN phone_brand TEXT NOT NULL DEFAULT ''").run();
      }
      if (!cols.has("phone_model")) {
        await env.DB!.prepare("ALTER TABLE uji_reports ADD COLUMN phone_model TEXT NOT NULL DEFAULT ''").run();
      }
      if (!cols.has("image_count")) {
        await env.DB!.prepare("ALTER TABLE uji_reports ADD COLUMN image_count INTEGER NOT NULL DEFAULT 0").run();
        await env.DB!.prepare(
          `UPDATE uji_reports SET image_count = 1
           WHERE image_count = 0 AND image_type IS NOT NULL AND image_type != ''`,
        ).run();
      }
      const sessionInfo = await env.DB!.prepare("PRAGMA table_info(uji_sessions)").all<{ name: string }>();
      if (!(sessionInfo.results ?? []).some((r) => r.name === "seen_at")) {
        await env.DB!.prepare("ALTER TABLE uji_sessions ADD COLUMN seen_at TEXT").run();
      }
    })().catch((err) => {
      schemaReady = undefined;
      throw err;
    });
  }
  await schemaReady;
}

async function sessionActor(request: Request, env: TesterEnv): Promise<Actor | null> {
  const token = readToken(request);
  if (!token || !env.DB) return null;
  const row = await env.DB.prepare(
    `SELECT person_id, COALESCE(seen_at, created_at) < datetime('now', '-1 day') AS stale
     FROM uji_sessions WHERE token = ?1 AND ${liveSession()}`,
  )
    .bind(token)
    .first<{ person_id: string; stale: number }>();
  if (!row) return null;
  // Use keeps the sign-in alive; one write a day is enough for a 30-day idle limit.
  if (row.stale) {
    await env.DB.prepare(`UPDATE uji_sessions SET seen_at = datetime('now') WHERE token = ?1`).bind(token).run();
  }
  if (row.person_id === "owner") return { owner: true, role: "admin" };
  return await env.DB.prepare(
    `SELECT id, name, contact, points, role, pass_hash, pass_salt FROM uji_people WHERE id = ?1`,
  )
    .bind(row.person_id)
    .first<Person>();
}

async function openSession(env: TesterEnv, person: string): Promise<string> {
  const token = noteId(32);
  await env.DB!.prepare(
    `INSERT INTO uji_sessions (token, person_id, created_at) VALUES (?1, ?2, datetime('now'))`,
  )
    .bind(token, person)
    .run();
  return token;
}

async function checkPassword(env: TesterEnv, person: Person, password: string): Promise<string> {
  if (!password) return "password";
  if (!person.pass_hash || !person.pass_salt) {
    const salt = crypto.getRandomValues(new Uint8Array(16));
    const hash = await hashPassword(password, salt);
    await env.DB!.prepare(`UPDATE uji_people SET pass_hash = ?2, pass_salt = ?3 WHERE id = ?1`)
      .bind(person.id, hash, hex(salt))
      .run();
    return "";
  }
  const hash = await hashPassword(password, hexToBytes(person.pass_salt));
  if (!sameHex(hash, person.pass_hash)) return "password";
  return "";
}

async function envSecretOk(given: string, expected: string | undefined): Promise<boolean> {
  const enc = new TextEncoder();
  const a = new Uint8Array(await crypto.subtle.digest("SHA-256", enc.encode(given)));
  const b = new Uint8Array(await crypto.subtle.digest("SHA-256", enc.encode(String(expected || ""))));
  let diff = a.length === b.length ? 0 : 1;
  const n = Math.min(a.length, b.length);
  for (let i = 0; i < n; i++) diff |= a[i]! ^ b[i]!;
  return diff === 0 && String(expected || "").length >= 8;
}

function ownerEmail(env: TesterEnv): string {
  return cleanContact(env.OWNER_EMAIL);
}

function siteOrigin(env: TesterEnv): string {
  const raw = String(env.SITE_ORIGIN || SITE).replace(/\/$/, "");
  return raw.startsWith("https://") ? raw : SITE;
}

async function deliverMail(env: TesterEnv, to: string, subject: string, text: string, html = ""): Promise<boolean> {
  const from = String(env.EMAIL_FROM || "").trim();
  if (!from || !to || !env.EMAIL) return false;
  try {
    let EmailMessage: (new (from: string, to: string, raw: string) => unknown) | undefined;
    try {
      ({ EmailMessage } = await import("cloudflare:email"));
    } catch {
      // Node tests have no Workers mail class; the fake binding records the letter.
      EmailMessage = undefined;
    }
    if (EmailMessage) {
      const raw = mailMime(from, to, subject, text, html);
      await env.EMAIL.send(new EmailMessage(from, to, raw));
    } else {
      await env.EMAIL.send({ from, to, subject, text, ...(html ? { html } : {}) });
    }
    return true;
  } catch (err) {
    logError("mail", err);
    return false;
  }
}

function base64Text(text: string): string {
  const bytes = new TextEncoder().encode(text);
  let bin = "";
  for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]!);
  return btoa(bin);
}

/** One MIME part. Base64 in 76-character lines, so long lines and any letter survive the trip. */
function mailPart(type: string, body: string): string[] {
  return [
    "Content-Type: " + type + "; charset=utf-8",
    "Content-Transfer-Encoding: base64",
    "",
    ...(base64Text(body).match(/.{1,76}/g) ?? []),
  ];
}

/** Plain text, or text plus HTML when `html` is given; the mail app picks one. */
export function mailMime(from: string, to: string, subject: string, text: string, html = ""): string {
  const boundary = "krida-" + crypto.randomUUID();
  const body = html
    ? [
      'Content-Type: multipart/alternative; boundary="' + boundary + '"',
      "",
      "--" + boundary,
      ...mailPart("text/plain", text),
      "--" + boundary,
      ...mailPart("text/html", html),
      "--" + boundary + "--",
      "",
    ]
    : mailPart("text/plain", text);
  return [
    "From: Krida <" + from + ">",
    "To: " + to,
    "Subject: =?UTF-8?B?" + base64Text(subject) + "?=",
    "Date: " + new Date().toUTCString(),
    "Message-ID: <" + crypto.randomUUID() + "@krida.ardeman.com>",
    "MIME-Version: 1.0",
    ...body,
  ].join("\r\n");
}

async function logMail(env: TesterEnv, subject: string, ok: boolean): Promise<void> {
  await env.DB!.prepare(
    `INSERT INTO uji_mail (id, subject, ok, created_at) VALUES (?1, ?2, ?3, datetime('now'))`,
  )
    .bind(noteId(8), subject.slice(0, 120), ok ? 1 : 0)
    .run();
}

/** Immediate owner mail for something that waits on the owner's confirmation. */
export async function tellOwner(env: TesterEnv, subject: string, row: DigestRow, path: string): Promise<void> {
  if (!env.DB || !ownerEmail(env)) return;
  await ensureSchema(env);
  const ok = await deliverLetter(env, ownerEmail(env), subject, {
    title: [subject, ""],
    lead: [],
    row,
    button: { label: "Tinjau", url: siteOrigin(env) + path },
    notes: [],
  });
  await logMail(env, subject, ok);
}

function sqlTime(ms: number): string {
  return new Date(ms).toISOString().slice(0, 19).replace("T", " ");
}

function wib(ms: number): string {
  return new Intl.DateTimeFormat("id-ID", {
    timeZone: "Asia/Jakarta", dateStyle: "medium", timeStyle: "short",
  }).format(ms);
}

async function listed<T>(db: D1Database, sql: string, bind: unknown[]): Promise<T[]> {
  try {
    const out = await db.prepare(sql).bind(...bind).all<T>();
    return out.results ?? [];
  } catch {
    return [];
  }
}

/** A digest row: what it is, a smaller second line, and a short value on the right. */
type DigestRow = { main: string; sub?: string; side?: string };
type DigestSection = { title: string; count: number; rows: DigestRow[] };
type Digest = { period: string; sections: DigestSection[]; waiting: { label: string; count: number }[] };

function restLine(section: DigestSection): string {
  const rest = section.rows.length - REPORT_LINES;
  return rest > 0 ? "dan " + rest + " lainnya" : "";
}

function digestText(digest: Digest): string {
  const lines = ["Laporan harian Krida", digest.period, ""];
  for (const section of digest.sections) {
    lines.push(section.title + " (" + section.count + ")");
    for (const row of section.rows.slice(0, REPORT_LINES)) {
      lines.push("- " + [row.main, row.sub, row.side].filter(Boolean).join(" · "));
    }
    if (restLine(section)) lines.push(restLine(section));
    lines.push("");
  }
  if (digest.waiting.length) {
    lines.push("Masih menunggu", ...digest.waiting.map((item) => "- " + item.label + ": " + item.count), "");
  }
  return lines.join("\n").trimEnd();
}

function escapeHtml(text: string): string {
  return text.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
}

/**
 * The look every Krida mail shares. Tables and inline styles, because mail apps drop most other
 * CSS. Colors and fonts match web/src/styles/global.css; an app that blocks web fonts shows Georgia.
 * The logo is the icon tile, not the wordmark: its own background stays readable when a mail app
 * darkens the page.
 * `body` is HTML; the rest is escaped here. `preview` is the line the inbox list shows.
 */
function mailPage(title: string, sub: string, preview: string, body: string): string {
  return `<!doctype html>
<html lang="id"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="color-scheme" content="light dark"><meta name="supported-color-schemes" content="light dark">
<title>${escapeHtml(title)}</title>
<link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Fraunces:opsz,wght,SOFT@9..144,600,100&amp;display=swap">
<style>
:root{color-scheme:light dark}
@media (prefers-color-scheme:dark){
.page{background:#120e0b!important;color:#f6eadc!important}
.card{background:#26201a!important}
.line{border-color:#3a3027!important}
.soft{color:#b7a593!important}
.accent{color:#e39a5c!important}
}
</style></head>
<body class="page" style="margin:0;background:#f7d7b5;color:#2b211a">
<div style="display:none;max-height:0;overflow:hidden">${escapeHtml(preview)}</div>
<table role="presentation" class="page" width="100%" cellpadding="0" cellspacing="0" style="background:#f7d7b5;color:#2b211a;font-family:ui-rounded,'SF Pro Rounded',system-ui,-apple-system,'Segoe UI',Roboto,Arial,sans-serif"><tr><td align="center" style="padding:24px 14px 12px">
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="max-width:520px;text-align:left"><tr><td>
<div style="padding:0 4px 14px"><img src="${SITE}/apple-touch-icon.png" width="52" height="52" alt="Krida" style="display:block;border:0;border-radius:13px;font-size:15px;font-weight:700"></div>
<div style="padding:0 4px;font-family:Fraunces,Georgia,serif;font-size:26px;line-height:32px;font-weight:600">${escapeHtml(title)}</div>
<div class="soft" style="padding:2px 4px 16px;font-size:13px;line-height:19px;color:#5a4537">${escapeHtml(sub)}</div>
${body}
</td></tr></table></td></tr></table></body></html>`;
}

function mailRow({ main, sub = "", side = "" }: DigestRow, first = false): string {
  const line = first ? "" : "border-top:1px solid #e6d3bd;";
  return `<tr><td class="line" style="padding:10px 0;${line}vertical-align:top;word-break:break-word">`
  + `<div style="font-size:15px;line-height:21px;font-weight:600">${escapeHtml(main)}</div>`
  + (sub ? `<div class="soft" style="font-size:13px;line-height:19px;color:#5a4537">${escapeHtml(sub)}</div>` : "")
  + `</td><td class="line" align="right" style="padding:10px 0 10px 12px;${line}vertical-align:top;font-size:15px;line-height:21px;font-weight:700;white-space:nowrap">${escapeHtml(side)}</td></tr>`;
}

function mailCard(title: string, count: string, rows: string, more = ""): string {
  return `<table role="presentation" class="card" width="100%" cellpadding="0" cellspacing="0" style="margin:0 0 12px;background:#fff7ec;border-radius:14px"><tr><td style="padding:14px 18px 6px">`
  + `<table role="presentation" width="100%" cellpadding="0" cellspacing="0">`
  + `<tr><td style="padding:0 0 10px;font-size:14px;line-height:20px;font-weight:700">${escapeHtml(title)}</td>`
  + `<td class="accent" align="right" style="padding:0 0 10px 12px;font-size:14px;line-height:20px;font-weight:700;color:#7a3d14">${count}</td></tr>`
  + rows + `</table>`
  + (more ? `<div class="soft" style="padding:4px 0 10px;font-size:13px;color:#5a4537">${more}</div>` : "")
  + `</td></tr></table>`;
}

function digestHtml(digest: Digest): string {
  const cards = digest.sections.map((section) => mailCard(
    section.title,
    String(section.count),
    section.rows.slice(0, REPORT_LINES).map((r) => mailRow(r)).join(""),
    restLine(section),
  )).join("");
  const waiting = digest.waiting.length
    ? mailCard("Masih menunggu", "", digest.waiting.map((item) => mailRow({ main: item.label, side: String(item.count) })).join(""))
    : "";
  const preview = digest.sections.map((section) => section.title + ": " + section.count).join(" · ");
  return mailPage("Laporan harian Krida", digest.period, preview, cards + waiting);
}

/** A short mail: Indonesian first, English under it. `code` or `button` is what the reader came for. */
type Letter = {
  title: [string, string];
  lead: [string, string][];
  row?: DigestRow;
  code?: string;
  button?: { label: string; url: string };
  notes: [string, string][];
};

function letterText(letter: Letter): string {
  const row = letter.row;
  return [
    letter.title.filter(Boolean).join("\n"),
    ...letter.lead.map((pair) => pair.join("\n")),
    row ? [row.main, row.sub, row.side].filter(Boolean).join(" · ") : "",
    letter.code ?? "",
    letter.button?.url ?? "",
    ...letter.notes.map((pair) => pair.join("\n")),
  ].filter(Boolean).join("\n\n");
}

function letterHtml(letter: Letter): string {
  const pair = ([id, en]: [string, string]) =>
    `<div style="padding:0 0 12px;font-size:15px;line-height:21px">${escapeHtml(id)}`
    + `<div class="soft" style="font-size:13px;line-height:19px;color:#5a4537">${escapeHtml(en)}</div></div>`;
  const row = letter.row
    ? `<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="margin:0 0 10px">${mailRow(letter.row, true)}</table>`
    : "";
  const code = letter.code
    ? `<div class="accent" style="padding:6px 0 18px;font-size:34px;line-height:42px;font-weight:800;letter-spacing:6px;color:#7a3d14">${escapeHtml(letter.code)}</div>`
    : "";
  const button = letter.button
    ? `<div style="padding:4px 0 18px"><a href="${escapeHtml(letter.button.url)}" style="display:inline-block;padding:12px 22px;border-radius:14px;background:#7a3d14;color:#ffffff;font-size:15px;line-height:21px;font-weight:700;text-decoration:none">${escapeHtml(letter.button.label)}</a></div>`
    : "";
  const body = `<table role="presentation" class="card" width="100%" cellpadding="0" cellspacing="0" style="background:#fff7ec;border-radius:14px"><tr><td style="padding:18px 18px 6px">`
    + letter.lead.map(pair).join("") + row + code + button + letter.notes.map(pair).join("")
    + `</td></tr></table>`;
  // The code stays out of the preview: it would show on a locked phone.
  const preview = letter.row ? [letter.row.main, letter.row.side].filter(Boolean).join(" · ") : letter.lead[0]?.[0] ?? "";
  return mailPage(letter.title[0], letter.title[1], preview, body);
}

function deliverLetter(env: TesterEnv, to: string, subject: string, letter: Letter): Promise<boolean> {
  return deliverMail(env, to, subject, letterText(letter), letterHtml(letter));
}

/**
 * Owner digest for (since, until]. Null when that window has nothing new.
 * The first run looks back one day, so an old ledger is not mailed in full.
 */
export async function ownerDailyReport(
  env: TesterEnv,
  now = Date.now(),
): Promise<{ subject: string; text: string; html: string; untilMs: number; untilText: string } | null> {
  const db = env.DB!;
  const untilMs = now;
  const untilText = sqlTime(untilMs);
  const mark = await db.prepare(`SELECT at_ms, at_text FROM uji_owner_report WHERE id = 1`)
    .first<{ at_ms: number; at_text: string }>();
  const sinceMs = mark ? Number(mark.at_ms) : untilMs - DAY;
  const sinceText = mark ? mark.at_text : sqlTime(sinceMs);

  const codes = await listed<{ name: string; contact: string; code: string }>(db,
    `SELECT p.name, p.contact, c.code FROM uji_promos c JOIN uji_people p ON p.id = c.person_id
     WHERE c.created_at > ?1 AND c.created_at <= ?2 ORDER BY c.created_at`,
    [sinceText, untilText]);
  const reports = await listed<{ name: string; contact: string; summary: string }>(db,
    `SELECT p.name, p.contact, r.summary FROM uji_reports r JOIN uji_people p ON p.id = r.person_id
     WHERE r.created_at > ?1 AND r.created_at <= ?2 ORDER BY r.created_at`,
    [sinceText, untilText]);
  const buys = await listed<{ product: string; state: string }>(db,
    `SELECT product, state FROM partner_orders WHERE purchased > ?1 AND purchased <= ?2 ORDER BY purchased`,
    [sinceMs, untilMs]);
  const refunds = await listed<{ product: string }>(db,
    `SELECT product FROM partner_orders WHERE state = 'reversed' AND reviewed > ?1 AND reviewed <= ?2`,
    [sinceMs, untilMs]);
  const ready = await listed<{ product: string; code: string }>(db,
    `SELECT o.product, c.code FROM partner_orders o
     JOIN partner_refs r ON r.buyer = o.buyer JOIN uji_promos c ON c.person_id = r.partner
     WHERE o.state = 'pending' AND o.purchased + ?1 > ?2 AND o.purchased + ?1 <= ?3
     ORDER BY o.purchased`,
    [HOLD_MS, sinceMs, untilMs]);
  const payouts = await listed<{ name: string; amount: number; method: string; last4: string }>(db,
    `SELECT u.name, p.amount, p.method, p.last4 FROM partner_payouts p
     JOIN uji_people u ON u.id = p.partner
     WHERE p.created > ?1 AND p.created <= ?2 AND p.status IN ('pending', 'processing')
     ORDER BY p.created`,
    [sinceMs, untilMs]);
  const merch = await listed<{ sku: string }>(db,
    `SELECT sku FROM merch_orders WHERE created > ?1 AND created <= ?2 AND status = 'pending' ORDER BY created`,
    [sinceMs, untilMs]);
  const store = await listed<{ n: number }>(db,
    `SELECT COUNT(*) AS n FROM store_orders WHERE purchased > ?1 AND purchased <= ?2`,
    [sinceMs, untilMs]);
  const storeNew = Number(store[0]?.n ?? 0);

  if (!codes.length && !reports.length && !buys.length && !refunds.length && !ready.length
    && !payouts.length && !merch.length && !storeNew) return null;

  const pendingReports = await listed<{ n: number }>(db,
    `SELECT COUNT(*) AS n FROM uji_reports WHERE status = 'pending'`, []);
  const waitingPay = await listed<{ n: number }>(db,
    `SELECT COUNT(*) AS n FROM partner_payouts WHERE status IN ('pending', 'processing')`, []);
  const waitingReady = await listed<{ n: number }>(db,
    `SELECT COUNT(*) AS n FROM partner_orders WHERE state = 'pending' AND purchased + ?1 <= ?2`,
    [HOLD_MS, untilMs]);
  const waitingMerch = await listed<{ n: number }>(db,
    `SELECT COUNT(*) AS n FROM merch_orders WHERE status = 'pending'`, []);

  const sections: DigestSection[] = [
    { title: "Kode ajakan baru", rows: codes.map((row) => ({ main: row.name, sub: row.contact, side: row.code })) },
    { title: "Laporan uji baru", rows: reports.map((row) => ({ main: row.summary, sub: row.name + " · " + row.contact })) },
    { title: "Pembelian partner baru", rows: buys.map((row) => ({ main: row.product, side: row.state === "reversed" ? "dikembalikan" : "" })) },
    { title: "Pengembalian partner", rows: refunds.map((row) => ({ main: row.product })) },
    { title: "Pesanan partner siap ditinjau", rows: ready.map((row) => ({ main: row.product, side: row.code })) },
    { title: "Penarikan komisi baru", rows: payouts.map((row) => ({
      main: row.name, sub: row.method + " · ****" + row.last4, side: "Rp" + row.amount.toLocaleString("id-ID"),
    })) },
    { title: "Pesanan merch baru", rows: merch.map((row) => ({ main: row.sku })) },
  ].map((section) => ({ ...section, count: section.rows.length })).filter((section) => section.count);
  if (storeNew) sections.push({ title: "Pesanan toko baru", count: storeNew, rows: [] });

  const waiting = [
    { label: "Laporan uji", count: Number(pendingReports[0]?.n ?? 0) },
    { label: "Pesanan partner", count: Number(waitingReady[0]?.n ?? 0) },
    { label: "Penarikan komisi", count: Number(waitingPay[0]?.n ?? 0) },
    { label: "Pesanan merch", count: Number(waitingMerch[0]?.n ?? 0) },
  ].filter((item) => item.count);

  const digest: Digest = { period: wib(sinceMs) + " – " + wib(untilMs) + " WIB", sections, waiting };
  return { subject: "Laporan harian Krida", text: digestText(digest), html: digestHtml(digest), untilMs, untilText };
}

async function rememberReport(db: D1Database, atMs: number, atText: string): Promise<void> {
  await db.prepare(
    `INSERT INTO uji_owner_report (id, at_ms, at_text) VALUES (1, ?1, ?2)
     ON CONFLICT(id) DO UPDATE SET at_ms = ?1, at_text = ?2`,
  ).bind(atMs, atText).run();
}

/** Sends the daily digest when something is new. A failed send keeps the old mark. */
export async function sendOwnerReport(env: TesterEnv, now = Date.now()): Promise<void> {
  if (!env.DB) return;
  await ensureSchema(env);
  const report = await ownerDailyReport(env, now);
  if (!report) {
    await rememberReport(env.DB, now, sqlTime(now));
    return;
  }
  if (!ownerEmail(env)) return;
  const ok = await deliverMail(env, ownerEmail(env), report.subject, report.text, report.html);
  await logMail(env, report.subject, ok);
  if (ok) await rememberReport(env.DB, report.untilMs, report.untilText);
}

function resetLetter(link: string): Letter {
  return {
    title: ["Ganti kata sandi", "Change your password"],
    lead: [
      ["Ada permintaan untuk mengganti kata sandi akun ini.", "Someone asked to change the password for this account."],
      ["Buka tautan ini dalam 30 menit.", "Open this link within 30 minutes."],
    ],
    button: { label: "Ganti kata sandi · Change password", url: link },
    notes: [[
      "Kalau bukan kamu, abaikan surat ini. Kata sandi tidak berubah.",
      "If this was not you, ignore this letter. The password stays as it is.",
    ]],
  };
}

type Fields = {
  name: string;
  contact: string;
  device: string;
  brand: string;
  model: string;
  summary: string;
  detail: string;
  password: string;
  confirm: unknown;
};

function shotFiles(form: FormData): File[] {
  const shots: File[] = [];
  for (const item of form.getAll("shot")) {
    if (item instanceof File && item.size > 0) shots.push(item);
  }
  return shots;
}

async function readFields(request: Request): Promise<{ error: string } | { fields: Fields; shots: File[] }> {
  const type = request.headers.get("content-type") || "";
  if (type.includes("multipart/form-data")) {
    const form = await request.formData();
    return {
      fields: {
        name: cleanName(form.get("name")),
        contact: cleanContact(form.get("contact")),
        device: String(form.get("device") || ""),
        brand: cleanText(form.get("phone_brand"), 40),
        model: cleanText(form.get("phone_model"), 60),
        summary: cleanText(form.get("summary"), 120),
        detail: cleanText(form.get("detail"), 2000),
        password: cleanPassword(form.get("password")),
        confirm: form.get("password_confirm"),
      },
      shots: shotFiles(form),
    };
  }
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  if (!body) return { error: "incomplete" };
  return {
    fields: {
      name: cleanName(body.name),
      contact: cleanContact(body.contact),
      device: String(body.device || ""),
      brand: cleanText(body.phone_brand, 40),
      model: cleanText(body.phone_model, 60),
      summary: cleanText(body.summary, 120),
      detail: cleanText(body.detail, 2000),
      password: cleanPassword(body.password),
      confirm: body.password_confirm,
    },
    shots: [],
  };
}

function sniffImage(bytes: Uint8Array): string {
  if (bytes.length >= 8 && bytes[0] === 0x89 && bytes[1] === 0x50 && bytes[2] === 0x4e && bytes[3] === 0x47) {
    return "image/png";
  }
  if (bytes.length >= 3 && bytes[0] === 0xff && bytes[1] === 0xd8) return "image/jpeg";
  if (bytes.length >= 12 && bytes[0] === 0x52 && bytes[1] === 0x49 && bytes[8] === 0x57 && bytes[9] === 0x45) {
    return "image/webp";
  }
  return "";
}

async function readShots(
  shots: File[],
): Promise<{ error: string } | { pictures: { bytes: Uint8Array; type: string }[] }> {
  if (shots.length > MAX_SHOTS) return { error: "shot_count" };
  const pictures: { bytes: Uint8Array; type: string }[] = [];
  let total = 0;
  for (const shot of shots) {
    if (shot.size > MAX_SHOT_BYTES) return { error: "shot_large" };
    const bytes = new Uint8Array(await shot.arrayBuffer());
    total += bytes.byteLength;
    if (total > MAX_SHOT_BYTES) return { error: "shot_large" };
    const type = sniffImage(bytes);
    if (!type) return { error: "shot_type" };
    pictures.push({ bytes, type });
  }
  return { pictures };
}

/** Tester routes. Returns null when the path is not one of them. */
export async function handleTesters(request: Request, env: TesterEnv, url: URL): Promise<Response | null> {
  const path = url.pathname;
  if (path !== "/v1/testers" && !path.startsWith("/v1/testers/")) return null;
  if (request.method === "OPTIONS") {
    // 204 must not carry a body (Workers throw CF 1101 otherwise; CORS preflight dies).
    return new Response(null, {
      status: 204,
      headers: {
        "access-control-allow-origin": "*",
        "access-control-allow-headers": "content-type, authorization, x-uji-stepup",
        "access-control-allow-methods": "GET, POST, OPTIONS",
      },
    });
  }
  if (!env.DB) return json({ error: "unavailable" }, 503);
  await ensureSchema(env);

  if (path === "/v1/testers/payout" && request.method === "POST") return payout(request, env);
  if (path === "/v1/testers/partner" && request.method === "POST") {
    const gate = await requireStepUp(request, env);
    if ("error" in gate) return gate.error;
    if (!gate.actor.owner) return json({ error: "owner_required" }, 403);
    const input = await request.json<Record<string, unknown>>().catch(() => null);
    if (!input || !await reviewPartner(env.DB, input)) return json({ error: "not_ready" }, 409);
    await writeAudit(env, gate.actor, "partner_" + input.action, input.store + ":" + input.order, String(input.net ?? ""));
    return json({ ok: true }, 200);
  }
  if (path === "/v1/testers/invite-stars" && request.method === "POST") return postInviteStars(request, env);
  if (path === "/v1/testers" && request.method === "GET") return getCredits(env);
  if (path === "/v1/testers/me" && request.method === "GET") return getMe(request, env);
  if (path === "/v1/testers/usage" && request.method === "GET") return getUsage(request, env);
  if (path === "/v1/testers/users" && request.method === "POST") return postUsers(request, env);
  if (path === "/v1/testers/login" && request.method === "POST") return postLogin(request, env);
  if (path === "/v1/testers/logout" && request.method === "POST") return postLogout(request, env);
  if (path === "/v1/testers/reports" && request.method === "POST") return postReport(request, env);
  if (path === "/v1/testers/password" && request.method === "POST") return postPassword(request, env);
  if (path === "/v1/testers/name" && request.method === "POST") return postName(request, env);
  if (path === "/v1/testers/password/forgot" && request.method === "POST") return postForgot(request, env);
  if (path === "/v1/testers/password/reset" && request.method === "POST") return postReset(request, env);
  if (path === "/v1/testers/promo" && request.method === "POST") return postPromo(request, env);
  if (path === "/v1/testers/link" && request.method === "POST") return postLink(request, env);
  if (path === "/v1/testers/email/send" && request.method === "POST") return postProveSend(request, env);
  if (path === "/v1/testers/email/verify" && request.method === "POST") return postProveVerify(request, env);
  if (path === "/v1/testers/social" && request.method === "POST") return postSocial(request, env);
  if (path === "/v1/testers/social/email" && request.method === "POST") return postSocialEmail(request, env);
  if (path === "/v1/testers/social/verify" && request.method === "POST") return postSocialVerify(request, env);
  if (path === "/v1/testers/unlink" && request.method === "POST") return postUnlink(request, env);
  if (path === "/v1/testers/redeem" && request.method === "POST") return postRedeem(request, env);
  if (path === "/v1/testers/review" && request.method === "POST") return postReview(request, env);
  if (path === "/v1/testers/people" && request.method === "POST") return postPeople(request, env);
  if (path === "/v1/testers/role" && request.method === "POST") return postRole(request, env);
  if (path === "/v1/testers/credit/hide" && request.method === "POST") return postCreditHide(request, env);
  if (path === "/v1/testers/merch" && request.method === "POST") return postMerchClose(request, env);
  if (path === "/v1/testers/admin/stepup" && request.method === "POST") return postAdminStepUp(request, env);
  if (path === "/v1/testers/shot" && request.method === "GET") return getShot(request, env, url);
  return json({ error: "not_found" }, 404);
}

async function getCredits(env: TesterEnv): Promise<Response> {
  const rows = await env.DB!.prepare(
    `SELECT c.name, f.person_id IS NOT NULL AS founding
     FROM uji_credits c LEFT JOIN uji_reports r ON r.id = c.report_id
     LEFT JOIN uji_founding f ON f.person_id = r.person_id
     ORDER BY c.created_at, c.name`,
  ).all<{ name: string; founding: number }>();
  const credits = rows.results || [];
  return json({
    names: credits.map(row => row.name),
    foundingNames: credits.filter(row => row.founding).map(row => row.name),
  }, 200);
}

async function getUsage(request: Request, env: TesterEnv): Promise<Response> {
  const actor = await sessionActor(request, env);
  if (!actor) return json({ error: "login" }, 401);
  if (!("owner" in actor)) return json({ error: "owner_required" }, 403);
  try {
    await ensureOrders(env.DB!);
    await ensurePlusTest(env.DB!);
    await backfillPlusTests(env as Parameters<typeof backfillPlusTests>[0], env.DB!);
    await backfillAppleOrders(env as Parameters<typeof backfillAppleOrders>[0], env.DB!);
    await backfillPlayOrders(env as Parameters<typeof backfillPlayOrders>[0], env.DB!);
  } catch (e) {
    logError("usage.backfill", e);
  }
  return json(await usageReport(env.DB!, async () => {
    const stats = env.STATS!;
    const answer = await stats.get(stats.idFromName("global")).fetch(new Request("https://internal/usage"));
    return answer.json<GameUsage>();
  }, Date.now(), env), 200);
}

/** The app holds its inbox open while in front. Slow or failing inboxes count as offline. */
async function presenceOf(env: TesterEnv, userId: string): Promise<Presence> {
  const offline = { online: false, playing: false };
  if (!env.INBOXES) return offline;
  try {
    const inbox = env.INBOXES.get(env.INBOXES.idFromName(userId));
    const answer = await inbox.fetch("https://internal/online", { signal: AbortSignal.timeout(2000) });
    return await answer.json<Presence>();
  } catch {
    return offline;
  }
}

/** The owner's list of registered players, one filtered page at a time. */
async function postUsers(request: Request, env: TesterEnv): Promise<Response> {
  const actor = await sessionActor(request, env);
  if (!actor) return json({ error: "login" }, 401);
  if (!("owner" in actor)) return json({ error: "owner_required" }, 403);
  const input = await request.json<Record<string, unknown>>().catch(() => null);
  if (!input || typeof input !== "object") return json({ error: "bad_request" }, 400);
  devicesReady ??= Promise.all([
    ensureDeviceColumns(env.DB!), env.DB!.batch(INSTALLS_SCHEMA.map((sql) => env.DB!.prepare(sql))),
  ]).then(() => undefined).catch((e) => {
    devicesReady = undefined;
    throw e;
  });
  await devicesReady;
  const page = await usersPage(env.DB!, input, Date.now(), (id) => presenceOf(env, id));
  return page ? json(page, 200) : json({ error: "bad_request" }, 400);
}

/** Every site account is a partner: its invite code is made the first time it is needed. */
async function inviteCode(env: TesterEnv, person: string): Promise<{ code: string; created: boolean }> {
  const db = env.DB!;
  const find = () => db.prepare(`SELECT code FROM uji_promos WHERE person_id = ?1`).bind(person).first<{ code: string }>();
  const existing = await find();
  if (existing) return { code: existing.code, created: false };
  const code = "KR-" + noteId(6);
  // Two pages can ask at once: person_id is unique, so one code gets in.
  await db.prepare(`INSERT OR IGNORE INTO uji_promos (code, person_id, created_at) VALUES (?1, ?2, datetime('now'))`)
    .bind(code, person).run();
  const saved = (await find())!.code;
  return { code: saved, created: saved === code };
}

/** What an account has of its own: reports, rewards, invite code. Admins are testers and partners too. */
async function ownView(env: TesterEnv, person: Person) {
  const db = env.DB!;
  const [reports, promo, rewards, linked, proven] = await Promise.all([
    db.prepare(
      `SELECT id, summary, status, created_at FROM uji_reports WHERE person_id = ?1 ORDER BY created_at DESC LIMIT 50`,
    ).bind(person.id).all(),
    inviteCode(env, person.id),
    rewardsView(db, person.id),
    linkedGame(db, person.id),
    db.prepare(`SELECT 1 AS ok FROM uji_verified WHERE person_id = ?1`).bind(person.id).first(),
  ]);
  // Stars that waited for a game account are paid the first time the page opens after linking.
  await payInviter(db, person.id).catch((e) => logError("testers.payInviter", e));
  const [balance, history, partner, inviteStars] = await Promise.all([
    payoutBalance(db, person.id), payoutHistory(db, person.id), partnerSummary(db, person.id),
    inviteStarsView(db, person.id).catch((e) => { logError("testers.inviteStars", e); return null; }),
  ]);
  return {
    ownReports: reports.results || [],
    points: person.points,
    code: promo.code,
    payout: { enabled: payoutEnabled(env), minimum: MIN_PAYOUT, balance, history },
    partner,
    inviteStars,
    redeemable: true,
    linked,
    proven: !!proven,
    rewards,
  };
}

async function getMe(request: Request, env: TesterEnv): Promise<Response> {
  const actor = await sessionActor(request, env);
  if (!actor) return json({ error: "login" }, 401);
  const founding = !("owner" in actor) && !!await env.DB!.prepare(
    `SELECT 1 FROM uji_founding WHERE person_id = ?1`,
  ).bind(actor.id).first();
  const db = env.DB!;
  // Reads run together: one after another, each would wait for the database in turn.
  if (isStaff(actor)) {
    const owner = "owner" in actor && actor.owner;
    const fields = `id, person_id, device, phone_brand, phone_model, summary, detail, status, created_at, image_type, image_count`;
    const [reports, mail, admins, promos, audit, counts, payouts, partnerOrders, merchOrders, links] = await Promise.all([
      // Two pages, waiting reports first, so each can stop early on its index.
      db.prepare(
        `SELECT r.id, r.device, r.phone_brand, r.phone_model, r.summary, r.detail, r.status, r.created_at, r.image_type, r.image_count,
                p.name, p.contact
         FROM (
           SELECT * FROM (SELECT ${fields} FROM uji_reports WHERE status = 'pending' ORDER BY created_at DESC LIMIT 80)
           UNION ALL
           SELECT * FROM (SELECT ${fields} FROM uji_reports WHERE +status != 'pending' ORDER BY created_at DESC LIMIT 80)
         ) r JOIN uji_people p ON p.id = r.person_id
         ORDER BY CASE r.status WHEN 'pending' THEN 0 ELSE 1 END, r.created_at DESC
         LIMIT 80`,
      ).all(),
      db.prepare(`SELECT subject, ok, created_at FROM uji_mail ORDER BY created_at DESC LIMIT 8`).all(),
      db.prepare(`SELECT name, contact FROM uji_people WHERE role = 'admin' ORDER BY name`).all(),
      staffPromos(db).catch((e) => { logError("testers.staffPromos", e); return []; }),
      db.prepare(
        `SELECT actor_label, action, target, detail, created_at
         FROM uji_admin_audit ORDER BY created_at DESC LIMIT 20`,
      ).all(),
      db.prepare(
        `SELECT COUNT(*) AS people, COALESCE(SUM(points), 0) AS points,
           (SELECT COUNT(*) FROM uji_reports WHERE status = 'pending') AS pending
         FROM uji_people`,
      ).first<{ people: number; pending: number; points: number }>(),
      owner ? payoutHistory(db) : undefined,
      owner ? reviewQueue(db) : undefined,
      // Shipping addresses: the owner only, never other admins.
      owner ? merchQueue(db).catch((e) => { logError("testers.merchQueue", e); return []; }) : undefined,
      // `users` belongs to accounts.ts and may not exist yet on a fresh database.
      staffLinks(db).catch(() => []),
    ]);
    return json({
      owner: true,
      founding,
      canPassword: !owner,
      hasPassword: owner || !!(actor as Person).pass_hash,
      name: owner ? "Pemilik" : (actor as Person).name,
      contact: owner ? ownerEmail(env) : (actor as Person).contact,
      people: counts?.people ?? 0,
      pending: counts?.pending ?? 0,
      points: counts?.points ?? 0,
      redeemable: false,
      linked: null,
      ...(owner ? {} : await ownView(env, actor as Person)),
      payable: false,
      reports: reports.results || [],
      promos,
      payouts,
      partnerOrders,
      merchOrders,
      mail: mail.results || [],
      admins: admins.results || [],
      links,
      audit: audit.results || [],
    }, 200);
  }
  const person = actor as Person;
  const { ownReports, ...own } = await ownView(env, person);
  return json({
    owner: false,
    canPassword: true,
    hasPassword: !!person.pass_hash,
    name: person.name,
    contact: person.contact,
    founding,
    ...own,
    payable: false,
    reports: ownReports,
  }, 200);
}

async function postLogin(request: Request, env: TesterEnv): Promise<Response> {
  if (await limited(env, clientIp(request), "login", 20, 10 * 60 * 1000)) return json({ error: "slow_down" }, 429);
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  if (!body) return json({ error: "password" }, 401);
  const contact = cleanContact(body.contact);
  if (contact && await limited(env, contact, "login-mail", 10, 15 * 60 * 1000)) return json({ error: "slow_down" }, 429);
  const password = String(body.password ?? "");
  if (ownerEmail(env) && contact === ownerEmail(env)) {
    if (!(await envSecretOk(password, env.OWNER_PASSWORD))) return json({ error: "password" }, 401);
    const token = await openSession(env, "owner");
    return json({ ok: true, owner: true, token }, 200);
  }
  const testerPassword = cleanPassword(password);
  const person = contact
    ? await env.DB!.prepare(`SELECT id, role, pass_hash, pass_salt FROM uji_people WHERE contact = ?1`)
        .bind(contact)
        .first<Person>()
    : null;
  if (!person || !person.pass_hash || !person.pass_salt || !testerPassword) return json({ error: "password" }, 401);
  const hash = await hashPassword(testerPassword, hexToBytes(person.pass_salt));
  if (!sameHex(hash, person.pass_hash)) return json({ error: "password" }, 401);
  const token = await openSession(env, person.id);
  return json({ ok: true, owner: person.role === "admin", token }, 200);
}

async function postLogout(request: Request, env: TesterEnv): Promise<Response> {
  const token = readToken(request);
  if (token) await env.DB!.prepare(`DELETE FROM uji_sessions WHERE token = ?1`).bind(token).run();
  const step = readStepUpToken(request);
  if (step) await env.DB!.prepare(`DELETE FROM uji_admin_stepups WHERE token = ?1`).bind(step).run();
  return json({ ok: true }, 200);
}

async function postReport(request: Request, env: TesterEnv): Promise<Response> {
  if (await limited(env, clientIp(request), "report", 20, 10 * 60 * 1000)) return json({ error: "slow_down" }, 429);
  const read = await readFields(request);
  if ("error" in read) return json({ error: read.error }, 400);
  const { fields, shots } = read;
  if (!fields.name || !fields.contact || !fields.summary || !fields.detail) return json({ error: "incomplete" }, 400);
  if (fields.device !== "android" && fields.device !== "iphone" && fields.device !== "other") {
    return json({ error: "device" }, 400);
  }
  if (ownerEmail(env) && fields.contact === ownerEmail(env)) return json({ error: "account" }, 403);
  const image = await readShots(shots);
  if ("error" in image) return json({ error: image.error }, 400);
  const pictures = image.pictures;
  const first = pictures[0];

  const logged = await sessionActor(request, env);
  let person = "";
  let token = "";
  if (logged && !("owner" in logged)) {
    if (logged.contact !== fields.contact) return json({ error: "account" }, 403);
    person = logged.id;
  } else if (logged && "owner" in logged) {
    return json({ error: "account" }, 403);
  } else {
    const existing = await env.DB!.prepare(
      `SELECT id, name, contact, points, role, pass_hash, pass_salt FROM uji_people WHERE contact = ?1`,
    )
      .bind(fields.contact)
      .first<Person>();
    if (!existing) {
      if (!passwordsMatch(fields.password, fields.confirm)) return json({ error: "password_match" }, 400);
      if (await limited(env, clientIp(request), "signup", SIGNUPS_PER_IP, HOUR)) return json({ error: "slow_down" }, 429);
      person = await personId(fields.contact);
      await env.DB!.prepare(
        `INSERT INTO uji_people (id, name, contact, points, role, created_at)
         VALUES (?1, ?2, ?3, 0, 'user', datetime('now'))`,
      )
        .bind(person, fields.name, fields.contact)
        .run();
      const created = await env.DB!.prepare(
        `SELECT id, name, contact, points, role, pass_hash, pass_salt FROM uji_people WHERE id = ?1`,
      )
        .bind(person)
        .first<Person>();
      await checkPassword(env, created!, fields.password);
    } else {
      // A legacy account without a password is claimed only through the reset mail,
      // never by whoever first types its email into a form.
      if (!existing.pass_hash) return json({ error: "reset_needed" }, 401);
      if (await checkPassword(env, existing, fields.password)) return json({ error: "password" }, 401);
      person = existing.id;
    }
    token = await openSession(env, person);
  }
  if (await limited(env, person, "report-person", 5, 10 * 60 * 1000)) return json({ error: "slow_down" }, 429);
  const waiting = await env.DB!.prepare(`SELECT COUNT(*) AS n FROM uji_reports WHERE person_id = ?1 AND status = 'pending'`)
    .bind(person)
    .first<{ n: number }>();
  if (Number(waiting?.n ?? 0) >= MAX_PENDING) return json({ error: "too_many_pending", token: token || undefined }, 429);
  // Pictures live in D1; a daily budget keeps a flood from filling the database.
  if (pictures.length && await limited(env, "all", "shots", SHOTS_PER_DAY, DAY)) {
    return json({ error: "shot_busy", token: token || undefined }, 429);
  }
  await renameIfChanged(env, person, fields.name);
  const id = noteId(8);
  await env.DB!.prepare(
    `INSERT INTO uji_reports (id, person_id, device, phone_brand, phone_model, summary, detail, image_type, image_count, status, created_at)
     VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, 'pending', datetime('now'))`,
  )
    .bind(id, person, fields.device, fields.brand, fields.model, fields.summary, fields.detail, first?.type ?? null, pictures.length)
    .run();
  if (first) {
    await env.DB!.prepare(`INSERT INTO uji_shots (report_id, mime, bytes) VALUES (?1, ?2, ?3)`)
      .bind(id, first.type, first.bytes)
      .run();
    if (pictures.length > 1) {
      await env.DB!.batch(pictures.slice(1).map((picture, index) =>
        env.DB!.prepare(`INSERT INTO uji_shot_extra (report_id, n, mime, bytes) VALUES (?1, ?2, ?3, ?4)`)
          .bind(id, index + 1, picture.type, picture.bytes),
      ));
    }
  }
  return json({ id, status: "pending", token: token || undefined }, 200);
}

async function postPromo(request: Request, env: TesterEnv): Promise<Response> {
  if (await limited(env, clientIp(request), "promo", 8, 10 * 60 * 1000)) return json({ error: "slow_down" }, 429);
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  if (!body) return json({ error: "incomplete" }, 400);
  const name = cleanName(body.name);
  const contact = cleanContact(body.contact);
  const password = cleanPassword(body.password);
  if (!name || !contact) return json({ error: "incomplete" }, 400);
  if (ownerEmail(env) && contact === ownerEmail(env)) return json({ error: "account" }, 403);

  const logged = await sessionActor(request, env);
  let person = "";
  let token = "";
  if (logged && !("owner" in logged)) {
    if (logged.contact !== contact) return json({ error: "account" }, 403);
    person = logged.id;
  } else if (logged && "owner" in logged) {
    return json({ error: "account" }, 403);
  } else {
    const existing = await env.DB!.prepare(
      `SELECT id, name, contact, points, role, pass_hash, pass_salt FROM uji_people WHERE contact = ?1`,
    )
      .bind(contact)
      .first<Person>();
    if (!existing) {
      if (!passwordsMatch(password, body.password_confirm)) return json({ error: "password_match" }, 400);
      if (await limited(env, clientIp(request), "signup", SIGNUPS_PER_IP, HOUR)) return json({ error: "slow_down" }, 429);
      person = await personId(contact);
      await env.DB!.prepare(
        `INSERT INTO uji_people (id, name, contact, points, role, created_at)
         VALUES (?1, ?2, ?3, 0, 'user', datetime('now'))`,
      )
        .bind(person, name, contact)
        .run();
      const created = await env.DB!.prepare(
        `SELECT id, name, contact, points, role, pass_hash, pass_salt FROM uji_people WHERE id = ?1`,
      )
        .bind(person)
        .first<Person>();
      await checkPassword(env, created!, password);
    } else {
      if (!existing.pass_hash) return json({ error: "reset_needed" }, 401);
      if (await checkPassword(env, existing, password)) return json({ error: "password" }, 401);
      person = existing.id;
    }
    token = await openSession(env, person);
  }
  await renameIfChanged(env, person, name);
  const { code, created } = await inviteCode(env, person);
  return json({ code, points_added: 0, token: token || undefined }, 200);
}

async function linkedGame(db: D1Database, person: string): Promise<{ name: string; provider: string } | null> {
  try {
    return await db.prepare(
      `SELECT u.name, u.provider FROM uji_links l JOIN users u ON u.id = l.user_id WHERE l.person_id = ?1`,
    ).bind(person).first<{ name: string; provider: string }>() ?? null;
  } catch {
    return null; // `users` belongs to accounts.ts and may not exist yet on a fresh database
  }
}

async function readGameUser(env: TesterEnv, token: unknown): Promise<GameUser | null> {
  // `sessions` and `users` belong to accounts.ts and may not exist yet on a fresh database.
  return gameUser(env.DB!, token).catch(() => null);
}

/** Opens a tester session when this game account is linked to a tester. */
async function linkedSession(env: TesterEnv, userId: string): Promise<Response | null> {
  const person = await env.DB!.prepare(
    `SELECT p.id, p.role, p.contact FROM uji_links l JOIN uji_people p ON p.id = l.person_id WHERE l.user_id = ?1`,
  ).bind(userId).first<{ id: string; role: string; contact: string }>();
  if (!person) return null;
  return json({ ok: true, linked: true, contact: person.contact, owner: person.role === "admin", token: await openSession(env, person.id) }, 200);
}

function gameBearer(request: Request): string {
  return (request.headers.get("authorization") || "").replace(/^Bearer /, "");
}

/** A game session (Google or Apple on the site) for a tester session, when the two are linked. */
async function postSocial(request: Request, env: TesterEnv): Promise<Response> {
  if (await limited(env, clientIp(request), "social", 120, 10 * 60 * 1000)) return json({ error: "slow_down" }, 429);
  const game = await readGameUser(env, gameBearer(request));
  if (!game) return json({ error: "login" }, 401);
  const session = await linkedSession(env, game.id);
  if (session) return session;
  // `played`: false warns that this is a new, empty game account, likely the wrong choice.
  const played = !!await env.DB!.prepare(`SELECT 1 FROM progress WHERE user_id = ?1`).bind(game.id).first();
  return json({ ok: true, linked: false, name: game.name, provider: game.provider, played }, 200);
}

/** First time on the tester pages with a game account: mails a code to the email given. */
async function postSocialEmail(request: Request, env: TesterEnv): Promise<Response> {
  const game = await readGameUser(env, gameBearer(request));
  if (!game) return json({ error: "login" }, 401);
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  const contact = cleanContact(body?.contact);
  if (!contact) return json({ error: "incomplete" }, 400);
  if (contact === ownerEmail(env)) return json({ error: "account" }, 403);
  // Google already verified this same address, so no second letter is needed.
  if (await googleEmailMatches(env.DB!, game.id, contact)) {
    return connectProvedEmail(request, env, game, contact, cleanName(body?.name));
  }
  if (
    await limited(env, clientIp(request), "social-ip", 12, 15 * 60 * 1000) ||
    await limited(env, game.id, "social-send", 4, 15 * 60 * 1000) ||
    // A code allows EMAIL_CODE_TRIES guesses, so this also caps guesses at one address.
    await limited(env, contact, "social-mail", 8, DAY)
  ) return json({ error: "slow_down" }, 429);
  const code = otpDigits();
  await env.DB!.prepare(
    `INSERT INTO uji_email_codes (user_id, contact, code_hash, tries, expires) VALUES (?1, ?2, ?3, 0, ?4)
     ON CONFLICT(user_id) DO UPDATE SET contact = ?2, code_hash = ?3, tries = 0, expires = ?4`,
  ).bind(game.id, contact, await sha256hex(game.id + ":" + code), Date.now() + OTP_MINUTES * 60_000).run();
  const ok = await deliverLetter(env, contact, "Krida: kode masuk", emailCodeLetter(code));
  await logMail(env, "Kode masuk", ok);
  // The same answer whether or not the email has an account.
  return ok ? json({ ok: true, sent: true }, 200) : json({ error: "mail" }, 503);
}

/** The mailed code proves the email: makes or finds its account, links it and signs in. */
async function postSocialVerify(request: Request, env: TesterEnv): Promise<Response> {
  if (await limited(env, clientIp(request), "social-check", 40, 15 * 60 * 1000)) return json({ error: "slow_down" }, 429);
  const game = await readGameUser(env, gameBearer(request));
  if (!game) return json({ error: "login" }, 401);
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  const name = cleanName(body?.name);
  const code = String(body?.code ?? "").replace(/\s+/g, "");
  if (!name) return json({ error: "incomplete" }, 400);
  if (!/^\d{6}$/.test(code)) return json({ error: "code" }, 400);
  const db = env.DB!;
  // Counting the guess and reading the code are one statement, so parallel guesses all count.
  const row = await db.prepare(
    `UPDATE uji_email_codes SET tries = tries + 1
     WHERE user_id = ?1 AND tries < ${EMAIL_CODE_TRIES} AND expires >= ?2 RETURNING contact, code_hash`,
  ).bind(game.id, Date.now()).first<{ contact: string; code_hash: string }>();
  if (!row || !sameHex(await sha256hex(game.id + ":" + code), row.code_hash)) return json({ error: "code" }, 401);
  const spent = await db.prepare(`DELETE FROM uji_email_codes WHERE user_id = ?1 AND code_hash = ?2 RETURNING user_id`)
    .bind(game.id, row.code_hash).first();
  if (!spent) return json({ error: "code" }, 401);
  return connectProvedEmail(request, env, game, row.contact, name);
}

/**
 * The email is proven (a code, or Google's verified address matching it). Makes or finds
 * the site account, links this game account, and signs in. An existing link to a different
 * game account is left alone.
 */
async function connectProvedEmail(
  request: Request, env: TesterEnv, game: GameUser, contact: string, name: string,
): Promise<Response> {
  const db = env.DB!;
  const before = await linkedSession(env, game.id);
  if (before) return before;

  const find = () => db.prepare(`SELECT id, pass_hash FROM uji_people WHERE contact = ?1`)
    .bind(contact).first<{ id: string; pass_hash: string | null }>();
  let person = await find();
  let passwordCleared = false;
  if (person) {
    // Never moves an existing link: it may be the player's own other account (Apple on the
    // iPhone, Google on Android). If a stranger made it, a password reset removes it.
    const other = await db.prepare(`SELECT 1 AS ok FROM uji_links WHERE person_id = ?1`).bind(person.id).first();
    if (other) return json({ error: "already_linked" }, 409);
    passwordCleared = (await claimEmail(env, person.id, contact)).first && !!person.pass_hash;
  } else {
    if (!name) return json({ error: "incomplete" }, 400);
    if (await limited(env, clientIp(request), "signup", SIGNUPS_PER_IP, HOUR)) return json({ error: "slow_down" }, 429);
    await db.prepare(
      `INSERT OR IGNORE INTO uji_people (id, name, contact, points, role, created_at)
       VALUES (?1, ?2, ?3, 0, 'user', datetime('now'))`,
    ).bind(await personId(contact), name, contact).run();
    person = (await find())!;
    await claimEmail(env, person.id, contact);
  }
  const result = await linkAccounts(db, person.id, game.id);
  if (!result.ok) return json({ error: result.error }, 409);
  const session = await linkedSession(env, game.id);
  return json({ ...(await session!.json<Record<string, unknown>>()), passwordCleared }, 200);
}

/**
 * Called once a letter proved who owns the email. Sign-up never checks the address, so the
 * first proof ends whatever someone else may have set up on it: password, sessions and
 * linked game account. Later proofs change nothing.
 */
async function claimEmail(
  env: TesterEnv, person: string, contact: string,
): Promise<{ first: boolean; unlinked: boolean }> {
  const db = env.DB!;
  if (await db.prepare(`SELECT 1 AS ok FROM uji_verified WHERE person_id = ?1`).bind(person).first()) {
    return { first: false, unlinked: false };
  }
  const link = await db.prepare(`SELECT user_id FROM uji_links WHERE person_id = ?1`)
    .bind(person).first<{ user_id: string }>();
  await db.batch([
    db.prepare(`DELETE FROM uji_links WHERE person_id = ?1`).bind(person),
    db.prepare(`UPDATE uji_people SET pass_hash = NULL, pass_salt = NULL WHERE id = ?1`).bind(person),
    db.prepare(`DELETE FROM uji_sessions WHERE person_id = ?1`).bind(person),
    db.prepare(`INSERT OR IGNORE INTO uji_verified (person_id, verified_at) VALUES (?1, ?2)`).bind(person, Date.now()),
  ]);
  if (link) await writeAudit(env, { key: person, label: contact, owner: false }, "email_claim", contact, link.user_id);
  return { first: true, unlinked: !!link };
}

/** Links the signed-in tester to a game account. */
async function postLink(request: Request, env: TesterEnv): Promise<Response> {
  const actor = await sessionActor(request, env);
  if (!actor || "owner" in actor) return json({ error: "login" }, 401);
  // 32^8 codes that live 10 minutes; a few tries per window keep guessing hopeless.
  if (await limited(env, actor.id, "link", 10, 10 * 60 * 1000)) return json({ error: "slow_down" }, 429);
  if (await limited(env, clientIp(request), "link_ip", 30, 10 * 60 * 1000)) return json({ error: "slow_down" }, 429);
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  // `game`: a game session from Google or Apple sign-in on the site. `code`: shown by the
  // game up to version 1.0.14.
  const game = body?.game === undefined ? null : await readGameUser(env, body.game);
  if (body?.game !== undefined && !game) return json({ error: "game_session" }, 401);
  const result = game
    ? await linkAccounts(env.DB!, actor.id, game.id)
    : await redeemLinkCode(env.DB!, actor.id, cleanLinkCode(body?.code));
  if (!result.ok) return json({ error: result.error }, result.error === "bad_code" ? 400 : 409);
  // The Google account just signed in as this same address, so the site email is verified.
  // The password and the link stay: this session already belongs to the account.
  const person = actor as Person;
  let proven = !!await env.DB!.prepare(`SELECT 1 AS ok FROM uji_verified WHERE person_id = ?1`).bind(person.id).first();
  if (!proven && game && await googleEmailMatches(env.DB!, game.id, person.contact)) {
    await env.DB!.prepare(`INSERT OR IGNORE INTO uji_verified (person_id, verified_at) VALUES (?1, ?2)`)
      .bind(person.id, Date.now()).run();
    proven = true;
    await writeAudit(env, { key: person.id, label: person.contact, owner: false }, "email_prove", person.contact, "google");
  }
  return json({ ok: true, proven, rewards: await rewardsView(env.DB!, actor.id) }, 200);
}

/**
 * Signed-in Settings: mail a code to the site email. Does not touch the game link; Google
 * or Apple emails can differ from the site contact.
 */
async function postProveSend(request: Request, env: TesterEnv): Promise<Response> {
  const actor = await sessionActor(request, env);
  if (!actor || "owner" in actor) return json({ error: "login" }, 401);
  const person = actor as Person;
  if (await env.DB!.prepare(`SELECT 1 AS ok FROM uji_verified WHERE person_id = ?1`).bind(person.id).first()) {
    return json({ ok: true, proven: true, sent: false }, 200);
  }
  if (
    await limited(env, clientIp(request), "prove-ip", 12, 15 * 60 * 1000) ||
    await limited(env, person.id, "prove-send", 4, 15 * 60 * 1000) ||
    await limited(env, person.contact, "prove-mail", 8, DAY)
  ) return json({ error: "slow_down" }, 429);
  const code = otpDigits();
  await env.DB!.prepare(
    `INSERT INTO uji_prove_codes (person_id, code_hash, tries, expires) VALUES (?1, ?2, 0, ?3)
     ON CONFLICT(person_id) DO UPDATE SET code_hash = ?2, tries = 0, expires = ?3`,
  ).bind(person.id, await sha256hex(person.id + ":" + code), Date.now() + OTP_MINUTES * 60_000).run();
  const ok = await deliverLetter(env, person.contact, "Krida: verifikasi email", proveCodeLetter(code));
  await logMail(env, "Verifikasi email", ok);
  return ok ? json({ ok: true, proven: false, sent: true }, 200) : json({ error: "mail" }, 503);
}

/** Signed-in Settings: prove the site email. Keeps password, sessions and game link. */
async function postProveVerify(request: Request, env: TesterEnv): Promise<Response> {
  const actor = await sessionActor(request, env);
  if (!actor || "owner" in actor) return json({ error: "login" }, 401);
  const person = actor as Person;
  if (await env.DB!.prepare(`SELECT 1 AS ok FROM uji_verified WHERE person_id = ?1`).bind(person.id).first()) {
    return json({ ok: true, proven: true }, 200);
  }
  if (await limited(env, clientIp(request), "prove-check", 40, 15 * 60 * 1000)) return json({ error: "slow_down" }, 429);
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  const code = String(body?.code ?? "").replace(/\s+/g, "");
  if (!/^\d{6}$/.test(code)) return json({ error: "code" }, 400);
  const db = env.DB!;
  const row = await db.prepare(
    `UPDATE uji_prove_codes SET tries = tries + 1
     WHERE person_id = ?1 AND tries < ${EMAIL_CODE_TRIES} AND expires >= ?2 RETURNING code_hash`,
  ).bind(person.id, Date.now()).first<{ code_hash: string }>();
  if (!row || !sameHex(await sha256hex(person.id + ":" + code), row.code_hash)) return json({ error: "code" }, 401);
  const spent = await db.prepare(
    `DELETE FROM uji_prove_codes WHERE person_id = ?1 AND code_hash = ?2 RETURNING person_id`,
  ).bind(person.id, row.code_hash).first();
  if (!spent) return json({ error: "code" }, 401);
  await db.prepare(
    `INSERT OR IGNORE INTO uji_verified (person_id, verified_at) VALUES (?1, ?2)`,
  ).bind(person.id, Date.now()).run();
  await writeAudit(env, { key: person.id, label: person.contact, owner: false }, "email_prove", person.contact, "");
  return json({ ok: true, proven: true }, 200);
}

/** Staff: removes a wrong tester link so the right game account can be linked. */
async function postUnlink(request: Request, env: TesterEnv): Promise<Response> {
  const gate = await requireStepUp(request, env);
  if ("error" in gate) return gate.error;
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  const contact = cleanContact(body?.contact);
  const linkedAt = Number(body?.linkedAt);
  if (!contact || !Number.isSafeInteger(linkedAt) || linkedAt <= 0) return json({ error: "incomplete" }, 400);
  // Admins never handle what is their own: the owner or another admin does.
  if (contact === gate.actor.label) return json({ error: "own" }, 403);
  const gone = await unlink(env.DB!, contact, linkedAt);
  if (!gone) return json({ error: "missing" }, 404);
  await writeAudit(env, gate.actor, "tester_unlink", contact, gone.userId + " · " + gone.game);
  return json({ ok: true }, 200);
}

/** Staff: stops or resumes invite stars for one code, when its friends look made up. */
async function postInviteStars(request: Request, env: TesterEnv): Promise<Response> {
  const gate = await requireStepUp(request, env);
  if ("error" in gate) return gate.error;
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  const code = partnerCode(body?.code);
  if (!code || typeof body?.stop !== "boolean") return json({ error: "incomplete" }, 400);
  const found = await stopInviteStars(env.DB!, code, body.stop);
  if (!found) return json({ error: "missing" }, 404);
  // Admins never handle what is their own: the owner or another admin does.
  if (found.contact === gate.actor.label) return json({ error: "own" }, 403);
  await found.run();
  await writeAudit(env, gate.actor, body.stop ? "invite_stars_stop" : "invite_stars_resume", found.contact, code);
  return json({ ok: true }, 200);
}

/** Spends report points on one reward for the linked game account. */
async function postRedeem(request: Request, env: TesterEnv): Promise<Response> {
  const actor = await sessionActor(request, env);
  if (!actor || "owner" in actor) return json({ error: "login" }, 401);
  if (await limited(env, actor.id, "redeem", 20, 10 * 60 * 1000)) return json({ error: "slow_down" }, 429);
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  const result = await redeem(env.DB!, actor.id, body?.reward);
  if (!result.ok) return json({ error: result.error }, result.error === "bad_reward" ? 400 : 409);
  return json({ ok: true, reward: result.reward, rewards: await rewardsView(env.DB!, actor.id) }, 200);
}

async function postPassword(request: Request, env: TesterEnv): Promise<Response> {
  if (await limited(env, clientIp(request), "password", 8, 10 * 60 * 1000)) return json({ error: "slow_down" }, 429);
  const actor = await sessionActor(request, env);
  if (!actor || "owner" in actor) return json({ error: "login" }, 401);
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  if (!body) return json({ error: "incomplete" }, 400);
  const next = cleanPassword(body.next);
  if (!passwordsMatch(next, body.confirm)) return json({ error: "password_match" }, 400);
  // An account made with Google or Apple has no password yet, so there is none to check.
  if (actor.pass_hash && await checkPassword(env, actor, String(body.current ?? ""))) return json({ error: "password" }, 401);
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const hash = await hashPassword(next, salt);
  await env.DB!.prepare(`UPDATE uji_people SET pass_hash = ?2, pass_salt = ?3 WHERE id = ?1`)
    .bind(actor.id, hash, hex(salt))
    .run();
  await env.DB!.prepare(`DELETE FROM uji_sessions WHERE person_id = ?1`).bind(actor.id).run();
  const token = await openSession(env, actor.id);
  return json({ ok: true, token }, 200);
}

/**
 * Sets a tester's name and, when it changes, logs old and new in the owner's audit list.
 * The public list keeps the name approved with each report, so a rename never edits it.
 */
async function renameIfChanged(env: TesterEnv, personId: string, name: string): Promise<void> {
  const row = await env.DB!.prepare(`SELECT name, contact FROM uji_people WHERE id = ?1`)
    .bind(personId)
    .first<{ name: string; contact: string }>();
  if (!row || row.name === name) return;
  await env.DB!.batch([
    env.DB!.prepare(`UPDATE uji_people SET name = ?2 WHERE id = ?1`).bind(personId, name),
    env.DB!.prepare(
      `INSERT INTO uji_admin_audit (id, actor_key, actor_label, action, target, detail, created_at)
       VALUES (?1, ?2, ?3, 'rename', ?4, ?5, datetime('now'))`,
    ).bind(noteId(10), personId, row.contact, name, row.name),
  ]);
}

// Renames the signed-in tester. The new name shows on the public list for approved reports.
async function postName(request: Request, env: TesterEnv): Promise<Response> {
  if (await limited(env, clientIp(request), "name", 10, 10 * 60 * 1000)) return json({ error: "slow_down" }, 429);
  const actor = await sessionActor(request, env);
  if (!actor || "owner" in actor) return json({ error: "login" }, 401);
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  const name = cleanName(body?.name);
  if (!name) return json({ error: "incomplete" }, 400);
  if (name !== actor.name && await limited(env, actor.id, "rename", RENAMES_PER_DAY, DAY)) {
    return json({ error: "rename_limit" }, 429);
  }
  await renameIfChanged(env, actor.id, name);
  return json({ ok: true, name }, 200);
}

async function postForgot(request: Request, env: TesterEnv): Promise<Response> {
  if (await limited(env, clientIp(request), "forgot", 5, 15 * 60 * 1000)) return json({ error: "slow_down" }, 429);
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  const contact = cleanContact(body?.contact);
  if (!contact) return json({ error: "incomplete" }, 400);
  if (contact === ownerEmail(env)) return json({ ok: true }, 200);
  const person = await env.DB!.prepare(`SELECT id FROM uji_people WHERE contact = ?1`)
    .bind(contact)
    .first<{ id: string }>();
  if (!person) return json({ ok: true }, 200);
  if (await limited(env, contact, "forgot-mail", 3, 15 * 60 * 1000)) return json({ ok: true }, 200);
  const token = noteId(32);
  const tokenHash = await sha256hex(token);
  await env.DB!.batch([
    env.DB!.prepare(
      `DELETE FROM uji_resets WHERE person_id = ?1 OR created_at < datetime('now', '-30 minutes')`,
    ).bind(person.id),
    env.DB!.prepare(
      `INSERT INTO uji_resets (token_hash, person_id, created_at) VALUES (?1, ?2, datetime('now'))`,
    ).bind(tokenHash, person.id),
  ]);
  const link = siteOrigin(env) + "/masuk/sandi/?t=" + token;
  const ok = await deliverLetter(env, contact, "Krida: ganti kata sandi", resetLetter(link));
  await logMail(env, "Reset kata sandi", ok);
  return json({ ok: true }, 200);
}

async function postReset(request: Request, env: TesterEnv): Promise<Response> {
  if (await limited(env, clientIp(request), "reset", 8, 10 * 60 * 1000)) return json({ error: "slow_down" }, 429);
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  if (!body) return json({ error: "incomplete" }, 400);
  const token = String(body.token || "");
  if (!/^[A-Z2-9]{32}$/.test(token)) return json({ error: "reset" }, 400);
  const next = cleanPassword(body.next);
  if (!passwordsMatch(next, body.confirm)) return json({ error: "password_match" }, 400);
  const row = await env.DB!.prepare(
    `SELECT person_id FROM uji_resets
     WHERE token_hash = ?1 AND created_at >= datetime('now', '-30 minutes')`,
  )
    .bind(await sha256hex(token))
    .first<{ person_id: string }>();
  if (!row) return json({ error: "reset" }, 400);
  const mail = await env.DB!.prepare(`SELECT contact FROM uji_people WHERE id = ?1`)
    .bind(row.person_id).first<{ contact: string }>();
  const claim = mail ? await claimEmail(env, row.person_id, mail.contact) : null;
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const hash = await hashPassword(next, salt);
  await env.DB!.batch([
    env.DB!.prepare(`UPDATE uji_people SET pass_hash = ?2, pass_salt = ?3 WHERE id = ?1`).bind(
      row.person_id,
      hash,
      hex(salt),
    ),
    env.DB!.prepare(`DELETE FROM uji_resets WHERE person_id = ?1`).bind(row.person_id),
    env.DB!.prepare(`DELETE FROM uji_sessions WHERE person_id = ?1`).bind(row.person_id),
  ]);
  const session = await openSession(env, row.person_id);
  return json({ ok: true, token: session, unlinked: !!claim?.unlinked }, 200);
}

async function staff(request: Request, env: TesterEnv): Promise<boolean> {
  if (bearerOk(request, env)) return true;
  return isStaff(await sessionActor(request, env));
}

async function postReview(request: Request, env: TesterEnv): Promise<Response> {
  const gate = await requireStepUp(request, env);
  if ("error" in gate) return gate.error;
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  if (!body) return json({ error: "incomplete" }, 400);
  const id = String(body.id || "");
  const status = String(body.status || "");
  if (!/^[A-Z2-9]{8}$/.test(id)) return json({ error: "id" }, 400);
  if (status !== "verified" && status !== "rejected") return json({ error: "status" }, 400);
  if (status === "rejected" && body.all === true) return rejectAllFrom(env, gate.actor, id);
  const report = await env.DB!.prepare(
    `SELECT r.id, r.person_id, r.status, p.name
     FROM uji_reports r JOIN uji_people p ON p.id = r.person_id
     WHERE r.id = ?1`,
  )
    .bind(id)
    .first<{ id: string; person_id: string; status: string; name: string }>();
  if (!report) return json({ error: "missing" }, 404);
  if (report.status !== "pending") return json({ error: "already" }, 409);
  if (report.person_id === gate.actor.id) return json({ error: "own" }, 403);
  // The name goes on the public list, so it must be the one the reviewer saw.
  if (status === "verified" && typeof body.name === "string" && body.name !== report.name) {
    return json({ error: "renamed", name: report.name }, 409);
  }
  if (status === "rejected") {
    await env.DB!.prepare(`UPDATE uji_reports SET status = 'rejected' WHERE id = ?1 AND status = 'pending'`)
      .bind(id)
      .run();
    await writeAudit(env, gate.actor, "report_reject", id, report.name);
    return json({ id, status: "rejected" }, 200);
  }
  await env.DB!.batch([
    env.DB!.prepare(`UPDATE uji_reports SET status = 'verified' WHERE id = ?1 AND status = 'pending'`).bind(id),
    env.DB!.prepare(`UPDATE uji_people SET points = points + ?2 WHERE id = ?1`).bind(report.person_id, REPORT_POINTS),
    env.DB!.prepare(
      `INSERT INTO uji_credits (name, report_id, created_at) VALUES (?1, ?2, datetime('now'))
       ON CONFLICT(name) DO NOTHING`,
    ).bind(report.name, id),
  ]);
  await writeAudit(env, gate.actor, "report_pass", id, report.name);
  return json({ id, status: "verified", points: REPORT_POINTS, credit: report.name }, 200);
}

/** Rejects every pending report from the person who sent report `id` (spam floods). */
async function rejectAllFrom(env: TesterEnv, actor: StepActor, id: string): Promise<Response> {
  const owner = await env.DB!.prepare(
    `SELECT r.person_id, p.name, p.contact FROM uji_reports r JOIN uji_people p ON p.id = r.person_id WHERE r.id = ?1`,
  )
    .bind(id)
    .first<{ person_id: string; name: string; contact: string }>();
  if (!owner) return json({ error: "missing" }, 404);
  if (owner.person_id === actor.id) return json({ error: "own" }, 403);
  const done = await env.DB!.prepare(
    `UPDATE uji_reports SET status = 'rejected' WHERE person_id = ?1 AND status = 'pending'`,
  )
    .bind(owner.person_id)
    .run();
  const count = Number(done.meta?.changes ?? 0);
  await writeAudit(env, actor, "report_reject_all", owner.contact, owner.name + " · " + count);
  return json({ status: "rejected", count }, 200);
}

/** Owner marks a merch order shipped, or cancels it (points go back). */
async function postMerchClose(request: Request, env: TesterEnv): Promise<Response> {
  const gate = await requireStepUp(request, env);
  if ("error" in gate) return gate.error;
  if (!gate.actor.owner) return json({ error: "owner_only" }, 403);
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  const id = String(body?.id ?? "");
  const status = body?.status === "shipped" || body?.status === "cancelled" ? body.status : "";
  if (!/^[a-f0-9-]{36}$/.test(id) || !status) return json({ error: "incomplete" }, 400);
  if (!(await closeOrder(env.DB!, id, status))) return json({ error: "already" }, 409);
  await writeAudit(env, gate.actor, "merch_" + status, id);
  return json({ ok: true }, 200);
}

/** Takes one name off the public list without touching points or reports. */
async function postCreditHide(request: Request, env: TesterEnv): Promise<Response> {
  const gate = await requireStepUp(request, env);
  if ("error" in gate) return gate.error;
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  const name = String(body?.name ?? "");
  if (!name) return json({ error: "incomplete" }, 400);
  const done = await env.DB!.prepare(`DELETE FROM uji_credits WHERE name = ?1`).bind(name).run();
  if (!Number(done.meta?.changes ?? 0)) return json({ error: "missing" }, 404);
  await writeAudit(env, gate.actor, "credit_hide", name);
  return json({ ok: true }, 200);
}

/**
 * Owner only: the site's accounts, newest first, to pick admins from. A POST because the search
 * text can be an email, which must not end up in a URL.
 */
async function postPeople(request: Request, env: TesterEnv): Promise<Response> {
  const actor = await sessionActor(request, env);
  if (!actor) return json({ error: "login" }, 401);
  if (!("owner" in actor)) return json({ error: "owner_required" }, 403);
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  const search = String(body?.search ?? "").trim().slice(0, 80).replace(/[\\%_]/g, "\\$&");
  const offset = Number.isSafeInteger(body?.offset) && (body!.offset as number) > 0 ? body!.offset as number : 0;
  const kinds: Record<string, string> = {
    admin: "AND p.role = 'admin'",
    partner: "AND p.role != 'admin'",
  };
  const rows = await env.DB!.prepare(
    `SELECT p.name, p.contact, p.role = 'admin' AS admin, v.person_id IS NOT NULL AS proven, p.created_at AS created
     FROM uji_people p
     LEFT JOIN uji_verified v ON v.person_id = p.id
     WHERE p.contact != ?1 AND (p.name LIKE ?2 ESCAPE '\\' OR p.contact LIKE ?2 ESCAPE '\\')
       ${Object.hasOwn(kinds, String(body?.kind)) ? kinds[String(body!.kind)] : ""}
     ORDER BY p.created_at DESC, p.id LIMIT ?3 OFFSET ?4`,
  ).bind(ownerEmail(env) || "", `%${search}%`, PEOPLE_PAGE + 1, offset)
    .all<{ name: string; contact: string; admin: number; proven: number; created: string }>();
  const found = rows.results || [];
  return json({
    people: found.slice(0, PEOPLE_PAGE).map((row) => ({ ...row, admin: !!row.admin, proven: !!row.proven })),
    more: found.length > PEOPLE_PAGE,
  }, 200);
}

async function postRole(request: Request, env: TesterEnv): Promise<Response> {
  const gate = await requireStepUp(request, env);
  if ("error" in gate) return gate.error;
  // Admins review; only the owner (or ADMIN_TOKEN) chooses who is one.
  if (!gate.actor.owner && gate.actor.key !== "token") return json({ error: "owner_required" }, 403);
  if (await limited(env, clientIp(request), "role", 12, 10 * 60 * 1000)) return json({ error: "slow_down" }, 429);
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  if (!body) return json({ error: "incomplete" }, 400);
  const contact = cleanContact(body.contact);
  const role = body.role === "admin" || body.role === "user" ? body.role : "";
  if (!contact || !role) return json({ error: "incomplete" }, 400);
  if (contact === ownerEmail(env)) return json({ error: "account" }, 403);
  const person = await env.DB!.prepare(
    `SELECT p.id, v.person_id IS NOT NULL AS proven
     FROM uji_people p LEFT JOIN uji_verified v ON v.person_id = p.id WHERE p.contact = ?1`,
  ).bind(contact).first<{ id: string; proven: number }>();
  if (!person) return json({ error: "missing" }, 404);
  // Admins see other people's emails, so whoever holds this account must have shown they own
  // the address: sign-up alone does not check it.
  if (role === "admin" && !person.proven) return json({ error: "unproven" }, 409);
  await env.DB!.prepare(`UPDATE uji_people SET role = ?2 WHERE id = ?1`).bind(person.id, role).run();
  await writeAudit(env, gate.actor, role === "admin" ? "role_grant" : "role_revoke", contact, role);
  return json({ ok: true, contact, role }, 200);
}

async function getShot(request: Request, env: TesterEnv, url: URL): Promise<Response> {
  if (!(await staff(request, env))) return json({ error: "unauthorized" }, 401);
  const id = String(url.searchParams.get("id") || "");
  if (!/^[A-Z2-9]{8}$/.test(id)) return json({ error: "id" }, 400);
  const rawN = url.searchParams.get("n");
  const n = rawN == null || rawN === "" ? 0 : Number(rawN);
  if (!Number.isInteger(n) || n < 0 || n >= MAX_SHOTS) return json({ error: "shot" }, 400);
  const shot = n === 0
    ? await env.DB!.prepare(`SELECT mime, bytes FROM uji_shots WHERE report_id = ?1`)
      .bind(id)
      .first<{ mime: string; bytes: ArrayBuffer | number[] }>()
    : await env.DB!.prepare(`SELECT mime, bytes FROM uji_shot_extra WHERE report_id = ?1 AND n = ?2`)
      .bind(id, n)
      .first<{ mime: string; bytes: ArrayBuffer | number[] }>();
  if (!shot) return json({ error: "missing" }, 404);
  // D1 can hand a BLOB back as an array of numbers; a Response would send that as
  // the text "137,80,…" instead of the picture's bytes.
  const body = shot.bytes instanceof ArrayBuffer ? shot.bytes : new Uint8Array(shot.bytes);
  return new Response(body, {
    headers: {
      "content-type": shot.mime,
      "cache-control": "private, max-age=3600",
      "access-control-allow-origin": "*",
    },
  });
}

// A dedicated Worker secret, independent of sign-in and email confirmation.
function payoutEnabled(env: TesterEnv) {
  return /^[a-f0-9]{64}$/i.test(env.PARTNER_PAYOUT_KEY ?? "");
}

async function payoutCipher(secret: string, context: string, value: string, decrypt = false) {
  const key = await crypto.subtle.importKey("raw", hexToBytes(secret) as BufferSource, "AES-GCM", false, ["encrypt", "decrypt"]);
  const iv = decrypt ? hexToBytes(value.slice(0, 24)) : crypto.getRandomValues(new Uint8Array(12));
  const params = { name: "AES-GCM", iv: iv as BufferSource, additionalData: new TextEncoder().encode(context) };
  if (decrypt) {
    const bytes = Uint8Array.from(atob(value.slice(24)), c => c.charCodeAt(0));
    return new TextDecoder().decode(await crypto.subtle.decrypt(params, key, bytes));
  }
  const bytes = new Uint8Array(await crypto.subtle.encrypt(params, key, new TextEncoder().encode(value)));
  let binary = "";
  for (let i = 0; i < bytes.length; i += 8192) binary += String.fromCharCode(...bytes.subarray(i, i + 8192));
  return hex(iv) + btoa(binary);
}

async function payout(request: Request, env: TesterEnv): Promise<Response> {
  const db = env.DB!;
  const actor = await sessionActor(request, env);
  if (!actor) return json({ error: "login" }, 401);
  if (Number(request.headers.get("content-length")) > 1_010_000) return json({ error: "proof" }, 413);
  const input = await request.json<Record<string, unknown>>().catch(() => null);
  const invalid = () => json({ error: "invalid" }, 400);
  const conflict = () => json({ error: "conflict" }, 409);
  const ok = () => json({ ok: true }, 200);
  if (!input || typeof input.id !== "string" || !/^[a-f0-9-]{36}$/i.test(input.id)) return invalid();
  const { id, action } = input;
  const owner = "owner" in actor;
  if (action === "cancel" && !owner) return await cancelPayout(db, actor.id, id) ? ok() : conflict();
  if (!payoutEnabled(env)) return json({ error: "disabled" }, 503);
  const secret = env.PARTNER_PAYOUT_KEY!;
  if (action === "request" && !("owner" in actor)) {
    if (await limited(env, actor.id, "payout", 8, 600000)) return json({ error: "slow_down" }, 429);
    const v = {
      id, amount: input.amount as number, method: input.method as string, provider: input.provider as string,
      holder: input.holder as string, number: input.number as string,
    };
    if (!validWithdrawal(v) || input.adult !== true) return invalid();
    if (!actor.pass_hash || !actor.pass_salt || await checkPassword(env, actor, cleanPassword(input.password))) {
      return json({ error: "password" }, 403);
    }
    const destination = await payoutCipher(secret, "destination:" + id, JSON.stringify({ holder: v.holder, number: v.number }));
    if (!await requestPayout(db, actor.id, v, destination)) return conflict();
    try {
      await tellOwner(env, "Penarikan komisi: Rp" + v.amount.toLocaleString("id-ID"),
        { main: actor.name, sub: v.method + " · ****" + v.number.slice(-4), side: "Rp" + v.amount.toLocaleString("id-ID") },
        "/ajak/");
    } catch (e) {
      logError("payout.mail", e);
    }
    return ok();
  }
  if (action === "proof" && !owner) {
    const row = await db.prepare("SELECT proof FROM partner_payouts WHERE id=? AND partner=? AND status='paid'")
      .bind(id, actor.id).first<{ proof: string }>();
    if (!row?.proof) return json({ error: "missing" }, 404);
    return json({ proof: await payoutCipher(secret, "proof:" + id, row.proof, true) }, 200);
  }
  if (!owner) return json({ error: "owner_required" }, 403);
  const gate = await requireStepUp(request, env);
  if ("error" in gate) return gate.error;
  if (!gate.actor.owner) return json({ error: "owner_required" }, 403);
  const audit = () => writeAudit(env, gate.actor, "payout_" + action, id);
  if (action === "proof") {
    const row = await db.prepare("SELECT proof FROM partner_payouts WHERE id=? AND status='paid'").bind(id).first<{ proof: string }>();
    if (!row?.proof) return json({ error: "missing" }, 404);
    await audit();
    return json({ proof: await payoutCipher(secret, "proof:" + id, row.proof, true) }, 200);
  }
  if (action === "start" || action === "details") {
    const row = await db.prepare(`SELECT p.partner,p.destination,p.status,u.contact FROM partner_payouts p
      JOIN uji_people u ON u.id=p.partner WHERE p.id=?`).bind(id)
      .first<{ partner: string; destination: string; status: string; contact: string }>();
    if (!row?.destination) return conflict();
    if (action === "start" && (input.verified !== true || !await startPayout(db, id, row.partner))) return conflict();
    if (action === "details" && row.status !== "processing") return conflict();
    await audit();
    const destination = JSON.parse(await payoutCipher(secret, "destination:" + id, row.destination, true));
    return json({ ...destination, contact: row.contact }, 200);
  }
  if (action !== "paid" && action !== "reject") return invalid();
  const text = action === "paid" ? input.reference : input.reason;
  if (typeof text !== "string" || input.confirmed !== true) return invalid();
  let proof: string | undefined;
  if (action === "paid" && input.proof) {
    if (typeof input.proof !== "string" || input.proof.length > 1_000_040) return invalid();
    const [prefix, data] = input.proof.split(",");
    if (!data || !/^data:image\/(png|jpeg|webp);base64$/.test(prefix)) return invalid();
    let bytes: Uint8Array;
    try { bytes = Uint8Array.from(atob(data), c => c.charCodeAt(0)); } catch { return invalid(); }
    if (bytes.length > 750000 || prefix !== "data:" + sniffImage(bytes) + ";base64") return invalid();
    proof = await payoutCipher(secret, "proof:" + id, input.proof);
  }
  if (!await closePayout(db, id, action, text.trim(), proof)) return conflict();
  await audit();
  return ok();
}
