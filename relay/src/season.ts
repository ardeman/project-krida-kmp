/**
 * Ranked seasons are UTC calendar quarters. Same rules as
 * `shared/.../progress/Season.kt` — keep the two in step.
 */

export const SEASON_FRAME = "frame_season";
export const SEASON_TITLE = "title_top100";
export const SEASON_TOP = 100;
const DAY = 86_400_000;

export interface SeasonStatement {
  first<T>(): Promise<T | null>;
  all<T>(): Promise<{ results?: T[] }>;
  run(): Promise<{ meta?: { changes?: number } }>;
}

export interface SeasonDb {
  prepare(sql: string): { bind(...args: unknown[]): SeasonStatement };
}

/** `2026-Q4` for a UTC instant. */
export function seasonKey(epochMs: number): string {
  const [year, month] = yearMonth(epochMs);
  return `${year}-Q${Math.floor((month - 1) / 3) + 1}`;
}

/** Whole days until the next quarter, rounding up. 0 at or past the end. */
export function seasonDaysLeft(epochMs: number): number {
  const end = seasonEndsAt(epochMs);
  if (epochMs >= end) return 0;
  return Math.ceil((end - epochMs) / DAY);
}

/** UTC midnight when the quarter that contains [epochMs] ends. */
export function seasonEndsAt(epochMs: number): number {
  const [year, month] = yearMonth(epochMs);
  const nextMonth = (Math.floor((month - 1) / 3) + 1) * 3 + 1;
  return nextMonth > 12 ? epochMillis(year + 1, 1, 1) : epochMillis(year, nextMonth, 1);
}

/**
 * Grant the season frame and title to each account in the global top [top] of any
 * [games] list, then advance the clock. The first call only opens the current quarter
 * (no retroactive prize). A failed grant leaves the clock so a later request retries.
 */
export async function settleSeason(
  db: SeasonDb, now: number, games: readonly string[], top = SEASON_TOP,
): Promise<void> {
  const current = seasonKey(now);
  const row = await db.prepare("SELECT season_key FROM ranked_clock WHERE id = 1")
    .bind().first<{ season_key: string }>();
  if (!row) {
    await db.prepare(
      "INSERT INTO ranked_clock (id, season_key) VALUES (1, ?) ON CONFLICT(id) DO NOTHING",
    ).bind(current).run();
    return;
  }
  if (row.season_key === current) return;
  const closing = row.season_key;
  const winners = new Set<string>();
  for (const game of games) {
    const listed = await db.prepare(
      "SELECT user_id FROM ranked_rating WHERE game = ? ORDER BY rating DESC, user_id ASC LIMIT ?",
    ).bind(game, top).all<{ user_id: string }>();
    for (const r of listed.results ?? []) winners.add(r.user_id);
  }
  const already = await db.prepare("SELECT user_id FROM ranked_reward WHERE season_key = ?")
    .bind(closing).all<{ user_id: string }>();
  const done = new Set((already.results ?? []).map((r) => r.user_id));
  let pending = false;
  for (const userId of winners) {
    if (done.has(userId)) continue;
    if (!await grantSeasonItems(db, userId)) {
      pending = true;
      continue;
    }
    await db.prepare("INSERT OR IGNORE INTO ranked_reward (season_key, user_id) VALUES (?, ?)")
      .bind(closing, userId).run();
  }
  if (!pending) {
    await db.prepare("UPDATE ranked_clock SET season_key = ? WHERE id = 1 AND season_key = ?")
      .bind(current, closing).run();
  }
}

/** Adds the season frame and title to the cosmetics snapshot. False when the row is unreadable. */
export async function grantSeasonItems(db: SeasonDb, userId: string): Promise<boolean> {
  const row = await db.prepare("SELECT snapshot FROM cosmetics WHERE user_id = ?")
    .bind(userId).first<{ snapshot: string }>();
  let owned: string[] = [];
  let equipped: Record<string, unknown> = {};
  if (row?.snapshot) {
    try {
      const parsed = JSON.parse(row.snapshot) as { owned?: unknown; equipped?: unknown };
      if (!parsed || typeof parsed !== "object") return false;
      owned = Array.isArray(parsed.owned) ? parsed.owned.filter((id): id is string => typeof id === "string") : [];
      equipped = parsed.equipped && typeof parsed.equipped === "object" ? parsed.equipped as Record<string, unknown> : {};
    } catch {
      return false;
    }
  }
  const next = [...new Set([...owned, SEASON_FRAME, SEASON_TITLE])];
  await db.prepare(
    `INSERT INTO cosmetics (user_id, snapshot, updated_at) VALUES (?, ?, ?)
     ON CONFLICT(user_id) DO UPDATE SET snapshot = excluded.snapshot, updated_at = excluded.updated_at`,
  ).bind(userId, JSON.stringify({ owned: next, equipped }), Date.now()).run();
  return true;
}

/** Equipped season title id, or "" when the snapshot has none. */
export function equippedSeasonTitle(snapshot: string | null | undefined): string {
  if (!snapshot) return "";
  try {
    const title = (JSON.parse(snapshot) as { equipped?: { title?: unknown } }).equipped?.title;
    return title === SEASON_TITLE ? SEASON_TITLE : "";
  } catch {
    return "";
  }
}

function yearMonth(epochMs: number): [number, number] {
  const [year, month] = civil(Math.floor(epochMs / DAY));
  return [year, month];
}

function civil(days: number): [number, number, number] {
  const z = days + 719_468;
  const era = Math.floor(z >= 0 ? z / 146_097 : (z - 146_096) / 146_097);
  const doe = z - era * 146_097;
  const yoe = Math.floor((doe - Math.floor(doe / 1460) + Math.floor(doe / 36524) - Math.floor(doe / 146096)) / 365);
  const y = yoe + era * 400;
  const doy = doe - (365 * yoe + Math.floor(yoe / 4) - Math.floor(yoe / 100));
  const mp = Math.floor((5 * doy + 2) / 153);
  const day = doy - Math.floor((153 * mp + 2) / 5) + 1;
  const month = mp + (mp < 10 ? 3 : -9);
  const year = y + (month <= 2 ? 1 : 0);
  return [year, month, day];
}

function epochMillis(year: number, month: number, day: number): number {
  const y = month <= 2 ? year - 1 : year;
  const era = Math.floor(y >= 0 ? y / 400 : (y - 399) / 400);
  const yoe = y - era * 400;
  const mp = month > 2 ? month - 3 : month + 9;
  const doy = Math.floor((153 * mp + 2) / 5) + day - 1;
  const doe = yoe * 365 + Math.floor(yoe / 4) - Math.floor(yoe / 100) + doy;
  return (era * 146_097 + doe - 719_468) * DAY;
}
