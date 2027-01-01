// Perang kapal, as the apps' PerangKapalView and PerangKapalScene: ships to drag onto your ocean,
// then the enemy's radar to fire at, with your own ocean small beside it.
import { Group, InstancedMesh, Matrix4, Mesh, PerspectiveCamera, Scene, Vector3 } from "three";
import { WebKapalBoard } from "@rules";
import * as audio from "../audio.js";
import { paintRing } from "../dice.js";
import { make, text } from "../dom.js";
import * as gl from "../gl.js";
import { t } from "../strings.js";
import { Seats } from "./seats.js";

const shapes = WebKapalBoard.getInstance();
const SIZE = shapes.size;
const CELLS = [...Array(SIZE * SIZE).keys()], KINDS = [...Array(shapes.kinds).keys()];
const NAMES = ["carrier", "battleship", "cruiser", "sub", "destroyer"].map((ship) => text(`perang_kapal_ship_${ship}`));
const DRAG_PX = 8, PASS_MS = 1500, END_MS = 1600;
// From a shot's sound to its voice line, and from there to whose turn it is; as the apps.
const SAY = { sunk: [450, 1700], hit: [350, 1150], miss: [350, 1450] };
const CLASSIC = "kapal_ship_classic";
const HOME = shapes.center(0);

/** Both grids with ships and pegs. Nothing moves by itself, so a frame is drawn only after a change. */
class Board3d {
  constructor(skin) {
    this.skin = skin;
    this.battle = this.below = false;
    this.scene = new Scene();
    this.camera = new PerspectiveCamera(shapes.cameraFov, 1, 1, 200);
    this.ocean = new Group();
    this.shapes = { ocean: shapes.grid(false), radar: shapes.grid(true), hit: shapes.peg(true), miss: shapes.peg(false), ring: shapes.ring() };
    for (const name in this.shapes) this.shapes[name] = gl.geometry(this.shapes[name]);
    const mesh = (geometry, parent) => { const one = new Mesh(geometry, gl.paint); parent.add(one); return one; };
    const many = (geometry, parent) => {
      const one = Object.assign(new InstancedMesh(geometry, gl.paint, CELLS.length), { frustumCulled: false, count: 0 });
      parent.add(one);
      return one;
    };
    mesh(this.shapes.ocean, this.ocean);
    this.radar = mesh(this.shapes.radar, this.scene);
    this.buildShips();
    this.sides = [this.ocean, this.scene].map((parent) => ({
      ships: KINDS.map(() => mesh(this.hulls[0][0], parent)), hit: many(this.shapes.hit, parent), miss: many(this.shapes.miss, parent), ring: mesh(this.shapes.ring, parent),
    }));
    this.hover = mesh(this.shapes.ring, this.scene);
    this.scene.add(this.ocean);
    this.frame = 0;
    this.show({});
  }

  /** The ships by kind and direction, in the look [skin]. */
  buildShips() { this.hulls = KINDS.map((kind) => [true, false].map((across) => gl.geometry(shapes.ship(kind, across, this.skin)))); }

  setSkin(skin) {
    if (skin === this.skin) return;
    this.skin = skin;
    this.hulls.flat().forEach((hull) => hull.dispose());
    this.buildShips();
  }

  /** Where a mesh made for cell 0 goes to stand on [cell]; [up] onto a deck. */
  spot(cell, radar = false, up = false) {
    const [x, , z] = shapes.center(cell);
    return [x - HOME[0] + (radar ? shapes.radarX : 0), up ? shapes.deck : 0, z - HOME[2]];
  }

