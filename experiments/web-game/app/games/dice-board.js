// The 3D board of ular tangga and ludo, as the apps' UlarTanggaScene and LudoScene: pawns that hop
// along paths, and a die that waits on the screen until it is thrown onto the board.
import { Group, Mesh, PerspectiveCamera, Quaternion, Scene, Vector3 } from "three";
import { WebDice } from "@rules";
import * as gl from "../gl.js";

const dice = WebDice.getInstance();
const UP = new Vector3(0, 1, 0), TURN = 2 * Math.PI;
const calm = matchMedia("(prefers-reduced-motion: reduce)");
const clamp = (value, low, high) => Math.min(Math.max(value, low), high);
const vec = (xyz) => new Vector3(...xyz);
const about = (axis, angle) => new Quaternion().setFromAxisAngle(axis, angle);
const rest = (value) => new Quaternion(...dice.rest(value));
/** The die as it waits: [value] up, turned to show two more faces. */
const waiting = (value) => about(new Vector3(1, 0, 0), 0.2).multiply(about(UP, 0.6)).multiply(rest(value));
/** Eases [value] toward [target] with time constant [tau] in seconds. */
const approach = (value, target, dt, tau) => {
  const next = target + (value - target) * Math.exp(-dt / tau);
  return Math.abs(next - target) < 0.001 ? target : next;
};

export class DiceBoard {
  /** [look]: { eye, target, fov, top, ludo } of the shared board. */
  constructor(look) {
    this.look = look;
    this.scene = new Scene();
    this.camera = new PerspectiveCamera(look.fov, 1, 1, 200);
    this.pawns = new Map(); // key -> { mesh, motion }
    this.shapes = [];
    this.shadow = this.mesh(gl.geometry(dice.shadow()));
    this.die = this.mesh(gl.geometry(dice.die("dice_classic")));
    this.diceId = "dice_classic";
    this.shadow.visible = this.die.visible = false;
    this.restY = look.top + dice.size / 2;
    this.onBounce = null;
    this.spot = null;     // where the die waits in the view: { x, y, size }
    this.away = null;     // where it waits for a player elsewhere: { x, y }
    this.ready = false;   // it may be thrown, so it rocks
    this.held = { on: false, shake: false, x: 0, y: 0 };
    this.frame = this.last = 0;
    this.resetDie();
  }

  mesh(geometry, parent = this.scene) {
    const one = new Mesh(geometry, gl.paint);
    parent.add(one);
    return one;
  }

  group() { const one = new Group(); this.scene.add(one); return one; }

  setDie(id) {
    if (id === this.diceId) return;
    this.diceId = id;
    this.die.geometry.dispose();
    this.die.geometry = gl.geometry(dice.die(id));
    this.wake();
  }

  // —— Camera ——

  aim(fov = this.look.fov, dx = 0, dy = 0) {
    const { camera, look } = this, [width, height] = this.size;
    camera.position.set(...look.eye);
    camera.up.copy(UP);
    camera.lookAt(...look.target);
    camera.updateMatrixWorld();
    camera.fov = fov;
    camera.aspect = width / height;
    if (dx || dy) camera.setViewOffset(width, height, -dx, -dy, width, height); else camera.clearViewOffset();
    camera.updateProjectionMatrix();
  }

  /** Where [xyz] is in the view: x, y in pixels. */
  project(xyz) {
    const [width, height] = this.size, { x, y } = vec(xyz).project(this.camera);
    return [((x + 1) * width) / 2, ((1 - y) * height) / 2];
  }

  /** Extent of [points] around the middle of the view: x0, x1, y0, y1. */
  extent(points) {
    const [width, height] = this.size, at = points.map((point) => this.project(point));
    const xs = at.map(([x]) => x - width / 2), ys = at.map(([, y]) => y - height / 2);
    return [Math.min(...xs), Math.max(...xs), Math.min(...ys), Math.max(...ys)];
  }

  zoom(by, dx, dy) {
    const half = Math.PI / 360;
    this.aim(Math.atan(Math.tan(this.look.fov * half) / by) / half, dx, dy);
    this.zoomed = by;
    this.findHome();
    this.wake();
  }

