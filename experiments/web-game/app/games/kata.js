// Kata Berantai, as the apps' KataView: everyone's lives, the word to continue from and one text
// field. No 3D board, because the keyboard covers half the screen.
import * as audio from "../audio.js";
import { paintRing } from "../dice.js";
import { make, text } from "../dom.js";
import * as gl from "../gl.js";
import { lang as language, t } from "../strings.js";
import { centerIn } from "../points.js";
import { Seats } from "./seats.js";

const HURRY_S = 5, LAST_MISS_MS = 1500;
const SAY = { SAY_TURN: "your_turn", SAY_LIFE: "kata_life", SAY_OUT: "kata_out", SAY_WIN: "win", SAY_LOSE: "lose" };
const EFFECT = { DEAL: "card", TURN: "turn", LINK: "link", LIFE: "life" };
const REFUSED = { need_word: "empty", wrong_letter: "letter", word_used: "used", wrong_category: "category", not_listed: "unknown" };
/** The words a room takes, readable without the setting's label. */
const langName = (lang) => text(`kata_lang_${lang === "both" ? "mixed" : lang}`);
const wordsLine = ({ lang }) => `${text("kata_lang")}: ${langName(lang)}`;

/** [word] with its last letter, and the first when [first], in the accent color. */
function linked(word, first = false) {
  const letters = [...word], last = letters.pop() ?? "", start = first ? letters.shift() ?? "" : "";
  return [make("i", { textContent: start }), letters.join(""), make("i", { textContent: last })];
}

function hearts(el, lives, total) {
  el.replaceChildren(make("span", { className: "hearts", textContent: "♥".repeat(lives) }), make("span", { textContent: "♥".repeat(Math.max(total - lives, 0)) }));
  el.setAttribute("role", "img");
  el.setAttribute("aria-label", text("kata_lives", lives));
}

export const kata = {
  id: "kata_berantai",
  seats: { min: 2, max: 8, usual: 4 },
  turned: false,
  /** The keyboard is up during a game: the page fits in what it leaves. */
  typing: true,
  options: [
    // A player search takes words of both languages, as in the apps.
    { key: "lang", label: text("kata_lang"), value: language, standard: "both", choices: ["id", "en", "both"].map((lang) => [lang, text(`kata_lang_${lang}`)]), hint: () => text("kata_hint") },
  ],
  lobby: wordsLine,
  rules: (options) => [wordsLine(options), ...["word", "category", "time", "round", "win", "list"].map((rule) => text(`kata_rule_${rule}`))],
  backdrop(stage) {
    gl.hide();
    stage.prepend(make("div", { className: "backdrop chain", ariaHidden: "true" },
      ...["kucing", "gajah", "harimau", "unta", "anjing", "gurita"].map((word, i) => make("b", {}, ...linked(word, i > 0)))));
    return () => {};
  },
  dress() {},
  open: (ui) => new Kata(ui),
};

class Kata {
  /** The cues name the winner, after the last lost life. */
  saysResult = true;

  constructor(ui) {
    this.ui = ui;
    const { table } = ui;
    gl.hide();
    this.waiting = [];
    this.seats = new Seats(ui);
    this.info = make("small");
    this.lines = make("div", { className: "lines" });
    this.ring = make("span", { className: "ring" });
    this.refusal = make("p", { className: "refusal", role: "alert" });
    this.out = make("p", { className: "out", textContent: text("kata_you_out"), hidden: true });
    this.input = make("input", { type: "text", maxLength: table.maxLength, autocomplete: "off", autocapitalize: "none", spellcheck: false, enterKeyHint: "send" });
    this.input.setAttribute("autocorrect", "off");
    this.input.oninput = () => {
      // The field stays usable between turns so the keyboard does not jump.
      if (!table.canAct) this.input.value = "";
      this.refuse("");
      this.buttons();
    };
    this.quit = make("button", { type: "button", className: "secondary", textContent: text("kata_give_up"), onclick: () => ui.act(() => table.giveUp()) });
    this.go = make("button", { className: "primary", textContent: text("kata_send") });
    // A tap on a button must not close the keyboard.
    for (const button of [this.quit, this.go]) button.onpointerdown = (event) => event.preventDefault();
    this.form = make("form", { noValidate: true, onsubmit: (event) => { event.preventDefault(); this.send(); } }, this.quit, this.input, this.go);
    this.next = make("h2");
    this.cover = make("div", { className: "cover", hidden: true }, make("div", { className: "card" }, this.next,
      make("button", { type: "button", className: "primary", textContent: text("perang_kapal_continue"), onclick: () => { table.take(); ui.resume(); } })));
    ui.head.append(make("h2", { textContent: text("kata_title") }), this.info);
    ui.tools.prepend(ui.react);
    ui.body.append(make("div", { className: "kata" }, this.seats.el, make("div", { className: "word" }, this.lines, this.ring), this.refusal, this.form, this.out), this.cover);
    if (ui.canPoint) this.seats.pills.forEach((pill, seat) => { pill.el.onclick = () => ui.point(seat); });
    this.sound();
  }

  at(spot) { return this.seats.pills[spot] ? centerIn(this.seats.pills[spot].el) : null; }

  layout(width, height) {
    // A phone on its side with the keyboard up leaves room for the word and one row.
    this.ui.hud.classList.toggle("tight", height < 260);
    this.ui.hud.classList.toggle("roomy", height >= 420);
  }