  /**
   * [mine] and [sunk]: ships on the ocean and on the radar; [shots]: the ones fired at each of
   * the two; [last]: { cell, radar } of the last shot; [hover]: the cell under the pointer.
   */
  show({ battle = false, mine = [], sunk = [], shots = [[], []], last = null, hover = -1 }) {
    this.radar.visible = battle;
    this.sides.forEach((side, i) => {
      const radar = i === 1, fleet = radar ? sunk : mine, decks = new Set(fleet.flatMap(({ cells }) => [...cells]));
      side.ships.forEach((mesh, kind) => {
        const ship = fleet.find((one) => one.kind === kind);
        mesh.visible = !!ship;
        if (!ship) return;
        mesh.geometry = this.hulls[kind][ship.across ? 0 : 1];
        mesh.position.set(...this.spot(ship.bow, radar));
      });
      for (const name of ["hit", "miss"]) {
        const pegs = shots[i].filter(({ hit }) => hit === (name === "hit"));
        pegs.forEach(({ cell }, n) => side[name].setMatrixAt(n, new Matrix4().makeTranslation(...this.spot(cell, radar, decks.has(cell)))));
        side[name].count = pegs.length;
        side[name].instanceMatrix.needsUpdate = true;
      }
      side.ring.visible = !!last && last.radar === radar;
      if (side.ring.visible) side.ring.position.set(...this.spot(last.cell, radar));
    });
    this.hover.visible = hover >= 0;
    if (hover >= 0) this.hover.position.set(...this.spot(hover, battle));
    if (battle !== this.battle) { this.battle = battle; this.aim(); }
    this.wake();
  }

  /** Looks at the grid to play on, without any zoom or shift. */
  aim() {
    const { camera, ocean, battle } = this, x = battle ? shapes.radarX : 0, [ex, ey, ez] = shapes.cameraEye, [tx, ty, tz] = shapes.cameraTarget;
    ocean.scale.setScalar(battle ? shapes.miniScale : 1);
    ocean.position.set(...(battle ? shapes.miniOffset(this.below) : [0, 0, 0]));
    camera.position.set(ex + x, ey, ez);
    camera.lookAt(tx + x, ty, tz);
    camera.updateMatrixWorld();
    camera.fov = shapes.cameraFov;
    camera.clearViewOffset();
    camera.updateProjectionMatrix();
  }

  /** Extent of [corners] around the middle of the view, in pixels: x0, x1, y0, y1. */
  extent(corners) {
    const [width, height] = this.size, points = corners.map((corner) => new Vector3(...corner).project(this.camera));
    const xs = points.map(({ x }) => (x * width) / 2), ys = points.map(({ y }) => (-y * height) / 2);
    return [Math.min(...xs), Math.max(...xs), Math.min(...ys), Math.max(...ys)];
  }

  zoom(by, x, y) {
    const { camera } = this, half = Math.PI / 360, [width, height] = this.size;
    camera.fov = Math.atan(Math.tan(shapes.cameraFov * half) / by) / half;
    if (x || y) camera.setViewOffset(width, height, -x, -y, width, height);
    camera.updateProjectionMatrix();
    this.wake();
  }

  /** Fits the grid to play on in [free]; beside the radar the small ocean may lie past its left edge. */
  resize(width, height, free, below) {
    gl.resize(this, width, height);
    this.size = [width, height];
    this.below = below;
    this.camera.aspect = width / height;
    this.aim();
    const [px0, px1, py0, py1] = this.extent([...shapes.bounds(this.battle)]);
    const mini = this.battle ? this.extent([...shapes.miniBounds(below)]) : [px0, px1, py0, py1];
    const left = free.x - width / 2, right = left + free.width, top = free.y - height / 2, bottom = top + free.height, edge = below ? left : 8 - width / 2;
    const x1 = Math.max(px1, mini[1]), y0 = Math.min(py0, mini[2]), y1 = Math.max(py1, mini[3]);
    const by = Math.max(0.05, Math.min((right - left) / (px1 - px0), (right - edge) / (x1 - mini[0]), (bottom - top) / (y1 - y0)));
    const from = Math.max(left - px0 * by, edge - mini[0] * by), to = right - x1 * by;
    this.zoom(by, (from + to) / 2, (top + bottom - (y0 + y1) * by) / 2);
  }

