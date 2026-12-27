/**
 * Star credits (docs/decisions.md, "Stars are counted by the relay"). Phones earn stars
 * offline, so a win cannot be proven; what the relay can do is set the amounts itself and
 * cap how much one account gains. Every credit and spend is a `star_log` row, and the
 * balance stays in the progress snapshot. Amounts match shared `Progression`.
 */

export const STARS_SCHEMA = [
  // kind: daily, achievement, opening (first sign-in) or spend (negative amount).
  `CREATE TABLE IF NOT EXISTS star_log (
     id TEXT PRIMARY KEY, user_id TEXT NOT NULL, day TEXT NOT NULL, kind TEXT NOT NULL,
     amount INTEGER NOT NULL, created_at INTEGER NOT NULL)`,
  `CREATE INDEX IF NOT EXISTS star_log_user ON star_log (user_id, day)`,
];

/** 20 wins with Double stars (200), three missions, three ads and the week streak bonus. */
export const DAILY_STARS = 275;
/** Stars, plus the price of items bought as a guest, that a first sign-in may bring. */
export const OPENING_STARS = 500;
export const ACHIEVEMENT_STARS = 20;
/** All 22 achievements (two per game, play all, streak), once per account. */
const ACHIEVEMENTS_TOTAL = 22 * ACHIEVEMENT_STARS;
/** A first day with every game won once, "play all" and two more. */
const ACHIEVEMENTS_PER_DAY = 13 * ACHIEVEMENT_STARS;
const WIN_STARS = 5;
const MISSION_STARS = 10;
const AD_STARS = 10;
const AD_PER_DAY = 3;
const STREAK_DAY_STARS = 2;
const STREAK_WEEK_STARS = 15;
/** How long a phone may have been offline before a dated reward is refused. */
const LATE_DAYS = 35;
const MISSIONS_PER_DAY = 3;
const FINISH_XP = 10;
const WIN_XP = 25;
const DAY_MS = 86_400_000;

const GAMES = "congklak|ludo|ular_tangga|gaple|perang_kapal|balok|werewolf|penyusup|kata_berantai|urut_angka";
const FINISH_KEY = new RegExp(`^finish:(${GAMES}):[A-Za-z0-9-]{8,64}$`);
const DOUBLE_KEY = /^double:[A-Za-z0-9-]{8,64}$/;
const CLAIM_KEY =
  /^claim:(play_any_1|win_any_1|win_(?:congklak|ludo|ular|gaple|kapal|balok|werewolf|penyusup|kata|urut)_1|roll_six_3|clear_line_2|capture_3|play_online_1):(\d{4}-\d{2}-\d{2})$/;
const STREAK_KEY = /^streak:(\d{4}-\d{2}-\d{2})$/;
const AD_KEY = /^ad:(\d{4}-\d{2}-\d{2}):([1-9]\d?)$/;

export type Credit = { kind: "daily" | "achievement" | "opening" | "spend"; amount: number };

export interface Grant {
  xp: number;
  /** Stars that count against the day. */
  daily: number;
  achievements: number;
  /** Other grants of the same kind and player day, with the most allowed. */
  limit?: { like: string; max: number };
}

export function utcDay(now: number): string {
  return new Date(now).toISOString().slice(0, 10);
}

/**
 * The player's own calendar day is at most one ahead of the UTC day, and may be older when
 * the phone was offline. Old days pay from the day they arrive, so they do not raise its cap.
 */
function payableDay(day: string, now: number): boolean {
  const at = Date.parse(day + "T00:00:00Z");
  const today = Date.parse(utcDay(now) + "T00:00:00Z");
  return Number.isFinite(at) && at <= today + DAY_MS && at >= today - LATE_DAYS * DAY_MS;
}

/**
 * What one `progress/grant` is worth. The key says what happened; the phone's numbers only
 * tell a win from a loss and whether achievements landed on the card. Null: not a grant a
 * phone may ask for, which includes every key the relay writes itself.
 */
export function grantFor(key: string, xp: number, stars: number, now: number): Grant | null {
  if (FINISH_KEY.test(key)) {
    const won = xp >= WIN_XP;
    const base = won ? WIN_STARS : 0;
    return {
      xp: won ? WIN_XP : FINISH_XP,
      daily: Math.min(base, stars),
      achievements: Math.floor(Math.max(0, stars - base) / ACHIEVEMENT_STARS) * ACHIEVEMENT_STARS,
    };
  }
  // Doubles one result card: a win and at most three achievements.
  if (DOUBLE_KEY.test(key)) {
    return { xp: 0, daily: Math.min(stars, WIN_STARS + 3 * ACHIEVEMENT_STARS), achievements: 0 };
  }
  const claim = CLAIM_KEY.exec(key);
  if (claim && payableDay(claim[2]!, now)) {
    return { xp: 0, daily: MISSION_STARS, achievements: 0, limit: { like: `claim:%:${claim[2]}`, max: MISSIONS_PER_DAY } };
  }
  const streak = STREAK_KEY.exec(key);
  if (streak && payableDay(streak[1]!, now)) {
    const base = stars >= STREAK_WEEK_STARS ? STREAK_WEEK_STARS : STREAK_DAY_STARS;
    return {
      xp: 0, daily: base,
      achievements: Math.floor(Math.max(0, stars - base) / ACHIEVEMENT_STARS) * ACHIEVEMENT_STARS,
    };
  }
  const ad = AD_KEY.exec(key);
  if (ad && Number(ad[2]) <= AD_PER_DAY && payableDay(ad[1]!, now)) {
    return { xp: 0, daily: AD_STARS, achievements: 0 };
  }
  return null;
}

