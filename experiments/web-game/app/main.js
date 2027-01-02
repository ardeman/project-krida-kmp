import { cupReport, rankedReport, WebHost, WebKrida, WebLocal, WebRoom } from "@rules";
import { FULL, HOST_GONE, NO_ROOM, OFFLINE, RelaySocket, Search } from "./relay.js";
import { Die, paintRing, THROW_MS } from "./dice.js";
import { bubble, buildEmotes, face, paintFace, qrSvg } from "./people.js";
import { clearPoints, showPoint } from "./points.js";
import { make, text } from "./dom.js";
import { Loading } from "./loading.js";
import { changeLanguage, lang, t } from "./strings.js";
import * as account from "./account.js";
import * as cups from "./cups.js";
import * as audio from "./audio.js";
import * as gl from "./gl.js";
import { gameOf, games } from "./games/index.js";
import { icons } from "./icons.js";
import { Finale } from "./finale.js";
import { countGames } from "./played.js";
import * as records from "./records.js";
import { COLORS } from "./games/seats.js";
import * as friends from "./friends.js";
import * as panel from "./panel.js";
import * as profile from "./profile.js";
import * as stars from "./stars.js";

// Same timing as the apps.
const LANDED_MS = 500, TURN_S = 15, AUTO_MS = 800, HOST_WAIT_S = 15;
// A host's guests say hello again within this after its link is back; a found player comes within the other.
const RESUME_SETTLE_MS = 2500, FOUND_WAIT_MS = 20_000;
// The other seats of a ranked game have 20 s to report the same result; ask again until then.
const REPORT_MS = 3000, REPORTS = 7;
const BOT_AVATAR = "e9-3"; // The robot.
const APPLE = /iPhone|iPad|Macintosh/.test(navigator.userAgent);
const MODES = ["here", "online"];
const GAME_KEY = "krida.game", MODE_KEY = "krida.mode", LEVEL_KEY = "krida.level", NAME_KEY = "krida.name", SEAT_KEY = "krida.room";
const optionsKey = () => `krida.${game.id}.options`;
const LEVELS = ["EASY", "NORMAL", "HARD"];
const SEAT_AGE_MS = 60 * 60_000; // As SavedRoom.MAX_AGE_MS in shared/.
const CUP_WAIT_MS = 3000;
const CARDS = ["gate", "menu", "panel", "cups", "profile", "join", "room", "dice", "result"];

const rules = WebKrida.getInstance();
const $ = (id) => document.getElementById(id);
const query = new URLSearchParams(location.search);
// Another relay only while developing, so a link can never send players elsewhere.
const relay = (import.meta.env.DEV && query.get("relay")) || rules.relayUrl;

let game = gameOf(localStorage.getItem(GAME_KEY)) ?? games[0]; // the one the menu shows, or the one being played
let link = null;     // WebLocal, WebHost or WebRoom while a board is up
let table = null;    // its board
let view = null;     // the game's part of the page (games/index.js)
let backdrop = null; // resizes the board behind the menu
let run = null;      // AbortController of the current game; every wait hangs off it
let busy = null;     // { seat } while a snapshot is animated
let room = null;     // { code, host, socket, link, ticker, lostAt, over }
let auto = new Set(); // seats whose turn timer ran out: played on until someone touches the page
let hostTimer = 0, hostKey = ""; // what the host's clock does next, and what for
let turnClock = null, hostClock = null; // { key, end }: a countdown goes on where it was while its key stays the same
let search = null;
let timer = 0, timerKey = ""; // turn countdown, and what it is for
let seconds = 0;
let notice = "";
let ended = null;    // { note } once the end of the game on the board was counted
let finale = null;   // plays before the result card
let unrewarded = false; // a game went on here and its end has not been counted yet
/** The signed-in player, or null. */
let user = null;
/** Whether [user] has Krida Plus, null while unknown. Without it only the room in [invite] is open. */
let plus = false;
const member = () => !!user && plus === true;
/** The room whose link opened this page, or "". */
let invite = rules.parseRoom(query.get("room") ?? "") ?? "";
let mode = MODES.includes(localStorage.getItem(MODE_KEY)) ? localStorage.getItem(MODE_KEY) : "here";
/** The menu's choices for [game]: its own, and for all games the players and the kind of room. */
let options = {};
function loadOptions() {
  options = { players: game.seats.usual, publicRoom: false, ranked: false, ...Object.fromEntries(game.options.map(({ key, value }) => [key, value])) };
  try { Object.assign(options, JSON.parse(localStorage.getItem(optionsKey()))); } catch { /* Defaults. */ }
  options.players = Math.min(Math.max(options.players, game.seats.min), game.seats.max);
}
/** The seats of a game on this page, up to the game's most: "P" a person (always the first), "C" a computer, "E" empty. */
function seatsHere() {
  const { min, max, usual } = game.seats;
  const kinds = [...Array(max).keys()].map((i) => (i ? options.seats?.[i] ?? (i < usual ? "C" : "E") : "P"));
  for (let i = 1; kinds.filter((kind) => kind !== "E").length < min; i++) if (kinds[i] === "E") kinds[i] = "C";
  return game.unmixed ? kinds.map((kind, i) => (i && kind !== "E" ? options.others ?? "C" : kind)) : kinds;
}
/** How many play with the menu's choices. */
const playersNow = () => (mode === "online" ? options.players : seatsHere().filter((kind) => kind !== "E").length);
/** The rules a table of [seats] plays by. */
const rulesFor = (seats) => game.fix?.(options, seats) ?? options;
const standard = () => Object.fromEntries(game.options.map(({ key, value, standard = value }) => [key, standard]));
let level = LEVELS.includes(localStorage.getItem(LEVEL_KEY)) ? localStorage.getItem(LEVEL_KEY) : "NORMAL";

// —— Texts and controls ——

const texts = {
  "mode-label": t.mode, "options-label": t.options, create: t.create, search: t.search, "room-start": text("nearby_start"), "room-solo": t.solo,
  "leave-title": t.leaveTitle, "leave-detail": t.leaveText, "leave-no": t.stay, "leave-yes": t.leaveYes,
  "level-label": t.level, "others-label": t.others, "seat-label": text("play_players"), start: t.start, "to-join": t.roomTitle,
  "name-label": t.name, "join-go": t.join, "find-title": text("room_find"), "find-detail": text("room_find_detail"),
  "room-retry": t.retry, "room-app": t.openApp, "room-quit": text("nearby_leave_room"), "room-rules": t.rules,
  "code-title": text("nearby_code"), "share-label": text("online_share"), "host-hint": text("online_host_hint"), "colors-label": text("nearby_your_color"),
  "joined-title": text("nearby_joined_title"), "friends-title": text("invite_friends"),
  "gate-trial": t.trialStart, "gate-check": t.plusCheck, "gate-out": t.signOut, google: t.google, apple: t.apple, "sign-out": t.signOut, "join-account": t.withAccount,
  ask: text("invite_friends"), "room-account": t.withAccount,
  "invited-no": text("invite_not_now"), "invited-yes": t.join,
  "to-menu": t.menu, again: t.replay, "rules-title": t.rules, "rules-close": t.close,
};
for (const [id, words] of Object.entries(texts)) $(id).textContent = words;
for (const [id, words] of [["back", t.back], ["panel-back", t.panelBack], ["profile-back", t.panelBack], ["cups-back", t.panelBack], ["help", t.rules], ["sound", t.sound], ["hint", t.hint], ["emote", t.emote], ["qr", t.qr], ["join-cancel", t.panelBack], ["friends-back", t.panelBack], ["ranks", text("room_ranked")], ["code", text("nearby_code")],
  ["to-shop", text("shop_open")], ["to-account", text("account_title")], ["prev-game", text("menu_prev_game")], ["next-game", text("menu_next_game")]]) $(id).setAttribute("aria-label", words);
