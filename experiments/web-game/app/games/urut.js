// Urut Angka, as the apps' UrutView and UrutScene: face-down cards on a wood table, seen from above.
import { Matrix4, Mesh, PerspectiveCamera, Scene } from "three";
import { WebUrutCards } from "@rules";
import * as audio from "../audio.js";
import { paintRing } from "../dice.js";
import { make, text } from "../dom.js";
import * as gl from "../gl.js";
import { paintFace } from "../people.js";
import { t } from "../strings.js";

const WRONG_SAY_MS = 350; // UrutCues.WRONG_SAY_MS
const CAMERA = 40;
// PARTY in ui/SeatColors.kt.
const SEAT_COLORS = ["#3f76bc", "#b0473c", "#3f8a55", "#7b55b4", "#b98218", "#2e8c97"];
const cardsText = (n) => text("urut_lobby_cards", n);

/** The table with its cards. Frames are drawn only while a card turns. */
class Table3d {
  constructor(count, wide) {
    const cards = this.cards = new WebUrutCards(count, wide);
    this.scene = new Scene();
    this.camera = new PerspectiveCamera(30, 1, 1, 100);
    this.camera.up.set(0, 0, -1);
    const shapes = [];
    const shape = (mesh) => { const g = gl.geometry(mesh); shapes.push(g); return g; };
    const add = (g, visible = false) => {
      const mesh = new Mesh(g, gl.paint);
      mesh.matrixAutoUpdate = false;
      mesh.visible = visible;
      this.scene.add(mesh);
      return mesh;
    };
    add(shape(cards.table()), true);
    const card = shape(cards.card()), back = shape(cards.back(false)), under = shape(cards.back(true));
    this.places = [...Array(count).keys()].map(() => ({ card: add(card, true), back: add(back, true), under: add(under) }));
    this.digits = this.places.map((_, i) => add(shape(cards.digits(i + 1))));
    this.gold = add(shape(cards.halo(false)));
    this.red = add(shape(cards.halo(true)));
    this.cross = add(shape(cards.cross()));
    this.shapes = shapes;
    this.marked = -1;
    this.wrong = false;
    this.frame = 0;
    this.look(cards.depth / 2, 0);
  }

  /** [half] the depth in view, around [z]. */
  look(half, z) {
    this.camera.fov = (2 * Math.atan(half / CAMERA) * 180) / Math.PI;
    this.camera.position.set(0, CAMERA + this.cards.top, z);
    this.camera.lookAt(0, 0, z);
    this.camera.updateProjectionMatrix();
  }

  /** [cover]: the table fills the view and is cut off, for the menu. */
  resize(width, height, cover = false) {
    gl.resize(this, width, height);
    this.camera.aspect = width / height;
    this.look(cover ? Math.min(this.cards.depth / 2, this.cards.width / 2 / this.camera.aspect) : this.cards.depth / 2, 0);
    this.wake();
  }

  /** [faces]: the number per place, 0 face down. The [marked] place gets a rim, red when [wrong]. */
  show(faces, marked, wrong, snap = false) {
    this.cards.show(faces, snap);
    this.marked = marked;
    this.wrong = wrong;
    this.wake();
  }

  wake() {
    if (this.frame) return;
    this.last = performance.now();
    this.frame = requestAnimationFrame((time) => this.draw(time));
  }

  draw(time) {
    this.frame = 0;
    const { cards } = this;
    const moving = cards.step(Math.max(0, time - this.last) / 1000);
    this.last = time;
    for (const digit of this.digits) digit.visible = false;
    this.places.forEach(({ card, back, under }, i) => {
      const number = cards.number(i), at = new Matrix4().fromArray(cards.matrix(i));
      back.visible = !number;
      under.visible = !!number;
      const parts = [card, back, under];
      if (number) { this.digits[number - 1].visible = true; parts.push(this.digits[number - 1]); }
      for (const part of parts) this.put(part, at);
    });
    const marked = this.marked >= 0 && cards.settled(this.marked);
    this.gold.visible = marked && !this.wrong;
    this.red.visible = this.cross.visible = marked && this.wrong;
    if (marked) { const at = new Matrix4().fromArray(cards.flat(this.marked)); for (const part of [this.gold, this.red, this.cross]) this.put(part, at); }
    gl.render(this, this.scene, this.camera);
    if (moving) this.frame = requestAnimationFrame((next) => this.draw(next));
  }