  /** [word] was turned down for [reason]; "" clears it. */
  refuse(reason, word = "") {
    const key = REFUSED[reason];
    this.refusal.textContent = key ? text(`kata_refused_${key}`, word, this.ui.table.letter.toUpperCase()) : "";
  }

  send() {
    const { ui } = this, { table } = ui, word = this.input.value.trim();
    this.input.focus();
    if (!table.canAct) return;
    this.sent = word;
    let reason = null;
    ui.act(() => { reason = table.play(word); return reason === ""; });
    if (reason) this.refused(reason);
  }

  /** The rules, here or at the host, did not take the word. False for any other refusal. */
  refused(reason) {
    if (REFUSED[reason]) {
      this.refuse(reason, this.sent);
      audio.play("miss");
    }
    return true; // A word that crossed the end of the turn: the table already shows why.
  }

  buttons() {
    const { table } = this.ui, mine = table.canAct;
    this.quit.disabled = !mine;
    this.go.disabled = !mine || !this.input.value.trim();
  }

  paint() {
    const { ui } = this, { link, table } = ui, { turn, phase } = table;
    const category = table.categoryTitle(language), words = langName(table.lang);
    this.info.textContent = `${text("kata_round", table.round, category)} · ${words}`;
    this.seats.paint((line, seat, el) => {
      hearts(line, table.lives(seat), table.startLives);
      el.classList.toggle("gone", !table.lives(seat));
    });
    const you = (seat) => seat === link.me && !link.shared, line = (name, ...parts) => make("p", { className: name }, ...parts);
    const ended = () => (table.ended !== "miss" ? text("kata_dead_end") : you(table.endedSeat) ? text("kata_you_missed") : text("kata_missed", ui.name(table.endedSeat)));
    const lost = table.ended ? [line("lost", ended()), ...(table.example ? [line("small", text("kata_example", table.example))] : [])] : [];
    let lines;
    if (table.finished) lines = lost;
    else if (phase === "intro") {
      lines = [...lost, line("small", text("kata_new_category")), line("big", make("i", { textContent: category })), line("", text("kata_first_word", table.opener)),
        line("small", you(turn) ? text("kata_you_start") : text("kata_starts", ui.name(turn)))];
    } else {
      const trail = table.words();
      lines = [...(trail.length > 1 ? [line("small trail", trail.slice(-5, -1).join(" → "))] : []), line("small context", `${category} · ${words}`), line("big", ...linked(table.word)),
        line("", make("i", { textContent: text("kata_next_letter", table.letter.toUpperCase()) })),
        line("small whose", you(turn) ? text("kata_your_turn") : link.isBot(turn) || !link.isLocal(turn) ? text("kata_their_turn", ui.name(turn)) : ui.name(turn))];
    }
    if (ui.notice) lines.push(line("small notice", ui.notice));
    this.lines.replaceChildren(...lines);
    paintRing(this.ring, table.finished ? 0 : ui.seconds, table.turnSeconds);
    this.ring.hidden = table.finished || !ui.seconds;
    const out = !link.shared && !table.lives(link.me);
    this.form.hidden = out || table.finished;
    this.out.hidden = !out || table.finished;
    this.input.placeholder = phase === "play" ? `${table.letter.toUpperCase()}…` : "";
    this.input.setAttribute("aria-label", text("kata_placeholder", table.letter.toUpperCase()));
    this.next.textContent = t.turnOf(ui.name(turn));
    this.cover.hidden = !table.covered;
    this.buttons();
    ui.say(this.lines.innerText);
  }

  /** The last seconds of one's own turn are heard. */
  tick(seconds) { if (this.ui.table.canAct && seconds <= HURRY_S && seconds > 0) audio.play("step"); }

  /** The table is still and the next seat may act. */
  idle() {
    const { table } = this.ui;
    if (table.covered) return this.cover.querySelector("button").focus();
    if (table.canAct && !document.querySelector("dialog[open]")) this.input.focus();
  }

  /** Plays the snapshot's cues in time; a newer one cancels those still waiting. */
  sound() {
    const { table } = this.ui, { category } = table;
    for (const { cue, at } of table.cues) {
      this.waiting.push(setTimeout(() => {
        if (EFFECT[cue]) audio.play(EFFECT[cue]);
        else audio.say(cue === "SAY_CATEGORY" ? `kata_${category}` : SAY[cue]);
      }, at));
    }
  }

  async play() {
    const { ui } = this, { table } = ui;
    const { round, turn } = table, count = table.words().length, mine = ui.link.isLocal(turn), over = table.finished;
    table.settle();
    if (table.cues.length) {
      this.waiting.forEach(clearTimeout);
      this.waiting = [];
      this.sound();
    }
    if (table.round !== round || (mine && table.words().length > count)) this.input.value = "";
    this.refuse("");
    this.paint();
    if (!table.finished || over) return;
    this.input.blur();
    await ui.wait(LAST_MISS_MS); // Who lost the last life, before the result covers it.
  }

  best(seat) { return text("kata_lives", this.ui.table.lives(seat)); }
  detail() { return text("kata_result_detail", this.ui.table.round); }
  bubble(seat) { return this.seats.bubble(seat); }

  close() {
    this.waiting.forEach(clearTimeout);
    this.ui.hud.classList.remove("tight", "roomy");
  }
}
