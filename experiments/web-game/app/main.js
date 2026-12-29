import { rankedReport, WebBoard, WebHost, WebLocal, WebRoom } from "@rules";
import { Board } from "./board.js";
import { FULL, HOST_GONE, NO_ROOM, OFFLINE, RelaySocket, Search } from "./relay.js";
import { Die, paintRing, THROW_MS } from "./dice.js";
import { bubble, buildEmotes, face, paintFace, qrSvg } from "./people.js";
import { make, text } from "./dom.js";
import { t } from "./strings.js";
import * as account from "./account.js";
import * as audio from "./audio.js";
import * as friends from "./friends.js";
import * as panel from "./panel.js";
import * as stars from "./stars.js";

// Same timing as the apps.
const PICKUP_MS = 260, SOW_MS = 170, SETTLE_MS = 320, REST_MS = 280, BOT_PAUSE_MS = 1200;
const LANDED_MS = 500, FIRST_TURN_MS = 1500, TURN_S = 15, AUTO_MS = 800, HOST_WAIT_S = 15;
// A host's guests say hello again within this after its link is back; a found player comes within the other.
const RESUME_SETTLE_MS = 2500, FOUND_WAIT_MS = 20_000;
// The other seat of a ranked game has 20 s to report the same result; ask again until then.
const REPORT_MS = 3000, REPORTS = 7;
const BOT_AVATAR = "e9-3"; // The robot.
const APPLE = /iPhone|iPad|Macintosh/.test(navigator.userAgent);
const MODES = ["computer", "pass", "online"];
const MODE_KEY = "krida.mode", OPTIONS_KEY = "krida.congklak.options";
const LEVELS = ["EASY", "NORMAL", "HARD"];
const SEAT_COLORS = ["#d64b3c", "#3f7fd0"];
const LEVEL_KEY = "krida.congklak.level", NAME_KEY = "krida.name", SEAT_KEY = "krida.room";
const SEAT_AGE_MS = 60 * 60_000; // As SavedRoom.MAX_AGE_MS in shared/.
const CARDS = ["gate", "menu", "panel", "join", "room", "dice", "result"];

const rules = WebBoard.getInstance();
const HOLES = rules.holes;
const $ = (id) => document.getElementById(id);
const pitOf = (seat, hole) => seat * (HOLES + 1) + hole;
const query = new URLSearchParams(location.search);
// Another relay only while developing, so a link can never send players elsewhere.
const relay = (import.meta.env.DEV && query.get("relay")) || rules.relayUrl;

let table = null;    // WebLocal, WebHost or WebRoom while a board is up
let run = null;      // AbortController of the current game; every wait hangs off it
let busy = null;     // { seat } while a snapshot is animated
let extraTurn = false;
let room = null;     // { code, host, socket, table, ticker, lostAt, over }
let auto = new Set(); // seats whose turn timer ran out: played on until someone touches the page
let hinted = -1;     // the hole a hint points at
let botTimer = 0;
let search = null;
let timer = 0;       // turn countdown
let seconds = 0;
let notice = "";
let pits = [];
let unrewarded = false; // a game went on here and its end has not been counted yet
/** The signed-in player, or null: then only the room in [invite] is open. */
let user = null;
/** The room whose link opened this page, or "". */
let invite = rules.parseRoom(query.get("room") ?? "") ?? "";
let mode = MODES.includes(localStorage.getItem(MODE_KEY)) ? localStorage.getItem(MODE_KEY) : "computer";
const options = { afterStore: true, storeNext: false, publicRoom: false, ranked: false };
try { Object.assign(options, JSON.parse(localStorage.getItem(OPTIONS_KEY))); } catch { /* Defaults. */ }
let level = LEVELS.includes(localStorage.getItem(LEVEL_KEY)) ? localStorage.getItem(LEVEL_KEY) : "NORMAL";

// —— Texts and controls ——

const texts = {
  "mode-label": t.mode, "options-label": t.options, create: t.create, search: t.search, share: t.share, "room-start": t.start, "room-solo": t.solo,
  "leave-title": t.leaveTitle, "leave-detail": t.leaveText, "leave-no": t.stay, "leave-yes": t.leaveYes,
  "level-label": t.level, start: t.start, "to-join": t.roomTitle,
  "join-title": t.roomTitle, "code-label": t.code, "name-label": t.name, "join-cancel": t.cancel, "join-go": t.join,
  "room-retry": t.retry, "room-app": t.openApp, 
  "gate-title": t.gate, "gate-detail": t.gateDetail, google: t.google, apple: t.apple, "sign-out": t.signOut, "join-account": t.withAccount,
  "to-shop": text("shop_open"), "to-friends": text("account_friends"), ask: text("invite_friends"), "room-account": t.withAccount,
  "invited-no": text("invite_not_now"), "invited-yes": t.join,
  "to-menu": t.menu, again: t.replay, "rules-title": t.rules, "rules-close": t.close,
};
for (const [id, words] of Object.entries(texts)) $(id).textContent = words;
for (const [id, words] of [["back", t.back], ["panel-back", t.panelBack], ["help", t.rules], ["sound", t.sound], ["hint", t.hint], ["emote", t.emote], ["autopilot", t.autopilot], ["qr", t.qr]]) $(id).setAttribute("aria-label", words);
const OPTION_NAMES = { afterStore: t.afterStore, storeNext: t.storeNext, publicRoom: t.publicRoom, ranked: text("room_ranked") };
/** Radio buttons as one segmented control. */
function segments(root, name, choices, picked, pick) {
  root.replaceChildren(...choices.map((choice) => {
    const input = make("input", { type: "radio", name, checked: choice === picked });
    input.onchange = () => pick(choice);
    return make("label", {}, input, t[choice]);
  }));
}
segments($("levels"), "level", LEVELS, level, (name) => { level = name; localStorage.setItem(LEVEL_KEY, name); });
segments($("modes"), "mode", MODES, mode, (name) => { mode = name; localStorage.setItem(MODE_KEY, name); paintMenu(); });
for (const key of Object.keys(OPTION_NAMES)) {
  const chip = make("button", { type: "button", id: `option-${key}`, textContent: OPTION_NAMES[key] });
  chip.onclick = () => {
    options[key] = !options[key];
    localStorage.setItem(OPTIONS_KEY, JSON.stringify(options));
    paintMenu(key);
  };
  $("options").append(chip);
}

