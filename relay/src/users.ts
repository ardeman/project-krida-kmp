/**
 * Registered players for the owner: `POST /v1/testers/users` (docs/protocol.md), and the
 * phone each signed-in session reports. The search text travels in the body, so names never
 * end up in a URL.
 */
import { defaultMix, resolvedAvatar } from "./avatar";
import type { Presence } from "./inbox";
import { APPLE_MODELS } from "./apple-models";

const DAY_MS = 24 * 60 * 60 * 1000;
/** Players in one answer. */
export const USERS_PAGE = 50;
/** Matches are counted up to here; beyond it the page says "1,000+". */
export const USERS_COUNT_MAX = 1000;

export interface Device {
  platform: "android" | "ios";
  model: string;
  os: string;
  app: string;
}

/** An emulator's build name, such as "Google sdk_gphone64_arm64", says nothing to a reader. */
function readableModel(model: string): string {
  return /\bsdk_g?(phone|tablet)|\bAndroid SDK built for\b/i.test(model) ? "Android Emulator" : model;
}

/** Reads `X-Krida-Device: platform;model;os;app`; null when it is missing or malformed. */
export function parseDevice(header: string | null): Device | null {
  if (!header || header.length > 200) return null;
  const parts = header.split(";").map((part) => part.replace(/[^\x20-\x7e]/g, "").trim());
  if (parts.length !== 4) return null;
  const [platform, model, os, app] = parts;
  if (platform !== "android" && platform !== "ios") return null;
  if (!model || !/^[0-9][0-9A-Za-z.]{0,15}$/.test(os) || !/^[0-9][0-9A-Za-z.-]{0,23}$/.test(app)) return null;
  const name = platform === "ios" ? APPLE_MODELS[model] ?? model : readableModel(model);
  return { platform, model: name.slice(0, 60), os, app };
}

