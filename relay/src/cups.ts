/**
 * Cups: catalogue, entry/check-in, pairing, consensus results, next rounds, prizes.
 */

export const CUPS_SCHEMA = [
  `CREATE TABLE IF NOT EXISTS cup_entries (
     cup_id TEXT NOT NULL,
     user_id TEXT NOT NULL,
     kind TEXT NOT NULL,
     entered_at INTEGER NOT NULL,
     checked_in_at INTEGER,
     cancelled_at INTEGER,
     stars_spent INTEGER NOT NULL DEFAULT 0,
     PRIMARY KEY (cup_id, user_id))`,
  `CREATE INDEX IF NOT EXISTS cup_entries_cup ON cup_entries (cup_id)`,
  `CREATE TABLE IF NOT EXISTS cup_rounds (
     cup_id TEXT NOT NULL,
     round INTEGER NOT NULL,
     paired_at INTEGER NOT NULL,
     PRIMARY KEY (cup_id, round))`,
  `CREATE TABLE IF NOT EXISTS cup_matches (
     id TEXT PRIMARY KEY,
     cup_id TEXT NOT NULL,
     round INTEGER NOT NULL,
     match_index INTEGER NOT NULL,
     room_code TEXT,
     host_user_id TEXT,
     player_ids TEXT NOT NULL,
     bye_user_id TEXT,
     winner_user_id TEXT,
     status TEXT NOT NULL,
     created_at INTEGER NOT NULL)`,
  `CREATE INDEX IF NOT EXISTS cup_matches_cup ON cup_matches (cup_id, round)`,
  `CREATE TABLE IF NOT EXISTS cup_match_reports (
     match_id TEXT NOT NULL,
     user_id TEXT NOT NULL,
     digest TEXT NOT NULL,
     my_seat INTEGER NOT NULL,
     places TEXT NOT NULL,
     humans INTEGER NOT NULL,
     created_at INTEGER NOT NULL,
     PRIMARY KEY (match_id, user_id))`,
  `CREATE TABLE IF NOT EXISTS prize_points (
     user_id TEXT PRIMARY KEY,
     balance INTEGER NOT NULL DEFAULT 0,
     updated_at INTEGER NOT NULL)`,
  `CREATE TABLE IF NOT EXISTS cup_prizes (
     cup_id TEXT PRIMARY KEY,
     awarded_at INTEGER NOT NULL)`,
  `CREATE TABLE IF NOT EXISTS cup_calloffs (
     cup_id TEXT PRIMARY KEY,
     called_at INTEGER NOT NULL)`,
  // Hashed check-in IPs, kept only until the cup's prizes are given out.
  `CREATE TABLE IF NOT EXISTS cup_checkin_ips (
     cup_id TEXT NOT NULL,
     user_id TEXT NOT NULL,
     ip_hash TEXT NOT NULL,
     PRIMARY KEY (cup_id, user_id))`,
  // Weekly merch points actually paid, with what the owner should look at before shipping.
  `CREATE TABLE IF NOT EXISTS prize_point_log (
     cup_id TEXT NOT NULL,
     user_id TEXT NOT NULL,
     place INTEGER NOT NULL,
     points INTEGER NOT NULL,
     field INTEGER NOT NULL,
     shared_ip INTEGER NOT NULL,
     created_at INTEGER NOT NULL,
     PRIMARY KEY (cup_id, user_id))`,
];

/** Weekly merch points need a real field and settled accounts (owner, 2026-12-14). */
export const MERCH_MIN_FIELD = 8;
export const MERCH_MIN_ACCOUNT_AGE_MS = 14 * 24 * 60 * 60 * 1000;

export type MerchCheck = { field: number; eligible: Set<string>; sharedIp: Set<string> };

/**
 * Which checked-in players may receive weekly merch points: none below MERCH_MIN_FIELD
 * check-ins, and only accounts at least MERCH_MIN_ACCOUNT_AGE_MS old when they checked in.
 * `sharedIp` marks players whose check-in IP matched another player's in the same cup;
 * phones on one carrier often share an IP, so it is a flag for review, never a block.
 */
export async function merchCheck(db: D1Database, cupId: string): Promise<MerchCheck> {
  const rows = (
    await db
      .prepare(
        `SELECT e.user_id, e.checked_in_at, u.created_at, i.ip_hash
         FROM cup_entries e
         LEFT JOIN users u ON u.id = e.user_id
         LEFT JOIN cup_checkin_ips i ON i.cup_id = e.cup_id AND i.user_id = e.user_id
         WHERE e.cup_id = ? AND e.checked_in_at IS NOT NULL AND e.cancelled_at IS NULL`,
      )
      .bind(cupId)
      .all<{ user_id: string; checked_in_at: number; created_at: number | null; ip_hash: string | null }>()
  ).results ?? [];
  const eligible = new Set<string>();
  const sharedIp = new Set<string>();
  const byIp = new Map<string, string[]>();
  for (const r of rows) {
    if (r.ip_hash) byIp.set(r.ip_hash, [...(byIp.get(r.ip_hash) ?? []), r.user_id]);
  }
  for (const ids of byIp.values()) if (ids.length > 1) ids.forEach((id) => sharedIp.add(id));
  if (rows.length < MERCH_MIN_FIELD) return { field: rows.length, eligible, sharedIp };
  for (const r of rows) {
    if (r.created_at != null && Number(r.created_at) <= Number(r.checked_in_at) - MERCH_MIN_ACCOUNT_AGE_MS) {
      eligible.add(r.user_id);
    }
  }
  return { field: rows.length, eligible, sharedIp };
}

