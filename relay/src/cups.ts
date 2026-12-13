/**
 * Cups catalogue, entry / check-in, round-1 pairing into private online rooms, and
 * standings / bracket reads (tournaments phase 6). Match results / next rounds later.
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
];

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

const WEEKLY_ENTRY_STARS = 10;
const CHECK_IN_MS = 20 * 60_000;
const CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
const PLUS_BRACKET_SIZE = 8;

export type Cup = {
  id: string;
  kind: "weekly" | "plus";
  game: string;
  title: string;
  checkInAt: number;
  checkInEnd: number;
  entryStars: number;
  prizes: { place: number; label: string }[];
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

type CupView = Cup & {
  checkedInCount: number;
  me?: {
    entered: boolean;
    checkedIn: boolean;
    cancelled: boolean;
    match?: {
      matchId: string;
      role: "host" | "guest" | "bye";
      code?: string;
      seats: number;
      round: number;
    };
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

function weeklyCheckInWindow(now: number): { start: number; end: number } {
  const d = new Date(now);
  const day = d.getUTCDay();
  const daysUntilSat = (6 - day + 7) % 7;
  const start = Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate() + daysUntilSat, 14, 0, 0);
  const end = start + CHECK_IN_MS;
  if (now > end) {
    const next = start + 7 * 86_400_000;
    return { start: next, end: next + CHECK_IN_MS };
  }
  return { start, end };
}

function statusFor(now: number, checkInAt: number, checkInEnd: number): Cup["status"] {
  if (now < checkInAt) return "upcoming";
  if (now < checkInEnd) return "check_in";
  const weekEnd = checkInAt + 7 * 86_400_000;
  if (now < weekEnd) return "live";
  return "ended";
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
    entryStars: WEEKLY_ENTRY_STARS,
    prizes: [
      { place: 1, label: "50 ★ + title_cup" },
      { place: 2, label: "25 ★" },
      { place: 3, label: "10 ★" },
    ],
    status: statusFor(now, start, end),
  };
}

export function plusCups(now = Date.now()): Cup[] {
  const day = Math.floor(now / 86_400_000);
  const start = day * 86_400_000 + 16 * 3_600_000;
  const end = start + CHECK_IN_MS;
  const checkInAt = now < end ? start : start + 86_400_000;
  const checkInEnd = checkInAt + CHECK_IN_MS;
  return GAMES.map((game) => ({
    id: `plus-${game}-${utcWeekKey(now)}`,
    kind: "plus" as const,
    game,
    title: `Plus · ${TITLES[game] ?? game}`,
    checkInAt,
    checkInEnd,
    entryStars: 0,
    prizes: [
      { place: 1, label: "100 prize points" },
      { place: 2, label: "50 prize points" },
      { place: 3, label: "25 prize points" },
    ],
    status: statusFor(now, checkInAt, checkInEnd),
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

/** Table size for a cup match (humans only). */
export function tableSize(game: string): number {
  return game === "werewolf" ? 5 : 2;
}

/** Split checked-in ids into tables + byes. Exported for unit tests. */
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

/** `/v1/cups`, `/v1/cups/:id`, `/v1/cups/:id/enter|check-in|cancel|standings`. */
export function parseCupPath(path: string): { id: string | null; action: string | null } | null {
  if (path === "/v1/cups") return { id: null, action: null };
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
  if (parts.length === 1) return { id: parts[0], action: null };
  if (
    parts.length === 2 &&
    (parts[1] === "enter" ||
      parts[1] === "check-in" ||
      parts[1] === "cancel" ||
      parts[1] === "standings")
  ) {
    return { id: parts[0], action: parts[1] };
  }
  return null;
}

