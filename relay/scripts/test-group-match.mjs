import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import ts from 'typescript';

const source = await readFile(new URL('../src/group-matchmaker.ts', import.meta.url), 'utf8');
const compiled = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ES2022 } }).outputText;
const { GroupMatchmaker, validSeats } = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString('base64')}`);

class Socket {
  attachment = null;
  messages = [];
  serializeAttachment(value) { this.attachment = structuredClone(value); }
  deserializeAttachment() { return structuredClone(this.attachment); }
  send(value) { this.messages.push(JSON.parse(value)); }
  close(code) { this.closeCode = code; }
  get last() { return this.messages.at(-1); }
}
function setup(t, target = 4, game = 'ular_tangga') {
  let now = 1_000;
  t.mock.method(Date, 'now', () => now);
  const originalPair = globalThis.WebSocketPair, originalResponse = globalThis.Response;
  globalThis.WebSocketPair = class {
    constructor() { this[0] = new Socket(); this[1] = new Socket(); }
  };
  globalThis.Response = class {
    constructor(body, options) { Object.assign(this, options); }
  };
  t.after(() => { globalThis.WebSocketPair = originalPair; globalThis.Response = originalResponse; });
  const sockets = [];
  const ctx = {
    acceptWebSocket(ws) { sockets.push(ws); }, getWebSockets() { return sockets; },
    storage: { async setAlarm(at) { ctx.alarm = at; }, async deleteAlarm() { ctx.alarm = null; } },
  };
  let worker = new GroupMatchmaker(ctx);
  return {
    get worker() { return worker; }, ctx,
    async add() {
      await worker.fetch(new Request(`https://relay/v1/match/${game}/${target}?flow=group`, { headers: { Upgrade: 'websocket' } }));
      return sockets.at(-1);
    },
    async advance(ms) { now += ms; await worker.alarm(); },
    async action(ws, type, fields = {}) { await worker.webSocketMessage(ws, JSON.stringify({ type, revision: ws.last.revision, ...fields })); },
    wake() { worker = new GroupMatchmaker(ctx); },
  };
}
for (const target of [2, 3, 4]) test(`${target} humans required; guests wait for host readiness`, async t => {
  const f = setup(t, target), players = [];
  for (let i = 0; i < target; i++) {
    players.push(await f.add());
    if (i < target - 1) assert.equal(players[0].last.type, 'queue');
  }
  const host = players.find(ws => ws.last.type === 'prepare_host');
  assert.ok(host);
  assert.equal(host.last.humans, target);
  assert.equal(host.last.bots, 0);
  assert.ok(players.every(ws => ws.messages.every(m => m.type !== 'matched')));
  await f.action(players.find(ws => ws !== host), 'host_ready');
  assert.ok(players.every(ws => ws.last.type !== 'matched'));
  await f.action(host, 'host_ready');
  assert.equal(host.last.role, 'host');
  assert.equal(players.filter(ws => ws.last.role === 'guest').length, target - 1);
  assert.ok(players.every(ws => ws.last.code === host.last.code && ws.closeCode === 1000));
});
test('both humans must agree to two computers in a four-seat search', async t => {
  const f = setup(t), a = await f.add(), b = await f.add();
  await f.advance(20_000);
  assert.equal(a.last.offer, true);
  assert.equal(a.last.bots, 2);
  await f.action(a, 'accept_bots');
  assert.equal(a.last.accepted, true);
  assert.equal(b.last.agreed, 1);
  assert.equal(a.last.type, 'queue');
  await f.action(b, 'accept_bots');
  assert.equal(a.last.type, 'prepare_host');
  assert.equal(b.last.type, 'preparing');
  await f.action(a, 'host_ready');
  assert.equal(a.last.humans, 2);
  assert.equal(a.last.bots, 2);
});
test('cannot agree to computers before the offer', async t => {
  const f = setup(t), a = await f.add();
  await f.action(a, 'accept_bots');
  assert.equal(a.deserializeAttachment().consent, false);
  assert.equal(a.last.offer, false);
});
test('keep searching preserves the group and clears agreements', async t => {
  const f = setup(t), a = await f.add(), b = await f.add();
  await f.advance(20_000);
  await f.action(a, 'accept_bots');
  await f.action(b, 'keep_searching');
  assert.equal(a.last.humans, 2);
  assert.equal(a.last.offer, false);
  assert.equal(a.last.remaining, 20);
  assert.equal(a.last.agreed, 0);
  assert.equal(a.deserializeAttachment().group, b.deserializeAttachment().group);
});
test('cancellation clears consent; remaining player can choose a local bot game', async t => {
  const f = setup(t), a = await f.add(), b = await f.add();
  await f.advance(20_000);
  await f.action(a, 'accept_bots');
  await f.worker.webSocketClose(b);
  assert.equal(a.last.humans, 1);
  assert.equal(a.last.accepted, false);
  await f.action(a, 'accept_bots');
  assert.equal(a.last.role, 'solo');
  assert.equal(a.last.target, 4);
});
test('a new player invalidates earlier consent', async t => {
  const f = setup(t), a = await f.add();
  await f.add();
  await f.advance(20_000);
  await f.action(a, 'accept_bots');
  const c = await f.add();
  assert.equal(a.last.humans, 3);
  assert.equal(a.last.bots, 1);
  assert.equal(a.last.agreed, 0);
  assert.equal(c.last.offer, true);
});
test('hibernation preserves the queue and deadlines; missing host fails everyone', async t => {
  const f = setup(t), a = await f.add(), b = await f.add();
  f.wake();
  await f.advance(20_000);
  assert.equal(a.last.offer, true);
  await f.action(a, 'accept_bots'); await f.action(b, 'accept_bots');
  f.wake();
  await f.advance(15_000);
  assert.equal(a.last.type, 'match_error'); assert.equal(b.last.type, 'match_error');
  assert.equal(f.ctx.alarm, null);
});
test('cancelling room preparation fails peers; fresh searches use another group', async t => {
  const f = setup(t, 2), a = await f.add(), b = await f.add();
  await f.worker.webSocketClose(a);
  assert.equal(b.last.type, 'match_error');
  const c = await f.add();
  assert.equal(c.last.type, 'queue'); assert.equal(c.last.humans, 1);
  assert.notEqual(c.deserializeAttachment().group, b.deserializeAttachment().group);
});

