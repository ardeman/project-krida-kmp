// The account screens in one card: Progress, Ranks, Shop and Friends, with the apps' texts.
import * as account from "./account.js";
import { make, text } from "./dom.js";
import * as friends from "./friends.js";
import { face } from "./people.js";
import * as stars from "./stars.js";
import { t } from "./strings.js";
import { WebKrida } from "@rules";

const $ = (id) => document.getElementById(id);
const rules = WebKrida.getInstance();
const PLAYABLE = ["congklak", "ular_tangga", "ludo", "perang_kapal", "gaple", "werewolf", "penyusup", "balok", "kata_berantai", "urut_angka"]; // Games this page has, in the menu's order.
const MISSION_STARS = rules.missionStars, ACHIEVEMENT_STARS = rules.achievementStars;
const FILTERS = [["ALL", "shop_filter_all"], ["CONGKLAK", "congklak_title"], ["LUDO", "ludo_title"], ["ULAR", "ular_title"], ["GAPLE", "gaple_title"],
  ["KAPAL", "perang_kapal_title"], ["BALOK", "balok_title"], ["WEREWOLF", "werewolf_title"], ["FRAME", "shop_filter_frame"], ["TITLE", "shop_filter_title"], ["EMOTES", "shop_filter_emotes"]];
const SLOTS = { FRAME: "shop_filter_frame", TITLE: "shop_filter_title", EMOTES: "shop_filter_emotes" };
const FRIEND_ERRORS = { code_not_found: "not_found", bad_request: "not_found", own_code: "own", already_friends: "already", friends_full: "full", too_many_tries: "too_many" };

const TITLES = { ular_tangga: "ular", kata_berantai: "kata", urut_angka: "urut" }; // Others are named after their id.
/** Ranks open on game [id]. */
export const setGame = (id) => { ranked = id; };
/** How the Android texts name game [id]. */
export const textId = (id) => TITLES[id] ?? id;
export const gameTitle = (id) => text(`${textId(id)}_title`);
const itemName = (id) => (/^dice_(ocean|orchid)$/.test(id) ? text(id) : text(`shop_item_${id.replace("werewolf_village", "werewolf")}`));
const button = (className, label, onclick, props = {}) => make("button", { type: "button", className, textContent: label, onclick, ...props });
const note = (words) => make("p", { className: "note", textContent: words });

let page = "";       // the open one, or ""
let filter = "CONGKLAK", locker = false, asked = ""; // Shop: the item waiting for "really buy?"
let scope = "global", period = "season", ranked = PLAYABLE[0]; // Ranks
let message = "";
let drawn = 0;       // a page that loads something draws only if it is still the newest

/** Opens page [name]. [show] puts the card up. */
export function open(name, show) {
  page = name;
  asked = message = "";
  show();
  paint();
  $("panel-body").scrollTop = 0;
}
export const close = () => { page = ""; drawn++; };
/** Stars or items changed. */
export function refresh() { if (page === "progress" || page === "shop") paint(); }
/** Where Back goes: Ranks and Shop come from Progress. False: to the menu. */
export function back() {
  if (page !== "ranks" && page !== "shop") return false;
  page = "progress";
  paint();
  return true;
}

function paint() {
  $("panel-account").hidden = page !== "friends"; // As the apps' Account screen: friends and signing out.
  const title = { progress: "progress_title", ranks: "ranks_title", shop: "shop_title", friends: "account_title" }[page];
  $("panel-title").textContent = text(title);
  $("panel-note").textContent = "";
  if (!stars.player()) return void $("panel-body").replaceChildren();
  const mine = ++drawn;
  const put = (...children) => {
    if (drawn !== mine) return;
    const at = document.activeElement?.dataset?.key; // Keeps the keyboard where it was.
    $("panel-body").replaceChildren(...children);
    if (at) $("panel-body").querySelector(`[data-key="${at}"]`)?.focus();
  };
  ({ progress: paintProgress, ranks: paintRanks, shop: paintShop, friends: paintFriends })[page](put);
}

