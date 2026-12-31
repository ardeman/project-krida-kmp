/**
 * Players for the owner, with an account or without one (src/installs.ts): `POST
 * /v1/testers/users` (docs/protocol.md), and the phone each signed-in session reports. The search text travels in the body, so names never
 * end up in a URL.
 */
import { defaultMix, resolvedAvatar, shownAvatar } from "./avatar";
import type { Presence } from "./inbox";
import { gamesOfProgress, parseGames } from "./installs";
import { ANDROID_MODELS } from "./android-models";
import { APPLE_MODELS } from "./apple-models";

const DAY_MS = 24 * 60 * 60 * 1000;
/** Players in one answer. */
export const USERS_PAGE = 50;
/** Matches are counted up to here; beyond it the page says "1,000+". */
export const USERS_COUNT_MAX = 1000;

export interface Device {
  platform: "android" | "ios" | "web";
  model: string;
  os: string;
  app: string;
}

const EMULATORS = ["Android Emulator", "iPhone Simulator", "iPad Simulator"];

/** An emulator's build name, such as "Google sdk_gphone64_arm64", says nothing to a reader. */
function emulatorName(model: string): boolean {
  return /\bsdk_g?(phone|tablet)|\bAndroid SDK built for\b/i.test(model);
}

/**
 * A phone's own code as the shop name, when Google's list knows exactly one.
 * The app sends the maker and `Build.MODEL`, such as "Xiaomi 25053PC47G" or "OnePlus8Pro".
 */
function shopModel(model: string): string | undefined {
  const direct = ANDROID_MODELS[model];
  if (direct) return direct;
  const space = model.indexOf(" ");
  if (space <= 0) return undefined;
  const rest = model.slice(space + 1);
  if (ANDROID_MODELS[rest]) return ANDROID_MODELS[rest];
  const last = rest.slice(rest.lastIndexOf(" ") + 1);
  return last !== rest && last.length >= 4 && /[0-9]/.test(last) ? ANDROID_MODELS[last] : undefined;
}

/** The name the owner's list shows: an emulator as one, an Android code as its shop name. */
function readableModel(model: string): string {
  return emulatorName(model) ? "Android Emulator" : shopModel(model) ?? model;
}

/** Stored model strings whose shop name contains `q`, for phones saved before the list translated them. */
async function codedModelsNamed(db: D1Database, q: string): Promise<string[]> {
  const needle = q.toLowerCase();
  const rows = await db.prepare(
    "SELECT DISTINCT model FROM sessions WHERE model IS NOT NULL UNION SELECT DISTINCT model FROM installs WHERE model IS NOT NULL",
  ).all<{ model: string }>();
  return (rows.results ?? []).map((row) => row.model).filter((model) => {
    const shown = readableModel(model);
    return shown !== model && shown.toLowerCase().includes(needle) && !model.toLowerCase().includes(needle);
  });
}

/** Apple's identifier as a shop name; a simulator ("iPhone18,3 Simulator") only as what it is. */
function appleModel(model: string): string {
  if (/ Simulator$/.test(model)) return model.startsWith("iPad") ? "iPad Simulator" : "iPhone Simulator";
  return APPLE_MODELS[model] ?? model;
}

/** Whether a phone, as [parseDevice] reads it, runs our tests: an emulator, a simulator or a debug build. */
export function isTestApp(device: Device): boolean {
  return EMULATORS.includes(device.model) || device.app.endsWith("-debug");
}

/** Reads `X-Krida-Device: platform;model;os;app`; null when it is missing or malformed. */
export function parseDevice(header: string | null): Device | null {
  if (!header || header.length > 200) return null;
  const parts = header.split(";").map((part) => part.replace(/[^\x20-\x7e]/g, "").trim());
  if (parts.length !== 4) return null;
  const [platform, model, os, app] = parts;
  if (platform !== "android" && platform !== "ios") return null;
  if (!model || !/^[0-9][0-9A-Za-z.]{0,15}$/.test(os) || !/^[0-9][0-9A-Za-z.-]{0,23}$/.test(app)) return null;
  const name = platform === "ios" ? appleModel(model) : readableModel(model);
  return { platform, model: name.slice(0, 60), os, app };
}