test('agreement for an earlier composition cannot accept new computer seats', async t => {
  const f = setup(t), a = await f.add();
  await f.add(); await f.advance(20_000);
  const revision = a.last.revision;
  await f.add();
  await f.worker.webSocketMessage(a, JSON.stringify({ type: 'accept_bots', revision }));
  assert.equal(a.deserializeAttachment().consent, false);
});

for (const humans of [2, 3]) test(`${humans} humans can unanimously start without computers`, async t => {
  const f = setup(t), players = [];
  for (let i = 0; i < humans; i++) players.push(await f.add());
  await f.advance(20_000);
  for (const player of players.slice(0, -1)) {
    await f.action(player, 'accept_humans');
    assert.equal(player.last.type, 'queue');
    assert.equal(player.last.acceptedHumans, true);
  }
  f.wake();
  await f.action(players.at(-1), 'accept_humans');
  assert.equal(players[0].last.type, 'prepare_host');
  assert.equal(players[0].last.bots, 0);
  assert.equal(players[0].last.seats, humans);
  assert.equal(players[0].last.target, 4);
  await f.action(players[0], 'host_ready');
  assert.ok(players.every(p => p.last.type === 'matched' && p.last.bots === 0 && p.last.humans === humans));
});
test('different start choices require agreement; players can change their choice', async t => {
  const f = setup(t), a = await f.add(), b = await f.add();
  await f.advance(20_000);
  await f.action(a, 'accept_humans');
  await f.action(b, 'accept_bots');
  assert.equal(a.last.type, 'queue');
  assert.equal(a.last.agreed, 1);
  assert.equal(a.last.agreedHumans, 1);
  await f.action(a, 'accept_bots');
  assert.equal(a.last.type, 'prepare_host');
  assert.equal(a.last.bots, 2);
});
test('human-only votes clear on membership changes and keep searching; stale votes are ignored', async t => {
  const f = setup(t), a = await f.add(), b = await f.add();
  await f.action(a, 'accept_humans');
  assert.equal(a.last.acceptedHumans, false);
  await f.advance(20_000);
  await f.action(a, 'accept_humans');
  const revision = a.last.revision;
  const c = await f.add();
  assert.equal(a.last.agreedHumans, 0);
  await f.action(a, 'accept_humans', { revision });
  assert.equal(a.last.agreedHumans, 0);
  await f.action(a, 'accept_humans');
  await f.worker.webSocketClose(c);
  assert.equal(a.last.acceptedHumans, false);
  await f.action(a, 'accept_humans');
  await f.action(b, 'keep_searching');
  assert.equal(a.last.agreedHumans, 0);
  assert.equal(a.last.offer, false);
});
for (const seats of [2, 3, 4]) test(`a lone player can select ${seats} total seats after timeout`, async t => {
  const f = setup(t, 2), a = await f.add();
  await f.action(a, 'play_solo', { seats });
  assert.equal(a.last.type, 'queue');
  await f.advance(20_000);
  await f.action(a, 'accept_humans');
  assert.equal(a.last.type, 'queue');
  await f.action(a, 'play_solo', { seats });
  assert.equal(a.last.role, 'solo');
  assert.equal(a.last.seats, seats);
  assert.equal(a.closeCode, 1000);
});
test('solo choices enforce game limits and queue revision', async t => {
  const f = setup(t, 2, 'congklak'), a = await f.add();
  await f.advance(20_000);
  for (const seats of [0, 1, 3, 4, 5, 2.5, '2', null]) {
    await f.action(a, 'play_solo', { seats });
    assert.equal(a.last.type, 'queue');
  }
  await f.action(a, 'play_solo', { seats: 2, revision: a.last.revision - 1 });
  assert.equal(a.last.type, 'queue');
  await f.action(a, 'play_solo', { seats: 2 });
  assert.equal(a.last.role, 'solo');
});
test('solo choice is ignored when another human joins', async t => {
  const f = setup(t), a = await f.add();
  await f.advance(20_000);
  const revision = a.last.revision;
  await f.add();
  await f.action(a, 'play_solo', { seats: 4, revision });
  await f.action(a, 'play_solo', { seats: 4 });
  assert.equal(a.last.type, 'queue');
  assert.equal(a.last.humans, 2);
});

