// Test only: hosts a room as a phone does (the apps' HostSession), its own moves made by
// a computer. Starts by itself once a guest is in, and again after each game.
//   node scripts/host.mjs [ws://localhost:8787] [CODE] [congklak|urut_angka] [seats]
// It waits for all seats but its own
// Send it SIGUSR2 to drop its link for 5 seconds.
import { TestHost, WebKrida } from "../build/compileSync/js/main/productionExecutable/kotlin/krida-web-game.mjs";

const relay = process.argv[2] ?? "ws://localhost:8787";
const code = process.argv[3] ?? "KRDTST";
const game = process.argv[4] ?? "congklak", seats = Number(process.argv[5] ?? 2);
if (!WebKrida.getInstance().parseRoom(code)) throw new Error("bad code");
const PACE = Number(process.env.PACE ?? 1500);
const key = crypto.randomUUID().replaceAll("-", "");
const log = (...text) => console.log(...text);
let ws, guests = new Set();

const host = new TestHost(game, "Ayu", seats, code, (peer, bytes) => {
  if (ws.readyState !== 1) return;
  const out = new Uint8Array(2 + bytes.length);
  out[0] = 1; out[1] = peer; out.set(bytes, 2);
  ws.send(out);
});

function connect() {
  ws = new WebSocket(`${relay}/v1/rooms/${code}?role=host&key=${key}&game=${game}&seats=${seats}&public=0&ranked=0`);
  ws.binaryType = "arraybuffer";
  ws.onopen = () => log("open", code);
  ws.onclose = (e) => log("closed", e.code);
  ws.onmessage = ({ data }) => {
    const b = new Int8Array(data), peer = b[1] & 255;
    if (b[0] === 2) { log("guest", peer); guests.add(peer); host.joined(peer); }
    if (b[0] === 3) { log("gone", peer); guests.delete(peer); host.gone(peer); }
    if (b[0] === 1) host.message(peer, b.slice(2));
  };
}
connect();
process.on("SIGUSR2", () => { log("dropping"); ws.close(4000, "blip"); setTimeout(connect, 5000); });

let seq = 0, startAt = 0;
setInterval(() => {
  if (ws.readyState !== 1) return;
  if (host.seq === 0) {
    if (host.players < seats) { startAt = 0; return; }
    startAt ||= Date.now() + 2 * PACE;
    if (Date.now() > startAt) { log("start:", host.names); host.start(); }
  } else if (host.finished) {
    if (seq !== -1) { seq = -1; log("finished", [...host.pits].join(" ")); setTimeout(() => { host.restart(); seq = 0; }, 4 * PACE); }
  } else host.step();
}, PACE);
