/**
 * Players online per game, for the counter on the home game cards. One Durable Object
 * ("global") holds the number of people connected to each room; rooms report on every join
 * and leave, and again every few minutes while their sockets talk. A room that stops
 * reporting (it hibernated with nobody talking) drops out after [STALE_MS]. Served as
 * `GET /v1/stats`, documented under "Players online" in docs/protocol.md.
 */

/** A room counts this long after its last report. */
const STALE_MS = 10 * 60_000;
/** How often a busy room reports again, well inside [STALE_MS]. */
export const STATS_REFRESH_MS = 2 * 60_000;

type Entry = { game: string; players: number; at: number };

export class Stats implements DurableObject {
  constructor(private ctx: DurableObjectState) {}

  async fetch(request: Request): Promise<Response> {
    const path = new URL(request.url).pathname;
    // Internal route, called by rooms; the /v1 router never exposes it.
    if (path === "/room") {
      const { code, game, players } = (await request.json()) as { code: string; game: string; players: number };
      if (players > 0) await this.ctx.storage.put<Entry>(`room:${code}`, { game, players, at: Date.now() });
      else await this.ctx.storage.delete(`room:${code}`);
      return Response.json({ ok: true });
    }
    const now = Date.now();
    const games: Record<string, number> = {};
    const stale: string[] = [];
    for (const [key, entry] of await this.ctx.storage.list<Entry>({ prefix: "room:" })) {
      if (now - entry.at > STALE_MS) stale.push(key);
      else games[entry.game] = (games[entry.game] ?? 0) + entry.players;
    }
    // storage.delete takes at most 128 keys at once.
    for (let i = 0; i < stale.length; i += 128) await this.ctx.storage.delete(stale.slice(i, i + 128));
    return Response.json({ games });
  }
}
