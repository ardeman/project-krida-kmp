// Tells the relay which games this page started, for the "played" counters, as the apps do
// ("Players online and games played" in docs/protocol.md). Only game ids and counts are sent.
import { WebKrida } from "@rules";
import { api } from "./account.js";

const KEY = "krida.played";
const MAX_PER_GAME = 50; // PLAYED_MAX_PER_GAME in relay/src/stats.ts.

const read = () => { try { return JSON.parse(localStorage.getItem(KEY)) ?? {}; } catch { return {}; } };

/** Adds [games] times [sign] to what waits for the relay. */
function change(games, sign) {
  const waiting = read();
  for (const [game, n] of Object.entries(games)) {
    waiting[game] = (waiting[game] ?? 0) + n * sign;
    if (waiting[game] <= 0) delete waiting[game];
  }
  localStorage.setItem(KEY, JSON.stringify(waiting));
}

/** Sends what waits, one tab at a time; without an answer it stays for later. */
async function send() {
  const talk = async (lock) => {
    if (lock === null) return;
    for (;;) {
      const batch = Object.fromEntries(Object.entries(read()).map(([game, n]) => [game, Math.min(n, MAX_PER_GAME)]));
      if (!Object.keys(batch).length) return;
      // The type makes the browser ask first, so a relay that doesn't allow the site never counts this unheard.
      const { status } = await fetch(`${api}/v1/played`, { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ games: batch }) });
      if (status !== 200 && status !== 400) return; // 400: the relay doesn't know these games.
      change(batch, -1);
      if (status === 400) return;
    }
  };
  try {
    await (navigator.locks ? navigator.locks.request("krida.played", { ifAvailable: true }, talk) : talk());
  } catch { /* Offline. */ }
}

export function countGames() {
  WebKrida.getInstance().onGameStarted((game) => { change({ [game]: 1 }, 1); send(); });
  addEventListener("online", send);
  send();
}