for (const [id, icon] of [["wordmark", "word"], ["to-shop", "shop"], ["prev-game", "left"], ["next-game", "right"]]) $(id).innerHTML = icons[icon];
$("wordmark").href = lang === "en" ? "/en/" : "/";
for (const el of document.querySelectorAll(".place .globe")) el.innerHTML = icons.globe;
for (const el of document.querySelectorAll(".place .online")) el.textContent = text("online_subtitle");
for (const el of document.querySelectorAll(".mark")) el.innerHTML = icons[el.classList.contains("failed") ? "error" : "check"];
$("share").firstChild.innerHTML = icons.share;
const loading = new Loading($("loading"));
/** Radio buttons as one segmented control; [choices] are [value, label]. */
function segments(root, name, choices, picked, pick, pictures = {}) {
  root.style.gridTemplateColumns = `repeat(${choices.length}, 1fr)`;
  root.replaceChildren(...choices.map(([value, label]) => {
    const input = make("input", { type: "radio", name, checked: value === picked });
    input.onchange = () => pick(value);
    return make("label", {}, input, ...(pictures[value] ? [make("span", { className: "icon", innerHTML: icons[pictures[value]] })] : []), label);
  }));
}
const named = (keys) => keys.map((key) => [key, t[key]]);
segments($("levels"), "level", named(LEVELS), level, (name) => { level = name; localStorage.setItem(LEVEL_KEY, name); });
segments($("modes"), "mode", named(MODES), mode, (name) => { mode = name; localStorage.setItem(MODE_KEY, name); buildMenu(); $("modes").querySelector(":checked").focus(); },
  { here: "people", online: "globe" });
const ROOM_OPTIONS = [
  { key: "publicRoom", label: t.publicRoom, hint: (on) => (on ? t.publicOn : t.publicOff) },
  { key: "ranked", label: text("room_ranked"), hint: (on) => text(on ? "room_ranked_detail" : "room_casual_detail") },
];

function setOption(key, value) {
  options[key] = value;
  localStorage.setItem(optionsKey(), JSON.stringify(options));
  paintMenu(key);
}

/** The menu's controls for the chosen game. */
function buildMenu() {
  loadOptions();
  $("menu-title").textContent = panel.gameTitle(game.id);
  const app = panel.textId(game.id);
  $("menu-players").textContent = text(`${app}_card_players`);
  $("menu-tagline").textContent = text(`${app}_card_tagline`);
  $("game").dataset.game = game.id;
  const seats = [...Array(game.seats.max - game.seats.min + 1).keys()].map((i) => [i + game.seats.min, String(i + game.seats.min)]);
  const field = (key, label, choices) => {
    const root = make("div", { className: "segments" });
    const picked = key === "players" ? options.players : rulesFor(playersNow())[key];
    segments(root, key, choices, picked, (value) => {
      setOption(key, value);
      if (key !== "players") return;
      buildMenu(); // Another table may rule out some choices.
      $("choices").querySelector("[name=players]:checked").focus();
    });
    root.querySelectorAll("input").forEach((input, i) => { // One this many players can't have.
      input.disabled = key !== "players" && (game.fix?.({ ...options, [key]: choices[i][0] }, playersNow())[key] ?? choices[i][0]) !== choices[i][0];
    });
    return make("fieldset", { id: `field-${key}` }, make("legend", { textContent: label }), root);
  };
  $("choices").replaceChildren(...(seats.length > 1 ? [field("players", text("play_players"), seats)] : []),
    ...game.options.filter(({ choices }) => choices).map(({ key, label, choices }) => field(key, label, choices)));
  $("options").replaceChildren(...[...game.options.filter(({ choices }) => !choices), ...ROOM_OPTIONS].map(({ key, label }) => {
    const chip = make("button", { type: "button", id: `option-${key}`, textContent: label });
    chip.onclick = () => setOption(key, !options[key]);
    return chip;
  }));
  paintMenu();
}

/** The seat after a tap, as in the apps: person, computer, empty. A game that can't mix them only fills and empties. */
function nextSeat(kinds, seat) {
  const canEmpty = kinds.filter((kind) => kind !== "E").length > game.seats.min;
  if (game.unmixed) return kinds[seat] === "E" ? options.others ?? "C" : canEmpty ? "E" : kinds[seat];
  return { P: "C", C: canEmpty ? "E" : "P", E: "P" }[kinds[seat]];
}

function paintSeats() {
  const { min, max } = game.seats, colors = game.colors ?? COLORS, kinds = seatsHere();
  $("seat-tiles").style.gridTemplateColumns = `repeat(${max === 6 ? 3 : Math.min(max, 4)}, minmax(0, 1fr))`;
  $("seat-tiles").replaceChildren(...[...Array(max).keys()].map((seat) => {
    const taken = kinds[seat] !== "E", computer = kinds[seat] === "C";
    const kind = !taken ? "seat_empty" : computer ? "opponent_computer" : "seat_person";
    const tile = make("button", { type: "button", className: taken ? "tile" : "tile empty", disabled: !seat || nextSeat(kinds, seat) === kinds[seat] },
      make("span", { className: "icon", innerHTML: icons[!taken ? "add" : computer ? "computer" : "people"] }), make("small", { textContent: text(kind) }));
    tile.style.setProperty("--seat", colors[kinds.slice(0, seat).filter((kind) => kind !== "E").length]); // Empty seats have no color.
    tile.setAttribute("aria-label", `${text("seat_n", seat + 1)}, ${text(kind)}`);
    tile.onclick = () => {
      kinds[seat] = nextSeat(kinds, seat);
      setOption("seats", kinds.join(""));
      buildMenu(); // Another table may rule out some choices.
      $("seat-tiles").children[seat].focus();
    };
    return tile;
  }));
  $("others-field").hidden = !game.unmixed;
  segments($("others"), "others", [["C", text("opponent_computer")], ["P", text("seat_person")]], options.others ?? "C", (kind) => {
    setOption("others", kind);
    $("others").querySelector(":checked").focus();
  }, { C: "computer", P: "people" });
}

/** The next game of the carousel, [by] 1 or -1. */
function turnGame(by) {
  pickGame(games[(games.indexOf(game) + by + games.length) % games.length]);
  const from = matchMedia("(prefers-reduced-motion: reduce)").matches ? 0 : 40 * by;
  $("game").animate([{ transform: `translateX(${from}px)`, opacity: from ? 0.5 : 1 }, { transform: "none", opacity: 1 }], { duration: 220, easing: "ease-out" });
}

function pickGame(next) {
  game = next;
  localStorage.setItem(GAME_KEY, game.id);
  buildMenu();
  showBackdrop();
}

/** The chosen game's board on its card in the menu; the other cards have only the page behind them, as in the apps. */
function showBackdrop() {
  if (!gl.ready()) return;
  document.querySelector(".backdrop")?.remove();
  backdrop = null;
  if (atMenu) backdrop = game.backdrop($("preview")); else gl.hide();
  layout();
}

/** The play card for the chosen mode; [tapped] is the option its hint line explains. */
function paintMenu(tapped = game.options[0]?.key) {
  const online = mode === "online", kinds = seatsHere(), alone = kinds.lastIndexOf("P") === 0;
  $("tagline").textContent = online ? t.onlineDetail : alone ? t.computerDetail : game.passing ?? (game.seats.max > 2 ? t.passMany : t.passDetail);
  $("level-field").hidden = online || !kinds.includes("C");
  $("start").hidden = online;
  for (const id of ["create", "to-join"]) $(id).hidden = !online;
  $("seat-field").hidden = online;
  if ($("field-players")) $("field-players").hidden = !online;
  paintSeats();
  const fixed = rulesFor(playersNow());
  for (const chip of $("options").children) {
    const key = chip.id.slice("option-".length);
    chip.setAttribute("aria-pressed", String(fixed[key]));
    chip.disabled = !(game.fix?.({ ...options, [key]: true }, playersNow())[key] ?? true); // Not with this many players.
    chip.hidden = !online && ROOM_OPTIONS.some((option) => option.key === key);
  }
  $("options").hidden = [...$("options").children].every((chip) => chip.hidden);
  const all = [...game.options, ...(online ? ROOM_OPTIONS : [])];
  const about = all.find(({ key }) => key === tapped) ?? all[0];
  $("option-hint").textContent = about ? about.hint(fixed[about.key]) : game.about;
}

