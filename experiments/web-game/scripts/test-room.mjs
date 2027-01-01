// Plays the browser's guest against the apps' HostSession in memory. Run `npm run rules` first.
import assert from "node:assert/strict";
import { test } from "node:test";
import { rankedReport, TestHost, WebFinale, WebFinaleScene, WebBalokBoard, WebGapleTable, WebHost, WebKapalBoard, WebKrida, WebLocal, WebLudoBoard, WebPlayer, WebRoom } from "../build/compileSync/js/main/productionExecutable/kotlin/krida-web-game.mjs";

const text = (value) => new Int8Array(new TextEncoder().encode(JSON.stringify(value)));

/** A host and any number of guests, wired without a relay. */
function room(game = "congklak", seats = 2) {
  const guests = new Map();
  const host = new TestHost(game, "Ayu", seats, "ABC234", (peer, bytes) => {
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

/** Shows every waiting snapshot of [link], as the page does. */
function show({ table }) {
  while (table?.next()) {
    for (let i = 0; i < (table.stepCount ?? 0); i++) table.step(i);
    table.settle();
    if (table.counts) assert.equal(table.counts().reduce((a, b) => a + b), 98);
  }
}

const canAct = (link) => link.connected !== false && !!link.table?.canAct;

function play(host, guest, stop = () => host.finished) {
  for (let i = 0; i < 2000 && !stop(); i++) {
    show(guest);
    if (canAct(guest)) assert.ok(guest.table.timeOut(true));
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
    assert.ok(guest.table.finished);
    assert.deepEqual([...guest.table.counts()], [...host.pits]);
    host.restart();
    show(guest);
    assert.ok(guest.table.opening && !guest.table.finished);
  }
});

test("a dropped guest takes its seat back with the token", () => {
  const { host, join, drop } = room();
  const first = join(1);
  host.start();
  play(host, first, () => host.seq > 6);
  drop(1);
  assert.equal(first.table.canAct, false);
  assert.equal(host.connected, false);
  const back = join(2, "Budi", first.token);
  show(back);
  assert.ok(host.connected && back.me === 1);
  assert.deepEqual([...back.table.counts()], [...host.pits]);
  play(host, back);
});

test("a move sent into a dead socket can be played again after a rejoin", () => {
  const { host, join, drop } = room();
  const guest = join(1);
  host.start();
  play(host, guest, () => { show(guest); return canAct(guest); });
  drop(1);
  guest.hostConnected(); // The host never hears this hello, like a socket that died at once.
  assert.ok(guest.table.timeOut(true));
  assert.equal(guest.table.canAct, false);
  const seat = join(3, "Budi", guest.token);
  show(seat);
  assert.ok(canAct(seat));
});

test("full and started rooms refuse", () => {
  const { host, join } = room();
  join(1);
  assert.deepEqual(join(2).events, ["rejected:full"]);
  host.start();
  assert.deepEqual(join(3).events, ["rejected:started"]);
});

test("other games are sent to the app", () => {
  assert.deepEqual(told(welcome("halma")), ["game:halma"]);
  assert.deepEqual(told(welcome("congklak"), { type: "lobby", players, you: 1 }), ["lobby"]);
});

/** Plays a local game to its end; [each] sees the table before every move. */
function playLocal(link, each = () => {}) {
  for (let i = 0; i < 5000 && !link.table.finished; i++) {
    show(link);
    each(link.table);
    if (link.table.canAct) assert.ok(link.table.timeOut(true)); else { assert.ok(link.table.hostWait >= 0); link.table.hostAct(); }
    show(link);
  }
  assert.ok(link.table.finished);
}

test("the computer plays local games to the end", () => {
  for (const level of ["EASY", "NORMAL", "HARD"]) {
    playLocal(new WebLocal("congklak", "{}", ["Ayu"], ["Bot"], level, null, null));
    for (const cards of [9, 12, 16]) {
      const link = new WebLocal("urut_angka", JSON.stringify({ cards }), ["Ayu"], ["B1", "B2", "B3"], level, null, null);
      assert.equal(link.table.cards, cards);
      playLocal(link);
      assert.equal([...link.table.places()].filter((place) => place === 1).length, 1);
    }
  }
});

test("people and computers mix on one page, in the order of their seats", () => {
  for (const id of ["urut_angka", "kata_berantai", "balok", "gaple", "ular_tangga", "ludo"]) {
    const link = new WebLocal(id, "{}", ["A", "B"], ["Bot"], "EASY", null, null, [false, true, false]), { table } = link;
    assert.deepEqual([...link.names()], ["A", "Bot", "B"], id);
    assert.ok(link.shared && !link.isBot(0) && link.isBot(1) && link.isLocal(2) && !link.isBot(2), id);
    const seats = new Set();
    playLocal(link, () => {
      if (table.covered) { assert.ok(!link.isBot(table.turn), id); table.take(); }
      if (!table.finished && table.canAct && !table.opening) seats.add(table.turn);
    });
    assert.deepEqual([...seats].sort(), [0, 2], `${id}: both people get turns, the computer plays its own`);
  }
});

/** A browser hosting for another browser. */
function webRoom(afterStore = true, storeNext = false, ranked = false, dressed = null) {
  const guests = new Map(), said = [];
  const host = new WebHost("congklak", JSON.stringify({ afterStore, storeNext }), 2, "Ayu", true, "e9-3", dressed, "ABC234", ranked,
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

function playBoth(host, guest, stop = () => host.table.finished) {
  for (let i = 0; i < 2000; i++) {
    show(host); show(guest);
    if (stop()) return;
    const mover = canAct(host) ? host : guest;
    assert.ok(canAct(mover) && mover.table.timeOut(true));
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
      assert.deepEqual([guest.table.captureAfterStore, guest.table.storeEndsTurn], [afterStore, storeNext]);
      assert.deepEqual([...guest.table.counts()], [...host.table.counts()]);
      host.restart();
    }
    guest.emote("nice");
    host.emote("ready");
    assert.ok(said.includes("emote:1:nice") && guest.events.includes("emote:0:ready"));
    guest.emote("rude words");
    assert.equal(said.filter((e) => e.startsWith("emote:1")).length, 1);
  }
  {
    const { host, join, said } = webRoom();
    const guest = join(1);
    host.start();
    guest.point(3);
    host.point(5);
    assert.ok(said.includes("point:1:3") && guest.events.includes("point:0:5"));
    guest.point(4);
    assert.equal(said.filter((e) => e.startsWith("point:1")).length, 1);
  }
});

test("a browser host keeps its guests through its own dropped link", () => {
  const { host, join, guests } = webRoom();
  const guest = join(1);
  host.start();
  playBoth(host, guest, () => !host.table.opening);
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
  playBoth(host, guest, () => !host.table.opening);
  drop(1);
  assert.ok(host.waitingFor(1) > 0);
  host.tick();
  assert.equal(host.isBot(1), false);
  later = 16;
  host.tick();
  assert.equal(host.isBot(1), true);
  for (let i = 0; i < 6 && !host.table.finished; i++) {
    show(host);
    if (canAct(host)) host.table.timeOut(true); else host.table.hostAct();
  }
  const back = join(2, guest.token);
  assert.equal(host.isBot(1), false);
  show(host);
  playBoth(host, back);
});

test("two people share one page, and hints are legal", () => {
  const link = new WebLocal("congklak", "{}", ["A", "B"], [], "NORMAL", null, null), { table } = link;
  const seats = new Set();
  assert.ok(link.shared);
  for (let i = 0; i < 2000 && !table.finished; i++) {
    assert.ok(table.canAct);
    if (!table.opening) seats.add(table.turn);
    const hint = table.hint();
    assert.equal(hint >= 0, !table.opening);
    assert.ok(table.play(Math.max(hint, 0)));
    show(link);
  }
  assert.ok(table.finished && seats.size === 2);
});

test("kata berantai: local games end, words are judged, and people sharing a page take over in turn", () => {
  const link = new WebLocal("kata_berantai", JSON.stringify({ lang: "id" }), ["Ayu"], ["B1", "B2"], "HARD", null, null), { table } = link;
  assert.deepEqual([table.lang, table.phase, table.startLives, table.turnSeconds, table.hostWait], ["id", "intro", 3, 5, 5000]);
  assert.deepEqual([...table.cues].map((cue) => cue.cue), ["DEAL", "SAY_CATEGORY"]);
  let tried = false;
  playLocal(link, () => {
    if (table.phase !== "play") return;
    assert.equal(table.turnSeconds, 15);
    if (!table.canAct) return assert.ok(table.hostWait >= 1800 && table.hostWait <= 5500 && table.hostWait === table.hostWait);
    tried = true;
    const key = table.clockKey;
    assert.equal(table.play(" "), "need_word");
    assert.equal(table.play(table.word), table.letter === table.word[0].toLowerCase() ? "word_used" : "wrong_letter");
    assert.equal(table.play(`${table.letter}xyzxyz`), "not_listed");
    assert.equal(table.clockKey, key, "a refused word costs no time");
  });
  assert.ok(tried);

  const pass = new WebLocal("kata_berantai", "{}", ["A", "B"], [], "NORMAL", null, null);
  assert.equal(pass.table.lang, "both");
  pass.table.hostAct();
  show(pass);
  assert.ok(pass.table.covered && !pass.table.canAct && !pass.table.ticks);
  pass.table.take();
  assert.ok(!pass.table.covered && pass.table.canAct && pass.table.giveUp());
});

test("kata berantai in a room: the host judges a guest's word and ends a silent turn", () => {
  let guest;
  const refused = [];
  const host = new WebHost("kata_berantai", JSON.stringify({ lang: "en" }), 3, "Ayu", true, null, null, "ABC234", false,
    (_, bytes) => guest?.message(bytes), () => {});
  guest = new WebRoom("Budi", false, null, null, null, null, (bytes) => host.message(1, bytes), (type, detail) => type === "invalid" && refused.push(detail));
  host.joined(1);
  guest.hostConnected();
  assert.deepEqual([guest.game, JSON.parse(guest.options).lang], ["kata_berantai", "en"]);
  host.start();
  const both = [host, guest];
  for (let i = 0; i < 20 && !(host.table.phase === "play" && host.table.turn === 1); i++) {
    if (canAct(host)) host.table.giveUp(); else host.table.hostAct();
    both.forEach(show);
  }
  assert.equal(host.table.hostWait, 17000);
  assert.ok(guest.table.canAct && host.table.ticks);
  assert.equal(guest.table.play(guest.table.word), "", "sent, for the host to judge");
  assert.equal(refused.length, 1);
  assert.ok(["word_used", "wrong_letter"].includes(refused[0]) && guest.table.canAct);
  const lives = host.table.lives(1);
  host.table.hostAct();
  both.forEach(show);
  assert.deepEqual([host.table.lives(1), guest.table.lives(1), guest.table.ended, guest.table.endedSeat], [lives - 1, lives - 1, "miss", 1]);
  assert.ok([...guest.table.cues].some((cue) => cue.cue === "LIFE"));
});

test("balok: local games end, pieces only fit where the rules say, and a cleared line may play again", () => {
  let cleared = 0;
  for (const clearPlaysAgain of [false, true]) {
    for (const level of ["EASY", "NORMAL", "HARD"]) {
      const link = new WebLocal("balok", JSON.stringify({ clearPlaysAgain }), ["Ayu"], ["B1", "B2", "B3"], level, null, null), { table } = link;
      assert.deepEqual([table.seats, table.clearPlaysAgain, table.opening], [4, clearPlaysAgain, true]);
      playLocal(link, () => {
        if (table.opening) return assert.equal(table.canPlace(0, 0, 0), false);
        const lines = table.lastRows().length + table.lastCols().length;
        cleared += lines;
        if (lines && !table.finished && !table.isOut(table.lastSeat)) assert.equal(table.turn === table.lastSeat, clearPlaysAgain || table.seats - [0, 1, 2, 3].filter((s) => table.isOut(s)).length === 1);
        if (table.canAct) assert.equal(table.place(0, -1, 0), false);
      });
      assert.deepEqual([...table.places()].sort(), [1, 2, 3, 4]);
      const best = Math.max(...[0, 1, 2, 3].map((seat) => table.score(seat)));
      assert.equal(table.score([...table.places()].indexOf(1)), best);
    }
  }
  assert.ok(cleared > 0);
});

test("a room of three plays balok with the host's option, and all see the same board", () => {
  const { host, join } = room("balok", 3);
  const guests = [join(1), join(2, "Citra")];
  assert.deepEqual(JSON.parse(guests[0].options), {}, "defaults are left out");
  host.start();
  for (let i = 0; i < 2000 && !host.finished; i++) {
    guests.forEach(show);
    assert.deepEqual([...guests[0].table.board()], [...guests[1].table.board()]);
    const mover = guests.find(canAct);
    if (mover) assert.ok(mover.table.timeOut(true)); else host.step();
  }
  guests.forEach(show);
  assert.ok(host.finished && guests[0].table.finished);
  assert.deepEqual([...guests[0].table.places()], [...guests[1].table.places()]);
});

test("balok: own lines count for the mission, and bought pieces change the blocks", () => {
  const day = [...Array(60).keys()].map((n) => `2027-01-${String(n + 1).padStart(2, "0")}`)
    .find((d) => new WebPlayer("p", null, null, null).missions(d).some((goal) => goal.id === "clear_line_2"));
  const player = new WebPlayer("p", null, null, null);
  player.clearedLines(2, day);
  assert.equal(player.missions(day).find((goal) => goal.id === "clear_line_2").count, 2);
  const shapes = WebBalokBoard.getInstance();
  assert.equal(player.balokId, "balok_classic");
  assert.notDeepEqual([...shapes.tint(0, "balok_candy")], [...shapes.tint(0, "balok_classic")]);
});

test("gaple: local games end by the rules, one hand or a match, with drawing and partners", () => {
  for (const [bots, options] of [[1, { draw: true }], [2, {}], [3, { partners: true }], [3, { match: true, partners: true }], [1, { match: true, draw: true }]]) {
    const link = new WebLocal("gaple", JSON.stringify(options), ["Ayu"], ["B1", "B2", "B3"].slice(0, bots), "NORMAL", null, null), { table } = link;
    let hands = 1;
    for (let i = 0; i < 5000 && !table.finished; i++) {
      show(link);
      if (table.roundOver && !table.finished) {
        assert.ok(table.match && !table.canAct && table.ticks);
        assert.equal(table.hostWait, 15000);
        hands++;
        table.hostAct();
      } else if (table.canAct) {
        // Every tile offered goes down, on each end the page may ask for.
        const tile = table.playable()[0], ends = [...table.choices(tile)];
        assert.ok(ends.length === 0 || ends.length === 2);
        assert.ok(table.play(tile, ends[0] ?? -1));
      } else if (!table.finished) table.hostAct();
      show(link);
      for (let seat = 1; seat < table.seats; seat++) assert.equal(table.hand(seat).length, table.roundOver ? table.count(seat) : 0);
      assert.equal(new Set([...table.line(), ...table.hand(0)]).size, table.line().length + table.hand(0).length);
    }
    assert.ok(table.finished && !table.canAct);
    assert.ok(table.match ? hands > 1 && Math.max(...[...Array(table.seats).keys()].map((s) => table.score(s))) >= 250 : hands === 1);
    const places = [...table.places()];
    assert.equal(places.filter((place) => place === 1).length, options.partners ? 2 : 1);
    if (options.partners) assert.deepEqual(places.slice(0, 2), places.slice(2));
  }
});

test("gaple on one screen keeps every hand face down until the next person takes over", () => {
  const link = new WebLocal("gaple", "{}", ["P1", "P2", "P3"], [], "EASY", null, null), { table } = link;
  let covers = 0;
  for (let i = 0; i < 200 && !table.finished; i++) {
    if (table.covered) {
      covers++;
      assert.ok(!table.canAct && [0, 1, 2].every((seat) => table.hand(seat).length === 0));
      table.take();
    }
    assert.equal(table.viewer, table.turn);
    assert.equal(table.hand(table.turn).length, table.count(table.turn));
    assert.ok(table.timeOut(false));
    show(link);
  }
  assert.ok(table.finished && covers > 0);
});

test("a gaple match in a room: guests never get another hand, and all see the same scores", () => {
  const guests = new Map(), seen = [];
  const host = new WebHost("gaple", JSON.stringify({ match: true, partners: false, draw: true }), 3, "Ayu", true, null, null, "ABC234", true,
    (peer, bytes) => {
      seen.push([peer, JSON.parse(new TextDecoder().decode(bytes))]);
      for (const [id, guest] of guests) if (peer === 0 || peer === id) guest.message(bytes);
    }, () => {});
  for (const id of [1, 2]) {
    const guest = new WebRoom(`G${id}`, false, null, null, null, null, (bytes) => host.message(id, bytes), () => {});
    guests.set(id, guest);
    host.joined(id);
    guest.hostConnected();
  }
  assert.deepEqual(JSON.parse(guests.get(1).options), { draw: true, match: true });
  host.start();
  const all = [host, ...guests.values()];
  for (let i = 0; i < 5000 && !host.table.finished; i++) {
    all.forEach(show);
    if (host.table.roundOver) { if (!host.table.finished) host.table.hostAct(); continue; }
    assert.ok(all.find(canAct).table.timeOut(true));
  }
  all.forEach(show);
  const scores = ({ table }) => [0, 1, 2].map((seat) => table.score(seat));
  for (const guest of guests.values()) {
    assert.ok(guest.table.finished);
    assert.deepEqual(scores(guest), scores(host));
    assert.deepEqual([...guest.table.places()], [...host.table.places()]);
  }
  const states = seen.filter(([, message]) => message.state?.hands);
  assert.ok(states.length > 20);
  for (const [peer, { state }] of states) {
    assert.ok(!state.aside?.length);
    if (!state.roundOver) state.hands.forEach((hand, seat) => { if (seat !== peer) assert.equal(hand.length, 0); });
  }
});

/** Places a whole fleet for the viewer of [table] in rows, one ship after the other without waiting. */
function placeFleet(table) {
  for (let kind = 0; kind < 5; kind++) assert.ok(table.put(kind, kind * 10, true));
  assert.equal(table.put(0, 6, true), false, "hangs over the edge");
  assert.equal(table.put(1, 1, true), false, "lies on another ship");
  assert.equal(table.fleet(table.viewer).length, 5);
}

test("perang kapal: local games end, a hit plays on only with the option, and the computer places meanwhile", () => {
  for (const hitPlaysAgain of [false, true]) for (const level of ["EASY", "NORMAL", "HARD"]) {
    const link = new WebLocal("perang_kapal", JSON.stringify({ hitPlaysAgain }), ["Ayu"], ["B1"], level, null, null), { table } = link;
    for (let i = 0; i < 100 && table.opening; i++) { if (table.canAct) table.roll(); else table.hostAct(); show(link); }
    assert.ok(table.placing && table.turn === 0 && table.turnSeconds === 60);
    const clock = table.clockKey;
    while (!table.isReady(1)) { assert.equal(table.hostWait, 1200); table.hostAct(); show(link); }
    assert.deepEqual([table.clockKey, table.hostWait, table.fleet(1).length], [clock, -1, 0]);
    placeFleet(table);
    assert.ok(!table.canReady);
    for (let i = 0; i < 10; i++) { show(link); table.flush(); }
    assert.ok(table.rotate(41) && !table.fleet(0).find((ship) => ship.kind === 4).across);
    show(link);
    assert.ok(table.canReady && table.ready());
    show(link);
    assert.ok(!table.placing && !table.canPlace && table.turnSeconds === 15);
    for (let i = 0; i < 400 && !table.finished; i++) {
      const seat = table.turn;
      if (table.canAct) {
        const cell = [...Array(100).keys()].find((c) => table.canFire(c));
        assert.ok(table.fire(cell));
        show(link);
        assert.ok(!table.canFire(cell));
      } else { table.hostAct(); show(link); }
      assert.deepEqual([table.lastSeat, table.finished || (table.turn === seat) === (hitPlaysAgain && table.lastHit)], [seat, true]);
      assert.equal(table.fleet(1).length, table.lost(1).length);
    }
    const places = [...table.places()], winner = places.indexOf(1);
    assert.ok(table.finished && table.shipsLeft(winner) > 0 && table.shipsLeft(1 - winner) === 0);
    assert.deepEqual([...places].sort(), [1, 2]);
  }
});

test("perang kapal on one screen shows a fleet only to whoever took the page", () => {
  const link = new WebLocal("perang_kapal", "{}", ["P1", "P2"], [], "EASY", null, null), { table } = link;
  let covers = 0;
  for (let i = 0; i < 500 && !table.finished; i++) {
    if (table.covered) {
      covers++;
      assert.ok(!table.canAct && !table.canPlace);
      table.take();
    }
    if (!table.opening) {
      assert.equal(table.viewer, table.turn);
      assert.equal(table.fleet(1 - table.viewer).length, table.placing ? 0 : table.lost(1 - table.viewer).length);
    }
    assert.ok(table.timeOut(false));
    show(link);
  }
  assert.ok(table.finished && covers > 10);
});

test("a room of perang kapal: both place at once, and the guest never gets the host's ships", () => {
  const seen = [];
  let guest = null;
  const host = new WebHost("perang_kapal", JSON.stringify({ hitPlaysAgain: true }), 2, "Ayu", true, null, null, "ABC234", true,
    (peer, bytes) => {
      seen.push(JSON.parse(new TextDecoder().decode(bytes)));
      guest?.message(bytes);
      host.table?.flush(); // The page may look at its table while the session is still sending.
    }, () => {});
  // The guest's messages take a while, as over the internet.
  const mail = [], post = () => { while (mail.length) host.message(1, mail.shift()); };
  guest = new WebRoom("Budi", false, null, null, null, null, (bytes) => mail.push(bytes), () => {});
  host.joined(1);
  guest.hostConnected();
  post();
  assert.deepEqual(JSON.parse(guest.options), { hitPlaysAgain: true });
  host.start();
  const both = [host, guest], step = () => { post(); both.forEach(show); };
  for (let i = 0; i < 100 && host.table.opening; i++) { step(); both.find(canAct)?.table.roll(); }
  step();
  assert.ok(both.every((link) => canAct(link) && link.table.placing && link.table.canPlace));
  placeFleet(guest.table);
  placeFleet(host.table);
  for (let i = 0; i < 12; i++) { step(); both.forEach(({ table }) => table.flush()); }
  assert.ok(guest.table.ready() && host.table.canReady);
  step();
  assert.ok(!guest.table.canPlace && !canAct(guest) && host.table.ready());
  for (let i = 0; i < 400 && !host.table.finished; i++) { step(); both.find(canAct)?.table.timeOut(true); }
  step();
  assert.ok(guest.table.finished);
  assert.deepEqual([...guest.table.places()], [...host.table.places()]);
  const cells = JSON.stringify([...host.table.fleet(0)].map((ship) => [...ship.cells]));
  let states = 0;
  for (const message of seen) {
    const { state, move } = message;
    if (!state?.fleets) continue;
    states++;
    const lost = (state.shots?.[1] ?? []).filter((shot) => shot.sunk !== undefined && shot.sunk !== null).length;
    assert.equal(state.fleets[0].length, state.placing ? 0 : lost, cells);
    if (state.placing && state.lastSeat === 0) assert.ok(state.lastCell === undefined || state.lastCell === null);
    assert.ok(!move?.fleet && !(message.lastMove?.fleet));
  }
  assert.ok(states > 20);
});

test("perang kapal: the board finds every cell again, and a bought fleet looks different", () => {
  const board = WebKapalBoard.getInstance();
  for (let cell = 0; cell < 100; cell++) {
    const [x, , z] = board.center(cell);
    assert.deepEqual([board.cellAt(x, z, false), board.cellAt(x + board.radarX, z, true)], [cell, cell]);
  }
  assert.equal(new WebPlayer("p", null, null, null).kapalId, "kapal_ship_classic");
  assert.notEqual(board.shipColor(0, "kapal_ship_pinisi"), board.shipColor(0, "kapal_ship_classic"));
});

const near = (a, b) => assert.ok(a.every((v, i) => Math.abs(v - b[i]) < 1e-4), `${a} is not ${b}`);

test("ular tangga: local games end, and what is animated ends where the pawn stands", () => {
  for (const options of [{}, { bounceBack: true, sixToEnter: true }, { firstFinishEnds: true, sixRollsAgain: false }]) {
    const { table } = new WebLocal("ular_tangga", JSON.stringify(options), ["Ayu"], ["Kom 1", "Kom 2", "Kom 3"], "NORMAL", null, null);
    let jumps = 0;
    for (let i = 0; i < 5000 && !table.finished; i++) {
      if (table.canAct) assert.ok(table.roll()); else table.hostAct();
      while (table.next()) {
        const { face } = table, steps = [...table.steps()], jump = [...table.jump()], seat = table.turn;
        table.settle();
        if (!face) continue;
        if (jump.length) jumps++;
        else if (steps.length) assert.equal(table.square(seat), steps.at(-1));
        const [x, , z] = jump.at(-1) ?? [], [sx, , sz] = table.spot(seat, false, false);
        if (jump.length) assert.ok(Math.hypot(x - sx, z - sz) < 1);
      }
    }
    assert.ok(table.finished && jumps);
    assert.deepEqual([...table.places()].sort(), [1, 2, 3, 4]);
    if (options.firstFinishEnds) assert.equal(table.square(table.places().indexOf(1)), 100);
  }
});

test("ludo: local games end, only legal pawns move, and paths and captures lead to the board after", () => {
  for (const options of [{}, { sixToEnter: false, firstFinishEnds: true, blocksStopPassing: false }]) {
    const { table } = new WebLocal("ludo", JSON.stringify(options), ["Ayu", "Budi"], ["Kom 1", "Kom 2"], "HARD", null, null);
    let captured = 0, picked = 0;
    for (let i = 0; i < 20000 && !table.finished; i++) {
      const legal = [...table.legal()];
      if (legal.length) {
        const bad = [0, 1, 2, 3].find((pawn) => !legal.includes(pawn));
        if (bad !== undefined) assert.ok(!table.move(bad));
        assert.ok(!table.roll());
        assert.ok(table.move(legal[i % legal.length]));
        picked++;
      } else if (table.canAct) assert.ok(table.timeOut(false)); else table.hostAct();
      while (table.next()) {
        const { pawn, turn } = table, path = [...table.path()], captures = [...table.captures()];
        table.settle();
        if (pawn >= 0) near(path.at(-1), table.spot(turn, pawn, false));
        for (const [seat, other] of captures) { captured++; near(table.spot(seat, other, false), WebLudoBoard.getInstance().yard(table.color(seat), other)); }
      }
    }
    assert.ok(table.finished && captured && picked);
    assert.deepEqual([...table.places()].sort(), [1, 2, 3, 4]);
  }
});

for (const id of ["ular_tangga", "ludo"]) test(`a room of three plays ${id}: colors are picked, and all see the same end`, () => {
  const { host, join } = room(id, 3), guests = [join(1), join(2, "Citra")];
  assert.deepEqual([0, 1, 2].map((seat) => guests[0].colorOf(seat)), [0, 1, 2]);
  guests[0].pickColor(3);
  guests[1].pickColor(3); // Taken.
  assert.deepEqual([0, 1, 2].map((seat) => guests[1].colorOf(seat)), [0, 3, 2]);
  host.start();
  for (let i = 0; i < 20000 && !host.finished; i++) {
    guests.forEach(show);
    const next = guests.find(canAct);
    if (next) assert.ok(next.table.timeOut(true)); else host.step();
  }
  guests.forEach(show);
  assert.ok(host.finished);
  assert.deepEqual([...guests[0].table.places()], [...guests[1].table.places()]);
  assert.equal(guests[0].table.color(1), 3);
});

test("a six counts for its mission, and a bought pawn look reaches the board", () => {
  const player = new WebPlayer("me", null, null, null);
  player.rolledSix("2026-12-30");
  assert.match(player.progressText(), /roll_six|sixes|Six/i);
  const shapes = WebLudoBoard.getInstance();
  assert.notDeepEqual(shapes.pawn(0, "ludo_pawn_clay").colors, shapes.pawn(0, "ludo_pawn_classic").colors);
});

test("a room of four plays urut angka without telling guests the hidden numbers", () => {
  const guests = new Map(), said = [];
  const host = new WebHost("urut_angka", JSON.stringify({ cards: 9 }), 4, "Ayu", true, null, null, "ABC234", true,
    (peer, bytes) => { for (const [id, guest] of guests) if (peer === 0 || peer === id) guest.message(bytes); }, (type) => said.push(type));
  const join = (id, token = null) => {
    const guest = new WebRoom(`G${id}`, false, token, null, null, null, (bytes) => { if (guests.has(id)) host.message(id, bytes); }, () => {});
    guests.set(id, guest);
    host.joined(id);
    guest.hostConnected();
    return guest;
  };
  const first = join(1);
  assert.deepEqual([first.game, first.capacity, JSON.parse(first.options).cards, first.table], ["urut_angka", 4, 9, null]);
  join(2);
  assert.ok(host.ranked);
  assert.ok(host.addBot("Bot", "HARD") && !host.addBot("Bot", "HARD"), "four seats");
  assert.equal(host.ranked, false);
  host.start();
  const links = [host, first, guests.get(2)];
  assert.deepEqual(links.map((link) => link.me), [0, 1, 2]);
  const until = (stop) => {
    for (let i = 0; i < 5000; i++) {
      links.forEach(show);
      if (stop()) return;
      const mover = links.find(canAct);
      if (mover) assert.ok(mover.table.timeOut(true)); else host.table.hostAct();
    }
    assert.fail("never ended");
  };
  until(() => host.table.phase === "play" && host.table.turn === 1 && first.table.found === 0);
  assert.ok([...first.table.faces()].every((n) => n === 0));
  assert.equal(first.table.turnSeconds, 10);
  assert.equal(host.table.hostWait, 12000, "a silent guest's turn ends");
  host.table.hostAct();
  show(host); show(first);
  assert.ok(first.table.late && [...first.table.cues].includes("TIME_UP"));
  assert.equal(first.table.canAct, false);
  assert.equal(host.table.hostWait, 1500);
  // One guest leaves: the others see whom they wait for.
  const token = first.token;
  guests.delete(1); host.gone(1); first.hostLost();
  assert.ok(host.waitingFor(1) > 0 && guests.get(2).waitingFor(1) > 0);
  links[1] = join(7, token);
  assert.equal(guests.get(2).waitingFor(1), -1);
  until(() => host.table.finished);
  links.forEach(show);
  for (const link of links) assert.deepEqual([...link.table.places()], [...host.table.places()]);
  const body = JSON.parse(rankedReport("urut_angka", "ABC234", 1, host.table.places()));
  assert.ok(body.humans === 4 && body.places.length === 4);
  host.restart();
  links.forEach(show);
  assert.ok(links.every((link) => link.table.opening));
});

test("a page counts the games it starts or restarts, not the ones it joins", () => {
  const started = [];
  WebKrida.getInstance().onGameStarted((game) => started.push(game));
  const { host, join } = webRoom(), guest = join(1);
  host.start();
  show(host); show(guest);
  assert.deepEqual(started, ["congklak"]);
  playBoth(host, guest);
  host.restart();
  assert.equal(started.length, 2);
  WebKrida.getInstance().onGameStarted(() => {});
});

test("the finale builds a trophy for two and a podium for three", () => {
  const scene = WebFinaleScene.getInstance();
  for (const [places, podium] of [[2, false], [3, true]]) {
    const finale = new WebFinale(places);
    assert.equal(finale.podium, podium);
    finale.seek(scene.duration);
    assert.equal(finale.matrices.length, finale.slots * 16);
    assert.ok(finale.matrices.some((n) => n) && finale.paints.every((paint) => paint < scene.paints.length + 4));
    assert.ok(finale.label(0).length === 3 && !!finale.label(2) === podium);
  }
});

test("new room codes and their share links parse", () => {
  const rules = WebKrida.getInstance(), code = rules.newRoom();
  const bots = rules.botNames(40, ["Ayu", "Budi"]);
  assert.equal(new Set([...bots, "Ayu", "Budi"]).size, 42, "every computer has a name of its own");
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
  const body = JSON.parse(rankedReport("congklak", "ABC234", 1, [2, 1]));
  assert.deepEqual(body.places, [2, 1]);
  assert.equal(body.digest, JSON.parse(rankedReport("congklak", "ABC234", 0, [2, 1])).digest);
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
  const won = player.finish("congklak", true, true, "2026-12-30", "u1");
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

const any = (list) => list[Math.floor(Math.random() * list.length)];
const seatsOf = (table) => [...Array(table.seats).keys()];

test("penyusup: local games end, and the page never knows more than its player", () => {
  for (const bots of [2, 4, 7]) {
    const link = new WebLocal("penyusup", "{}", ["Ayu"], [...Array(bots).keys()].map((i) => `B${i}`), "NORMAL", null, null);
    const phases = new Set();
    playLocal(link, (table) => {
      phases.add(table.phase);
      if (table.decided || table.finished) return;
      assert.ok(table.word >= 0 ? table.impostor < 0 : table.impostor === 0, "the word, or that I am the impostor");
    });
    const { table } = link, leaders = [...table.leaders()];
    assert.deepEqual([...table.places()], seatsOf(table).map((seat) => (leaders.includes(seat) ? 1 : 2)));
    for (const phase of ["look", "clue", "vote", "result"]) assert.ok(phases.has(phase), phase);
  }
});

test("penyusup on one screen: everyone looks alone, then the group talks", () => {
  const link = new WebLocal("penyusup", "{}", ["A", "B", "C"], [], "NORMAL", null, null), { table } = link;
  assert.ok(table.spoken);
  assert.equal(table.turnSeconds, 0);
  for (let round = 0; round < 3; round++) {
    const words = seatsOf(table).map((seat) => table.peek(seat));
    assert.equal(words.filter((word) => word < 0).length, 1, "one impostor");
    assert.deepEqual([table.word, table.impostor], [-1, -1], "the shared board tells nothing");
    for (const seat of seatsOf(table)) { assert.equal(table.turn, seat); assert.ok(table.done()); show(link); }
    assert.equal(table.phase, "talk");
    assert.ok(table.accuse(words.indexOf(-1)));
    show(link);
    assert.equal(table.phase, "guess");
    assert.ok(table.guessWord(Math.max(...words)));
    show(link);
    if (!table.finished) { assert.equal(table.phase, "result"); assert.ok(table.advance()); show(link); }
  }
  assert.ok(table.finished);
});

test("werewolf: local games end, and roles stay secret", () => {
  for (const bots of [4, 7]) for (let i = 0; i < 5; i++) {
    const link = new WebLocal("werewolf", "{}", ["Ayu"], [...Array(bots).keys()].map((n) => `B${n}`), "HARD", null, null);
    playLocal(link, (table) => {
      if (table.finished) return;
      const mine = table.role(0);
      assert.ok(mine);
      for (const seat of seatsOf(table).slice(1)) {
        const role = table.role(seat);
        if (role && table.alive(seat)) assert.ok((mine === "werewolf" && role === "werewolf") || (mine === "seer" && seat === table.peeked), `${mine} sees ${role}`);
      }
      if (table.night && !table.canAct) assert.deepEqual([...table.targets()], []);
      for (let beat = table.beat(), n = 0; beat; beat = table.beat()) assert.ok(++n < 4);
    });
    const { table } = link, won = [...table.places()];
    seatsOf(table).forEach((seat) => assert.equal(won[seat] === 1, (table.role(seat) !== "werewolf") === table.townWon));
  }
});

test("werewolf on one screen: the night goes round, and the board tells no role", () => {
  const link = new WebLocal("werewolf", "{}", ["A", "B", "C", "D", "E"], [], "NORMAL", null, null), { table } = link;
  for (let i = 0; i < 400 && !table.finished; i++) {
    show(link);
    if (table.finished) break;
    for (const seat of seatsOf(table)) if (table.alive(seat)) assert.equal(table.role(seat), "");
    const card = table.card();
    if (table.night) {
      assert.ok(card, "someone has the page");
      assert.ok(card.role && table.alive(card.seat));
      table.finishNight(any(card.targets), false);
    } else {
      assert.equal(card, null);
      assert.ok(table.discussing ? table.openVote() : table.pick(any(table.targets())));
    }
  }
  show(link);
  assert.ok(table.finished);
});

for (const [game, seats] of [["penyusup", 3], ["werewolf", 5]]) test(`${game} in a room: a browser host, its guests and their ready-made lines`, () => {
  const guests = [], said = [];
  const host = new WebHost(game, "{}", seats, "Ayu", true, null, null, "ABC234", true, (peer, bytes) => {
    guests.forEach((guest, i) => { if (peer === 0 || peer === i + 1) guest.message(bytes); });
  }, () => {});
  for (let id = 1; id < seats; id++) {
    const guest = new WebRoom(`G${id}`, true, null, null, null, null, (bytes) => host.message(id, bytes), () => {});
    guests.push(guest);
    host.joined(id);
    guest.hostConnected();
  }
  host.start();
  const links = [host, ...guests];
  links.forEach((link, i) => { link.onClaim = (seat, id, target) => said.push([i, seat, id, target]); });
  let asked = false;
  for (let i = 0; i < 4000 && !links.every(({ table }) => table.finished); i++) {
    links.forEach(show);
    for (const { table, me } of links) {
      if (table.finished) continue;
      assert.equal(table.viewer, me);
      if (game === "penyusup" && !table.decided) assert.ok(table.word >= 0 ? table.impostor < 0 : table.impostor === me);
    }
    const speaker = guests.find(({ table, me }) => ["vote", "discuss"].includes(table.phase) && (game === "penyusup" || table.alive(me)));
    if (!asked && speaker) {
      const { me, table } = speaker, target = seatsOf(table).find((seat) => seat !== me && (game === "penyusup" || table.alive(seat)));
      const id = [...table.claimIds()].find((claim) => table.needsTarget(claim));
      asked = true;
      speaker.claim(id, target);
      assert.deepEqual(said.filter(([to]) => to !== me).sort(), links.map((_, to) => [to, me, id, target]).filter(([to]) => to !== me));
    }
    const next = links.find(({ table }) => table.canAct);
    if (next) assert.ok(next.table.timeOut(true)); else host.table.hostAct();
  }
  links.forEach(show);
  assert.ok(asked || game === "werewolf");
  const places = links.map(({ table }) => [...table.places()].join());
  assert.equal(new Set(places).size, 1, `everyone reports the same ranks: ${places}`);
});
