// Smoke test for players online (GET /v1/stats): a congklak host and guest raise the count
// by two, and it falls back as they leave. Run against `npm run dev` (default) or a deployed
// relay: `node scripts/smoke-stats.mjs wss://krida-relay.ardeman.com`. The deployed relay
// caches stats for 30 s, so use it locally. Needs Node 22+ (global WebSocket).

const base = (process.argv[2] ?? "ws://localhost:8787").replace(/\/$/, "");
const http = base.replace(/^ws/, "http");
const ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
const code = Array.from({ length: 6 }, () => ALPHABET[Math.floor(Math.random() * ALPHABET.length)]).join("");
const key = crypto.randomUUID().replaceAll("-", "");

const congklak = async () => (await (await fetch(`${http}/v1/stats`)).json()).games.congklak ?? 0;
const opened = (ws) => new Promise((r, no) => { ws.onopen = r; ws.onerror = no; });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function expect(want, what) {
  for (let i = 0; i < 20; i++) {
    if (await congklak() === want) return console.log(`ok: ${what} (${want})`);
    await sleep(250);
  }
  throw new Error(`${what}: want ${want}, got ${await congklak()}`);
}

const before = await congklak();
const host = new WebSocket(`${base}/v1/rooms/${code}?role=host&key=${key}&game=congklak&seats=2`);
await opened(host);
await expect(before + 1, "host counted");
const guest = new WebSocket(`${base}/v1/rooms/${code}?role=guest`);
await opened(guest);
await expect(before + 2, "guest counted");
guest.close(1000);
await expect(before + 1, "guest left");
host.close(1000);
await expect(before, "room closed");
console.log("stats smoke passed");
process.exit(0);