async function ipHash(cupId: string, ip: string): Promise<string> {
  // Salted with the cup id, so hashes never link one player's check-ins across cups.
  const bytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(cupId + "|" + ip));
  return [...new Uint8Array(bytes)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

export const TITLE_CUP = "title_cup";
const WEEKLY_SWISS_ROUNDS = 4;
const REPORT_WINDOW_MS = 20_000;
const CHECK_IN_MS = 20 * 60_000;
const CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
const PLUS_BRACKET_SIZE = 8;
/** Plus check-in opens daily at 13:00 UTC = 20.00 WIB (owner, 2026-12-13). */
const PLUS_CHECK_IN_UTC_HOUR = 13;

function cupPrizes(kind: Cup["kind"]): Cup["prizes"] {
  return [50, 25, 10].map((stars, index) => {
    const points = kind === "weekly" ? [100, 50, 25][index] : 0;
    const label = [`${stars} ★`, index === 0 && TITLE_CUP, points && `${points} prize points`]
      .filter(Boolean).join(" + ");
    return {
      place: index + 1, label, stars,
      ...(index === 0 ? { item: TITLE_CUP } : {}),
      ...(points ? { points } : {}),
    };
  });
}

const GAMES = [
  "congklak", "ular_tangga", "ludo", "gaple", "perang_kapal", "balok", "werewolf",
] as const;

const TITLES: Record<string, string> = {
  congklak: "Congklak",
  ular_tangga: "Ular tangga",
  ludo: "Ludo",
  gaple: "Gaple",
  perang_kapal: "Perang kapal",
  balok: "Balok",
  werewolf: "Werewolf",
};

export type Cup = {
  id: string;
  kind: "weekly" | "plus";
  game: string;
  title: string;
  checkInAt: number;
  checkInEnd: number;
  entryStars: number;
  /**
   * `label` is English text for old clients. Newer clients build their own localized line
   * from `stars`, `points` and `item` (optional, added without changing `label`).
   */
  prizes: { place: number; label: string; stars?: number; points?: number; item?: string }[];
  status: "upcoming" | "check_in" | "live" | "ended";
};

type User = { id: string; name: string; avatar: string; picture: string | null };

type EntryRow = {
  cup_id: string;
  user_id: string;
  kind: string;
  entered_at: number;
  checked_in_at: number | null;
  cancelled_at: number | null;
  stars_spent: number;
};

type MatchRow = {
  id: string;
  cup_id: string;
  round: number;
  match_index: number;
  room_code: string | null;
  host_user_id: string | null;
  player_ids: string;
  bye_user_id: string | null;
  winner_user_id: string | null;
  status: string;
  created_at: number;
};

type ReportRow = {
  match_id: string;
  user_id: string;
  digest: string;
  my_seat: number;
  places: string;
  humans: number;
  created_at: number;
};

type MatchInfo = {
  matchId: string;
  role: "host" | "guest" | "bye";
  code?: string;
  seats: number;
  round: number;
};

type CupView = Cup & {
  checkedInCount: number;
  /** Check-ins needed for the cup to run ([minField]). */
  minPlayers: number;
  prizesAwarded?: boolean;
  /** Fewer than [minField] checked in: no tables, checked-in entries refunded. */
  calledOff?: boolean;
  me?: {
    entered: boolean;
    checkedIn: boolean;
    cancelled: boolean;
    match?: MatchInfo;
    /** Stars given back because the cup was called off. */
    refunded?: number;
  };
};

/** ISO week key YYYY-Www in UTC. */
export function utcWeekKey(now = Date.now()): string {
  const d = new Date(now);
  d.setUTCDate(d.getUTCDate() + 3 - ((d.getUTCDay() + 6) % 7));
  const week1 = new Date(Date.UTC(d.getUTCFullYear(), 0, 4));
  const week =
    1 +
    Math.round(((d.getTime() - week1.getTime()) / 86_400_000 - 3 + ((week1.getUTCDay() + 6) % 7)) / 7);
  return `${d.getUTCFullYear()}-W${String(week).padStart(2, "0")}`;
}

function featuredGame(weekKey: string): string {
  let h = 0;
  for (let i = 0; i < weekKey.length; i++) h = (h * 31 + weekKey.charCodeAt(i)) >>> 0;
  return GAMES[h % GAMES.length];
}

/**
 * Check-in of the cup for `now`'s ISO week (Monday–Sunday UTC): that week's Saturday 14:00 UTC.
 * It never rolls on to next Saturday, so after check-in the cup stays `live` until the week ends.
 */
function weeklyCheckInWindow(now: number): { start: number; end: number } {
  const d = new Date(now);
  const day = d.getUTCDay();
  const toSaturday = day === 0 ? -1 : 6 - day;
  const start = Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate() + toSaturday, 14, 0, 0);
  return { start, end: start + CHECK_IN_MS };
}

function statusFor(now: number, checkInAt: number, checkInEnd: number, endsAt: number): Cup["status"] {
  if (now < checkInAt) return "upcoming";
  if (now < checkInEnd) return "check_in";
  if (now < endsAt) return "live";
  return "ended";
}

/** Monday 00:00 UTC after `now`'s ISO week. */
function weekEndUtc(now: number): number {
  const d = new Date(now);
  const day = d.getUTCDay();
  const toMonday = day === 0 ? 1 : 8 - day;
  return Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate() + toMonday);
}

export function weeklyCup(now = Date.now()): Cup {
  const week = utcWeekKey(now);
  const game = featuredGame(week);
  const { start, end } = weeklyCheckInWindow(now);
  return {
    id: `weekly-${week}`,
    kind: "weekly",
    game,
    title: `Weekly · ${TITLES[game] ?? game}`,
    checkInAt: start,
    checkInEnd: end,
    entryStars: 0,
    prizes: cupPrizes("weekly"),
    status: statusFor(now, start, end, weekEndUtc(now)),
  };
}

export function plusCups(now = Date.now()): Cup[] {
  // One cup per game per UTC day; after check-in it stays `live` until the day ends.
  const day = Math.floor(now / 86_400_000);
  const checkInAt = day * 86_400_000 + PLUS_CHECK_IN_UTC_HOUR * 3_600_000;
  const checkInEnd = checkInAt + CHECK_IN_MS;
  const dayEnd = (day + 1) * 86_400_000;
  const date = new Date(day * 86_400_000).toISOString().slice(0, 10);
  return GAMES.map((game) => ({
    id: `plus-${game}-${date}`,
    kind: "plus" as const,
    game,
    title: `Plus · ${TITLES[game] ?? game}`,
    checkInAt,
    checkInEnd,
    entryStars: 0,
    prizes: cupPrizes("plus"),
    status: statusFor(now, checkInAt, checkInEnd, dayEnd),
  }));
}

