// A signed-in player's stars, missions and cosmetics. The rules are the apps' own (WebPlayer);
// here they are stored per account and kept in step with the relay, whose balance is final
// (docs/protocol.md, "Progress"). Every change reads the stored copy first, so tabs agree.
import { WebPlayer } from "@rules";
import * as account from "./account.js";

let id = "";
let view = null;
let changed = () => {};
/** The relay's snapshots were taken in on this visit. Until then the day is not opened: an
    empty browser must not restart a streak or overwrite what is equipped on the phone. */
let fresh = false;
let running = false, again = false;

const key = () => `krida.player.${id}`;
const read = () => { try { return JSON.parse(localStorage.getItem(key())) ?? {}; } catch { return {}; } };
const made = (saved) => new WebPlayer(id, saved.progress ?? null, saved.cosmetics ?? null, saved.outbox ?? null);

/** `yyyy-MM-dd`, the player's own date. */
export function today() {
  const now = new Date();
  return [now.getFullYear(), now.getMonth() + 1, now.getDate()].map((n) => String(n).padStart(2, "0")).join("-");
}

/** The player to read from, or null when nobody is signed in. */
export const player = () => view;

/** Starts for account [user]; [onChange] runs after every change. */
export function open(user, onChange) {
  if (!user.id || id === user.id) return;
  id = user.id;
  fresh = false;
  changed = onChange;
  view = made(read());
  sync();
}

/** Signed out: forgets the copy here, unless something still has to reach the relay. */
export function close() {
  if (!id) return;
  if (!view.nextPath()) localStorage.removeItem(key());
  id = "";
  view = null;
}

function change(run) {
  const saved = read();
  const next = made(saved);
  const result = run(next, saved);
  Object.assign(saved, { progress: next.progressText(), cosmetics: next.cosmeticsText(), outbox: next.outboxText() });
  localStorage.setItem(key(), JSON.stringify(saved));
  view = next;
  changed();
  return result;
}

/** A change to tell the relay about; [due] names the snapshot to sync after it. */
function act(due, run) {
  if (!id) return null;
  const result = change((next, saved) => { saved[due] = true; return run(next); });
  sync();
  return result;
}

export const finish = (game, won, online) => act("progressDue", (p) => p.finish(game, won, online, today(), crypto.randomUUID()));
export const captured = () => act("progressDue", (p) => p.captured(today()));
export const rolledSix = () => act("progressDue", (p) => p.rolledSix(today()));
export const clearedLines = (count) => act("progressDue", (p) => p.clearedLines(count, today()));
export const claim = (mission) => act("progressDue", (p) => p.claim(mission, today()));
export const buy = (item) => act("cosmeticsDue", (p) => p.buy(item));
export const equip = (item) => act("cosmeticsDue", (p) => p.equip(item));

/** The relay changed the balance by itself: fetches it. */
export function pull() {
  if (!id) return;
  change((_, saved) => { saved.progressDue = true; });
  sync();
}

/** Fetches, sends what waits, then syncs. One tab at a time; a failure waits for the next call. */
export async function sync() {
  if (!id) return;
  if (running) { again = true; return; }
  running = true;
  const mine = id;
  try {
    await navigator.locks.request("krida.player", () => talk(() => id === mine));
  } catch (error) {
    console.error(error);
  }
  running = false;
  if (again) { again = false; sync(); }
}

async function talk(still) {
  if (!fresh) {
    const [progress, cosmetics] = await Promise.all([account.call("GET", "/v1/progress"), account.call("GET", "/v1/cosmetics")]);
    if (!still() || progress.status !== 200 || cosmetics.status !== 200) return;
    fresh = change((p, saved) => p.takeProgress(progress.body) && p.takeCosmetics(cosmetics.body, !!saved.cosmeticsDue));
    if (!fresh) return;
  }
  const day = today();
  if (read().day !== day) change((p, saved) => { p.openDay(day); saved.day = day; saved.progressDue = true; });
  for (let body; (body = made(read()).nextBody());) {
    const answer = await account.call("POST", made(read()).nextPath(), body);
    if (!still() || !change((p, saved) => {
      if (answer.status >= 400) saved.progressDue = true; // Refused: the balance shown was wrong.
      return p.answered(body, answer.status, answer.body);
    })) return;
  }
  for (const [due, path, body, take] of [
    ["progressDue", "/v1/progress/sync", (p) => p.syncBody(), (p, text) => p.takeProgress(text)],
    // Something equipped during the request is still due, so it is kept.
    ["cosmeticsDue", "/v1/cosmetics/sync", (p) => p.cosmeticsText(), (p, text, saved) => p.takeCosmetics(text, !!saved.cosmeticsDue)],
  ]) {
    if (!read()[due]) continue;
    change((_, saved) => { saved[due] = false; });
    const answer = await account.call("POST", path, body(made(read())));
    if (!still()) return;
    const taken = answer.status === 200 && change((p, saved) => take(p, answer.body, saved));
    if (!taken) { change((_, saved) => { saved[due] = true; }); return; }
  }
}

addEventListener("storage", (event) => {
  if (!id || event.key !== key() || !event.newValue) return;
  view = made(read());
  changed();
});
addEventListener("online", sync);
document.addEventListener("visibilitychange", () => { if (!document.hidden) sync(); });
