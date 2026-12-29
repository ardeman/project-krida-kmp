// Friends and room invites (docs/protocol.md, "Friends" and "Invites"), as the apps do them.
import * as account from "./account.js";

const RETRY_MS = 5000, INVITE_MS = 120_000;
const json = ({ body }) => { try { return JSON.parse(body); } catch { return {}; } };

/** `{code, friends}`, or null when the relay can't be reached. */
export async function list() {
  const answer = await account.call("GET", "/v1/friends");
  return answer.status === 200 ? json(answer) : null;
}

/** Null when added, else the relay's error code. */
export async function add(code) {
  const answer = await account.call("POST", "/v1/friends", JSON.stringify({ code }));
  return answer.status === 200 ? null : json(answer).error ?? "failed";
}

export const remove = async (id) => (await account.call("DELETE", `/v1/friends/${encodeURIComponent(id)}`)).status === 204;

/** Invites friend [id] to the room [code] this page hosts with [key]: `{id, until}` or null. */
export async function invite(id, code, key) {
  const answer = await account.call("POST", "/v1/invites", JSON.stringify({ friendId: id, code, key }));
  const { id: sent, ttlMs, error } = json(answer);
  if (answer.status === 200) return { id: sent, until: performance.now() + ttlMs };
  return error === "already_invited" ? { id: "", until: performance.now() + INVITE_MS } : null;
}

/** Invites sent to this account, while the page is in front. */
export class Inbox {
  /** [onChange] gets the oldest open invite, or null. */
  constructor(onChange) {
    this.onChange = onChange;
    this.invites = [];
    this.playing = false;
    this.wanted = false;
    document.addEventListener("visibilitychange", () => (document.hidden ? this.drop() : this.connect()));
  }

  listen() { this.wanted = true; this.connect(); }
  stop() { this.wanted = false; this.drop(); }

  connect() {
    clearTimeout(this.retry);
    if (!this.wanted || this.ws || document.hidden) return;
    const ws = this.ws = account.socket("/v1/inbox");
    if (!ws) return;
    ws.onopen = () => { if (this.playing) this.tell({ type: "status", playing: true }); };
    ws.onmessage = ({ data }) => { if (this.ws === ws) this.message(data); };
    ws.onclose = () => {
      if (this.ws !== ws) return;
      this.drop();
      this.retry = setTimeout(() => this.connect(), RETRY_MS);
    };
  }

  drop() {
    clearTimeout(this.retry);
    const ws = this.ws;
    this.ws = null;
    ws?.close(1000);
    this.set([]); // Open ones come again with the next connection.
  }

  message(data) {
    let value;
    try { value = JSON.parse(data); } catch { return; }
    const rest = this.invites.filter((i) => i.id !== value.id);
    if (value.type === "invite_end") this.set(rest);
    if (value.type !== "invite") return;
    this.set([...rest, value]);
    setTimeout(() => this.set(this.invites.filter((i) => i !== value)), value.ttlMs);
  }

  set(invites) { this.invites = invites; this.onChange(invites[0] ?? null); }

  /** Answered: it goes away on every device of this account. */
  dismiss(id) {
    this.tell({ type: "dismiss", id });
    this.set(this.invites.filter((i) => i.id !== id));
  }

  /** Whether a board is open here. */
  status(playing) {
    if (this.playing === playing) return;
    this.playing = playing;
    this.tell({ type: "status", playing });
  }

  tell(value) { if (this.ws?.readyState === WebSocket.OPEN) this.ws.send(JSON.stringify(value)); }
}
