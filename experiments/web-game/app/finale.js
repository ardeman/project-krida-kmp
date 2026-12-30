// The winner finale over a finished game: the apps' WinFinale, with the same clock, sounds and layers.
import { WebFinale, WebFinaleScene } from "@rules";
import { Color, InstancedMesh, LinearSRGBColorSpace, MeshBasicMaterial, PerspectiveCamera, Scene, Vector3, WebGLRenderer } from "three";
import { play } from "./audio.js";
import { make, text } from "./dom.js";
import { geometry } from "./gl.js";
import { t } from "./strings.js";

const at = WebFinaleScene.getInstance();
const STILL_MS = 1800;
const part = (time, from, to) => Math.min(Math.max((time - from) / (to - from), 0), 1);
const settle = (x) => 1 - (1 - x) ** 2;
const spring = (x) => 1 + 2.70158 * (x - 1) ** 3 + 1.70158 * (x - 1) ** 2;

function pushed(time) {
  const shake = time >= at.pushEnd && time <= at.pushEnd + 0.25 ? Math.sin((time - at.pushEnd) * 70) * 0.012 * (1 - (time - at.pushEnd) / 0.25) : 0;
  return 1 + 0.14 * settle(part(time, at.flashEnd, at.pushEnd)) + shake;
}

export class Finale {
  /**
   * Plays in [stage] and pushes in on [boards]. [entries] are { name, color, mine }, the winner
   * first; [done] is called once it ended or was tapped away, not after [close].
   */
  constructor(stage, boards, entries, banner, done) {
    this.boards = boards;
    this.done = done;
    this.shape = new WebFinale(entries.length);
    this.still = matchMedia("(prefers-reduced-motion: reduce)").matches;
    const layer = (className) => make("div", { className });
    this.cover = layer("cover-all");
    this.rays = layer("rays");
    this.flash = layer("flash");
    this.waves = [0, 1, 2].map(() => layer("wave"));
    this.bars = [layer("bar top"), layer("bar bottom")];
    this.banner = make("p", { className: "banner", textContent: banner });
    const { podium } = this.shape;
    this.labels = entries.slice(0, podium ? entries.length : 1).map(({ name, color, mine }, place) => {
      const words = podium ? (mine ? t.you : name) : mine ? text("finale_champion_you") : text("finale_champion", name);
      const dot = make("i");
      dot.style.background = color;
      return make("span", { className: `who${place ? "" : " first"}${podium ? " above" : ""}` }, dot, words);
    });
    this.canvas = make("canvas");
    this.el = make("div", { id: "finale" }, this.cover, this.rays, this.canvas, this.flash, ...this.waves, ...this.bars, this.banner, ...this.labels);
    this.el.setAttribute("aria-hidden", "true"); // The page says who won.
    this.el.onclick = () => this.finish();
    this.onKey = (event) => { if (["Escape", "Enter", " "].includes(event.key)) { event.preventDefault(); this.finish(); } };
    this.openScene(entries); // Throws without WebGL, so nothing is on the page before it.
    addEventListener("keydown", this.onKey, true);
    stage.append(this.el);

    this.time = 0;
    this.cues = [[at.pushEnd, "gong"], [at.slamEnd, "kendang", "shatter"], [at.buildEnd - 0.15, "flourish"]];
    if (this.still) {
      play("flourish");
      this.time = at.buildEnd;
      this.draw();
      this.limit = setTimeout(() => this.finish(), STILL_MS);
      return;
    }
    // A page in the background gets no frames; the result has to come anyway.
    this.limit = setTimeout(() => this.finish(), at.duration * 1000 + 500);
    let last = 0;
    const step = (now) => {
      if (last) this.time += Math.min((now - last) / 1000, 0.25); // Slow frames skip ahead, or the limit would cut off the podium.
      last = now;
      while (this.cues.length && this.time >= this.cues[0][0]) this.cues.shift().slice(1).forEach((name) => play(name));
      if (this.time >= at.duration) return this.finish();
      this.draw();
      this.frame = requestAnimationFrame(step);
    };
    this.draw();
    this.frame = requestAnimationFrame(step);
  }