export async function routeCups(
  db: D1Database,
  user: User | null,
  _request: Request,
  path: string,
  method: string,
): Promise<Response> {
  const parsed = parseCupPath(path);
  if (!parsed) return fail(404, "not_found");
  const now = Date.now();

  if (method === "GET" && parsed.id == null) {
    const cat = catalogue(now);
    return json({
      weekly: await enrich(db, user, cat.weekly, now),
      plus: await Promise.all(cat.plus.map((c) => enrich(db, user, c, now))),
    });
  }

  if (method === "GET" && parsed.id && parsed.action === "standings") {
    const cup = cupById(parsed.id, now);
    if (!cup) return fail(404, "not_found");
    await ensureRound1(db, cup, now);
    return json(await standings(db, cup, user));
  }

  if (method === "GET" && parsed.id && !parsed.action) {
    const cup = cupById(parsed.id, now);
    return cup ? json(await enrich(db, user, cup, now)) : fail(404, "not_found");
  }

  if (method === "POST" && parsed.id && parsed.action) {
    if (!user) return fail(401, "unauthorized");
    const cup = cupById(parsed.id, now);
    if (!cup) return fail(404, "not_found");
    if (parsed.action === "enter") return enterCup(db, user, cup, now);
    if (parsed.action === "check-in") return checkInCup(db, user, cup, now);
    if (parsed.action === "cancel") return cancelCup(db, user, cup, now);
  }

  return fail(405, "method_not_allowed");
}

async function enrich(db: D1Database, user: User | null, cup: Cup, now: number): Promise<CupView> {
  if (cup.status === "live" || cup.status === "ended") {
    await ensureRound1(db, cup, now);
  }
  const countRow = await db
    .prepare(
      `SELECT COUNT(*) AS n FROM cup_entries
       WHERE cup_id = ? AND checked_in_at IS NOT NULL AND cancelled_at IS NULL`,
    )
    .bind(cup.id)
    .first<{ n: number }>();
  const checkedInCount = Number(countRow?.n ?? 0);
  const view: CupView = { ...cup, checkedInCount };
  if (!user) return view;
  const entry = await loadEntry(db, cup.id, user.id);
  if (entry && entry.cancelled_at == null) {
    view.me = {
      entered: true,
      checkedIn: entry.checked_in_at != null,
      cancelled: false,
      match: await matchFor(db, cup, user.id),
    };
  } else if (entry?.cancelled_at != null) {
    view.me = { entered: false, checkedIn: false, cancelled: true };
  } else {
    view.me = { entered: false, checkedIn: false, cancelled: false };
  }
  return view;
}

async function ensureRound1(db: D1Database, cup: Cup, now: number): Promise<void> {
  if (cup.status !== "live" && cup.status !== "ended") return;
  const locked = await db
    .prepare(`SELECT paired_at FROM cup_rounds WHERE cup_id = ? AND round = 1`)
    .bind(cup.id)
    .first<{ paired_at: number }>();
  if (locked) return;

  const rows = await db
    .prepare(
      `SELECT user_id FROM cup_entries
       WHERE cup_id = ? AND checked_in_at IS NOT NULL AND cancelled_at IS NULL
       ORDER BY checked_in_at ASC, user_id ASC`,
    )
    .bind(cup.id)
    .all<{ user_id: string }>();
  let ids = (rows.results ?? []).map((r) => r.user_id);

  // Plus bracket: first N by check-in time (mockup ≤16; v1 uses 8).
  if (cup.kind === "plus") ids = ids.slice(0, PLUS_BRACKET_SIZE);

  const size = tableSize(cup.game);
  const { tables, byes } = splitTables(ids, size);
  const stmts: D1PreparedStatement[] = [
    db.prepare(`INSERT OR IGNORE INTO cup_rounds (cup_id, round, paired_at) VALUES (?, 1, ?)`).bind(
      cup.id,
      now,
    ),
  ];
  let matchIndex = 0;
  for (const table of tables) {
    const id = `m-${cup.id}-1-${matchIndex}`;
    const code = mintCode();
    const host = table[0];
    stmts.push(
      db.prepare(
        `INSERT OR IGNORE INTO cup_matches
         (id, cup_id, round, match_index, room_code, host_user_id, player_ids, bye_user_id, winner_user_id, status, created_at)
         VALUES (?, ?, 1, ?, ?, ?, ?, NULL, NULL, 'ready', ?)`,
      ).bind(id, cup.id, matchIndex, code, host, JSON.stringify(table), now),
    );
    matchIndex++;
  }
  for (const bye of byes) {
    const id = `m-${cup.id}-1-${matchIndex}`;
    stmts.push(
      db.prepare(
        `INSERT OR IGNORE INTO cup_matches
         (id, cup_id, round, match_index, room_code, host_user_id, player_ids, bye_user_id, winner_user_id, status, created_at)
         VALUES (?, ?, 1, ?, NULL, NULL, ?, ?, ?, 'done', ?)`,
      ).bind(id, cup.id, matchIndex, JSON.stringify([bye]), bye, bye, now),
    );
    matchIndex++;
  }
  await db.batch(stmts);
}