/** The play card for the chosen mode; [tapped] is the option its hint line explains. */
function paintMenu(tapped = "afterStore") {
  const online = mode === "online";
  $("tagline").textContent = t[`${mode}Detail`];
  $("level-field").hidden = mode !== "computer";
  $("start").hidden = online;
  $("online").hidden = !online;
  for (const key of Object.keys(OPTION_NAMES)) $(`option-${key}`).setAttribute("aria-pressed", String(options[key]));
  for (const key of ["publicRoom", "ranked"]) $(`option-${key}`).hidden = !online;
  if (["publicRoom", "ranked"].includes(tapped) && !online) tapped = "afterStore";
  const about = tapped === "publicRoom" ? "public" : tapped;
  $("option-hint").textContent = tapped === "ranked" ? text(options.ranked ? "room_ranked_detail" : "room_casual_detail") : t[about + (options[tapped] ? "On" : "Off")];
}

/** The player's level and stars, looks on the board and reactions, after any change. */
function paintPlayer() {
  const player = user && stars.player();
  $("mine").hidden = !player;
  board?.setSkin(player?.boardId ?? "congklak_board_teak", player?.seedsId ?? "congklak_seeds_classic");
  buildEmotes($("emotes"), player?.emotes() ?? rules.emotes(), (id) => { table?.emote(id); showPicker(false); });
  if (!player) return;
  $("to-progress").textContent = `${text("progress_level_short", player.level)} · ★ ${player.stars}`;
  $("to-progress").classList.toggle("ready", player.missions(stars.today()).some((goal) => goal.count >= goal.target && !goal.done));
  $("to-progress").setAttribute("aria-label", `${text("progress_title")} · ${$("to-progress").textContent}`);
  paintFace($("account-face"), myAvatar(), player.frame);
  panel.refresh();
}

function openRules() {
  const afterStore = table?.captureAfterStore ?? options.afterStore, storeNext = table?.storeEndsTurn ?? options.storeNext;
  const list = [...t.ruleList];
  if (storeNext) list[2] = t.ruleStoreNext;
  if (!afterStore) list.splice(4, 2, t.ruleAnytime);
  $("rules-list").replaceChildren(...list.map((rule) => make("li", { textContent: rule })));
  $("rules").show();
}
$("name").value = localStorage.getItem(NAME_KEY) ?? "";

/** Shows one card, or none. */
function card(name) {
  for (const id of CARDS) $(id).hidden = id !== name;
  if (name !== "dice") { die.stop(); clearTimeout(calling); }
  if (name !== "panel") panel.close();
  paintInvite();
}

// —— Board ——

let board;
try {
  board = new Board($("board"));
} catch (error) {
  console.error(error);
  $("tagline").textContent = t.noWebgl;
  for (const id of ["start", "create", "search", "to-join", "join-go"]) $(id).disabled = true;
  $("join-error").textContent = t.noWebgl;
}

/** One element per pit, for [me]'s side: my holes are real buttons, so keys and readers work. */
function buildPits(me, tags) {
  pits = [...Array(rules.pits).keys()].map((pit) => {
    const store = rules.isStore(pit), seat = Math.floor(pit / (HOLES + 1)), mine = seat === me;
    const el = make(!store && table.isLocal(seat) ? "button" : "div", { className: `pit ${store ? "store" : "hole"} ${mine ? "mine" : "theirs"}` });
    const count = make("b");
    el.append(count);
    if (store) el.append(make("i", { textContent: tags[mine ? me : 1 - me] }));
    if (!store && table.isLocal(seat)) { el.disabled = true; el.onclick = () => act(pit % (HOLES + 1)); }
    return { el, count };
  });
  // Left to right on screen, for the Tab key.
  const mine = [...Array(HOLES).keys()].reverse().map((hole) => pitOf(me, hole));
  const rest = [...pits.keys()].filter((pit) => !mine.includes(pit));
  $("pits").replaceChildren(...[...mine, ...rest].map((pit) => pits[pit].el));
}

