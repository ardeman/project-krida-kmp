import { WebCongklakBoard } from "@rules";
import * as audio from "../audio.js";
import { make } from "../dom.js";
import { paintRing } from "../dice.js";
import * as gl from "../gl.js";
import { paintFace } from "../people.js";
import * as stars from "../stars.js";
import { t } from "../strings.js";
import { eventIn, nearest } from "../points.js";
import { Board } from "./congklak-board.js";

// Same timing as the apps.
const PICKUP_MS = 260, SOW_MS = 170, SETTLE_MS = 320, REST_MS = 280;
const SEAT_COLORS = ["#d64b3c", "#3f7fd0"];
const shapes = WebCongklakBoard.getInstance();
const HOLES = shapes.holes;
const pitOf = (seat, hole) => seat * (HOLES + 1) + hole;

let made = null;
const board = () => (made ??= new Board());

export const congklak = {
  id: "congklak",
  seats: { min: 2, max: 2, usual: 2 },
  turned: true,
  options: [
    { key: "afterStore", label: t.afterStore, value: true, hint: (on) => (on ? t.afterStoreOn : t.afterStoreOff) },
    { key: "storeNext", label: t.storeNext, value: false, hint: (on) => (on ? t.storeNextOn : t.storeNextOff) },
  ],
  lobby: () => "",
  rules({ afterStore, storeNext }) {
    const list = [...t.ruleList];
    if (storeNext) list[2] = t.ruleStoreNext;
    if (!afterStore) list.splice(4, 2, t.ruleAnytime);
    return list;
  },
  backdrop(stage) {
    gl.show(board(), stage);
    board().setSeat(0);
    board().showRings([]);
    board().setSeeds(shapes.start());
    return (width, height) => board().resize(width, height);
  },
  dress(player) { board().setSkin(player?.boardId ?? "congklak_board_teak", player?.seedsId ?? "congklak_seeds_classic"); },
  open: (ui) => new Congklak(ui),
};

const PILL = '<span class="face"></span><b></b><span class="line"></span><span class="ring"></span><span class="link" hidden><u></u><u></u><u></u><u></u></span>';

class Congklak {
  constructor(ui) {
    this.ui = ui;
    const { link, table } = ui;
    this.hinted = -1;
    this.pits = [];
    this.middles = [];
    this.root = make("div", { id: "pits" });
    this.root.onpointerup = (event) => { if (!event.button) this.tap(event); };
    const pill = () => make("div", { className: "pill", innerHTML: PILL });
    const bubble = () => make("p", { className: "bubble", hidden: true });
    this.near = { pill: pill(), bubble: bubble() };
    this.far = { pill: pill(), bubble: bubble() };
    this.direction = make("p", { id: "direction" });
    ui.stage.insertBefore(this.root, ui.hud);
    ui.head.append(make("div", { className: "seat" }, this.far.pill, this.far.bubble));
    ui.body.append(make("footer", {}, this.direction,
      make("div", { className: "seat" }, this.near.bubble, this.near.pill, ui.autopilot, ui.react)));
    const tag = (seat) => (link.shared ? [t.p1Tag, t.p2Tag][seat] : seat === link.me ? t.youTag : link.hosting && link.isBot(seat) ? t.botTag : link.nameOf(seat).toUpperCase().slice(0, 8));
    this.build(link.me, [tag(0), tag(1)]);
    gl.show(board(), ui.stage);
    board().setSeat(link.me);
    ui.hint.onclick = () => { this.hinted = table.hint(); this.paint(); };
  }

  /** One element per pit, for [me]'s side: my holes are real buttons, so keys and readers work. */
  build(me, tags) {
    const { ui } = this, { link, table } = ui;
    this.pits = [...Array(shapes.pits).keys()].map((pit) => {
      const store = shapes.isStore(pit), seat = Math.floor(pit / (HOLES + 1)), mine = seat === me, local = !store && link.isLocal(seat);
      const el = make(local ? "button" : "div", { className: `pit ${store ? "store" : "hole"} ${mine ? "mine" : "theirs"}` });
      const count = make("b");
      el.append(count);
      if (store) el.append(make("i", { textContent: tags[seat] }));
      if (local) { el.disabled = true; el.onclick = (event) => { if (!event.detail) ui.act(() => table.play(pit % (HOLES + 1))); }; }
      return { el, count };
    });
    // Left to right on screen, for the Tab key.
    const mine = [...Array(HOLES).keys()].reverse().map((hole) => pitOf(me, hole));
    const rest = [...this.pits.keys()].filter((pit) => !mine.includes(pit));
    this.root.replaceChildren(...[...mine, ...rest].map((pit) => this.pits[pit].el));
  }

  layout(width, height) {
    const at = this.middles = board().resize(width, height);
    this.ui.stage.style.setProperty("--gap", `${Math.hypot(at[0][0] - at[1][0], at[0][1] - at[1][1])}px`);
    this.pits.forEach(({ el }, pit) => { el.style.translate = `${at[pit][0]}px ${at[pit][1]}px`; });
  }