function segments(name, choices, picked, pick) {
  return make("div", { className: "segments two" }, ...choices.map(([value, label]) => {
    const input = make("input", { type: "radio", name, checked: value === picked, onchange: () => pick(value) });
    return make("label", {}, input, text(label));
  }));
}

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
    return make("li", { className: goal.done ? "done" : "" }, make("span", {}, make("b", { textContent: name }),
      make("small", { textContent: goal.done ? text("progress_ach_done", ACHIEVEMENT_STARS) : `${goal.count}/${goal.target}` })));
  });
  const go = (name) => () => { page = name; asked = ""; paint(); $("panel-body").scrollTop = 0; };
  put(
    make("div", { className: "row" }, button("secondary", text("ranks_open"), go("ranks")), button("secondary", text("shop_open"), go("shop"))),
    make("h3", {}, text("progress_today"), make("span", { textContent: text("progress_streak_day", player.streak) })),
    make("ul", { className: "list" }, ...missions),
    note(text("progress_resets")),
    make("h3", {}, text("progress_achievements")),
    make("ul", { className: "list grid" }, ...awards),
  );
}

function paintShop(put) {
  const player = stars.player();
  $("panel-note").textContent = text("shop_subtitle", player.stars);
  const items = player.items(filter).filter((item) => !locker || item.owned);
  put(
    segments("shop-tab", [["shop", "shop_tab_shop"], ["locker", "shop_tab_locker"]], locker ? "locker" : "shop", (tab) => { locker = tab === "locker"; asked = ""; paint(); }),
    make("div", { className: "chips scroll" }, ...FILTERS.map(([name, label]) => {
      const chip = button("", text(label), () => { filter = name; asked = ""; paint(); });
      chip.dataset.key = `filter-${name}`;
      chip.setAttribute("aria-pressed", String(name === filter));
      return chip;
    })),
    make("ul", { className: "list grid" }, ...items.map((item) => {
      const swatch = make("i", { className: `swatch ${item.slot === "FRAME" ? "hollow" : ""}` });
      if (item.color) swatch.style.color = item.color; else swatch.textContent = item.slot === "EMOTES" ? "☺" : "·";
      const slot = text(SLOTS[item.slot] ?? `shop_slot_${item.slot.toLowerCase()}`);
      const row = make("li", { className: item.equipped ? "done" : "" }, swatch, make("span", {}, make("b", { textContent: itemName(item.id) }), make("small", { textContent: slot })));
      row.append(...actions(item));
      return row;
    })),
  );
}

/** What can be done with [item] now. */
function actions(item) {
  const keyed = (el, name) => { el.dataset.key = `${name}-${item.id}`; el.setAttribute("aria-label", `${el.textContent} · ${itemName(item.id)}`); return el; };
  if (item.equipped) return [make("small", { textContent: text("shop_equipped") })];
  if (item.owned) return [keyed(button("secondary", text("shop_equip"), () => stars.equip(item.id)), "item")];
  if (item.price !== "STARS") return [make("small", { textContent: text({ PLUS: "shop_coming_plus", TESTER: "shop_tester_reward", SEASON: "shop_season_reward" }[item.price]) })];
  if (item.short) return [make("small", { textContent: `${text("shop_price_stars", item.stars)} · ${text("shop_need_more", item.short)}` })];
  if (asked !== item.id) return [keyed(button("primary", text("shop_price_stars", item.stars), () => { asked = item.id; paint(); }), "item")];
  return [make("div", { className: "confirm" }, make("small", { textContent: text("shop_buy_confirm", item.stars) }),
    keyed(button("secondary", text("shop_cancel"), () => { asked = ""; paint(); }), "no"),
    keyed(button("primary", text("shop_buy"), () => { asked = ""; stars.buy(item.id); }), "item"))];
}

