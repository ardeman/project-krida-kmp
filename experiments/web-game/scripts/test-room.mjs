// Plays the browser's guest against the apps' HostSession in memory. Run `npm run rules` first.
import assert from "node:assert/strict";
import { test } from "node:test";
import { rankedReport, TestHost, WebBoard, WebHost, WebLocal, WebPlayer, WebRoom } from "../build/compileSync/js/main/productionExecutable/kotlin/krida-web-game.mjs";

const text = (value) => new Int8Array(new TextEncoder().encode(JSON.stringify(value)));

/** A host and any number of guests, wired without a relay. */
function room() {
  const guests = new Map();
  const host = new TestHost("Ayu", "ABC234", (peer, bytes) => {
    for (const [id, guest] of guests) if (peer === 0 || peer === id) guest.message(bytes);
  });
  const join = (id, name = "Budi", token = null) => {
    const events = [];
    const guest = new WebRoom(name, false, token, null, null, null, (bytes) => { if (guests.has(id)) host.message(id, bytes); },
      (type, detail) => events.push(detail ? `${type}:${detail}` : type));
    guest.events = events;
    guests.set(id, guest);
    host.joined(id);
    guest.hostConnected();
    return guest;
  };
  const drop = (id) => { const guest = guests.get(id); guests.delete(id); host.gone(id); guest.hostLost(); };
  return { host, join, drop };
}

/** Shows every waiting snapshot, as the page does. */
function show(table) {
  for (let move; (move = table.next());) {
    for (let i = 0; i < move.steps; i++) table.step(i);
    table.settle();
    assert.equal(table.counts().reduce((a, b) => a + b), 98);
  }
}

function play(host, guest, stop = () => host.finished) {
  for (let i = 0; i < 2000 && !stop(); i++) {
    show(guest);
    if (guest.canAct) assert.ok(guest.play(guest.opening ? 0 : guest.timeoutHole()));
    else host.step();
  }
  show(guest);
  assert.ok(stop());
}

/** A guest whose host says [messages]. */
function told(...messages) {
  const events = [];
  const guest = new WebRoom("Budi", false, null, null, null, null, () => {}, (type, detail) => events.push(detail ? `${type}:${detail}` : type));
  guest.hostConnected();
  for (const message of messages) guest.message(text(message));
  return events;
}
const welcome = (game) => ({ type: "welcome", seat: 1, roomCode: "ABC234", game, rejoinToken: "t" });
const players = [{ seat: 0, name: "Ayu", platform: "ios" }, { seat: 1, name: "Budi", platform: "android" }];

test("20 whole games end the same on both sides", () => {
  const { host, join } = room();
  const guest = join(1);
  assert.deepEqual(guest.events, ["lobby"]);
  assert.equal(guest.me, 1);
  assert.deepEqual(guest.names(), ["Ayu", "Budi"]);
  host.start();
  for (let i = 0; i < 20; i++) {
    play(host, guest);
    assert.ok(guest.finished);
    assert.deepEqual([...guest.counts()], [...host.pits]);
    host.restart();
    show(guest);
    assert.ok(guest.opening && !guest.finished);
  }
});

test("a dropped guest takes its seat back with the token", () => {
  const { host, join, drop } = room();
  const first = join(1);
  host.start();
  play(host, first, () => host.seq > 6);
  drop(1);
  assert.equal(first.canAct, false);
  assert.equal(host.connected, false);
  const back = join(2, "Budi", first.token);
  show(back);
  assert.ok(host.connected && back.me === 1);
  assert.deepEqual([...back.counts()], [...host.pits]);
  play(host, back);
});

test("a move sent into a dead socket can be played again after a rejoin", () => {
  const { host, join, drop } = room();
  const guest = join(1);
  host.start();
  play(host, guest, () => { show(guest); return guest.canAct; });
  drop(1);
  guest.hostConnected(); // The host never hears this hello, like a socket that died at once.
  assert.ok(guest.play(guest.opening ? 0 : guest.timeoutHole()));
  assert.equal(guest.canAct, false);
  const seat = join(3, "Budi", guest.token);
  show(seat);
  assert.ok(seat.canAct);
});

test("full and started rooms refuse", () => {
  const { host, join } = room();
  join(1);
  assert.deepEqual(join(2).events, ["rejected:full"]);
  host.start();
  assert.deepEqual(join(3).events, ["rejected:started"]);
});

test("other games are sent to the app", () => {
  assert.deepEqual(told(welcome("ludo")), ["game:ludo"]);
  assert.deepEqual(told(welcome("congklak"), { type: "lobby", players, you: 1 }), ["lobby"]);
});