export function catalogue(now = Date.now()): { weekly: Cup; plus: Cup[] } {
  return { weekly: weeklyCup(now), plus: plusCups(now) };
}

export function cupById(id: string, now = Date.now()): Cup | null {
  const { weekly, plus } = catalogue(now);
  if (weekly.id === id) return weekly;
  return plus.find((c) => c.id === id) ?? null;
}

export function tableSize(game: string): number {
  return game === "werewolf" ? 5 : 2;
}

/** Fewest check-ins for a cup to run: 4, or one full table when a table is bigger (owner, 2026-12-13). */
export function minField(game: string): number {
  return Math.max(4, tableSize(game));
}

export function splitTables(playerIds: string[], size: number): { tables: string[][]; byes: string[] } {
  const tables: string[][] = [];
  const byes: string[] = [];
  let i = 0;
  while (i + size <= playerIds.length) {
    tables.push(playerIds.slice(i, i + size));
    i += size;
  }
  while (i < playerIds.length) byes.push(playerIds[i++]);
  return { tables, byes };
}

/** FNV-1a 32-bit hex — same as shared Ranked.digest / ranked.ts. */
export function digestPlaces(game: string, places: number[]): string {
  const canonical = `${game}:${places.join(",")}`;
  let hash = 2166136261;
  for (const ch of canonical) {
    hash ^= ch.charCodeAt(0);
    hash = Math.imul(hash, 16777619);
  }
  return (hash >>> 0).toString(16).padStart(8, "0");
}

/** Who advances from a finished round (winners + bye recipients). */
export function advanceIds(matches: { status: string; winner_user_id: string | null; bye_user_id: string | null }[]): string[] {
  const out: string[] = [];
  for (const m of matches) {
    if (m.bye_user_id) out.push(m.bye_user_id);
    else if (m.status === "done" && m.winner_user_id) out.push(m.winner_user_id);
  }
  return out;
}

/** Plus 3rd: earlier check-in among the two finals non-winners' opponents (semi losers). */
export function plusThird(
  finalPlayers: string[],
  champion: string,
  semiLosers: string[],
  checkInOrder: string[],
): string | null {
  const second = finalPlayers.find((id) => id !== champion) ?? null;
  if (semiLosers.length === 0) return null;
  const order = new Map(checkInOrder.map((id, i) => [id, i]));
  return [...semiLosers].sort((a, b) => (order.get(a) ?? 999) - (order.get(b) ?? 999))[0] ?? null;
}

export type CupPath =
  | { kind: "list" }
  | { kind: "cup"; id: string; action: string | null }
  | { kind: "match"; matchId: string; action: "report" };

export function parseCupPath(path: string): CupPath | null {
  if (path === "/v1/cups") return { kind: "list" };
  if (!path.startsWith("/v1/cups/")) return null;
  const rest = path.slice("/v1/cups/".length);
  if (!rest) return null;
  const parts = rest.split("/").map((p) => {
    try {
      return decodeURIComponent(p);
    } catch {
      return p;
    }
  });
  if (parts[0] === "matches" && parts.length === 3 && parts[2] === "report") {
    return { kind: "match", matchId: parts[1], action: "report" };
  }
  if (parts.length === 1) return { kind: "cup", id: parts[0], action: null };
  if (
    parts.length === 2 &&
    (parts[1] === "enter" ||
      parts[1] === "check-in" ||
      parts[1] === "cancel" ||
      parts[1] === "standings")
  ) {
    return { kind: "cup", id: parts[0], action: parts[1] };
  }
  return null;
}

export async function routeCups(
  db: D1Database,
  user: User | null,
  request: Request,
  path: string,
  method: string,
  input: Record<string, unknown> = {},
): Promise<Response> {
  const parsed = parseCupPath(path);
  if (!parsed) return fail(404, "not_found");
  const now = Date.now();

  if (parsed.kind === "match") {
    if (method !== "POST" || parsed.action !== "report") return fail(405, "method_not_allowed");
    if (!user) return fail(401, "unauthorized");
    return reportMatch(db, user, parsed.matchId, input, now);
  }

  if (method === "GET" && parsed.kind === "list") {
    const cat = catalogue(now);
    return json({
      weekly: await enrich(db, user, cat.weekly, now),
      plus: await Promise.all(cat.plus.map((c) => enrich(db, user, c, now))),
    });
  }

  if (parsed.kind !== "cup") return fail(404, "not_found");

  if (method === "GET" && parsed.action === "standings") {
    const cup = cupById(parsed.id, now);
    if (!cup) return fail(404, "not_found");
    await ensurePairings(db, cup, now);
    return json(await standings(db, cup, user, now));
  }

  if (method === "GET" && !parsed.action) {
    const cup = cupById(parsed.id, now);
    return cup ? json(await enrich(db, user, cup, now)) : fail(404, "not_found");
  }

  if (method === "POST" && parsed.action) {
    if (!user) return fail(401, "unauthorized");
    const cup = cupById(parsed.id, now);
    if (!cup) return fail(404, "not_found");
    if (parsed.action === "enter") return enterCup(db, user, cup, now);
    if (parsed.action === "check-in") {
      return checkInCup(db, user, cup, now, request.headers.get("cf-connecting-ip") || "");
    }
    if (parsed.action === "cancel") return cancelCup(db, user, cup, now);
  }

  return fail(405, "method_not_allowed");
}

