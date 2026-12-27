/** Ranked ratings. Consensus of client reports; the worker does not know game rules. */

import {
  equippedSeasonTitle, seasonDaysLeft, seasonKey, settleSeason,
} from "./season";

const GAMES = new Set([
  "congklak", "ular_tangga", "ludo", "gaple", "perang_kapal", "balok", "werewolf", "penyusup", "kata_berantai", "urut_angka",
]);
const START = 1000;
const WINDOW_MS = 20_000;

export const RANKED_SCHEMA = [
  `CREATE TABLE IF NOT EXISTS ranked_rating (
     user_id TEXT NOT NULL, game TEXT NOT NULL, rating INTEGER NOT NULL,
     week_key TEXT NOT NULL, week_delta INTEGER NOT NULL,
     PRIMARY KEY (user_id, game))`,
  `CREATE TABLE IF NOT EXISTS ranked_report (
     room_id TEXT NOT NULL, user_id TEXT NOT NULL, game TEXT NOT NULL, digest TEXT NOT NULL,
     my_seat INTEGER NOT NULL, places TEXT NOT NULL, humans INTEGER NOT NULL, created_at INTEGER NOT NULL,
     PRIMARY KEY (room_id, user_id))`,
  `CREATE TABLE IF NOT EXISTS ranked_result (
     room_id TEXT PRIMARY KEY, status TEXT NOT NULL, applied_at INTEGER NOT NULL)`,
  `CREATE TABLE IF NOT EXISTS ranked_delta (
     room_id TEXT NOT NULL, user_id TEXT NOT NULL, delta INTEGER NOT NULL, rating INTEGER NOT NULL,
     PRIMARY KEY (room_id, user_id))`,
  `CREATE TABLE IF NOT EXISTS ranked_clock (
     id INTEGER PRIMARY KEY CHECK (id = 1), season_key TEXT NOT NULL)`,
  `CREATE TABLE IF NOT EXISTS ranked_reward (
     season_key TEXT NOT NULL, user_id TEXT NOT NULL,
     PRIMARY KEY (season_key, user_id))`,
];

type User = { id: string; name: string; avatar: string; picture: string | null };

export async function routeRanked(
  db: D1Database, user: User, request: Request, path: string, method: string, input: Record<string, unknown>,
): Promise<Response> {
  await settleSeason(db, Date.now(), [...GAMES]);
  if (path === "/v1/ranked" && method === "GET") return board(db, user, new URL(request.url));
  if (path === "/v1/ranked/report" && method === "POST") return report(db, user, input);
  return fail(404, "not_found");
}

