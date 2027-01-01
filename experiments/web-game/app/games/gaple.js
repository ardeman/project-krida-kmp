// Gaple, as the apps' GapleView and GapleRenderer: the felt table with the line of play, your hand
// on the near rim to tap, and the score card after each hand.
import { InstancedMesh, Matrix4, Mesh, PerspectiveCamera, Scene, Vector3 } from "three";
import { WebGapleTable } from "@rules";
import * as audio from "../audio.js";
import { paintRing } from "../dice.js";
import { make, text } from "../dom.js";
import * as gl from "../gl.js";
import { eventIn, nearest } from "../points.js";
import { t } from "../strings.js";
import { COLORS, Seats } from "./seats.js";

const shapes = WebGapleTable.getInstance();
const TILES = [...Array(shapes.tiles).keys()];
const FLIGHT_MS = 350, SETTLE_MS = 250, PASS_MS = 900, OUT_MS = 2300, BLOCKED_MS = 3500;
const MIN_TAP = 44, RING_TAP = 60;
const CLASSIC = "gaple_tile_classic";

/** The table with its tiles. Frames are drawn only while a tile flies or the ends ask for a tap. */
class Board3d {
  constructor(skin) {
    this.skin = skin;
    this.scene = new Scene();
    this.camera = new PerspectiveCamera(shapes.cameraFov, 1, 1, 100);
    this.camera.position.set(...shapes.cameraEye);
    this.camera.lookAt(...shapes.cameraTarget);
    this.camera.updateMatrixWorld();
    this.shapes = [shapes.table(), shapes.back(), shapes.ring()].map(gl.geometry);
    const [table, back, ring] = this.shapes;
    this.tiles = TILES.map((tile) => this.mesh(gl.geometry(shapes.tile(tile, skin))));
    this.ends = [this.mesh(ring), this.mesh(ring)];
    const many = (geometry) => Object.assign(new InstancedMesh(geometry, gl.paint, TILES.length), { frustumCulled: false, count: 0 });
    this.backs = many(back);
    this.rings = many(ring);
    this.scene.add(new Mesh(table, gl.paint), this.backs, this.rings);
    this.flight = null;  // { tile, from, to, start }
    this.asking = [];    // the ends that pulse
    this.frame = 0;
  }

  mesh(geometry) {
    const mesh = new Mesh(geometry, gl.paint);
    mesh.visible = mesh.matrixAutoUpdate = false;
    this.scene.add(mesh);
    return mesh;
  }

  setSkin(skin) {
    if (skin === this.skin) return;
    this.skin = skin;
    this.tiles.forEach((mesh, tile) => { mesh.geometry.dispose(); mesh.geometry = gl.geometry(shapes.tile(tile, skin)); });
    this.wake();
  }

  /** The table fills [free], a box { x, y, width, height } of the [width] × [height] view. */
  resize(width, height, free) {
    this.size = [width, height];
    const { camera } = this, rad = Math.PI / 180, tan = Math.tan((shapes.cameraFov * rad) / 2);
    gl.resize(this, width, height);
    camera.clearViewOffset();
    camera.aspect = width / height;
    camera.fov = shapes.cameraFov;
    camera.updateProjectionMatrix();
    const reach = (corners, axis) => corners.map((corner) => new Vector3(...corner).project(camera)[axis]);
    const across = Math.max(...reach(shapes.fit(), "x").map(Math.abs)) * width, down = Math.max(...reach(shapes.fit(), "y").map(Math.abs)) * height;
    const middle = free.y + free.height / 2, low = (-Math.min(...reach(shapes.handBounds(), "y")) * height) / 2;
    // Your hand lies past the felt: it has to stay above the bottom edge.
    const zoom = Math.max(0.01, Math.min(free.width / across, free.height / down, (height * 0.98 - middle) / low));
    camera.fov = (2 * Math.atan(tan / zoom)) / rad;
    camera.setViewOffset(width, height, width / 2 - (free.x + free.width / 2), height / 2 - middle, width, height);
    this.wake();
  }

