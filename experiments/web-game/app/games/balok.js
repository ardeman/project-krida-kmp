// Balok, as the apps' BalokView and BalokScene: one wood board seen from straight above, three
// pieces to drag or tap into place, and lines that shatter.
import { Color, InstancedMesh, Matrix4, Mesh, MeshBasicMaterial, PerspectiveCamera, Scene } from "three";
import { WebBalokBoard, WebBalokShatter } from "@rules";
import * as audio from "../audio.js";
import { paintRing } from "../dice.js";
import { make, text } from "../dom.js";
import * as gl from "../gl.js";
import * as stars from "../stars.js";
import { centerIn } from "../points.js";
import { t } from "../strings.js";
import { Seats } from "./seats.js";

const shapes = WebBalokBoard.getInstance();
const SIZE = shapes.size, CELLS = SIZE * SIZE;
const CAMERA = 24;
const TURN_SAY_MS = 1200, OUT_MS = 1600, DRAG_PX = 8;
const all = [...Array(CELLS).keys()];

/** The board with its blocks. Frames are drawn only while a line shatters. */
class Board3d {
  constructor() {
    this.scene = new Scene();
    this.camera = new PerspectiveCamera(30, 1, 1, 100);
    this.camera.up.set(0, 0, -1);
    this.camera.position.set(0, CAMERA + shapes.top, 0);
    this.camera.lookAt(0, 0, 0);
    this.wood = gl.geometry(shapes.board());
    this.block = gl.geometry(shapes.block());
    // White blocks times the color of whoever placed them.
    this.material = new MeshBasicMaterial({ vertexColors: true });
    const many = (count) => Object.assign(new InstancedMesh(this.block, this.material, count), { frustumCulled: false, count: 0 });
    this.blocks = many(CELLS);
    this.shards = many(shapes.maxShards);
    this.scene.add(new Mesh(this.wood, gl.paint), this.blocks, this.shards);
    this.shatter = new WebBalokShatter();
    this.frame = 0;
  }

  /** [cover]: the board fills the view and is cut off, for the menu. */
  resize(width, height, cover = false) {
    gl.resize(this, width, height);
    const { camera } = this;
    camera.aspect = width / height;
    const half = cover ? Math.min(shapes.fitHalf, shapes.fitHalf / camera.aspect) : shapes.fitHalf;
    camera.fov = (2 * Math.atan(half / CAMERA) * 180) / Math.PI;
    camera.updateProjectionMatrix();
    this.wake();
  }

  /** [seats]: who has each cell, -1 for nobody; [tint](seat) is the color of their blocks. */
  show(seats, tint) {
    let n = 0;
    seats.forEach((seat, cell) => {
      if (seat < 0) return;
      this.blocks.setMatrixAt(n, new Matrix4().makeTranslation(...shapes.cell(cell)));
      this.blocks.setColorAt(n++, new Color(...tint(seat)));
    });
    this.blocks.count = n;
    this.blocks.instanceMatrix.needsUpdate = true;
    if (this.blocks.instanceColor) this.blocks.instanceColor.needsUpdate = true;
    this.wake();
  }

  blast(rows, cols, color) {
    this.shatter.play(rows, cols);
    for (let i = 0; i < shapes.maxShards; i++) this.shards.setColorAt(i, new Color(...color));
    this.shards.instanceColor.needsUpdate = true;
    this.last = performance.now();
    this.wake();
  }

  wake() { this.frame ||= requestAnimationFrame((time) => this.draw(time)); }

  draw(time) {
    this.frame = 0;
    const { shatter, shards } = this;
    if (shatter.active) shatter.step(Math.max(0, time - this.last) / 1000);
    this.last = time;
    let n = 0;
    for (let i = 0; shatter.active && i < shatter.count; i++) {
      if (shatter.visible(i)) shards.setMatrixAt(n++, new Matrix4().fromArray(shatter.matrix(i)));
    }
    shards.count = n;
    shards.instanceMatrix.needsUpdate = true;
    gl.render(this, this.scene, this.camera);
    if (shatter.active) this.wake();
  }

  close() {
    cancelAnimationFrame(this.frame);
    this.blocks.dispose();
    this.shards.dispose();
    this.material.dispose();
    this.wood.dispose();
    this.block.dispose();
  }
}