  tap(event) {
    const { ui } = this, { link, table } = ui, at = this.middles;
    if (at.length < shapes.pits) return;
    const [x, y] = eventIn(event), reach = Math.hypot(at[1][0] - at[0][0], at[1][1] - at[0][1]) * 0.6;
    if (!ui.busy && table.canAct) {
      const holes = [...Array(HOLES).keys()].map((hole) => at[pitOf(table.turn, hole)]);
      const hole = nearest(holes, x, y, reach);
      if (hole >= 0 && table.canPlay(hole)) return ui.act(() => table.play(hole));
    }
    if (!ui.canPoint) return;
    const pit = nearest(at, x, y, reach);
    if (pit >= 0) ui.point(pit);
  }

  at(spot) { return this.middles[spot] ?? null; }

  draw() {
    const { table } = this.ui;
    board().setSeeds(table.targets());
    table.counts().forEach((n, pit) => {
      const { el, count } = this.pits[pit];
      count.textContent = n;
      if (el.tagName === "BUTTON") el.setAttribute("aria-label", t.hole(HOLES - (pit % (HOLES + 1)), n));
    });
    this.status();
  }

  paint() { this.draw(); }

  status() {
    const { ui } = this, { link, table, busy } = ui, { me } = link;
    const open = busy ? [] : [...Array(HOLES).keys()].filter((hole) => table.canPlay(hole));
    if (!open.includes(this.hinted)) this.hinted = -1;
    this.pits.forEach(({ el }, pit) => {
      if (el.tagName === "BUTTON") el.disabled = Math.floor(pit / (HOLES + 1)) !== table.turn || !open.includes(pit % (HOLES + 1));
    });
    board().showRings((this.hinted < 0 ? open : [this.hinted]).map((hole) => pitOf(table.turn, hole)));
    const active = busy ? busy.seat : table.finished ? -1 : table.turn;
    const line = (seat) => {
      if (seat !== active) return t.waiting;
      if (busy && table.hand()) return t.sowing(table.hand());
      if (link.shared) return table.opening ? t.throwDie : t.seatTurn;
      if (seat === me && table.opening) return t.yourThrow;
      if (seat === me) return !busy && table.extraTurn ? t.again : t.yours;
      return link.isBot(seat) ? t.thinking : t.theirs;
    };
    for (const [{ pill }, seat] of [[this.near, me], [this.far, 1 - me]]) {
      const part = (selector) => pill.querySelector(selector);
      pill.style.setProperty("--seat", SEAT_COLORS[seat]);
      pill.classList.toggle("active", seat === active);
      paintFace(part(".face"), ui.avatar(seat), link.frameOf(seat));
      part("b").textContent = ui.name(seat) + (ui.level && link.isBot(seat) ? ` · ${t[ui.level]}` : "");
      part(".line").textContent = line(seat);
      paintRing(part(".ring"), link.isLocal(seat) && seat === table.turn && !table.opening ? ui.seconds : 0, table.turnSeconds);
      ui.paintLink(part(".link"), seat);
    }
    // A hint costs an ad in the apps, so against people the web has none.
    ui.hint.hidden = ui.online || !open.length || this.hinted >= 0;
    this.direction.textContent = ui.notice || `↻ ${t.direction}`;
    this.direction.classList.toggle("notice", !!ui.notice);
    ui.say(open.length ? `${link.shared ? `${ui.name(table.turn)}: ` : ""}${line(table.turn)}` : "");
  }

  async play(step) {
    const { ui } = this, { link, table } = ui;
    const steps = table.stepCount;
    for (let i = 0; i < steps; i++) {
      const pit = table.step(i);
      this.draw();
      if (pit >= 0) audio.play(shapes.isStore(pit) ? "store" : "sow");
      await ui.wait(pit < 0 ? PICKUP_MS : SOW_MS);
    }
    if (steps) await ui.wait(SETTLE_MS);
    if (table.settle() && table.captured) {
      audio.play("capture");
      audio.say("shoot");
      if (step.seat === link.me && !link.shared) stars.captured();
    }
    this.draw();
    if (!steps) return;
    // Voice lines need one seat at this page; two people sharing it get the chime.
    if (!table.finished && !table.extraTurn) link.shared ? audio.play("turn") : audio.say(table.turn === link.me ? "your_turn" : "their_turn");
    await ui.wait(REST_MS);
  }

  colorOf(seat) { return SEAT_COLORS[seat]; }
  record(seat) { return { score: this.ui.table.score(seat) }; }
  detail() {
    const { link, table, name } = this.ui;
    const mine = table.score(link.me), theirs = table.score(1 - link.me), lead = mine - theirs;
    if (link.shared) return `${name(0)} ${table.score(0)} · ${name(1)} ${table.score(1)}`;
    return lead > 0 ? t.ahead(mine, lead) : lead < 0 ? t.behind(mine, -lead) : t.even(mine);
  }

  bubble(seat) { return (seat === this.ui.link.me ? this.near : this.far).bubble; }

  close() {
    this.root.remove();
    board().showRings([]);
  }
}
