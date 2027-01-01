// Ular tangga, as the apps' UlarTanggaView and UlarTanggaScene.
import { WebUlarBoard } from "@rules";
import * as audio from "../audio.js";
import { text } from "../dom.js";
import * as gl from "../gl.js";
import { eventIn, nearest } from "../points.js";
import { DiceBoard } from "./dice-board.js";
import { chips, DiceTable, unusual } from "./dice-table.js";

const shapes = WebUlarBoard.getInstance();
const HOP_MS = 230, SETTLE_MS = 180, JUMP_SPEED = 9;
const CLASSIC = "ular_board_classic";

class Board extends DiceBoard {
  constructor() {
    super({ eye: shapes.cameraEye, target: shapes.cameraTarget, fov: shapes.cameraFov, top: shapes.top });
    this.skin = "";
    this.left = false;
    this.board = this.mesh(undefined);
    this.pad = this.mesh(undefined);
    this.setSkin(CLASSIC);
    for (const snake of shapes.snakes()) this.mesh(gl.geometry(snake));
    this.colors = [...Array(shapes.colors).keys()].map((color) => gl.geometry(shapes.pawn(color)));
  }

  setSkin(skin) {
    if (skin === this.skin) return;
    this.skin = skin;
    this.board.geometry.dispose();
    this.board.geometry = gl.geometry(shapes.board(skin));
    this.setLeft(this.left);
  }

  /** Lying down, the start is on the left of the board, so it stays on screen. */
  setLeft(left) {
    this.left = left;
    this.pad.geometry.dispose();
    this.pad.geometry = gl.geometry(shapes.pad(left, this.skin));
    this.wake();
  }

  setSeats(colors) { this.setPawns(colors.map((color, seat) => [seat, this.colors[color]])); }
}

let made = null;
const board = () => (made ??= new Board());
const options = chips("ular", [["sixRollsAgain", "six_again", true], ["sixToEnter", "six_to_enter", false], ["bounceBack", "bounce", false], ["firstFinishEnds", "first_ends", false]]);

export const ular = {
  id: "ular_tangga",
  seats: { min: 2, max: 4, usual: 2 },
  colors: [...Array(shapes.colors).keys()].map((color) => shapes.color(color)),
  turned: false,
  options,
  lobby: (playing) => unusual(options, playing),
  rules: ({ sixRollsAgain, sixToEnter, bounceBack, firstFinishEnds }) => ["dice_off", sixToEnter ? "six_to_enter" : "start", "ladders", "snakes", bounceBack ? "bounce" : "exact",
    ...(sixRollsAgain ? ["six_again"] : []), firstFinishEnds ? "first_ends" : "last_one"].map((rule) => text(`ular_rule_${rule}`)),
  backdrop(stage) {
    gl.show(board(), stage);
    board().rest();
    board().setSeats([0, 1, 2]);
    [35, 58, 72].forEach((square, seat) => board().place(seat, shapes.spot(square, seat, false, false)));
    return (width, height) => board().cover(width, height, 9);
  },
  dress(player) {
    board().setSkin(player?.ularId ?? CLASSIC);
    board().setDie(player?.diceId ?? "dice_classic");
  },
  open: (ui) => new Ular(ui),
};

class Ular extends DiceTable {
  constructor(ui) {
    super(ui, board(), text("ular_title"));
    this.space.onclick = (event) => this.tap(event);
    this.placeAll();
  }

  tap(event) {
    if (!this.ui.canPoint || !this.board.size) return;
    const [x, y] = eventIn(event);
    const squares = [null, ...[...Array(100).keys()].map((i) => this.at(i + 1))];
    const a = squares[1], b = squares[2];
    const reach = a && b ? Math.hypot(b[0] - a[0], b[1] - a[1]) * 0.7 : 48;
    const spot = nearest(squares, x, y, reach);
    if (spot >= 1) this.ui.point(spot);
  }

  at(spot) {
    if (spot < 1 || spot > 100 || !this.board.size) return null;
    return this.board.project(shapes.anchor(spot));
  }

  colorOf(seat) { return ular.colors[this.ui.table.color(seat)]; }
  spot(seat, after = false) { return this.ui.table.spot(seat, this.board.left, after); }

  placeAll() {
    const { table } = this.ui, seats = [...Array(table.seats).keys()];
    this.board.setSeats(seats.map((seat) => table.color(seat)));
    seats.forEach((seat) => this.board.place(seat, this.spot(seat)));
  }

  fit(width, height, free, tall) {
    if (this.board.left === tall) {
      this.board.setLeft(!tall);
      // Pawns that wait at the start go with it.
      for (let seat = 0; seat < this.ui.table.seats; seat++) if (!this.ui.table.square(seat)) this.board.place(seat, this.spot(seat));
    }
    this.board.resize(width, height, free, [...shapes.bounds(!tall)], tall ? free.x : 8);
  }

  async move(seat) {
    const { ui, board } = this, { table } = ui, { reaches } = table;
    await this.toss(seat, table.face);
    for (const square of table.steps()) {
      board.move(seat, [shapes.spot(square, seat, false, board.left)], (HOP_MS * 0.9) / 1000, 0.7);
      audio.play("step");
      await ui.wait(HOP_MS);
    }
    const way = [...table.jump()], jumps = way.length > 0;
    if (jumps) {
      await ui.wait(160);
      const length = way.slice(1).reduce((sum, [x, , z], i) => sum + Math.hypot(x - way[i][0], z - way[i][2]), 0), seconds = length / JUMP_SPEED + 0.2;
      audio.play(table.climbs ? "store" : "capture");
      audio.say(table.climbs ? "ladder" : "snake");
      board.move(seat, way.slice(1), seconds);
      await ui.wait(seconds * 1000 + 80);
    }
    for (let one = 0; one < table.seats; one++) board.move(one, [this.spot(one, true)], SETTLE_MS / 1000);
    await ui.wait(SETTLE_MS);
    table.settle();
    this.recall();
    this.paint();
    // "Ular!" and "Tangga!" are heard before "roll again".
    await ui.wait(280 + (jumps && table.turn === seat ? 500 : 0));
    if (reaches && !table.finished) audio.play("win");
  }

  note() { return this.ui.table.again && !this.ui.busy ? text("ular_six_again") : ""; }
  best(seat) { return text("result_ular_detail", this.ui.table.square(seat)); }
}