  put(mesh, matrix) { mesh.matrix.copy(matrix); mesh.matrixWorldNeedsUpdate = true; }

  close() {
    cancelAnimationFrame(this.frame);
    this.shapes.forEach((shape) => shape.dispose());
  }
}

let preview = null;

export const urut = {
  id: "urut_angka",
  seats: { min: 2, max: 6, usual: 4 },
  turned: false,
  options: [
    { key: "cards", label: text("urut_cards"), value: 12, choices: [[9, text("urut_cards_9")], [12, "12"], [16, text("urut_cards_16")]], hint: () => text("urut_hint") },
  ],
  /** Nine cards are for up to four players; a bigger table plays twelve. */
  fix(options, seats) { return options.cards === 9 && seats > 4 ? { ...options, cards: 12 } : options; },
  lobby: ({ cards }) => (cards ? cardsText(cards) : ""),
  rules: ({ cards }) => [cardsText(cards), ...["order", "wrong", "win", "time", "hint"].map((rule) => text(`urut_rule_${rule}`))],
  backdrop(stage) {
    if (!preview) {
      preview = new Table3d(12, true);
      preview.show(new Int32Array([1, 2, 3, 0, 0, 7, 0, 5, 0, 0, 4, 0]), 2, false, true);
    }
    gl.show(preview, stage);
    return (width, height) => preview.resize(width, height, true);
  },
  dress() {},
  open: (ui) => new Urut(ui),
};

class Urut {
  constructor(ui) {
    this.ui = ui;
    const { link, table } = ui;
    this.spoken = 0;
    // Chosen once: turning the phone must not move a card someone remembers.
    this.board = new Table3d(table.cards, innerWidth > innerHeight);
    this.number = make("b", { className: "number", ariaHidden: "true" });
    this.title = make("b");
    this.line = make("small");
    this.ring = make("span", { className: "ring" });
    this.target = make("div", { className: "target" }, this.number, make("div", {}, this.title, this.line), this.ring, ui.autopilot);
    this.pills = [...Array(table.seats).keys()].map((seat) => {
      const face = make("span", { className: "face" }), name = make("b"), best = make("small");
      const bars = make("span", { className: "link", innerHTML: "<u></u><u></u><u></u><u></u>" }), bubble = make("p", { className: "bubble", hidden: true });
      const el = make("li", { className: "pill" }, face, make("span", { className: "who" }, name, best), bars, bubble);
      el.style.setProperty("--seat", SEAT_COLORS[seat]);
      return { el, face, name, best, bars, bubble };
    });
    this.buttons = [...Array(table.cards).keys()].map((place) => {
      const [left, top, width, height] = this.board.cards.rect(place);
      const button = make("button", { type: "button", disabled: true, onclick: () => ui.act(() => table.play(place)) });
      Object.assign(button.style, { left: `${left * 100}%`, top: `${top * 100}%`, width: `${width * 100}%`, height: `${height * 100}%` });
      return button;
    });
    this.wood = make("div", { className: "wood" }, ...this.buttons);
    this.space = make("div", { className: "space" }, this.wood);
    ui.head.append(make("h2", { textContent: text("urut_title") }));
    ui.tools.prepend(ui.react);
    ui.body.append(make("div", { className: "urut" },
      make("div", { className: "side" }, this.target, make("ul", { className: `seats${table.seats > 4 ? " many" : ""}` }, ...this.pills.map(({ el }) => el))), this.space));
    gl.show(this.board, this.wood);
    this.show(true);
  }

