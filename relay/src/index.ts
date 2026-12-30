import { GroupMatchmaker, usualSeats, validSeats } from "./group-matchmaker";
import { Inbox } from "./inbox";
import { cleanUpAccounts, handleAccounts } from "./accounts";
import { cleanUpTesters, handleTesters } from "./testers";
import { STATS_REFRESH_MS, Stats } from "./stats";
import { checkLimits, type LimitsEnv } from "./limits";
import { logError, logFailure, logThrows, route, takeProblems } from "./log";
/**
 * Krida online relay: one Durable Object per room forwards bytes between the host phone
 * and up to seven guest sockets (eight players for Werewolf, Penyusup and Kata Berantai). It knows no game rules; the
 * host stays authoritative.
 * Framing is documented under "Online relay" in docs/protocol.md.
 * 
 * Also includes a matchmaker Durable Object per game and player count, which queues players
 * for quick match and assigns a room code to the first player (host).
 */

export interface Env extends LimitsEnv {
  ROOMS: DurableObjectNamespace;
  MATCHMAKERS: DurableObjectNamespace;
  GROUP_MATCHMAKERS: DurableObjectNamespace;
  /** One invites inbox per account (src/inbox.ts). */
  INBOXES: DurableObjectNamespace;
  /** Players online per game (src/stats.ts). */
  STATS: DurableObjectNamespace;
  /** Accounts (src/accounts.ts). Optional so the relay still serves rooms without them. */
  DB?: D1Database;
  GOOGLE_CLIENT_ID?: string;
  GOOGLE_CLIENT_SECRET?: string;
  APPLE_BUNDLE_ID?: string;
  /** Services ID for Sign in with Apple on the merch website; unset turns the web button off. */
  APPLE_SERVICES_ID?: string;
  /** Sign in with Apple key, only used to revoke access when an account is deleted. */
  APPLE_TEAM_ID?: string;
  APPLE_KEY_ID?: string;
  APPLE_PRIVATE_KEY?: string;
  /** APNs key for invite notifications (src/push.ts); uses APPLE_TEAM_ID too. */
  APNS_KEY_ID?: string;
  APNS_PRIVATE_KEY?: string;
  /** Test overrides for the provider endpoints (scripts/smoke-accounts.mjs). */
  APPLE_JWKS_URL?: string;
  GOOGLE_TOKEN_URL?: string;
  APNS_URL?: string;
  /** Test override for how long an unused session lasts, in ms. */
  SESSION_TTL_MS?: string;
  /** Play package for Plus subscription verification (src/plus.ts). */
  PLAY_PACKAGE_NAME?: string;
  /** Google Play service account JSON (Android Publisher). */
  PLAY_SERVICE_ACCOUNT_JSON?: string;
  PLAY_RTDN_PUSH_EMAIL?: string;
  PLAY_RTDN_AUDIENCE?: string;
  APPLE_APP_ID?: string;
  /** App Store Connect API key for IAP / Server Notifications (src/plus.ts). */
  APPLE_IAP_ISSUER_ID?: string;
  APPLE_IAP_KEY_ID?: string;
  APPLE_IAP_PRIVATE_KEY?: string;
  /** Tester ledger (src/testers.ts). Password is a secret. */
  OWNER_EMAIL?: string;
  OWNER_PASSWORD?: string;
  PARTNER_PAYOUT_KEY?: string;
  ADMIN_TOKEN?: string;
  MERCH_ENABLED?: string;
  EMAIL_FROM?: string;
  SITE_ORIGIN?: string;
  EMAIL?: { send(message: unknown): Promise<unknown> };
}

