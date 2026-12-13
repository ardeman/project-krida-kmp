/** Cups catalogue (tournaments phase 6). Browse-only; entry/check-in come later. */

const GAMES = [
  "congklak", "ular_tangga", "ludo", "gaple", "perang_kapal", "balok", "werewolf",
] as const;

const TITLES: Record<string, string> = {
  congklak: "Congklak",
  ular_tangga: "Ular tangga",
  ludo: "Ludo",
  gaple: "Gaple",
  perang_kapal: "Perang kapal",
  balok: "Balok",
  werewolf: "Werewolf",
};

const WEEKLY_ENTRY_STARS = 10;
const CHECK_IN_MS = 20 * 60_000;

export type Cup = {
  id: string;
  kind: "weekly" | "plus";
  game: string;
  title: string;
  checkInAt: number;
  checkInEnd: number;
  entryStars: number;
  prizes: { place: number; label: string }[];
  status: "upcoming" | "check_in" | "live" | "ended";
};

/** ISO week key YYYY-Www in UTC. */
export function utcWeekKey(now = Date.now()): string {
  const d = new Date(now);
  // Thursday of this week defines the ISO year/week.
  d.setUTCDate(d.getUTCDate() + 3 - ((d.getUTCDay() + 6) % 7));
  const week1 = new Date(Date.UTC(d.getUTCFullYear(), 0, 4));
  const week =
    1 +
    Math.round(((d.getTime() - week1.getTime()) / 86_400_000 - 3 + ((week1.getUTCDay() + 6) % 7)) / 7);
  return `${d.getUTCFullYear()}-W${String(week).padStart(2, "0")}`;
}

function featuredGame(weekKey: string): string {
  let h = 0;
  for (let i = 0; i < weekKey.length; i++) h = (h * 31 + weekKey.charCodeAt(i)) >>> 0;
  return GAMES[h % GAMES.length];
}

/** Next Saturday 14:00 UTC on or after `now` (or this week's if still before end). */
function weeklyCheckInWindow(now: number): { start: number; end: number } {
  const d = new Date(now);
  const day = d.getUTCDay(); // 0 Sun … 6 Sat
  const daysUntilSat = (6 - day + 7) % 7;
  const start = Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate() + daysUntilSat, 14, 0, 0);
  const end = start + CHECK_IN_MS;
  if (now > end) {
    const next = start + 7 * 86_400_000;
    return { start: next, end: next + CHECK_IN_MS };
  }
  return { start, end };
}

function statusFor(now: number, checkInAt: number, checkInEnd: number): Cup["status"] {
  if (now < checkInAt) return "upcoming";
  if (now < checkInEnd) return "check_in";
  // Catalogue has no live bracket yet; treat post-check-in as live until next week ends.
  const weekEnd = checkInAt + 7 * 86_400_000;
  if (now < weekEnd) return "live";
  return "ended";
}

export function weeklyCup(now = Date.now()): Cup {
  const week = utcWeekKey(now);
  const game = featuredGame(week);
  const { start, end } = weeklyCheckInWindow(now);
  return {
    id: `weekly-${week}`,
    kind: "weekly",
    game,
    title: `Weekly · ${TITLES[game] ?? game}`,
    checkInAt: start,
    checkInEnd: end,
    entryStars: WEEKLY_ENTRY_STARS,
    prizes: [
      { place: 1, label: "50 ★ + title_cup" },
      { place: 2, label: "25 ★" },
      { place: 3, label: "10 ★" },
    ],
    status: statusFor(now, start, end),
  };
}

export function plusCups(now = Date.now()): Cup[] {
  // One open Plus event per game; check-in window = next 48h from a fixed offset so the
  // catalogue is stable within a day.
  const day = Math.floor(now / 86_400_000);
  const start = day * 86_400_000 + 16 * 3_600_000; // 16:00 UTC today
  const end = start + CHECK_IN_MS;
  const checkInAt = now < end ? start : start + 86_400_000;
  const checkInEnd = checkInAt + CHECK_IN_MS;
  return GAMES.map((game) => ({
    id: `plus-${game}-${utcWeekKey(now)}`,
    kind: "plus" as const,
    game,
    title: `Plus · ${TITLES[game] ?? game}`,
    checkInAt,
    checkInEnd,
    entryStars: 0,
    prizes: [
      { place: 1, label: "100 prize points" },
      { place: 2, label: "50 prize points" },
      { place: 3, label: "25 prize points" },
    ],
    status: statusFor(now, checkInAt, checkInEnd),
  }));
}

export function catalogue(now = Date.now()): { weekly: Cup; plus: Cup[] } {
  return { weekly: weeklyCup(now), plus: plusCups(now) };
}

export function cupById(id: string, now = Date.now()): Cup | null {
  const { weekly, plus } = catalogue(now);
  if (weekly.id === id) return weekly;
  return plus.find((c) => c.id === id) ?? null;
}

export async function routeCups(request: Request, path: string, method: string): Promise<Response> {
  if (method !== "GET") return fail(405, "method_not_allowed");
  const now = Date.now();
  if (path === "/v1/cups") return json(catalogue(now));
  if (path.startsWith("/v1/cups/")) {
    const id = decodeURIComponent(path.slice("/v1/cups/".length));
    const cup = cupById(id, now);
    return cup ? json(cup) : fail(404, "not_found");
  }
  return fail(404, "not_found");
}

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json", "cache-control": "no-store" },
  });
}

function fail(status: number, error: string): Response {
  return json({ error }, status);
}