  /** A canvas of its own, as the board stays on screen under it; given back in [close]. */
  openScene(entries) {
    const { shape } = this;
    this.renderer = new WebGLRenderer({ canvas: this.canvas, antialias: true, alpha: true });
    this.renderer.outputColorSpace = LinearSRGBColorSpace; // As in gl.js.
    this.camera = new PerspectiveCamera(30, 1, 0.1, 80);
    this.camera.position.set(...at.eye);
    this.camera.lookAt(...at.target);
    this.cubes = new InstancedMesh(geometry(at.cube()), new MeshBasicMaterial({ vertexColors: true }), shape.slots);
    this.cubes.frustumCulled = false;
    this.scene = new Scene().add(this.cubes);
    const players = entries.map(({ color }) => new Color().setStyle(color, LinearSRGBColorSpace));
    this.paints = [...at.paints.map((rgb) => new Color(...rgb)), ...[0, 1, 2, 3].map((i) => players[i] ?? players.at(-1))];
  }

  draw() {
    const { time, still, shape, camera, cubes } = this, width = this.el.clientWidth, height = this.el.clientHeight;
    if (!width || !height) return;
    if (this.width !== width || this.height !== height) {
      [this.width, this.height] = [width, height];
      this.renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
      this.renderer.setSize(width, height, false);
      camera.aspect = width / height;
      const half = Math.max(at.halfHeight, at.halfWidth / camera.aspect);
      camera.fov = 2 * Math.atan(half / new Vector3(...at.eye).distanceTo(new Vector3(...at.target))) * 180 / Math.PI;
      camera.updateProjectionMatrix();
      camera.updateMatrixWorld();
    }
    shape.seek(time);
    cubes.instanceMatrix.array.set(shape.matrices);
    cubes.instanceMatrix.needsUpdate = true;
    shape.paints.forEach((paint, slot) => cubes.setColorAt(slot, this.paints[paint]));
    cubes.instanceColor.needsUpdate = true;
    this.renderer.render(this.scene, camera);

    if (!still) for (const board of this.boards) board.style.scale = pushed(time);
    this.cover.style.opacity = still ? 1 : part(time, at.slamEnd, at.slamEnd + 0.3);
    this.rays.style.opacity = still ? 1 : part(time, at.breakEnd - 0.2, at.breakEnd + 0.3);
    this.rays.style.rotate = `${time * 0.25}rad`;
    const gong = time - at.pushEnd;
    this.flash.style.opacity = still ? 0 : Math.max(0.6 * (1 - part(time, 0, at.flashEnd)), gong >= 0 ? 0.3 * (1 - part(gong, 0, 0.18)) : 0);
    this.waves.forEach((wave, i) => {
      const age = gong - i * 0.09;
      wave.hidden = still || age <= 0 || gong > 0.8;
      wave.style.width = `${2 * (60 + age * Math.max(width, height) * 0.9)}px`;
      wave.style.opacity = 0.75 * (1 - part(gong, 0, 0.8));
    });
    const bar = still ? 0 : part(time, 0, at.flashEnd) * (1 - part(time, at.buildEnd, at.buildEnd + 0.3));
    for (const el of this.bars) { el.hidden = !bar; el.style.height = `${10 * bar}%`; }

    // In the middle during the slam, then up to the top while the trophy builds.
    const rise = still ? 1 : settle(part(time, at.breakEnd, at.buildEnd));
    this.banner.hidden = !still && gong < 0;
    this.banner.style.top = `${50 - 37 * rise}%`;
    this.banner.style.scale = (still ? 1 : 0.4 + 0.6 * spring(part(gong, 0, 0.35))) * (1 - 0.25 * rise);
    this.labels.forEach((label, place) => {
      const spot = shape.label(place);
      label.style.opacity = !spot ? 0 : still ? 1 : part(time, at.buildEnd - 0.2, at.buildEnd + 0.1);
      if (!spot) return;
      const { x, y } = new Vector3(...spot).project(camera);
      label.style.left = `${(x + 1) / 2 * width}px`;
      label.style.top = `${(1 - y) / 2 * height}px`;
    });
  }

  finish() {
    if (this.closed) return;
    this.close();
    this.done();
  }

  close() {
    if (this.closed) return;
    this.closed = true;
    clearTimeout(this.limit);
    cancelAnimationFrame(this.frame);
    removeEventListener("keydown", this.onKey, true);
    for (const board of this.boards) board.style.scale = "";
    this.cubes.geometry.dispose();
    this.cubes.material.dispose();
    this.cubes.dispose();
    this.renderer.dispose();
    this.renderer.forceContextLoss();
    this.el.remove();
  }
}