async function enrich(db: D1Database, user: User | null, cup: Cup, now: number): Promise<CupView> {
  if (cup.status === "live" || cup.status === "ended") {
    await ensurePairings(db, cup, now);
  }
  const countRow = await db
    .prepare(
      `SELECT COUNT(*) AS n FROM cup_entries
       WHERE cup_id = ? AND checked_in_at IS NOT NULL AND cancelled_at IS NULL`,
    )
    .bind(cup.id)
    .first<{ n: number }>();
  const awarded = await db
    .prepare(`SELECT awarded_at FROM cup_prizes WHERE cup_id = ?`)
    .bind(cup.id)
    .first<{ awarded_at: number }>();
  const calledOff = await db
    .prepare(`SELECT called_at FROM cup_calloffs WHERE cup_id = ?`)
    .bind(cup.id)
    .first<{ called_at: number }>();
  const view: CupView = {
    ...cup,
    checkedInCount: Number(countRow?.n ?? 0),
    minPlayers: minField(cup.game),
    prizesAwarded: !!awarded,
  };
  if (calledOff) view.calledOff = true;
  if (!user) return view;
  const entry = await loadEntry(db, cup.id, user.id);
  if (entry && entry.cancelled_at == null) {
    view.me = {
      entered: true,
      checkedIn: entry.checked_in_at != null,
      cancelled: false,
      match: await matchFor(db, cup.id, user.id),
    };
  } else if (entry?.cancelled_at != null) {
    view.me = { entered: false, checkedIn: false, cancelled: true };
  } else {
    view.me = { entered: false, checkedIn: false, cancelled: false };
  }
  return view;
}

/** Round 1 from check-ins; later rounds from winners when prior round is complete. */
async function ensurePairings(db: D1Database, cup: Cup, now: number): Promise<void> {
  if (cup.status !== "live" && cup.status !== "ended") return;
  await ensureRound1(db, cup, now);
  let round = 1;
  while (true) {
    const advanced = await tryAdvance(db, cup, round, now);
    if (!advanced) break;
    round++;
    if (cup.kind === "weekly" && round >= WEEKLY_SWISS_ROUNDS) break;
  }
  await maybeAwardPrizes(db, cup, now);
}

async function ensureRound1(db: D1Database, cup: Cup, now: number): Promise<void> {
  const locked = await db
    .prepare(`SELECT paired_at FROM cup_rounds WHERE cup_id = ? AND round = 1`)
    .bind(cup.id)
    .first<{ paired_at: number }>();
  if (locked) return;

  // Refund outstanding pre-change fees before pairing, including no-shows.
  if (cup.kind === "weekly") {
    const paid = "SELECT user_id, stars_spent FROM cup_entries WHERE cup_id = ? AND cancelled_at IS NULL AND stars_spent > 0";
    if (await db.prepare(paid).bind(cup.id).first()) {
      await db.batch([
        db.prepare(`UPDATE progress AS p SET snapshot = json_set(p.snapshot, '$.stars',
          coalesce(json_extract(p.snapshot, '$.stars'), 0) + e.stars_spent), updated_at = ?
          FROM (${paid}) AS e WHERE p.user_id = e.user_id`).bind(now, cup.id),
        db.prepare(`UPDATE cup_entries SET stars_spent = 0 WHERE cup_id = ? AND cancelled_at IS NULL AND stars_spent > 0`).bind(cup.id),
      ]);
    }
  }

  const rows = await db
    .prepare(
      `SELECT user_id FROM cup_entries
       WHERE cup_id = ? AND checked_in_at IS NOT NULL AND cancelled_at IS NULL
       ORDER BY checked_in_at ASC, user_id ASC`,
    )
    .bind(cup.id)
    .all<{ user_id: string }>();
  let ids = (rows.results ?? []).map((r) => r.user_id);
  if (ids.length < minField(cup.game)) {
    await callOff(db, cup, now);
    return;
  }
  if (cup.kind === "plus") ids = ids.slice(0, PLUS_BRACKET_SIZE);
  await insertRound(db, cup, 1, ids, now);
}

async function callOff(db: D1Database, cup: Cup, now: number): Promise<void> {
  await db.batch([
    db.prepare(`INSERT OR IGNORE INTO cup_calloffs (cup_id, called_at) VALUES (?, ?)`).bind(cup.id, now),
    db.prepare(`INSERT OR IGNORE INTO cup_rounds (cup_id, round, paired_at) VALUES (?, 1, ?)`).bind(cup.id, now),
    db.prepare(`DELETE FROM cup_checkin_ips WHERE cup_id = ?`).bind(cup.id),
  ]);
}

async function tryAdvance(db: D1Database, cup: Cup, round: number, now: number): Promise<boolean> {
  const next = round + 1;
  if (cup.kind === "weekly" && round >= WEEKLY_SWISS_ROUNDS) return false;
  const exists = await db
    .prepare(`SELECT paired_at FROM cup_rounds WHERE cup_id = ? AND round = ?`)
    .bind(cup.id, next)
    .first<{ paired_at: number }>();
  if (exists) return true;

  const rows = await db
    .prepare(
      `SELECT id, status, winner_user_id, bye_user_id, player_ids FROM cup_matches
       WHERE cup_id = ? AND round = ?`,
    )
    .bind(cup.id, round)
    .all<MatchRow>();
  const list = rows.results ?? [];
  if (list.length === 0) return false;
  const playable = list.filter((m) => !m.bye_user_id);
  if (playable.some((m) => m.status === "ready")) return false;
  if (playable.some((m) => m.status !== "done" && m.status !== "void")) return false;

  const ids = advanceIds(list);
  const size = tableSize(cup.game);
  if (ids.length < size) {
    // Field finished — mark a sentinel round so we do not retry forever.
    await db
      .prepare(`INSERT OR IGNORE INTO cup_rounds (cup_id, round, paired_at) VALUES (?, ?, ?)`)
      .bind(cup.id, next, now)
      .run();
    return false;
  }
  if (cup.kind === "plus" && ids.length < 2) {
    await db
      .prepare(`INSERT OR IGNORE INTO cup_rounds (cup_id, round, paired_at) VALUES (?, ?, ?)`)
      .bind(cup.id, next, now)
      .run();
    return false;
  }
  await insertRound(db, cup, next, ids, now);
  return true;
}