let preview = null, skin = "balok_classic";
/** The pieces lying on the menu's board. */
const SAMPLE = [[9, 10, 11, 12], [19, 20, 27, 28], [34, 42, 43], [30, 38, 46], [49, 50, 51]];
const paintPreview = () => preview.show(all.map((cell) => SAMPLE.findIndex((cells) => cells.includes(cell))), (seat) => shapes.tint(seat, skin));

export const balok = {
  id: "balok",
  seats: { min: 2, max: 4, usual: 4 },
  turned: false,
  options: [
    { key: "clearPlaysAgain", label: text("balok_option_again"), value: false, hint: (on) => text(on ? "balok_hint_again_on" : "balok_hint_again_off") },
  ],
  lobby: ({ clearPlaysAgain }) => (clearPlaysAgain ? text("balok_option_again") : ""),
  rules: ({ clearPlaysAgain }) => ["place", "clear", ...(clearPlaysAgain ? ["again"] : []), "out"].map((rule) => text(`balok_rule_${rule}`)),
  backdrop(stage) {
    preview ??= new Board3d();
    gl.show(preview, stage);
    paintPreview();
    return (width, height) => preview.resize(width, height, true);
  },
  dress(player) {
    skin = player?.balokId ?? "balok_classic";
    if (preview) paintPreview();
  },
  open: (ui) => new Balok(ui),
};

/** Piece [id] drawn with cells of [unit] (a CSS length). */
function pieceOf(id, unit) {
  const cells = [...shapes.piece(id)].map((cell) => [Math.floor(cell / SIZE), cell % SIZE]);
  const el = make("span", { className: "piece" }, ...cells.map(([row, col]) => {
    const cell = make("i");
    cell.style.gridArea = `${row + 1} / ${col + 1}`;
    return cell;
  }));
  el.style.setProperty("--unit", unit);
  return el;
}

class Balok {
  constructor(ui) {
    this.ui = ui;
    const { table } = ui;
    this.board = new Board3d();
    this.picked = -1;   // the slot a tap chose
    this.drag = null;   // { slot, lift, at: [row, col] | null } while a finger moves a piece
    this.pieces = "";   // the tray that is drawn
    this.lines = false; // a line is breaking
    this.outs = [];     // who just ran out of room
    this.seats = new Seats(ui, shapes.seatColor);
    this.title = make("b");
    this.ring = make("span", { className: "ring" });
    this.status = make("div", { className: "target" }, make("div", {}, this.title), this.ring, ui.autopilot);
    this.cells = all.map((cell) => {
      const row = Math.floor(cell / SIZE), col = cell % SIZE;
      const button = make("button", { type: "button", disabled: true, onclick: () => this.tap(row, col) });
      button.setAttribute("aria-label", t.cell(row + 1, col + 1));
      button.onpointerenter = button.onfocus = () => { if (!this.drag && !button.disabled) this.ghost(this.picked, [row, col]); };
      button.onpointerleave = button.onblur = () => { if (!this.drag) this.ghost(); };
      return button;
    });
    this.grid = make("div", { className: "grid" }, ...this.cells);
    this.wood = make("div", { className: "wood" }, this.grid);
    this.space = make("div", { className: "space" }, this.wood);
    this.slots = [...Array(3).keys()].map((slot) => this.slot(slot));
    ui.head.append(make("h2", { textContent: text("balok_title") }));
    ui.tools.prepend(ui.react);
    ui.body.append(make("div", { className: "balok" }, make("div", { className: "side" }, this.seats.el, this.status), this.space,
      make("div", { className: "tray" }, ...this.slots)));
    const inset = `${((shapes.fitHalf - SIZE / 2) / shapes.fitHalf) * 50}%`;
    this.grid.style.inset = inset;
    gl.show(this.board, this.wood);
    this.show(table.board());
  }