/** The player's level and stars, looks on the board and reactions, after any change. */
function paintPlayer() {
  const player = user && stars.player();
  $("mine").hidden = !player;
  if (gl.ready()) for (const one of games) one.dress(player);
  buildEmotes($("emotes"), player?.emotes() ?? rules.emotes(), (id) => { link?.emote(id); showPicker(false); });
  paintFace($("account-face"), myAvatar(), player?.frame);
  if (!player) return;
  $("to-progress").replaceChildren(make("b", { textContent: text("progress_level_short", player.level) }), make("span", { className: "icon", innerHTML: icons.star }), String(player.stars));
  $("to-progress").classList.toggle("ready", player.missions(stars.today()).some((goal) => goal.count >= goal.target && !goal.done));
  $("to-progress").setAttribute("aria-label", `${text("progress_title")} · ${text("progress_level_short", player.level)} · ★ ${player.stars}`);
  panel.refresh();
}

function openRules() {
  // A room's rules are its host's.
  const playing = (table ? link : room?.link)?.playing;
  const words = game.rules(playing ? { ...standard(), ...game.unsaid, ...playing } : rulesFor(playersNow()));
  $("rules-list").replaceChildren(...words.map((rule) => make("li", { textContent: rule })));
  $("rules").show();
}
$("name").value = localStorage.getItem(NAME_KEY) ?? "";

let playedSeats; // of the last game on this page
let playedBots = []; // Its computers' names, kept when it is played again.
let atMenu = false; // the game's board is on the menu's card

/** Shows one card, or none. */
function card(name) {
  for (const id of CARDS) $(id).hidden = id !== name;
  const moved = atMenu !== (name === "menu");
  atMenu = name === "menu";
  if (name !== "result") $("confetti").hidden = true;
  if (moved && name && !view) showBackdrop();
  if (name !== "dice") { die.stop(); clearTimeout(calling); }
  if (name !== "panel") panel.close();
  if (name !== "profile") profile.close();
  if (name !== "cups") cups.close();
  cups.strip(name === "menu" && member(), openCups);
  if (name !== "room") loading.stop();
  paintInvite();
}

// —— Board ——

try {
  gl.openCanvas($("board"));
} catch (error) {
  console.error(error);
  $("no-webgl").textContent = t.noWebgl;
  for (const id of ["start", "create", "search", "to-join", "join-go"]) $(id).disabled = true;
  $("join-error").textContent = t.noWebgl;
}

/** Upright phones get the whole stage of a wide game turned on its side, as in the apps. */
function layout() {
  const stage = $("stage"), playing = stage.classList.contains("playing");
  // Typing on a turned stage is awkward, so forms stay upright; so does the keyboard's resize.
  const tall = innerHeight > innerWidth, turned = tall && playing && game.turned;
  // The browser lays its keyboard over the page, and may push the page up for it.
  const seen = playing && game.typing ? visualViewport : null;
  const width = turned ? innerHeight : innerWidth;
  const height = turned ? innerWidth : seen?.height ?? innerHeight;
  stage.style.top = `${seen?.offsetTop ?? 0}px`;
  stage.classList.toggle("turned", turned);
  stage.classList.toggle("tall", height > width);
  stage.style.width = `${width}px`;
  stage.style.height = `${height}px`;
  if (view) view.layout(width, height); else backdrop?.($("preview").clientWidth, $("preview").clientHeight);
}
addEventListener("resize", layout);
for (const type of ["resize", "scroll"]) visualViewport?.addEventListener(type, layout);

const nameOf = (seat) => (seat === link.me && !link.shared ? t.you : link.nameOf(seat));
const avatarOf = (seat) => (link.isBot(seat) && !room ? BOT_AVATAR : link.avatarOf(seat));
const myLoadout = () => stars.player()?.loadout() ?? null;
const myAvatar = () => (user ? rules.wireAvatar(user.avatar ?? null, user.id ?? "", user.picture ?? null) ?? null : null);

/** What a game's view may use of this page. */
const ui = {
  get link() { return link; },
  get table() { return table; },
  get busy() { return busy; },
  get seconds() { return seconds; },
  get notice() { return notice; },
  get online() { return !!room; },
  /** Online rooms only: this page may point at the board for the others. */
  get canPoint() { return !!room; },
  point: (spot) => { if (room) link.point(spot); },
  /** The computer's level in a game on this page, or "". */
  get level() { return link.level ?? ""; },
  name: nameOf,
  avatar: avatarOf,
  /** Plays what [move] does, if it may. */
  act,
  leave: () => leaveTable(),
  /** The view let the next seat go on. */
  resume: () => { if (table && !busy) idle(); },
  /** Waits; never resolves once the game was left, so nothing runs after it. */
  wait(ms) {
    const { signal } = run;
    return new Promise((resolve) => {
      const id = setTimeout(() => { if (!signal.aborted) resolve(); }, ms);
      signal.addEventListener("abort", () => clearTimeout(id), { once: true });
    });
  },
  /** Tells screen readers [words], once; a notice goes first. */
  say(words) {
    const say = notice.replace(/ \d+$/, "") || words;
    if ($("live").textContent !== say) $("live").textContent = say;
  },
  /** The link dots of [seat]; this page's own link has none. */
  paintLink(el, seat) {
    el.hidden = !room || seat === link.me || link.isBot(seat);
    if (room) el.dataset.bars = link.linkBars(seat);
  },
  stage: $("stage"), hud: $("hud"), head: $("head"), body: $("table"), tools: $("tools"),
  react: $("react"), autopilot: $("autopilot"), hint: $("hint"),
};

/** What is on screen now, the shared controls included. */
function paint() {
  view.paint();
  $("react").hidden = !room;
  // Also while the others play, as in the apps: a turn on autopilot is over before anyone could tap.
  $("autopilot").hidden = !auto.size || table.finished;
  paintRing($("dice-timer"), table.opening ? seconds : 0, TURN_S);
}

// —— Game ——

/** Puts [next]'s board on the page and follows it until [endGame]. */
function begin(next) {
  run = new AbortController();
  link = next;
  table = next.table;
  if (game.id !== next.game) { game = gameOf(next.game); buildMenu(); }
  busy = null;
  auto.clear();
  turnClock = hostClock = null;
  notice = "";
  card(null);
  $("hud").hidden = false;
  document.title = `${panel.gameTitle(game.id)} · Krida`; // Only while a table is open.
  $("stage").classList.add("playing");
  inbox.status(true);
  audio.setMusic(game.id);
  view = game.open(ui);
  layout();
  paint();
  link.onUpdate = drain;
  link.onClaim = (seat, id, target) => { if (table) view.claim?.(seat, id, target); };
  drain();
}

function endGame() {
  run?.abort();
  run = null;
  stopTimer();
  stopHost();
  if (link) link.onUpdate = link.onClaim = null;
  for (const id of ["rules", "leave"]) $(id).close();
  showPicker(false);
  showSounds(false);
  if (view) {
    // The shared controls outlive the game's part of the page.
    $("hud").append($("react"), $("autopilot"));
    $("hint").hidden = true;
    view.close();
    for (const id of ["head", "table"]) $(id).replaceChildren();
  }
  forgetEnd();
  clearPoints();
  view = link = table = busy = null;
  unrewarded = false;
  inbox.status(false);
  $("hud").hidden = true;
  document.title = "Krida";
  $("stage").classList.remove("playing");
  layout();
}

/** Animates waiting snapshots one by one, then hands the turn on. */
async function drain() {
  if (busy) return;
  const step = table.next();
  if (!step) return idle();
  stopTimer();
  stopHost();
  if (room?.host || room?.link.connected) { room.lostAt = 0; notice = ""; }
  busy = { seat: step.seat };
  if (step.die && !view.throwsDie) {
    table.settle();
    paint();
    showDice(step.seat, step.die);
    await ui.wait(THROW_MS);
    audio.play("die");
    audio.say(`die_${step.die}`);
    showDice(step.seat, step.die, true);
    await ui.wait(table.opening ? 0 : LANDED_MS);
  } else await view.play(step);
  if (!table.opening && !$("dice").hidden) card(null);
  if (!table.finished && ended) { // The host started again.
    forgetEnd();
    card(null);
  }
  busy = null;
  drain();
}