async function insertRound(
  db: D1Database,
  cup: Cup,
  round: number,
  ids: string[],
  now: number,
): Promise<void> {
  const size = tableSize(cup.game);
  const { tables, byes } = splitTables(ids, size);
  const stmts: D1PreparedStatement[] = [
    db.prepare(`INSERT OR IGNORE INTO cup_rounds (cup_id, round, paired_at) VALUES (?, ?, ?)`).bind(
      cup.id,
      round,
      now,
    ),
  ];
  let matchIndex = 0;
  for (const table of tables) {
    const id = `m-${cup.id}-${round}-${matchIndex}`;
    stmts.push(
      db.prepare(
        `INSERT OR IGNORE INTO cup_matches
         (id, cup_id, round, match_index, room_code, host_user_id, player_ids, bye_user_id, winner_user_id, status, created_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, NULL, NULL, 'ready', ?)`,
      ).bind(id, cup.id, round, matchIndex, mintCode(), table[0], JSON.stringify(table), now),
    );
    matchIndex++;
  }
  for (const bye of byes) {
    const id = `m-${cup.id}-${round}-${matchIndex}`;
    stmts.push(
      db.prepare(
        `INSERT OR IGNORE INTO cup_matches
         (id, cup_id, round, match_index, room_code, host_user_id, player_ids, bye_user_id, winner_user_id, status, created_at)
         VALUES (?, ?, ?, ?, NULL, NULL, ?, ?, ?, 'done', ?)`,
      ).bind(id, cup.id, round, matchIndex, JSON.stringify([bye]), bye, bye, now),
    );
    matchIndex++;
  }
  await db.batch(stmts);
}

async function matchFor(db: D1Database, cupId: string, userId: string): Promise<MatchInfo | undefined> {
  const rows = await db
    .prepare(
      `SELECT id, round, room_code, host_user_id, player_ids, bye_user_id, status
       FROM cup_matches WHERE cup_id = ? ORDER BY round DESC, match_index ASC`,
    )
    .bind(cupId)
    .all<MatchRow>();
  let byeFallback: MatchInfo | undefined;
  for (const row of rows.results ?? []) {
    const players = parseIds(row.player_ids);
    if (!players.includes(userId) && row.bye_user_id !== userId) continue;
    if (row.status === "ready" && row.room_code) {
      return {
        matchId: row.id,
        role: row.host_user_id === userId ? "host" : "guest",
        code: row.room_code,
        seats: players.length,
        round: Number(row.round),
      };
    }
    if (row.bye_user_id === userId && row.status === "done") {
      byeFallback = { matchId: row.id, role: "bye", seats: 1, round: Number(row.round) };
    }
  }
  return byeFallback;
}

async function reportMatch(
  db: D1Database,
  user: User,
  matchId: string,
  input: Record<string, unknown>,
  now: number,
): Promise<Response> {
  const match = await db
    .prepare(
      `SELECT id, cup_id, round, match_index, room_code, host_user_id, player_ids, bye_user_id, winner_user_id, status, created_at
       FROM cup_matches WHERE id = ?`,
    )
    .bind(matchId)
    .first<MatchRow>();
  if (!match || match.bye_user_id) return fail(404, "not_found");
  const cup = cupById(match.cup_id, now);
  if (!cup) return fail(404, "not_found");
  const players = parseIds(match.player_ids);
  if (!players.includes(user.id)) return fail(403, "forbidden");

  if (match.status === "done" || match.status === "void") {
    return json({ status: match.status, winnerId: match.winner_user_id });
  }
  if (match.status !== "ready") return fail(400, "bad_request");

  const mySeat = Number(input.mySeat);
  const humans = Number(input.humans);
  const places = Array.isArray(input.places) ? input.places.map((n) => Number(n)) : [];
  if (!Number.isInteger(mySeat) || mySeat < 0 || mySeat >= places.length) return fail(400, "bad_request");
  if (!Number.isInteger(humans) || humans !== players.length || places.length !== humans) {
    return fail(400, "bad_request");
  }
  if (places.some((p) => !Number.isInteger(p) || p < 1 || p > humans)) return fail(400, "bad_request");
  const digest = digestPlaces(cup.game, places);
  if (typeof input.digest !== "string" || input.digest !== digest) return fail(400, "bad_digest");

  await db
    .prepare(
      `INSERT INTO cup_match_reports (match_id, user_id, digest, my_seat, places, humans, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?)
       ON CONFLICT(match_id, user_id) DO UPDATE SET
         digest = excluded.digest, my_seat = excluded.my_seat, places = excluded.places,
         humans = excluded.humans, created_at = excluded.created_at`,
    )
    .bind(matchId, user.id, digest, mySeat, JSON.stringify(places), humans, now)
    .run();

  const reports = (
    await db
      .prepare(
        `SELECT match_id, user_id, digest, my_seat, places, humans, created_at
         FROM cup_match_reports WHERE match_id = ?`,
      )
      .bind(matchId)
      .all<ReportRow>()
  ).results ?? [];

  const mapped = reports.map((r) => ({
    ...r,
    my_seat: Number(r.my_seat),
    humans: Number(r.humans),
    created_at: Number(r.created_at),
  }));
  const firstAt = Math.min(...mapped.map((r) => r.created_at));
  const agreed = mapped.every(
    (r) =>
      r.digest === digest &&
      r.places === JSON.stringify(places) &&
      r.humans === humans,
  );
  if (!agreed) {
    await setMatchStatus(db, matchId, "void", null);
    await ensurePairings(db, cup, now);
    return json({ status: "void" });
  }
  const seats = new Set(mapped.map((r) => r.my_seat));
  if (seats.size !== mapped.length) {
    await setMatchStatus(db, matchId, "void", null);
    await ensurePairings(db, cup, now);
    return json({ status: "void" });
  }
  if (mapped.length < humans) {
    if (now - firstAt > REPORT_WINDOW_MS) {
      await setMatchStatus(db, matchId, "void", null);
      await ensurePairings(db, cup, now);
      return json({ status: "void" });
    }
    return json({ status: "pending" });
  }

  // Map seat → user: host is seat 0 convention for cup tables (host_user_id first in player_ids).
  // Reports carry mySeat from the live room; order player_ids as [host, ...guests] at pair time.
  const bySeat = new Map<number, string>();
  for (const r of mapped) bySeat.set(r.my_seat, r.user_id);
  // Prefer report seats; fall back to player_ids index if seats align with host=0.
  let winnerId: string | null = null;
  for (let seat = 0; seat < places.length; seat++) {
    if (places[seat] === 1) {
      winnerId = bySeat.get(seat) ?? players[seat] ?? null;
      break;
    }
  }
  if (!winnerId || !players.includes(winnerId)) {
    await setMatchStatus(db, matchId, "void", null);
    await ensurePairings(db, cup, now);
    return json({ status: "void" });
  }
  await setMatchStatus(db, matchId, "done", winnerId);
  await ensurePairings(db, cup, now);
  return json({ status: "done", winnerId });
}