/** Upright phones get the whole stage turned on its side, as in the apps. */
function layout() {
  const stage = $("stage");
  // Typing on a turned stage is awkward, so forms stay upright; so does the keyboard's resize.
  const turned = innerHeight > innerWidth && stage.classList.contains("playing");
  const width = turned ? innerHeight : innerWidth;
  const height = turned ? innerWidth : innerHeight;
  stage.classList.toggle("turned", turned);
  stage.style.width = `${width}px`;
  stage.style.height = `${height}px`;
  if (!board) return;
  const at = board.resize(width, height);
  stage.style.setProperty("--gap", `${Math.hypot(at[0][0] - at[1][0], at[0][1] - at[1][1])}px`);
  pits.forEach(({ el }, pit) => { el.style.translate = `${at[pit][0]}px ${at[pit][1]}px`; });
}
addEventListener("resize", layout);

function draw() {
  board.setSeeds(table.targets());
  table.counts().forEach((n, pit) => {
    pits[pit].count.textContent = n;
    if (pits[pit].el.tagName === "BUTTON") pits[pit].el.setAttribute("aria-label", t.hole(HOLES - (pit % (HOLES + 1)), n));
  });
  status();
}

const passing = () => !room && table.pass;
const nameOf = (seat) => (passing() ? [t.p1, t.p2][seat] : seat === table.me ? t.you : room ? table.nameOf(seat) : t.bot);
const avatarOf = (seat) => (room ? table.avatarOf(seat) : passing() ? null : seat === table.me ? myAvatar() : BOT_AVATAR);
const frameOf = (seat) => (room && seat !== table.me ? table.frameOf(seat) : seat === table.me && !passing() ? stars.player()?.frame : "") || "";
const myLoadout = () => stars.player()?.loadout() ?? null;
const myAvatar = () => (user ? rules.wireAvatar(user.avatar ?? null, user.id ?? "", user.picture ?? null) ?? null : null);

function status() {
  const { me } = table;
  const open = busy ? [] : [...Array(HOLES).keys()].filter((hole) => table.canPlay(hole));
  const lit = open.includes(hinted) ? [hinted] : open;
  pits.forEach(({ el }, pit) => {
    if (el.tagName === "BUTTON") el.disabled = Math.floor(pit / (HOLES + 1)) !== table.turn || !open.includes(pit % (HOLES + 1));
  });
  board.showRings(lit.map((hole) => pitOf(table.turn, hole)));
  const active = busy ? busy.seat : table.finished ? -1 : table.turn;
  const line = (seat) => {
    if (seat !== active) return t.waiting;
    if (busy && table.hand()) return t.sowing(table.hand());
    if (passing()) return table.opening ? t.throwDie : t.seatTurn;
    if (seat === me && table.opening) return t.yourThrow;
    if (seat === me) return extraTurn ? t.again : t.yours;
    return !room || table.isBot(seat) ? t.thinking : t.theirs;
  };
  for (const [id, seat] of [["near", me], ["far", 1 - me]]) {
    const pill = $(id), part = (selector) => pill.querySelector(selector);
    pill.style.setProperty("--seat", SEAT_COLORS[seat]);
    pill.classList.toggle("active", seat === active);
    paintFace(part(".face"), avatarOf(seat), frameOf(seat));
    part("b").textContent = nameOf(seat) + (!room && !passing() && seat !== me ? ` · ${t[table.level]}` : "");
    part(".line").textContent = line(seat);
    paintRing(part(".ring"), table.isLocal(seat) && seat === table.turn && !table.opening ? seconds : 0, TURN_S);
    part(".link").hidden = !room || seat === me; // This page's own link has no dots.
    if (room) part(".link").dataset.bars = table.linkBars(seat);
  }
  // A hint costs an ad in the apps, so against people the web has none.
  $("hint").hidden = !!room || !open.length || hinted >= 0;
  $("emote").hidden = !room;
  $("autopilot").hidden = !auto.has(table.turn);
  paintRing($("dice-timer"), table.opening ? seconds : 0, TURN_S);
  $("direction").textContent = notice || `↻ ${t.direction}`;
  $("direction").classList.toggle("notice", !!notice);
  const say = notice.replace(/ \d+$/, "") || (open.length ? `${passing() ? `${nameOf(table.turn)}: ` : ""}${line(table.turn)}` : "");
  if ($("live").textContent !== say) $("live").textContent = say;
}

// —— Game ——

/** Waits, or never resolves once the game was left, so nothing runs after it. */
const wait = (ms) => {
  const { signal } = run;
  return new Promise((resolve) => {
    const id = setTimeout(() => { if (!signal.aborted) resolve(); }, ms);
    signal.addEventListener("abort", () => clearTimeout(id), { once: true });
  });
};

/** Puts [next] on the board and follows it until [endGame]. */
function begin(next) {
  run = new AbortController();
  table = next;
  busy = null;
  extraTurn = false;
  auto.clear();
  hinted = -1;
  notice = "";
  const tag = (seat) => (passing() ? [t.p1Tag, t.p2Tag][seat] : seat === table.me ? t.youTag : room ? table.nameOf(seat).toUpperCase().slice(0, 8) : t.botTag);
  buildPits(table.me, [tag(0), tag(1)]);
  board.setSeat(table.me);
  card(null);
  $("hud").hidden = false;
  $("stage").classList.add("playing");
  inbox.status(true);
  layout();
  draw();
  table.onUpdate = drain;
  drain();
}

function endGame() {
  run?.abort();
  run = null;
  stopTimer();
  if (table) table.onUpdate = null;
  table = null;
  unrewarded = false;
  inbox.status(false);
  busy = null;
  $("hud").hidden = true;
  for (const id of ["rules", "leave"]) $(id).close();
  for (const id of ["emotes", "near-bubble", "far-bubble"]) $(id).hidden = true;
  $("stage").classList.remove("playing");
  board?.showRings([]);
  layout();
}

