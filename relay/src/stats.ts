/**
 * Players online and games played per game, for the counters on the home game cards. One
 * Durable Object ("global") holds both.
 *
 * Online: the number of people connected to each room; rooms report on every join and leave,
 * and again every few minutes while their sockets talk. A room that stops reporting (it
 * hibernated with nobody talking) drops out after [STALE_MS]. The rooms are kept in memory and
 * read from storage only when the object wakes, so an answer costs the same storage reads with
 * ten rooms as with thousands.
 *
 * Played: a running total per game. The hosting phone sends the games it started, also
 * offline ones once it is back online; only the game id and a count, nothing about the
 * player. The same counts are also kept per day (Jakarta time, by arrival) for the owner's
 * usage view (src/usage.ts). Served as `GET /v1/stats` and `POST /v1/played`, documented under "Players online
 * and games played" in docs/protocol.md.
 */

import { USAGE_DAYS, wibDay, type GameUsage } from "./usage";

/** A room counts this long after its last report. */
const STALE_MS = 10 * 60_000;
/** How often a busy room reports again, well inside [STALE_MS]. */
export const STATS_REFRESH_MS = 2 * 60_000;

/** Games that can be counted; anything else is refused. */
export const GAMES = new Set(["congklak", "ular_tangga", "ludo", "perang_kapal", "gaple", "werewolf", "balok", "penyusup", "kata_berantai", "urut_angka"]);
/** Most games one request may add per game. */
export const PLAYED_MAX_PER_GAME = 50;
/** Most games one address may add per [PLAYED_WINDOW_MS], so the totals are hard to inflate. */
const PLAYED_PER_ADDRESS = 200;
const PLAYED_WINDOW_MS = 60 * 60_000;

/** Problems (src/log.ts) are counted in slots of this length, and kept for [PROBLEM_SLOTS]. */
const PROBLEM_SLOT_MS = 5 * 60_000;
const PROBLEM_SLOTS = 6;

type Entry = { game: string; players: number; at: number };

export class Stats implements DurableObject {
  /** Games added per address in the current window; in memory, a rough limit is enough. */
  private added = new Map<string, { count: number; since: number }>();

  /** The stored rooms, by code. Loaded on first use; every report changes both. */
  private rooms?: Map<string, Entry>;

  constructor(private ctx: DurableObjectState) {}

  private async loadRooms(): Promise<Map<string, Entry>> {
    if (!this.rooms) {
      const stored = await this.ctx.storage.list<Entry>({ prefix: "room:" });
      // Another request may have loaded them, and changed them since, during the read.
      this.rooms ??= new Map([...stored].map(([key, entry]) => [key.slice("room:".length), entry]));
    }
    return this.rooms;
  }

  async fetch(request: Request): Promise<Response> {
    const path = new URL(request.url).pathname;
    // Internal routes, called by rooms and by the Worker; the /v1 router never exposes them.
    if (path === "/room") {
      const { code, game, players } = (await request.json()) as { code: string; game: string; players: number };
      const rooms = await this.loadRooms();
      if (players > 0) {
        const entry: Entry = { game, players, at: Date.now() };
        rooms.set(code, entry);
        await this.ctx.storage.put(`room:${code}`, entry);
      } else if (rooms.delete(code)) {
        await this.ctx.storage.delete(`room:${code}`);
      }
      return Response.json({ ok: true });
    }
    if (path === "/played") return this.played(request);
    if (path === "/problems") return this.problems(Number(await request.text()) || 0);

    const now = Date.now();
    const games: Record<string, number> = {};
    const stale: string[] = [];
    const rooms = await this.loadRooms();
    for (const [code, entry] of rooms) {
      if (now - entry.at > STALE_MS) stale.push(code);
      else games[entry.game] = (games[entry.game] ?? 0) + entry.players;
    }
    for (const code of stale) rooms.delete(code);
    // storage.delete takes at most 128 keys at once. Not awaited in between, so a room that
    // reports again meanwhile is written after its delete, never before.
    await Promise.all(Array.from({ length: Math.ceil(stale.length / 128) }, (_, i) =>
      this.ctx.storage.delete(stale.slice(i * 128, (i + 1) * 128).map(code => `room:${code}`))));
    const played: Record<string, number> = {};
    for (const [key, n] of await this.ctx.storage.list<number>({ prefix: "played:" })) {
      if (n > 0) played[key.slice("played:".length)] = n;
    }
    if (path === "/usage") return Response.json(await this.usage(games, played, now));
    return Response.json({ games, played });
  }