test("the computer plays local games to the end", () => {
  for (const level of ["EASY", "NORMAL", "HARD"]) {
    const table = WebLocal.create(level, true, false);
    for (let i = 0; i < 2000 && !table.finished; i++) {
      if (table.canAct) table.play(table.opening ? 0 : table.timeoutHole()); else table.botPlay();
      show(table);
    }
    assert.ok(table.finished);
  }
});

/** A browser hosting for another browser. */
function webRoom(afterStore = true, storeNext = false, ranked = false, dressed = null) {
  const guests = new Map(), said = [];
  const host = new WebHost("Ayu", true, "e9-3", "ABC234", afterStore, storeNext, ranked, dressed,
    (peer, bytes) => { for (const [id, guest] of guests) if (peer === 0 || peer === id) guest.message(bytes); },
    (type, detail) => said.push(detail ? `${type}:${detail}` : type));
  const join = (id, token = null) => {
    const events = [];
    const guest = new WebRoom("Budi", false, token, "a5-1", dressed, "inv1", (bytes) => { if (guests.has(id)) host.message(id, bytes); },
      (type, detail) => events.push(detail ? `${type}:${detail}` : type));
    guest.events = events;
    guests.set(id, guest);
    host.joined(id);
    guest.hostConnected();
    return guest;
  };
  const drop = (id) => { const guest = guests.get(id); guests.delete(id); host.gone(id); guest.hostLost(); };
  return { host, join, drop, said, guests };
}

function playBoth(host, guest, stop = () => host.finished) {
  for (let i = 0; i < 2000; i++) {
    show(host); show(guest);
    if (stop()) return;
    const mover = host.canAct ? host : guest;
    assert.ok(mover.canAct && mover.play(mover.opening ? 0 : mover.timeoutHole()));
  }
  assert.fail("never ended");
}

test("a browser hosts: rules, avatars, reactions and rematches reach the guest", () => {
  for (const [afterStore, storeNext] of [[true, false], [false, true]]) {
    const { host, join, said } = webRoom(afterStore, storeNext);
    assert.equal(host.canStart, false);
    const guest = join(1);
    assert.ok(host.canStart);
    assert.deepEqual([guest.avatarOf(0), host.avatarOf(1)], ["e9-3", "a5-1"]);
    host.start();
    for (let i = 0; i < 10; i++) {
      playBoth(host, guest);
      assert.deepEqual([guest.captureAfterStore, guest.storeEndsTurn], [afterStore, storeNext]);
      assert.deepEqual([...guest.counts()], [...host.counts()]);
      host.restart();
    }
    guest.emote("nice");
    host.emote("ready");
    assert.ok(said.includes("emote:1:nice") && guest.events.includes("emote:0:ready"));
    guest.emote("rude words");
    assert.equal(said.filter((e) => e.startsWith("emote:1")).length, 1);
  }
});

test("a browser host keeps its guests through its own dropped link", () => {
  const { host, join, guests } = webRoom();
  const guest = join(1);
  host.start();
  playBoth(host, guest, () => !host.opening);
  host.linkLost();
  guest.hostLost();
  guests.clear();
  assert.equal(host.waitingFor(1), -1, "no countdown while the host itself is away");
  const back = join(2, guest.token);
  host.linkSettled();
  assert.equal(host.waitingFor(1), -1);
  playBoth(host, back);
});

test("the computer takes over from a guest that stays away, who can come back", (t) => {
  let later = 0; // Kotlin's monotonic clock in Node.
  const hrtime = process.hrtime;
  t.mock.method(process, "hrtime", (since) => {
    const [s, ns] = hrtime();
    if (!since) return [s + later, ns];
    const d = (s + later - since[0]) * 1e9 + ns - since[1];
    return [Math.floor(d / 1e9), d % 1e9];
  });
  const { host, join, drop } = webRoom();
  const guest = join(1);
  host.start();
  playBoth(host, guest, () => !host.opening);
  drop(1);
  assert.ok(host.waitingFor(1) > 0);
  host.tick();
  assert.equal(host.isBot(1), false);
  later = 16;
  host.tick();
  assert.equal(host.isBot(1), true);
  for (let i = 0; i < 6 && !host.finished; i++) {
    show(host);
    if (host.canAct) host.play(host.timeoutHole()); else host.botPlay();
  }
  const back = join(2, guest.token);
  assert.equal(host.isBot(1), false);
  show(host);
  playBoth(host, back);
});