async function setMatchStatus(
  db: D1Database,
  matchId: string,
  status: string,
  winnerId: string | null,
): Promise<void> {
  await db
    .prepare(`UPDATE cup_matches SET status = ?, winner_user_id = ? WHERE id = ? AND status = 'ready'`)
    .bind(status, winnerId, matchId)
    .run();
}

async function standings(
  db: D1Database,
  cup: Cup,
  user: User | null,
  now: number,
): Promise<Record<string, unknown>> {
  const matches = await db
    .prepare(
      `SELECT id, round, match_index, room_code, host_user_id, player_ids, bye_user_id, winner_user_id, status
       FROM cup_matches WHERE cup_id = ? ORDER BY round ASC, match_index ASC`,
    )
    .bind(cup.id)
    .all<MatchRow>();
  const list = matches.results ?? [];
  const names = await namesFor(
    db,
    list.flatMap((m) => [...parseIds(m.player_ids), m.bye_user_id, m.winner_user_id].filter(Boolean) as string[]),
  );
  const awarded = await db
    .prepare(`SELECT awarded_at FROM cup_prizes WHERE cup_id = ?`)
    .bind(cup.id)
    .first<{ awarded_at: number }>();

  if (cup.kind === "plus") {
    const maxRound = list.reduce((m, r) => Math.max(m, Number(r.round)), 0);
    const rounds: unknown[] = [];
    for (let r = 1; r <= maxRound; r++) {
      const bracket = list
        .filter((m) => Number(m.round) === r && !m.bye_user_id)
        .map((m) => {
          const players = parseIds(m.player_ids);
          return {
            matchId: m.id,
            round: r,
            a: { id: players[0], name: names.get(players[0]!) ?? players[0] },
            b: players[1]
              ? { id: players[1], name: names.get(players[1]) ?? players[1] }
              : null,
            live: m.status === "ready",
            winnerId: m.winner_user_id,
            void: m.status === "void",
            you: user ? players.includes(user.id) : false,
          };
        });
      if (bracket.length) rounds.push({ round: r, matches: bracket });
    }
    return { format: "bracket", rounds, prizesAwarded: !!awarded };
  }

  const rows = await swissRows(db, cup, list, names, user);
  return { format: "swiss", rows, prizesAwarded: !!awarded };
}

async function swissRows(
  db: D1Database,
  cup: Cup,
  list: MatchRow[],
  names: Map<string, string>,
  user: User | null,
): Promise<{ userId: string; name: string; w: number; l: number; score: number; played: number; you: boolean; rank: number }[]> {
  const checked = await db
    .prepare(
      `SELECT user_id FROM cup_entries
       WHERE cup_id = ? AND checked_in_at IS NOT NULL AND cancelled_at IS NULL
       ORDER BY checked_in_at ASC`,
    )
    .bind(cup.id)
    .all<{ user_id: string }>();
  // `played`: wins at a real table; byes count toward score but not toward prizes.
  const stats = new Map<string, { w: number; l: number; score: number; played: number }>();
  for (const r of checked.results ?? []) stats.set(r.user_id, { w: 0, l: 0, score: 0, played: 0 });
  for (const m of list) {
    if (m.bye_user_id && stats.has(m.bye_user_id)) {
      const s = stats.get(m.bye_user_id)!;
      s.w += 1;
      s.score += 1;
    }
    if (m.status === "done" && m.winner_user_id && stats.has(m.winner_user_id) && !m.bye_user_id) {
      const s = stats.get(m.winner_user_id)!;
      s.w += 1;
      s.score += 1;
      s.played += 1;
      for (const id of parseIds(m.player_ids)) {
        if (id !== m.winner_user_id && stats.has(id)) stats.get(id)!.l += 1;
      }
    }
  }
  await namesFor(db, [...stats.keys()]).then((n) => {
    for (const [id, name] of n) names.set(id, name);
  });
  const rows = [...stats.entries()]
    .map(([id, s]) => ({
      userId: id,
      name: names.get(id) ?? id,
      w: s.w,
      l: s.l,
      score: s.score,
      played: s.played,
      you: user?.id === id,
      rank: 0,
    }))
    .sort((a, b) => b.score - a.score || b.w - a.w || a.name.localeCompare(b.name));
  rows.forEach((r, i) => {
    r.rank = i + 1;
  });
  return rows;
}

