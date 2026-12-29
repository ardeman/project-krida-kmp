// Avatars and reactions, drawn from the shared avatar and emote sets.
import { WebKrida } from "@rules";
import { t } from "./strings.js";

const rules = WebKrida.getInstance();
const PERSON = '<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="8.5" r="4"/><path d="M4.5 20.5c.6-4.2 3.6-6.3 7.5-6.3s6.9 2.1 7.5 6.3z"/></svg>';
const BUBBLE_MS = 2600;

/** Draws [avatar] (its `hello` form) in [el], in a ring of color [frame]; the same one twice changes nothing. */
export function paintFace(el, avatar, frame = "") {
  el.style.boxShadow = frame && `0 0 0 3px ${frame}`;
  const key = avatar ?? "";
  if (el.dataset.avatar === key) return;
  el.dataset.avatar = key;
  const { picture, color } = rules.face(avatar ?? null);
  el.style.background = color;
  el.classList.toggle("photo", !!picture && !color);
  const neutral = () => { el.style.background = ""; el.classList.remove("photo"); el.innerHTML = PERSON; };
  if (!picture) return neutral();
  const img = Object.assign(new Image(), { alt: "", referrerPolicy: "no-referrer", onerror: neutral, src: picture });
  el.replaceChildren(img);
}

export function face(avatar, frame) {
  const el = document.createElement("span");
  el.className = "face";
  paintFace(el, avatar, frame);
  return el;
}

/** Buttons for the reactions [ids]; [send] gets the picked one. */
export function buildEmotes(root, ids, send) {
  root.replaceChildren(...ids.map((id) => {
    const button = Object.assign(document.createElement("button"), { textContent: rules.emoteGlyph(id), onclick: () => send(id) });
    button.setAttribute("aria-label", t.emotes[id]);
    return button;
  }));
}

/** Shows reaction [id] of [name] in [el] for a moment. */
export function bubble(el, name, id) {
  const glyph = rules.emoteGlyph(id);
  if (!glyph) return;
  el.textContent = `${glyph} ${name} · ${t.emotes[id] ?? ""}`;
  el.hidden = false;
  clearTimeout(el.timer);
  el.timer = setTimeout(() => { el.hidden = true; }, BUBBLE_MS);
}

/** The QR code of [text] as an SVG, with the quiet zone scanners need. */
export function qrSvg(text) {
  const { size, dark } = rules.qr(text);
  let path = "";
  dark.forEach((on, i) => { if (on) path += `M${(i % size) + 4} ${Math.floor(i / size) + 4}h1v1h-1z`; });
  return `<svg viewBox="0 0 ${size + 8} ${size + 8}" shape-rendering="crispEdges" aria-hidden="true"><path fill="#fff" d="M0 0h${size + 8}v${size + 8}H0z"/><path fill="#2b211a" d="${path}"/></svg>`;
}
