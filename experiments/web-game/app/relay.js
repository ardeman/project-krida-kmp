// One WebSocket to the relay (docs/protocol.md, "Online relay"), a guest's or a host's, reopened after a drop
// like the apps' OnlineTransport.
const DATA = 1, CONNECTED = 2, DISCONNECTED = 3, STATUS = 5;
export const NO_ROOM = 4004, KICKED = 4008, FULL = 4009, HOST_GONE = 4010;
/** Not relay codes: never got through, or stayed down past the reconnect grace. */
export const OFFLINE = -2, GAVE_UP = -1;
const FATAL = [4000, 4001, NO_ROOM, KICKED, FULL, HOST_GONE, 4011, 4013];
const GRACE_MS = 60_000, FIRST_MS = 12_000;

export class RelaySocket {
  /**
   * [on] has connected(peer), lost(peer), data(bytes, peer), closed(code) and optionally open().
   * A guest's peer is 0, its host. lost() without a peer is this page's own link; closed is last.
   */
  constructor(url, on) {
    this.url = url;
    this.on = on;
    this.attempt = 0;
    this.downSince = performance.now();
    this.opened = false;
    this.done = false;
    this.wakeUp = () => { if (!document.hidden && this.retry) { clearTimeout(this.retry); this.connect(); } };
    document.addEventListener("visibilitychange", this.wakeUp);
    addEventListener("online", this.wakeUp);
    this.connect();
  }

  connect() {
    this.retry = 0;
    const ws = new WebSocket(this.url);
    ws.binaryType = "arraybuffer";
    this.ws = ws;
    const mine = (run) => (event) => { if (this.ws === ws && !this.done) run(event); };
    // A socket that hangs while connecting counts as a drop.
    const hung = setTimeout(mine(() => { ws.close(); this.dropped(); }), FIRST_MS);
    ws.onopen = mine(() => { clearTimeout(hung); this.opened = true; this.attempt = 0; this.downSince = 0; this.on.open?.(); });
    ws.onmessage = mine(({ data }) => {
      if (!(data instanceof ArrayBuffer) || data.byteLength < 2) return;
      const bytes = new Int8Array(data);
      const peer = bytes[1] & 255;
      if (bytes[0] === DATA) this.on.data(bytes.slice(2), peer);
      else if (bytes[0] === CONNECTED) this.on.connected(peer);
      else if (bytes[0] === DISCONNECTED) this.on.lost(peer);
    });
    ws.onclose = (event) => { clearTimeout(hung); mine(() => this.dropped(event.code))(); };
  }

  dropped(code) {
    this.ws = null;
    this.on.lost();
    if (this.done) return;
    if (FATAL.includes(code)) return this.end(code);
    const now = performance.now();
    this.downSince ||= now;
    if (now - this.downSince > (this.opened ? GRACE_MS : FIRST_MS)) return this.end(this.opened ? GAVE_UP : OFFLINE);
    this.retry = setTimeout(() => this.connect(), Math.min(500 * 2 ** Math.min(this.attempt++, 3), 4000));
  }

  /** Dropped while the socket is down: the host sends the state again on rejoin. */
  send(bytes, peer = 0, kind = DATA) {
    if (this.ws?.readyState !== WebSocket.OPEN) return;
    const frame = new Uint8Array(2 + bytes.length);
    frame[0] = kind;
    frame[1] = peer;
    frame.set(bytes, 2);
    this.ws.send(frame);
  }

  /** A host tells the relay how full its room is, for the player search. */
  status(bots, started) {
    this.send(new TextEncoder().encode(JSON.stringify({ bots, started })), 0, STATUS);
  }

  end(code) {
    this.close();
    this.on.closed(code);
  }

  close() {
    if (this.done) return;
    this.done = true;
    clearTimeout(this.retry);
    document.removeEventListener("visibilitychange", this.wakeUp);
    removeEventListener("online", this.wakeUp);
    this.ws?.close(1000);
    this.ws = null;
  }
}

/**
 * Looks for other players of [game], a table of [seats] at most, for a rated game when [ranked]
 * (docs/protocol.md, "Opt-in group search"). [on] has queue(event): how it goes; host(code, event):
 * open that room, then call ready(); guest(code, reservation), matched() for the host, and failed().
 */
export class Search {
  constructor(base, game, seats, ranked, on) {
    const ws = this.ws = new WebSocket(`${base}/v1/match/${game}/${seats}?flow=group&public=1&any=1&ranked=${ranked ? 1 : 0}`);
    const finish = (run) => { if (this.ws !== ws) return; this.ws = null; ws.close(1000); run(); };
    const hung = setTimeout(() => finish(on.failed), FIRST_MS);
    ws.onmessage = ({ data }) => {
      clearTimeout(hung);
      if (this.ws !== ws) return;
      let event;
      try { event = JSON.parse(data); } catch { return; }
      if (event.type === "queue") { this.revision = event.revision; on.queue(event); }
      if (event.type === "prepare_host") on.host(event.code, { humans: event.humans, seats: event.seats ?? event.target });
      if (event.type === "match_error") finish(on.failed);
      if (event.type === "matched") finish(() => (event.role === "guest" ? on.guest(event.code, event.reservation) : event.role === "solo" ? on.nobody() : on.matched()));
    };
    ws.onclose = () => { clearTimeout(hung); finish(on.failed); };
  }

  /** `accept_humans`: start with who is here; `accept_bots`: computers fill the table. */
  vote(type) { this.ws?.send(JSON.stringify({ type, revision: this.revision })); }

  ready() { this.ws?.send(JSON.stringify({ type: "host_ready" })); }

  close() {
    const ws = this.ws;
    this.ws = null;
    ws?.close(1000);
  }
}