  /** Fills the view with the middle of the ocean, for the menu. */
  cover(width, height) {
    gl.resize(this, width, height);
    this.size = [width, height];
    this.camera.aspect = width / height;
    this.aim();
    const x = shapes.cell * 4.9, z = shapes.cell * 4.9;
    const [x0, x1, y0, y1] = this.extent([[-x, shapes.top, -z], [x, shapes.top, -z], [-x, shapes.top, z], [x, shapes.top, z]]);
    this.zoom(Math.max(width / (x1 - x0), height / (y1 - y0)), 0, 0);
  }

  /** The cell of the grid to play on under a point of the view, or -1. */
  pick(x, y) {
    const { camera } = this, [width, height] = this.size;
    const way = new Vector3((x / width) * 2 - 1, 1 - (y / height) * 2, 0.5).unproject(camera).sub(camera.position);
    const far = (shapes.top - camera.position.y) / way.y;
    return far > 0 ? shapes.cellAt(camera.position.x + way.x * far, camera.position.z + way.z * far, this.battle) : -1;
  }

  /** The box around [cell] in the view: left, top, width, height. */
  box(cell) {
    const [x, y, z] = shapes.center(cell), half = shapes.cell / 2, at = x + (this.battle ? shapes.radarX : 0), [width, height] = this.size;
    const [x0, x1, y0, y1] = this.extent([[at - half, y, z - half], [at + half, y, z - half], [at - half, y, z + half], [at + half, y, z + half]]);
    return [x0 + width / 2, y0 + height / 2, x1 - x0, y1 - y0];
  }

  wake() {
    this.frame ||= requestAnimationFrame(() => {
      this.frame = 0;
      gl.render(this, this.scene, this.camera);
    });
  }

  close() {
    cancelAnimationFrame(this.frame);
    this.sides.forEach(({ hit, miss }) => { hit.dispose(); miss.dispose(); });
    for (const geometry of [...Object.values(this.shapes), ...this.hulls.flat()]) geometry.dispose();
  }
}

let preview = null, skin = CLASSIC;

export const kapal = {
  id: "perang_kapal",
  seats: { min: 2, max: 2, usual: 2 },
  turned: false,
  options: [
    { key: "hitPlaysAgain", label: text("perang_kapal_option_again"), value: false, hint: (on) => text(on ? "perang_kapal_hint_again_on" : "perang_kapal_hint_again_off") },
  ],
  lobby: ({ hitPlaysAgain }) => (hitPlaysAgain ? text("perang_kapal_option_again") : ""),
  rules: ({ hitPlaysAgain }) => ["fleet", "place", hitPlaysAgain ? "fire_again" : "fire", "win"].map((rule) => text(`perang_kapal_rule_${rule}`)),
  backdrop(stage) {
    preview ??= new Board3d(skin);
    gl.show(preview, stage);
    preview.show({ mine: shapes.sample() });
    return (width, height) => preview.cover(width, height);
  },
  dress(player) {
    skin = player?.kapalId ?? CLASSIC;
    if (!preview) return;
    preview.setSkin(skin);
    preview.show({ mine: shapes.sample() });
  },
  open: (ui) => new Kapal(ui),
};

/** Ship [kind] seen from above, bow to the left; its width comes from the style sheet. */
function picture(kind) {
  const length = shapes.shipLength(kind), half = shapes.cell / 2, parts = shapes.shipParts(kind), points = shapes.shipOutline(kind);
  const n = (value) => +value.toFixed(3);
  let svg = `<polygon fill="${shapes.shipColor(kind, skin)}" points="${[...points].map(n).join(" ")}"/>`;
  for (let i = 0; i < parts.length; i += 8) {
    const [u0, u1, v0, v1, round, ...rgb] = parts.slice(i, i + 8);
    svg += `<rect x="${n(u0)}" y="${n(v0)}" width="${n(u1 - u0)}" height="${n(v1 - v0)}" rx="${n(round)}" fill="rgb(${rgb.map((c) => Math.round(c * 255)).join()})"/>`;
  }
  const el = make("span", { className: "ship", ariaHidden: "true", innerHTML: `<svg viewBox="0 ${-half} ${n(length)} ${2 * half}">${svg}</svg>` });
  el.style.setProperty("--length", n(length));
  return el;
}

