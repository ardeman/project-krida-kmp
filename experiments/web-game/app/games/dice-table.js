// What ular tangga and ludo share around their 3D board: the players, whose turn it is, and the die
// that is tapped for a short toss or held to spin and thrown far.
import * as audio from "../audio.js";
import { paintRing } from "../dice.js";
import { make, text } from "../dom.js";
import * as gl from "../gl.js";
import * as stars from "../stars.js";
import { t } from "../strings.js";
import { Seats } from "./seats.js";

const HOLD_MS = 500, ANSWER_MS = 4000, ORDER_MS = 1800;

export class DiceTable {
  /** The die lies on the board during the dice-off too, so the shared page shows none. */
  throwsDie = true;

  constructor(ui, board, name) {
    this.ui = ui;
    this.board = board;
    this.far = false;      // the throw on its way was held first
    this.down = null;      // the finger on the die: { id, x, y, spins }
    this.settled = false;  // the order was just thrown out
    this.seats = new Seats(ui, (seat) => this.colorOf(seat));
    this.title = make("b");
    this.line = make("small");
    this.ring = make("span", { className: "ring" });
    this.space = make("div", { className: "space" });
    this.die = make("button", { type: "button", className: "die", ariaLabel: text("ular_roll") });
    this.side = make("div", { className: "side" }, this.seats.el);
    this.status = make("div", { className: "target" }, make("div", {}, this.title, this.line), this.ring, ui.autopilot);
    ui.head.append(make("h2", { className: "upright", textContent: name }));
    ui.tools.prepend(ui.react);
    this.root = make("div", { className: "kapal dadu" }, this.side, this.space, make("div", { className: "panel" }, this.die, this.status));
    ui.body.append(this.root);
    board.resetDie();
    board.onBounce = () => audio.play("die");
    this.listen();
    gl.show(board, ui.stage);
  }

  // —— The die ——

  listen() {
    const { die, board } = this;
    die.onclick = ({ detail }) => { if (!detail) this.throwIt(false); }; // A key; a finger is followed below.
    die.onpointerdown = (event) => {
      if (event.button || this.down || !this.canThrow) return;
      die.setPointerCapture(event.pointerId);
      const down = this.down = { id: event.pointerId, x: event.clientX, y: event.clientY, spins: false };
      board.hold(true);
      down.timer = setTimeout(() => { down.spins = true; board.hold(true, true); audio.play("tap"); }, HOLD_MS);
    };
    die.onpointermove = (event) => {
      const { down } = this;
      if (down?.id === event.pointerId) board.drag(event.clientX - down.x, event.clientY - down.y);
    };
    die.onpointerup = (event) => {
      const { down } = this;
      if (down?.id !== event.pointerId) return;
      this.letGo();
      this.throwIt(down.spins);
    };
    die.onpointercancel = () => { this.letGo(); board.hold(false); };
  }

  letGo() {
    clearTimeout(this.down?.timer);
    this.down = null;
  }

  /** The countdown waits while the die is in a hand. */
  get holding() { return !!this.down; }
  get canThrow() { const { busy, table } = this.ui; return !busy && table.canAct && !this.choosing; }
  /** Something else than a throw is asked for. */
  get choosing() { return false; }

  throwIt(far) {
    const { board, ui } = this;
    if (!this.canThrow) return board.hold(false);
    this.far = far;
    board.hold(true, far);
    ui.act(() => ui.table.roll());
    // A throw the host never answered lies still again.
    this.answer = setTimeout(() => { if (!ui.busy && !this.down) board.hold(false); }, ANSWER_MS);
  }

  /** The middle of [seat]'s tile in the view; none for a player at this page, who has the die. */
  tile(seat) {
    if (this.ui.link.isLocal(seat)) return null;
    const stage = this.ui.stage.getBoundingClientRect(), box = this.seats.pills[seat].el.getBoundingClientRect();
    return { x: box.left - stage.left + box.width / 2, y: box.top - stage.top + box.height / 2 };
  }

  /** [seat]'s throw of [face] on the board, until it was read out. */
  async toss(seat, face) {
    const { ui, board } = this, local = ui.link.isLocal(seat);
    clearTimeout(this.answer);
    this.letGo();
    const seconds = board.throwDie(face, local && this.far, seat, this.tile(seat));
    this.far = false;
    await ui.wait(seconds * 1000 + 200);
    audio.say(`die_${face}`);
    if (face === 6 && seat === ui.link.me && !ui.link.shared) stars.rolledSix();
  }

  /** The die goes to whoever is next. */
  recall() { this.board.recall(this.tile(this.ui.table.turn)); }

  // —— Turns ——

