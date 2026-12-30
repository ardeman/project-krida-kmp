// The apps' Cups (CupsScreen and CupsHome): the strip in the menu, the list, and one cup with its steps, prizes and
// standings. The relay runs the cups (docs/protocol.md, "Cups"). A browser can't remind anyone, so nothing here says it will.
import * as account from "./account.js";
import { make, text } from "./dom.js";
import { icons } from "./icons.js";
import { gameTitle } from "./panel.js";
import * as stars from "./stars.js";
import { lang, t } from "./strings.js";

const $ = (id) => document.getElementById(id);
const FOLLOW_MS = 3000, STRIP_MS = 30_000;
const RULES = `https://krida.ardeman.com${lang === "id" ? "/aturan-piala/" : "/en/cup-rules/"}`;
const parse = (answer) => { try { return answer.status === 200 ? JSON.parse(answer.body) : null; } catch { return null; } };
const get = async (path) => parse(await account.call("GET", path));
const path = (id) => `/v1/cups/${encodeURIComponent(id)}`;
const button = (className, label, onclick, props = {}) => {
  const el = make("button", { type: "button", className, textContent: label, onclick, ...props });
  el.dataset.key = label;
  return el;
};
const line = (words, className = "") => make("p", { className, textContent: words });

// —— Local time ——

const ZONES = { "Asia/Jakarta": "WIB", "Asia/Pontianak": "WIB", "Asia/Makassar": "WITA", "Asia/Jayapura": "WIT" };
const zone = ZONES[Intl.DateTimeFormat().resolvedOptions().timeZone]
  ?? new Intl.DateTimeFormat("en-US", { timeZoneName: "short" }).formatToParts().find(({ type }) => type === "timeZoneName").value;