class Kapal {
  constructor(ui) {
    this.ui = ui;
    this.board = new Board3d(skin);
    this.picked = 0;     // the ship a tap on the ocean places, or -1
    this.drag = null;    // { kind, across, bow, lift } while a finger moves a ship; bow -1 before it reached the ocean
    this.start = null;   // where a finger went down on the grid: { x, y, cell, kind }
    this.over = -1;      // the cell under the pointer
    this.waiting = [];   // lines still to be said
    this.seats = new Seats(ui);
    this.title = make("b");
    this.line = make("small");
    this.ring = make("span", { className: "ring" });
    this.side = make("div", { className: "side" }, this.seats.el, make("div", { className: "target" }, make("div", {}, this.title, this.line), this.ring, ui.autopilot));
    this.space = make("div", { className: "space" });
    this.sea = make("div", { className: "sea" }, ...CELLS.map((cell) => {
      const button = make("button", { type: "button" });
      // A finger is followed below; this is for the keyboard and screen readers.
      button.onclick = ({ detail }) => { if (!detail) this.tap(cell); };
      button.onfocus = () => { if (button.matches(":focus-visible")) this.point(cell); };
      button.onblur = () => this.point(-1);
      return button;
    }));
    this.listen();
    this.ships = KINDS.map((kind) => this.shipButton(kind));
    this.ready = make("button", { type: "button", className: "primary", textContent: text("perang_kapal_ready"), onclick: () => { audio.play("tap"); ui.act(() => ui.table.ready()); } });
    this.tray = make("div", { className: "dock" }, ...this.ships, this.ready);
    this.fleets = ["enemy", "your"].map((whose) => {
      const count = make("span"), ships = KINDS.map(picture);
      return { count, ships, el: make("div", { className: "fleet" }, make("b", {}, `${text(`perang_kapal_${whose}_fleet`)} `, count), make("div", {}, ...ships)) };
    });
    this.status = make("div", { className: "fleets" }, ...this.fleets.map(({ el }) => el));
    this.next = make("h2");
    this.cover = make("div", { className: "cover", hidden: true }, make("div", { className: "card" }, this.next,
      make("button", { type: "button", className: "primary", textContent: text("perang_kapal_continue"), onclick: () => this.take() })));
    ui.head.append(make("h2", { className: "upright", textContent: text("perang_kapal_title") }));
    ui.tools.prepend(ui.react);
    ui.body.append(this.sea, make("div", { className: "kapal" }, this.side, this.space, make("div", { className: "panel" }, this.tray, this.status)), this.cover);
    gl.show(this.board, ui.stage);
  }

  // —— Fingers ——

  /** The point of an event in the stage. */
  at({ clientX, clientY }) { const { left, top } = this.ui.stage.getBoundingClientRect(); return [clientX - left, clientY - top]; }

  listen() {
    const { sea } = this;
    sea.onpointerdown = (event) => {
      if (event.button || this.start || this.drag) return;
      const [x, y] = this.at(event), cell = this.board.pick(x, y);
      this.start = { x, y, cell, id: event.pointerId, kind: this.placing ? this.shipOn(cell) : -1 };
      event.target.setPointerCapture(event.pointerId);
      this.point(cell);
    };
    sea.onpointermove = (event) => {
      const [x, y] = this.at(event), { start } = this;
      if (start && start.id !== event.pointerId) return;
      if (start?.kind >= 0 && !this.drag && this.placing && Math.hypot(x - start.x, y - start.y) > DRAG_PX) this.lift(start.kind);
      if (this.drag) this.move(event); else this.point(this.board.pick(x, y));
    };
    sea.onpointerup = (event) => {
      const { start } = this;
      if (start?.id !== event.pointerId) return;
      this.start = null;
      if (event.pointerType !== "mouse") this.over = -1;
      if (this.drag) this.drop(); else this.tap(start.cell);
    };
    sea.onpointercancel = () => { this.start = null; this.endDrag(); this.point(-1); };
    sea.onpointerleave = () => { if (!this.start) this.point(-1); };
  }