  /** A place in the tray: tap to choose the piece, or drag it onto the board. */
  slot(slot) {
    const el = make("button", { type: "button" });
    let from = null, dragged = false;
    el.onclick = () => {
      if (dragged) { dragged = false; return; }
      this.picked = this.picked === slot ? -1 : slot;
      this.ghost();
      this.paint();
    };
    el.onpointerdown = (event) => {
      dragged = false;
      if (event.button || this.drag) return;
      from = [event.clientX, event.clientY];
      el.setPointerCapture(event.pointerId);
    };
    el.onpointermove = ({ clientX: x, clientY: y }) => {
      if (!from) return;
      if (!this.drag) {
        if (Math.hypot(x - from[0], y - from[1]) <= DRAG_PX || !this.free(slot)) return;
        dragged = true;
        this.picked = slot;
        const lift = pieceOf(this.ui.table.tray()[slot], `${this.grid.clientWidth / SIZE}px`);
        lift.classList.add("lift");
        this.ui.stage.append(lift);
        this.drag = { slot, lift, at: null };
        this.paint();
      }
      if (this.drag.slot === slot) this.move(x, y);
    };
    el.onpointerup = () => {
      from = null;
      if (this.drag?.slot !== slot) return;
      const { at } = this.drag;
      this.endDrag();
      if (at) this.put(slot, ...at); else this.paint();
    };
    el.onpointercancel = () => { from = null; if (this.drag?.slot === slot) { this.endDrag(); this.paint(); } };
    return el;
  }

  /** The piece in [slot] may be played now. */
  free(slot) { const { table } = this.ui; return table.canAct && !table.opening && table.tray()[slot] >= 0; }

  /** The finger is at [x], [y]: the piece hangs under it, its shadow lies where it fits. */
  move(x, y) {
    const { drag } = this, { table } = this.ui, box = this.grid.getBoundingClientRect(), cell = box.width / SIZE;
    drag.lift.style.translate = `${x}px ${y}px`;
    const top = table.centered(drag.slot, Math.floor((y - box.top) / cell), Math.floor((x - box.left) / cell));
    const over = x > box.left - cell && x < box.right + cell && y > box.top - cell && y < box.bottom + cell;
    // A slip on the board keeps the last fit; away from it, letting go cancels.
    if (top && over && table.canPlace(drag.slot, ...top)) drag.at = [...top]; else if (!over) drag.at = null;
    if (drag.at) this.ghost(drag.slot, drag.at); else this.ghost();
  }

  endDrag() {
    this.drag?.lift.remove();
    this.drag = null;
    this.picked = -1;
    this.ghost();
  }

  /** Marks the cells the piece in [slot] would cover with its top-left at [at]; nothing without one. */
  ghost(slot = -1, at = null) {
    const { table } = this.ui;
    const covered = at ? [...shapes.piece(table.tray()[slot])].map((cell) => cell + at[0] * SIZE + at[1]) : [];
    this.cells.forEach((button, cell) => button.classList.toggle("ghost", covered.includes(cell)));
  }

  tap(row, col) {
    const { ui } = this, { table } = ui, mine = !ui.busy && table.canAct && !table.opening;
    if (mine && this.picked >= 0 && table.canPlace(this.picked, row, col)) return this.put(this.picked, row, col);
    if (!mine && ui.canPoint) ui.point(row * SIZE + col);
  }

  at(spot) { return this.cells[spot] ? centerIn(this.cells[spot]) : null; }

  put(slot, row, col) {
    this.picked = -1;
    this.ghost();
    this.ui.act(() => this.ui.table.place(slot, row, col));
    this.paint();
  }

  layout() {
    const side = Math.floor(Math.min(this.space.clientWidth, this.space.clientHeight));
    if (side < 1) return;
    this.wood.style.width = this.wood.style.height = `${side}px`;
    this.board.resize(side, side);
  }

  show(seats) {
    const { table } = this.ui;
    this.board.show(seats, (seat) => shapes.tint(seat, table.piecesOf(seat)));
  }

