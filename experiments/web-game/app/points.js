// Board taps: a slightly transparent avatar on the place a player points at.
import { WebKrida } from "@rules";
import { face } from "./people.js";
import { t } from "./strings.js";

const rules = WebKrida.getInstance();
const HALF = 14;
const stage = () => document.getElementById("stage");

let marks = [];
let frame = 0;
let root = null;

function layer() {
  const host = stage();
  if (!root) root = Object.assign(document.createElement("div"), { id: "points" });
  if (root.parentElement !== host) host.append(root);
  return root;
}

function tick() {
  const now = performance.now();
  marks = marks.filter((mark) => now < mark.until);
  const host = layer();
  host.replaceChildren(...marks.map((mark) => {
    const xy = mark.at(mark.spot);
    mark.el.hidden = !xy;
    if (xy) mark.el.style.translate = `${xy[0] - HALF}px ${xy[1] - HALF}px`;
    return mark.el;
  }));
  frame = marks.length ? requestAnimationFrame(tick) : 0;
}

/** Shows [seat]'s avatar at [spot]; [at](spot) is the place in stage pixels, or null. */
export function showPoint(link, seat, spot, at, name) {
  const el = face(link.avatarOf(seat), link.frameOf(seat));
  el.classList.add("point");
  el.setAttribute("aria-label", t.pointHere(name));
  marks = [...marks, { spot, at, el, until: performance.now() + rules.pointShowMs }].slice(-rules.pointMaxShown);
  layer();
  if (!frame) tick();
}

export function clearPoints() {
  cancelAnimationFrame(frame);
  frame = 0;
  marks = [];
  root?.replaceChildren();
}

/** Middle of [el] in [root]'s pixels, even when the stage is turned. */
export function centerIn(el, root = stage()) {
  let x = el.offsetWidth / 2, y = el.offsetHeight / 2, node = el;
  while (node && node !== root) {
    x += node.offsetLeft;
    y += node.offsetTop;
    node = node.offsetParent;
  }
  return node === root ? [x, y] : null;
}

/** A click in [root]'s pixels. */
export function eventIn(event, root = stage()) {
  let x = event.offsetX, y = event.offsetY, node = event.target;
  while (node && node !== root) {
    x += node.offsetLeft;
    y += node.offsetTop;
    node = node.offsetParent;
  }
  return [x, y];
}

/** The nearest [places] entry within [reach] of [x],[y], or -1. [places] is spot → [x, y] or null. */
export function nearest(places, x, y, reach) {
  let hit = -1, best = reach;
  places.forEach((xy, spot) => {
    if (!xy) return;
    const d = Math.hypot(xy[0] - x, xy[1] - y);
    if (d <= best) { best = d; hit = spot; }
  });
  return hit;
}