  async play(step) {
    const { ui } = this, { link, table } = ui, { opening } = table;
    this.paint();
    if (step.die) {
      await this.toss(step.seat, step.die);
      table.settle();
      // The order is set: every throw stays on the tiles for a moment.
      this.settled = !table.opening;
      this.paint();
      await ui.wait(450);
      this.recall();
      if (table.opening) return;
      await ui.wait(ORDER_MS);
      this.settled = false;
      this.paint();
      return this.sayTurn();
    }
    if (step.seat < 0 || opening) {
      table.settle();
      this.placeAll();
      this.recall();
      return this.paint();
    }
    await this.move(step.seat);
    this.recall();
    this.paint();
    if (table.finished) return ui.wait(700);
    if (this.choosing || (table.picking && !link.isLocal(table.turn))) return;
    if (table.turn === step.seat) { if (link.isLocal(step.seat)) audio.say("roll_again"); } else this.sayTurn();
  }

  sayTurn() {
    const { link, table } = this.ui;
    if (link.shared) audio.play("turn"); else audio.say(table.turn === link.me ? "your_turn" : "their_turn");
  }

  idle() {
    const { table } = this.ui;
    if (!this.down) this.board.hold(false);
    this.recall();
    const call = table.opening && this.canThrow ? `${table.turn} ${table.rounds().length}` : "";
    if (call && call !== this.called) audio.say("dice_off");
    this.called = call;
  }

  // —— Drawing ——

  layout(width, height) {
    const tall = height > width, stage = this.ui.stage.getBoundingClientRect(), box = this.space.getBoundingClientRect();
    const free = { x: box.left - stage.left, y: tall ? box.top - stage.top : 10, width: Math.max(60, box.width), height: Math.max(60, tall ? box.height : height - 20) };
    this.fit(width, height, free, tall);
    const die = this.die.getBoundingClientRect();
    this.board.setSpot({ x: die.left - stage.left + die.width / 2, y: die.top - stage.top + die.height / 2, size: die.width * 0.45 });
    if (!this.ui.busy) this.board.recall(this.tile(this.ui.table.turn));
  }

  /** What to do or what happened, under the die: the whose-turn line and a note. */
  words() {
    const { ui, settled } = this, { link, table } = ui, { turn } = table, name = ui.name(turn), mine = link.isLocal(turn) && !link.shared;
    if (settled) return [mine ? text("ular_dice_off_done_you") : text("ular_dice_off_done", name)];
    if (table.finished) return [""];
    if (table.opening) {
      const tie = table.rounds().length > 1;
      return [ui.busy ? "" : text(`ular_dice_off_${tie ? "tie" : ""}${mine ? (tie ? "_you" : "you") : tie ? "" : "of"}`, name)];
    }
    return [mine ? t.yourTurn : t.turnOf(name), this.note() || (this.canThrow ? t.rollDie : "")];
  }

  paint() {
    const { ui } = this, { link, table } = ui, [words, note = ""] = this.words(), rounds = table.rounds(), order = [...table.order()];
    this.title.textContent = ui.notice || words;
    this.title.classList.toggle("notice", !!ui.notice);
    this.line.textContent = note;
    paintRing(this.ring, ui.seconds, table.turnSeconds);
    this.ring.hidden = !ui.seconds;
    this.status.style.visibility = ui.notice || words ? "" : "hidden"; // Its room stays, so the die does too.
    this.die.disabled = !this.canThrow;
    this.board.setReady(this.canThrow);
    const off = table.opening || this.settled;
    this.seats.paint((line, seat, el) => {
      // During the dice-off the tiles show the throws; then they stand in playing order.
      const face = rounds.findLast((round) => round[seat] > 0)?.[seat], again = table.opening && rounds.length > 1 && seat === table.turn;
      line.textContent = off ? (face && !again ? `🎲 ${face}` : "–") : [this.best(seat), link.isBot(seat) && seat === table.turn && !table.finished && !ui.busy ? t.thinking : ""].filter(Boolean).join(" · ");
      el.style.order = off ? "" : order.indexOf(seat);
    });
    ui.say([ui.notice || words, note].filter(Boolean).join(". "));
  }

  detail() {
    const { link, table } = this.ui;
    return this.best(link.shared ? [...table.places()].indexOf(1) : link.me);
  }

  bubble(seat) { return this.seats.bubble(seat); }

  close() {
    clearTimeout(this.answer);
    this.letGo();
    this.board.rest();
  }
}

/** On/off chips for a game's rules: [key, name of its texts, value] each. */
export const chips = (prefix, list) => list.map(([key, name, value, hint = name]) => ({
  key, value, label: text(`${prefix}_option_${name}`), hint: (on) => text(`${prefix}_hint_${hint}_${on ? "on" : "off"}`),
}));

/** The rules of a room that are not the usual ones, for its line in the lobby. */
export const unusual = (options, playing) => options.filter(({ key, value }) => (playing[key] ?? value) !== value)
  .map(({ label, key }) => (playing[key] ? label : `${label}: ${t.off}`)).join(" · ");