/** Animates waiting snapshots one by one, then hands the turn on. */
async function drain() {
  if (busy) return;
  const move = table.next();
  if (!move) return idle();
  stopTimer();
  clearTimeout(botTimer);
  hinted = -1;
  if (room?.host || room?.table.connected) { room.lostAt = 0; notice = ""; }
  busy = { seat: move.seat };
  for (let i = 0; i < move.steps; i++) {
    const pit = table.step(i);
    draw();
    if (pit >= 0) audio.play(rules.isStore(pit) ? "store" : "sow");
    await wait(pit < 0 ? PICKUP_MS : SOW_MS);
  }
  if (move.steps) await wait(SETTLE_MS);
  if (table.settle() && move.captured) {
    audio.play("capture");
    audio.say("shoot");
    if (move.seat === table.me && !passing()) stars.captured();
  }
  draw();
  if (move.die) {
    showDice(move.seat, move.die);
    await wait(THROW_MS);
    audio.play("die");
    audio.say(`die_${move.die}`);
    showDice(move.seat, move.die, true);
    await wait(table.opening ? 0 : LANDED_MS);
  } else if (move.steps) {
    // Voice lines need one seat at this page; two people sharing it get the chime.
    if (!table.finished && !move.extraTurn) passing() ? audio.play("turn") : audio.say(table.turn === table.me ? "your_turn" : "their_turn");
    await wait(REST_MS);
  }
  if (!table.opening && !$("dice").hidden) card(null);
  if (!table.finished && !$("result").hidden) card(null); // The host started again.
  busy = null;
  extraTurn = move.extraTurn;
  drain();
}

/** The board is still: whoever is next may act. */
function idle() {
  status();
  if (table.finished) return finish();
  unrewarded = true;
  if (table.opening) showDice();
  clearTimeout(botTimer);
  if (table.isLocal(table.turn)) return startTimer();
  if (room && !(room.host && table.isBot(table.turn))) return;
  const playing = table;
  botTimer = setTimeout(() => { if (table === playing) playing.botPlay(); }, table.opening ? FIRST_TURN_MS : BOT_PAUSE_MS);
}

/** Plays [hole], or throws the die during the dice-off. */
function act(hole) {
  if (busy || !table?.play(hole)) return;
  stopTimer();
  $("dice-throw").disabled = true;
  if (!busy) status();
}

/** The apps' time limit for a turn, on this page too when nobody else waits. */
function startTimer() {
  stopTimer();
  if (!table.canAct) return;
  const timeUp = () => { stopTimer(); act(table.opening ? 0 : table.timeoutHole()); };
  if (auto.has(table.turn)) { timer = setTimeout(timeUp, AUTO_MS); return; }
  seconds = TURN_S;
  status();
  timer = setInterval(() => {
    seconds -= 1;
    if (seconds > 0) return status();
    auto.add(table.turn);
    timeUp();
  }, 1000);
}

function stopTimer() {
  clearInterval(timer);
  timer = seconds = 0;
}

addEventListener("pointerdown", () => {
  if (!auto.size) return;
  auto.clear();
  if (table && !busy) startTimer();
}, true);

function finish() {
  const mine = table.score(table.me), theirs = table.score(1 - table.me), lead = mine - theirs;
  if ($("result").hidden) {
    audio.play(lead < 0 && !passing() ? "lose" : "win");
    if (!lead) audio.say("draw"); else if (!passing()) audio.say(lead > 0 ? "win" : "lose");
    $("result-reward").textContent = $("result-ranked").textContent = "";
    card("result");
    // Only a game played here counts, not a finished one a reload finds again.
    if (unrewarded && !passing()) reward(lead);
    unrewarded = false;
  }
  $("result-title").textContent = passing() && lead ? t.wins(nameOf(table.winner)) : lead > 0 ? t.win : lead < 0 ? t.wins(nameOf(1 - table.me)) : t.draw;
  $("result-detail").textContent = passing() ? `${nameOf(0)} ${mine} · ${nameOf(1)} ${theirs}` : lead > 0 ? t.ahead(mine, lead) : lead < 0 ? t.behind(mine, -lead) : t.even(mine);
  $("result-note").textContent = !room || room.host ? "" : room.over || !table.connected ? t.lost : t.waitAgain;
  $("again").hidden = !!room && !room.host;
  $("to-menu").textContent = room ? t.leaveRoom : t.menu;
}

/** Counts the finished game: XP and stars as in the apps, and the rating of a ranked room. */
function reward(lead) {
  const got = user && stars.finish(lead > 0, !!room);
  if (got) {
    $("result-reward").textContent = [`+${got.xp} XP`, got.stars && `+${got.stars} ★`, got.missionReady && text("progress_mission_chip", rules.missionStars),
      got.level && text("progress_level_up", got.level)].filter(Boolean).join(" · ");
  }
  if (room?.ranked) report(room, rankedReport(room.code, table.me, lead > 0, !lead));
}

