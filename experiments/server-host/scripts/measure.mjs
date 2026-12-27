// Plays Congklak at human pace on the deployed test Worker (docs/server-host.md):
//   HOST=<name>.workers.dev KEY=<key> node scripts/measure.mjs > rooms.json
// With BURST=300 it opens that many rooms at once for a minute instead, to see the server scale.
// Cloudflare's own analytics, grouped by object name (the room code), give the cost.
import { TestGuest } from "../build/compileSync/js/main/productionExecutable/kotlin/krida-server-host.mjs";

const { HOST, KEY } = process.env;
const BURST = Number(process.env.BURST) || 0;
const LIMIT = BURST ? 60_000 : 12 * 60_000;
// think: how long a person takes to move. leave: the first player goes away after this many states.
const GROUPS = BURST ? { burst: { rooms: BURST, think: [2_000, 5_000] } } : {
  normal: { rooms: 20, think: [4_000, 12_000] },
  slow: { rooms: 10, think: [15_000, 30_000] },
  left: { rooms: 10, think: [4_000, 12_000], leave: 8 },
};
const sleep = ms => new Promise(r => setTimeout(r, ms));

function join(code, name) {
  const ws = new WebSocket(`wss://${HOST}/v1/rooms/${code}?role=guest&key=${KEY}`);
  ws.binaryType = "arraybuffer";
  const p = { ws, sent: 0, received: 0, moved: -1 };
  p.guest = new TestGuest(name, null, bytes => {
    if (ws.readyState !== 1) return;
    const out = new Uint8Array(2 + bytes.length);
    out[0] = 1; out.set(bytes, 2);
    ws.send(out); p.sent++;
  });
  ws.onmessage = e => {
    p.received++;
    const b = new Int8Array(e.data);
    if (b[0] === 2) p.guest.connected();
    else if (b[0] === 3) p.guest.disconnected();
    else if (b[0] === 1) p.guest.message(b.slice(2));
    if (p.askedAt && p.guest.seq > p.moved) { p.answers.push(Date.now() - p.askedAt); p.askedAt = 0; }
  };
  p.answers = [];
  ws.onclose = e => { p.closed = e.code; };
  ws.onerror = () => {};
  return p;
}

async function room(group, { think: [min, max], leave }) {
  const asked = Date.now();
  const { code } = await (await fetch(`https://${HOST}/v1/server-rooms?key=${KEY}`, { method: "POST" })).json();
  const created = Date.now() - asked;
  const all = [join(code, "Ayu"), join(code, "Budi")], start = Date.now();
  let here = all;
  while (Date.now() - start < LIMIT && !here.every(p => p.guest.finished) && !here.some(p => p.closed)) {
    if (leave && here.length === 2 && all[0].guest.seq >= leave) { all[0].ws.close(1000); here = [all[1]]; }
    for (const p of here) {
      if (!p.guest.canMove || p.moved === p.guest.seq) continue;
      const seq = p.moved = p.guest.seq;
      setTimeout(() => {
        if (p.guest.seq !== seq || !p.guest.canMove) { p.moved = -1; return; }
        p.askedAt = Date.now(); p.guest.move();
      }, min + Math.random() * (max - min));
    }
    await sleep(100);
  }
  const seconds = Math.round((Date.now() - start) / 1000);
  for (const p of here) p.ws.close(1000);
  return { code, group, created, seconds, states: all[1].guest.seq, finished: all[1].guest.finished, closed: here.map(p => p.closed ?? null),
    sent: all[0].sent + all[1].sent, received: all[0].received + all[1].received, answers: all.flatMap(p => p.answers) };
}

const from = new Date().toISOString();
const rooms = await Promise.all(Object.entries(GROUPS).flatMap(([name, g]) => Array.from({ length: g.rooms }, () => room(name, g))));
await sleep(70_000); // The rooms forget themselves after 60 s; that alarm is part of the cost.
console.log(JSON.stringify({ from, to: new Date().toISOString(), rooms }));
process.exit();