  /**
   * Fits everything in [bounds] in the box [free], with its first part, the board, nearest the middle.
   * The other parts may lie left of the box, up to [edge].
   */
  resize(width, height, free, bounds, edge = free.x) {
    gl.resize(this, width, height);
    this.size = [width, height];
    this.aim();
    const [bx0, bx1, by0, by1] = this.extent(bounds[0]), [x0, x1, y0, y1] = this.extent(bounds.flat());
    const left = free.x - width / 2, right = left + free.width, top = free.y - height / 2, bottom = top + free.height, from = edge - width / 2;
    const by = Math.max(0.05, Math.min((right - left) / (bx1 - bx0), (right - from) / (x1 - x0), (bottom - top) / (y1 - y0)));
    const place = clamp;
    this.zoom(by, place((left + right - (bx0 + bx1) * by) / 2, Math.max(left - bx0 * by, from - x0 * by), right - x1 * by),
      place((top + bottom - (by0 + by1) * by) / 2, top - y0 * by, bottom - y1 * by));
  }

  /** Fills the view with the middle of the board, for the menu. */
  cover(width, height, half) {
    gl.resize(this, width, height);
    this.size = [width, height];
    this.aim();
    const { top } = this.look, [x0, x1, y0, y1] = this.extent([[-half, top, -half], [half, top, -half], [-half, top, half], [half, top, half]]);
    this.zoom(Math.max(width / (x1 - x0), height / (y1 - y0)), 0, 0);
  }

  // —— Pawns ——

  /** The pawns by key, each with the geometry that draws it. */
  setPawns(shapes) {
    for (const { mesh } of this.pawns.values()) this.scene.remove(mesh);
    this.pawns = new Map(shapes.map(([key, geometry]) => [key, { mesh: this.mesh(geometry), motion: null }]));
    this.wake();
  }

  place(key, xyz) {
    const pawn = this.pawns.get(key);
    pawn.motion = null;
    pawn.mesh.position.set(...xyz);
    this.wake();
  }

  at(key) { return this.pawns.get(key).mesh.position.toArray(); }

  /** Moves a pawn from where it is along [path] at an even speed, [hop] higher halfway. */
  move(key, path, seconds, hop = 0) {
    const pawn = this.pawns.get(key), points = [pawn.mesh.position.clone(), ...path.map(vec)], lengths = [0];
    for (let i = 1; i < points.length; i++) lengths.push(lengths[i - 1] + points[i].distanceTo(points[i - 1]));
    pawn.motion = { points, lengths, seconds, hop, elapsed: 0 };
    this.wake();
  }

  /** Moves the pawn on by [dt] seconds; true while it goes on. */
  stepPawn(pawn, dt) {
    const { motion } = pawn;
    if (!motion) return false;
    motion.elapsed += dt;
    const { points, lengths } = motion, t = Math.min(motion.elapsed / motion.seconds, 1), along = t * lengths.at(-1);
    let i = 1;
    while (i < points.length - 1 && lengths[i] < along) i++;
    const span = lengths[i] - lengths[i - 1];
    pawn.mesh.position.lerpVectors(points[i - 1], points[i], span > 0 ? clamp((along - lengths[i - 1]) / span, 0, 1) : 1);
    pawn.mesh.position.y += motion.hop * 4 * t * (1 - t);
    if (t >= 1) pawn.motion = null;
    return t < 1;
  }

  // —— Die ——

  resetDie() {
    Object.assign(this, { mode: "home", value: 6, flight: null, away: null, home: new Vector3(), shown: new Vector3(), homeScale: 1, scale: 1 });
    Object.assign(this, { turned: waiting(6), press: 0, shake: 0, rock: 0, spin: 0, shakeTime: 0, idleTime: 0 });
    this.held = { on: false, shake: false, x: 0, y: 0 };
  }

  /** Where the die waits in the view: its middle and size in pixels. */
  setSpot(spot) { this.spot = spot; this.findHome(); this.wake(); }

  axes() {
    const right = new Vector3(), up = new Vector3(), back = new Vector3();
    this.camera.matrixWorld.extractBasis(right, up, back);
    return { right, up, ahead: back.negate() };
  }

  /** The place in front of the board where the die is seen at its spot, in its size. */
  findHome() {
    const { spot, camera, look } = this;
    if (!spot || !this.size) return;
    const [width, height] = this.size, { ahead } = this.axes();
    const way = new Vector3((spot.x / width) * 2 - 1, 1 - (spot.y / height) * 2, 0.5).unproject(camera).sub(camera.position);
    way.divideScalar(way.dot(ahead));
    // Zoomed in, the die would have to wait behind the board; it stays in front and shrinks.
    this.homeScale = Math.min(1, 1 / this.zoomed);
    const tan = Math.tan((camera.fov * Math.PI) / 360), wanted = ((dice.size * height) / 2 / (tan * spot.size)) * this.homeScale;
    const limit = way.y < -1e-3 ? (look.top - camera.position.y) / way.y - dice.size : wanted;
    const depth = Math.max(2, Math.min(wanted, limit));
    if (depth < wanted) this.homeScale *= depth / wanted;
    this.home = way.multiplyScalar(depth).add(camera.position);
    if (this.mode === "returning" && this.flight) this.flight.to = this.waitsAt();
  }