/** Tells the relay who won; it rates the game once both seats said the same. */
async function report(here, body) {
  // One rating per room, and none once a computer took over a seat.
  const counts = !here.reported && ![0, 1].some((seat) => here.table.isBot(seat));
  here.reported = true;
  saveSeat(here);
  const game = run;
  const say = (words) => { if (run === game && table?.finished) $("result-ranked").textContent = words; };
  if (counts) say(text("ranked_pending"));
  for (let i = 0; counts && i < REPORTS; i++) {
    if (i) await new Promise((done) => setTimeout(done, REPORT_MS));
    const answer = await account.call("POST", "/v1/ranked/report", body);
    const { status, tier, rating, delta } = answer.status === 200 ? JSON.parse(answer.body) : { status: "pending" };
    if (status === "applied") return say(text("ranked_result", text(`ranked_${tier}`), rating, delta));
    if (status !== "pending") break;
  }
  say(text("ranked_not_counted"));
}

// —— Dice-off ——

const die = new Die($("die"));
let thrown = "";   // the last throw's line, kept above the next call
let calling = 0, called = "";

/** The dice-off card, as the apps': [seat]'s throw of [face] in the air or [landed], or a call to throw. */
function showDice(seat = -1, face = 0, landed = false) {
  const rounds = table.rounds(), count = rounds.flat().filter((f) => f > 0).length;
  const local = table.isLocal(table.turn), mine = local && !passing(), name = nameOf(table.turn);
  if ($("dice").hidden) thrown = called = "";
  if (landed) thrown = t.rolled(nameOf(seat), face); else if (face) thrown = "";
  const settled = !face || landed, tie = rounds.length > 1;
  $("dice-rolled").textContent = thrown;
  $("dice-title").textContent = !settled || !table.opening ? ""
    : tie ? (mine ? t.tieYou : t.tieOf(name)) : (mine ? t.diceYou : t.diceOf(name));
  $("dice-throw").setAttribute("aria-label", t.throwDie);
  $("dice-throw").disabled = !!face || !table.canAct;
  card("dice");
  die.start();
  if (face && !landed) die.roll(face, count);
  // Asks for a throw: the opening call, or "roll again" once a tie's face was spoken.
  const call = `${rounds.length} ${count}`;
  if (!face && local && !auto.has(table.turn) && call !== called) {
    called = call;
    clearTimeout(calling);
    if (tie) calling = setTimeout(() => audio.say("roll_again"), 900);
    else if (!count) audio.say("dice_off");
  }
}

// —— Rooms ——

const savedSeat = () => {
  try {
    const seat = JSON.parse(localStorage.getItem(SEAT_KEY));
    return seat && Date.now() - seat.at < SEAT_AGE_MS ? seat : null;
  } catch { return null; }
};

/** Keeps a guest's seat for a reload, and what the lobby said about the room. */
function saveSeat(here) {
  if (here.host || !here.table?.token) return;
  localStorage.setItem(SEAT_KEY, JSON.stringify({ code: here.code, token: here.table.token, at: Date.now(), ranked: here.ranked, reported: here.reported }));
}

/** The join form. Without an account it is for the invited room only: no code to type. */
function openJoin(code = "") {
  $("code").value = code;
  $("code").parentElement.hidden = !user;
  $("name").parentElement.hidden = !!user;
  $("join-title").textContent = user ? t.roomTitle : t.invited(code);
  $("join-detail").textContent = user ? "" : t.invitedDetail;
  $("join-cancel").hidden = !user;
  $("join-account").hidden = !!user;
  if (board) $("join-error").textContent = "";
  card("join");
  (user ? $(code ? "join-go" : "code") : $("name")).focus();
}

function joinRoom(code, name, reservation = "", inviteId = null) {
  const saved = savedSeat(), seat = saved?.code === code ? saved : null;
  const here = room = { code, name, socket: null, table: null, ticker: 0, lostAt: 0, over: false, ranked: !!seat?.ranked, reported: !!seat?.reported };
  const mine = (run) => (...args) => { if (room === here) run(...args); };
  here.table = new WebRoom(name, APPLE, seat?.token ?? null, myAvatar(), myLoadout(), inviteId,
    (bytes) => here.socket.send(bytes), mine(onRoomEvent));
  here.table.onUpdate = mine(() => begin(here.table)); // The first state starts the board.
  here.socket = new RelaySocket(`${relay}/v1/rooms/${code}?role=guest${reservation && `&reservation=${reservation}`}`, {
    connected: () => here.table.hostConnected(),
    lost: () => here.table.hostLost(),
    data: (bytes) => here.table.message(bytes),
    closed: mine(onRoomClosed),
    // A reservation from the player search works once.
    open: () => { here.socket.url = here.socket.url.replace(/&reservation=.*/, ""); },
  });
  here.ticker = setInterval(() => { here.table.tick(); countDown(); }, 1000);
  history.replaceState(null, "", withRoom(code));
  showRoom(t.connecting, `Room ${code}`);
}