type MatchInfo = {
  matchId: string;
  role: "host" | "guest" | "bye";
  code?: string;
  seats: number;
  round: number;
};

async function matchFor(db: D1Database, cup: Cup, userId: string): Promise<MatchInfo | undefined> {
  const rows = await db
    .prepare(
      `SELECT id, round, room_code, host_user_id, player_ids, bye_user_id, status
       FROM cup_matches WHERE cup_id = ? AND round = 1`,
    )
    .bind(cup.id)
    .all<MatchRow>();
  for (const row of rows.results ?? []) {
    const players = parseIds(row.player_ids);
    if (!players.includes(userId) && row.bye_user_id !== userId) continue;
    if (row.bye_user_id === userId || (row.status === "done" && !row.room_code)) {
      return { matchId: row.id, role: "bye", seats: 1, round: Number(row.round) };
    }
    const out: MatchInfo = {
      matchId: row.id,
      role: row.host_user_id === userId ? "host" : "guest",
      seats: players.length,
      round: Number(row.round),
    };
    if (row.room_code) out.code = row.room_code;
    return out;
  }
  return undefined;
}

async function standings(
  db: D1Database,
  cup: Cup,
  user: User | null,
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

  if (cup.kind === "plus") {
    const bracket = list
      .filter((m) => Number(m.round) === 1 && !m.bye_user_id)
      .map((m) => {
        const players = parseIds(m.player_ids);
        return {
          matchId: m.id,
          a: { id: players[0], name: names.get(players[0]) ?? players[0] },
          b: players[1]
            ? { id: players[1], name: names.get(players[1]) ?? players[1] }
            : null,
          live: m.status === "ready",
          winnerId: m.winner_user_id,
          you: user ? players.includes(user.id) : false,
        };
      });
    const byeRows = list
      .filter((m) => m.bye_user_id)
      .map((m) => ({
        id: m.bye_user_id!,
        name: names.get(m.bye_user_id!) ?? m.bye_user_id!,
        you: user?.id === m.bye_user_id,
      }));
    return { format: "bracket", round: 1, matches: bracket, byes: byeRows };
  }

  // Swiss: every checked-in player; W–L from byes / winners (results come later).
  const checked = await db
    .prepare(
      `SELECT user_id FROM cup_entries
       WHERE cup_id = ? AND checked_in_at IS NOT NULL AND cancelled_at IS NULL
       ORDER BY checked_in_at ASC`,
    )
    .bind(cup.id)
    .all<{ user_id: string }>();
  const stats = new Map<string, { w: number; l: number; score: number }>();
  for (const r of checked.results ?? []) stats.set(r.user_id, { w: 0, l: 0, score: 0 });
  for (const m of list) {
    if (m.bye_user_id && stats.has(m.bye_user_id)) {
      const s = stats.get(m.bye_user_id)!;
      s.w += 1;
      s.score += 1;
    }
    if (m.winner_user_id && stats.has(m.winner_user_id) && !m.bye_user_id) {
      const s = stats.get(m.winner_user_id)!;
      s.w += 1;
      s.score += 1;
      for (const id of parseIds(m.player_ids)) {
        if (id !== m.winner_user_id && stats.has(id)) {
          stats.get(id)!.l += 1;
        }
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
      you: user?.id === id,
    }))
    .sort((a, b) => b.score - a.score || b.w - a.w || a.name.localeCompare(b.name));
  rows.forEach((r, i) => Object.assign(r, { rank: i + 1 }));
  return { format: "swiss", rows };
}

