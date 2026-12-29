// The site's own sign-in (web/public/krida-login.js), so one sign-in serves the whole site.
import { t } from "./strings.js";
import "@site/krida-login.js";
import { WebBoard } from "@rules";

const login = window.KridaLogin;
const USER_KEY = "kridaMerchUser"; // Kept next to the session by krida-login.js.
const ROOM_KEY = "krida.invite";
// Google and Apple only return to krida.ardeman.com, so development signs in a made-up player.
const DEV_KEY = "krida.devUser";
const api = WebBoard.getInstance().relayUrl.replace(/^ws/, "http");

const parse = (text) => { try { return JSON.parse(text); } catch { return null; } };

/** The signed-in player `{name, avatar?}`, or null. Finishes a sign-in that just came back. */
export async function load() {
  if (import.meta.env.DEV) return parse(localStorage.getItem(DEV_KEY));
  await login.finish();
  const token = login.game();
  if (!token) return null;
  const known = parse(localStorage.getItem(USER_KEY)) ?? {};
  try {
    const answer = await fetch(`${api}/v1/me`, { headers: { authorization: `Bearer ${token}` }, signal: AbortSignal.timeout(5000) });
    if (answer.status === 401) {
      login.dropGame();
      return null;
    }
    if (!answer.ok) return known;
    const { user } = await answer.json();
    localStorage.setItem(USER_KEY, JSON.stringify(user));
    return user;
  } catch {
    return known; // Offline or slow: the session is still here.
  }
}

/** Wires the Google and Apple buttons in [root]; [room] is kept for after the sign-in. */
export function buttons(root, room, signedIn, fail) {
  if (import.meta.env.DEV) {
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
  return WebBoard.getInstance().parseRoom(room) ?? "";
}

export function signOut() {
  localStorage.removeItem(DEV_KEY);
  return import.meta.env.DEV ? undefined : login.signOut();
}

export const explain = (error) => login.message(error);