  /** Fills the view with the table, for the menu. */
  cover(width, height) {
    gl.resize(this, width, height);
    const { camera } = this;
    camera.aspect = width / height;
    camera.fov = Math.min(30, 44 / camera.aspect);
    camera.updateProjectionMatrix();
    this.wake();
  }

  /** Where [x, y, z] is in the view, in pixels. */
  at(point) {
    const p = point.clone().project(this.camera);
    return [((p.x + 1) / 2) * this.size[0], ((1 - p.y) / 2) * this.size[1]];
  }

  /** [faces]: [tile, matrix] pairs; [backs] and [rings]: matrices; [ends]: the middles of the ends that ask. */
  show({ faces, backs = [], rings = [], ends = [] }) {
    for (const mesh of this.tiles) mesh.visible = false;
    for (const [tile, matrix] of faces) {
      this.tiles[tile].visible = true;
      this.tiles[tile].matrix.fromArray(matrix);
    }
    for (const [many, matrices] of [[this.backs, backs], [this.rings, rings]]) {
      many.count = matrices.length;
      matrices.forEach((matrix, i) => many.setMatrixAt(i, new Matrix4().fromArray(matrix)));
      many.instanceMatrix.needsUpdate = true;
    }
    this.asking = ends;
    if (this.flight) this.flight.to = this.tiles[this.flight.tile].matrix.clone();
    this.wake();
  }

  /** [tile] comes from [from] to where [show] put it. */
  fly(tile, from) {
    this.flight = { tile, from, to: this.tiles[tile].matrix.clone(), start: performance.now() };
    this.wake();
  }

  wake() { this.frame ||= requestAnimationFrame((time) => this.draw(time)); }

  draw(time) {
    this.frame = 0;
    if (this.flight) {
      const { tile, from, to, start } = this.flight, part = Math.min(1, Math.max(0, time - start) / FLIGHT_MS), ease = 1 - (1 - part) ** 2;
      const { matrix } = this.tiles[tile], [x, , z] = [12, 13, 14].map((i) => to.elements[i]);
      matrix.copy(to);
      if (part < 1) matrix.setPosition(from[0] + (x - from[0]) * ease, 1.5 * (1 - ease) + Math.sin(ease * Math.PI) * 0.6, from[2] + (z - from[2]) * ease);
      else this.flight = null;
    }
    const pulse = 1 + 0.12 * Math.sin((time / 1000) * 6);
    this.ends.forEach((mesh, i) => {
      mesh.visible = !!this.asking[i];
      if (mesh.visible) mesh.matrix.makeScale(pulse, 1, pulse).setPosition(...this.asking[i]);
    });
    this.scene.updateMatrixWorld(true);
    gl.render(this, this.scene, this.camera);
    if (this.flight || this.asking.length) this.wake();
  }

  close() {
    cancelAnimationFrame(this.frame);
    this.backs.dispose();
    this.rings.dispose();
    for (const { geometry } of this.tiles) geometry.dispose();
    for (const geometry of this.shapes) geometry.dispose();
  }
}

let preview = null, skin = CLASSIC;

