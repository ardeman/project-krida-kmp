// The apps' Progress, Ranks and Shop screens, in one frame.
import * as account from "./account.js";
import { badge } from "./badges.js";
import { make, text } from "./dom.js";
import { icons } from "./icons.js";
import { face } from "./people.js";
import * as stars from "./stars.js";
import { lang, t } from "./strings.js";
import { WebKrida } from "@rules";

const $ = (id) => document.getElementById(id);
const rules = WebKrida.getInstance();
const PLAYABLE = ["congklak", "ular_tangga", "ludo", "perang_kapal", "gaple", "werewolf", "penyusup", "balok", "kata_berantai", "urut_angka"]; // Games this page has, in the menu's order.
const MISSION_STARS = rules.missionStars, ACHIEVEMENT_STARS = rules.achievementStars;
const FILTERS = [["ALL", "shop_filter_all"], ["CONGKLAK", "congklak_title"], ["LUDO", "ludo_title"], ["ULAR", "ular_title"], ["GAPLE", "gaple_title"],
  ["KAPAL", "perang_kapal_title"], ["BALOK", "balok_title"], ["WEREWOLF", "werewolf_title"], ["FRAME", "shop_filter_frame"], ["TITLE", "shop_filter_title"], ["EMOTES", "shop_filter_emotes"]];
const SLOTS = { FRAME: "shop_filter_frame", TITLE: "shop_filter_title", EMOTES: "shop_filter_emotes" };

const TITLES = { ular_tangga: "ular", kata_berantai: "kata", urut_angka: "urut" }; // Others are named after their id.
/** Ranks open on game [id]. */
export const setGame = (id) => { ranked = id; };
/** How the Android texts name game [id]. */
export const textId = (id) => TITLES[id] ?? id;
export const gameTitle = (id) => text(`${textId(id)}_title`);
const itemName = (id) => (/^dice_(ocean|orchid)$/.test(id) ? text(id) : text(`shop_item_${id.replace("werewolf_village", "werewolf")}`));
const button = (className, label, onclick, props = {}) => make("button", { type: "button", className, textContent: label, onclick, ...props });
const LEGAL = lang === "id" ? ["https://krida.ardeman.com/privasi/", "https://krida.ardeman.com/ketentuan/"] : ["https://krida.ardeman.com/en/privacy/", "https://krida.ardeman.com/en/terms/"];
const note = (words) => make("p", { className: "note", textContent: words });

let page = "";       // the open one, or ""
let filter = "ALL", locker = false, asked = ""; // Shop: the item waiting for "really buy?"
let scope = "global", period = "season", ranked = PLAYABLE[0]; // Ranks
let drawn = 0;       // a page that loads something draws only if it is still the newest

let onCups = () => {};
/** What the Cups button on Progress does. */
export const setCups = (open) => { onCups = open; };

/** Opens page [name]. [show] puts the card up. */
export function open(name, show) {
  page = name;
  asked = "";
  show();
  paint();
  $("panel").scrollTop = 0;
}
export const close = () => { page = ""; drawn++; $("panel-body").replaceChildren(); };
/** Stars or items changed. */
export function refresh() { if (page === "progress" || page === "shop") paint(); }
/** Back from Ranks is Progress, as in the apps. False: to the menu. */
export function back() {
  if (page !== "ranks") return false;
  page = "progress";
  paint();
  $("panel").scrollTop = 0;
  return true;
}

function paint() {
  const title = { progress: "progress_title", ranks: "ranks_title", shop: "shop_title" }[page];
  $("panel-title").textContent = text(title);
  $("panel-note").textContent = "";
  $("panel").dataset.page = page;
  const body = $("panel-body");
  if (!stars.player()) return void body.replaceChildren();
  const mine = ++drawn;
  const put = (...children) => {
    if (drawn !== mine) return;
    const at = body.contains(document.activeElement) && document.activeElement.dataset.key; // Keeps the keyboard where it was,
    const scrolled = [...body.querySelectorAll("[data-scroll]")].map((el) => [el.dataset.scroll, el.scrollLeft, el.scrollTop]); // and what was scrolled.
    body.replaceChildren(...children);
    for (const [name, left, top] of scrolled) body.querySelector(`[data-scroll="${name}"]`)?.scrollTo({ left, top, behavior: "instant" });
    for (const row of body.querySelectorAll(".chips.scroll")) { // The picked chip starts in sight.
      const chip = !scrolled.some(([name]) => name === row.dataset.scroll) && row.querySelector('[aria-pressed="true"]');
      if (chip) row.scrollLeft = chip.offsetLeft - row.offsetLeft - (row.clientWidth - chip.offsetWidth) / 2;
    }
    if (at) body.querySelector(`[data-key="${at}"]`)?.focus({ preventScroll: true });
  };
  ({ progress: paintProgress, ranks: paintRanks, shop: paintShop })[page](put);
}