/** Opens a room with this page as its host. [found]: a room the player search asked for. */
function hostRoom(code = rules.newRoom(), found = null) {
  if (!user) return showGate();
  const name = user.name || t.player;
  const here = room = { code, name, host: true, found, socket: null, table: null, ticker: 0, lostAt: 0, over: false, open: false, ranked: options.ranked, reported: false, sent: new Map() };
  const mine = (run) => (...args) => { if (room === here) run(...args); };
  here.table = new WebHost(name, APPLE, myAvatar(), code, found ? true : options.afterStore, found ? false : options.storeNext, here.ranked, myLoadout(),
    (peer, bytes) => here.socket?.send(bytes, peer), mine(onHostEvent));
  here.table.onUpdate = mine(() => begin(here.table));
  const key = here.key = crypto.randomUUID().replaceAll("-", "");
  const isPublic = !found && options.publicRoom ? 1 : 0;
  let settle = 0;
  here.socket = new RelaySocket(`${relay}/v1/rooms/${code}?role=host&key=${key}&game=congklak&seats=2&public=${isPublic}&ranked=${here.ranked ? 1 : 0}`, {
    open: mine(() => {
      here.socket.status(here.table.started);
      if (here.open) settle = setTimeout(mine(() => { here.table.linkSettled(); here.lostAt = 0; notice = ""; onHostEvent("players"); }), RESUME_SETTLE_MS);
      here.open = true;
      found?.ready();
      showLobby();
    }),
    connected: (peer) => here.table.joined(peer),
    lost: (peer) => {
      if (peer !== undefined) return here.table.gone(peer);
      clearTimeout(settle);
      if (!here.open || here.lostAt) return;
      here.table.linkLost();
      here.lostAt = performance.now();
      mine(() => { notice = t.reconnecting; if (table) status(); else showLobby(); })();
    },
    data: (bytes, peer) => here.table.message(peer, bytes),
    closed: mine(() => (table?.finished && !busy ? (here.over = true, finish()) : failRoom(t.hostLost, t.hostLostDetail, { retry: true }))),
  });
  here.ticker = setInterval(() => { here.table.tick(); countDown(); }, 1000);
  showLobby();
}

/** The host's waiting card: invite, who is in, Start. */
function showLobby() {
  if (!room?.host || table) return;
  if (!room.open || room.lostAt) return showRoom(room.open ? t.reconnecting : t.creating, `Room ${room.code}`);
  if (room.found) return showRoom(t.found, t.foundDetail);
  $("ask").hidden = room.table.canStart || !!room.friends;
  showRoom(t.hosting, (room.table.canStart ? t.hostFull : t.hostWait) + (room.ranked ? ` · ${text("room_ranked")}` : ""), { players: roomPlayers(), invite: true, start: true, friends: true });
  paintAsk();
}

/** The host's friends with an Invite button, once asked for. */
function paintAsk() {
  const here = room;
  if (!here?.friends || here.table.canStart) return $("room-friends").replaceChildren();
  const joined = here.table.joinedInvites();
  $("room-friends").replaceChildren(...here.friends.map((friend) => {
    const sent = here.sent.get(friend.id), name = friend.name || t.player;
    const row = make("li", {}, face(friend.avatar), make("span", {}, make("b", { textContent: name })));
    if (sent && (sent.id && joined.includes(sent.id) || sent.until > performance.now())) {
      row.append(make("small", { textContent: text(joined.includes(sent.id) ? "invite_joined" : "invite_sent") }));
      return row;
    }
    const button = make("button", { className: "primary", textContent: text("invite_action") });
    button.setAttribute("aria-label", `${text("invite_action")} ${name}`);
    button.onclick = async () => {
      button.disabled = true;
      const done = await friends.invite(friend.id, here.code, here.key);
      if (room !== here || table) return;
      if (done) here.sent.set(friend.id, done); else $("room-detail").textContent = text("invite_failed");
      if (done) setTimeout(() => { if (room === here && !table) paintAsk(); }, done.until - performance.now());
      paintAsk();
    };
    row.append(button);
    return row;
  }));
}

async function askFriends() {
  const here = room;
  $("ask").disabled = true;
  const found = await friends.list();
  $("ask").disabled = false;
  if (room !== here || table) return;
  if (!found?.friends.length) { $("room-detail").textContent = text(found ? "invite_no_friends" : "account_failed"); return; }
  here.friends = found.friends;
  showLobby();
}

function onHostEvent(type, detail) {
  if (type === "emote") return showEmote(detail);
  if (!room.table || type !== "players") return; // Also said while the room is being made.
  if (room.table.started) return table && !busy && idle();
  if (room.found && room.table.canStart) return startHosted();
  showLobby();
}

function startHosted() {
  if (!room?.host || !room.table.canStart) return;
  audio.startAudio();
  room.socket.status(true);
  room.table.start();
}

/** Looks for any other player online; the game then runs in a room one of the two hosts. */
function findPlayer() {
  if (!user) return showGate();
  room = null;
  audio.startAudio();
  const here = search = new Search(relay, options.ranked, {
    alone: () => { if (!room) showRoom(t.alone, t.aloneDetail, { solo: true }); },
    host: (code) => hostRoom(code, here),
    guest: (code, reservation) => { search = null; joinRoom(code, user.name || t.player, reservation); },
    matched: () => { // Hosting: the other player is on the way.
      search = null;
      const waiting = room;
      setTimeout(() => { if (room === waiting && !waiting.table.started) failSearch(); }, FOUND_WAIT_MS);
    },
    failed: failSearch,
  });
  showRoom(t.searching, t.searchingDetail);
}

function failSearch() {
  search?.close();
  search = null;
  shutRoom();
  room = null;
  showRoom(t.searchFailed, t.searchFailedDetail, { retry: true });
}

const roomPlayers = () => room.table.names().map((name, seat) =>
  ({ name: seat === room.table.me ? `${name} (${t.you.toLowerCase()})` : name, avatar: room.table.avatarOf(seat), frame: room.table.frameOf(seat) }));