/** One consistent read: the raw snapshots and what the account may still gain. */
export interface StarBook {
  progress: string | null;
  cosmetics: string | null;
  rows: number;
  dailyLeft: number;
  achievementsLeft: number;
  openingLeft: number;
  /** First sign-in already settled for the star balance / for guest items. */
  starsOpened: boolean;
  itemsOpened: boolean;
}

export const OPENED_STARS = "opening:stars";
export const OPENED_ITEMS = "opening:items";

export async function readBook(db: D1Database, userId: string, now: number): Promise<StarBook> {
  const day = utcDay(now);
  const row = (await db.prepare(
    `SELECT
       (SELECT snapshot FROM progress WHERE user_id = ?1) AS progress,
       (SELECT snapshot FROM cosmetics WHERE user_id = ?1) AS cosmetics,
       (SELECT COUNT(*) FROM star_log WHERE user_id = ?1) AS n,
       (SELECT COALESCE(SUM(amount), 0) FROM star_log WHERE user_id = ?1 AND kind = 'daily' AND day = ?2) AS daily,
       (SELECT COALESCE(SUM(amount), 0) FROM star_log WHERE user_id = ?1 AND kind = 'achievement') AS ach,
       (SELECT COALESCE(SUM(amount), 0) FROM star_log WHERE user_id = ?1 AND kind = 'achievement' AND day = ?2) AS achDay,
       (SELECT COALESCE(SUM(amount), 0) FROM star_log WHERE user_id = ?1 AND kind = 'opening') AS opening,
       EXISTS (SELECT 1 FROM progress_grants WHERE user_id = ?1 AND grant_key = '${OPENED_STARS}') AS starsOpened,
       EXISTS (SELECT 1 FROM progress_grants WHERE user_id = ?1 AND grant_key = '${OPENED_ITEMS}') AS itemsOpened`,
  ).bind(userId, day).first<{
    progress: string | null; cosmetics: string | null; n: number;
    daily: number; ach: number; achDay: number; opening: number; starsOpened: number; itemsOpened: number;
  }>())!;
  return {
    progress: row.progress,
    cosmetics: row.cosmetics,
    rows: Number(row.n),
    dailyLeft: Math.max(0, DAILY_STARS - Number(row.daily)),
    achievementsLeft: Math.max(0, Math.min(
      ACHIEVEMENTS_TOTAL - Number(row.ach), ACHIEVEMENTS_PER_DAY - Number(row.achDay),
    )),
    openingLeft: Math.max(0, OPENING_STARS - Number(row.opening)),
    starsOpened: !!row.starsOpened,
    itemsOpened: !!row.itemsOpened,
  };
}

export interface StarWrite {
  progress?: string;
  cosmetics?: string;
  credits?: Credit[];
  /** Keys to record in `progress_grants`. */
  keys?: string[];
}

/**
 * Writes everything or nothing, and only when the account still looks like `book`. False
 * means another request got in between: read again and redo the sums. D1 runs a batch as one
 * transaction, so two requests at once can never both use the same allowance.
 */
export async function writeBook(
  db: D1Database, userId: string, book: StarBook, write: StarWrite, now: number,
): Promise<boolean> {
  const id = crypto.randomUUID();
  const credits = (write.credits ?? []).filter((c) => c.amount !== 0);
  // The first row carries the check; the rest follow it. A write without credits still
  // needs one, so it adds a marker row that is removed at the end of the same batch.
  const rows: { kind: string; amount: number }[] = credits.length ? credits : [{ kind: "marker", amount: 0 }];
  const held = "EXISTS (SELECT 1 FROM star_log WHERE id = ?)";
  const first = `${id}:0`;
  const statements = rows.map((c, i) => i === 0
    ? db.prepare(
      `INSERT INTO star_log (id, user_id, day, kind, amount, created_at)
       SELECT ?, ?, ?, ?, ?, ?
       WHERE (SELECT snapshot FROM progress WHERE user_id = ?) IS ?
         AND (SELECT snapshot FROM cosmetics WHERE user_id = ?) IS ?
         AND (SELECT COUNT(*) FROM star_log WHERE user_id = ?) = ?`,
    ).bind(first, userId, utcDay(now), c.kind, c.amount, now, userId, book.progress, userId, book.cosmetics, userId, book.rows)
    : db.prepare(
      `INSERT INTO star_log (id, user_id, day, kind, amount, created_at) SELECT ?, ?, ?, ?, ?, ? WHERE ${held}`,
    ).bind(`${id}:${i}`, userId, utcDay(now), c.kind, c.amount, now, first));
  for (const key of write.keys ?? []) {
    statements.push(db.prepare(
      `INSERT OR IGNORE INTO progress_grants (user_id, grant_key, created_at) SELECT ?, ?, ? WHERE ${held}`,
    ).bind(userId, key, now, first));
  }
  for (const table of ["progress", "cosmetics"] as const) {
    const snapshot = write[table];
    if (snapshot === undefined) continue;
    statements.push(db.prepare(
      `INSERT INTO ${table} (user_id, snapshot, updated_at) SELECT ?, ?, ? WHERE ${held}
       ON CONFLICT(user_id) DO UPDATE SET snapshot = excluded.snapshot, updated_at = excluded.updated_at`,
    ).bind(userId, snapshot, now, first));
  }
  if (!credits.length) statements.push(db.prepare("DELETE FROM star_log WHERE id = ?").bind(first));
  const results = await db.batch(statements);
  return Number(results[0]?.meta?.changes ?? 0) > 0;
}

/** Runs `step` until its write lands; a busy account gets a few tries. */
export async function settle<T>(step: () => Promise<{ done: boolean; value: T }>): Promise<T> {
  for (let i = 0; i < 6; i++) {
    const out = await step();
    if (out.done) return out.value;
  }
  throw new Error("star ledger busy");
}