/** Same alphabet as RoomCode in shared/; online codes are 6 chars. */
const CODE_RE = /^[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{6}$/;
const KEY_RE = /^[A-Za-z0-9_-]{16,64}$/;

const KIND_DATA = 0x01;
const KIND_CONNECTED = 0x02;
const KIND_DISCONNECTED = 0x03;
const KIND_KICK = 0x04;

const BROADCAST = 0;
const HOST_PEER = 0;

/** Host + guests; Werewolf, Penyusup and Kata Berantai allow 8 players so up to 7 guest sockets. */
const MAX_GUESTS = 7;
const MAX_MESSAGE = 64 * 1024;
/** How long a room waits for its host to come back (the protocol's reconnect grace). */
const HOST_GRACE_MS = 60_000;

/** Token bucket per socket: bursts of 50 messages, 20 per second sustained. */
const RATE_BURST = 50;
const RATE_PER_SEC = 20;

const CLOSE = {
  badRequest: 4000,
  roomTaken: 4001,
  noRoom: 4004,
  kicked: 4008,
  full: 4009,
  hostGone: 4010,
  replaced: 4011,
  tooLarge: 4013,
  rateLimited: 4029,
} as const;

export default {
  async scheduled(_controller: ScheduledController, env: Env): Promise<void> {
    try {
      await cleanUpAccounts(env);
      await cleanUpTesters(env);
    } catch (e) {
      logError("cron", e);
      throw e;
    } finally {
      await countProblems(env);
    }
  },

  async fetch(request: Request, env: Env, ctx?: ExecutionContext): Promise<Response> {
    const url = new URL(request.url);
    const where = `${request.method} ${route(url.pathname)}`;
    try {
      const allowed = await checkLimits(request, env, url.pathname);
      if (allowed instanceof Response) return allowed;
      const response = await serve(allowed, env, url);
      if (response.status >= 500) logFailure(where, response.status);
      return response;
    } catch (e) {
      logError(where, e);
      return Response.json({ error: "failed" }, { status: 500 });
    } finally {
      ctx?.waitUntil(countProblems(env));
    }
  },
} satisfies ExportedHandler<Env>;

/** Adds the problems logged here to the shared count. Never throws: it runs while things break. */
async function countProblems(env: Env): Promise<void> {
  const n = takeProblems();
  if (!n) return;
  await problems(env, n).catch(() => undefined);
}

/** Problems of the last half hour, after adding [n]. */
async function problems(env: Env, n = 0): Promise<number> {
  const answer = await env.STATS.get(env.STATS.idFromName("global"))
    .fetch(new Request("https://internal/problems", { method: "POST", body: String(n) }));
  return ((await answer.json()) as { problems: number }).problems;
}

/**
 * For the watch that mails the owner (.github/workflows/relay-watch.yml): 200 when the
 * database and the Durable Objects answer, with the number of recent problems; else 503.
 */
async function health(env: Env): Promise<Response> {
  const [db, recent] = await Promise.allSettled([env.DB?.prepare("SELECT COUNT(*) FROM sqlite_master").run(), problems(env)]);
  const ok = db.status === "fulfilled" && recent.status === "fulfilled";
  return Response.json({
    ok, database: db.status === "fulfilled", objects: recent.status === "fulfilled",
    problems: recent.status === "fulfilled" ? recent.value : null,
  }, { status: ok ? 200 : 503, headers: { "Cache-Control": "no-store" } });
}

/**
 * Account routes the site and the browser game may call, and the count of games played. They may read
 * the account and its Plus status, and change its name and avatar; deleting it and buying Plus
 * stay in the apps.
 */
function siteMayUse(request: Request, path: string): boolean {
  const method = request.method === "OPTIONS"
    ? request.headers.get("Access-Control-Request-Method") ?? "GET" : request.method;
  if (path === "/v1/me") return method === "GET" || method === "PATCH";
  if (path === "/v1/plus") return method === "GET";
  if (path === "/v1/plus/trial" || path === "/v1/played") return method === "POST";
  return ["/v1/merch", "/v1/auth/exchange", "/v1/auth/signout", "/v1/invites"].includes(path) ||
    ["/v1/progress", "/v1/cosmetics", "/v1/friends", "/v1/ranked", "/v1/cups"].some((p) => path === p || path.startsWith(p + "/"));
}

async function serve(request: Request, env: Env, url: URL): Promise<Response> {
  if (url.pathname === "/") return new Response("krida relay\n");
  if (url.pathname === "/v1/health" && request.method === "GET") return health(env);

  const web = request.headers.get("Origin") === "https://krida.ardeman.com" && siteMayUse(request, url.pathname);
  const forSite = (response: Response) => {
    if (!web) return response;
    response.headers.set("Access-Control-Allow-Origin", "https://krida.ardeman.com");
    response.headers.set("Access-Control-Allow-Headers", "Authorization, Content-Type");
    response.headers.set("Access-Control-Allow-Methods", "GET, POST, PATCH, DELETE");
    response.headers.set("Vary", "Origin");
    return response;
  };
  const account = web && request.method === "OPTIONS" ? new Response(null, { status: 204 })
    : await handleAccounts(request, env, url);
  if (account) return forSite(account);
  const tester = await handleTesters(request, env, url);
  if (tester) return tester;

  if (url.pathname === "/v1/stats" && request.method === "GET") {
    const stats = await env.STATS.get(env.STATS.idFromName("global")).fetch(new Request("https://internal/"));
    return new Response(stats.body, {
      headers: { "Content-Type": "application/json", "Cache-Control": "public, max-age=30" },
    });
  }
  if (url.pathname === "/v1/played" && request.method === "POST") {
    const body = await request.text();
    if (body.length > 1024) return new Response("too large\n", { status: 413 });
    const counted = await env.STATS.get(env.STATS.idFromName("global")).fetch(new Request("https://internal/played", {
      method: "POST", body, headers: { "CF-Connecting-IP": request.headers.get("CF-Connecting-IP") ?? "" },
    }));
    return forSite(new Response(counted.body, counted)); // A copy, as a fetched answer's headers can't be changed.
  }

  const matchRoomsMatch = url.pathname.match(/^\/v1\/match\/([^/]+)\/(\d+)$/);
  if (matchRoomsMatch) {
    const game = matchRoomsMatch[1];
    const playerCount = parseInt(matchRoomsMatch[2], 10);
    if (url.searchParams.get("flow") === "group") {
      if (!validSeats(game, playerCount)) {
        return new Response("invalid game or player count\n", { status: 400 });
      }
      // Searches that take any size share one queue per game.
      const queue = url.searchParams.get("any") === "1" ? usualSeats(game) : playerCount;
      return env.GROUP_MATCHMAKERS.get(env.GROUP_MATCHMAKERS.idFromName(`${game}/${queue}`)).fetch(request);
    }
    if (!/^[a-z][a-z0-9_]*$/.test(game) || playerCount < 1 || playerCount > 8) {
      return new Response("invalid game or player count\n", { status: 400 });
    }
    return env.MATCHMAKERS.get(env.MATCHMAKERS.idFromName(`${game}/${playerCount}`)).fetch(request);
  }

  const match = url.pathname.match(/^\/v1\/rooms\/([^/]+)$/);
  if (!match) return new Response("not found\n", { status: 404 });
  if (request.headers.get("Upgrade") !== "websocket") {
    return new Response("expected websocket\n", { status: 426 });
  }
  const code = match[1];
  const role = url.searchParams.get("role");
  if (!CODE_RE.test(code)) return rejectSocket(CLOSE.badRequest, "bad code");
  if (role !== "host" && role !== "guest") return rejectSocket(CLOSE.badRequest, "bad role");
  if (role === "host" && !KEY_RE.test(url.searchParams.get("key") ?? "")) {
    return rejectSocket(CLOSE.badRequest, "bad key");
  }
  return env.ROOMS.get(env.ROOMS.idFromName(code)).fetch(request);
}

type Attachment = { role: "host" } | { role: "guest"; id: number };
type RoomListing = { code: string; game: string; seats: number; public: boolean; ranked?: boolean; started: boolean; bots: number };
type Reservation = { token: string; expires: number };
/** An invite the host sent from this room: [to] is the invited account. */
type RoomInvite = { id: string; to: string; expires: number };
/** Same as INVITE_MS in src/inbox.ts. */
const INVITE_MS = 2 * 60_000;


interface Bucket {
  tokens: number;
  at: number;
}

export class Room implements DurableObject {
  /** In memory only; resets when the object hibernates, which is fine for a rate limit. */
  private buckets = new Map<WebSocket, Bucket>();
  /** When the player count last went to the stats object; in memory, like the buckets. */
  private reportedAt = 0;

  constructor(
    private ctx: DurableObjectState,
    private env: Env,
  ) {}

  async fetch(request: Request): Promise<Response> {
    return this.ctx.blockConcurrencyWhile(async () => {
      const url = new URL(request.url);
      // Internal DO routes are never exposed by the Worker's /v1 router.
      if (url.pathname === "/reserve") return this.reserve(await request.json());
      if (url.pathname === "/release") {
        const { tokens } = await request.json() as { tokens: string[] };
        const reservations = await this.reservations();
        await this.ctx.storage.put("reservations", reservations.filter(r => !tokens.includes(r.token)));
        return Response.json({ ok: true });
      }
      if (url.pathname === "/invite") return this.invite(await request.json());
      return url.searchParams.get("role") === "host"
        ? this.acceptHost(url.searchParams.get("key")!, url)
        : this.acceptGuest(url.searchParams.get("reservation"));
    });
  }

  private async reservations(): Promise<Reservation[]> {
    return ((await this.ctx.storage.get<Reservation[]>("reservations")) ?? []).filter(r => r.expires > Date.now());
  }

  private async reserve(body: unknown): Promise<Response> {
    const { game, seats, count, ranked } = body as { game: string; seats?: number; count: number; ranked?: boolean };
    const room = await this.ctx.storage.get<RoomListing>("listing");
    const reservations = await this.reservations();
    if (!room || !room.public || room.started || !this.hosts().length || room.game !== game || (seats !== undefined && room.seats !== seats) ||
        (room.ranked === true) !== (ranked === true) ||
        !Number.isInteger(count) || count < 1 || 1 + room.bots + this.guests().length + reservations.length + count > room.seats) {
      return Response.json({ tokens: [] });
    }
    const added = Array.from({ length: count }, () => ({ token: crypto.randomUUID(), expires: Date.now() + 15_000 }));
    await this.ctx.storage.put("reservations", [...reservations, ...added]);
    return Response.json({ tokens: added.map(r => r.token), seats: room.seats });
  }

  /**
   * The host invites a friend (POST /v1/invites): checks the caller holds the host key and a
   * seat is open, and remembers the invite so it can be ended when the room shuts.
   */
  private async invite(body: unknown): Promise<Response> {
    const { key, id, to } = body as { key: string; id: string; to: string };
    const stored = await this.ctx.storage.get<string>("hostKey");
    const room = await this.ctx.storage.get<RoomListing>("listing");
    if (stored === undefined || !room) return Response.json({ error: "room_closed" });
    if (stored !== key) return Response.json({ error: "not_host" });
    const players = 1 + room.bots + this.guests().length;
    if (room.started || !this.hosts().length || players + (await this.reservations()).length >= room.seats) {
      return Response.json({ error: "room_closed" });
    }
    const now = Date.now();
    const invites = ((await this.ctx.storage.get<RoomInvite[]>("invites")) ?? []).filter(i => i.expires > now);
    if (invites.some(i => i.to === to)) return Response.json({ error: "already_invited" });
    await this.ctx.storage.put("invites", [...invites, { id, to, expires: now + INVITE_MS }]);
    return Response.json({ game: room.game, seats: room.seats, players });
  }

  /** Ends the room's open invites once it started or filled, or ([force]) when it closes. */
  private async endInvites(force = false): Promise<void> {
    const invites = await this.ctx.storage.get<RoomInvite[]>("invites");
    if (!invites?.length) return;
    if (!force) {
      const room = await this.ctx.storage.get<RoomListing>("listing");
      if (room && !room.started && 1 + room.bots + this.guests().length < room.seats) return;
    }
    await this.ctx.storage.delete("invites");
    const now = Date.now();
    await Promise.all(invites.filter(i => i.expires > now).map(i =>
      this.env.INBOXES.get(this.env.INBOXES.idFromName(i.to)).fetch(new Request("https://internal/end", {
        method: "POST", body: JSON.stringify({ id: i.id }),
      })).catch((e) => logError("Room.endInvites", e)),
    ));
  }

  private async publish(): Promise<void> {
    const room = await this.ctx.storage.get<RoomListing>("listing");
    if (!room) return;
    const available = room.public && !room.started && this.hosts().length > 0;
    // Listed under its own size, and in the queue of searches that take any size.
    await Promise.all([...new Set([room.seats, usualSeats(room.game)])].map(seats =>
      this.env.GROUP_MATCHMAKERS.get(this.env.GROUP_MATCHMAKERS.idFromName(`${room.game}/${seats}`))
        .fetch(new Request("https://internal/public-room", {
          method: "POST", body: JSON.stringify({ code: room.code, available, ranked: room.ranked === true }),
        }))));
  }

  /** Tells the stats object how many people are connected, leaving out [except] (closing). */
  private async report(except?: WebSocket, gone = false): Promise<void> {
    const room = await this.ctx.storage.get<RoomListing>("listing");
    if (!room) return;
    this.reportedAt = Date.now();
    const players = gone ? 0 : this.hosts(except).length + this.guests(except).length;
    await this.env.STATS.get(this.env.STATS.idFromName("global")).fetch(new Request("https://internal/room", {
      method: "POST", body: JSON.stringify({ code: room.code, game: room.game, players }),
    })).catch((e) => logError("Room.report", e));
  }

  private async acceptHost(key: string, url: URL): Promise<Response> {
    const stored = await this.ctx.storage.get<string>("hostKey");
    if (stored !== undefined && stored !== key) return rejectSocket(CLOSE.roomTaken, "room taken");
    if (stored === undefined) {
      const game = url.searchParams.get("game");
      const seats = Number(url.searchParams.get("seats"));
      if (game !== null && !validSeats(game, seats)) {
        return rejectSocket(CLOSE.badRequest, "bad room setup");
      }
      await this.ctx.storage.put("hostKey", key);
      if (game !== null) await this.ctx.storage.put("listing", {
        code: url.pathname.split("/").pop()!, game, seats, public: url.searchParams.get("public") === "1",
        ranked: url.searchParams.get("ranked") === "1", started: false, bots: 0,
      } satisfies RoomListing);
    }

    // A host reconnecting before its old socket timed out takes over from it.
    for (const old of this.hosts()) closeQuietly(old, CLOSE.replaced, "replaced");

    const [client, server] = pair();
    this.ctx.acceptWebSocket(server, ["host"]);
    server.serializeAttachment({ role: "host" } satisfies Attachment);
    await this.ctx.storage.deleteAlarm();

    for (const guest of this.guests()) {
      sendQuietly(server, frame(KIND_CONNECTED, guestId(guest)));
      sendQuietly(guest, frame(KIND_CONNECTED, HOST_PEER));
    }
    await this.publish();
    await this.report();
    return new Response(null, { status: 101, webSocket: client });
  }

  private async acceptGuest(reservation: string | null): Promise<Response> {
    if ((await this.ctx.storage.get<string>("hostKey")) === undefined) {
      return rejectSocket(CLOSE.noRoom, "no such room");
    }
    const guests = this.guests();
    const room = await this.ctx.storage.get<RoomListing>("listing");
    const reservations = await this.reservations();
    const held = reservation && reservations.find(r => r.token === reservation);
    if (reservation && (!held || !room?.public || room.started || !this.hosts().length)) return rejectSocket(CLOSE.full, "reservation expired");
    // A running game's reconnects still go through the host's rejoin-token validation.
    if (room && !room.started && 1 + room.bots + guests.length + reservations.length - (held ? 1 : 0) >= room.seats) {
      return rejectSocket(CLOSE.full, "room full");
    }
    if (held) await this.ctx.storage.put("reservations", reservations.filter(r => r.token !== reservation));
    if (guests.length >= MAX_GUESTS) return rejectSocket(CLOSE.full, "room full");

    const id = await this.nextGuestId(new Set(guests.map(guestId)));
    const [client, server] = pair();
    this.ctx.acceptWebSocket(server, ["guest"]);
    server.serializeAttachment({ role: "guest", id } satisfies Attachment);

    const hosts = this.hosts();
    for (const host of hosts) sendQuietly(host, frame(KIND_CONNECTED, id));
    if (hosts.length > 0) sendQuietly(server, frame(KIND_CONNECTED, HOST_PEER));
    await this.endInvites();
    await this.report();
    return new Response(null, { status: 101, webSocket: client });
  }

  /** Ids 1..255, counting up so a fresh guest never reuses the id of one that just left. */
  private async nextGuestId(inUse: Set<number>): Promise<number> {
    let id = (await this.ctx.storage.get<number>("nextId")) ?? 1;
    while (inUse.has(id)) id = (id % 255) + 1;
    await this.ctx.storage.put("nextId", (id % 255) + 1);
    return id;
  }

  async webSocketMessage(ws: WebSocket, message: string | ArrayBuffer): Promise<void> {
    return this.ctx.blockConcurrencyWhile(() => this.message(ws, message));
  }

  private async message(ws: WebSocket, message: string | ArrayBuffer): Promise<void> {
    if (typeof message === "string") return closeQuietly(ws, CLOSE.badRequest, "binary frames only");
    if (message.byteLength > MAX_MESSAGE) return closeQuietly(ws, CLOSE.tooLarge, "message too large");
    if (!this.allow(ws)) return closeQuietly(ws, CLOSE.rateLimited, "rate limited");

    if (Date.now() - this.reportedAt > STATS_REFRESH_MS) await this.report();

    const bytes = new Uint8Array(message);
    if (bytes.length < 2) return;
    const kind = bytes[0];
    const peer = bytes[1];
    const att = ws.deserializeAttachment() as Attachment;

    if (att.role === "guest") {
      if (kind !== KIND_DATA) return;
      for (const host of this.hosts()) sendQuietly(host, frame(KIND_DATA, att.id, bytes.subarray(2)));
      return;
    }

    if (kind === 5) {
      const room = await this.ctx.storage.get<RoomListing>("listing");
      if (!room) return;
      try {
        const status = JSON.parse(new TextDecoder().decode(bytes.subarray(2)));
        if (!Number.isInteger(status.bots) || status.bots < 0 || status.bots >= room.seats || typeof status.started !== "boolean") return;
        room.bots = status.bots;
        room.started ||= status.started;
        await this.ctx.storage.put("listing", room);
        if (room.started) await this.ctx.storage.delete("reservations");
        await this.publish();
        await this.endInvites();
      } catch { closeQuietly(ws, CLOSE.badRequest, "bad lobby status"); }
      return;
    }

    if (kind === KIND_DATA) {
      const room = await this.ctx.storage.get<RoomListing>("listing");
      if (room) {
        try {
          const message = JSON.parse(new TextDecoder().decode(bytes.subarray(2)));
          if (message.type === "state" && !room.started) {
            room.started = true;
            await this.ctx.storage.put("listing", room);
            await this.ctx.storage.delete("reservations");
            await this.publish();
            await this.endInvites();
          } else if (message.type === "lobby" && Array.isArray(message.players)) {
            room.bots = message.players.filter((p: { bot?: boolean }) => p.bot).length;
            await this.ctx.storage.put("listing", room);
            await this.endInvites();
          }
        } catch { /* Game payloads remain opaque unless they carry lobby lifecycle metadata. */ }
      }
      const out = frame(KIND_DATA, HOST_PEER, bytes.subarray(2));
      for (const guest of this.guests()) {
        if (peer === BROADCAST || guestId(guest) === peer) sendQuietly(guest, out);
      }
    } else if (kind === KIND_KICK) {
      for (const guest of this.guests()) {
        if (guestId(guest) === peer) closeQuietly(guest, CLOSE.kicked, "kicked");
      }
    }
  }

  async webSocketClose(ws: WebSocket, code: number): Promise<void> {
    await this.ctx.blockConcurrencyWhile(() => this.left(ws, code === 1000));
  }

  async webSocketError(ws: WebSocket): Promise<void> {
    await this.ctx.blockConcurrencyWhile(() => this.left(ws));
  }

  /** [onPurpose]: the socket closed normally (1000), i.e. the app left the room. */
  private async left(ws: WebSocket, onPurpose = false): Promise<void> {
    this.buckets.delete(ws);
    closeQuietly(ws, 1000, "bye");
    const att = ws.deserializeAttachment() as Attachment | null;
    if (!att) return;
    await this.report(ws);

    if (att.role === "guest") {
      for (const host of this.hosts(ws)) sendQuietly(host, frame(KIND_DISCONNECTED, att.id));
    } else if (this.hosts(ws).length === 0) {
      // Not a replaced socket: the host is really gone. Guests wait; the alarm ends the room.
      for (const guest of this.guests(ws)) sendQuietly(guest, frame(KIND_DISCONNECTED, HOST_PEER));
      // A host leaving on purpose (1000) ends the room now, through the same alarm.
      // Normal closure must not be discoverable while waiting for the cleanup alarm.
      if (onPurpose) {
        const room = await this.ctx.storage.get<RoomListing>("listing");
        if (room) await this.ctx.storage.put("listing", { ...room, public: false });
      }
      await this.publish();
      await this.ctx.storage.setAlarm(Date.now() + (onPurpose ? 0 : HOST_GRACE_MS));
    }
  }

  /** The host stayed away past the grace: close the room and forget it. */
  async alarm(): Promise<void> {
    if (this.hosts().length > 0) return;
    for (const guest of this.guests()) closeQuietly(guest, CLOSE.hostGone, "host gone");
    await this.publish();
    await this.endInvites(true);
    await this.report(undefined, true);
    await this.ctx.storage.deleteAll();
  }

  private allow(ws: WebSocket): boolean {
    const now = Date.now();
    const b = this.buckets.get(ws) ?? { tokens: RATE_BURST, at: now };
    b.tokens = Math.min(RATE_BURST, b.tokens + ((now - b.at) / 1000) * RATE_PER_SEC);
    b.at = now;
    this.buckets.set(ws, b);
    if (b.tokens < 1) return false;
    b.tokens -= 1;
    return true;
  }

  /** Open sockets with [tag], leaving out [except] (a socket that is closing). */
  private open(tag: string, except?: WebSocket): WebSocket[] {
    return this.ctx
      .getWebSockets(tag)
      .filter((s) => s !== except && s.readyState === WebSocket.READY_STATE_OPEN);
  }

  private hosts(except?: WebSocket): WebSocket[] {
    return this.open("host", except);
  }

  private guests(except?: WebSocket): WebSocket[] {
    return this.open("guest", except);
  }
}

/** Matchmaker: queues players for quick match and assigns them to rooms. */
export class Matchmaker implements DurableObject {
  /** Queue of awaiting players: { socket, roomCode, expiresAt }. */
  private queue: { socket: WebSocket; roomCode: string; expiresAt: number }[] = [];
  /** Rooms with at least one human: game/playerCount that started with a human won't accept
   *  later joins (to avoid adding humans to a computer-vs-human game). */
  private roomsWithHumans = new Set<string>();

  constructor(
    private ctx: DurableObjectState,
    private env: Env,
  ) {}

  async fetch(request: Request): Promise<Response> {
    if (request.headers.get("Upgrade") !== "websocket") {
      return new Response("expected websocket\n", { status: 426 });
    }
    const code = generateOnlineCode();
    const [client, server] = pair();
    this.ctx.acceptWebSocket(server, ["player"]);
    server.serializeAttachment({ roomCode: code } as { roomCode: string });
    
    // Clean up expired entries and add this player to the queue.
    const now = Date.now();
    this.queue = this.queue.filter((e) => e.expiresAt > now);
    
    if (this.queue.length === 0) {
      // First in queue: becomes the host.
      this.queue.push({ socket: server, roomCode: code, expiresAt: now + 20_000 });
      sendQuietly(server, encodeMatch({ type: "matched", role: "host", code }));
    } else {
      // Match with the first queued player.
      const first = this.queue.shift()!;
      const hostCode = first.roomCode;
      this.roomsWithHumans.add(hostCode);
      
      sendQuietly(first.socket, encodeMatch({ type: "matched", role: "host", code: hostCode }));
      sendQuietly(server, encodeMatch({ type: "matched", role: "guest", code: hostCode }));
      
      first.socket.close(1000, "matched");
      server.close(1000, "matched");
    }
    
    return new Response(null, { status: 101, webSocket: client });
  }

  async webSocketMessage(ws: WebSocket): Promise<void> {
    // Matchmaker doesn't process player messages; players join once and then move to the room.
  }

  async webSocketClose(ws: WebSocket): Promise<void> {
    const att = ws.deserializeAttachment() as { roomCode: string } | null;
    if (!att) return;
    
    // Remove from queue if still there (player cancelled before matching).
    this.queue = this.queue.filter((e) => e.socket !== ws);
  }

  async webSocketError(ws: WebSocket): Promise<void> {
    await this.webSocketClose(ws);
  }
}

logThrows(Room, "Room", countProblems);
logThrows(Matchmaker, "Matchmaker", countProblems);
logThrows(GroupMatchmaker, "GroupMatchmaker", countProblems);
logThrows(Inbox, "Inbox", countProblems);
logThrows(Stats, "Stats");
export { GroupMatchmaker, Inbox, Stats };

/** Generate a 6-char online room code. */
function generateOnlineCode(): string {
  const ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
  return Array.from({ length: 6 }, () => ALPHABET[Math.floor(Math.random() * ALPHABET.length)]).join("");
}

/** Encode a match result message. */
function encodeMatch(msg: { type: string; role?: string; code?: string }): Uint8Array {
  const json = JSON.stringify(msg);
  return new TextEncoder().encode(json);
}

function guestId(ws: WebSocket): number {
  return (ws.deserializeAttachment() as { id: number }).id;
}

function frame(kind: number, peer: number, payload?: Uint8Array): Uint8Array {
  const out = new Uint8Array(2 + (payload?.length ?? 0));
  out[0] = kind;
  out[1] = peer;
  if (payload) out.set(payload, 2);
  return out;
}

function pair(): [WebSocket, WebSocket] {
  const p = new WebSocketPair();
  return [p[0], p[1]];
}

/** Accepts and closes at once, so the client sees the close code instead of an HTTP error. */
function rejectSocket(code: number, reason: string): Response {
  const [client, server] = pair();
  server.accept();
  server.close(code, reason);
  return new Response(null, { status: 101, webSocket: client });
}

function sendQuietly(ws: WebSocket, data: Uint8Array): void {
  try {
    ws.send(data);
  } catch {
    // Socket already closing; its close handler cleans up.
  }
}

function closeQuietly(ws: WebSocket, code: number, reason: string): void {
  try {
    ws.close(code, reason);
  } catch {
    // Already closed.
  }
}
