import {
  BufferAttribute, BufferGeometry, InstancedMesh, LinearSRGBColorSpace, Mesh, MeshBasicMaterial,
  Object3D, PerspectiveCamera, Scene, Vector3, WebGLRenderer,
} from "three";
import { WebBoard } from "@rules";

const rules = WebBoard.getInstance?.() ?? WebBoard;
const EASE_PER_SECOND = 14; // As in the apps' BoardRenderer.
const MIN_VERTICAL_FOV = 31; // Very wide windows: keep both rows in view.

function geometry(mesh) {
  const g = new BufferGeometry();
  g.setAttribute("position", new BufferAttribute(mesh.positions, 3));
  g.setAttribute("color", new BufferAttribute(mesh.colors, 3));
  g.setIndex(new BufferAttribute(new Uint32Array(mesh.indices), 1));
  return g;
}

/**
 * Draws the shared Congklak board. Light is baked into the vertex colours, so everything is
 * unlit. Frames are drawn only while something moves.
 */
export class Board {
  constructor(canvas) {
    this.renderer = new WebGLRenderer({ canvas, antialias: true, alpha: true });
    // The shared colours are sRGB and already lit: write them to the screen unchanged.
    this.renderer.outputColorSpace = LinearSRGBColorSpace;
    this.scene = new Scene();
    this.camera = new PerspectiveCamera(30, 1, 0.5, 100);
    const paint = new MeshBasicMaterial({ vertexColors: true });
    this.skin = ["congklak_board_teak", "congklak_seeds_classic"];
    this.wood = new Mesh(geometry(rules.board(this.skin[0])), paint);
    this.scene.add(this.wood);

    this.count = rules.seedCount;
    this.now = new Float32Array(this.count * 3);
    this.goal = new Float32Array(this.count * 3);
    this.placed = false;
    this.piles = [0, 1].map((variant) => {
      const seeds = [...Array(this.count).keys()].filter((i) => rules.seedVariant(i) === variant);
      const mesh = new InstancedMesh(geometry(rules.seed(variant, this.skin[1])), paint, seeds.length);
      mesh.frustumCulled = false;
      this.scene.add(mesh);
      return { mesh, seeds };
    });
    const ring = geometry(rules.ring());
    this.rings = [...Array(rules.pits).keys()].map((pit) => {
      if (rules.isStore(pit)) return null;
      const mesh = new Mesh(ring, paint);
      mesh.position.set(...rules.ringOrigin(pit));
      mesh.visible = false;
      this.scene.add(mesh);
      return mesh;
    });
    this.setSeat(0);
    this.dummy = new Object3D();
    this.frame = 0;
    this.last = 0;
    canvas.addEventListener("webglcontextrestored", () => this.wake());
  }

  /** Wood and seed colors, by their cosmetics item ids. */
  setSkin(board, seeds) {
    const swap = (mesh, next) => { mesh.geometry.dispose(); mesh.geometry = geometry(next); };
    if (board !== this.skin[0]) swap(this.wood, rules.board(board));
    if (seeds !== this.skin[1]) this.piles.forEach(({ mesh }, variant) => swap(mesh, rules.seed(variant, seeds)));
    this.skin = [board, seeds];
    this.wake();
  }

  setSeeds(targets) {
    this.goal.set(targets);
    if (!this.placed) this.now.set(targets);
    this.placed = true;
    this.wake();
  }

  showRings(pits) {
    this.rings.forEach((ring, pit) => { if (ring) ring.visible = pits.includes(pit); });
    this.wake();
  }

  /** Seat 1 looks from the other long side. */
  setSeat(seat) {
    const turn = ([x, y, z]) => (seat === 1 ? [-x, y, -z] : [x, y, z]);
    this.camera.position.set(...turn(rules.cameraEye));
    this.camera.lookAt(...turn(rules.cameraTarget));
  }

  /** Fits a [width] × [height] stage; returns each pit's middle in stage pixels. */
  resize(width, height) {
    this.renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
    this.renderer.setSize(width, height, false);
    const rad = Math.PI / 180;
    const fov = (2 * Math.atan(Math.tan((rules.cameraFov * rad) / 2) / (width / height))) / rad;
    this.camera.fov = Math.max(fov, MIN_VERTICAL_FOV);
    this.camera.aspect = width / height;
    this.camera.updateProjectionMatrix();
    this.camera.updateMatrixWorld();
    this.wake();
    return [...Array(rules.pits).keys()].map((pit) => {
      const p = new Vector3(...rules.pitAnchor(pit)).project(this.camera);
      return [((p.x + 1) / 2) * width, ((1 - p.y) / 2) * height];
    });
  }

  wake() {
    if (this.frame) return;
    this.last = performance.now();
    this.frame = requestAnimationFrame((time) => this.draw(time));
  }

  draw(time) {
    this.frame = 0;
    const ease = Math.min(1, (Math.max(0, time - this.last) / 1000) * EASE_PER_SECOND);
    this.last = time;
    let moving = false;
    for (let i = 0; i < this.now.length; i++) {
      const d = this.goal[i] - this.now[i];
      if (Math.abs(d) > 0.002) { this.now[i] += d * ease; moving = true; } else this.now[i] = this.goal[i];
    }
    for (const { mesh, seeds } of this.piles) {
      seeds.forEach((seed, at) => {
        this.dummy.position.fromArray(this.now, seed * 3);
        this.dummy.rotation.y = rules.yaw(seed);
        this.dummy.updateMatrix();
        mesh.setMatrixAt(at, this.dummy.matrix);
      });
      mesh.instanceMatrix.needsUpdate = true;
    }
    this.renderer.render(this.scene, this.camera);
    if (moving) this.frame = requestAnimationFrame((next) => this.draw(next));
  }
}
