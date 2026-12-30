/**
 * App usage for the owner's admin page: `GET /v1/testers/usage` (docs/protocol.md). Totals
 * only, read from data the relay already keeps; no names, emails or account ids.
 */
import { adReport, type AdmobEnv } from "./admob";
import { logError } from "./log";
import { partnerMoney, salesReport } from "./orders";
import { testAccount } from "./users";

const DAY_MS = 24 * 60 * 60 * 1000;
/** Days in the daily lists, today included. */
export const USAGE_DAYS = 30;

/** The calendar day in Jakarta (UTC+7, no daylight saving), as YYYY-MM-DD. */
export function wibDay(now: number): string {
  return new Date(now + 7 * 60 * 60 * 1000).toISOString().slice(0, 10);
}

/** What the stats object answers on its internal `/usage` route. */
export interface GameUsage {
  online: Record<string, number>;
  played: Record<string, number>;
  /** Games counted per day, oldest first; days without games are left out. */
  days: { day: string; games: Record<string, number> }[];
  /** First day with a daily count, null before any. */
  since: string | null;
}

/** Accounts as the user list counts them: without those seen only on emulators, simulators and debug builds. */
async function accountUsage(db: D1Database, now: number) {
  const row = await db.prepare(
    `SELECT (SELECT COUNT(*) FROM users u WHERE ${testAccount("u.id")} = 0) AS total,
       COUNT(DISTINCT CASE WHEN COALESCE(last_used, created_at) > ?1 THEN user_id END) AS active7,
       COUNT(DISTINCT user_id) AS active30
     FROM sessions WHERE COALESCE(last_used, created_at) > ?2 AND ${testAccount("sessions.user_id")} = 0`,
  ).bind(now - 7 * DAY_MS, now - 30 * DAY_MS).first<{ total: number; active7: number; active30: number }>();
  const first = Date.parse(`${wibDay(now - (USAGE_DAYS - 1) * DAY_MS)}T00:00:00+07:00`);
  const created = await db.prepare(
    `SELECT date(created_at / 1000, 'unixepoch', '+7 hours') AS day, COUNT(*) AS count
     FROM users u WHERE created_at >= ?1 AND ${testAccount("u.id")} = 0 GROUP BY day ORDER BY day`,
  ).bind(first).all<{ day: string; count: number }>();
  return { total: row?.total ?? 0, active7: row?.active7 ?? 0, active30: row?.active30 ?? 0, created: created.results };
}

async function plusUsage(db: D1Database, now: number) {
  const rows = await db.prepare(
    `SELECT store, COALESCE(test, 0) = 1 AS is_test, COUNT(*) AS count FROM plus
     WHERE status IN ('active', 'grace') AND (period_end IS NULL OR period_end > ?1) GROUP BY store, is_test`,
  ).bind(now).all<{ store: string; is_test: number; count: number }>();
  const count = (store: string) => rows.results.find((r) => r.store === store && !r.is_test)?.count ?? 0;
  const test = rows.results.filter((r) => r.is_test).reduce((n, r) => n + r.count, 0);
  return { play: count("play"), apple: count("apple"), test };
}

/** A part that can't be read is null, so one failure doesn't hide the others. */
export async function usageReport(db: D1Database, games: () => Promise<GameUsage>, now = Date.now(), env: AdmobEnv = {}) {
  const part = async <T>(name: string, read: () => Promise<T>): Promise<T | null> => {
    try {
      return await read();
    } catch (e) {
      logError(`usage.${name}`, e);
      return null;
    }
  };
  const [accounts, plus, play, sales, partner, ads] = await Promise.all([
    part("accounts", () => accountUsage(db, now)),
    part("plus", () => plusUsage(db, now)),
    part("games", games),
    part("sales", () => salesReport(db)),
    part("partner", () => partnerMoney(db)),
    part("ads", () => adReport(db, env, now)),
  ]);
  return { today: wibDay(now), days: USAGE_DAYS, accounts, plus, games: play, sales, partner, ads };
}