async function paintRanks(put) {
  const controls = [
    segments("ranked", PLAYABLE.map((id) => [id, `${TITLES[id] ?? id}_title`]), ranked, (next) => { ranked = next; paint(); }),
    segments("scope", [["global", "ranks_global"], ["friends", "ranks_friends"]], scope, (next) => { scope = next; paint(); }),
    segments("period", [["week", "ranks_week"], ["season", "ranks_season"]], period, (next) => { period = next; paint(); }),
  ];
  put(...controls);
  const answer = await account.call("GET", `/v1/ranked?game=${ranked}&scope=${scope}&period=${period}`);
  if (answer.status !== 200) return put(...controls, note(text("account_failed")));
  const board = JSON.parse(answer.body);
  const row = (entry) => make("li", { className: entry.you ? "done" : "" },
    make("b", { className: "place", textContent: entry.place || "–" }), face(entry.avatar || null),
    make("span", {}, make("b", { textContent: entry.you ? text("ranks_you") : entry.name || t.player }),
      make("small", { textContent: text(`ranked_${entry.tier}`) + (entry.title ? ` · ${itemName(entry.title)}` : "") })),
    make("b", { textContent: period === "week" && entry.score > 0 ? `+${entry.score}` : entry.score }));
  const seen = board.rows.some((entry) => entry.you);
  if (page === "ranks") $("panel-note").textContent = text("ranks_season_note", board.daysLeft);
  put(...controls, ...(board.rows.length ? [] : [note(text(scope === "friends" ? "ranks_add_friends" : "ranks_empty"))]),
    make("ol", { className: "list" }, ...board.rows.map(row), ...(seen ? [] : [row(board.you)])));
}

async function paintFriends(put) {
  const found = await friends.list();
  if (!found) return put(note(text("account_failed")));
  const code = `${found.code.slice(0, 4)} ${found.code.slice(4)}`;
  const share = button("secondary", t.share, async () => {
    const url = `https://krida.ardeman.com/f/${found.code}`;
    try {
      if (navigator.share) return await navigator.share({ text: text("account_friend_share_text", url) });
      await navigator.clipboard.writeText(url);
      share.textContent = t.copied;
    } catch { /* Closed the share sheet; the code is on screen. */ }
  });
  const input = make("input", { autocomplete: "off", spellcheck: false, maxLength: 12, placeholder: text("account_friend_hint") });
  input.setAttribute("aria-label", text("account_friend_hint"));
  input.autocapitalize = "characters";
  const form = make("form", { className: "row", noValidate: true }, input, make("button", { className: "primary", textContent: text("account_friend_add") }));
  form.onsubmit = async (event) => {
    event.preventDefault();
    if (!input.value.trim()) return input.focus();
    const error = await friends.add(input.value);
    message = error ? text(FRIEND_ERRORS[error] ? `account_friend_${FRIEND_ERRORS[error]}` : "account_failed") : "";
    if (page !== "friends") return;
    if (!error) return paint();
    problem.textContent = message;
    input.select();
  };
  const problem = make("p", { className: "error", textContent: message });
  problem.setAttribute("role", "alert");
  put(
    make("div", { className: "code" }, make("span", {}, make("small", { textContent: text("account_friend_code") }), make("b", { textContent: code })), share),
    form, problem,
    ...(found.friends.length ? [] : [make("h3", {}, text("account_friends_empty_title")), note(text("account_friends_empty_detail"))]),
    make("ul", { className: "list" }, ...found.friends.map((friend) => {
      const name = friend.name || t.player;
      const row = make("li", {}, face(friend.avatar), make("span", {}, make("b", { textContent: name })));
      const remove = button("secondary", text("account_friend_remove"), () => {
        const yes = button("primary", text("account_friend_remove"), async () => { message = await friends.remove(friend.id) ? "" : text("account_failed"); if (page === "friends") paint(); });
        row.replaceChildren(make("span", {}, make("b", { textContent: text("account_friend_remove_title", name) })),
          button("secondary", t.cancel, paint), yes);
        yes.focus();
      });
      remove.setAttribute("aria-label", text("account_friend_remove_named", name));
      row.append(remove);
      return row;
    })),
  );
}