test("two people share one page, and hints are legal", () => {
  const table = WebLocal.create(null, true, false);
  const seats = new Set();
  for (let i = 0; i < 2000 && !table.finished; i++) {
    assert.ok(table.canAct);
    if (!table.opening) seats.add(table.turn);
    const hint = table.hint();
    assert.equal(hint >= 0, !table.opening);
    assert.ok(table.play(Math.max(hint, 0)));
    show(table);
  }
  assert.ok(table.finished && seats.size === 2);
});

test("new room codes and their share links parse", () => {
  const rules = WebBoard.getInstance(), code = rules.newRoom();
  assert.equal(rules.parseRoom(rules.shareUrl(code)), code);
  const { size, dark } = rules.qr(rules.shareUrl(code));
  assert.equal(dark.length, size * size);
  assert.ok(rules.wireAvatar(null, "someone", null) && rules.face("e9-3").picture.endsWith(".webp"));
});

/** Owns and wears a gold frame and jade seeds. */
const looks = JSON.stringify({ owned: ["frame_gold", "congklak_seeds_jade"], equipped: { frame: "frame_gold", congklakSeeds: "congklak_seeds_jade" } });

test("a room carries frames, the invite and its rating", () => {
  const { host, join } = webRoom(true, false, true, new WebPlayer("a", null, looks, null).loadout());
  const guest = join(1);
  assert.equal(guest.frameOf(0), "rgb(242 198 71)");
  assert.equal(host.frameOf(1), guest.frameOf(0));
  assert.deepEqual([...host.joinedInvites()], ["inv1"]);
  assert.ok(host.ranked && guest.ranked);
  const body = JSON.parse(rankedReport("ABC234", 1, true, false));
  assert.deepEqual(body.places, [2, 1]);
  assert.equal(body.digest, JSON.parse(rankedReport("ABC234", 0, false, false)).digest);
  const casual = webRoom(true, false);
  assert.equal(casual.join(1).ranked, false);
});

const progress = (more) => JSON.stringify({ totalXp: 200, stars: 90, streak: 5, streakDayKey: "2026-12-29", dayKey: "2026-12-29", ...more });

test("a new browser goes on with the phone's streak and looks", () => {
  const player = new WebPlayer("a", null, null, null);
  assert.ok(player.takeProgress(progress()) && player.takeCosmetics(looks, false));
  assert.deepEqual([player.stars, player.seedsId, player.level], [90, "congklak_seeds_jade", 2]);
  player.openDay("2026-12-30");
  assert.deepEqual([player.streak, player.stars], [6, 92]);
  assert.deepEqual([player.nextPath(), player.nextBody()], ["/v1/progress/grant", '{"key":"streak:2026-12-30","xp":0,"stars":2}']);
  player.openDay("2026-12-30");
  assert.ok(player.answered(player.nextBody(), 200, progress({ stars: 92, streak: 6, streakDayKey: "2026-12-30", dayKey: "2026-12-30" })));
  assert.equal(player.nextPath(), null, "opening the same day twice pays once");
  assert.equal(JSON.parse(player.syncBody()).stars, 0);
});

test("rewards and purchases wait for the relay and survive a reload", () => {
  let player = new WebPlayer("a", progress(), null, null);
  const won = player.finish(true, true, "2026-12-30", "u1");
  assert.deepEqual([won.xp, won.stars], [25, 25], "a win and the first-win achievement");
  assert.ok(player.buy("frame_gold") && !player.buy("frame_gold") && !player.buy("frame_plus"));
  assert.deepEqual([player.stars, player.frame], [55, "rgb(242 198 71)"]);
  player = new WebPlayer("a", player.progressText(), player.cosmeticsText(), player.outboxText());
  const grant = player.nextBody();
  assert.equal(player.answered(grant, 0, ""), false, "offline: kept");
  assert.equal(player.nextBody(), grant);
  assert.ok(player.answered(grant, 200, progress({ stars: 115 })));
  assert.equal(player.stars, 55, "the purchase is still on its way");
  assert.equal(player.nextPath(), "/v1/cosmetics/buy");
  player.takeCosmetics(JSON.stringify({ owned: [], equipped: {} }), true);
  assert.notEqual(player.frame, "");
  assert.ok(player.answered(player.nextBody(), 400, "{}"));
  assert.equal(player.frame, "", "a refused purchase takes the item back");
  player.takeProgress(progress({ stars: 115 }));
  assert.equal(player.stars, 115);
  assert.equal(new WebPlayer("b", null, null, player.outboxText()).nextPath(), null);
});
