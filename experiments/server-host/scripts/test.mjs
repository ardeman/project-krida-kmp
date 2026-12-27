// Plays Congklak on a local server-hosted room with the apps' own GuestSession.
// Build first (docs/server-host.md), then: node scripts/test.mjs
import { spawn } from "node:child_process";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { fileURLToPath } from "node:url";
import assert from "node:assert/strict";
import { TestGuest } from "../build/compileSync/js/main/productionExecutable/kotlin/krida-server-host.mjs";

const root = fileURLToPath(new URL("..", import.meta.url));
const port = 8807, base = `127.0.0.1:${port}`;
const data = await mkdtemp(`${tmpdir()}/krida-server-host-`);
const sleep = ms => new Promise(r => setTimeout(r, ms));
let server;

async function up() {
  server = spawn(`${root}/../../relay/node_modules/.bin/wrangler`,
    ["dev", "--local", "--ip", "127.0.0.1", "--port", port, "--inspector-port", "0", "--persist-to", data, "--log-level", "error", "--show-interactive-dev-session=false"],
    { cwd: root, detached: true, stdio: ["ignore", "inherit", "inherit"], env: { ...process.env, WRANGLER_SEND_METRICS: "false" } });
  await until(async () => { try { return (await fetch(`http://${base}/`)).status === 404; } catch { return false; } }, "server up", 40_000);
}
/** Kills the whole process group at once, as a crash would. */
async function crash() {
  const gone = new Promise(r => server.once("exit", r));
  process.kill(-server.pid, "SIGKILL");
  await gone;
}
async function until(check, what, ms = 10_000) {
  const end = Date.now() + ms;
  while (!(await check())) { if (Date.now() > end) throw new Error(`timed out: ${what}`); await sleep(20); }
}
async function create() { return (await (await fetch(`http://${base}/v1/server-rooms`, { method: "POST" })).json()).code; }

function join(code, name, token = null) {
  const ws = new WebSocket(`ws://${base}/v1/rooms/${code}?role=guest`);
  ws.binaryType = "arraybuffer";
  const p = { ws };
  p.guest = new TestGuest(name, token, bytes => {
    if (ws.readyState !== 1) return;
    const out = new Uint8Array(2 + bytes.length);
    out[0] = 1; out.set(bytes, 2);
    ws.send(out);
  });
  ws.onmessage = e => {
    const b = new Int8Array(e.data);
    if (b[0] === 2) p.guest.connected();
    else if (b[0] === 3) p.guest.disconnected();
    else if (b[0] === 1) p.guest.message(b.slice(2));
  };
  ws.onclose = e => { p.closed = e.code; };
  ws.onerror = () => {};
  return p;
}
/** Each person moves as soon as it may, until [stop]. */
async function play(players, stop, ms = 45_000) {
  const moved = new Map();
  await until(() => {
    if (stop()) return true;
    for (const p of players) if (p.guest.canMove && moved.get(p) !== p.guest.seq) { moved.set(p, p.guest.seq); p.guest.move(); }
    return false;
  }, "game", ms);
}
const ok = what => console.log(`ok  ${what}`);
const same = (a, b) => a.guest.seq === b.guest.seq && a.guest.stateJson === b.guest.stateJson;

try {
  await up();
  const none = join("ABCDEF", "Nobody");
  await until(() => none.closed === 4004, "4004");
  ok("a room nobody made is refused (4004)");

  // The three rooms run side by side: the drop needs its 15 s, the others don't wait for it.
  await Promise.all([
    (async () => {
      const code = await create(), a = join(code, "Ayu"), b = join(code, "Budi");
      await until(() => a.guest.seq === 1 && b.guest.seq === 1, "start");
      assert.notEqual(a.guest.seat, b.guest.seat);
      ok("two guests are seated and the game starts by itself");
      const late = join(code, "Citra");
      await until(() => late.guest.rejected, "reject");
      ok(`a third player is refused (${late.guest.rejected})`);
      // During the dice-off any move just throws the die, so wait for the first real turn.
      const sowing = p => p.guest.stateJson && !JSON.parse(p.guest.stateJson).opening;
      await play([a, b], () => sowing(a) && sowing(b) && same(a, b));
      const mover = a.guest.canMove ? a : b, before = mover.guest.seq;
      mover.guest.cheat();
      await until(() => mover.guest.invalid, "invalid");
      assert.equal(mover.guest.seq, before);
      ok(`an illegal move is refused (${mover.guest.invalid})`);
      await play([a, b], () => a.guest.finished && b.guest.finished);
      assert.ok(same(a, b));
      ok(`a full game ends the same on both phones (${a.guest.seq} states)`);
    })(),
    (async () => {
      const code = await create(), a = join(code, "Ayu"), b = join(code, "Budi");
      await play([a, b], () => a.guest.seq >= 8 && b.guest.seq >= 8);
      const seat = a.guest.seat, token = a.guest.token;
      a.ws.close(1000);
      await until(() => b.guest.botSeats.includes(seat), "handoff", 20_000);
      ok("the first player leaves: the game goes on and a computer takes the seat");
      const seq = b.guest.seq;
      await play([b], () => b.guest.seq >= seq + 3 || b.guest.finished, 20_000);
      ok("the computer plays its turns");
      const back = join(code, "Ayu", token);
      await until(() => back.guest.seq > 0 && same(back, b), "rejoin");
      assert.equal(back.guest.seat, seat);
      assert.ok(!b.guest.botSeats.includes(seat));
      ok("the player comes back and has the seat again");
    })(),
  ]);

  const code = await create(), a = join(code, "Ayu"), b = join(code, "Budi");
  await play([a, b], () => a.guest.seq >= 12);
  await until(() => same(a, b), "settle");
  const seq = a.guest.seq, state = a.guest.stateJson;
  await crash();
  await up();
  const a2 = join(code, "Ayu", a.guest.token), b2 = join(code, "Budi", b.guest.token);
  await until(() => a2.guest.seq > 0 && b2.guest.seq > 0, "resume");
  assert.equal(a2.guest.seq, seq);
  assert.equal(a2.guest.stateJson, state);
  ok("the server dies mid-game: the room comes back at the same move");
  await play([a2, b2], () => a2.guest.finished && b2.guest.finished);
  assert.ok(same(a2, b2));
  ok("and the game is played to the end");
  console.log("all ok");
} catch (e) {
  console.error(e);
  process.exitCode = 1;
} finally {
  try { process.kill(-server.pid, "SIGKILL"); } catch { /* Already gone. */ }
  await rm(data, { recursive: true, force: true, maxRetries: 5, retryDelay: 100 });
}
process.exit();