  /** A ship of the tray: tap to choose it, or drag it onto the ocean. */
  shipButton(kind) {
    const el = make("button", { type: "button", ariaLabel: NAMES[kind] }, picture(kind));
    let from = null, dragged = false;
    el.onclick = () => {
      if (dragged) { dragged = false; return; }
      audio.play("tap");
      this.picked = kind;
      this.paint();
    };
    el.onpointerdown = (event) => {
      dragged = false;
      if (event.button || this.drag || !this.placing) return;
      from = this.at(event);
      el.setPointerCapture(event.pointerId);
    };
    el.onpointermove = (event) => {
      if (!from) return;
      const [x, y] = this.at(event);
      if (!this.drag) {
        if (Math.hypot(x - from[0], y - from[1]) <= DRAG_PX || !this.placing) return;
        dragged = true;
        this.lift(kind);
      }
      if (this.drag.kind === kind) this.move(event);
    };
    el.onpointerup = () => { from = null; if (this.drag?.kind === kind) this.drop(); };
    el.onpointercancel = () => { from = null; if (this.drag?.kind === kind) { this.endDrag(); this.paint(); } };
    return el;
  }

  /** The person at this page may move ships. */
  get placing() { return this.ui.table.canPlace && !(this.ui.busy && this.ui.link.shared); }
  mine() { const { table } = this.ui; return [...table.fleet(table.viewer)]; }
  shipOn(cell) { return this.mine().find(({ cells }) => cells.includes(cell))?.kind ?? -1; }

  lift(kind) {
    const lift = picture(kind);
    lift.classList.add("lift");
    lift.hidden = true;
    this.ui.stage.append(lift);
    this.picked = kind;
    // A placed ship keeps its direction; a new one starts across.
    const placed = this.mine().find((ship) => ship.kind === kind);
    this.drag = { kind, lift, across: placed?.across ?? true, bow: -1 };
  }

  /** The ship follows the finger cell by cell, wherever it fits. */
  move(event) {
    const { drag } = this, { table } = this.ui, [x, y] = this.at(event), cell = this.board.pick(x, y);
    drag.lift.hidden = cell >= 0 || drag.bow >= 0;
    drag.lift.style.translate = `${x}px ${y}px`;
    if (cell >= 0) {
      const bow = table.bowFor(drag.kind, cell, drag.across);
      if (table.fit(drag.kind, bow, drag.across)) drag.bow = bow;
    }
    this.over = cell;
    this.show();
  }

  drop() {
    const { kind, bow, across } = this.drag;
    this.endDrag();
    this.over = -1;
    if (bow >= 0) this.put(() => this.ui.table.put(kind, bow, across)); else this.paint();
  }

  endDrag() {
    this.drag?.lift.remove();
    this.drag = null;
  }

  point(cell) {
    if (cell === this.over) return;
    this.over = cell;
    this.show();
  }

  tap(cell) {
    const { ui } = this, { table } = ui;
    if (cell < 0) return;
    if (this.placing) {
      if (this.shipOn(cell) >= 0) this.put(() => table.rotate(cell));
      else if (this.picked >= 0) {
        const across = this.mine().find(({ kind }) => kind === this.picked)?.across ?? true;
        this.put(() => table.put(this.picked, table.bowFor(this.picked, cell, across), across));
      }
    } else if (!ui.busy && table.canFire(cell)) {
      audio.play("tap");
      ui.act(() => table.fire(cell));
    } else if (ui.canPoint && !table.canAct && !table.placing && !table.opening && !this.hidden) {
      ui.point(cell);
    }
  }

  at(spot) {
    if (spot < 0 || spot > 99 || this.ui.table.placing || !this.size) return null;
    const [x, y] = this.board.box(spot);
    return [x, y];
  }

