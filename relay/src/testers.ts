/**
 * Tester notes from the marketing site (`/uji/`, `/en/test/`).
 * A note stores a name, email, device and the text. The name is public only after
 * a review sets `listed`. There are no points and no invite-code payouts.
 */

export interface TesterEnv {
  DB?: D1Database;
  /** Bearer token for POST /v1/testers/review. Unset means notes can be stored but not listed. */
  TESTER_REVIEW_TOKEN?: string;
}

export interface TesterReport {
  name: string;
  contact: string;
  device: "android" | "iphone" | "other";
  summary: string;
  detail: string;
}

const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
const DAY_MS = 24 * 60 * 60 * 1000;
const DAILY_CAP = 8;

let schemaReady: Promise<void> | undefined;

export function cleanReport(raw: unknown): { error: string } | TesterReport {
  if (!raw || typeof raw !== "object") return { error: "bad_detail" };
  const body = raw as Record<string, unknown>;
  const name = clip(body.name, 40);
  if (!name) return { error: "bad_name" };
  const contact = clip(body.contact, 80).toLowerCase();
  if (!EMAIL.test(contact)) return { error: "bad_email" };
  const device = body.device;
  if (device !== "android" && device !== "iphone" && device !== "other") return { error: "bad_device" };
  const summary = clip(body.summary, 120);
  if (!summary) return { error: "bad_summary" };
  const detail = clip(body.detail, 2000);
  if (!detail) return { error: "bad_detail" };
  return { name, contact, device, summary, detail };
}

export function noteId(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(6));
  return [...bytes].map((b) => ALPHABET[b % ALPHABET.length]).join("");
}

export async function handleTesters(request: Request, env: TesterEnv, url: URL): Promise<Response | null> {
  const path = url.pathname;
  if (path !== "/v1/testers" && path !== "/v1/testers/reports" && path !== "/v1/testers/review") return null;
  if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: cors() });
  const db = env.DB;
  if (!db) return fail(503, "database");
  try {
    schemaReady ??= ensureSchema(db);
    await schemaReady;
  } catch (e) {
    schemaReady = undefined;
    throw e;
  }
  if (path === "/v1/testers" && request.method === "GET") return listNames(db);
  if (path === "/v1/testers/reports" && request.method === "POST") return postReport(request, db);
  if (path === "/v1/testers/review" && request.method === "POST") return review(request, env, db);
  return fail(405, "method");
}

async function listNames(db: D1Database): Promise<Response> {
  const rows = await db
    .prepare("SELECT name FROM tester_reports WHERE listed = 1 ORDER BY created_at")
    .all<{ name: string }>();
  const names: string[] = [];
  for (const row of rows.results ?? []) {
    if (!names.includes(row.name)) names.push(row.name);
  }
  return json({ names }, 200, { "Cache-Control": "public, max-age=30" });
}

async function postReport(request: Request, db: D1Database): Promise<Response> {
  let raw: unknown;
  try {
    raw = await request.json();
  } catch {
    return fail(400, "bad_detail");
  }
  const cleaned = cleanReport(raw);
  if ("error" in cleaned) return fail(400, cleaned.error);
  const since = new Date(Date.now() - DAY_MS).toISOString();
  const recent = await db
    .prepare("SELECT COUNT(*) AS n FROM tester_reports WHERE contact = ? AND created_at > ?")
    .bind(cleaned.contact, since)
    .first<{ n: number }>();
  if ((recent?.n ?? 0) >= DAILY_CAP) return fail(429, "rate");
  const id = noteId();
  await db
    .prepare(
      `INSERT INTO tester_reports (id, name, contact, device, summary, detail, listed, created_at)
       VALUES (?, ?, ?, ?, ?, ?, 0, ?)`,
    )
    .bind(id, cleaned.name, cleaned.contact, cleaned.device, cleaned.summary, cleaned.detail, new Date().toISOString())
    .run();
  return json({ id }, 201);
}

async function review(request: Request, env: TesterEnv, db: D1Database): Promise<Response> {
  const token = env.TESTER_REVIEW_TOKEN ?? "";
  const header = request.headers.get("authorization") ?? "";
  if (token.length < 16 || header !== `Bearer ${token}`) return fail(401, "unauthorized");
  let raw: unknown;
  try {
    raw = await request.json();
  } catch {
    return fail(400, "bad_id");
  }
  const body = raw && typeof raw === "object" ? (raw as Record<string, unknown>) : {};
  const id = typeof body.id === "string" ? body.id : "";
  if (!/^[A-Z2-9]{6}$/.test(id)) return fail(400, "bad_id");
  const listed = body.listed === true ? 1 : 0;
  const result = await db.prepare("UPDATE tester_reports SET listed = ? WHERE id = ?").bind(listed, id).run();
  if ((result.meta.changes ?? 0) < 1) return fail(404, "not_found");
  return json({ id, listed: listed === 1 }, 200);
}

async function ensureSchema(db: D1Database): Promise<void> {
  await db.batch([
    db.prepare(
      `CREATE TABLE IF NOT EXISTS tester_reports (
        id TEXT PRIMARY KEY,
        name TEXT NOT NULL,
        contact TEXT NOT NULL,
        device TEXT NOT NULL,
        summary TEXT NOT NULL,
        detail TEXT NOT NULL,
        listed INTEGER NOT NULL DEFAULT 0,
        created_at TEXT NOT NULL
      )`,
    ),
    db.prepare("CREATE INDEX IF NOT EXISTS tester_reports_contact ON tester_reports (contact, created_at)"),
  ]);
}

function clip(value: unknown, max: number): string {
  if (typeof value !== "string") return "";
  return [...value.replace(/[\u0000-\u001f\u007f]/g, "").trim()].slice(0, max).join("");
}

function cors(): Record<string, string> {
  return {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Headers": "content-type, authorization",
    "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  };
}

function json(value: unknown, status: number, extra?: Record<string, string>): Response {
  return new Response(JSON.stringify(value), {
    status,
    headers: { "Content-Type": "application/json", "Cache-Control": "no-store", ...cors(), ...extra },
  });
}

function fail(status: number, error: string): Response {
  return json({ error }, status);
}