/** The board is still: whoever is next may act. */
function idle() {
  if (table.turnSeconds && (table.canAct || table.ticks)) startTimer(); else stopTimer();
  paint();
  if (table.finished) return finish();
  unrewarded = true;
  if (table.opening && !view.throwsDie) showDice(); else view.idle?.();
  const ms = table.hostWait, key = `${table.hostKey} ${ms}`;
  if (ms < 0) return stopHost();
  if (key === hostKey) return; // Someone dropped or came back; the clock goes on.
  stopHost();
  hostKey = key;
  hostClock = countTo(hostClock, key, ms);
  const playing = table;
  hostTimer = setTimeout(() => { hostKey = ""; if (table === playing && !busy) playing.hostAct(); if (table === playing && !busy && playing.hostGoesOn) idle(); }, hostClock.end - performance.now());
}

/** [clock] if it is for [key], or a new one of [ms]. */
const countTo = (clock, key, ms) => (clock?.key === key ? clock : { key, end: performance.now() + ms });

function stopHost() {
  clearTimeout(hostTimer);
  hostKey = "";
}

/** Does [move] for the seat in turn, unless it is refused. */
function act(move) {
  if (busy || !table || !move()) return;
  if (!table.ticks) stopTimer();
  $("dice-throw").disabled = true;
  if (!busy) paint();
}

/** The apps' time limit for a turn, on this page too when nobody else waits. */
function startTimer() {
  const key = table.clockKey;
  if (timer && timerKey === key) return;
  stopTimer();
  timerKey = key;
  const seat = table.turn;
  if (auto.has(seat) && !table.unhurried) { timer = setTimeout(() => act(() => table.timeOut(true)), AUTO_MS); return; }
  turnClock = countTo(turnClock, key, table.turnSeconds * 1000);
  const left = Math.ceil((turnClock.end - performance.now()) / 1000);
  if (left <= 0 && !table.canAct) return; // Someone else's time is up; their page or the host says so.
  seconds = Math.max(left, 1);
  timer = setInterval(() => {
    if (view.holding) { turnClock.end += 1000; return; }
    seconds -= 1;
    view.tick?.(seconds);
    if (seconds > 0) return paint();
    stopTimer();
    if (!table.canAct) return paint();
    if (table.autopilot) auto.add(seat);
    act(() => table.timeOut(false));
  }, 1000);
}

function stopTimer() {
  clearInterval(timer);
  timer = seconds = 0;
}

$("autopilot-on").textContent = t.autopilot;
$("autopilot-off").textContent = t.autopilotOff;

/** Any touch gives the turns back to the player; the button is there to say so, and for the keyboard. */
function takeOver() {
  if (!auto.size) return;
  auto.clear();
  $("autopilot").hidden = true;
  turnClock = null;
  stopTimer();
  if (table && !busy) idle();
}
addEventListener("pointerdown", takeOver, true);
$("autopilot").addEventListener("click", takeOver);

function finish() {
  const places = [...table.places()], { me, shared } = link;
  const draw = !view.sharesWin && places.every((place) => place === 1), won = !draw && places[me] === 1;
  if (!ended) {
    // Only a game played here counts, not a finished one a reload finds again.
    const fresh = unrewarded, mine = fresh && !shared;
    unrewarded = false;
    ended = { note: mine ? records.finish(game.id, { place: draw ? null : places[me], won, ...view.record?.(me) }) : null };
    audio.play(won || draw || shared ? "win" : "lose");
    if (view.saysResult) { /* It did. */ } else if (draw) audio.say("draw"); else if (!shared) audio.say(won ? "win" : "lose");
    $("result-reward").textContent = $("result-ranked").textContent = "";
    if (mine) reward(won, places);
    if (fresh && !draw) playFinale(places);
  }
  if (finale) return;
  if ($("result").hidden) card("result");
  const { note } = ended;
  $("result").classList.toggle("won", won);
  $("confetti").hidden = !won;
  $("result-mark").innerHTML = draw ? "=" : icons.trophy;
  $("result-title").textContent = view.heading?.() || (draw ? t.draw : won && !shared ? t.win : t.wins(nameOf(places.indexOf(1))));
  $("result-detail").textContent = [view.detail(), note?.best && text("result_new_best")].filter(Boolean).join(" · ");
  $("result-record").textContent = !note ? "" : !won && note.place > 1 ? text("result_best_place", note.place < 4 ? text(`result_place_${note.place}`) : text("result_place_n", note.place))
    : note.wins ? text("result_wins_so_far", note.wins) : "";
  $("result-score").replaceChildren(...(view.score ? [view.score()] : []));
  $("result-places").replaceChildren(...(view.score || places.length < 3 ? [] : places.map((place, seat) => ({ place, seat })).sort((a, b) => a.place - b.place).map(({ place, seat }) =>
    make("li", {}, make("b", { textContent: place }), face(avatarOf(seat), link.frameOf(seat)), make("span", { textContent: nameOf(seat) }), make("small", { textContent: view.best?.(seat) ?? "" })))));
  $("result-note").textContent = !room || room.host ? "" : room.over || !link.connected ? t.lost : room.cup ? "" : t.waitAgain;
  $("again").hidden = !!room && (!room.host || !!room.cup); // A cup table is played once.
  $("to-menu").textContent = room ? t.leaveRoom : t.menu;
}

/** The best three or four of the game, in the apps' finale; the result card follows. */
function playFinale(places) {
  try {
    const { me, shared } = link;
    const mine = (seat) => !shared && seat === me;
    const order = places.map((_, seat) => seat).sort((a, b) => places[a] - places[b] || (view.record?.(b).score ?? 0) - (view.record?.(a).score ?? 0) || mine(b) - mine(a));
    const winners = places.filter((place) => place === 1).length;
    const { banner, entries } = view.champions?.() ?? {
      banner: winners > 1 ? text("penyusup_shared_win") : mine(order[0]) ? text("finale_you_win") : text("finale_wins", link.nameOf(order[0])),
      entries: order.slice(0, game.seats.max > 4 ? 3 : 4).map((seat) => ({ name: link.nameOf(seat), color: view.colorOf?.(seat) ?? COLORS[seat], mine: mine(seat) })),
    };
    const hud = $("hud"), canvas = document.querySelector("#stage > #board");
    finale = new Finale($("stage"), canvas ? [hud, canvas] : [hud], entries, banner, () => { finale = null; if (table?.finished) finish(); });
    ui.say(banner);
  } catch { finale = null; } // No second WebGL canvas, say: straight to the result.
}

function forgetEnd() {
  finale?.close();
  finale = ended = null;
}

/** Counts the finished game: XP and stars as in the apps, and the rating of a ranked room. */
function reward(won, places) {
  const got = user && stars.finish(game.id, won, !!room);
  if (got) {
    $("result-reward").textContent = [`+${got.xp} XP`, got.stars && `+${got.stars} ★`, got.missionReady && text("progress_mission_chip", rules.missionStars),
      got.level && text("progress_level_up", got.level)].filter(Boolean).join(" · ");
  }
  if (room?.cup) reportCup(room, cupReport(game.id, link.me, places));
  if (room?.ranked) report(room, rankedReport(game.id, room.code, link.me, places));
}