  /** Changes the ocean here at once; the host hears of it in its own time, so the clock runs on. */
  put(change) {
    if (!change()) return this.paint();
    audio.play("tap");
    this.pickNext();
    this.paint();
  }

  /** On to the first ship that is not on the ocean yet. */
  pickNext() {
    const placed = this.mine().map(({ kind }) => kind);
    this.picked = KINDS.find((kind) => !placed.includes(kind)) ?? -1;
  }

  /** The next person has the page now. */
  take() {
    const { ui } = this;
    audio.play("tap");
    ui.table.take();
    this.pickNext();
    ui.resume();
  }

  // —— Drawing ——

  layout(width, height) {
    this.size = [width, height];
    const tall = height > width, stage = this.ui.stage.getBoundingClientRect(), box = this.space.getBoundingClientRect();
    // Beside the columns the grid has the whole height, the header's too: nothing is in its middle.
    const free = { x: box.left - stage.left, y: tall ? box.top - stage.top : 8, width: Math.max(60, box.width), height: Math.max(60, tall ? box.height : height - 16) };
    this.board.resize(width, height, free, tall);
    [...this.sea.children].forEach((button, cell) => {
      const [left, top, w, h] = this.board.box(cell);
      Object.assign(button.style, { left: `${left}px`, top: `${top}px`, width: `${w}px`, height: `${h}px` });
    });
  }

  /** The two grids as they are now; nothing on them while the page changes hands. */
  show() {
    const { ui, drag } = this, { table } = ui, { viewer } = table, foe = 1 - viewer;
    if (this.hidden) return this.board.show({ battle: this.board.battle });
    const battle = !table.placing && !table.opening;
    let mine = this.mine();
    if (drag?.bow >= 0) {
      const ship = table.fit(drag.kind, drag.bow, drag.across);
      if (ship) mine = [...mine.filter(({ kind }) => kind !== drag.kind), ship];
    }
    const aim = battle ? !ui.busy && table.canFire(this.over) : this.placing;
    this.board.show({
      battle, mine, sunk: battle ? table.fleet(foe) : [], shots: [[...table.shots(foe)], [...table.shots(viewer)]],
      last: table.lastCell >= 0 ? { cell: table.lastCell, radar: table.lastSeat === viewer } : null, hover: aim ? this.over : -1,
    });
  }

