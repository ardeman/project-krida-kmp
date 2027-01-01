// Ludo, as the apps' LudoView and LudoScene.
import { WebLudoBoard } from "@rules";
import * as audio from "../audio.js";
import { make, text } from "../dom.js";
import * as gl from "../gl.js";
import * as stars from "../stars.js";
import { eventIn, nearest } from "../points.js";
import { DiceBoard } from "./dice-board.js";
import { chips, DiceTable, unusual } from "./dice-table.js";

const shapes = WebLudoBoard.getInstance();
const PAWNS = [...Array(shapes.pawns).keys()];
const HOP_MS = 200, REACH_PX = 72;
const CLASSIC = "ludo_pawn_classic";
const keyOf = (seat, pawn) => seat * PAWNS.length + pawn;

class Board extends DiceBoard {
  constructor() {
    super({ eye: shapes.cameraEye(0), target: shapes.cameraTarget, fov: shapes.cameraFov, top: shapes.top, ludo: true });
    this.mesh(gl.geometry(shapes.board()));
    const ring = gl.geometry(shapes.ring());
    this.rings = PAWNS.map(() => Object.assign(this.mesh(ring), { visible: false }));
    this.made = new Map();
  }

  pawn(color, skin) {
    const key = `${color} ${skin}`;
    if (!this.made.has(key)) this.made.set(key, gl.geometry(shapes.pawn(color, skin)));
    return this.made.get(key);
  }

  /** The seats' pawns, seen from the side of [view]'s yard. */
  setSeats(seats, view) {
    this.setPawns(seats.flatMap(({ color, skin }, seat) => PAWNS.map((pawn) => [keyOf(seat, pawn), this.pawn(color, skin)])));
    this.look.eye = shapes.cameraEye(view);
  }

  /** Gold rings under the pawns that may move. */
  ringAt(spots) {
    this.rings.forEach((ring, i) => {
      ring.visible = i < spots.length;
      if (ring.visible) ring.position.set(spots[i][0], shapes.top, spots[i][2]);
    });
    this.wake();
  }
}

let made = null;
const board = () => (made ??= new Board());
const options = chips("ludo", [["sixToEnter", "six_enter", true], ["sixRollsAgain", "six_again", true], ["captureRollsAgain", "capture_again", true],
  ["blocksStopPassing", "block_pass", true], ["firstFinishEnds", "first_ends", false]]);
/** A lobby leaves out what the shared rules have by themselves, and there towers can be jumped. */
const unsaid = { blocksStopPassing: false };

export const ludo = {
  id: "ludo",
  seats: { min: 2, max: 4, usual: 2 },
  colors: [...Array(shapes.colors).keys()].map((color) => shapes.color(color)),
  turned: false,
  options,
  unsaid,
  lobby: (playing) => unusual(options, { ...unsaid, ...playing }),
  rules: (on) => [on.sixToEnter ? "six_enter" : "any_enter", "path", "start", "exact", "capture", "block", ...(on.blocksStopPassing ? ["block_pass"] : []), "three_sixes",
    ...(on.sixRollsAgain ? ["six_again"] : []), ...(on.captureRollsAgain ? ["capture_again"] : []), on.firstFinishEnds ? "first_ends" : "last_one"].map((rule) => text(`ludo_rule_${rule}`)),
  backdrop(stage) {
    gl.show(board(), stage);
    board().rest();
    board().ringAt([]);
    board().setSeats(ludo.colors.map((_, color) => ({ color, skin: CLASSIC })), 0);
    ludo.colors.forEach((_, color) => PAWNS.forEach((pawn) => board().place(keyOf(color, pawn), shapes.yard(color, pawn))));
    return (width, height) => board().cover(width, height, 8);
  },
  dress(player) { board().setDie(player?.diceId ?? "dice_classic"); },
  open: (ui) => new Ludo(ui),
};

class Ludo extends DiceTable {
  constructor(ui) {
    super(ui, board(), text("ludo_title"));
    // The board draws the pawns; these are for fingers, keys and screen readers.
    this.taps = make("div", { className: "taps" }, ...PAWNS.map((pawn) => {
      const button = make("button", { type: "button", ariaLabel: text("ludo_token_n", pawn + 1), hidden: true });
      button.onclick = (event) => { if (event.detail) this.tap(event); else this.pick(pawn); };
      return button;
    }));
    this.space.onclick = (event) => this.tap(event);
    ui.body.prepend(this.taps);
    this.placeAll();
  }

  colorOf(seat) { return ludo.colors[this.ui.table.color(seat)]; }