async function maybeAwardPrizes(db: D1Database, cup: Cup, now: number): Promise<void> {
  const already = await db
    .prepare(`SELECT awarded_at FROM cup_prizes WHERE cup_id = ?`)
    .bind(cup.id)
    .first<{ awarded_at: number }>();
  if (already) return;

  const r1 = await db
    .prepare(`SELECT paired_at FROM cup_rounds WHERE cup_id = ? AND round = 1`)
    .bind(cup.id)
    .first();
  if (!r1) return;

  const ready = await db
    .prepare(`SELECT COUNT(*) AS n FROM cup_matches WHERE cup_id = ? AND status = 'ready'`)
    .bind(cup.id)
    .first<{ n: number }>();
  if (Number(ready?.n ?? 0) > 0) return;

  const matches = (
    await db
      .prepare(
        `SELECT id, round, match_index, player_ids, bye_user_id, winner_user_id, status
         FROM cup_matches WHERE cup_id = ? ORDER BY round ASC, match_index ASC`,
      )
      .bind(cup.id)
      .all<MatchRow>()
  ).results ?? [];
  if (matches.length === 0) return;

  const maxRound = matches.reduce((m, r) => Math.max(m, Number(r.round)), 0);
  const last = matches.filter((m) => Number(m.round) === maxRound);
  const advancing = advanceIds(last);
  const size = tableSize(cup.game);
  // Still room for another Swiss/bracket round — wait for tryAdvance (or round cap).
  if (cup.kind === "weekly") {
    if (maxRound < WEEKLY_SWISS_ROUNDS && advancing.length >= size) return;
  } else if (advancing.length >= 2) {
    return;
  }

  const places = await prizePlaces(db, cup, matches);
  if (places.length === 0) return;

  const lock = await db
    .prepare(`INSERT OR IGNORE INTO cup_prizes (cup_id, awarded_at) VALUES (?, ?)`)
    .bind(cup.id, now)
    .run();
  if (!lock.meta.changes) return;

  const merch = cup.kind === "weekly" ? await merchCheck(db, cup.id) : null;
  for (const p of cup.prizes) {
    const userId = places[p.place - 1];
    if (!userId) continue;
    const grantKey = `cup_prize:${cup.id}:${p.place}`;
    const seen = await db
      .prepare(`SELECT 1 AS ok FROM progress_grants WHERE user_id = ? AND grant_key = ?`)
      .bind(userId, grantKey)
      .first();
    if (seen) continue;
    if (p.stars) await addStars(db, userId, p.stars, now);
    if (p.item === TITLE_CUP) await grantTitleCup(db, userId, now);
    if (merch && p.points && merch.eligible.has(userId)) {
      await addPrizePoints(db, userId, p.points, now);
      await db
        .prepare(
          `INSERT OR IGNORE INTO prize_point_log (cup_id, user_id, place, points, field, shared_ip, created_at)
           VALUES (?, ?, ?, ?, ?, ?, ?)`,
        )
        .bind(cup.id, userId, p.place, p.points, merch.field, merch.sharedIp.has(userId) ? 1 : 0, now)
        .run();
    }
    await db
      .prepare(`INSERT OR IGNORE INTO progress_grants (user_id, grant_key, created_at) VALUES (?, ?, ?)`)
      .bind(userId, grantKey, now)
      .run();
  }
  await db.prepare(`DELETE FROM cup_checkin_ips WHERE cup_id = ?`).bind(cup.id).run();
}

async function prizePlaces(db: D1Database, cup: Cup, matches: MatchRow[]): Promise<string[]> {
  if (cup.kind === "weekly") {
    const rows = await swissRows(db, cup, matches, new Map(), null);
    // A place needs at least one game won at a table (owner, 2026-12-13).
    return rows.filter((r) => r.played > 0).slice(0, 3).map((r) => r.userId);
  }
  const maxRound = matches.reduce((m, r) => Math.max(m, Number(r.round)), 0);
  const finals = matches.filter((m) => Number(m.round) === maxRound && !m.bye_user_id && m.status === "done");
  if (finals.length !== 1 || !finals[0]!.winner_user_id) return [];
  const final = finals[0]!;
  const finalPlayers = parseIds(final.player_ids);
  const champion = final.winner_user_id as string;
  const second = finalPlayers.find((id) => id !== champion) ?? null;
  const prev = matches.filter((m) => Number(m.round) === maxRound - 1 && !m.bye_user_id && m.status === "done");
  const semiLosers: string[] = [];
  for (const m of prev) {
    for (const id of parseIds(m.player_ids)) {
      if (id !== m.winner_user_id) semiLosers.push(id);
    }
  }
  const orderRows = await db
    .prepare(
      `SELECT user_id FROM cup_entries WHERE cup_id = ? AND checked_in_at IS NOT NULL
       ORDER BY checked_in_at ASC`,
    )
    .bind(cup.id)
    .all<{ user_id: string }>();
  const order = (orderRows.results ?? []).map((r) => r.user_id);
  const third = plusThird(
    finalPlayers,
    champion,
    semiLosers.filter((id) => id !== second),
    order,
  );
  return [champion, second, third].filter((id): id is string => !!id);
}

async function addStars(db: D1Database, userId: string, amount: number, now: number): Promise<void> {
  const snap = await loadProgressSnap(db, userId);
  const next = { ...snap, stars: num(snap.stars) + amount };
  await db
    .prepare(
      `INSERT INTO progress (user_id, snapshot, updated_at) VALUES (?, ?, ?)
       ON CONFLICT(user_id) DO UPDATE SET snapshot = excluded.snapshot, updated_at = excluded.updated_at`,
    )
    .bind(userId, JSON.stringify(next), now)
    .run();
}

async function grantTitleCup(db: D1Database, userId: string, now: number): Promise<void> {
  const row = await db
    .prepare(`SELECT snapshot FROM cosmetics WHERE user_id = ?`)
    .bind(userId)
    .first<{ snapshot: string }>();
  let owned: string[] = [];
  let equipped: Record<string, unknown> = {};
  if (row?.snapshot) {
    try {
      const parsed = JSON.parse(row.snapshot) as { owned?: unknown; equipped?: unknown };
      owned = Array.isArray(parsed.owned) ? parsed.owned.filter((id): id is string => typeof id === "string") : [];
      equipped =
        parsed.equipped && typeof parsed.equipped === "object"
          ? (parsed.equipped as Record<string, unknown>)
          : {};
    } catch {
      /* empty */
    }
  }
  const next = [...new Set([...owned, TITLE_CUP])];
  await db
    .prepare(
      `INSERT INTO cosmetics (user_id, snapshot, updated_at) VALUES (?, ?, ?)
       ON CONFLICT(user_id) DO UPDATE SET snapshot = excluded.snapshot, updated_at = excluded.updated_at`,
    )
    .bind(userId, JSON.stringify({ owned: next, equipped }), now)
    .run();
}

async function addPrizePoints(db: D1Database, userId: string, amount: number, now: number): Promise<void> {
  await db
    .prepare(
      `INSERT INTO prize_points (user_id, balance, updated_at) VALUES (?, ?, ?)
       ON CONFLICT(user_id) DO UPDATE SET
         balance = balance + excluded.balance,
         updated_at = excluded.updated_at`,
    )
    .bind(userId, amount, now)
    .run();
}

