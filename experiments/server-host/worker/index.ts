/**
 * Experiment: a Congklak room whose host is the server. Phones connect exactly as guests do on
 * the live relay (docs/protocol.md, "Online relay"); peer 0 is this Durable Object.
 *
 *   POST /v1/server-rooms          -> { code }
 *   WS   /v1/rooms/<CODE>?role=guest
 */
import { ServerRoom } from "../build/compileSync/js/main/productionExecutable/kotlin/krida-server-host.mjs";

interface Env { ROOMS: DurableObjectNamespace }
/** One input that changed the room. Replaying them in order rebuilds it after a sleep. */
type Entry = { at: number } & ({ k: "message"; peer: number; text: string } | { k: "gone"; peer: number }
  | { k: "present"; peers: number[] } | { k: "tick" });
type Meta = { code: string; seed: number; nextPeer: number; emptySince: number };

const DATA = 1, CONNECTED = 2;
const ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
const CODE = /^[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{6}$/;
const MAX_MESSAGE = 64 * 1024;
/** A room nobody is connected to is forgotten after this. */
const EMPTY_MS = 60_000;

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    const room = (code: string) => env.ROOMS.get(env.ROOMS.idFromName(code));
    if (url.pathname === "/v1/server-rooms" && request.method === "POST") {
      const code = Array.from(crypto.getRandomValues(new Uint8Array(6)), n => ALPHABET[n % ALPHABET.length]).join("");
      return room(code).fetch(`https://internal/create/${code}`);
    }
    const code = url.pathname.match(/^\/v1\/rooms\/([^/]+)$/)?.[1];
    if (!code || !CODE.test(code) || url.searchParams.get("role") !== "guest") return new Response("not found\n", { status: 404 });
    if (request.headers.get("Upgrade") !== "websocket") return new Response("expected websocket\n", { status: 426 });
    return room(code).fetch(request);
  },
};

export class ServerHostedRoom implements DurableObject {
  private room?: ServerRoom;
  private meta?: Meta;
  /** When the stored alarm fires, null without one. Setting or deleting it is a paid write. */
  private alarmAt: number | null = null;
  /** Peers the room has heard from and not seen leave. */
  private known = new Set<number>();
  /** While replaying, what the room says was already sent. */
  private replaying = false;

  constructor(private ctx: DurableObjectState) {
    ctx.blockConcurrencyWhile(() => this.wake());
  }

  private async wake(): Promise<void> {
    this.meta = await this.ctx.storage.get<Meta>("meta");
    // A code nobody made a room for leaves nothing behind.
    if (!this.meta) return;
    this.alarmAt = await this.ctx.storage.getAlarm();
    this.open();
    const log = this.ctx.storage.sql.exec<{ entry: string }>("SELECT entry FROM log ORDER BY id").toArray();
    this.replaying = true;
    for (const row of log) this.play(JSON.parse(row.entry) as Entry);
    this.replaying = false;
    // Sockets that vanished without a close event (a crash or a deploy). An ordinary wake finds
    // everyone here and writes nothing; the event that woke the room sets the alarm.
    const peers = this.sockets().map(ws => this.peer(ws));
    if ([...this.known].every(peer => peers.includes(peer))) return;
    this.apply({ k: "present", peers, at: Date.now() });
    await this.schedule();
  }

  private open(): void {
    this.room = new ServerRoom(this.meta!.code, this.meta!.seed,
      (peer, data) => { if (!this.replaying) this.send(peer, DATA, new Uint8Array(data.buffer, data.byteOffset, data.length)); },
      peer => { if (!this.replaying) this.sockets().filter(ws => this.peer(ws) === peer).forEach(ws => ws.close(4008, "kicked")); });
  }

  async fetch(request: Request): Promise<Response> {
    const path = new URL(request.url).pathname;
    if (path.startsWith("/create/")) {
      if (this.meta) return new Response("taken\n", { status: 409 });
      this.meta = { code: path.slice(8), seed: crypto.getRandomValues(new Int32Array(1))[0], nextPeer: 1, emptySince: Date.now() };
      this.ctx.storage.sql.exec("CREATE TABLE IF NOT EXISTS log (id INTEGER PRIMARY KEY, entry TEXT NOT NULL)");
      await this.ctx.storage.put("meta", this.meta);
      this.open();
      await this.schedule();
      return Response.json({ code: this.meta.code });
    }
    const [client, server] = Object.values(new WebSocketPair());
    if (!this.room || !this.meta) {
      server.accept();
      server.close(4004, "no such room");
      return new Response(null, { status: 101, webSocket: client });
    }
    const peer = this.meta.nextPeer;
    this.meta = { ...this.meta, nextPeer: peer % 255 + 1, emptySince: 0 };
    await this.ctx.storage.put("meta", this.meta);
    this.ctx.acceptWebSocket(server);
    server.serializeAttachment(peer);
    this.send(peer, CONNECTED);
    await this.schedule();
    return new Response(null, { status: 101, webSocket: client });
  }