export const gaple = {
  id: "gaple",
  seats: { min: 2, max: 4, usual: 4 },
  turned: true,
  options: [
    { key: "match", label: text("gaple_match"), value: true, hint: (on) => text(on ? "gaple_hint_match" : "gaple_hint") },
    { key: "partners", label: text("gaple_partners"), value: false, hint: (on) => text(on ? "gaple_rule_partners" : "gaple_rule_score") },
    { key: "draw", label: text("gaple_draw"), value: false, hint: (on) => text(on ? "gaple_rule_draw" : "gaple_rule_pass") },
  ],
  // A lobby that does not say it plays one hand (docs/decisions.md, "Match to 250").
  unsaid: { match: false },
  /** Teams need four players; with four no tiles are left to draw. */
  fix: (options, seats) => ({ ...options, partners: options.partners && seats === 4, draw: options.draw && seats < 4 }),
  lobby: ({ match, partners, draw }) => [match && text("gaple_match"), partners && text("gaple_partners"), draw && text("gaple_draw")].filter(Boolean).join(" · "),
  rules: ({ match, partners, draw }) => ["tiles", "open", match && "open_next", "play", draw ? "draw" : "pass", match ? "hand_end" : "end",
    partners ? "score_partners" : "score", "double", match && "match", partners && "partners", "timer"].filter(Boolean).map((rule) => text(`gaple_rule_${rule}`)),
  backdrop(stage) {
    preview ??= new Board3d(skin);
    gl.show(preview, stage);
    const hands = [1, 2, 3].flatMap((side) => [0, 1, 2, 3, 4, 5, 6].map((i) => shapes.handMatrix(side, i, 7, 0, 1)));
    preview.show({ faces: [...shapes.sampleTiles()].map((tile, i) => [tile, shapes.sampleMatrix(i)]), backs: hands });
    return (width, height) => preview.cover(width, height);
  },
  dress(player) {
    skin = player?.gapleId ?? CLASSIC;
    preview?.setSkin(skin);
  },
  open: (ui) => new Gaple(ui),
};

const team = (letter) => text("gaple_team", "AB"[letter]);

class Gaple {
  constructor(ui) {
    this.ui = ui;
    this.board = new Board3d(skin);
    this.picked = -1; // a tile that fits both ends, waiting for one
    this.waiting = []; // lines still to be said
    this.seats = new Seats(ui);
    this.title = make("b");
    this.last = make("small");
    this.ring = make("span", { className: "ring" });
    this.about = make("p", { className: "about" });
    this.hand = make("div", { className: "hand" });
    this.ends = [0, 1].map((end) => {
      const button = make("button", { type: "button", hidden: true, onclick: () => this.put(this.picked, end) });
      button.setAttribute("aria-label", text(end ? "gaple_end_right" : "gaple_end_left"));
      return button;
    });
    this.side = make("div", { className: "side" }, this.about, this.seats.el,
      make("div", { className: "target" }, make("div", {}, this.title, this.last), this.ring, ui.autopilot));
    this.next = make("h2");
    this.cover = make("div", { className: "cover", hidden: true }, make("div", { className: "card" }, this.next,
      make("button", { type: "button", className: "primary", textContent: text("perang_kapal_continue"), onclick: () => this.take() })));
    this.roundTitle = make("h2");
    this.roundScore = make("div");
    this.roundRing = make("span", { className: "ring" });
    this.roundWait = make("span", { textContent: text("gaple_waiting_host") });
    this.deal = make("button", { type: "button", className: "primary", textContent: text("gaple_next_round"), onclick: () => ui.act(() => ui.table.deal()) });
    this.over = make("div", { className: "cover", hidden: true }, make("div", { className: "card round-card" }, this.roundTitle, this.roundScore,
      make("div", { className: "deal" }, this.roundRing, this.roundWait, this.deal),
      make("button", { type: "button", className: "secondary", textContent: t.menu, onclick: ui.leave })));
    ui.tools.prepend(ui.react);
    const taps = make("div", { className: "taps" }, this.hand, ...this.ends);
    taps.onclick = (event) => this.mark(event);
    ui.body.append(make("div", { className: "gaple" }, this.side, taps), this.cover, this.over);
    gl.show(this.board, ui.stage);
  }

  layout(width, height) {
    // The stage may be on its side, so its own pixels count, not the window's.
    const left = this.side.offsetLeft + this.side.offsetWidth + 12, right = (this.ui.online ? 3 : 2) * 52 + 28; // The round buttons.
    this.board.resize(width, height, { x: left, y: 10, width: Math.max(60, width - left - right), height: height - 14 });
    this.place();
  }

