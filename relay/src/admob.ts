/**
 * AdMob earnings for the owner dashboard, part of `GET /v1/testers/usage` (docs/protocol.md).
 * Totals per day and platform, no player data. AdMob only accepts a person's sign-in, so the
 * relay holds a read-only refresh token made by scripts/admob-connect.mjs.
 */
import { logError } from "./log";

export interface AdmobEnv {
  /** Desktop OAuth client and the owner's token (scope admob.readonly), all secrets. */
  ADMOB_CLIENT_ID?: string;
  ADMOB_CLIENT_SECRET?: string;
  ADMOB_REFRESH_TOKEN?: string;
}

const TOKEN_URL = "https://oauth2.googleapis.com/token";
const REPORT_URL = "https://admob.googleapis.com/v1/accounts/pub-4887874546732768/networkReport:generate";
/** The app ids from ads.xml (Android) and project.yml (iOS); the account may hold other apps. */
const APPS = {
  android: "ca-app-pub-4887874546732768~5902194713",
  ios: "ca-app-pub-4887874546732768~9588102946",
} as const;
const DAY_MS = 24 * 60 * 60 * 1000;
const FRESH_MS = 60 * 60 * 1000;
const DAYS = 30;
const TIMEOUT_MS = 8000;

export interface AdDay {
  day: string;
  /** Estimated, in thousandths of the currency unit, like the store money. */
  earnings: { android: number; ios: number };
  impressions: number;
  requests: number;
  matched: number;
}

export interface AdReport {
  connected: true;
  /** AdMob's current day; it only reports in Los Angeles time. */
  today: string;
  currency: string | null;
  /** Oldest first; days without ads are left out. */
  days: AdDay[];
  /** When AdMob was last asked, in ms. */
  fetched: number;
}

interface ReportPart {
  header?: { localizationSettings?: { currencyCode?: string } };
  row?: {
    dimensionValues?: Record<string, { value?: string }>;
    metricValues?: Record<string, { microsValue?: string | number; integerValue?: string | number }>;
  };
}

/** The calendar day in Los Angeles, as YYYY-MM-DD. */
export function adDay(now: number): string {
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: "America/Los_Angeles", year: "numeric", month: "2-digit", day: "2-digit",
  }).format(now);
}

async function post(url: string, body: string, headers: Record<string, string>): Promise<Response> {
  const res = await fetch(url, { method: "POST", headers, body, signal: AbortSignal.timeout(TIMEOUT_MS) });
  if (res.ok) return res;
  const { error } = await res.json<{ error?: string | { status?: string } }>().catch(() => ({ error: undefined }));
  throw new Error(`${new URL(url).hostname} ${res.status} ${typeof error === "string" ? error : error?.status ?? ""}`);
}

async function fetchReport(env: AdmobEnv, now: number): Promise<AdReport> {
  const token = await (await post(TOKEN_URL, new URLSearchParams({
    grant_type: "refresh_token",
    client_id: env.ADMOB_CLIENT_ID!,
    client_secret: env.ADMOB_CLIENT_SECRET!,
    refresh_token: env.ADMOB_REFRESH_TOKEN!,
  }).toString(), { "content-type": "application/x-www-form-urlencoded" })).json<{ access_token: string }>();

  const today = adDay(now);
  const first = new Date(Date.parse(`${today}T00:00:00Z`) - (DAYS - 1) * DAY_MS).toISOString().slice(0, 10);
  const date = (day: string) => {
    const [year, month, dayOfMonth] = day.split("-").map(Number);
    return { year, month, day: dayOfMonth };
  };
  const parts = await (await post(REPORT_URL, JSON.stringify({
    reportSpec: {
      dateRange: { startDate: date(first), endDate: date(today) },
      dimensions: ["DATE", "APP"],
      metrics: ["ESTIMATED_EARNINGS", "IMPRESSIONS", "AD_REQUESTS", "MATCHED_REQUESTS"],
      dimensionFilters: [{ dimension: "APP", matchesAny: { values: Object.values(APPS) } }],
    },
  }), { "content-type": "application/json", authorization: `Bearer ${token.access_token}` })).json<ReportPart[]>();

  const days = new Map<string, AdDay>();
  for (const { row } of parts) {
    const date = row?.dimensionValues?.DATE?.value;
    if (!row || !date) continue;
    const day = `${date.slice(0, 4)}-${date.slice(4, 6)}-${date.slice(6, 8)}`;
    const entry = days.get(day) ?? { day, earnings: { android: 0, ios: 0 }, impressions: 0, requests: 0, matched: 0 };
    const count = (name: string) => Number(row.metricValues?.[name]?.integerValue ?? 0);
    const platform = row.dimensionValues?.APP?.value === APPS.ios ? "ios" : "android";
    entry.earnings[platform] += Number(row.metricValues?.ESTIMATED_EARNINGS?.microsValue ?? 0) / 1000;
    entry.impressions += count("IMPRESSIONS");
    entry.requests += count("AD_REQUESTS");
    entry.matched += count("MATCHED_REQUESTS");
    days.set(day, entry);
  }
  return {
    connected: true, today, fetched: now,
    currency: parts.find((part) => part.header)?.header?.localizationSettings?.currencyCode ?? null,
    days: [...days.values()].sort((a, b) => (a.day < b.day ? -1 : 1)),
  };
}

/** Asks AdMob at most once an hour; when it fails, the last good answer stands in, with its age in `fetched`. */
export async function adReport(db: D1Database, env: AdmobEnv, now = Date.now()): Promise<AdReport | { connected: false }> {
  if (!env.ADMOB_CLIENT_ID || !env.ADMOB_CLIENT_SECRET || !env.ADMOB_REFRESH_TOKEN) return { connected: false };
  await db.prepare("CREATE TABLE IF NOT EXISTS admob_report (id INTEGER PRIMARY KEY CHECK (id = 1), body TEXT NOT NULL)").bind().run();
  const row = await db.prepare("SELECT body FROM admob_report WHERE id = 1").bind().first<{ body: string }>();
  const saved = row ? JSON.parse(row.body) as AdReport : null;
  if (saved && now - saved.fetched < FRESH_MS) return saved;
  try {
    const report = await fetchReport(env, now);
    await db.prepare("INSERT OR REPLACE INTO admob_report (id, body) VALUES (1, ?1)").bind(JSON.stringify(report)).run();
    return report;
  } catch (e) {
    if (!saved) throw e;
    logError("usage.ads", e);
    return saved;
  }
}
