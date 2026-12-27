// CPU of the room itself in Node, without sockets or storage: node scripts/bench.mjs
import { ServerRoom, TestGuest } from "../build/compileSync/js/main/productionExecutable/kotlin/krida-server-host.mjs";

const pct = (list, p) => list.sort((x, y) => x - y)[Math.floor((list.length - 1) * p)].toFixed(3);
const each = [], replays = [], logs = [], sent = [];
let first;
for (let game = 0; game < 200; game++) {
  const log = [];
  let bytes = 0, at = 1_000;
  const guests = {}, queue = [];
  const t = performance.now();
  const room = new ServerRoom("ABCDEF", game, (peer, data) => { bytes += data.length; queue.push([peer, data]); }, () => {});
  const act = (peer, data) => {
    const start = performance.now();
    room.message(peer, data, ++at);
    each.push(performance.now() - start);
    first ??= performance.now() - t;
    log.push([peer, data, at]);
  };
  const out = [];
  for (const peer of [1, 2]) { guests[peer] = new TestGuest(`P${peer}`, null, data => out.push([peer, data])); guests[peer].connected(); }
  while (true) {
    while (out.length) act(...out.shift());
    while (queue.length) { const [peer, data] = queue.shift(); guests[peer].message(data); }
    if (room.finished) break;
    if (!out.length) Object.values(guests).find(g => g.canMove).move();
  }
  const start = performance.now();
  const again = new ServerRoom("ABCDEF", game, () => {}, () => {});
  for (const e of log) again.message(...e);
  replays.push(performance.now() - start);
  if (again.stateJson !== room.stateJson || again.seq !== room.seq) throw new Error(`replay of game ${game} differs`);
  logs.push(log.length); sent.push(bytes / 1024);
}
console.log(`200 games, every replay identical`);
console.log(`first message (cold)  ${first.toFixed(1)} ms`);
console.log(`one message           p50 ${pct(each, .5)} ms, p99 ${pct(each, .99)} ms`);
console.log(`replay a whole game   p50 ${pct(replays, .5)} ms, max ${pct(replays, 1)} ms`);
console.log(`messages per game     p50 ${pct(logs, .5)}, max ${pct(logs, 1)}`);
console.log(`sent per game         p50 ${pct(sent, .5)} KB`);
