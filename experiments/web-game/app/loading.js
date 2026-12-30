// The apps' waiting picture: the die of the Krida logo turning on its axis (SpinningDie in ui/Loading.kt).
const TURN_MS = 2400, TILT = 0.6155, BROWN = "#8f552a";
const cells = (color, size, corners) => corners.map(([u, v]) => ({ color, u, v, size }));
const pips = (...centers) => cells(BROWN, 0.16, centers.map(([u, v]) => [u - 0.08, v - 0.08]));
const K = cells(BROWN, 0.13, [[0.24, 0.695], [0.24, 0.565], [0.24, 0.435], [0.24, 0.305], [0.24, 0.175], [0.37, 0.435], [0.5, 0.305], [0.63, 0.175], [0.5, 0.565], [0.63, 0.695]]);
const TILES = [["#d6453d", 0.17, 0.17], ["#2f6fd1", 0.61, 0.17], ["#f0b429", 0.17, 0.61], ["#3e9a4f", 0.61, 0.61]].flatMap(([color, u, v]) => cells(color, 0.22, [[u, v]]));
/** Each face: a corner, its two edges, the way it looks, and what is on it. */
const FACES = [
  { o: [-1, 1, -1], u: [2, 0, 0], v: [0, 0, 2], n: [0, 1, 0], marks: TILES, top: true },
  { o: [-1, 1, 1], u: [2, 0, 0], v: [0, -2, 0], n: [0, 0, 1], marks: K },
  { o: [1, 1, 1], u: [0, 0, -2], v: [0, -2, 0], n: [1, 0, 0], marks: cells(BROWN, 0.34, [[0.33, 0.33]]) },
  { o: [1, 1, -1], u: [-2, 0, 0], v: [0, -2, 0], n: [0, 0, -1], marks: pips([0.23, 0.23], [0.77, 0.77]) },
  { o: [-1, 1, -1], u: [0, 0, 2], v: [0, -2, 0], n: [-1, 0, 0], marks: pips([0.23, 0.23], [0.77, 0.23], [0.23, 0.5], [0.77, 0.5], [0.23, 0.77], [0.77, 0.77]) },
];
const LIGHT = [232, 213, 189], DARK = [205, 181, 151];

export class Loading {
  constructor(canvas) { this.canvas = canvas; }

  /** Turns until [stop]; stands still for people who ask for less motion. */
  start() {
    if (this.frame) return;
    const still = matchMedia("(prefers-reduced-motion: reduce)").matches;
    const next = (now) => {
      this.draw(still ? 0 : (now % TURN_MS) / TURN_MS * 2 * Math.PI);
      this.frame = requestAnimationFrame(next);
    };
    this.frame = requestAnimationFrame(next);
  }

  stop() {
    cancelAnimationFrame(this.frame);
    this.frame = 0;
  }

  draw(angle) {
    const { canvas } = this, edge = Math.round(canvas.clientWidth * devicePixelRatio), g = canvas.getContext("2d");
    if (canvas.width !== edge) canvas.width = canvas.height = edge;
    g.clearRect(0, 0, edge, edge);
    const c = Math.cos(angle - Math.PI / 4), s = Math.sin(angle - Math.PI / 4), ct = Math.cos(TILT), st = Math.sin(TILT);
    const turn = ([x, y, z]) => { const depth = z * c - x * s; return [x * c + z * s, y * ct - depth * st, y * st + depth * ct]; };
    for (const { o, u, v, n, marks, top } of FACES) {
      const [nx, , nz] = turn(n);
      if (nz <= 0.001) continue;
      const paint = (color, corners) => {
        g.fillStyle = g.strokeStyle = color;
        g.beginPath();
        for (const [a, b] of corners) {
          const [x, y] = turn(o.map((at, i) => at + u[i] * a + v[i] * b));
          g.lineTo(edge / 2 + x * edge / 3.4, edge / 2 - y * edge / 3.4);
        }
        g.closePath();
        g.fill();
      };
      const lit = Math.min(Math.max(0.5 - nx, 0), 1);
      paint(top ? "#fff7ec" : `rgb(${DARK.map((dark, i) => dark + (LIGHT[i] - dark) * lit)})`, [[0, 0], [1, 0], [1, 1], [0, 1]]);
      g.stroke(); // No seam between two faces.
      for (const { color, u: a, v: b, size } of marks) paint(color, [[a, b], [a + size, b], [a + size, b + size], [a, b + size]]);
    }
  }
}