test('vote timer: more votes wins when time runs out', async t => {
  const f = setup(t, 4), a = await f.add(), b = await f.add(), c = await f.add();
  await f.advance(20_000);
  assert.equal(a.last.offer, true);
  assert.equal(a.last.voteRemaining, 15);
  await f.action(a, 'accept_bots');
  await f.action(b, 'accept_bots');
  assert.equal(a.last.type, 'queue');
  await f.advance(15_000);
  const host = [a, b, c].find(ws => ws.last.type === 'prepare_host');
  assert.ok(host);
  assert.equal(host.last.seats, 4);
  assert.equal(host.last.bots, 1);
});

test('vote timer: humans-only majority starts with just the humans', async t => {
  const f = setup(t, 4), a = await f.add(), b = await f.add(), c = await f.add();
  await f.advance(20_000);
  await f.action(a, 'accept_humans');
  await f.advance(15_000);
  const host = [a, b, c].find(ws => ws.last.type === 'prepare_host');
  assert.ok(host);
  assert.equal(host.last.seats, 3);
  assert.equal(host.last.bots, 0);
});

test('vote timer: a tie or no votes keeps searching', async t => {
  const f = setup(t, 4), a = await f.add(), b = await f.add();
  await f.advance(20_000);
  await f.action(a, 'accept_bots');
  await f.action(b, 'accept_humans');
  await f.advance(15_000);
  assert.equal(a.last.type, 'queue');
  assert.equal(a.last.offer, false);
  assert.equal(a.last.agreed, 0);
  assert.equal(a.last.voteRemaining, undefined);
});

test('vote timer restarts on membership change; lone players have none', async t => {
  const f = setup(t, 4), a = await f.add();
  await f.advance(20_000);
  assert.equal(a.last.offer, true);
  assert.equal(a.last.voteRemaining, undefined);
  const b = await f.add();
  assert.equal(b.last.voteRemaining, 15);
  await f.advance(10_000);
  await f.action(a, 'accept_bots');
  assert.equal(a.last.voteRemaining, 5);
  const c = await f.add();
  assert.equal(c.last.voteRemaining, 15);
  assert.equal(a.last.agreed, 0);
});

