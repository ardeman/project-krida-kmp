// Editing the player's name and avatar, as the apps' AccountEdit.
import * as account from "./account.js";
import { make, text } from "./dom.js";
import { chips, segments } from "./panel.js";
import { face, paintFace } from "./people.js";
import { WebKrida } from "@rules";

const $ = (id) => document.getElementById(id);
const rules = WebKrida.getInstance();
const themes = rules.avatarThemes(), colors = rules.avatarColors();
const GOOGLE = "g"; // Avatar.GOOGLE in shared/.
const ERRORS = { bad_name: "account_edit_bad_name", bad_avatar: "account_edit_bad_avatar" };

let visit = 0;        // an answer counts only while the edit that sent it is still open
let user, frame, done;
let first, emoji, background;     // the avatar at the start, and the one picked
let picture = null, google = false, hadGoogle = false; // the Google picture, if there is one, and whether it is picked
let tab, theme, saving;

/** Starts editing [player]; [onDone] gets the player as saved. */
export function open(player, ring, onDone) {
  visit++;
  [user, frame, done] = [player, ring, onDone];
  first = rules.avatarPick(player.avatar ?? null, player.id ?? "");
  [emoji, background] = first;
  picture = player.provider === "google" && rules.isGooglePicture(player.picture ?? null) ? player.picture : null;
  hadGoogle = rules.isGooglePicture(player.avatar ?? null);
  google = hadGoogle && !!picture;
  tab = "emoji";
  theme = themes.find((one) => one.emoji.includes(emoji)).id;
  saving = false;
  $("edit-name").value = player.name ?? "";
  $("edit-error").textContent = "";
  $("edit-google").hidden = !picture;
  if (picture) paintFace($("edit-google").firstElementChild, picture);
  paintName();
  paintPicker();
}
export const close = () => { visit++; };

function paintName() {
  $("edit-count").textContent = `${$("edit-name").value.length}/24`;
  $("edit-save").disabled = saving || !$("edit-name").value.trim();
}

const pick = (change) => { change(); google = false; $("edit-error").textContent = ""; paintPicker(); };

function choice(key, label, on, picture, onclick) {
  const button = make("button", { type: "button", onclick }, picture);
  button.dataset.key = key;
  button.setAttribute("aria-label", label);
  button.setAttribute("aria-pressed", String(on));
  return button;
}

function emojiGrid() {
  const { emoji: all, glyphs } = themes.find((one) => one.id === theme);
  // Still pictures here; only the big one moves.
  return make("div", { className: "avatars" }, ...[...all].map((index, i) =>
    choice(`emoji-${index}`, glyphs[i], !google && index === emoji, face(rules.avatar(index, background, false)), () => pick(() => { emoji = index; }))));
}

function colorGrid() {
  return make("div", { className: "avatars colors" }, ...colors.map((color, i) => {
    const dot = make("i");
    dot.style.background = color;
    return choice(`color-${i}`, `${text("account_avatar_background")} ${i + 1}`, !google && i === background, dot, () => pick(() => { background = i; }));
  }));
}

function paintPicker() {
  // The page is for Krida Plus, whose avatars move.
  paintFace($("edit-face"), google ? picture : rules.avatar(emoji, background, true), frame);
  $("edit-google").setAttribute("aria-pressed", String(google));
  const root = $("edit-picker");
  const at = root.contains(document.activeElement) && document.activeElement.dataset.key;
  const row = root.querySelector(".chips")?.scrollLeft, list = root.querySelector(".avatars"), top = list?.scrollTop, shown = list?.dataset.list;
  const parts = [segments("avatar-tab", [["emoji", "account_avatar_emoji"], ["background", "account_avatar_background"]], tab, (next) => { tab = next; paintPicker(); })];
  if (tab === "emoji") parts.push(chips("avatar-theme", themes.map(({ id }) => [id, `account_avatar_${id}`]), theme, (next) => { theme = next; paintPicker(); }), emojiGrid());
  else parts.push(colorGrid());
  root.replaceChildren(...parts);
  const chipRow = root.querySelector(".chips"), grid = root.querySelector(".avatars");
  if (chipRow) {
    const chip = chipRow.querySelector('[aria-pressed="true"]');
    chipRow.scrollLeft = row ?? chip.offsetLeft - chipRow.offsetLeft - (chipRow.clientWidth - chip.offsetWidth) / 2;
  }
  grid.dataset.list = tab === "emoji" ? theme : tab;
  if (shown === grid.dataset.list) grid.scrollTop = top;
  if (at) root.querySelector(`[data-key="${at}"]`)?.focus({ preventScroll: true });
}

for (const [id, name] of [["edit-hint", "account_edit_hint"], ["edit-cancel", "nearby_cancel"], ["edit-save", "account_edit_save"], ["edit-avatar-title", "account_avatar"]]) $(id).textContent = text(name);
$("edit-google").lastElementChild.textContent = text("account_avatar_google");
$("edit-name").setAttribute("aria-label", text("account_player"));

$("edit-name").oninput = () => { $("edit-error").textContent = ""; paintName(); };
$("edit-google").onclick = () => { google = true; $("edit-error").textContent = ""; paintPicker(); };
$("edit-cancel").onclick = () => $("profile-back").click();
$("edit-me").onsubmit = async (event) => {
  event.preventDefault();
  if ($("edit-save").disabled) return;
  const mine = visit;
  // Only a new pick is sent, so a shape from an older app stays one until then.
  const changed = hadGoogle || emoji !== first[0] || background !== first[1];
  const avatar = google ? (hadGoogle ? null : GOOGLE) : changed ? rules.avatar(emoji, background, false) : null;
  saving = true;
  paintName();
  const answer = await account.save($("edit-name").value.trim(), avatar);
  if (mine !== visit) return;
  saving = false;
  paintName();
  if (answer.user) return done(answer.user);
  $("edit-error").textContent = text(ERRORS[answer.error] ?? "account_failed");
};
