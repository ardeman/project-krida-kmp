// The 3D villagers of Penyusup and Werewolf, as the apps' PenyusupScene and WerewolfScene: a shared
// animator (a WebCast) says where everything is, this draws it in the panel it is given.
import { Matrix4, Mesh, MeshBasicMaterial, PerspectiveCamera, Scene, Vector3 } from "three";
import * as gl from "../gl.js";

export const calm = matchMedia("(prefers-reduced-motion: reduce)");
// The ring needs this shape; a narrower panel sees more above and below it.
const ASPECT = 1.25, HALF = Math.PI / 360;
const LONGEST_MS = 9000;

export class Cast {
  /** [model]: a WebCast. Another one of the same kind can take its place. */
  constructor(model) {
    this.model = model;
    this.scene = new Scene();
    this.camera = new PerspectiveCamera(model.fov, 1, 0.5, 100);
    this.camera.position.set(...model.eye);
    this.camera.lookAt(...model.target);
    this.lit = new MeshBasicMaterial({ vertexColors: true });
    this.warm = new MeshBasicMaterial({ vertexColors: true });
    this.ground = new Mesh(gl.geometry(model.ground()), this.lit);
    this.scene.add(this.ground);
    this.nodes = [];
    this.build();
    this.waiting = [];
    this.size = [1, 1];
    this.frame = this.last = 0;
  }

  build() {
    const shapes = new Map(); // Eight villagers share one card's mesh.
    for (const { mesh } of this.nodes) { this.scene.remove(mesh); mesh.geometry.dispose(); }
    this.nodes = this.model.parts().flatMap(({ node, meshes }) => meshes.map((shape, index) => {
      if (!shapes.has(shape.positions)) shapes.set(shape.positions, gl.geometry(shape));
      const mesh = new Mesh(shapes.get(shape.positions), this.model.glows(node) ? gl.paint : this.lit);
      mesh.matrixAutoUpdate = false;
      this.scene.add(mesh);
      return { node, index, mesh };
    }));
  }

  /** Fits the whole ring in a panel of this size. */
  resize(width, height) {
    if (!width || !height) return;
    this.size = [width, height];
    gl.resize(this, width, height);
    this.camera.aspect = width / height;
    this.camera.fov = Math.atan(Math.tan(this.model.fov * HALF) * Math.max(1, ASPECT / this.camera.aspect)) / HALF;
    this.camera.updateProjectionMatrix();
    this.wake();
  }

  /** Where each seat's name plate goes, in pixels. */
  spots() {
    const [width, height] = this.size;
    this.camera.updateMatrixWorld();
    return this.model.spots().map(({ at, below, side }) => {
      const { x, y } = new Vector3(...at).project(this.camera);
      return { x: ((x + 1) * width) / 2, y: ((1 - y) * height) / 2, below, side };
    });
  }

  wake() {
    this.place();
    gl.render(this, this.scene, this.camera);
    if (!this.frame) { this.last = 0; this.frame = requestAnimationFrame(this.run); }
  }

  run = (now) => {
    this.frame = 0;
    if (!gl.shows(this)) return;
    this.model.step(this.last ? Math.min((now - this.last) / 1000, 0.05) : 0);
    this.last = now;
    this.place();
    gl.render(this, this.scene, this.camera);
    if (!this.model.beating) this.release();
    this.frame = requestAnimationFrame(this.run);
  };

  place() {
    const { model } = this, dark = (1 - 0.8 * model.gloom) ** (1 / 2.2), seat = model.litSeat();
    this.lit.color.setRGB(dark, dark, dark);
    this.warm.color.setRGB(1, 0.95, 0.87);
    for (const { node, index, mesh } of this.nodes) {
      mesh.visible = model.visible(node, index);
      if (!mesh.visible) continue;
      mesh.matrix.copy(new Matrix4().fromArray(model.matrix(node, index)));
      mesh.matrixWorldNeedsUpdate = true;
      if (!model.glows(node)) mesh.material = index === seat && model.worn(node) ? this.warm : this.lit;
    }
  }

  release() {
    const { waiting } = this;
    this.waiting = [];
    waiting.forEach((done) => done());
  }

  skip() {
    this.model.skip();
    this.wake();
    if (!this.model.beating) this.release();
  }

  /** Resolves when no scene plays any more, but never after [forget]. */
  over() {
    if (!this.model.beating) return Promise.resolve();
    // A hidden page draws nothing, so its scenes would never end.
    if (document.hidden) this.skip();
    clearTimeout(this.limit);
    this.limit = setTimeout(() => this.skip(), LONGEST_MS);
    return this.model.beating ? new Promise((done) => this.waiting.push(done)) : Promise.resolve();
  }

  forget() {
    clearTimeout(this.limit);
    this.waiting = [];
  }
}