  paint() {
    const { ui } = this, { link, table } = ui, { turn } = table, tray = table.tray();
    const mine = !ui.busy && table.canAct && !table.opening;
    if (!mine) this.endDrag();
    if (this.pieces !== `${tray}`) {
      this.pieces = `${tray}`;
      this.slots.forEach((el, i) => el.replaceChildren(...(tray[i] < 0 ? [] : [pieceOf(tray[i], "var(--slot)")])));
    }
    this.slots.forEach((el, i) => {
      el.disabled = !mine || tray[i] < 0;
      el.setAttribute("aria-pressed", String(this.picked === i));
      el.setAttribute("aria-label", tray[i] < 0 ? t.usedPiece : t.piece(i + 1, shapes.piece(tray[i]).length));
      el.classList.toggle("lifted", this.drag?.slot === i);
    });
    this.cells.forEach((button, cell) => {
      const place = mine && this.picked >= 0 && !this.drag && table.canPlace(this.picked, Math.floor(cell / SIZE), cell % SIZE);
      button.disabled = !!this.drag || !(place || ui.canPoint);
    });
    this.wood.style.setProperty("--seat", shapes.seatColor(turn));
    const name = ui.name(turn), out = this.outs.at(-1);
    const words = ui.notice || (this.lines ? text("balok_line")
      : out >= 0 ? (out === link.me && !link.shared ? text("balok_out") : text("balok_out_named", ui.name(out)))
        : table.opening || table.finished ? "" : link.isLocal(turn) && !link.shared ? text("balok_your_turn") : text("balok_their_turn", name));
    this.title.textContent = words;
    this.status.classList.toggle("line", this.lines);
    this.status.classList.toggle("notice", !!ui.notice);
    paintRing(this.ring, table.opening ? 0 : ui.seconds, table.turnSeconds);
    this.ring.hidden = table.opening || !ui.seconds;
    this.seats.paint((line, seat, el) => {
      line.textContent = this.best(seat);
      el.classList.toggle("gone", table.isOut(seat));
    });
    ui.say(words);
  }

  /** The board is still and the next seat may act. */
  idle() {
    const { table } = this.ui;
    if (!table.canAct || this.spoken === table.moves) return;
    this.spoken = table.moves;
    // Leaves room for a line call that is still being said.
    this.saying = setTimeout(() => audio.say("your_turn"), TURN_SAY_MS);
  }

  async play(step) {
    const { ui } = this, { link, table } = ui, before = [...table.board()];
    clearTimeout(this.saying);
    this.endDrag();
    table.settle();
    this.outs = [];
    clearTimeout(this.clearing);
    const seat = table.lastSeat;
    if (step.seat < 0 || seat < 0) { this.show(table.board()); return this.paint(); }
    audio.play("place");
    const rows = [...table.lastRows()], cols = [...table.lastCols()], lines = rows.length + cols.length;
    if (lines) {
      for (const cell of table.lastCells()) before[cell] = seat;
      // The shards stand in for these blocks.
      this.show(before.map((owner, cell) => (rows.includes(Math.floor(cell / SIZE)) || cols.includes(cell % SIZE) ? -1 : owner)));
      this.board.blast(table.lastRows(), table.lastCols(), shapes.tint(seat, table.piecesOf(seat)));
      this.flash(rows, cols, seat);
      audio.play("shatter");
      audio.say(lines > 1 ? "combo" : "line_clear");
      if (seat === link.me && !link.shared) stars.clearedLines(lines);
      this.lines = true;
      this.paint();
      await ui.wait(shapes.shatterMs);
      this.lines = false;
    }
    this.show(table.board());
    this.outs = [...table.newlyOut];
    this.paint();
    if (!this.outs.length) return;
    audio.play("out");
    audio.say("no_room");
    // The last one out ends the game: heard and seen before the result covers it.
    if (table.finished) await ui.wait(OUT_MS); else this.clearing = setTimeout(() => { this.outs = []; this.paint(); }, OUT_MS);
  }

  /** A gold flash on each line, and its points floating up. */
  flash(rows, cols, seat) {
    const marks = [...rows.map((at) => ["row", at]), ...cols.map((at) => ["col", at])].map(([way, at]) => {
      const el = make("div", { className: `flash ${way}`, ariaHidden: "true" }, make("b", { textContent: `+${shapes.line}` }));
      el.style.setProperty("--at", at);
      el.style.setProperty("--by", shapes.seatColor(seat));
      return el;
    });
    this.grid.append(...marks);
    setTimeout(() => marks.forEach((el) => el.remove()), shapes.shatterMs);
  }

  best(seat) { return text("result_balok_detail", this.ui.table.score(seat)); }

  colorOf(seat) { return shapes.seatColor(seat); }
  record(seat) { return { score: this.ui.table.score(seat) }; }
  detail() {
    const { link, table } = this.ui;
    return this.best(link.shared ? table.places().indexOf(1) : link.me);
  }

  bubble(seat) { return this.seats.bubble(seat); }

  close() {
    clearTimeout(this.saying);
    clearTimeout(this.clearing);
    this.endDrag();
    this.board.close();
  }
}
