// The page's one WebGL canvas. Browsers allow only a few, so the games share it: the board that
// is on screen takes it with [show].
import { BufferAttribute, BufferGeometry, LinearSRGBColorSpace, MeshBasicMaterial, WebGLRenderer } from "three";

let renderer = null;
let owner = null;

/** Light is baked into the shared vertex colors, so everything is unlit. */
export const paint = new MeshBasicMaterial({ vertexColors: true });

/** Throws when the browser has no WebGL. */
export function openCanvas(canvas) {
  renderer = new WebGLRenderer({ canvas, antialias: true, alpha: true });
  // The shared colours are sRGB and already lit: write them to the screen unchanged.
  renderer.outputColorSpace = LinearSRGBColorSpace;
  canvas.addEventListener("webglcontextrestored", () => owner?.wake());
}

export const ready = () => !!renderer;

/** Puts the canvas behind everything in [parent] and gives it to [board], which has wake(). */
export function show(board, parent) {
  owner = board;
  if (renderer.domElement.parentElement !== parent) parent.prepend(renderer.domElement);
}

/** For a game without a board. */
export function hide() {
  owner = null;
  renderer?.domElement.remove();
}

export function resize(board, width, height) {
  if (owner !== board) return;
  renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
  renderer.setSize(width, height, false);
}

/** [board] is the one on screen. */
export const shows = (board) => owner === board;

/** Draws for the [board] that has the canvas; others keep their changes for later. */
export function render(board, scene, camera) { if (owner === board) renderer.render(scene, camera); }

export function geometry(mesh) {
  const g = new BufferGeometry();
  g.setAttribute("position", new BufferAttribute(mesh.positions, 3));
  g.setAttribute("color", new BufferAttribute(mesh.colors, 3));
  g.setIndex(new BufferAttribute(new Uint32Array(mesh.indices), 1));
  return g;
}
