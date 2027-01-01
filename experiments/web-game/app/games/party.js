// What Penyusup and Werewolf share: the scene with everyone's name plates, and the panel that says
// what to do now. Parts are rebuilt only when what they show changes, so a tap is never lost.
import * as audio from "../audio.js";
import { paintRing } from "../dice.js";
import { make, text } from "../dom.js";
import * as gl from "../gl.js";
import { paintFace } from "../people.js";
import { centerIn } from "../points.js";
import { COLORS } from "./seats.js";
import { calm } from "./cast.js";

const EDGE = 4;

/** Rebuilds what is in [el] when [key] is new. */
export function swap(el, key, build) {
  const now = JSON.stringify(key);
  if (el.dataset.key === now) return;
  el.dataset.key = now;
  el.replaceChildren(...build());
}

export const heading = (words) => make("h3", { textContent: words });
export const note = (words, className = "") => make("p", { className, textContent: words });
export const button = (words, onclick, { className = "primary", disabled = false } = {}) => make("button", { type: "button", className, textContent: words, disabled, onclick });
export const row = (...children) => make("div", { className: "row" }, ...children);

export class Party {
  constructor(ui, cast, name, className) {
    this.ui = ui;
    this.cast = cast;
    this.picked = -1;
    /** The line that waits for the player it is about, or "". */
    this.asking = "";
    this.beating = false;
    this.still = calm.matches;
    this.deals = ui.table.deals;
    this.info = make("small");
    this.ring = make("span", { className: "ring" });
    this.top = make("div", { className: "top" });
    this.mid = make("div", { className: "mid" });
    this.low = make("div", { className: "low" });
    this.side = make("section", { className: "ask" }, this.top, this.mid, this.low);
    this.notice = make("p", { className: "notice", hidden: true });
    this.skipper = make("button", { type: "button", className: "secondary skip", textContent: text("penyusup_skip"), hidden: true, onclick: () => this.skip() });
    this.plates = [...Array(ui.table.seats).keys()].map((seat) => this.makePlate(seat));
    this.scene = make("div", { className: `scene${ui.table.seats > 6 ? " many" : ""}` }, ...this.plates.map(({ el }) => el), this.notice, this.skipper);
    this.el = make("div", { className: `party ${className}` }, this.scene, this.side);
    ui.head.append(make("div", { className: "head" }, make("div", {}, make("h2", { textContent: name }), this.info), this.ring));
    ui.tools.prepend(ui.react);
    ui.body.append(this.el);
    this.el.append(ui.autopilot);
    gl.show(cast, this.scene);
  }

  makePlate(seat) {
    const face = make("span", { className: "face" }), name = make("b"), marks = make("span"), line = make("small");
    const bars = make("span", { className: "link", innerHTML: "<u></u><u></u><u></u><u></u>" }), bubble = make("span", { className: "bubble", hidden: true });
    const el = make("button", { type: "button", className: "plate", onclick: () => { audio.play("tap"); this.tap(seat); } }, make("span", { className: "who" }, face, name, marks), line, bars, bubble);
    el.style.setProperty("--seat", COLORS[seat]);
    return { el, face, name, marks, line, bars, bubble };
  }

  /** [about](seat): { line, marks, can, picked, lit, out } of its plate. */
  paintPlates(about) {
    const { ui } = this, { link } = ui;
    this.plates.forEach((plate, seat) => {
      const { line = "", marks = "", can = false, picked = false, lit = false, out = false } = about(seat);
      paintFace(plate.face, ui.avatar(seat), link.frameOf(seat));
      plate.name.textContent = ui.name(seat);
      plate.marks.textContent = marks;
      plate.line.textContent = line;
      ui.paintLink(plate.bars, seat);
      plate.el.disabled = !can && !ui.canPoint;
      for (const [name, on] of Object.entries({ picked, lit, out })) plate.el.classList.toggle(name, on);
      if (can) plate.el.setAttribute("aria-pressed", String(picked)); else plate.el.removeAttribute("aria-pressed");
    });
    this.arrange();
  }

  /** Each plate over (or under) its seat, inside the scene; one that would cover another moves up. */
  arrange() {
    const { clientWidth: width, clientHeight: height } = this.scene;
    const aside = this.ui.table.seats > 6 ? 34 : 0, fit = (value, size, all) => Math.max(EDGE, Math.min(value, all - size - EDGE));
    const spots = this.cast.spots(), boxes = this.plates.map(({ el }, seat) => {
      const { x, y, below, side } = spots[seat], w = el.offsetWidth, h = el.offsetHeight;
      return { el, below, w, h, x: fit(x - w / 2 + side * aside, w, width), y: fit(below ? y + EDGE : y - h, h, height) };
    });
    const placed = [];
    // The front row first, then from near to far.
    for (const box of boxes.sort((a, b) => b.below - a.below || b.y + b.h - a.y - a.h)) {
      for (let hit; (hit = placed.find((one) => box.x < one.x + one.w && one.x < box.x + box.w && box.y < one.y + one.h && one.y < box.y + box.h)) && hit.y - box.h - 2 >= EDGE;) box.y = hit.y - box.h - 2;
      placed.push(box);
      box.el.style.left = `${box.x}px`;
      box.el.style.top = `${box.y}px`;
    }
  }

  layout() {
    this.cast.resize(this.scene.clientWidth, this.scene.clientHeight);
    this.arrange();
  }

  paintFrame() {
    const { ui } = this, { table } = ui;
    paintRing(this.ring, table.finished ? 0 : ui.seconds, table.turnSeconds);
    this.ring.hidden = table.finished || !ui.seconds;
    this.notice.textContent = ui.notice;
    this.notice.hidden = !ui.notice;
    this.skipper.hidden = !this.beating;
  }

  /** Buttons for the ready-made lines; one about a player waits for a tap on their plate. */
  chips(ids, label) {
    return make("div", { className: "chips lines" }, ...ids.map((id) => {
      const chip = make("button", { type: "button", textContent: label(id) });
      chip.setAttribute("aria-pressed", String(this.asking === id));
      chip.onclick = () => {
        audio.play("tap");
        const needs = this.ui.table.needsTarget(id);
        if (!needs) this.ui.link.claim(id, -1);
        this.asking = needs && this.asking !== id ? id : "";
        this.paint();
      };
      return chip;
    }));
  }

  /** Sends the waiting line about [seat]. */
  tell(seat) {
    this.ui.link.claim(this.asking, seat);
    this.asking = "";
    this.paint();
  }

  /** True once for every new match at this table. */
  redealt() {
    const { deals } = this.ui.table, again = deals !== this.deals;
    this.deals = deals;
    return again;
  }

  /** Lets the scene that now plays end. */
  async watch() {
    if (!this.cast.model.beating) return;
    this.beating = true;
    this.paint();
    await this.cast.over();
    this.beating = false;
  }

  skip() {
    this.still = true;
    this.cast.skip();
  }

  /** A move that crossed the end of its phase: the board already shows what happened. */
  refused() { return true; }
  bubble(seat) { return this.plates[seat].bubble; }
  at(spot) { return this.plates[spot] ? centerIn(this.plates[spot].el) : null; }

  close() {
    this.cast.forget();
  }
}
