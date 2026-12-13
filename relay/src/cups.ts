/** Cups catalogue + entry / check-in (tournaments phase 6). Pairing comes later. */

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

type CupView = Cup & {
  checkedInCount: number;
  me?: { entered: boolean; checkedIn: boolean; cancelled: boolean };
};

/** ISO week key YYYY-Www in UTC. */
export function utcWeekKey(now = Date.now()): string {
  const d = new Date(now);
  // Thursday of this week defines the ISO year/week.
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

/** Next Saturday 14:00 UTC on or after `now` (or this week's if still before end). */
function weeklyCheckInWindow(now: number): { start: number; end: number } {
  const d = new Date(now);
  const day = d.getUTCDay(); // 0 Sun … 6 Sat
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
  // Catalogue has no live bracket yet; treat post-check-in as live until next week ends.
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
  // One open Plus event per game; check-in window = next 48h from a fixed offset so the
  // catalogue is stable within a day.
  const day = Math.floor(now / 86_400_000);
  const start = day * 86_400_000 + 16 * 3_600_000; // 16:00 UTC today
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

/** `/v1/cups`, `/v1/cups/:id`, `/v1/cups/:id/enter|check-in|cancel`. */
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
  if (parts.length === 2 && (parts[1] === "enter" || parts[1] === "check-in" || parts[1] === "cancel")) {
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

async function enrich(db: D1Database, user: User | null, cup: Cup, _now: number): Promise<CupView> {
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
    };
  } else if (entry?.cancelled_at != null) {
    view.me = { entered: false, checkedIn: false, cancelled: true };
  } else {
    view.me = { entered: false, checkedIn: false, cancelled: false };
  }
  return view;
}

async function enterCup(db: D1Database, user: User, cup: Cup, now: number): Promise<Response> {
  if (cup.status === "ended" || cup.status === "live") return fail(400, "cup_closed");
  const existing = await loadEntry(db, cup.id, user.id);
  if (existing && existing.cancelled_at == null) {
    return json(await enterResponse(db, user, cup, existing, now));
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
  const entry = await loadEntry(db, cup.id, user.id);
  const body = await enterResponse(db, user, cup, entry!, now);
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
  const refreshed = await loadEntry(db, cup.id, user.id);
  return json(await enterResponse(db, user, cup, refreshed!, now));
}

async function cancelCup(db: D1Database, user: User, cup: Cup, now: number): Promise<Response> {
  if (cup.status === "ended") return fail(400, "cup_closed");
  const entry = await loadEntry(db, cup.id, user.id);
  if (!entry || entry.cancelled_at != null) return fail(400, "not_entered");
  // Stars are not refunded in v1 (mockup / Rules).
  await db
    .prepare(
      `UPDATE cup_entries SET cancelled_at = ?, checked_in_at = NULL
       WHERE cup_id = ? AND user_id = ? AND cancelled_at IS NULL`,
    )
    .bind(now, cup.id, user.id)
    .run();
  return json(await enrich(db, user, cup, now));
}

async function enterResponse(
  db: D1Database,
  user: User,
  cup: Cup,
  entry: EntryRow,
  now: number,
): Promise<CupView> {
  return enrich(db, user, cup, now).then((view) => {
    view.me = {
      entered: entry.cancelled_at == null,
      checkedIn: entry.checked_in_at != null && entry.cancelled_at == null,
      cancelled: entry.cancelled_at != null,
    };
    return view;
  });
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