/** "21.00" in Indonesian, "21:00" in English. */
const hour = (ms) => { const at = new Date(ms); return [at.getHours(), at.getMinutes()].map((n) => String(n).padStart(2, "0")).join(lang === "id" ? "." : ":"); };
const clock = (ms) => `${hour(ms)} ${zone}`;
function day(ms) {
  const at = new Date(ms).toDateString(), next = new Date();
  if (at === next.toDateString()) return text("cups_today");
  next.setDate(next.getDate() + 1);
  return at === next.toDateString() ? text("cups_tomorrow") : new Date(ms).toLocaleDateString(lang, { weekday: "short" });
}
/** "Sat 21:00 WIB · in 2 days". */
function when(ms) {
  const minutes = Math.ceil((ms - Date.now()) / 60_000), hours = Math.floor(minutes / 60);
  const left = minutes <= 0 ? "" : minutes < 60 ? text("cups_in_min", minutes) : hours < 24 ? text("cups_in_hours", hours) : text("cups_in_days", Math.floor((hours + 12) / 24));
  return `${day(ms)} ${clock(ms)}${left && ` · ${left}`}`;
}
const countdown = (ms) => { const s = Math.max(0, Math.floor(ms / 1000)); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`; };

// —— What a cup says ——

const nameOf = (cup) => text(cup.kind === "plus" ? "cups_name_plus" : "cups_name_weekly", gameTitle(cup.game));
/** Where the player is: 0 enter, 1 check in, 2 play. */
const stepOf = ({ me }) => (me?.checkedIn ? 2 : me?.entered ? 1 : 0);
const isOpen = ({ status }) => status === "upcoming" || status === "check_in";
const statusLine = ({ status }) => text(`cups_status_${["check_in", "live", "ended"].includes(status) ? status : "upcoming"}`);
const prize = (p) => [p.stars && `${p.stars} ★`, p.item === "title_cup" && text("shop_item_title_cup"), p.points && text("cups_prize_points", p.points)].filter(Boolean).join(" + ") || p.label;
/** The table that waits for this player, or null. */
const tableOf = ({ game, me }) => (me?.match?.code && me.match.role !== "bye" ? { ...me.match, game } : null);

/** Stars the relay gave, back from a cup that was called off or as a prize, are fetched once. */
const paid = new Set();
function takeStars(cups) {
  for (const { id, me, calledOff, prizesAwarded } of cups) {
    if (!me?.entered || paid.has(id) || !(calledOff && me.refunded || prizesAwarded)) continue;
    paid.add(id);
    stars.pull();
  }
}

// —— The screen ——

let visit = 0;          // an answer counts only while the screen that asked is still open
let list = null;        // the catalogue, on the list
let cup = null, standings = null, busy = false, failed = false;
let direct = false;     // opened on one cup from the strip: back is the menu
let ticker = 0, asked = 0, drawn = "";
let play = () => {};
const seated = new Set(); // tables opened by themselves, once each

/** Opens the list, or cup [id], checking in when [checkIn]. [onPlay] gets the table to sit down at. */
export function open(onPlay, id = "", checkIn = false) {
  play = onPlay;
  direct = !!id;
  if (id) show(id, checkIn); else hub();
}
export function close() {
  visit++;
  clearInterval(ticker);
  $("cups-body").replaceChildren();
}
/** Back from a cup is the list. False: leave Cups. */
export function back() {
  if (direct || !cup) return false;
  hub();
  $("cups-back").focus();
  return true;
}
/** Opened from the strip, so back is the menu and not Progress. */
export const fromStrip = () => direct;

function head(title, detail) {
  $("cups-title").textContent = title;
  $("cups-note").textContent = detail;
}

/** Draws [children] when what they show, [state], changed; the keyboard stays where it was. */
function put(state, ...children) {
  const key = JSON.stringify(state);
  if (drawn === key) return;
  drawn = key;
  const body = $("cups-body"), at = body.contains(document.activeElement) && document.activeElement.dataset.key;
  const tops = [...body.querySelectorAll(".slab")].map((el) => el.scrollTop);
  body.replaceChildren(...children);
  body.querySelectorAll(".slab").forEach((el, i) => { el.scrollTop = tops[i] ?? 0; });
  if (at) [...body.querySelectorAll("[data-key]")].find((el) => el.dataset.key === at)?.focus({ preventScroll: true });
}
const slab = (className, ...children) => make("section", { className: `slab ${className}` }, ...children);
const message = (words, again) => slab("wait", line(words), ...(again ? [button("secondary", t.retry, again)] : []));

async function hub() {
  const mine = ++visit;
  clearInterval(ticker);
  cup = null;
  drawn = "";
  head(text("cups_title"), text("cups_subtitle"));
  $("cups").scrollTop = 0;
  put("wait", message(text("cups_loading")));
  list = await get("/v1/cups");
  if (mine !== visit) return;
  if (!list) return put("failed", message(text("account_failed"), hub));
  takeStars([list.weekly, ...list.plus]);
  // As in the apps, one Plus cup: the player's own, else the first.
  put(list, card(list.weekly), ...[list.plus.find((one) => one.me?.entered) ?? list.plus[0]].filter(Boolean).map(card));
}

function card(one) {
  const step = stepOf(one), open = isOpen(one) && !step;
  const chip = open || step ? [make("span", { textContent: text(["cups_step_1_of_3", "cups_youre_in_short", "cups_checked_in"][step]) })] : [];
  const el = button(open ? "primary" : "secondary", text(open ? "cups_enter" : "cups_open_cup"), () => show(one.id));
  el.setAttribute("aria-label", `${el.textContent} · ${nameOf(one)}`);
  return slab("cup",
    make("h3", {}, text(one.kind === "weekly" ? "cups_weekly" : "cups_plus"), ...chip),
    make("b", { className: "name", textContent: gameTitle(one.game) }),
    line(isOpen(one) ? when(one.checkInAt) : statusLine(one), "ink"),
    ...(open ? [line(text("cups_how", `${day(one.checkInAt)} ${clock(one.checkInAt)}`))] : []),
    ...(one.prizes[0] ? [line(prize(one.prizes[0]), "gold")] : []),
    el);
}

async function show(id, checkIn = false) {
  const mine = ++visit;
  clearInterval(ticker);
  cup = { id };
  standings = null;
  busy = failed = false;
  drawn = "";
  head(text("cups_title"), text("cups_detail_subtitle"));
  $("cups").scrollTop = 0;
  put("wait", message(text("cups_loading")));
  await load(mine);
  if (mine !== visit) return;
  if (!cup.status) return put("failed", message(text("account_failed"), () => show(id, checkIn)));
  ticker = setInterval(() => tick(mine), 1000);
  if (checkIn && cup.status === "check_in" && stepOf(cup) === 1) act("check-in");
}

async function load(mine) {
  asked = performance.now();
  const next = await get(path(cup.id));
  const table = next && !isOpen(next) ? await get(`${path(cup.id)}/standings`) : null;
  if (mine !== visit || busy) return; // What the player just did is newer.
  if (next) cup = next;
  if (table) standings = table;
  if (cup.status) settle();
}

/** The cup changed: draws it, and sits the player down at a new table. */
function settle() {
  takeStars([cup]);
  paint();
  const table = tableOf(cup);
  if (!table || seated.has(table.matchId)) return;
  seated.add(table.matchId);
  play(table);
}

/** Every second: the countdown, and asking again when something is due. */
function tick(mine) {
  const left = $("cups-body").querySelector(".left");
  if (left) left.textContent = text("cups_check_in_left", countdown(cup.checkInEnd - Date.now()));
  const due = cup.status === "upcoming" ? Date.now() >= cup.checkInAt : cup.status === "check_in" ? Date.now() >= cup.checkInEnd
    : cup.status === "live" && cup.me?.checkedIn && !cup.calledOff;
  if (due && !busy && !document.hidden && performance.now() - asked >= FOLLOW_MS) load(mine);
}

/** `enter`, `check-in` or `cancel`. */
async function act(what) {
  if (busy) return;
  const mine = visit;
  busy = true;
  failed = false;
  paint();
  const next = parse(await account.call("POST", `${path(cup.id)}/${what}`));
  if (mine !== visit) return;
  busy = false;
  failed = !next;
  if (next?.refunded) stars.pull();
  if (next) cup = { ...cup, ...next };
  settle();
}

function steps() {
  const at = stepOf(cup), start = `${day(cup.checkInAt)} ${hour(cup.checkInAt)}–${hour(cup.checkInEnd)}`;
  return make("ol", { className: "steps" }, ...[["cups_enter", text("plus_title")], ["cups_check_in", start], ["cups_step_play", text("cups_step_from", hour(cup.checkInEnd))]].map(([name, detail], i) => {
    const mark = make("i");
    if (i < at) mark.innerHTML = icons.check; else mark.textContent = i + 1;
    const el = make("li", { className: i < at ? "done" : "" }, mark, make("span", {}, make("b", { textContent: text(name) }), make("small", { textContent: detail })));
    if (i === at) el.setAttribute("aria-current", "step");
    return el;
  }));
}

/** The one thing to do now, or a muted word on why there is nothing. */
function action() {
  const { status, me, calledOff } = cup, table = tableOf(cup);
  const muted = (name) => button("primary", text(name), null, { disabled: true });
  if (table) return button("primary", text("cups_open_table"), () => play(table));
  if (calledOff) return muted("cups_called_off");
  if (me?.checkedIn) return muted("cups_checked_in");
  if (me?.entered) return status === "check_in" ? button("primary", text("cups_check_in"), () => act("check-in"), { disabled: busy }) : muted("cups_youre_in_short");
  return isOpen(cup) ? button("primary", text("cups_enter"), () => act("enter"), { disabled: busy }) : muted(`cups_status_${status}`);
}

function paint() {
  const { status, me, calledOff, checkInAt, checkInEnd, prizes } = cup, min = cup.minPlayers;
  head(nameOf(cup), text("cups_detail_subtitle"));
  const now = status === "upcoming" ? [line(when(checkInAt), "ink"), line(text(me?.entered ? "cups_come_back_entered" : "cups_come_back"))]
    : status === "check_in" ? [
      ...(me?.checkedIn ? [make("b", { className: "name", textContent: text("cups_youre_checked_in") }), line(text("cups_tables_drawn", clock(checkInEnd)))]
        : [line(text("cups_strip_open_closes", clock(checkInEnd)), "ink")]),
      line(text("cups_check_in_left", countdown(checkInEnd - Date.now())), "gold left"),
      line(text("cups_checked_in_count", cup.checkedInCount))]
      : [line(statusLine(cup), "ink")];
  if (calledOff) {
    now.push(line(text("cups_called_off_title"), "gold"), line(text("cups_called_off_why", min)));
    if (me?.refunded) now.push(line(text("cups_called_off_back", me.refunded), "ink"));
  } else if (isOpen(cup)) now.push(line(text("cups_min_players", min)));
  if (status === "live" && me?.checkedIn && !me.match && !calledOff && !standings?.prizesAwarded) now.push(line(text("cups_finding_table"), "gold"));
  if (me?.match?.role === "bye") now.push(line(text("cups_bye"), "gold"));
  const rules = make("a", { className: "secondary", textContent: text("cups_rules"), href: RULES, target: "_blank", rel: "noopener" });
  rules.dataset.key = "rules";
  put([cup, standings, busy, failed],
    slab("cup",
      steps(),
      make("h3", { textContent: text("cups_when") }), ...now,
      ...(failed ? [make("p", { className: "error", role: "alert", textContent: text("account_failed") })] : []),
      make("div", { className: "row last" }, rules, action()),
      ...(me?.entered && isOpen(cup) ? [button("link", text(status === "upcoming" ? "cups_cancel" : "cups_leave"), () => act("cancel"), { disabled: busy })] : []),
      line(text("cups_sponsors"), "small")),
    slab("cup",
      make("h3", { textContent: text("cups_prizes") }),
      make("ol", { className: "prizes" }, ...prizes.map((p) => make("li", { value: p.place, textContent: prize(p) }))),
      ...(prizes[0]?.points ? [line(text("cups_merch_note"), "small")] : []),
      ...(standings ? table() : [])));
}

function table() {
  const { format, rows = [], rounds = [], prizesAwarded } = standings;
  const row = (you, ...children) => make("li", { className: you ? "you" : "" }, ...children);
  const name = (player) => player?.name || (player ? t.player : "—");
  const matches = rounds.flatMap((round) => round.matches).map((m) => row(m.you, make("span", {},
    make("b", { textContent: `${name(m.a)} vs ${name(m.b)}` }),
    ...(m.void || m.live || m.you ? [make("small", { textContent: text(m.void ? "cups_match_void" : m.live ? "cups_status_live" : "cups_you") })] : []))));
  const places = rows.map((r) => row(r.you, make("b", { className: "rank", textContent: r.rank }), make("span", {}, make("b", { textContent: name(r) })), make("b", { textContent: `${r.w}–${r.l}` })));
  const shown = format === "bracket" ? matches : places;
  return [make("h3", { textContent: text(format === "bracket" ? "cups_bracket" : "cups_standings") }),
    shown.length ? make("ul", { className: "list" }, ...shown) : line(text("cups_standings_empty")),
    ...(prizesAwarded ? [line(text("cups_prizes_awarded"), "gold")] : [])];
}

// —— The strip in the menu ——

let stripTimer = 0, stripVisit = 0;

/** Shows the strip while the menu is up ([on]); a tap runs [onOpen] with the cup and whether to check in. */
export function strip(on, onOpen) {
  clearInterval(stripTimer);
  const mine = ++stripVisit;
  if (!on) return;
  const refresh = async () => {
    if (document.hidden) return;
    const found = await get("/v1/cups");
    if (mine !== stripVisit || !found) return;
    const cups = [found.weekly, ...found.plus];
    takeStars(cups);
    paintStrip(cups, onOpen);
  };
  refresh();
  stripTimer = setInterval(refresh, STRIP_MS);
}
export const hideStrip = () => { $("cup-strip").hidden = true; };

/** The player's cup in play or checking in, then the one to come, then the weekly cup while it can be entered. */
function featured(cups) {
  const own = cups.filter(({ me }) => me?.entered);
  return own.find(({ status }) => status === "check_in" || status === "live") ?? own.find(({ status }) => status === "upcoming") ?? (isOpen(cups[0]) ? cups[0] : null);
}

function paintStrip(cups, onOpen) {
  const one = featured(cups), root = $("cup-strip");
  root.hidden = !one;
  if (!one) return;
  const { status, me, calledOff, checkInAt, checkInEnd } = one, name = nameOf(one), ready = tableOf(one);
  let title = name, detail, label = "", checkIn = false;
  if (!me?.entered) {
    detail = status === "check_in" ? text("cups_strip_open_closes", clock(checkInEnd)) : text("cups_strip_check_in", when(checkInAt));
    label = "cups_enter";
  } else if (calledOff) {
    title = text("cups_called_off_title");
    detail = me.refunded ? text("cups_called_off_back", me.refunded) : text("cups_called_off");
  } else if (status === "upcoming") {
    title = text("cups_strip_youre_in", name);
    detail = text("cups_strip_check_in", when(checkInAt));
  } else if (status === "check_in" && !me.checkedIn) {
    title = text("cups_strip_open", name);
    detail = text("cups_strip_closes", clock(checkInEnd));
    label = "cups_check_in";
    checkIn = true;
  } else if (status === "check_in") {
    title = text("cups_strip_checked_in", clock(checkInEnd));
    detail = text("cups_strip_keep_open");
  } else if (ready) {
    title = text("cups_strip_round_ready", ready.round);
    detail = text("cups_strip_tap_join");
  } else {
    title = text("cups_strip_live", name);
    detail = text("cups_standings");
  }
  root.classList.toggle("hot", checkIn || !!ready);
  root.replaceChildren(make("i", { innerHTML: icons.trophy }), make("span", {}, make("b", { textContent: title }), make("small", { textContent: detail })),
    label ? make("em", { textContent: text(label) }) : make("span", { className: "icon", innerHTML: icons.right }));
  root.onclick = () => {
    if (ready) seated.delete(ready.matchId); // Asked for by hand: straight to the table.
    onOpen(one.id, checkIn);
  };
}