  async webSocketMessage(ws: WebSocket, message: string | ArrayBuffer): Promise<void> {
    if (typeof message === "string") return ws.close(4000, "binary frames only");
    if (message.byteLength > MAX_MESSAGE) return ws.close(4013, "message too large");
    const bytes = new Uint8Array(message);
    if (!this.room || bytes.length < 2 || bytes[0] !== DATA) return;
    this.apply({ k: "message", peer: this.peer(ws), text: new TextDecoder().decode(bytes.subarray(2)), at: Date.now() });
    await this.schedule();
  }

  async webSocketClose(ws: WebSocket, code: number): Promise<void> {
    try { ws.close(code === 1000 ? 1000 : 1001); } catch { /* Already closed. */ }
    await this.left(ws);
  }
  async webSocketError(ws: WebSocket): Promise<void> { await this.left(ws); }

  private async left(ws: WebSocket): Promise<void> {
    if (!this.room || !this.meta) return;
    // Waking up for this close may have noticed it already.
    if (this.known.has(this.peer(ws))) this.apply({ k: "gone", peer: this.peer(ws), at: Date.now() });
    if (!this.sockets().some(other => other !== ws)) {
      this.meta = { ...this.meta, emptySince: Date.now() };
      await this.ctx.storage.put("meta", this.meta);
    }
    await this.schedule();
  }

  async alarm(): Promise<void> {
    this.alarmAt = await this.ctx.storage.getAlarm(); // The one that fired is no longer stored.
    if (!this.room || !this.meta) return;
    if (this.meta.emptySince && Date.now() - this.meta.emptySince >= EMPTY_MS) {
      this.room = undefined;
      this.meta = undefined;
      this.known.clear();
      this.alarmAt = null;
      // Everything at once: deleting the log row by row would be a write for each.
      await this.ctx.storage.deleteAll();
      return;
    }
    const due = this.room.nextAt();
    if (due >= 0 && due <= Date.now()) this.apply({ k: "tick", at: Date.now() });
    await this.schedule();
  }

  /** Writes the input down before the room acts on it; both reach storage before any send leaves. */
  private apply(entry: Entry): void {
    if (entry.k !== "message" || this.room!.matters(new Int8Array(new TextEncoder().encode(entry.text)))) {
      this.ctx.storage.sql.exec("INSERT INTO log (entry) VALUES (?)", JSON.stringify(entry));
    }
    this.play(entry);
  }

  private play(e: Entry): void {
    const room = this.room!;
    if (e.k === "message") this.known.add(e.peer);
    else if (e.k === "gone") this.known.delete(e.peer);
    else if (e.k === "present") this.known = new Set(e.peers.filter(peer => this.known.has(peer)));
    if (e.k === "message") room.message(e.peer, new Int8Array(new TextEncoder().encode(e.text)), e.at);
    else if (e.k === "gone") room.disconnected(e.peer, e.at);
    else if (e.k === "present") room.reconcile(new Int32Array(e.peers), e.at);
    else room.tick(e.at);
  }

  private async schedule(): Promise<void> {
    if (!this.meta || !this.room) return;
    // With nobody watching, computers don't play on.
    const next = this.meta.emptySince ? this.meta.emptySince + EMPTY_MS : this.room.nextAt();
    const at = next >= 0 ? Math.max(next, Date.now() + 1) : null;
    if (at === this.alarmAt) return;
    this.alarmAt = at;
    if (at === null) await this.ctx.storage.deleteAlarm();
    else await this.ctx.storage.setAlarm(at);
  }

  private sockets(): WebSocket[] { return this.ctx.getWebSockets().filter(ws => ws.readyState === WebSocket.OPEN); }
  private peer(ws: WebSocket): number { return ws.deserializeAttachment() as number; }
  private send(peer: number, kind: number, payload = new Uint8Array()): void {
    const out = new Uint8Array(2 + payload.length);
    out[0] = kind;
    out.set(payload, 2);
    for (const ws of this.sockets()) if (peer === 0 || this.peer(ws) === peer) try { ws.send(out); } catch { /* Close follows. */ }
  }
}