  /** The last [USAGE_DAYS] days of games, for the owner only; the /v1 router never exposes it. */
  private async usage(online: Record<string, number>, played: Record<string, number>, now: number): Promise<GameUsage> {
    const start = `day:${wibDay(now - (USAGE_DAYS - 1) * 24 * 60 * 60_000)}`;
    const days = [...await this.ctx.storage.list<Record<string, number>>({ prefix: "day:", start })]
      .map(([key, games]) => ({ day: key.slice("day:".length), games }));
    const [first] = (await this.ctx.storage.list({ prefix: "day:", limit: 1 })).keys();
    return { online, played, days, since: first?.slice("day:".length) ?? null };
  }

  /** Adds [n] problems and answers how many there were in the last half hour. */
  private async problems(n: number): Promise<Response> {
    const slot = Math.floor(Date.now() / PROBLEM_SLOT_MS);
    const all = (await this.ctx.storage.get<[number, number][]>("problems")) ?? [];
    const slots = all.filter(([at]) => at > slot - PROBLEM_SLOTS);
    if (n > 0) {
      const last = slots.at(-1);
      if (last && last[0] === slot) last[1] += n;
      else slots.push([slot, n]);
      await this.ctx.storage.put("problems", slots);
    }
    return Response.json({ problems: slots.reduce((sum, [, count]) => sum + count, 0) });
  }

  private async played(request: Request): Promise<Response> {
    const body = (await request.json().catch(() => null)) as { games?: unknown } | null;
    const games = body?.games;
    if (!games || typeof games !== "object" || Array.isArray(games)) return new Response("bad request\n", { status: 400 });
    const entries = Object.entries(games as Record<string, unknown>);
    if (!entries.length || entries.some(([game, n]) =>
      !GAMES.has(game) || !Number.isInteger(n) || (n as number) < 1 || (n as number) > PLAYED_MAX_PER_GAME)) {
      return new Response("bad request\n", { status: 400 });
    }
    const total = entries.reduce((sum, [, n]) => sum + (n as number), 0);
    const address = request.headers.get("CF-Connecting-IP") ?? "";
    const now = Date.now();
    let window = this.added.get(address);
    if (!window || now - window.since > PLAYED_WINDOW_MS) window = { count: 0, since: now };
    if (window.count + total > PLAYED_PER_ADDRESS) return new Response("too many\n", { status: 429 });
    window.count += total;
    this.added.set(address, window);
    if (this.added.size > 10_000) {
      for (const [key, w] of this.added) if (now - w.since > PLAYED_WINDOW_MS) this.added.delete(key);
    }

    const keys = entries.map(([game]) => `played:${game}`);
    const current = await this.ctx.storage.get<number>(keys);
    const dayKey = `day:${wibDay(now)}`;
    const day = (await this.ctx.storage.get<Record<string, number>>(dayKey)) ?? {};
    for (const [game, n] of entries) day[game] = (day[game] ?? 0) + (n as number);
    await this.ctx.storage.put<unknown>({
      ...Object.fromEntries(entries.map(([game, n]) =>
        [`played:${game}`, (current.get(`played:${game}`) ?? 0) + (n as number)])),
      [dayKey]: day,
    });
    return Response.json({ ok: true });
  }
}