  placeAll() {
    const { link, table } = this.ui, seats = [...Array(table.seats).keys()];
    // Your color is bottom-left; the first player's when people share the page.
    this.board.setSeats(seats.map((seat) => ({ color: table.color(seat), skin: table.pawnsOf(seat) })), table.color(link.shared ? 0 : link.me));
    for (const seat of seats) for (const pawn of PAWNS) this.board.place(keyOf(seat, pawn), table.spot(seat, pawn, false));
  }

  fit(width, height, free) {
    this.board.resize(width, height, free, [...shapes.bounds()]);
    this.paintPicks();
  }

  // —— Picking a pawn ——

  get choosing() { return this.ui.table.picking; }
  get legal() { return this.ui.busy ? [] : [...this.ui.table.legal()]; }

  pick(pawn) {
    const { ui } = this;
    if (!this.legal.includes(pawn)) return;
    audio.play("tap");
    ui.act(() => ui.table.move(pawn));
  }

  /** Moves the pawn nearest to the finger. A tap that is not a move points at the nearest cell. */
  tap(event) {
    const { turn } = this.ui.table, [x, y] = eventIn(event);
    const near = this.legal.map((pawn) => {
      const [px, py] = this.board.project(this.board.at(keyOf(turn, pawn)));
      return [Math.hypot(px - x, py - y), pawn];
    }).sort((a, b) => a[0] - b[0])[0];
    if (near?.[0] <= REACH_PX) return this.pick(near[1]);
    if (!this.ui.canPoint) return;
    const cells = [...Array(shapes.grid * shapes.grid).keys()].map((spot) => this.at(spot));
    const reach = cells[0] && cells[1] ? Math.hypot(cells[1][0] - cells[0][0], cells[1][1] - cells[0][1]) * 0.7 : REACH_PX;
    const spot = nearest(cells, x, y, reach);
    if (spot >= 0) this.ui.point(spot);
  }

  at(spot) {
    if (spot < 0 || spot >= shapes.grid * shapes.grid || !this.board.size) return null;
    const [cx, cz] = shapes.cell(spot);
    return this.board.project([cx, shapes.top, cz]);
  }

  paintPicks() {
    const { table } = this.ui, { legal } = this, spots = legal.map((pawn) => table.spot(table.turn, pawn, false));
    this.board.ringAt(spots);
    [...this.taps.children].forEach((button, pawn) => {
      const i = legal.indexOf(pawn);
      button.hidden = i < 0;
      if (i < 0 || !this.board.size) return;
      const [x, y] = this.board.project(spots[i]);
      button.style.translate = `${x}px ${y}px`;
    });
  }

  paint() {
    super.paint();
    this.paintPicks();
  }

  idle() {
    super.idle();
    const { table } = this.ui, key = this.legal.length ? table.clockKey : "";
    if (key && key !== this.asked) audio.say("pick");
    this.asked = key;
  }

  async move(seat) {
    const { ui, board } = this, { link, table } = ui, { face, pawn } = table;
    board.ringAt([]);
    if (face) await this.toss(seat, face);
    if (pawn >= 0) {
      const path = [...table.path()], captures = [...table.captures()], home = table.reachesHome, back = new Set(captures.map((one) => keyOf(...one)));
      await ui.wait(180);
      board.move(keyOf(seat, pawn), path, (path.length * HOP_MS) / 1000, 0.35);
      // Pawns it leaves or joins settle: a tower shrinks, another color moves aside.
      for (let one = 0; one < table.seats; one++) for (const other of PAWNS) {
        const key = keyOf(one, other), now = table.spot(one, other, false), next = table.spot(one, other, true);
        if (key !== keyOf(seat, pawn) && !back.has(key) && next.some((v, i) => v !== now[i])) board.move(key, [next], 0.25, 0.15);
      }
      for (const _ of path) {
        audio.play("step");
        await ui.wait(HOP_MS);
      }
      if (home) audio.say("home");
      await ui.wait(80);
      for (const [one, other] of captures) board.move(keyOf(one, other), [table.spot(one, other, true)], 0.35, 0.5);
      if (captures.length) {
        audio.play("capture");
        audio.say("captured");
        if (seat === link.me && !link.shared) stars.captured();
        await ui.wait(400);
      }
      // "Kena!" and "Masuk rumah!" are heard before the next line.
      if (captures.length || home) await ui.wait(500);
    }
    table.settle();
    this.placeAll();
    this.recall();
    this.paint();
    await ui.wait(460);
  }

  note() {
    const { busy, table } = this.ui;
    if (busy) return "";
    if (this.legal.length) return text("ludo_pick_token");
    return table.burned ? text("ludo_burned_six") : table.captureAgain ? text("ludo_capture_again") : table.sixAgain ? text("ular_six_again") : "";
  }

  best(seat) { return text("result_ludo_detail", this.ui.table.home(seat)); }
}