export function segments(name, choices, picked, pick) {
  return make("div", { className: "segments two" }, ...choices.map(([value, label]) => {
    const input = make("input", { type: "radio", name, checked: value === picked, onchange: () => pick(value) });
    input.dataset.key = `${name}-${value}`;
    return make("label", {}, input, text(label));
  }));
}

/** One of several, as chips in a row that scrolls. */
export function chips(name, choices, picked, pick) {
  const row = make("div", { className: "chips scroll" }, ...choices.map(([value, label]) => {
    const chip = button("", text(label), () => pick(value));
    chip.dataset.key = `${name}-${value}`;
    chip.setAttribute("aria-pressed", String(value === picked));
    return chip;
  }));
  row.dataset.scroll = name;
  return row;
}

/** A card that scrolls by itself on a wide screen; it keeps its place under [name]. */
function slab(name, ...children) {
  const el = make("section", { className: `slab ${name}` }, ...children);
  el.dataset.scroll = name;
  return el;
}
const cards = (...children) => make("div", { className: "cards" }, ...children);

function paintProgress(put) {
  const player = stars.player();
  $("panel-note").textContent = text("progress_subtitle", player.level, player.levelXp, player.levelNeeds, player.stars);
  const missions = player.missions(stars.today()).map((goal) => {
    const ready = goal.count >= goal.target && !goal.done;
    const elsewhere = !goal.done && goal.gameId && !PLAYABLE.includes(goal.gameId);
    const line = goal.done ? text("progress_done") : `${goal.count}/${goal.target} · +${MISSION_STARS} ★${elsewhere ? ` · ${t.inApp}` : ""}`;
    const row = make("li", {}, make("span", {}, make("b", { textContent: text(`progress_mission_${goal.id.replace(/_\d+$/, "")}`) }), make("small", { textContent: line })));
    if (ready) row.append(button("primary", text("progress_claim"), () => stars.claim(goal.id)));
    return row;
  });
  const awards = player.achievements().map((goal) => {
    const name = goal.id.startsWith("first_") ? text("progress_ach_first", gameTitle(goal.gameId))
      : goal.id.startsWith("wins10_") ? text("progress_ach_wins10", gameTitle(goal.gameId))
        : text(goal.id === "play_all" ? "progress_ach_play_all" : "progress_ach_streak");
    const row = make("li", { className: goal.done ? "" : "locked" }, make("span", {}, make("b", { textContent: name }),
      make("small", { textContent: goal.done ? text("progress_ach_done", ACHIEVEMENT_STARS) : `${goal.count}/${goal.target}` })));
    row.insertAdjacentHTML("afterbegin", badge(goal));
    return row;
  });
  const statistics = PLAYABLE.map((id) => {
    const found = player.stats(id);
    const lines = found.played ? [make("small", { className: "record", textContent: text("stats_record", found.won, found.played, found.rate) }),
      make("small", { textContent: text("stats_modes", found.onlineWon, found.online, found.localWon, found.local) })] : [];
    return make("li", {}, make("span", {}, make("b", { textContent: gameTitle(id) }), make("small", { textContent: text("stats_all", found.wins) }), ...lines));
  });
  const go = (name) => () => { page = name; asked = ""; paint(); $("panel").scrollTop = 0; $("panel-back").focus({ preventScroll: true }); };
  put(cards(
    slab("today",
      make("h3", {}, text("progress_today"), make("span", { textContent: text("progress_streak_day", player.streak) })),
      make("div", { className: "row" }, button("secondary", text("ranks_open"), go("ranks")), button("secondary", text("cups_open"), () => onCups()), button("secondary", text("shop_open"), go("shop"))),
      make("ul", { className: "list" }, ...missions),
      ...(account.tickets ? [note(text("cups_prize_points", account.tickets))] : []),
      note(text("progress_resets"))),
    // Only Krida Plus gets to these screens, so its statistics always show.
    slab("awards",
      make("h3", { textContent: text("progress_achievements") }),
      make("ul", { className: "list grid" }, ...awards),
      make("h3", { textContent: text("plus_stats") }),
      note(text("stats_note")),
      make("ul", { className: "list grid" }, ...statistics)),
  ));
}

function paintShop(put) {
  const player = stars.player();
  $("panel-note").textContent = text("shop_subtitle", player.stars);
  const goods = make("ul", { className: "goods" }, ...player.items(filter).filter((item) => !locker || item.owned).map((item) => {
    const slot = text(SLOTS[item.slot] ?? `shop_slot_${item.slot.toLowerCase()}`);
    return make("li", {}, preview(item), make("small", { textContent: slot }), make("b", { textContent: itemName(item.id) }), ...actions(item));
  }));
  goods.dataset.scroll = `goods-${filter}-${locker}`; // Another choice starts at its top.
  const shelf = make("div", { className: "shelf" }, chips("filter", FILTERS, filter, (name) => { filter = name; asked = ""; paint(); }), goods);
  put(
    segments("shop-tab", [["shop", "shop_tab_shop"], ["locker", "shop_tab_locker"]], locker ? "locker" : "shop", (tab) => { locker = tab === "locker"; asked = ""; paint(); }),
    cards(...(locker ? [] : [plusCard()]), shelf),
  );
}

