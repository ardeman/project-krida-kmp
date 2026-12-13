// Resume after a deploy-like blip: host and guest both lose their sockets, then reconnect
// with the same host key. Room storage must survive; DATA still routes. Run against
// `npm run dev` or a live relay: `node scripts/smoke-resume.mjs wss://…`.
// Needs Node 22+ (global WebSocket).

const base = (process.argv[2] ?? "ws://localhost:8787").replace(/\/$/, "");
const ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
const code = Array.from({ length: 6 }, () => ALPHABET[Math.floor(Math.random() * ALPHABET.length)]).join("");
const key = crypto.randomUUID().replaceAll("-", "");

const DATA = 1, CONNECTED = 2;
const enc = new TextEncoder(), dec = new TextDecoder();

function open(query) {
  const ws = new WebSocket(`${base}/v1/rooms/${code}?${query}`);
  ws.binaryType = "arraybuffer";
  const inbox = [];
  const waiters = [];
  ws.onmessage = (e) => {
    const b = new Uint8Array(e.data);
    const msg = { kind: b[0], peer: b[1], text: dec.decode(b.subarray(2)) };
    const w = waiters.shift();
    w ? w(msg) : inbox.push(msg);
  };
  ws.closed = new Promise((r) => ws.addEventListener("close", (e) => r(e.code)));
  ws.next = () =>
    inbox.length
      ? Promise.resolve(inbox.shift())
      : timeout(new Promise((r) => waiters.push(r)), "message");
  ws.sendFrame = (kind, peer, text = "") => {
    const p = enc.encode(text);
    const out = new Uint8Array(2 + p.length);
    out[0] = kind; out[1] = peer; out.set(p, 2);
    ws.send(out);
  };
  return ws;
}

function timeout(p, what, ms = 10000) {
  return Promise.race([p, new Promise((_, no) => setTimeout(() => no(new Error(`timed out: ${what}`)), ms))]);
}

function expect(got, want, label) {
  for (const [k, v] of Object.entries(want)) {
    if (got[k] !== v) throw new Error(`${label}: ${k} = ${JSON.stringify(got[k])}, want ${JSON.stringify(v)}`);
  }
  console.log(`ok  ${label}`);
}

/** Abort without a normal 1000 so the room keeps HOST_GRACE (deploy closes are abnormal). */
function kill(ws) {
  if (typeof ws.terminate === "function") ws.terminate();
  else try { ws.close(4000, "blip"); } catch { /* already down */ }
}

const host = open(`role=host&key=${key}&game=congklak&seats=2&public=0&ranked=0`);
await timeout(new Promise((r) => (host.onopen = r)), "host open");

const guest = open("role=guest");
expect(await host.next(), { kind: CONNECTED, peer: 1 }, "host sees guest");
expect(await guest.next(), { kind: CONNECTED, peer: 0 }, "guest sees host");

guest.sendFrame(DATA, 0, '{"type":"hello"}');
expect(await host.next(), { kind: DATA, peer: 1, text: '{"type":"hello"}' }, "guest → host before blip");

kill(guest);
kill(host);
await Promise.all([timeout(guest.closed, "guest closed"), timeout(host.closed, "host closed")]);

const host2 = open(`role=host&key=${key}`);
await timeout(new Promise((r) => (host2.onopen = r)), "host resume open");

const stranger = open(`role=host&key=${"y".repeat(32)}`);
expect({ code: await timeout(stranger.closed, "stranger") }, { code: 4001 }, "room still held by same key");

const guest2 = open("role=guest");
const hostSeesGuest = await host2.next();
if (hostSeesGuest.kind !== CONNECTED) {
  throw new Error(`host sees guest after resume: kind = ${hostSeesGuest.kind}, want ${CONNECTED}`);
}
console.log(`ok  host sees guest after resume (peer ${hostSeesGuest.peer})`);
expect(await guest2.next(), { kind: CONNECTED, peer: 0 }, "guest sees host after resume");

guest2.sendFrame(DATA, 0, '{"type":"hello","rejoin":1}');
expect(await host2.next(), { kind: DATA, peer: hostSeesGuest.peer, text: '{"type":"hello","rejoin":1}' }, "guest → host after resume");

host2.sendFrame(DATA, 0, '{"type":"state","seq":1}');
expect(await guest2.next(), { kind: DATA, text: '{"type":"state","seq":1}' }, "host → guest after resume");

host2.close(1000);
guest2.close(1000);
console.log("all ok");
process.exit(0);