export async function prizePointsBalance(db: D1Database, userId: string): Promise<number> {
  const row = await db
    .prepare(`SELECT balance FROM prize_points WHERE user_id = ?`)
    .bind(userId)
    .first<{ balance: number }>();
  return Number(row?.balance ?? 0);
}

async function namesFor(db: D1Database, ids: string[]): Promise<Map<string, string>> {
  const unique = [...new Set(ids.filter(Boolean))];
  const out = new Map<string, string>();
  for (const id of unique) {
    const row = await db.prepare(`SELECT name FROM users WHERE id = ?`).bind(id).first<{ name: string }>();
    if (row?.name) out.set(id, row.name);
  }
  return out;
}

async function enterCup(db: D1Database, user: User, cup: Cup, now: number): Promise<Response> {
  if (cup.status === "ended" || cup.status === "live") return fail(400, "cup_closed");
  const existing = await loadEntry(db, cup.id, user.id);
  if (existing && existing.cancelled_at == null) return json(await enrich(db, user, cup, now));
  if (cup.kind === "plus" && !(await hasPlusAccess(db, user.id))) return fail(403, "plus_required");
  await db.prepare(
      `INSERT INTO cup_entries (cup_id, user_id, kind, entered_at, checked_in_at, cancelled_at, stars_spent)
       VALUES (?, ?, ?, ?, NULL, NULL, ?)
       ON CONFLICT(cup_id, user_id) DO UPDATE SET
         kind = excluded.kind, entered_at = excluded.entered_at, checked_in_at = NULL,
         cancelled_at = NULL, stars_spent = excluded.stars_spent`,
    ).bind(cup.id, user.id, cup.kind, now, 0).run();
  return json(await enrich(db, user, cup, now));
}

async function checkInCup(db: D1Database, user: User, cup: Cup, now: number, ip: string): Promise<Response> {
  if (cup.status !== "check_in") return fail(400, "check_in_closed");
  const entry = await loadEntry(db, cup.id, user.id);
  if (!entry || entry.cancelled_at != null) return fail(400, "not_entered");
  if (entry.checked_in_at == null) {
    await db
      .prepare(`UPDATE cup_entries SET checked_in_at = ? WHERE cup_id = ? AND user_id = ? AND cancelled_at IS NULL`)
      .bind(now, cup.id, user.id)
      .run();
  }
  if (cup.kind === "weekly" && ip) {
    await db
      .prepare(`INSERT OR REPLACE INTO cup_checkin_ips (cup_id, user_id, ip_hash) VALUES (?, ?, ?)`)
      .bind(cup.id, user.id, await ipHash(cup.id, ip))
      .run();
  }
  return json(await enrich(db, user, cup, now));
}

async function cancelCup(db: D1Database, user: User, cup: Cup, now: number): Promise<Response> {
  if (cup.status === "ended") return fail(400, "cup_closed");
  const entry = await loadEntry(db, cup.id, user.id);
  if (!entry || entry.cancelled_at != null) return fail(400, "not_entered");
  const refund = entry.stars_spent; // Legacy paid entry.
  const stmts = [
    db
      .prepare(
        `UPDATE cup_entries SET cancelled_at = ?, checked_in_at = NULL, stars_spent = stars_spent - ?
         WHERE cup_id = ? AND user_id = ? AND cancelled_at IS NULL`,
      )
      .bind(now, refund, cup.id, user.id),
  ];
  let nextStars: number | undefined;
  if (refund > 0) {
    const snap = await loadProgressSnap(db, user.id);
    nextStars = num(snap.stars) + refund;
    stmts.push(
      db
        .prepare(
          `INSERT INTO progress (user_id, snapshot, updated_at) VALUES (?, ?, ?)
           ON CONFLICT(user_id) DO UPDATE SET snapshot = excluded.snapshot, updated_at = excluded.updated_at`,
        )
        .bind(user.id, JSON.stringify({ ...snap, stars: nextStars }), now),
    );
  }
  await db.batch(stmts);
  const body = await enrich(db, user, cup, now);
  if (nextStars != null) (body as { stars?: number; refunded?: number }).stars = nextStars;
  if (refund > 0) (body as { refunded?: number }).refunded = refund;
  return json(body);
}

async function loadEntry(db: D1Database, cupId: string, userId: string): Promise<EntryRow | null> {
  return (
    (await db
      .prepare(
        `SELECT cup_id, user_id, kind, entered_at, checked_in_at, cancelled_at, stars_spent
         FROM cup_entries WHERE cup_id = ? AND user_id = ?`,
      )
      .bind(cupId, userId)
      .first<EntryRow>()) ?? null
  );
}

async function hasPlusAccess(db: D1Database, userId: string): Promise<boolean> {
  const row = await db
    .prepare(`SELECT status FROM plus WHERE user_id = ?`)
    .bind(userId)
    .first<{ status: string }>();
  return row?.status === "active" || row?.status === "grace";
}

async function loadProgressSnap(db: D1Database, userId: string): Promise<Record<string, unknown>> {
  const row = await db
    .prepare(`SELECT snapshot FROM progress WHERE user_id = ?`)
    .bind(userId)
    .first<{ snapshot: string }>();
  if (!row?.snapshot) return { totalXp: 0, stars: 0 };
  try {
    const parsed = JSON.parse(row.snapshot) as Record<string, unknown>;
    return parsed && typeof parsed === "object" ? parsed : { totalXp: 0, stars: 0 };
  } catch {
    return { totalXp: 0, stars: 0 };
  }
}

function parseIds(raw: string): string[] {
  try {
    const v = JSON.parse(raw) as unknown;
    return Array.isArray(v) ? v.filter((x): x is string => typeof x === "string") : [];
  } catch {
    return [];
  }
}

function mintCode(): string {
  const bytes = new Uint8Array(6);
  crypto.getRandomValues(bytes);
  let out = "";
  for (let i = 0; i < 6; i++) out += CODE_ALPHABET[bytes[i]! % CODE_ALPHABET.length];
  return out;
}

function num(v: unknown): number {
  const n = Number(v);
  return Number.isFinite(n) ? n : 0;
}

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json", "cache-control": "no-store" },
  });
}

function fail(status: number, error: string): Response {
  return json({ error }, status);
}