  /** The world shift of [x], [y] pixels at the depth of the waiting die. */
  shift(x, y) {
    const { right, up } = this.axes(), unit = (dice.size * this.homeScale) / this.spot.size;
    return right.multiplyScalar(x * unit).addScaledVector(up, -y * unit);
  }

  waitsAt(point = this.away) { return point && this.spot ? this.home.clone().add(this.shift(point.x - this.spot.x, point.y - this.spot.y)) : this.home.clone(); }

  setReady(ready) { if (ready !== this.ready) { this.ready = ready; this.idleTime = 0; this.wake(); } }

  /** Presses the waiting die; [shake] spins it, as in a hand, until it is thrown or let go. */
  hold(on, shake = false) {
    if (this.mode !== "home") return;
    if (shake && !this.held.shake) this.shakeTime = this.spin = 0;
    this.held = { ...(on ? this.held : { x: 0, y: 0 }), on, shake: on && shake };
    this.wake();
  }

  /** The held die follows the finger, [x], [y] from where it went down. */
  drag(x, y) {
    const { spot, held } = this, [width, height] = this.size;
    if (!held.on || this.mode !== "home") return;
    held.x = clamp(x, spot.size - spot.x, width - spot.x - spot.size);
    held.y = clamp(y, spot.size - spot.y, height - spot.y - spot.size);
    this.wake();
  }

  /** [seat] throws [value], from [origin] in the view when it is a player elsewhere. Returns the seconds it takes. */
  throwDie(value, long, seat, origin) {
    // It leaves from the pose on screen, mid-spin or not.
    const from = origin ? this.waitsAt(origin) : this.die.position.clone(), turned = this.die.quaternion.clone();
    this.resetHold();
    const [x, z, yaw] = dice.landing(seat, value, long, !!this.look.ludo);
    const dx = x - from.x, dz = z - from.z, length = Math.max(Math.hypot(dx, dz), 0.01);
    const heights = long ? [2.2, 0.9, 0.3] : [1.2, 0.4], total = heights.reduce((sum, h) => sum + Math.sqrt(h), 0);
    this.value = value;
    this.flight = {
      from, to: new Vector3(x, this.restY, z), q0: turned, q1: about(UP, yaw).multiply(rest(value)),
      // Rolling forward: about the level axis square to the way.
      axis: new Vector3(dz / length, 0, -dx / length), turns: long ? 4 : 2, seconds: long ? 1.5 : 1,
      heights, shares: heights.map((h) => Math.sqrt(h) / total), scale: this.homeScale, elapsed: 0, landed: 0,
    };
    this.mode = "thrown";
    this.wake();
    return this.flight.seconds;
  }

  resetHold() {
    this.held = { on: false, shake: false, x: 0, y: 0 };
    this.press = this.shake = this.rock = this.spin = 0;
  }

  /** The die goes back to its spot, or to the player at [away] in the view. */
  recall(away = null) {
    this.away = away;
    if (this.mode === "home") return this.wake();
    this.flight = {
      from: this.shown.clone(), to: this.waitsAt(), q0: this.turned.clone(), q1: waiting(this.value),
      seconds: this.mode === "returning" && this.flight ? Math.max(0.15, this.flight.seconds - this.flight.elapsed) : 0.45, scale: this.scale, elapsed: 0,
    };
    this.mode = "returning";
    this.wake();
  }