/** The platform behind an app's own HTTP client (OkHttp or URLSession); null for browsers and the rest. */
export function appPlatform(userAgent: string | null): Device["platform"] | null {
  if (!userAgent) return null;
  if (/^okhttp\//i.test(userAgent)) return "android";
  return /^Krida\S*\/\S+ CFNetwork\//i.test(userAgent) ? "ios" : null;
}

const SYSTEMS: [RegExp, string][] = [
  [/iPhone|iPod/, "iOS"], [/iPad/, "iPadOS"], [/Android/, "Android"], [/CrOS/, "ChromeOS"],
  [/Windows/, "Windows"], [/Macintosh/, "macOS"], [/Linux/, "Linux"],
];
/** In this order: most browsers also name Chrome or Safari. */
const BROWSERS: [RegExp, string][] = [
  [/\bEdg(e|A|iOS)?\//, "Edge"], [/\bOP(R|T|iOS)\//, "Opera"], [/\bSamsungBrowser\//, "Samsung Internet"],
  [/\b(Firefox|FxiOS)\//, "Firefox"], [/\b(Chrome|CriOS)\//, "Chrome"], [/\bSafari\//, "Safari"],
];

/**
 * The browser a player uses for the browser game, by name only, without versions; null when it
 * isn't a browser. An iPad often calls itself a Mac.
 */
export function browserDevice(userAgent: string | null): Device | null {
  if (!userAgent?.startsWith("Mozilla/")) return null;
  const name = (list: [RegExp, string][]) => list.find(([pattern]) => pattern.test(userAgent))?.[1] ?? "";
  return { platform: "web", model: name(BROWSERS) || "Browser", os: name(SYSTEMS), app: "" };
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

/** Accounts, and apps without one: provider "none", no name, their own phone, games and last use. */
const PLAYERS = `(
  SELECT id, name, provider, avatar, picture, created_at,
    NULL AS seen, NULL AS i_platform, NULL AS i_model, NULL AS i_os, NULL AS i_app, NULL AS i_games FROM users
  UNION ALL
  SELECT id, '', 'none', '', NULL, created_at, seen, platform, model, os, app, games FROM installs) u`;
const USED = "COALESCE(s.last_used, s.created_at)";
/** The phone or browser used last, among the sessions that named one. */
const PHONE = `LEFT JOIN sessions d ON d.token_hash = (
  SELECT s.token_hash FROM sessions s WHERE s.user_id = u.id AND s.platform IS NOT NULL
  ORDER BY ${USED} DESC LIMIT 1)`;
/** Only iPhones and iPads store a push token, so one tells the platform of an older app. */
const PLATFORM = `COALESCE(u.i_platform, d.platform, CASE WHEN EXISTS (SELECT 1 FROM push_tokens p WHERE p.user_id = u.id) THEN 'ios' END)`;
/** [isTestApp] in SQL, also for the build names stored before they were made readable. 0 when nothing is known. */
const testApp = (model: string, app: string) => `COALESCE(${model} IN (${EMULATORS.map((name) => `'${name}'`).join()})
  OR ${model} LIKE '%sdk!_gphone%' ESCAPE '!' OR ${model} LIKE '%sdk!_gtablet%' ESCAPE '!'
  OR ${model} LIKE '%sdk!_phone%' ESCAPE '!' OR ${model} LIKE '%sdk!_tablet%' ESCAPE '!'
  OR ${model} LIKE '%Android SDK built for%' OR ${app} LIKE '%-debug', 0)`;
/** 1 for an account seen only in test apps; one session of a release build on a real or unnamed phone makes it 0. */
export const testAccount = (id: string) => `COALESCE((SELECT MIN(${testApp("e.model", "e.app")}) FROM sessions e WHERE e.user_id = ${id}), 0)`;
/** The same for every row of [PLAYERS]. */
const TEST_ONLY = `(CASE WHEN u.provider = 'none' THEN ${testApp("u.i_model", "u.i_app")}
  ELSE ${testAccount("u.id")} END)`;
/** 1 for a running Plus, 2 for one bought in a store's test mode, null without one. */
const PLUS = `(SELECT CASE WHEN x.test = 1 THEN 2 ELSE 1 END FROM plus x WHERE x.user_id = u.id AND x.status IN ('active', 'grace')
  AND (x.period_end IS NULL OR x.period_end > ?))`;

const ACTIVE = `COALESCE(u.seen, (SELECT MAX(${USED}) FROM sessions s WHERE s.user_id = u.id))`;
/** Players without an account have no name and come after everyone who has one. */
const NAME = "CASE WHEN u.provider = 'none' THEN '\uffff' ELSE u.name END COLLATE NOCASE";
/** What a page can be sorted by; the id settles ties. Signed-out players count as least active. */
const SORTS: Record<string, { key: string; dir: "ASC" | "DESC"; text?: boolean }> = {
  joined: { key: "u.created_at", dir: "DESC" },
  joined_asc: { key: "u.created_at", dir: "ASC" },
  active: { key: `COALESCE(${ACTIVE}, 0)`, dir: "DESC" },
  active_asc: { key: `COALESCE(${ACTIVE}, 0)`, dir: "ASC" },
  name: { key: NAME, dir: "ASC", text: true },
  name_desc: { key: NAME, dir: "DESC", text: true },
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
  games: string | null;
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
    // The page shows the first four characters of an app's id, to tell them apart.
    const tag = /^[0-9a-f]{4}$/i.test(q);
    const coded = await codedModelsNamed(db, q);
    const named = coded.length ? ` OR COALESCE(u.i_model, d.model) IN (${coded.map((model) => `'${model.replace(/'/g, "''")}'`).join(", ")})` : "";
    where.push(`(u.name LIKE ? ESCAPE '\\' OR COALESCE(u.i_model, d.model) LIKE ? ESCAPE '\\'${named}${tag ? " OR (u.provider = 'none' AND u.id LIKE ?)" : ""})`);
    args.push(like, like, ...(tag ? [`${q}%`] : []));
    phone = true;
  }
  // Emulators, simulators and debug builds are tests, so they show only when asked for.
  where.push(`${TEST_ONLY} = ${platform === "test" ? 1 : 0}`);
  if (platform && platform !== "test") {
    if (!["android", "ios", "web", "unknown"].includes(platform)) return null;
    phone = true;
    if (platform === "unknown") where.push(`${PLATFORM} IS NULL`);
    else {
      where.push(`${PLATFORM} = ?`);
      args.push(platform);
    }
  }
  if (provider) {
    if (!["google", "apple", "none", "account"].includes(provider)) return null;
    where.push(provider === "account" ? "u.provider != ?" : "u.provider = ?");
    args.push(provider === "account" ? "none" : provider);
  }
  if (activity) {
    const days = { "7": 7, "30": 30, idle: 30 }[activity];
    if (!days) return null;
    where.push(`COALESCE(${ACTIVE}, 0) ${activity === "idle" ? "<=" : ">"} ?`);
    args.push(now - days * DAY_MS);
  }
  if (input.plus === true) {
    where.push(`${PLUS} = 1`);
    args.push(now);
  }

  const filter = (list: string[]) => (list.length ? `WHERE ${list.join(" AND ")}` : "");
  // Counted once, with the first page.
  const count = cursor ? null : db.prepare(
    `SELECT COUNT(*) AS n FROM (SELECT 1 FROM ${PLAYERS} ${phone ? PHONE : ""} ${filter(where)} LIMIT ${USERS_COUNT_MAX + 1})`,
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
      `SELECT ${sort.key} AS key, u.id, u.name, u.provider, ${shownAvatar("u")} AS avatar, u.picture, u.created_at AS created,
         ${ACTIVE} AS active,
         ${PLATFORM} AS platform, COALESCE(u.i_model, d.model) AS model, COALESCE(u.i_os, d.os) AS os,
         COALESCE(u.i_app, d.app) AS app, u.i_games AS games, ${PLUS} AS plus
       FROM ${PLAYERS} ${PHONE} ${filter(pageWhere)}
       ORDER BY ${sort.key} ${sort.dir}, u.id ${sort.dir} LIMIT ${USERS_PAGE + 1}`,
    ).bind(now, ...pageArgs).all<Row>(),
    count,
  ]);
  const list = rows.results.slice(0, USERS_PAGE);
  const last = list[list.length - 1];
  const accounts = list.filter((u) => u.provider !== "none").map((u) => u.id);
  const progress = new Map(accounts.length ? (await db.prepare(
    `SELECT user_id, snapshot FROM progress WHERE user_id IN (${accounts.map(() => "?").join()})`,
  ).bind(...accounts).all<{ user_id: string; snapshot: string }>()).results.map((row) => [row.user_id, row.snapshot]) : []);
  // Opening the inbox notes activity at least once a day, so only recent players are asked about.
  const current = await Promise.all(list.map((u) => (u.provider !== "none" && u.active !== null && u.active > now - 2 * DAY_MS ? presence(u.id) : OFFLINE)));
  return {
    // Ids stay here, except inside the cursor and the short tag of an app without an account.
    users: list.map(({ id, key: _, plus, avatar, picture, games, ...user }, i) => ({ ...user, ...(user.provider === "none" ? { tag: id.slice(0, 4).toUpperCase() } : {}), games: user.provider === "none" ? parseGames(games) : gamesOfProgress(progress.get(id)), model: user.model && readableModel(user.model), avatar: resolvedAvatar(avatar ?? "", picture, id) ?? defaultMix(id), online: current[i].online, playing: current[i].playing, plus: plus === 1, plusTest: plus === 2 })),
    next: rows.results.length > USERS_PAGE ? `${last.key}.${last.id}` : null,
    ...(total ? { total: Math.min(total.n, USERS_COUNT_MAX), more: total.n > USERS_COUNT_MAX } : {}),
  };
}