async function report(db: D1Database, user: User, input: Record<string, unknown>): Promise<Response> {
  const roomId = str(input.roomId).slice(0, 8);
  const game = str(input.game);
  const mySeat = Number(input.mySeat);
  const humans = Number(input.humans);
  const places = Array.isArray(input.places) ? input.places.map((n) => Number(n)) : [];
  if (!roomId || !GAMES.has(game) || !Number.isInteger(mySeat) || mySeat < 0 || mySeat >= places.length) {
    return fail(400, "bad_request");
  }
  if (!Number.isInteger(humans) || humans < 2 || humans > 8 || places.length !== humans) return fail(400, "bad_request");
  if (places.some((p) => !Number.isInteger(p) || p < 1 || p > humans)) return fail(400, "bad_request");
  const digest = fnv(game, places);
  if (str(input.digest) !== digest) return fail(400, "bad_digest");

  const done = await db.prepare("SELECT status FROM ranked_result WHERE room_id = ?").bind(roomId).first<{ status: string }>();
  if (done) return outcome(db, user.id, roomId, game, done.status);

  const now = Date.now();
  await db.prepare(
    `INSERT INTO ranked_report (room_id, user_id, game, digest, my_seat, places, humans, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?)
     ON CONFLICT(room_id, user_id) DO UPDATE SET
       game = excluded.game, digest = excluded.digest, my_seat = excluded.my_seat,
       places = excluded.places, humans = excluded.humans, created_at = excluded.created_at`,
  ).bind(roomId, user.id, game, digest, mySeat, JSON.stringify(places), humans, now).run();

  const rows = await db.prepare(
    "SELECT user_id, game, digest, my_seat, places, humans, created_at FROM ranked_report WHERE room_id = ?",
  ).bind(roomId).all<{ user_id: string; game: string; digest: string; my_seat: number; places: string; humans: number; created_at: number }>();
  const reports = (rows.results ?? []).map((r) => ({
    ...r,
    my_seat: Number(r.my_seat),
    humans: Number(r.humans),
    created_at: Number(r.created_at),
  }));
  const firstAt = Math.min(...reports.map((r) => r.created_at));
  const agreed = reports.every((r) => r.digest === digest && r.places === JSON.stringify(places) && r.humans === humans && r.game === game);
  if (!agreed) {
    await finish(db, roomId, "disputed");
    return outcome(db, user.id, roomId, game, "disputed");
  }
  const seats = new Set(reports.map((r) => r.my_seat));
  if (seats.size !== reports.length) {
    await finish(db, roomId, "disputed");
    return outcome(db, user.id, roomId, game, "disputed");
  }
  if (reports.length < humans) {
    if (now - firstAt > WINDOW_MS) {
      await finish(db, roomId, "expired");
      return outcome(db, user.id, roomId, game, "expired");
    }
    return json({ status: "pending" });
  }

  const ratings = await Promise.all(reports.map(async (r) => ratingOf(db, r.user_id, game)));
  const ordered = reports.map((r) => r.my_seat).sort((a, b) => a - b);
  const bySeat = new Map(reports.map((r, i) => [r.my_seat, { userId: r.user_id, rating: ratings[i] }]));
  const seatRatings = ordered.map((seat) => bySeat.get(seat)!.rating);
  const seatPlaces = ordered.map((seat) => places[seat]);
  const deltas = elo(seatRatings, seatPlaces);
  const week = isoWeek(now);
  const applied: { userId: string; delta: number; rating: number }[] = [];
  for (let i = 0; i < ordered.length; i++) {
    const seat = ordered[i];
    const who = bySeat.get(seat)!;
    const next = Math.max(0, who.rating + deltas[i]);
    const row = await db.prepare(
      "SELECT week_key, week_delta FROM ranked_rating WHERE user_id = ? AND game = ?",
    ).bind(who.userId, game).first<{ week_key: string; week_delta: number }>();
    const weekDelta = (row?.week_key === week ? row.week_delta : 0) + deltas[i];
    applied.push({ userId: who.userId, delta: deltas[i], rating: next });
    await db.batch([
      db.prepare(
        `INSERT INTO ranked_rating (user_id, game, rating, week_key, week_delta) VALUES (?, ?, ?, ?, ?)
         ON CONFLICT(user_id, game) DO UPDATE SET rating = excluded.rating, week_key = excluded.week_key, week_delta = excluded.week_delta`,
      ).bind(who.userId, game, next, week, weekDelta),
      db.prepare(
        "INSERT INTO ranked_delta (room_id, user_id, delta, rating) VALUES (?, ?, ?, ?)",
      ).bind(roomId, who.userId, deltas[i], next),
    ]);
  }
  await finish(db, roomId, "applied");
  const mine = applied.find((a) => a.userId === user.id)!;
  return json({ status: "applied", rating: mine.rating, delta: mine.delta, tier: tier(mine.rating) });
}

async function outcome(db: D1Database, userId: string, roomId: string, game: string, status: string): Promise<Response> {
  if (status !== "applied") return json({ status });
  const row = await db.prepare(
    "SELECT delta, rating FROM ranked_delta WHERE room_id = ? AND user_id = ?",
  ).bind(roomId, userId).first<{ delta: number; rating: number }>();
  if (!row) return json({ status: "pending" });
  return json({ status: "applied", rating: row.rating, delta: row.delta, tier: tier(row.rating) });
}

async function finish(db: D1Database, roomId: string, status: string): Promise<void> {
  await db.prepare(
    "INSERT OR IGNORE INTO ranked_result (room_id, status, applied_at) VALUES (?, ?, ?)",
  ).bind(roomId, status, Date.now()).run();
}

async function ratingOf(db: D1Database, userId: string, game: string): Promise<number> {
  const row = await db.prepare(
    "SELECT rating FROM ranked_rating WHERE user_id = ? AND game = ?",
  ).bind(userId, game).first<{ rating: number }>();
  return row?.rating ?? START;
}

