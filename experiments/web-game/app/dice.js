// The apps' dice-off die (ui/DiceOff.kt, Support/DiceOff.swift): it tumbles while it waits, and
// a throw spins it, hops it and lands it on the host's face. Shape and motion are shared code.
import { WebDie } from "@rules";

const die = WebDie.getInstance();
export const THROW_MS = 1100;
const calm = matchMedia("(prefers-reduced-motion: reduce)");
const channel = (v) => Math.round(Math.min(Math.max(v, 0), 1) * 255);

export class Die {
  constructor(canvas) {
    this.canvas = canvas;
    this.opened = performance.now();
    this.throw = null;
  }

  /** Draws every frame until [stop]. */
  start() {
    if (this.frame) return;
    this.opened = performance.now();
    this.throw = null;
    const next = () => { this.draw(); this.frame = requestAnimationFrame(next); };
    next();
  }

  stop() { cancelAnimationFrame(this.frame); this.frame = 0; }

  /** Throws [face]; [count], the throws so far, makes a repeated face tumble differently. */
  roll(face, count) { this.throw = { from: this.pose(), face, count, at: performance.now() }; }

  progress() { return this.throw && (calm.matches ? 1 : Math.min((performance.now() - this.throw.at) / THROW_MS, 1)); }

  pose() {
    if (this.throw) return die.thrown(this.throw.from, this.throw.face, this.throw.count, this.progress());
    return die.idle(calm.matches ? 0 : (performance.now() - this.opened) / 1000);
  }

  draw() {
    const { canvas } = this, ratio = devicePixelRatio || 1, context = canvas.getContext("2d");
    const width = Math.round(canvas.clientWidth * ratio), height = Math.round(canvas.clientHeight * ratio);
    if (canvas.width !== width || canvas.height !== height) { canvas.width = width; canvas.height = height; }
    context.clearRect(0, 0, width, height);
    const scale = Math.min(width, height) / (2 * die.reach);
    // Rests low in the frame so a hop stays inside it.
    const x = width / 2, y = height - die.reach * scale - (this.throw ? die.hop(this.progress()) : 0) * scale;
    const quads = die.quads(this.pose());
    for (let i = 0; i < quads.length; i += 11) {
      context.beginPath();
      for (let k = 0; k < 8; k += 2) context.lineTo(x + quads[i + k] * scale, y - quads[i + k + 1] * scale);
      context.closePath();
      // The stroke in the same color closes the seams between faces.
      context.fillStyle = context.strokeStyle = `rgb(${channel(quads[i + 8])} ${channel(quads[i + 9])} ${channel(quads[i + 10])})`;
      context.fill();
      context.stroke();
    }
  }
}

/** The apps' CountdownRing in [el]: drains over [total], red for the last 5 s; 0 empties the slot. */
export function paintRing(el, seconds, total) {
  if (!seconds) { el.replaceChildren(); el.className = "ring"; return; }
  if (!el.firstChild) {
    el.innerHTML = '<svg viewBox="0 0 40 40" aria-hidden="true"><circle cx="20" cy="20" r="18"/><circle cx="20" cy="20" r="18" pathLength="1"/></svg><b></b>';
    el.querySelector("circle + circle").style.strokeDashoffset = 1 - seconds / total;
    el.getBoundingClientRect(); // So the first second drains too.
  }
  el.className = `ring${seconds <= 5 ? " urgent" : ""}`;
  el.lastChild.textContent = seconds;
  el.querySelector("circle + circle").style.strokeDashoffset = 1 - (seconds - 1) / total;
}