function showEmote(detail) {
  const [seat, id] = detail.split(":");
  if (table) bubble($(Number(seat) === table.me ? "near-bubble" : "far-bubble"), nameOf(Number(seat)), id);
}

function withRoom(code) {
  const url = new URL(location.href);
  if (code) url.searchParams.set("room", code); else url.searchParams.delete("room");
  return url;
}

function showRoom(title, detail, { players = [], retry = false, app = false, invite = false, start = false, solo = false, friends = false, signIn = false } = {}) {
  $("room-title").textContent = title;
  $("room-detail").textContent = detail;
  $("room-players").replaceChildren(...players.map(({ name, avatar, frame }) => make("li", {}, face(avatar, frame), make("span", { textContent: name }))));
  $("room-leave").textContent = !room ? (retry ? t.menu : t.cancel) : (retry || app) && user ? t.menu : t.leaveRoom;
  $("invite").hidden = !invite;
  if (invite && $("room-code").textContent !== room.code) {
    $("room-code").textContent = room.code;
    $("qr").innerHTML = qrSvg(rules.shareUrl(room.code));
  }
  $("share").textContent = t.share;
  $("room-start").hidden = !start;
  $("room-start").disabled = !room?.table?.canStart;
  $("room-solo").hidden = !solo;
  $("room-retry").hidden = !retry;
  $("room-app").hidden = !app;
  $("room-account").hidden = !signIn;
  if (!friends) { $("ask").hidden = true; $("room-friends").replaceChildren(); }
  if (app) $("room-app").href = `krida://join?room=${room.code}`;
  card("room");
}

function onRoomEvent(type, detail) {
  if (type === "lobby") room.ranked = room.table.ranked;
  saveSeat(room);
  switch (type) {
    case "lobby":
      room.lostAt = 0;
      if (room.ranked && !user) return failRoom(t.ranked, t.rankedDetail, { signIn: true });
      return showRoom(t.inRoom, `${t.roomHost(room.code, room.table.nameOf(0))}${room.ranked ? ` · ${text("room_ranked")}` : ""} · ${t.waitStart}`,
        { players: roomPlayers() });
    case "emote": return showEmote(detail);
    case "rejected": {
      const key = ["full", "started", "version"].includes(detail) ? detail : "rejected";
      return failRoom(t[key], t[`${key}Detail`], { retry: true });
    }
    case "game": return failRoom(t.otherGame, t.otherGameDetail, { app: true });
    case "lost":
      room.lostAt = performance.now();
      stopTimer();
      if (!table) showRoom(t.connecting, `Room ${room.code}`);
      return countDown();
    case "invalid":
      notice = t.refused;
      return table && !busy && idle();
    case "players": // Also what a rejoin answers with, so the turn may be on again.
      room.lostAt = 0;
      notice = "";
      return table && !busy && idle();
  }
}

/** While the host is away: its wait, then that it is gone (the socket keeps trying). */
function countDown() {
  if (!table) return;
  if (room?.host && !room.lostAt) {
    const left = room.table.waitingFor(1);
    notice = left >= 0 ? t.waitFor(room.table.nameOf(1), left) : "";
    if (!table.finished) status();
    return;
  }
  if (room && !room.lostAt) return status(); // The link dots.
  if (!room?.lostAt || room.host) return;
  const left = Math.ceil(HOST_WAIT_S - (performance.now() - room.lostAt) / 1000);
  notice = left > 0 ? t.waitFor(table.nameOf(0), left) : t.lost;
  if (table.finished && !busy) finish();
  status();
}

/** The relay ended this for good. */
function onRoomClosed(code) {
  if (table?.finished && !busy) {
    room.over = true;
    return finish();
  }
  if (code === NO_ROOM) return failRoom(t.noRoom, t.noRoomDetail, { retry: true });
  if (code === FULL) return failRoom(t.full, t.fullDetail, { retry: true });
  if (code === OFFLINE) return failRoom(t.offline, t.offlineDetail, { retry: true });
  failRoom(t.lost, code === HOST_GONE ? t.rejectedDetail : t.lostDetail, { retry: true });
}

/** Ends the room and says why; [room] stays for "try again". */
function failRoom(title, detail, options) {
  endGame();
  audio.stopAudio();
  shutRoom();
  showRoom(title, detail, options);
}

function shutRoom() {
  if (!room?.socket) return;
  clearInterval(room.ticker);
  room.table.leave();
  room.socket.close();
  room.socket = null;
}

/** Back to the menu from anywhere. A seat in a running game is kept, to rejoin. */
function home() {
  search?.close();
  search = null;
  if (room && !room.host && (!room.table.started || room.table.finished)) localStorage.removeItem(SEAT_KEY);
  endGame();
  audio.stopAudio();
  shutRoom();
  room = null;
  if (board) {
    board.setSeat(0);
    board.setSeeds(WebLocal.create(null, true, false).targets());
  }
  layout();
  paintPlayer();
  if (!user) return showGate();
  history.replaceState(null, "", withRoom(null));
  $("account").textContent = user.name || t.player;
  paintFace($("account-face"), myAvatar(), stars.player()?.frame);
  paintMenu();
  card("menu");
}

// —— Invites from friends ——

const inbox = new friends.Inbox((next) => { invited = next; paintInvite(); });
let invited = null;