/** Tells the relay who won; it rates the game once both seats said the same. */
async function report(here, body) {
  // One rating per room, and none once a computer took over a seat.
  const counts = !here.reported && !here.link.names().some((_, seat) => here.link.isBot(seat));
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

/** Tells the relay who won a cup table, until every seat has said the same. */
async function reportCup(here, body) {
  if (here.reported) return;
  here.reported = true;
  saveSeat(here);
  const game = run;
  const say = (words) => { if (run === game && table?.finished) $("result-ranked").textContent = words; };
  say(text("cups_match_pending"));
  for (let i = 0; i < REPORTS; i++) {
    if (i) await new Promise((done) => setTimeout(done, REPORT_MS));
    const answer = await account.call("POST", `/v1/cups/matches/${encodeURIComponent(here.cup.matchId)}/report`, body);
    const { status, winnerId } = answer.status === 200 ? JSON.parse(answer.body) : { status: "pending" };
    if (status === "void") return say(text("cups_match_void"));
    if (status === "done") return say(text(winnerId === user?.id ? "cups_match_win" : "cups_match_loss"));
  }
}

// —— Dice-off ——

const die = new Die($("die"));
let thrown = "";   // the last throw's line, kept above the next call
let calling = 0, called = "";

/** The dice-off card, as the apps': [seat]'s throw of [face] in the air or [landed], or a call to throw. */
function showDice(seat = -1, face = 0, landed = false) {
  const rounds = table.rounds(), count = rounds.flat().filter((f) => f > 0).length;
  const local = link.isLocal(table.turn), mine = local && !link.shared, name = nameOf(table.turn);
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
  if (here.host || !here.link?.token) return;
  localStorage.setItem(SEAT_KEY, JSON.stringify({ code: here.code, token: here.link.token, at: Date.now(), ranked: here.ranked, reported: here.reported, cup: here.cup }));
}

const CODE_LETTERS = 6;

/** Finding a room or typing a code, as in the apps. Without Plus it is for the invited room only: nothing to find or type. */
function openJoin(code = "") {
  const free = member();
  $("join").classList.toggle("single", !free);
  $("find").hidden = $("code-field").hidden = $("join-cancel").hidden = !free;
  $("name-field").hidden = $("join-account").hidden = !!user;
  $("join-place").textContent = free ? panel.gameTitle(game.id) : t.roomTitle;
  $("join-title").textContent = free ? text("room_have_code") : t.invited(code);
  $("join-detail").textContent = free ? text("room_join_code_detail") : user ? t.invitedPlayer : t.invitedDetail;
  $("code").value = code;
  if (gl.ready()) $("join-error").textContent = "";
  paintRanks();
  paintCode();
  card("join");
  (free && !code ? $("code") : user ? $("join-go") : $("name")).focus();
}

/** Casual or ranked, for the player search. */
function paintRanks() {
  segments($("ranks"), "rank", [[false, text("room_casual")], [true, text("room_ranked")]], !!options.ranked, (ranked) => {
    setOption("ranked", ranked);
    paintRanks();
    $("ranks").querySelector(":checked").focus();
  });
  $("rank-hint").textContent = text(options.ranked ? "room_ranked_detail" : "match_fallback_hint");
}

/** [code] as one box per letter. */
const letters = (code) => [...code.padEnd(CODE_LETTERS)].map((letter) => make("span", { textContent: letter.trim() }));

/** The typed code; a pasted invite link becomes its code. */
function paintCode() {
  const typed = $("code").value;
  const code = $("code").value = rules.parseRoom(typed) ?? typed.toUpperCase().replace(/[^A-Z0-9]/g, "").slice(0, CODE_LETTERS);
  const valid = !member() || !!rules.parseRoom(code);
  $("code-boxes").replaceChildren(...letters(code));
  $("code-boxes").children[Math.min(code.length, CODE_LETTERS - 1)].className = "next";
  $("join-go").disabled = !valid || !gl.ready();
  $("join-hint").textContent = valid ? "" : code.length < CODE_LETTERS ? text("online_join_needs_code") : t.badCode;
}

function joinRoom(code, name, reservation = "", inviteId = null, cup = null) {
  const saved = savedSeat(), seat = saved?.code === code ? saved : null;
  const here = room = { code, name, socket: null, link: null, ticker: 0, lostAt: 0, over: false, ranked: !!seat?.ranked, reported: !!seat?.reported, cup: cup ?? seat?.cup };
  const mine = (run) => (...args) => { if (room === here) run(...args); };
  here.link = new WebRoom(name, APPLE, seat?.token ?? null, myAvatar(), myLoadout(), inviteId,
    (bytes) => here.socket.send(bytes), mine(onRoomEvent));
  here.link.onUpdate = mine(() => begin(here.link)); // The first state starts the board.
  here.socket = new RelaySocket(`${relay}/v1/rooms/${code}?role=guest${reservation && `&reservation=${reservation}`}`, {
    connected: () => here.link.hostConnected(),
    lost: () => here.link.hostLost(),
    data: (bytes) => here.link.message(bytes),
    closed: mine(onRoomClosed),
    // A reservation from the player search works once.
    open: () => { here.socket.url = here.socket.url.replace(/&reservation=.*/, ""); },
  });
  here.ticker = setInterval(() => { here.link.tick(); countDown(); }, 1000);
  history.replaceState(null, "", withRoom(code));
  showStatus(t.connecting, "");
}

/** Sits down at a cup's table: a private room with the standard rules, for the players the relay drew. */
function playCup(cup) {
  audio.startAudio();
  if (game.id !== cup.game) { game = gameOf(cup.game); buildMenu(); }
  if (cup.role === "host") hostRoom(cup.code, null, cup); else joinRoom(cup.code, user.name || t.player, "", null, cup);
}

/** Opens a room with this page as its host. [found]: a room the player search asked for; [cup]: a cup's table. */
function hostRoom(code = rules.newRoom(), found = null, cup = null) {
  if (!member()) return showGate();
  const name = user.name || t.player, seats = cup?.seats ?? found?.seats ?? options.players;
  const here = room = { code, name, host: true, found, seats, socket: null, link: null, ticker: 0, lostAt: 0, over: false, open: false, ranked: !cup && options.ranked, reported: false, cup, sent: new Map() };
  const mine = (run) => (...args) => { if (room === here) run(...args); };
  here.playing = found || cup ? standard() : rulesFor(seats);
  here.link = new WebHost(game.id, JSON.stringify(here.playing), seats, name, APPLE, myAvatar(), myLoadout(), code, here.ranked,
    (peer, bytes) => here.socket?.send(bytes, peer), mine(onHostEvent));
  here.link.playing = here.playing;
  here.link.onUpdate = mine(() => begin(here.link));
  const kept = cup && `krida.table.${code}`; // A cup's code can't change, and the relay holds it for the key that opened it.
  const key = here.key = kept && sessionStorage.getItem(kept) || crypto.randomUUID().replaceAll("-", "");
  if (kept) sessionStorage.setItem(kept, key);
  const isPublic = !found && !cup && options.publicRoom ? 1 : 0;
  let settle = 0;
  here.socket = new RelaySocket(`${relay}/v1/rooms/${code}?role=host&key=${key}&game=${game.id}&seats=${seats}&public=${isPublic}&ranked=${here.ranked ? 1 : 0}`, {
    open: mine(() => {
      tellSeats(here);
      if (here.open) settle = setTimeout(mine(() => { here.link.linkSettled(); here.lostAt = 0; notice = ""; onHostEvent("players"); }), RESUME_SETTLE_MS);
      here.open = true;
      found?.ready();
      showLobby();
    }),
    connected: (peer) => here.link.joined(peer),
    lost: (peer) => {
      if (peer !== undefined) return here.link.gone(peer);
      clearTimeout(settle);
      if (!here.open || here.lostAt) return;
      here.link.linkLost();
      here.lostAt = performance.now();
      mine(() => { notice = t.reconnecting; if (table) paint(); else showLobby(); })();
    },
    data: (bytes, peer) => here.link.message(peer, bytes),
    closed: mine(() => (table?.finished && !busy ? (here.over = true, finish()) : failRoom(t.hostLost, t.hostLostDetail, { retry: true }))),
  });
  here.ticker = setInterval(() => { here.link.tick(); countDown(); }, 1000);
  showLobby();
}

/** Tells the relay how full the room is, for the player search. */
function tellSeats(here) {
  here.socket?.status(here.link.names().filter((_, seat) => here.link.isBot(seat)).length, here.link.started);
}

/** The waiting room of a host or a guest: the code or "you're in" beside the seats. */
function showLobby() {
  if (!room || table) return;
  const { link: here, host } = room;
  if (host && (!room.open || room.lostAt)) return showStatus(room.open ? t.reconnecting : t.creating, "");
  if (room.found) return showStatus(t.found, t.foundDetail);
  const focused = document.activeElement?.id;
  const count = here.names().length, seats = Math.max(host ? room.seats : here.capacity, count), full = count >= seats;
  const bots = !!host && seats > 2 && !room.ranked && !room.cup;
  if (full) room.friends = null; // Nobody left to invite.
  const asking = !!room.friends;
  $("room").classList.remove("single");
  $("lobby").hidden = false;
  $("status").hidden = true;
  loading.stop();
  $("room-place").textContent = panel.gameTitle(game.id);
  $("room").querySelector(".online").textContent = host ? text("online_subtitle") : text("nearby_room_host", room.code, here.nameOf(0));
  $("room-back").setAttribute("aria-label", text("nearby_leave_room"));
  $("invite").hidden = !host;
  $("joined").hidden = !!host;
  if (host) {
    $("room-kind").textContent = [text(room.cup ? "cups_title" : options.publicRoom ? "room_public" : "room_private"), room.ranked && text("room_ranked")].filter(Boolean).join(" · ");
    if ($("room-code").dataset.code !== room.code) {
      $("room-code").dataset.code = room.code;
      $("room-code").replaceChildren(...letters(room.code));
      $("room-code").setAttribute("aria-label", [...room.code].join(" "));
      $("qr").innerHTML = qrSvg(rules.shareUrl(room.code));
    }
  } else {
    const color = game.colors ? here.colorOf(here.me) : -1;
    $("joined-detail").textContent = `${text("nearby_joined_waiting")}\n${color < 0 ? text("nearby_joined_seat", here.me + 1) : text("nearby_joined_seat_pawn", here.me + 1, colorName(color).toLowerCase())}`;
  }
  $("people-head").hidden = asking;
  $("friends-head").hidden = !asking;
  $("room-count").textContent = text("nearby_players_title", count, seats);
  $("room-playing").textContent = [game.lobby(here.playing ?? {}), !host && room.ranked && text("room_ranked")].filter(Boolean).join(" · ");
  $("room-hint").textContent = text(!host ? "nearby_hint_guest" : full ? "nearby_hint_full" : here.canStart ? "nearby_hint_empty_seats" : bots ? "nearby_hint_wait_or_computer" : "nearby_hint_wait");
  $("ask").hidden = !host || full || !!room.cup;
  $("room-start").hidden = !host;
  $("room-start").disabled = !here.canStart;
  $("room-quit").hidden = !!host;
  $("friends-open").textContent = t.openSeats(seats - count);
  $("room-players").hidden = asking;
  $("room-players").replaceChildren(...[...Array(seats).keys()].map((seat) => (seat < count ? takenSeat(seat, bots) : emptySeat(seat, bots))));
  paintColors(!asking);
  paintAsk();
  card("room");
  if (focused && document.activeElement?.id !== focused) $(focused)?.focus(); // The seats were drawn anew.
}

const colorName = (color) => text(`ular_player_${["red", "blue", "green", "yellow"][color]}`);

/** A player's seat; the host can send a computer away. */
function takenSeat(seat, bots) {
  const { link: here, host } = room, me = seat === here.me, bot = here.isBot(seat), color = game.colors ? here.colorOf(seat) : -1;
  const pawn = color < 0 ? "" : text("nearby_seat_pawn", colorName(color).toLowerCase());
  const about = [!seat && text("nearby_seat_host"), me ? t.here : bot && !pawn ? t.bot : pawn].filter(Boolean).join(" · ");
  const name = here.nameOf(seat);
  const row = make("li", { className: me ? "me" : "" }, face(here.avatarOf(seat), here.frameOf(seat)),
    make("span", {}, make("b", { textContent: me ? text("nearby_you", name) : name }), make("small", { textContent: about || text("nearby_seat_joined") })));
  if (bot && host && bots) {
    const button = make("button", { type: "button", id: `seat-${seat}`, className: "remove", innerHTML: icons.close, onclick: () => here.removeBot(seat) });
    button.setAttribute("aria-label", text("nearby_remove_computer", seat + 1));
    row.append(button);
  }
  return row;
}

/** A free seat, which the host can give to a computer. */
function emptySeat(seat, bots) {
  const row = make("li", { className: "empty" }, make("i", { textContent: seat + 1 }));
  if (!bots) row.append(make("small", { textContent: text("nearby_waiting_friend") }));
  else {
    const button = make("button", { type: "button", id: `seat-${seat}`, className: "add", onclick: () => addBot(room) }, make("span", { className: "icon", innerHTML: icons.add }), text("nearby_add_computer"));
    button.setAttribute("aria-label", text("nearby_add_computer_label", seat + 1));
    row.append(button);
  }
  return row;
}

/** The host's friends with an Invite button in place of the seats, or who has yet to answer under them. */
function paintAsk() {
  const here = room, now = performance.now();
  const joined = here.host ? here.link.joinedInvites() : [];
  const waits = (sent) => sent && sent.until > now && !joined.includes(sent.id);
  const waiting = here.friends ? [] : [...here.sent?.values() ?? []].filter(waits).map(({ name }) => name);
  $("room-invited").textContent = waiting.length ? text("invite_waiting", waiting.join(", ")) : "";
  $("room-friends").replaceChildren(...(here.friends ?? []).map((friend) => {
    const sent = here.sent.get(friend.id), name = friend.name || t.player;
    const row = make("li", {}, face(friend.avatar), make("span", {}, make("b", { textContent: name })));
    if (sent && joined.includes(sent.id) || waits(sent)) {
      row.append(make("small", { textContent: text(joined.includes(sent.id) ? "invite_joined" : "invite_sent") }));
      return row;
    }
    const button = make("button", { type: "button", className: "primary", textContent: text("invite_action") });
    button.setAttribute("aria-label", `${text("invite_action")} ${name}`);
    button.onclick = async () => {
      button.disabled = true;
      $("room-note").textContent = "";
      const done = await friends.invite(friend.id, here.code, here.key);
      if (room !== here || table) return;
      if (done) {
        here.sent.set(friend.id, { ...done, name });
        setTimeout(() => { if (room === here && !table) paintAsk(); }, done.until - performance.now());
      } else $("room-note").textContent = text("invite_failed");
      paintAsk();
    };
    row.append(button);
    return row;
  }));
}

async function askFriends() {
  const here = room;
  $("ask").disabled = true;
  $("room-note").textContent = "";
  const found = await friends.list();
  $("ask").disabled = false;
  if (room !== here || table) return;
  if (!found?.friends.length) { $("room-note").textContent = text(found ? "invite_no_friends" : "account_failed"); return; }
  here.friends = found.friends;
  showLobby();
  if (here.friends) $("friends-back").focus();
}

function onHostEvent(type, detail) {
  if (type === "emote") return showEmote(detail);
  if (type === "point") return showTap(detail);
  const here = room;
  if (!here.link || type !== "players") return; // Also said while the room is being made.
  if (here.link.started) return table && !busy && idle();
  tellSeats(here);
  if (here.found && here.link.names().length >= here.found.humans) {
    while (here.link.names().length < here.seats && addBot(here));
    return startHosted();
  }
  showLobby();
}

function addBot(here) {
  const { found } = here;
  here.found = null; // Not started from inside its own event.
  const added = here.link.addBot(rules.botNames(1, here.link.names())[0], level);
  here.found = found;
  return added;
}

function startHosted() {
  if (!room?.host || !room.link.canStart || room.link.started) return;
  audio.startAudio();
  room.socket.status(0, true);
  room.link.start();
}

/** Looks for other players online; the game then runs in a room one of them hosts. */
function findPlayer() {
  if (!member()) return showGate();
  room = null;
  audio.startAudio();
  const { usual } = game.seats;
  const here = search = new Search(relay, game.id, usual, options.ranked, {
    queue: (event) => { if (!room) showQueue(event); },
    host: (code, { humans, seats }) => hostRoom(code, Object.assign(here, { humans, seats })),
    guest: (code, reservation) => { search = null; joinRoom(code, user.name || t.player, reservation); },
    matched: () => { // Hosting: the others are on the way.
      search = null;
      const waiting = room;
      setTimeout(() => { if (room === waiting && !waiting.link.started) failSearch(); }, FOUND_WAIT_MS);
    },
    // A ranked search ends by itself: computers do not play for rank.
    nobody: () => { search = null; showStatus(t.alone, t.nobodyDetail, { retry: true, solo: true }); },
    failed: failSearch,
  });
  showStatus(t.searching, t.searchingDetail);
}

/** How the search goes; after 20 s the players found may start without a full table. */
function showQueue({ humans, target, offer, agreedHumans = 0, agreed = 0, acceptedHumans, accepted, voteRemaining, restart }) {
  const found = target > 2 ? text("match_search_detail", humans, target) : "";
  if (!offer || (target === 2 && humans > 1)) {
    const why = restart ? text(`match_restart_${restart}`) : found ? `${found} · ${t.searchingDetail}` : t.searchingDetail;
    return showStatus(t.searching, why);
  }
  if (humans < 2) return showStatus(t.alone, t.aloneDetail, { solo: true });
  showStatus(text("match_offer_title"), text("match_offer_detail", humans, target, target - humans) + (voteRemaining ? ` ${voteRemaining}` : ""), { vote: true });
  const label = (name, votes, mine) => `${name} · ${text(mine ? "match_your_vote" : "match_votes", votes, humans)}`;
  $("vote-humans").textContent = label(text("match_play_humans", humans), agreedHumans, acceptedHumans);
  $("vote-bots").textContent = label(text("match_play_bots"), agreed, accepted);
  $("vote-humans").setAttribute("aria-pressed", String(!!acceptedHumans));
  $("vote-bots").setAttribute("aria-pressed", String(!!accepted));
  $("vote-bots").hidden = options.ranked;
}

function failSearch() {
  search?.close();
  search = null;
  shutRoom();
  room = null;
  showStatus(t.searchFailed, t.searchFailedDetail, { retry: true });
}

function showEmote(detail) {
  const [seat, id] = detail.split(":");
  if (table) bubble(view.bubble(Number(seat)), nameOf(Number(seat)), id);
}

function showTap(detail) {
  const [seat, spot] = detail.split(":").map(Number);
  if (table && view.at) showPoint(link, seat, spot, (place) => view.at(place), nameOf(seat));
}

function withRoom(code) {
  const url = new URL(location.href);
  if (code) url.searchParams.set("room", code); else url.searchParams.delete("room");
  return url;
}

/** One card on what is going on, or why it stopped ([retry], [app], [signIn]), with the ways on. */
function showStatus(title, detail, { retry = false, app = false, solo = false, signIn = false, vote = false } = {}) {
  const failed = retry || app || signIn;
  $("room").classList.add("single");
  $("lobby").hidden = true;
  $("status").hidden = false;
  $("room-note").textContent = "";
  $("room-place").textContent = panel.gameTitle(game.id);
  $("room").querySelector(".online").textContent = text("online_subtitle");
  $("room-title").textContent = title;
  $("room-detail").textContent = detail;
  $("loading").hidden = failed;
  $("status").querySelector(".mark").hidden = !failed;
  $("status-code").hidden = !room || !!room.found;
  $("status-code").firstChild.textContent = text("nearby_code");
  $("status-code").lastChild.textContent = room?.code ?? "";
  $("vote").hidden = !vote;
  $("room-leave").textContent = failed ? t.panelBack : t.cancel;
  $("room-back").setAttribute("aria-label", $("room-leave").textContent);
  $("room-solo").hidden = !solo;
  $("room-retry").hidden = !retry;
  $("room-app").hidden = !app;
  $("room-account").hidden = !signIn;
  if (app) $("room-app").href = `krida://join?room=${room.code}`;
  card("room");
  if (failed) loading.stop(); else loading.start();
}

/** The pawn colors in a waiting room; one that another person has can't be taken, a computer gives its own. */
function paintColors(shown) {
  const here = room.link, mine = shown && game.colors ? here.colorOf(here.me) : -1;
  $("room-colors").hidden = mine < 0;
  if (mine < 0) return;
  $("room-colors").lastChild.replaceChildren(...game.colors.map((color, i) => {
    const seat = here.names().findIndex((_, seat) => seat !== here.me && here.colorOf(seat) === i), bot = seat >= 0 && here.isBot(seat);
    const button = make("button", { type: "button", id: `color-${i}`, disabled: seat >= 0 && !bot, onclick: () => { if (i !== mine) here.pickColor(i); } });
    if (i === mine) button.innerHTML = icons.check; else if (bot) button.innerHTML = icons.computer; else if (seat >= 0) button.textContent = seat + 1;
    button.style.setProperty("--seat", color);
    button.setAttribute("aria-label", i === mine ? colorName(i) : bot ? text("nearby_color_switch_computer", colorName(i)) : seat >= 0 ? text("nearby_color_taken", colorName(i), seat + 1) : colorName(i));
    button.setAttribute("aria-pressed", String(i === mine));
    return button;
  }));
}

function onRoomEvent(type, detail) {
  if (type === "lobby") {
    room.ranked = room.link.ranked;
    if (game.id !== room.link.game) { game = gameOf(room.link.game); buildMenu(); }
    room.link.playing = JSON.parse(room.link.options ?? "{}") ?? {};
  }
  saveSeat(room);
  switch (type) {
    case "lobby":
      room.lostAt = 0;
      if (room.ranked && !user) return failRoom(t.ranked, t.rankedDetail, { signIn: true });
      return showLobby();
    case "emote": return showEmote(detail);
    case "point": return showTap(detail);
    case "rejected": {
      const key = ["full", "started", "version"].includes(detail) ? detail : "rejected";
      return failRoom(t[key], t[`${key}Detail`], { retry: true });
    }
    case "game": return failRoom(t.otherGame, t.otherGameDetail, { app: true });
    case "lost":
      room.lostAt = performance.now();
      stopTimer();
      if (!table) showStatus(t.connecting, "");
      return countDown();
    case "invalid":
      if (view?.refused?.(detail)) return table && !busy && idle();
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
  if (!room.lostAt) {
    const seat = link.names().findIndex((_, seat) => link.waitingFor(seat) >= 0);
    notice = seat >= 0 ? t.waitFor(link.nameOf(seat), link.waitingFor(seat)) : "";
    return paint(); // The link dots too.
  }
  if (room.host) return;
  const left = Math.ceil(HOST_WAIT_S - (performance.now() - room.lostAt) / 1000);
  notice = left > 0 ? t.waitFor(link.nameOf(0), left) : t.lost;
  if (table.finished && !busy) finish();
  paint();
}

/** The relay ended this for good. */
function onRoomClosed(code) {
  if (table?.finished && !busy) {
    room.over = true;
    return finish();
  }
  if (code === NO_ROOM && room.cup && !table) { // Its host has yet to sit down.
    const here = room;
    shutRoom();
    setTimeout(() => { if (room === here) joinRoom(here.code, here.name, "", null, here.cup); }, CUP_WAIT_MS);
    return showStatus(t.connecting, text("cups_finding_table"));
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
  showStatus(title, detail, options);
}

function shutRoom() {
  if (!room?.socket) return;
  clearInterval(room.ticker);
  room.link.leave();
  room.socket.close();
  room.socket = null;
}

/** Back to the menu from anywhere. A seat in a running game is kept, to rejoin. */
function home() {
  search?.close();
  search = null;
  if (room && !room.host && (!room.link.started || room.link.table.finished)) localStorage.removeItem(SEAT_KEY);
  endGame();
  audio.stopAudio();
  shutRoom();
  room = null;
  game = gameOf(localStorage.getItem(GAME_KEY)) ?? games[0]; // A room may have been another game's.
  buildMenu();
  showBackdrop();
  paintPlayer();
  if (!member()) return showGate();
  history.replaceState(null, "", withRoom(null));
  card("menu");
}

// —— Invites from friends ——

const inbox = new friends.Inbox((next) => { invited = next; paintInvite(); });
let invited = null;

/** Over the menus only, as in the apps. */
function paintInvite() {
  const menus = ["menu", "panel", "cups", "profile"].some((id) => !$(id).hidden);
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

/** Asks to sign in, or tells a signed-in player what Plus opens. */
function showGate(error = "") {
  const trial = !!user && plus === false && account.trialAvailable;
  $("gate-title").textContent = !user ? t.gate : plus === null ? t.plusUnknown : trial ? t.trialGate : t.plusGate;
  $("gate-detail").textContent = !user ? t.gateDetail : plus === null ? t.offlineDetail : trial ? t.trialDetail : t.plusDetail;
  $("gate-trial").hidden = !trial;
  $("gate-check").className = trial ? "secondary" : "primary";
  $("providers").hidden = !!user;
  $("gate-check").hidden = $("gate-account").hidden = !user;
  $("gate-name").textContent = user?.name || t.player;
  $("gate-error").textContent = error;
  $("gate-room").textContent = t.backTo(invite);
  $("gate-room").hidden = !invite;
  card("gate");
}

/** Krida Plus opens everything; a link opens its room; anything else stops at the gate. */
async function enter() {
  let error = "";
  try {
    user = await account.load();
  } catch (e) {
    error = account.explain(e);
  }
  plus = !!user && await account.plus();
  if (user) stars.open(user, paintPlayer);
  if (member()) inbox.listen();
  paintPlayer();
  invite ||= account.takeRoom();
  if (invite) history.replaceState(null, "", withRoom(invite));
  if (error) showGate(error);
  else if (invite) openJoin(invite);
  else home();
}

/** A game on this page; [kinds] as from [seatsHere]. */
function startLocal(kinds = seatsHere()) {
  if (!member()) return showGate();
  endGame();
  audio.startAudio();
  const again = kinds === playedSeats;
  kinds = kinds.filter((kind) => kind !== "E");
  playedSeats = kinds;
  const seats = kinds.length, computers = kinds.map((kind) => kind === "C"), numbers = (kind) => kinds.filter((one) => one === kind).map((_, i) => i + 1);
  const people = numbers("P").length > 1 ? numbers("P").map(t.person) : [user.name || t.player];
  const bots = playedBots = again ? playedBots : rules.botNames(numbers("C").length, people);
  const playing = rulesFor(seats);
  const next = new WebLocal(game.id, JSON.stringify(playing), people, bots, level, myAvatar(), myLoadout(), computers);
  next.level = bots.length ? level : "";
  next.playing = playing;
  begin(next);
}

/** Leaving a room this page hosts ends it for the others, so ask first. */
function leaveTable() {
  if (room?.host && room.socket && !room.over && room.link.names().length > 1) return $("leave").show();
  home();
}

async function shareRoom() {
  const url = rules.shareUrl(room.code);
  try {
    if (navigator.share) return await navigator.share({ text: `${t.shareText} ${url}` });
    await navigator.clipboard.writeText(url);
    $("share-label").textContent = t.copied;
    setTimeout(() => { $("share-label").textContent = text("online_share"); }, 2000);
  } catch { /* Closed the share sheet; the code and QR are on screen. */ }
}

function showPicker(open) {
  $("emotes").hidden = !open;
  $("emote").setAttribute("aria-expanded", String(open));
}

$("prev-game").onclick = () => turnGame(-1);
$("next-game").onclick = () => turnGame(1);
let swipe = null; // where a finger went down on the game card
$("game").addEventListener("pointerdown", (event) => { swipe = event.pointerType === "mouse" ? null : event.clientX; });
$("game").addEventListener("pointerup", (event) => {
  const by = swipe === null ? 0 : event.clientX - swipe;
  swipe = null;
  if (Math.abs(by) > 50) turnGame(by < 0 ? 1 : -1);
});
$("start").onclick = () => startLocal();
$("again").onclick = () => { if (room) room.link.restart(); else startLocal(playedSeats); };
$("create").onclick = () => { audio.startAudio(); hostRoom(); };
$("search").onclick = findPlayer;
$("room-start").onclick = startHosted;
$("room-solo").onclick = () => { search?.close(); search = null; startLocal([..."P".padEnd(options.players, "C")]); };
$("share").onclick = shareRoom;
$("leave-no").onclick = () => $("leave").close();
$("leave-yes").onclick = home;
$("emote").onclick = () => showPicker($("emotes").hidden);
$("to-progress").onclick = () => { panel.setGame(game.id); panel.open("progress", () => card("panel")); };
$("to-shop").onclick = () => panel.open("shop", () => card("panel"));
$("to-account").onclick = () => { card("profile"); profile.open(user, stars.player()?.frame, (saved) => { user = saved; paintPlayer(); }); };
/** The cups, or cup [id] straight from the menu. */
function openCups(id = "", checkIn = false) {
  card("cups");
  cups.open(playCup, id, checkIn);
}
panel.setCups(() => openCups());
$("cups-back").onclick = () => {
  if (cups.back()) return;
  if (cups.fromStrip()) card("menu"); else panel.open("progress", () => card("panel"));
};
$("profile-back").onclick = () => { if (!profile.back()) card("menu"); };
$("panel-back").onclick = () => { if (!panel.back()) card("menu"); };
$("ask").onclick = askFriends;
$("friends-back").onclick = () => { room.friends = null; $("room-note").textContent = ""; showLobby(); $("ask").focus(); };
$("room-rules").onclick = openRules;
$("vote-humans").onclick = () => search?.vote("accept_humans");
$("vote-bots").onclick = () => search?.vote("accept_bots");
$("invited-no").onclick = () => answerInvite(false);
$("invited-yes").onclick = () => answerInvite(true);
$("room-account").onclick = () => showGate();
addEventListener("beforeunload", (event) => {
  if (room?.host && room.socket && room.link.names().length > 1) event.preventDefault();
});
$("to-join").onclick = () => openJoin();
$("join-cancel").onclick = home;
$("code").oninput = paintCode;
$("join").onsubmit = (event) => {
  event.preventDefault();
  const code = member() ? rules.parseRoom($("code").value) : invite;
  if (!code) return;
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
  if (room.cup) playCup(room.cup); else if (room.host) hostRoom(); else joinRoom(room.code, room.name);
};
for (const id of ["room-leave", "room-back", "room-quit", "to-menu", "back"]) $(id).onclick = leaveTable;
$("gate-room").onclick = () => openJoin(invite);
$("join-account").onclick = () => showGate();
$("gate-trial").onclick = async () => {
  const buttons = [$("gate-trial"), $("gate-check"), $("gate-out")];
  for (const button of buttons) button.disabled = true;
  $("gate-error").textContent = "";
  const started = await account.startTrial();
  if (started) await enter();
  else if (started === null) $("gate-error").textContent = t.offlineDetail;
  else showGate();
  for (const button of buttons) button.disabled = false;
};
$("gate-check").onclick = async () => {
  $("gate-check").disabled = $("gate-out").disabled = true;
  await enter();
  $("gate-check").disabled = $("gate-out").disabled = false;
};
$("sign-out").onclick = $("gate-out").onclick = async () => { user = null; plus = false; invite = ""; cups.hideStrip(); stars.close(); inbox.stop(); history.replaceState(null, "", withRoom(null)); home(); await account.signOut(); };
account.buttons($("gate"), () => invite, enter, (text) => { $("gate-error").textContent = text; });
$("dice-throw").onclick = () => { audio.play("tap"); act(() => table.roll()); };
$("sound").onclick = () => showSounds($("sound-menu").hidden);
for (const kind of ["sound", "music"]) $(kind === "sound" ? "sound-effects" : "sound-music").onclick = () => { audio.toggle(kind); paintSound(); };
addEventListener("pointerdown", (event) => { if (!event.target.closest?.("#sound, #sound-menu")) showSounds(false); });
$("help").onclick = openRules;
$("rules-close").onclick = () => $("rules").close();
addEventListener("keydown", (e) => { if (e.key === "Escape") { $("rules").close(); $("leave").close(); showPicker(false); showSounds(false); } });

function paintSound() {
  $("sound").classList.toggle("muted", !audio.isOn("sound") && !audio.isOn("music"));
  for (const [id, kind] of [["sound-effects", "sound"], ["sound-music", "music"]]) {
    const on = audio.isOn(kind);
    $(id).innerHTML = icons[kind + (on ? "On" : "Off")];
    $(id).append(text(`${kind}_${on ? "off" : "on"}`));
    $(id).classList.toggle("quiet", !on);
  }
}

function showSounds(open) {
  $("sound-menu").hidden = !open;
  $("sound").setAttribute("aria-expanded", String(open));
}

/** ID | EN, on the menu and where players sign in. */
document.querySelectorAll(".language").forEach((el, i) => {
  el.setAttribute("aria-label", text("language"));
  segments(el, `language-${i}`, ["id", "en"].map((one) => [one, text(`language_${one}_short`)]), lang, changeLanguage);
  el.querySelectorAll("input").forEach((input, at) => input.setAttribute("aria-label", text(`language_${["id", "en"][at]}_name`)));
});
$("confetti").append(...[...Array(28)].map((_, i) => {
  const bit = make("i"), size = 8 + (i * 7) % 10;
  Object.assign(bit.style, { left: `${(i * 37) % 100}%`, width: `${size}px`, background: ["#f2b84b", "#e85d4c", "#4a90d9", "#fff"][i % 4], animationDelay: `${-((i * 13) % 28) / 4}s`, animationDuration: `${6 + i % 5}s` });
  return bit;
}));
countGames();

paintSound();
buildMenu();
showBackdrop();
layout();
enter();
