/**
 * Error log, kept by Workers Logs (docs/online.md, "Relay errors"). One JSON line per
 * problem: where it happened and what broke. The privacy page says traffic is not kept as a
 * log, so nothing here may name a player: no IP, account, room code, name, token or body.
 */

/** Takes out what could point at a person: emails, IP addresses, quoted input, ids and tokens. */
export function scrub(text: string): string {
  return text
    .replace(/[^\s<>"']+@[^\s<>"']+/g, "[email]")
    .replace(/\b(?:\d{1,3}\.){3}\d{1,3}\b/g, "[ip]")
    .replace(/(?:[0-9a-f]{0,4}:){3,}[0-9a-f]{0,4}/gi, "[ip]")
    .replace(/[A-Za-z0-9_\-+/=.]{16,}/g, (word) => (/\d/.test(word) ? "[id]" : word))
    .slice(0, 300);
}

/** The path with everything that is not a plain route word replaced, such as ids and room codes. */
export function route(path: string): string {
  return path.split("/").slice(0, 8)
    .map((part, i) => (part === "" || /^[a-z][a-z_-]{0,23}$/.test(part) || (i === 1 && part === "v1") ? part : "*"))
    .join("/");
}

/** Problems logged since [takeProblems]; only how many, for `GET /v1/health`. */
let problems = 0;

/** How many problems were logged since the last call. */
export function takeProblems(): number {
  const n = problems;
  problems = 0;
  return n;
}

/** Logs an error that was caught. [where] is a fixed name or a [route], never raw input. */
export function logError(where: string, error: unknown): void {
  problems++;
  const e = error instanceof Error ? error : new Error(String(error));
  // A JSON parse error quotes the text it could not read.
  const message = e instanceof SyntaxError ? e.message.replace(/["'`].*["'`]/s, "[input]") : e.message;
  // Tests load the Worker from a data URL, so one stack line can hold the whole bundle.
  const stack = (e.stack ?? "").split("\n").filter((line) => /^\s*at /.test(line)).slice(0, 6)
    .map((line) => line.trim().slice(0, 200));
  console.error(JSON.stringify({ event: "error", where, name: e.name, message: scrub(message), stack }));
}

/** Logs a provider or our own route answering badly; [detail] is its error text, if any. */
export function logFailure(where: string, status: number, detail = ""): void {
  problems++;
  console.error(JSON.stringify({ event: "failure", where, status, detail: scrub(detail) }));
}

/** When each limit was last logged; in memory, so a flood fills no log. */
const limitedAt = new Map<string, number>();

/** Notes that a limit (src/limits.ts) refused someone, at most once a minute per limit. */
export function logLimited(limit: string, path: string): void {
  const now = Date.now();
  if (now - (limitedAt.get(limit) ?? 0) < 60_000) return;
  limitedAt.set(limit, now);
  console.warn(JSON.stringify({ event: "limited", limit, where: route(path) }));
}

/**
 * Makes a Durable Object log what its handlers throw. The error still reaches the runtime.
 * [report] then gets the object's `env`, to count the problem.
 */
export function logThrows<E>(
  type: { prototype: object; name: string }, name: string, report?: (env: E) => Promise<void>,
): void {
  const proto = type.prototype as Record<string, unknown>;
  for (const method of ["fetch", "webSocketMessage", "webSocketClose", "webSocketError", "alarm"]) {
    const original = proto[method];
    if (typeof original !== "function") continue;
    proto[method] = async function (this: unknown, ...args: unknown[]) {
      try {
        return await original.apply(this, args);
      } catch (e) {
        logError(`${name}.${method}`, e);
        const env = (this as { env?: E }).env;
        if (env) await report?.(env);
        throw e;
      }
    };
  }
}