  /** The table as it is now, and the buttons over your tiles. */
  show() {
    const { table } = this.ui, { viewer } = table;
    const playable = this.mine ? [...table.playable()] : [];
    if (!playable.includes(this.picked)) this.picked = -1;
    const faces = [...table.line()].map((tile, i) => [tile, table.lineMatrix(i)]), backs = [], rings = [];
    this.tiles = [];
    for (let seat = 0; seat < table.seats; seat++) {
      const hand = [...table.hand(seat)], count = table.count(seat), side = table.side(seat), scale = seat === viewer ? shapes.handScale : 1;
      for (let i = 0; i < count; i++) {
        const tile = hand[i], free = seat === viewer && playable.includes(tile);
        const matrix = shapes.handMatrix(side, i, count, !free ? 0 : tile === this.picked ? shapes.liftPicked : shapes.liftPlayable, scale);
        if (tile === undefined) { backs.push(matrix); continue; }
        faces.push([tile, matrix]);
        if (seat !== viewer) continue;
        this.tiles.push({ tile, matrix, free });
        if (free) rings.push(new Matrix4().makeScale(scale, 1, scale).setPosition(matrix[12], 0, matrix[14]).elements);
      }
    }
    this.asked = this.picked < 0 ? [] : [...table.choices(this.picked)];
    this.board.show({ faces, backs, rings, ends: this.asked.map((end) => table.ringAt(end)) });
    this.buttons();
  }

  /** One button per tile in your hand; they stay the same elements while the hand does. */
  buttons() {
    const key = this.tiles.map(({ tile }) => tile).join();
    if (key !== this.handKey) {
      this.handKey = key;
      this.hand.replaceChildren(...this.tiles.map(({ tile }) => {
        const button = make("button", { type: "button", onclick: () => this.tap(tile) });
        button.setAttribute("aria-label", text("gaple_tile", ...shapes.pips(tile)));
        return button;
      }));
    }
    this.tiles.forEach(({ tile, free }, i) => {
      this.hand.children[i].disabled = !free;
      this.hand.children[i].setAttribute("aria-pressed", String(tile === this.picked));
    });
    this.ends.forEach((button, end) => { button.hidden = !this.asked.includes(end); });
    this.place();
  }

  /** Puts the buttons where the board draws their tiles and ends. */
  place() {
    if (!this.board.size || !this.tiles) return;
    const box = (button, x, y, width, height) => Object.assign(button.style, { left: `${x - width / 2}px`, top: `${y - height / 2}px`, width: `${width}px`, height: `${height}px` });
    this.tiles.forEach(({ matrix }, i) => {
      const lie = new Matrix4().fromArray(matrix);
      const corners = [[-1, -0.5], [1, -0.5], [1, 0.5], [-1, 0.5]].map(([x, z]) => this.board.at(new Vector3(x, shapes.tileHeight, z).applyMatrix4(lie)));
      const [xs, ys] = [0, 1].map((axis) => corners.map((corner) => corner[axis]));
      const [x0, x1, y0, y1] = [Math.min(...xs), Math.max(...xs), Math.min(...ys), Math.max(...ys)];
      box(this.hand.children[i], (x0 + x1) / 2, (y0 + y1) / 2, x1 - x0, Math.max(MIN_TAP, y1 - y0));
    });
    for (const end of this.asked) box(this.ends[end], ...this.board.at(new Vector3(...this.ui.table.ringAt(end))), RING_TAP, RING_TAP);
  }

  get mine() { const { ui } = this; return !ui.busy && ui.table.canAct; }

  /** A tap on a line tile that is not a move points at it. */
  mark(event) {
    if (!this.ui.canPoint || this.hand.contains(event.target) || event.target.closest("button:not(:disabled)")) return;
    const line = [...this.ui.table.line()];
    if (!line.length || !this.board.size) return;
    const [x, y] = eventIn(event);
    const places = line.map((_, i) => this.at(i));
    const a = places[0], b = places[1] ?? places[0];
    const reach = a && b ? Math.max(MIN_TAP, Math.hypot(b[0] - a[0], b[1] - a[1]) * 0.7) : MIN_TAP;
    const spot = nearest(places, x, y, reach);
    if (spot >= 0) this.ui.point(spot);
  }

