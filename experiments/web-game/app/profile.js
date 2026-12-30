// The apps' Account screen: who is signed in with their friend code, beside the friends card.
import * as editor from "./profile-edit.js";
import { make, text } from "./dom.js";
import * as friends from "./friends.js";
import { icons } from "./icons.js";
import { face, paintFace } from "./people.js";
import { t } from "./strings.js";
import { WebKrida } from "@rules";

const $ = (id) => document.getElementById(id);
const CODE_LETTERS = 8; // Krida.FRIEND_CODE_LENGTH in shared/.
const ERRORS = { code_not_found: "not_found", bad_request: "not_found", own_code: "own", already_friends: "already", friends_full: "full", too_many_tries: "too_many" };
const LINK = "https://krida.ardeman.com/f/";

let visit = 0;       // an answer counts only while the screen that asked is still open
let code = "";       // the player's own, once the relay answered
let adding = false;

/** What was typed or pasted as a friend code; a friend link becomes its code. */
const clean = (typed) => typed.toUpperCase().replace(/^.*\/F\//, "").replace(/[^A-Z0-9]/g, "").slice(0, CODE_LETTERS);

/** Shows who is signed in, drawn in a ring of color [frame]. */
function paintMe(user, frame) {
  paintFace($("profile-face"), WebKrida.getInstance().wireAvatar(user.avatar ?? null, user.id ?? "", user.picture ?? null) ?? null, frame);
  $("account").textContent = user.name || t.player;
}

function editing(on) {
  for (const id of ["profile-me", "profile-friends"]) $(id).hidden = on;
  for (const id of ["edit-me", "edit-avatar"]) $(id).hidden = !on;
  $("profile").scrollTop = 0;
}
/** Back while editing drops the changes. False: to the menu. */
export function back() {
  if ($("edit-me").hidden) return false;
  editor.close();
  editing(false);
  $("edit").focus();
  return true;
}

/** Fills the screen for [user], in a ring of color [frame]; [onSaved] gets the player after an edit. */
export function open(user, frame, onSaved) {
  visit++;
  editing(false);
  paintMe(user, frame);
  $("edit").onclick = () => {
    editing(true);
    editor.open(user, frame, (saved) => {
      user = saved;
      onSaved(saved);
      paintMe(saved, frame);
      back();
    });
  };
  code = "";
  adding = false;
  $("profile-provider").textContent = user.provider ? text(user.provider === "apple" ? "account_with_apple" : "account_with_google") : "";
  $("friend-code").textContent = "…";
  $("friend-share").hidden = true;
  $("friend-share-label").textContent = text("online_share");
  $("friend-input").value = $("friend-error").textContent = "";
  $("friend-list").replaceChildren();
  $("friend-none").hidden = true;
  paintAdd();
  load();
}
export const close = () => { visit++; editor.close(); };

const paintAdd = () => { $("friend-add").disabled = adding || $("friend-input").value.length !== CODE_LETTERS; };

async function load() {
  const mine = visit;
  const found = await friends.list();
  if (mine !== visit) return;
  if (!found) return void ($("friend-error").textContent = text("account_failed"));
  code = found.code;
  $("friend-code").textContent = `${code.slice(0, 4)} ${code.slice(4)}`;
  $("friend-share").hidden = false;
  $("friend-none").hidden = found.friends.length > 0;
  $("friend-list").replaceChildren(...found.friends.map(row));
}

function row(friend) {
  const name = friend.name || t.player;
  const item = make("li");
  const action = (className, label, onclick) => make("button", { type: "button", className, textContent: label, onclick });
  const ask = make("button", { type: "button", className: "remove", innerHTML: icons.close, onclick: () => {
    const no = action("link quiet", t.cancel, () => { show(); ask.focus(); });
    const yes = action("link danger", text("account_friend_remove"), async () => {
      const mine = visit;
      no.disabled = yes.disabled = true;
      const gone = await friends.remove(friend.id);
      if (mine !== visit) return;
      $("friend-error").textContent = gone ? "" : text("account_failed");
      if (!gone) return show();
      await load();
      $("friend-input").focus();
    });
    item.replaceChildren(make("b", { textContent: text("account_friend_remove_title", name) }), no, yes);
    no.focus();
  } });
  ask.setAttribute("aria-label", text("account_friend_remove_named", name));
  const show = () => item.replaceChildren(face(friend.avatar), make("b", { textContent: name }), ask);
  show();
  return item;
}

for (const [id, name] of [["profile-title", "account_title"], ["edit", "account_edit"], ["friend-code-label", "account_friend_code"], ["friends-heading", "account_friends"],
  ["friend-add", "account_friend_add"], ["friend-none-title", "account_friends_empty_title"], ["friend-none-detail", "account_friends_empty_detail"]]) $(id).textContent = text(name);
$("friend-share").firstElementChild.innerHTML = icons.share;
$("friend-input").placeholder = text("account_friend_hint");
$("friend-input").setAttribute("aria-label", text("account_friend_hint"));

$("friend-input").oninput = () => {
  const input = $("friend-input"), value = clean(input.value);
  if (value !== input.value) input.value = value;
  $("friend-error").textContent = "";
  paintAdd();
};
$("friend-form").onsubmit = async (event) => {
  event.preventDefault();
  if ($("friend-add").disabled) return;
  const mine = visit;
  adding = true;
  paintAdd();
  const error = await friends.add($("friend-input").value);
  if (mine !== visit) return;
  adding = false;
  $("friend-error").textContent = error ? text(ERRORS[error] ? `account_friend_${ERRORS[error]}` : "account_failed") : "";
  if (!error) { $("friend-input").value = ""; load(); }
  paintAdd();
  $("friend-input").focus();
};
$("friend-share").onclick = async () => {
  const url = LINK + code;
  try {
    if (navigator.share) return await navigator.share({ text: text("account_friend_share_text", url) });
    await navigator.clipboard.writeText(url);
    $("friend-share-label").textContent = t.copied;
  } catch { /* Closed the share sheet; the code is on screen. */ }
};