/** The platform behind an app's own HTTP client (OkHttp or URLSession); null for browsers and the rest. */
export function appPlatform(userAgent: string | null): Device["platform"] | null {
  if (!userAgent) return null;
  if (/^okhttp\//i.test(userAgent)) return "android";
  return /^Krida\S*\/\S+ CFNetwork\//i.test(userAgent) ? "ios" : null;
}

/** Columns of a session's phone. They go with the session: sign-out, expiry or account deletion. */
export async function ensureDeviceColumns(db: D1Database): Promise<void> {
  const info = await db.prepare("PRAGMA table_info(sessions)").all<{ name: string }>();
  const cols = new Set((info.results ?? []).map((row) => row.name));
  for (const col of ["platform", "model", "os", "app"]) {
    if (!cols.has(col)) await db.prepare(`ALTER TABLE sessions ADD COLUMN ${col} TEXT`).run();
  }
}

/** Writes only when something changed, so a launch normally costs no write. */
export function saveDevice(db: D1Database, tokenHash: string, device: Device) {
  return db.prepare(
    `UPDATE sessions SET platform = ?1, model = ?2, os = ?3, app = ?4
     WHERE token_hash = ?5 AND (platform IS NOT ?1 OR model IS NOT ?2 OR os IS NOT ?3 OR app IS NOT ?4)`,
  ).bind(device.platform, device.model, device.os, device.app, tokenHash).run();
}

const USED = "COALESCE(s.last_used, s.created_at)";
/** The phone used last, among the sessions that named one. */
const PHONE = `LEFT JOIN sessions d ON d.token_hash = (
  SELECT s.token_hash FROM sessions s WHERE s.user_id = u.id AND s.platform IS NOT NULL
  ORDER BY ${USED} DESC LIMIT 1)`;
/** Only iPhones and iPads store a push token, so one tells the platform of an older app. */
const PLATFORM = `COALESCE(d.platform, CASE WHEN EXISTS (SELECT 1 FROM push_tokens p WHERE p.user_id = u.id) THEN 'ios' END)`;
/** 1 for a running Plus, 2 for one bought in a store's test mode, null without one. */
const PLUS = `(SELECT CASE WHEN x.test = 1 THEN 2 ELSE 1 END FROM plus x WHERE x.user_id = u.id AND x.status IN ('active', 'grace')
  AND (x.period_end IS NULL OR x.period_end > ?))`;

const ACTIVE = `(SELECT MAX(${USED}) FROM sessions s WHERE s.user_id = u.id)`;
/** What a page can be sorted by; the id settles ties. Signed-out players count as least active. */
const SORTS: Record<string, { key: string; dir: "ASC" | "DESC"; text?: boolean }> = {
  joined: { key: "u.created_at", dir: "DESC" },
  joined_asc: { key: "u.created_at", dir: "ASC" },
  active: { key: `COALESCE(${ACTIVE}, 0)`, dir: "DESC" },
  active_asc: { key: `COALESCE(${ACTIVE}, 0)`, dir: "ASC" },
  name: { key: "u.name COLLATE NOCASE", dir: "ASC", text: true },
  name_desc: { key: "u.name COLLATE NOCASE", dir: "DESC", text: true },
};

interface Row {
  key: string | number;
  id: string;
  name: string;
  provider: string;
  avatar: string | null;
  picture: string | null;
  created: number;
  active: number | null;
  platform: string | null;
  model: string | null;
  os: string | null;
  app: string | null;
  plus: number | null;
}

const OFFLINE: Presence = { online: false, playing: false };

/**
 * One page, newest accounts first unless `sort` says otherwise. The cursor is the last row's sort
 * value and id, so a sign-up between two pages neither repeats nor skips anyone.
 * Null when the input is malformed.
 */
export async function usersPage(db: D1Database, input: Record<string, unknown>, now = Date.now(), presence: (id: string) => Promise<Presence> = async () => OFFLINE) {
  const text = (key: string) => (typeof input[key] === "string" ? (input[key] as string).trim() : "");
  const q = text("q").slice(0, 80);
  const [platform, provider, activity, cursor] = [text("platform"), text("provider"), text("activity"), typeof input.cursor === "string" ? input.cursor : ""];
  const sortName = text("sort") || "joined";
  if (!Object.hasOwn(SORTS, sortName)) return null;
  const sort = SORTS[sortName];
  const where: string[] = [];
  const args: (string | number)[] = [];
  let phone = false;

  if (q) {
    const like = `%${q.replace(/[\\%_]/g, "\\$&")}%`;
    where.push("(u.name LIKE ? ESCAPE '\\' OR d.model LIKE ? ESCAPE '\\')");
    args.push(like, like);
    phone = true;
  }
  if (platform) {
    if (!["android", "ios", "unknown"].includes(platform)) return null;
    phone = true;
    if (platform === "unknown") where.push(`${PLATFORM} IS NULL`);
    else {
      where.push(`${PLATFORM} = ?`);
      args.push(platform);
    }
  }
  if (provider) {
    if (provider !== "google" && provider !== "apple") return null;
    where.push("u.provider = ?");
    args.push(provider);
  }
  if (activity) {
    const days = { "7": 7, "30": 30, idle: 30 }[activity];
    if (!days) return null;
    where.push(`${activity === "idle" ? "NOT " : ""}EXISTS (SELECT 1 FROM sessions s WHERE s.user_id = u.id AND ${USED} > ?)`);
    args.push(now - days * DAY_MS);
  }
  if (input.plus === true) {
    where.push(`${PLUS} = 1`);
    args.push(now);
  }

  const filter = (list: string[]) => (list.length ? `WHERE ${list.join(" AND ")}` : "");
  // Counted once, with the first page.
  const count = cursor ? null : db.prepare(
    `SELECT COUNT(*) AS n FROM (SELECT 1 FROM users u ${phone ? PHONE : ""} ${filter(where)} LIMIT ${USERS_COUNT_MAX + 1})`,
  ).bind(...args).first<{ n: number }>();

  const pageWhere = [...where];
  const pageArgs = [...args];
  if (cursor) {
    const at = /^(.{0,200})\.([\w-]{1,64})$/s.exec(cursor);
    if (!at || (!sort.text && !/^\d{1,16}$/.test(at[1]))) return null;
    pageWhere.push(`(${sort.key}, u.id) ${sort.dir === "ASC" ? ">" : "<"} (?, ?)`);
    pageArgs.push(sort.text ? at[1] : Number(at[1]), at[2]);
  }
  const [rows, total] = await Promise.all([
    db.prepare(
      `SELECT ${sort.key} AS key, u.id, u.name, u.provider, u.avatar, u.picture, u.created_at AS created,
         ${ACTIVE} AS active,
         ${PLATFORM} AS platform, d.model, d.os, d.app, ${PLUS} AS plus
       FROM users u ${PHONE} ${filter(pageWhere)}
       ORDER BY ${sort.key} ${sort.dir}, u.id ${sort.dir} LIMIT ${USERS_PAGE + 1}`,
    ).bind(now, ...pageArgs).all<Row>(),
    count,
  ]);
  const list = rows.results.slice(0, USERS_PAGE);
  const last = list[list.length - 1];
  // Opening the inbox notes activity at least once a day, so only recent players are asked about.
  const current = await Promise.all(list.map((u) => (u.active !== null && u.active > now - 2 * DAY_MS ? presence(u.id) : OFFLINE)));
  return {
    // Account ids stay here, except inside the cursor.
    users: list.map(({ id, key: _, plus, avatar, picture, ...user }, i) => ({ ...user, model: user.model && readableModel(user.model), avatar: resolvedAvatar(avatar ?? "", picture) ?? defaultMix(id), online: current[i].online, playing: current[i].playing, plus: plus === 1, plusTest: plus === 2 })),
    next: rows.results.length > USERS_PAGE ? `${last.key}.${last.id}` : null,
    ...(total ? { total: Math.min(total.n, USERS_COUNT_MAX), more: total.n > USERS_COUNT_MAX } : {}),
  };
}