  layout() {
    const { cards } = this.board, aspect = cards.width / cards.depth;
    const width = Math.floor(Math.min(this.space.clientWidth, this.space.clientHeight * aspect)), height = Math.floor(width / aspect);
    if (width < 1 || height < 1) return;
    Object.assign(this.wood.style, { width: `${width}px`, height: `${height}px` });
    this.board.resize(width, height);
  }

  show(snap = false) {
    const { table } = this.ui;
    this.board.show(table.faces(), table.marked, table.phase === "miss", snap);
  }

  paint() {
    const { ui } = this, { link, table } = ui, { turn, phase } = table;
    const mine = !ui.busy && table.canAct && !table.opening;
    table.faces().forEach((number, place) => {
      const button = this.buttons[place];
      button.disabled = !mine || number > 0;
      button.setAttribute("aria-label", number ? text("urut_card_open", place + 1, number) : text("urut_card_closed", place + 1));
    });
    const missed = phase === "miss", you = (seat) => seat === link.me && !link.shared, name = ui.name(turn);
    let title = text("urut_title"), line = "";
    if (missed) {
      title = table.late ? text("urut_time_up") : text("urut_wrong", table.target);
      line = you(table.nextSeat) ? text("urut_closing_you") : text("urut_closing", ui.name(table.nextSeat));
    } else if (phase === "hint") {
      title = text("urut_hint_shown");
      line = you(turn) ? text("urut_hint_next_you") : text("urut_hint_next", name);
    } else if (phase === "play") {
      title = you(turn) ? text("urut_your_turn", table.target) : text(link.isLocal(turn) ? "urut_turn_of" : "urut_their_turn", name, table.target);
      line = link.isLocal(turn) ? text("urut_tap") : "";
    }
    this.number.textContent = table.target;
    this.title.textContent = title;
    this.line.textContent = ui.notice || line;
    this.line.classList.toggle("notice", !!ui.notice);
    this.target.classList.toggle("missed", missed);
    paintRing(this.ring, table.opening ? 0 : ui.seconds, table.turnSeconds);
    this.ring.hidden = missed || table.opening || !ui.seconds;
    this.pills.forEach((pill, seat) => {
      pill.el.classList.toggle("active", seat === turn && !table.finished);
      paintFace(pill.face, ui.avatar(seat), link.frameOf(seat));
      pill.name.textContent = ui.name(seat);
      pill.best.textContent = this.best(seat);
      ui.paintLink(pill.bars, seat);
    });
    ui.say(table.opening || table.finished ? "" : `${title} ${line}`);
  }

  best(seat) { return text("urut_best", this.ui.table.best(seat) || "–"); }

  /** The board is still and the next seat may act. */
  idle() {
    const { link, table } = this.ui;
    if (table.phase !== "play" || table.found || this.spoken === table.turns || !link.isLocal(table.turn)) return;
    this.spoken = table.turns;
    audio.say("your_turn");
  }

  async play(step) {
    const { ui } = this, { link, table } = ui, { turn } = table;
    table.settle();
    if (step.seat < 0) this.spoken = 0; // A new game counts its turns from 1 again.
    this.show();
    this.paint();
    for (const cue of table.cues) {
      if (cue === "FLIP") audio.play("card");
      if (cue === "RIGHT") audio.play("link", table.pitch());
      if (cue === "HINT") { audio.play("peek"); audio.say("urut_hint"); }
      if (cue === "WRONG" || cue === "TIME_UP") {
        audio.play("out");
        // Said for people only: computers miss too often to hear it each time.
        if (!link.isLocal(turn)) continue;
        if (cue === "TIME_UP") audio.say("urut_time"); else ui.wait(WRONG_SAY_MS).then(() => audio.say("urut_wrong"));
      }
    }
  }

  detail() { return text("urut_result_detail", this.ui.table.cards); }

  bubble(seat) { return this.pills[seat].bubble; }

  close() { this.board.close(); }
}
