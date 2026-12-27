/**
 * Limits on every request, before any route runs: how big its body may be and how many one
 * address may send. Routes keep their own tighter limits (src/testers.ts, src/accounts.ts).
 * The counters are Cloudflare's rate limit bindings (wrangler.toml): per location, over a
 * minute, and nothing about the address is stored by Krida.
 */
import { logError, logLimited } from "./log";

export interface LimitsEnv {
  /** All requests of one address. Optional, so a relay without the bindings still works. */
  REQUEST_LIMIT?: RateLimit;
  /** Requests that make the relay call Apple or Google, open a sign-in, or name an app without an account. */
  COSTLY_LIMIT?: RateLimit;
}

const KB = 1024;
/** Every other route takes a small JSON object; the largest is a progress snapshot. */
const DEFAULT_BODY = 64 * KB;
/** Routes with bigger bodies: store notices (signed certificates) and uploaded pictures. */
const BODY: Record<string, number> = {
  "/v1/plus/apple": 256 * KB,
  "/v1/plus/play-rtdn": 256 * KB,
  // Up to four shrunk pictures plus the form. The site keeps them inside this cap;
  // one unshrunk picture is still at most 1.5 MB, and the pictures together are too.
  "/v1/testers/reports": 1_700_000,
  // A transfer proof of 750 KB, as base64 in JSON.
  "/v1/testers/payout": 1_100_000,
};

const isCostly = (path: string) =>
  path.startsWith("/v1/auth/") || path === "/v1/plus/verify" || path === "/v1/partner/remove-ads" || path === "/v1/remove-ads" ||
  // Each one may add a row to the owner's list.
  path === "/v1/install";

/** The caller's address; for IPv6 its /64, since one phone or home holds that whole block. */
export function addressKey(ip: string): string {
  if (!ip.includes(":")) return ip;
  const [head, tail = ""] = ip.toLowerCase().split("::");
  const left = head ? head.split(":") : [];
  const right = tail ? tail.split(":") : [];
  const full = ip.includes("::")
    ? [...left, ...Array<string>(Math.max(0, 8 - left.length - right.length)).fill("0"), ...right]
    : left;
  return full.slice(0, 4).map((part) => part.replace(/^0+(?=.)/, "")).join(":") + "::/64";
}

/** A refusal the apps and the site (another origin) can read. */
function refuse(status: 413 | 429, error: string): Response {
  const headers: Record<string, string> = { "Access-Control-Allow-Origin": "*", "Cache-Control": "no-store" };
  if (status === 429) headers["Retry-After"] = "60";
  return Response.json({ error }, { status, headers });
}

async function within(limit: RateLimit | undefined, key: string): Promise<boolean> {
  if (!limit) return true;
  try {
    return (await limit.limit({ key })).success;
  } catch (e) {
    // A broken counter must not lock players out.
    logError("limits", e);
    return true;
  }
}

/** The refusal for a request over a limit, or the request to serve. */
export async function checkLimits(request: Request, env: LimitsEnv, path: string): Promise<Response | Request> {
  const ip = request.headers.get("CF-Connecting-IP");
  // A browser sends OPTIONS by itself before a request; only the request counts.
  if (ip && request.method !== "OPTIONS") {
    const key = addressKey(ip);
    if (!await within(env.REQUEST_LIMIT, key)) {
      logLimited("requests", path);
      return refuse(429, "slow_down");
    }
    if (isCostly(path) && !await within(env.COSTLY_LIMIT, key)) {
      logLimited("costly", path);
      return refuse(429, "slow_down");
    }
  }
  return capBody(request, BODY[path] ?? DEFAULT_BODY);
}

/** Refuses a body over [max] bytes, also when the sender does not say how long it is. */
export async function capBody(request: Request, max: number): Promise<Response | Request> {
  if (!request.body) return request;
  const declared = request.headers.get("Content-Length");
  if (declared !== null) return Number(declared) <= max ? request : refuse(413, "too_large");
  const reader = request.body.getReader();
  const chunks: Uint8Array[] = [];
  let size = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.byteLength;
    if (size > max) {
      await reader.cancel().catch(() => undefined);
      return refuse(413, "too_large");
    }
    chunks.push(value);
  }
  return new Request(request.url, { method: request.method, headers: request.headers, body: new Blob(chunks) });
}