async function namesFor(db: D1Database, ids: string[]): Promise<Map<string, string>> {
  const unique = [...new Set(ids.filter(Boolean))];
  const out = new Map<string, string>();
  if (unique.length === 0) return out;
  // D1 has no easy IN bind for dynamic lists; query one-by-one is fine for cup fields.
  for (const id of unique) {
    const row = await db.prepare(`SELECT name FROM users WHERE id = ?`).bind(id).first<{ name: string }>();
    if (row?.name) out.set(id, row.name);
  }
  return out;
}

async function enterCup(db: D1Database, user: User, cup: Cup, now: number): Promise<Response> {
  if (cup.status === "ended" || cup.status === "live") return fail(400, "cup_closed");
  const existing = await loadEntry(db, cup.id, user.id);
  if (existing && existing.cancelled_at == null) {
    return json(await enrich(db, user, cup, now));
  }
  if (cup.kind === "plus") {
    if (!(await hasPlusAccess(db, user.id))) return fail(403, "plus_required");
  }
  let starsSpent = 0;
  let nextStars: number | undefined;
  let progressSnap: Record<string, unknown> | null = null;
  if (cup.kind === "weekly" && cup.entryStars > 0) {
    progressSnap = await loadProgressSnap(db, user.id);
    const stars = num(progressSnap.stars);
    if (stars < cup.entryStars) return fail(400, "insufficient_stars");
    starsSpent = cup.entryStars;
    nextStars = stars - cup.entryStars;
    progressSnap = { ...progressSnap, stars: nextStars };
  }
  const stmts = [
    db.prepare(
      `INSERT INTO cup_entries (cup_id, user_id, kind, entered_at, checked_in_at, cancelled_at, stars_spent)
       VALUES (?, ?, ?, ?, NULL, NULL, ?)
       ON CONFLICT(cup_id, user_id) DO UPDATE SET
         kind = excluded.kind,
         entered_at = excluded.entered_at,
         checked_in_at = NULL,
         cancelled_at = NULL,
         stars_spent = excluded.stars_spent`,
    ).bind(cup.id, user.id, cup.kind, now, starsSpent),
  ];
  if (progressSnap && nextStars != null) {
    stmts.push(
      db.prepare(
        `INSERT INTO progress (user_id, snapshot, updated_at) VALUES (?, ?, ?)
         ON CONFLICT(user_id) DO UPDATE SET snapshot = excluded.snapshot, updated_at = excluded.updated_at`,
      ).bind(user.id, JSON.stringify(progressSnap), now),
    );
  }
  await db.batch(stmts);
  const body = await enrich(db, user, cup, now);
  if (nextStars != null) (body as { stars?: number }).stars = nextStars;
  return json(body);
}

async function checkInCup(db: D1Database, user: User, cup: Cup, now: number): Promise<Response> {
  if (cup.status !== "check_in") return fail(400, "check_in_closed");
  const entry = await loadEntry(db, cup.id, user.id);
  if (!entry || entry.cancelled_at != null) return fail(400, "not_entered");
  if (entry.checked_in_at == null) {
    await db
      .prepare(`UPDATE cup_entries SET checked_in_at = ? WHERE cup_id = ? AND user_id = ? AND cancelled_at IS NULL`)
      .bind(now, cup.id, user.id)
      .run();
  }
  return json(await enrich(db, user, cup, now));
}

async function cancelCup(db: D1Database, user: User, cup: Cup, now: number): Promise<Response> {
  if (cup.status === "ended") return fail(400, "cup_closed");
  const entry = await loadEntry(db, cup.id, user.id);
  if (!entry || entry.cancelled_at != null) return fail(400, "not_entered");
  await db
    .prepare(
      `UPDATE cup_entries SET cancelled_at = ?, checked_in_at = NULL
       WHERE cup_id = ? AND user_id = ? AND cancelled_at IS NULL`,
    )
    .bind(now, cup.id, user.id)
    .run();
  return json(await enrich(db, user, cup, now));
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