  at(spot) {
    const line = [...this.ui.table.line()];
    if (spot < 0 || spot >= line.length || !this.board.size) return null;
    const matrix = this.ui.table.lineMatrix(spot);
    return this.board.at(new Vector3(matrix[12], shapes.tileHeight, matrix[14]));
  }

  tap(tile) {
    const { ui } = this;
    if (!this.mine) return;
    if (!ui.table.choices(tile).length) return this.put(tile, -1);
    audio.play("tap");
    this.picked = this.picked === tile ? -1 : tile;
    this.paint();
  }

  put(tile, end) {
    const { ui } = this;
    this.picked = -1;
    audio.play("tap");
    ui.act(() => ui.table.play(tile, end));
    this.paint();
  }

  /** The next person has the page now. */
  take() {
    const { ui } = this;
    audio.play("tap");
    ui.table.take();
    ui.resume();
  }

  paint() {
    const { ui } = this, { link, table } = ui, { turn } = table;
    this.show();
    const between = table.roundOver && !table.finished && !ui.busy;
    this.about.textContent = [table.match && text("gaple_round_to", table.round, shapes.match), table.pile >= 0 && text("gaple_pile", table.pile)].filter(Boolean).join(" · ");
    this.about.hidden = !this.about.textContent;
    const yours = link.isLocal(turn) && !link.shared;
    const words = ui.notice || (table.roundOver ? this.reason() : this.picked >= 0 ? text("gaple_pick_end")
      : table.mustPlay >= 0 && link.isLocal(turn) && !table.covered ? text("gaple_must_open", ...shapes.pips(table.mustPlay))
        : yours ? text("gaple_your_turn") : text("gaple_turn_of", ui.name(turn)));
    this.title.textContent = words;
    this.title.classList.toggle("notice", !!ui.notice);
    this.last.textContent = this.events().join(" · ");
    paintRing(this.ring, table.roundOver ? 0 : ui.seconds, table.turnSeconds);
    this.ring.hidden = table.roundOver || !ui.seconds;
    this.seats.paint((line, seat, el) => {
      line.textContent = [table.partners && "AB"[table.team(seat)], text("gaple_tiles_left", table.count(seat)), table.match && this.best(seat)].filter(Boolean).join(" · ");
      if (table.roundOver) el.classList.remove("active");
    });
    this.next.textContent = t.turnOf(ui.name(turn));
    this.cover.hidden = !table.covered || !!ui.busy;
    if (between && this.over.hidden) {
      this.roundTitle.textContent = this.reason();
      this.roundScore.replaceChildren(this.score());
    }
    this.over.hidden = !between;
    paintRing(this.roundRing, ui.seconds, table.turnSeconds);
    this.roundWait.hidden = link.hosting;
    this.deal.hidden = !link.hosting;
    ui.say([words, this.last.textContent].filter(Boolean).join(". "));
  }

  /** What the last move was, and who drew or passed after it. */
  events() {
    const { ui } = this, { link, table } = ui, tile = table.lastTile(), seat = table.lastSeat;
    if (!tile) return [];
    const you = seat === link.me && !link.shared, played = you ? text("gaple_you_play", ...tile) : text("gaple_plays", ui.name(seat), ...tile);
    const drawn = [...Array(table.seats).keys()].filter((one) => table.drew(one)).map((one) => text("gaple_drew", ui.name(one), table.drew(one)));
    return [played, ...drawn, ...[...table.passes()].map((one) => text("gaple_pass", ui.name(one)))].slice(-2);
  }

  /** How the hand ended. */
  reason() {
    const { ui } = this, { link, table } = ui, { roundWinner } = table;
    if (table.blocked) return text("gaple_gaple");
    return roundWinner === link.me && !link.shared ? text("gaple_domino_you") : text("gaple_domino", ui.name(roundWinner));
  }