/** Over the menus only, as in the apps. */
function paintInvite() {
  const menus = ["menu", "panel"].some((id) => !$(id).hidden);
  $("invited").hidden = !invited || !menus;
  if (!invited) return;
  const { from, code, game, players, seats } = invited;
  paintFace($("invited").querySelector(".face"), from.avatar);
  $("invited-title").textContent = text("invite_card_title", from.name || t.player);
  $("invited-detail").textContent = text("invite_card_detail", panel.gameTitle(game), code, players, seats);
}

function answerInvite(join) {
  const { id, code } = invited;
  inbox.dismiss(id);
  if (!join) return;
  audio.startAudio();
  joinRoom(code, user.name || t.player, "", id);
}

// —— Who may play what (docs/web-game.md, "Who can play") ——

function showGate(error = "") {
  $("gate-error").textContent = error;
  $("gate-room").textContent = t.backTo(invite);
  $("gate-room").hidden = !invite;
  card("gate");
}

/** An account opens everything; a link opens its room; anything else asks to sign in. */
async function enter() {
  let error = "";
  try {
    user = await account.load();
  } catch (e) {
    error = account.explain(e);
  }
  if (user) { stars.open(user, paintPlayer); inbox.listen(); }
  paintPlayer();
  invite ||= account.takeRoom();
  if (invite) history.replaceState(null, "", withRoom(invite));
  if (error) showGate(error);
  else if (invite) openJoin(invite);
  else home();
}

function startLocal(pass = mode === "pass") {
  if (!user) return showGate();
  endGame();
  audio.startAudio();
  const next = WebLocal.create(pass ? null : level, options.afterStore, options.storeNext);
  next.level = level;
  next.pass = pass;
  begin(next);
}

/** Leaving a room this page hosts ends it for the others, so ask first. */
function leaveTable() {
  if (room?.host && room.socket && !room.over && room.table.names().length > 1) return $("leave").show();
  home();
}

async function shareRoom() {
  const url = rules.shareUrl(room.code);
  try {
    if (navigator.share) return await navigator.share({ text: `${t.shareText} ${url}` });
    await navigator.clipboard.writeText(url);
    $("share").textContent = t.copied;
  } catch { /* Closed the share sheet; the code and QR are on screen. */ }
}

function showPicker(open) {
  $("emotes").hidden = !open;
  $("emote").setAttribute("aria-expanded", String(open));
}

$("start").onclick = () => startLocal();
$("again").onclick = () => { if (room) room.table.restart(); else startLocal(table.pass); };
$("create").onclick = () => { audio.startAudio(); hostRoom(); };
$("search").onclick = findPlayer;
$("room-start").onclick = startHosted;
$("room-solo").onclick = () => { search?.close(); search = null; startLocal(false); };
$("share").onclick = shareRoom;
$("leave-no").onclick = () => $("leave").close();
$("leave-yes").onclick = home;
$("hint").onclick = () => { hinted = table.hint(); status(); };
$("emote").onclick = () => showPicker($("emotes").hidden);
$("to-progress").onclick = () => panel.open("progress", () => card("panel"));
$("to-shop").onclick = () => panel.open("shop", () => card("panel"));
$("to-friends").onclick = () => panel.open("friends", () => card("panel"));
$("panel-back").onclick = () => { if (!panel.back()) card("menu"); };
$("ask").onclick = askFriends;
$("invited-no").onclick = () => answerInvite(false);
$("invited-yes").onclick = () => answerInvite(true);
$("room-account").onclick = () => showGate();
addEventListener("beforeunload", (event) => {
  if (room?.host && room.socket && room.table.names().length > 1) event.preventDefault();
});
$("to-join").onclick = () => openJoin();
$("join-cancel").onclick = home;
$("join").onsubmit = (event) => {
  event.preventDefault();
  const code = user ? rules.parseRoom($("code").value) : invite;
  if (!code) { $("join-error").textContent = t.badCode; $("code").focus(); return; }
  const typed = $("name").value.trim();
  if (!user) localStorage.setItem(NAME_KEY, typed);
  const name = user ? user.name || t.player : typed || t.guest;
  document.activeElement?.blur();
  audio.startAudio();
  joinRoom(code, name);
};
$("room-retry").onclick = () => {
  audio.startAudio();
  if (!room) return findPlayer();
  if (room.host) hostRoom(); else joinRoom(room.code, room.name);
};
for (const id of ["room-leave", "to-menu", "back"]) $(id).onclick = leaveTable;
$("gate-room").onclick = () => openJoin(invite);
$("join-account").onclick = () => showGate();
$("sign-out").onclick = async () => { user = null; invite = ""; stars.close(); inbox.stop(); history.replaceState(null, "", withRoom(null)); home(); await account.signOut(); };
account.buttons($("gate"), () => invite, enter, (text) => { $("gate-error").textContent = text; });
$("dice-throw").onclick = () => { audio.play("tap"); act(0); };
$("sound").onclick = () => { audio.toggleMuted(); paintSound(); };
$("help").onclick = openRules;
$("rules-close").onclick = () => $("rules").close();
addEventListener("keydown", (e) => { if (e.key === "Escape") { $("rules").close(); $("leave").close(); showPicker(false); } });

function paintSound() {
  $("sound").classList.toggle("muted", audio.muted);
  $("sound").setAttribute("aria-pressed", String(!audio.muted));
}

paintSound();
layout();
if (board) board.setSeeds(WebLocal.create(null, true, false).targets());
enter();