async function board(db: D1Database, user: User, url: URL): Promise<Response> {
  const game = url.searchParams.get("game") ?? "";
  const scope = url.searchParams.get("scope") === "friends" ? "friends" : "global";
  const period = url.searchParams.get("period") === "week" ? "week" : "season";
  if (!GAMES.has(game)) return fail(400, "bad_request");
  const week = isoWeek(Date.now());
  const score = period === "week" ? "CASE WHEN r.week_key = ? THEN r.week_delta ELSE 0 END" : "r.rating";
  const friend = scope === "friends"
    ? "AND (r.user_id = ? OR r.user_id IN (SELECT b FROM friends WHERE a = ? UNION SELECT a FROM friends WHERE b = ?))"
    : "";
  const binds: (string | number)[] = period === "week" ? [week, game] : [game];
  if (scope === "friends") binds.push(user.id, user.id, user.id);
  const listed = await db.prepare(
    `SELECT r.user_id AS id, u.name AS name, u.avatar AS avatar, u.picture AS picture, r.rating AS rating,
            ${score} AS score,
            CASE WHEN EXISTS (SELECT 1 FROM ranked_reward w WHERE w.user_id = r.user_id)
              THEN c.snapshot END AS cosmetics
     FROM ranked_rating r JOIN users u ON u.id = r.user_id
     LEFT JOIN cosmetics c ON c.user_id = r.user_id
     WHERE r.game = ? ${friend}
     ORDER BY score DESC, u.name ASC
     LIMIT 50`,
  ).bind(...binds).all<{ id: string; name: string; avatar: string; picture: string | null; rating: number; score: number; cosmetics: string | null }>();
  const rows = (listed.results ?? []).map((row, i) => ({
    place: i + 1,
    name: row.name,
    avatar: row.avatar || row.picture || "",
    rating: row.rating,
    score: row.score,
    tier: tier(row.rating),
    title: equippedSeasonTitle(row.cosmetics),
    you: row.id === user.id,
  }));
  const mine = rows.find((row) => row.you) ?? null;
  let you = mine;
  if (!you) {
    const rating = await ratingOf(db, user.id, game);
    const cos = await db.prepare(
      "SELECT snapshot FROM cosmetics WHERE user_id = ?1 AND EXISTS (SELECT 1 FROM ranked_reward WHERE user_id = ?1)",
    ).bind(user.id).first<{ snapshot: string }>();
    you = {
      place: 0, name: user.name, avatar: user.avatar || user.picture || "", rating,
      score: period === "week" ? 0 : rating, tier: tier(rating),
      title: equippedSeasonTitle(cos?.snapshot), you: true,
    };
  }
  const now = Date.now();
  return json({
    game, scope, period, you, rows,
    seasonKey: seasonKey(now), daysLeft: seasonDaysLeft(now),
  });
}

function elo(ratings: number[], places: number[]): number[] {
  const n = ratings.length;
  return ratings.map((rating, i) => {
    let sum = 0;
    for (let j = 0; j < n; j++) if (i !== j) {
      const score = places[i] < places[j] ? 1 : places[i] > places[j] ? 0 : 0.5;
      const expected = 1 / (1 + 10 ** ((ratings[j] - rating) / 400));
      sum += (32 / (n - 1)) * (score - expected);
    }
    return Math.round(sum);
  });
}

function fnv(game: string, places: number[]): string {
  const canonical = `${game}:${places.join(",")}`;
  let hash = 2166136261;
  for (const ch of canonical) {
    hash ^= ch.codePointAt(0)!;
    hash = Math.imul(hash, 16777619);
  }
  return (hash >>> 0).toString(16).padStart(8, "0");
}

function tier(rating: number): string {
  if (rating >= 1500) return "master";
  if (rating >= 1300) return "gold";
  if (rating >= 1100) return "silver";
  return "bronze";
}

function isoWeek(now: number): string {
  const date = new Date(now);
  const utc = new Date(Date.UTC(date.getUTCFullYear(), date.getUTCMonth(), date.getUTCDate()));
  const day = utc.getUTCDay() || 7;
  utc.setUTCDate(utc.getUTCDate() + 4 - day);
  const yearStart = new Date(Date.UTC(utc.getUTCFullYear(), 0, 1));
  const week = Math.ceil(((utc.getTime() - yearStart.getTime()) / 86400000 + 1) / 7);
  return `${utc.getUTCFullYear()}-W${String(week).padStart(2, "0")}`;
}

function str(v: unknown): string {
  return typeof v === "string" ? v : "";
}

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
}

function fail(status: number, error: string): Response {
  return json({ error }, status);
}
