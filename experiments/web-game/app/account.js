// The site's own sign-in (web/public/krida-login.js), so one sign-in serves the whole site.
import { t } from "./strings.js";
import "@site/krida-login.js";
import { WebKrida } from "@rules";

const login = window.KridaLogin;
const USER_KEY = "kridaMerchUser"; // Kept next to the session by krida-login.js.
const ROOM_KEY = "krida.invite";
// Google and Apple only return to krida.ardeman.com, so development signs in a made-up player, or
// with `?token=` an account of the local relay (vite.config.js passes `/dev-relay` on to it).
const DEV = import.meta.env.DEV;
const DEV_KEY = "krida.devUser", DEV_TOKEN = "krida.devToken";
export const api = DEV ? `${location.origin}/dev-relay` : WebKrida.getInstance().relayUrl.replace(/^ws/, "http");
const devToken = DEV && new URLSearchParams(location.search).get("token");
if (devToken) sessionStorage.setItem(DEV_TOKEN, devToken);
const token = () => (DEV ? sessionStorage.getItem(DEV_TOKEN) : login.game());

const parse = (text) => { try { return JSON.parse(text); } catch { return null; } };

/** Asks the relay as the signed-in player: `{status, body}`, status 0 when it can't be reached. */
export async function call(method, path, body) {
  const bearer = token();
  if (!bearer) return { status: 0, body: "" };
  try {
    const answer = await fetch(api + path, {
      method, body, signal: AbortSignal.timeout(10_000),
      headers: { authorization: `Bearer ${bearer}`, ...(body && { "content-type": "application/json" }) },
    });
    return { status: answer.status, body: await answer.text() };
  } catch {
    return { status: 0, body: "" };
  }
}

/** A WebSocket as the signed-in player. It can't carry headers, so the token goes as a protocol. */
export function socket(path) {
  const bearer = token();
  return bearer ? new WebSocket(api.replace(/^http/, "ws") + path, ["krida", bearer]) : null;
}

/** The signed-in player `{id, name, avatar?}`, or null. Finishes a sign-in that just came back. */
export async function load() {
  if (DEV && !token()) return parse(localStorage.getItem(DEV_KEY));
  if (!DEV) await login.finish();
  if (!token()) return null;
  const known = parse(localStorage.getItem(USER_KEY));
  const { status, body } = await call("GET", "/v1/me?from=play"); // For the browser in the owner's user list.
  if (status === 401) {
    login.dropGame();
    return null;
  }
  if (status !== 200) return known ?? {}; // Offline or slow: the session is still here.
  const { user, prizePoints } = parse(body);
  tickets = prizePoints ?? 0;
  if (!DEV) localStorage.setItem(USER_KEY, JSON.stringify(user));
  return user;
}

/** Saves the player's name, and [avatar] unless null: `{user}`, or `{error}` with the relay's code. */
export async function save(name, avatar) {
  const change = { name, ...(avatar && { avatar }) };
  if (DEV && !token()) {
    const user = { ...parse(localStorage.getItem(DEV_KEY)), ...change };
    localStorage.setItem(DEV_KEY, JSON.stringify(user));
    return { user };
  }
  const { status, body } = await call("PATCH", "/v1/me", JSON.stringify(change));
  const answer = parse(body);
  if (status !== 200 || !answer?.user) return { error: answer?.error ?? "failed" };
  if (!DEV) localStorage.setItem(USER_KEY, JSON.stringify(answer.user));
  return { user: answer.user };
}

/** Prize tickets from weekly cups. */
export let tickets = 0;

/** Plus is on, but its payment failed and has to be renewed. */
export let grace = false;

/** The free days of Plus: when they end while they run, and whether they can still be started. */
export let trialEnd = 0, trialAvailable = false;

function readPlus(answer) {
  grace = answer?.status === "grace";
  trialEnd = answer?.trialEnd ?? 0;
  trialAvailable = !!answer?.trialAvailable;
  return WebKrida.getInstance().hasPlus(answer?.status) || trialEnd > Date.now();
}

/** Starts the free days: true, false when they are used up, or null when the relay can't say. */
export async function startTrial() {
  if (DEV && !token()) return readPlus({ trialEnd: Date.now() + 7 * 86_400_000 });
  const { status, body } = await call("POST", "/v1/plus/trial");
  if (status === 409) return (await plus()); // Used before, or Plus came in the meantime.
  return status === 200 ? readPlus(parse(body)) : null;
}

/** Whether the signed-in player has Krida Plus: true, false, or null when the relay can't say. */
export async function plus() {
  // `?plus=no`, `?plus=trial` or `?plus=unknown` tries the other answers with the made-up player.
  if (DEV && !token()) {
    const answer = new URLSearchParams(location.search).get("plus");
    if (answer === "trial" && !trialEnd) return readPlus({ status: "none", trialAvailable: true });
    return answer === "unknown" ? null : answer !== "no";
  }
  const { status, body } = await call("GET", "/v1/plus");
  if (status !== 200) return null;
  return readPlus(parse(body));
}

/** Wires the Google and Apple buttons in [root]; [room] is kept for after the sign-in. */
export function buttons(root, room, signedIn, fail) {
  if (DEV) {
    for (const button of root.querySelectorAll("[data-provider]")) {
      button.onclick = () => {
        localStorage.setItem(DEV_KEY, JSON.stringify({ id: "dev", name: t.player, provider: button.dataset.provider, avatar: "e12-3" }));
        signedIn();
      };
    }
    return;
  }
  root.addEventListener("click", (event) => {
    if (event.target.closest("[data-provider]")) sessionStorage.setItem(ROOM_KEY, room());
  }, true);
  login.buttons(root, "play", fail);
}

/** The invited room from before the sign-in, once. */
export function takeRoom() {
  const room = sessionStorage.getItem(ROOM_KEY) ?? "";
  sessionStorage.removeItem(ROOM_KEY);
  return WebKrida.getInstance().parseRoom(room) ?? "";
}

export function signOut() {
  localStorage.removeItem(DEV_KEY);
  sessionStorage.removeItem(DEV_TOKEN);
  return DEV ? undefined : login.signOut();
}

export const explain = (error) => login.message(error);
