/**
 * Players without an account, for the owner's list: `POST /v1/install` (docs/protocol.md). While
 * signed out, the app names itself with a random id it made for this, never one of the phone's
 * own. Signing in removes the row, so nobody is listed twice and the id is not tied to an account.
 */
import { GAMES } from "./stats";
import { isTestApp, parseDevice } from "./users";

/** Unused this long, a row is deleted (owner, 2026-12-30: 90 days, half of a session's time). */
export const INSTALL_TTL_MS = 90 * 24 * 60 * 60 * 1000;
/** With nothing new, the time of last use is written again only after this long. */
const SEEN_STEP_MS = 10 * 60 * 1000;
const MAX_GAMES = 1_000_000;
const ID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

export const INSTALLS_SCHEMA = [
  `CREATE TABLE IF NOT EXISTS installs (
     id TEXT PRIMARY KEY, created_at INTEGER NOT NULL, seen INTEGER NOT NULL, platform TEXT NOT NULL,
     model TEXT NOT NULL, os TEXT NOT NULL, app TEXT NOT NULL, games TEXT NOT NULL)`,
  "CREATE INDEX IF NOT EXISTS installs_seen ON installs (seen)",
];

/** The finished matches per known game; anything else is left out. */
function cleanGames(value: unknown): Record<string, number> {
  if (!value || typeof value !== "object") return {};
  return Object.fromEntries(Object.entries(value)
    .filter(([game, n]) => GAMES.has(game) && Number.isInteger(n) && n > 0 && n <= MAX_GAMES)
    .sort(([a], [b]) => (a < b ? -1 : 1)));
}

/** Saves or removes one app's row; false when the input is malformed. Test apps are accepted but not kept. */
export async function saveInstall(db: D1Database, input: Record<string, unknown>, deviceHeader: string | null, now = Date.now()): Promise<boolean> {
  if (typeof input.id !== "string" || !ID.test(input.id)) return false;
  if (input.gone === true) {
    await db.prepare("DELETE FROM installs WHERE id = ?").bind(input.id).run();
    return true;
  }
  const device = parseDevice(deviceHeader);
  if (!device) return false;
  if (isTestApp(device)) return true;
  await db.prepare(
    `INSERT INTO installs (id, created_at, seen, platform, model, os, app, games) VALUES (?1, ?2, ?2, ?3, ?4, ?5, ?6, ?7)
     ON CONFLICT (id) DO UPDATE SET seen = ?2, platform = ?3, model = ?4, os = ?5, app = ?6, games = ?7
     WHERE seen < ?2 - ${SEEN_STEP_MS} OR games != ?7 OR app != ?6 OR os != ?5`,
  ).bind(input.id, now, device.platform, device.model, device.os, device.app, JSON.stringify(cleanGames(input.games))).run();
  return true;
}

/** Finished matches per game from an account's progress. 0: played, before matches were counted. */
export function gamesOfProgress(snapshot: string | null | undefined): Record<string, number> {
  let progress: { matchCounts?: unknown; lifetimePlayed?: unknown } | null = null;
  try {
    progress = JSON.parse(snapshot || "null");
  } catch { /* Shown as none. */ }
  const games: Record<string, number> = {};
  if (Array.isArray(progress?.lifetimePlayed)) {
    for (const game of progress.lifetimePlayed) if (GAMES.has(game)) games[game] = 0;
  }
  if (progress?.matchCounts && typeof progress.matchCounts === "object") {
    for (const [key, n] of Object.entries(progress.matchCounts)) {
      const game = key.split(":")[0];
      if (GAMES.has(game) && Number.isInteger(n) && n > 0) games[game] = (games[game] ?? 0) + n;
    }
  }
  return games;
}

export function parseGames(text: string | null): Record<string, number> {
  try {
    return cleanGames(JSON.parse(text || "{}"));
  } catch {
    return {};
  }
}