test('vote ends early once everyone has voted and one choice leads', async t => {
  const f = setup(t, 4), a = await f.add(), b = await f.add(), c = await f.add();
  await f.advance(20_000);
  await f.action(a, 'accept_humans');
  await f.action(b, 'accept_bots');
  assert.equal(a.last.type, 'queue');
  await f.action(c, 'accept_humans');
  const host = [a, b, c].find(ws => ws.last.type === 'prepare_host');
  assert.ok(host);
  assert.equal(host.last.seats, 3);
});

test('a full tie waits for the timer; nobody voting says why the search restarted', async t => {
  const f = setup(t, 4), a = await f.add(), b = await f.add();
  await f.advance(20_000);
  await f.action(a, 'accept_humans');
  await f.action(b, 'accept_bots');
  assert.equal(a.last.offer, true);
  await f.advance(15_000);
  assert.equal(a.last.restart, 'tie');
  await f.advance(20_000);
  assert.equal(a.last.offer, true);
  await f.advance(15_000);
  assert.equal(a.last.offer, false);
  assert.equal(a.last.restart, 'no_votes');
  assert.equal(b.last.restart, 'no_votes');
});

test('werewolf rejects humans-only below five; computers still fill to eight', async t => {
  const f = setup(t, 8, 'werewolf'), a = await f.add(), b = await f.add();
  assert.equal(a.deserializeAttachment().maxPlayers, 8);
  await f.advance(20_000);
  await f.action(a, 'accept_humans');
  assert.equal(a.deserializeAttachment().humanConsent, false);
  assert.equal(a.last.type, 'queue');
  await f.action(a, 'accept_bots');
  await f.action(b, 'accept_bots');
  assert.equal(a.last.type, 'prepare_host');
  assert.equal(a.last.humans, 2);
  assert.equal(a.last.bots, 6);
  assert.equal(a.last.seats, 8);
});

test('werewolf humans-only works at five', async t => {
  const f = setup(t, 8, 'werewolf'), players = [];
  for (let i = 0; i < 5; i++) players.push(await f.add());
  await f.advance(20_000);
  for (const player of players) await f.action(player, 'accept_humans');
  assert.equal(players[0].last.type, 'prepare_host');
  assert.equal(players[0].last.bots, 0);
  assert.equal(players[0].last.seats, 5);
});

test('seat limits per game; unknown games are refused', () => {
  const ranges = {
    congklak: [2, 2], perang_kapal: [2, 2], ular_tangga: [2, 4], ludo: [2, 4], gaple: [2, 4], balok: [2, 4],
    werewolf: [5, 8], penyusup: [3, 8], kata_berantai: [2, 8], urut_angka: [2, 6],
  };
  for (const [game, [min, max]] of Object.entries(ranges)) {
    for (let n = 0; n <= 9; n++) assert.equal(validSeats(game, n), n >= min && n <= max, `${game} ${n}`);
  }
  for (const [game, n] of [['chess', 2], ['constructor', 2], ['', 2], ['penyusup', 3.5], ['penyusup', NaN]]) {
    assert.equal(validSeats(game, n), false);
  }
});

test('penyusup rejects humans-only below three; computers fill the table', async t => {
  const f = setup(t, 5, 'penyusup'), a = await f.add(), b = await f.add();
  assert.equal(a.deserializeAttachment().maxPlayers, 8);
  await f.advance(20_000);
  await f.action(a, 'accept_humans');
  assert.equal(a.deserializeAttachment().humanConsent, false);
  await f.action(a, 'accept_bots');
  await f.action(b, 'accept_bots');
  assert.equal(a.last.type, 'prepare_host');
  assert.equal(a.last.bots, 3);
  assert.equal(a.last.seats, 5);
});

test('penyusup humans-only works at three', async t => {
  const f = setup(t, 5, 'penyusup'), players = [];
  for (let i = 0; i < 3; i++) players.push(await f.add());
  await f.advance(20_000);
  for (const player of players) await f.action(player, 'accept_humans');
  assert.equal(players[0].last.type, 'prepare_host');
  assert.equal(players[0].last.bots, 0);
  assert.equal(players[0].last.seats, 3);
});

test('a socket that floods the matchmaker is closed', async t => {
  const f = setup(t); const a = await f.add();
  for (let i = 0; i < 30; i++) await f.worker.webSocketMessage(a, JSON.stringify({ type: 'nothing' }));
  assert.equal(a.closeCode, undefined);
  await f.worker.webSocketMessage(a, JSON.stringify({ type: 'nothing' }));
  assert.equal(a.closeCode, 4029);
});