  /** Moves the die on by [dt] seconds; true while it goes on. */
  stepDie(dt) {
    const { flight } = this;
    if (flight) {
      flight.elapsed += dt;
      const k = Math.min(flight.elapsed / flight.seconds, 1);
      if (this.mode === "returning") this.flyBack(flight, k); else this.fly(flight, k);
      if (k >= 1) {
        this.flight = null;
        this.mode = this.mode === "returning" ? "home" : "landed";
        this.idleTime = 0;
      }
      this.paintDie();
      return true;
    }
    if (this.mode !== "home") { this.paintDie(); return false; }
    const { held } = this;
    this.shown = this.waitsAt();
    this.scale = this.homeScale;
    this.press = approach(this.press, held.on ? 1 : 0, dt, 0.06);
    this.shake = approach(this.shake, held.shake ? 1 : 0, dt, held.shake ? 0.18 : 0.08);
    this.rock = approach(this.rock, this.ready && !held.on && !calm.matches ? 1 : 0, dt, 0.15);
    if (this.shake) this.shakeTime += dt;
    if (held.shake) this.spin += dt * TURN * this.shake * (1 + 2 * Math.min(1, this.shakeTime / 0.8)); // One turn a second, then three.
    else if (this.spin) {
      const whole = Math.ceil(this.spin / TURN) * TURN; // Let go without a throw: it finishes its turn.
      this.spin = approach(this.spin, whole, dt, 0.12);
      if (this.spin === whole) this.spin = 0;
    }
    if (this.rock) this.idleTime += dt;
    this.paintDie();
    return !!(this.press % 1 || this.shake || this.spin || this.rock || (held.on && !this.press));
  }

  flyBack(flight, k) {
    const e = 1 - (1 - k) * (1 - k);
    this.shown.lerpVectors(flight.from, flight.to, e);
    this.turned.slerpQuaternions(flight.q0, flight.q1, e);
    this.scale = flight.scale + (this.homeScale - flight.scale) * e;
  }

  fly(flight, k) {
    const { from, to, heights, shares } = flight, glide = 1 - (1 - k) * (1 - k);
    let start = 0, i = 0;
    while (i < shares.length - 1 && k > start + shares[i]) start += shares[i++];
    // Down in bounces, the first one falling from the screen.
    const u = clamp((k - start) / shares[i], 0, 1), base = i ? this.restY : from.y + (this.restY - from.y) * u * u;
    this.shown.set(from.x + (to.x - from.x) * glide, base + 4 * heights[i] * u * (1 - u), from.z + (to.z - from.z) * glide);
    this.scale = flight.scale + (1 - flight.scale) * glide;
    for (const landed = k >= 1 ? shares.length : i; flight.landed < landed; flight.landed++) this.onBounce?.();
    // Whole turns about the roll axis, unwinding onto the resting face.
    const settle = Math.min(1, k / 0.9);
    this.turned.slerpQuaternions(flight.q0, flight.q1, settle).premultiply(about(flight.axis, -flight.turns * TURN * (1 - settle) ** 2));
  }

  paintDie() {
    const { die, shadow, held, mode } = this, home = mode === "home";
    // At another player's tile it would only peek out from behind it.
    die.visible = !!this.spot && !(home && this.away);
    shadow.visible = die.visible && !home;
    if (!die.visible) return;
    die.position.copy(this.shown);
    die.quaternion.copy(this.turned);
    die.scale.setScalar(this.scale * (1 - 0.1 * this.press));
    if (home) {
      die.position.add(this.shift(held.x, held.y));
      if (this.rock) die.quaternion.premultiply(about(UP, this.rock * 0.18 * Math.sin((this.idleTime * TURN) / 1.6)));
      if (this.spin) {
        // Whole turns about a tilted axis that slowly sweeps round, so every face flashes past.
        const p = this.shakeTime * 1.3;
        die.quaternion.premultiply(about(new Vector3(0.7 * Math.sin(p), 0.6, 0.7 * Math.cos(p)).normalize(), this.spin));
      }
      const bob = dice.size * this.homeScale * 0.12 * this.shake, s = this.shakeTime * TURN;
      die.position.x += bob * 0.5 * Math.sin(s * 2.3);
      die.position.y += bob * Math.abs(Math.sin(s * 3.1));
    }
    shadow.position.set(this.shown.x, this.look.top, this.shown.z);
    const size = clamp(1 - (this.shown.y - this.restY) * 0.08, 0.3, 1);
    shadow.scale.set(size, 1, size);
  }

  // —— Frames ——

  /** Draws, and goes on for as long as something moves. */
  wake() {
    if (this.frame) return;
    this.frame = requestAnimationFrame((now) => {
      this.frame = 0;
      // The first frame after a rest has no time to catch up with.
      const dt = this.last ? (now - this.last) / 1000 : 0;
      let moving = this.stepDie(dt);
      for (const pawn of this.pawns.values()) moving = this.stepPawn(pawn, dt) || moving;
      this.last = moving ? now : 0;
      gl.render(this, this.scene, this.camera);
      if (moving) this.wake();
    });
  }

  /** Back to a board without a die, for the menu. */
  rest() {
    this.resetDie();
    this.spot = null;
    this.ready = false;
    this.onBounce = null;
    this.wake();
  }
}
