// Personal bests and wins for the result card, on this device only, as the apps' GameRecords.
const KEY = "krida.records";

/** Counts a finished [game] of this player. [score] is higher-is-better, or undefined; [place] null for a draw. */
export function finish(game, { place, score, won }) {
  let all = {};
  try { all = JSON.parse(localStorage.getItem(KEY)) ?? {}; } catch { /* Start over. */ }
  const mine = all[game] ??= { wins: 0 };
  let best = false;
  if (won) mine.wins += 1;
  if (place && (!mine.place || place < mine.place)) { mine.place = place; best = place === 1; }
  if (score !== undefined && (mine.score === undefined || score > mine.score)) { mine.score = score; best = true; }
  localStorage.setItem(KEY, JSON.stringify(all));
  return { best, wins: mine.wins, place: mine.place };
}