  /** Pips, points and totals of the hand, by seat or by team. */
  score() {
    const { ui } = this, { table } = ui, seats = [...Array(table.seats).keys()];
    const rows = (table.partners ? [[0, 2], [1, 3]] : seats.map((seat) => [seat])).map((group) => ({
      group, pips: group.reduce((sum, seat) => sum + table.pipsLeft(seat), 0), points: table.points(group[0]), total: table.score(group[0]),
    }));
    if (table.finished) rows.sort((a, b) => b.group.includes(table.roundWinner) - a.group.includes(table.roundWinner) || b.total - a.total);
    const cells = (tag, ...values) => values.map((value) => make(tag, { textContent: value }));
    return make("div", { className: "score" }, make("table", {},
      make("thead", {}, make("tr", {}, make("td"), ...["pips", "points", "total"].map((name) => make("th", { scope: "col", textContent: text(`gaple_col_${name}`) })))),
      make("tbody", {}, ...rows.map(({ group, pips, points, total }) => {
        const names = group.map(ui.name).join(" + ");
        return make("tr", { className: group.includes(table.roundWinner) ? "won" : "" },
          make("th", { scope: "row", textContent: table.partners ? `${team(table.team(group[0]))} · ${names}` : names }), ...cells("td", pips, points ? `+${points}` : 0, total));
      }))), ...(table.doubled ? [make("small", { textContent: text("gaple_doubled") })] : []));
  }

  /** The table is still and the next seat may act. */
  idle() {
    const { table } = this.ui;
    if (table.covered) return this.cover.querySelector("button").focus();
    if (!table.canAct || this.spoken === table.moves) return;
    this.spoken = table.moves;
    if (table.passes().length) this.later(PASS_MS, "your_turn"); else audio.say("your_turn");
  }

  later(ms, line) { this.waiting.push(setTimeout(() => audio.say(line), ms)); }
  hush() { this.waiting.forEach(clearTimeout); this.waiting = []; }

  async play(step) {
    const { ui } = this, { table } = ui, before = table.round, over = table.roundOver, finished = table.finished;
    this.hush();
    this.picked = -1;
    table.settle();
    if (table.round > before || (finished && !table.finished)) audio.play("shuffle");
    const fresh = step.seat >= 0 && table.lastSeat >= 0 && table.round === before && !(over && table.roundOver);
    this.paint();
    if (!fresh) return;
    this.board.fly(table.line()[table.lastIndex], shapes.handCenter(table.side(table.lastSeat)));
    audio.play("domino");
    await ui.wait(FLIGHT_MS + SETTLE_MS);
    if (table.roundOver) {
      audio.say(table.blocked ? "gaple_block" : "domino");
      // The last hand is seen, and the call heard, before the result covers it.
      if (table.finished) await ui.wait(table.blocked ? BLOCKED_MS : OUT_MS);
    } else if (table.passes().length) audio.say("pass");
  }

  best(seat) { return text("result_gaple_detail", this.ui.table.score(seat)); }

  /** A team wins together. */
  heading() {
    const { link, table } = this.ui, { roundWinner } = table;
    if (!table.partners) return "";
    return !link.shared && table.team(roundWinner) === table.team(link.me) ? text("gaple_your_team_wins") : text("gaple_team_wins", "AB"[table.team(roundWinner)]);
  }

  record(seat) { return { score: this.ui.table.score(seat) }; }
  /** Partners stand on the podium together. */
  champions() {
    const { table, link } = this.ui;
    if (!table.partners) return null;
    const won = table.team(table.roundWinner), seats = [...Array(table.seats).keys()];
    return {
      banner: this.heading(),
      entries: [won, 1 - won].map((team) => seats.filter((seat) => table.team(seat) === team)).map((pair) => ({
        name: pair.map((seat) => link.nameOf(seat)).join(" & "), color: COLORS[pair[0]], mine: !link.shared && pair.includes(link.me),
      })),
    };
  }
  detail() { return this.reason(); }
  bubble(seat) { return this.seats.bubble(seat); }

  close() {
    this.hush();
    this.board.close();
  }
}