  paint() {
    const { ui } = this, { link, table } = ui, { turn, viewer, placing } = table, foe = 1 - viewer;
    this.hidden = table.covered && !ui.busy;
    if (!this.placing) this.endDrag();
    const battle = !placing && !table.opening;
    const room = `${placing || table.opening}`; // The panel's height decides how large the grid is.
    this.tray.hidden = battle;
    this.status.hidden = !battle;
    this.show();
    if (room !== this.room && this.size) { this.room = room; this.layout(...this.size); }

    [...this.sea.children].forEach((button, cell) => {
      button.disabled = this.hidden || (battle ? ui.busy || !table.canFire(cell) : !this.placing);
      button.setAttribute("aria-label", (battle ? t.enemyCell : t.cell)(Math.floor(cell / SIZE) + 1, (cell % SIZE) + 1));
    });
    const placed = this.hidden ? [] : this.mine().map(({ kind }) => kind);
    this.ships.forEach((el, kind) => {
      el.disabled = !this.placing;
      el.setAttribute("aria-pressed", String(this.placing && this.picked === kind));
      el.classList.toggle("placed", placed.includes(kind));
    });
    this.ready.disabled = !!ui.busy || !table.canReady;
    [foe, viewer].forEach((seat, i) => {
      const lost = [...table.lost(seat)], { count, ships } = this.fleets[i];
      count.textContent = `${KINDS.length - lost.length}/${KINDS.length}`;
      ships.forEach((el, kind) => el.classList.toggle("sunk", lost.includes(kind)));
    });

    // "Your turn · tap a radar cell": the second half gives way to how the last shot went.
    const yours = link.isLocal(turn) && !link.shared, [yourTurn, how] = text("perang_kapal_your_turn").split(" · "), { lastCell, lastSunk } = table;
    const shot = lastCell < 0 ? "" : lastSunk >= 0 ? text("perang_kapal_sunk", NAMES[lastSunk]) : text(table.lastHit ? "perang_kapal_hit" : "perang_kapal_miss");
    const words = ui.notice || (table.opening || table.finished ? "" : placing ? text(this.placing || this.hidden ? "perang_kapal_place_fleet" : "perang_kapal_waiting_ready")
      : yours ? yourTurn : t.turnOf(ui.name(turn)));
    this.title.textContent = words;
    this.title.classList.toggle("notice", !!ui.notice);
    this.line.textContent = placing ? (this.placing ? text("perang_kapal_place_hint") : "") : shot || (words === yourTurn ? how : "");
    this.line.classList.toggle("hit", !placing && table.lastHit);
    paintRing(this.ring, table.opening ? 0 : ui.seconds, table.turnSeconds);
    this.ring.hidden = table.opening || !ui.seconds;
    this.seats.paint((line, seat, el) => {
      const on = table.acting(seat), count = placing ? (this.hidden ? 0 : table.fleet(seat).length) : KINDS.length - table.lost(seat).length;
      // While the fleets are placed both may be at it.
      el.classList.toggle("active", on);
      const state = table.opening || table.finished ? "" : !on ? (placing ? text("perang_kapal_ready") : t.waiting)
        : link.isBot(seat) ? t.thinking : placing ? text("perang_kapal_status_placing") : seat === link.me && !link.shared ? yourTurn : t.theirs;
      line.textContent = [`${count}/${KINDS.length}`, state].filter(Boolean).join(" · ");
    });
    this.next.textContent = t.turnOf(ui.name(turn));
    this.cover.hidden = !this.hidden;
    ui.say([words, this.line.textContent].filter(Boolean).join(". "));
  }

  /** The board is still and the next seat may act. */
  idle() {
    const { table } = this.ui;
    if (table.covered) return this.cover.querySelector("button").focus();
    table.flush();
    if (!this.placing || this.spoken === table.clockKey) return;
    this.spoken = table.clockKey;
    this.pickNext();
    this.paint();
    audio.say("place_ships");
  }

  later(ms, run) { this.waiting.push(setTimeout(run, ms)); }
  hush() { this.waiting.forEach(clearTimeout); this.waiting = []; }

  /** Whose turn it is; a computer's stays quiet, so it does not talk over the shot. */
  sayTurn() {
    const { link, table } = this.ui;
    if (link.shared) audio.play("turn"); else if (link.isLocal(table.turn)) audio.say("your_turn"); else if (!link.isBot(table.turn)) audio.say("their_turn");
  }

  async play(step) {
    const { ui } = this, { link, table } = ui, { placing } = table, count = () => table.shots(0).length + table.shots(1).length, before = count();
    table.settle();
    const fired = step.seat >= 0 && count() > before;
    if (fired || placing !== table.placing) this.hush();
    this.paint();
    if (!fired) { if (placing && !table.placing && !table.opening && step.seat >= 0) this.sayTurn(); return; }
    const what = table.lastSunk >= 0 ? "sunk" : table.lastHit ? "hit" : "miss", [say, turn] = SAY[what];
    audio.play(what);
    this.later(say, () => audio.say(what));
    // The last shot is seen before the result covers it, any other before the page is passed on.
    if (table.finished) return ui.wait(END_MS);
    this.later(say + turn, () => this.sayTurn());
    if (link.shared && table.covered) await ui.wait(PASS_MS);
  }

  best(seat) { return text("result_perang_detail", this.ui.table.shipsLeft(seat), this.ui.table.hitRate(seat)); }
  record(seat) { return { score: this.ui.table.hitRate(seat) }; }
  detail() {
    const { link, table } = this.ui;
    return this.best(link.shared ? table.places().indexOf(1) : link.me);
  }

  bubble(seat) { return this.seats.bubble(seat); }

  close() {
    this.hush();
    this.endDrag();
    this.board.close();
  }
}