/** Krida Plus as the apps show it to a subscriber; nobody else gets here. The store it was bought in manages it. */
function plusCard() {
  const link = (label, href) => make("a", { textContent: text(label), href, target: "_blank", rel: "noopener" });
  return slab("plus",
    make("h3", {}, make("i", { innerHTML: icons.crown }), account.trialEnd ? t.trialOn : text("plus_active")),
    ...(account.trialEnd ? [make("p", { textContent: t.trialUntil(new Date(account.trialEnd)) })]
      : [make("p", { className: "benefit" }, make("i", { innerHTML: icons.star }), text("plus_monthly_stars", rules.plusStars))]),
    ...(account.grace ? [note(text("plus_grace"))] : []),
    note(account.trialEnd ? t.trialKeep : t.plusInApp),
    make("p", { className: "legal" }, link("plus_privacy", LEGAL[0]), " · ", link("plus_terms", LEGAL[1])));
}

/** A small picture of [item], as in the apps. */
function preview(item) {
  const el = make("i", { className: `preview slot-${item.slot.toLowerCase()}` });
  if (item.slot === "EMOTES") el.textContent = "👍";
  else if (item.slot === "TITLE") el.textContent = item.id === "title_top100" ? "100" : "—";
  else el.append(make("u"));
  if (item.color) el.style.setProperty("--fill", item.color);
  el.setAttribute("aria-hidden", "true");
  return el;
}

/** What can be done with [item] now. */
function actions(item) {
  const keyed = (el, name) => { el.dataset.key = `${name}-${item.id}`; el.setAttribute("aria-label", `${el.textContent} · ${itemName(item.id)}`); return el; };
  const small = (words, className = "") => make("small", { className, textContent: words });
  if (item.equipped) return [small(text("shop_equipped"), "on")];
  if (item.owned) return [keyed(button("secondary", text("shop_equip"), () => stars.equip(item.id)), "item")];
  if (item.price !== "STARS") return [small(text({ PLUS: "shop_coming_plus", TESTER: "shop_tester_reward", SEASON: "shop_season_reward" }[item.price]))];
  if (item.short) return [small(text("shop_need_more", item.short)), small(text("shop_price_stars", item.stars), "price")];
  if (asked !== item.id) return [keyed(button("primary", text("shop_price_stars", item.stars), () => { asked = item.id; paint(); }), "item")];
  return [small(text("shop_buy_confirm", item.stars)), make("div", { className: "confirm" },
    keyed(button("secondary", text("shop_cancel"), () => { asked = ""; paint(); }), "no"),
    keyed(button("primary", text("shop_buy"), () => { asked = ""; stars.buy(item.id); }), "item"))];
}

async function paintRanks(put) {
  $("panel-note").textContent = gameTitle(ranked);
  const choose = slab("choose",
    segments("scope", [["global", "ranks_global"], ["friends", "ranks_friends"]], scope, (next) => { scope = next; paint(); }),
    segments("period", [["week", "ranks_week"], ["season", "ranks_season"]], period, (next) => { period = next; paint(); }),
    chips("ranked", PLAYABLE.map((id) => [id, `${textId(id)}_title`]), ranked, (next) => { ranked = next; paint(); }));
  const show = (...children) => put(cards(choose, make("section", { className: "slab standings" }, ...children)));
  show();
  const answer = await account.call("GET", `/v1/ranked?game=${ranked}&scope=${scope}&period=${period}`);
  if (answer.status !== 200) return show(note(text("account_failed")));
  const board = JSON.parse(answer.body);
  const row = (entry) => make("li", { className: entry.you ? "you" : "" },
    make("b", { className: "rank", textContent: entry.place || "–" }), face(entry.avatar || null),
    make("span", {}, make("b", { textContent: entry.you ? text("ranks_you") : entry.name || t.player }),
      make("small", { textContent: text(`ranked_${entry.tier}`) + (entry.title ? ` · ${itemName(entry.title)}` : "") })),
    make("b", { textContent: period === "week" && entry.score > 0 ? `+${entry.score}` : entry.score }));
  const list = make("ol", { className: "list" }, ...board.rows.map(row));
  list.tabIndex = 0; // Scrolls with the keyboard.
  list.setAttribute("aria-label", text("ranks_title"));
  show(
    board.rows.length ? list : make("p", { className: "note none", textContent: text(scope === "friends" ? "ranks_add_friends" : "ranks_empty") }),
    make("ul", { className: "list own" }, row(board.you)), // Always in sight, as in the apps.
    ...(period === "season" ? [note(text("ranks_season_note", board.daysLeft))] : []),
  );
}
