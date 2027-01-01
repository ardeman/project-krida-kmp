// Penyusup, as the apps' PenyusupView: a night market with everyone's plates, and one panel. My clue
// turn and, around one page, the look at the word take the whole space.
import { WebMarket } from "@rules";
import * as audio from "../audio.js";
import { make, text } from "../dom.js";
import * as gl from "../gl.js";
import { face } from "../people.js";
import { lang } from "../strings.js";
import { calm, Cast } from "./cast.js";
import { button, heading, note, Party, row, swap } from "./party.js";
import { COLORS } from "./seats.js";

const CLUE_LIT_MS = 2500, SAID_MS = 4000;
const say = (name, ...values) => text(`penyusup_${name}`, ...values);
const EFFECT = { DEAL: "card", TURN: "turn", CLUE: "place", VOTE: "vote", UNMASK: "unmask", ESCAPE: "escape" };

let made = null;
const cast = () => (made ??= new Cast(new WebMarket(calm.matches)));

export const penyusup = {
  id: "penyusup",
  seats: { min: 3, max: 8, usual: 5 },
  turned: false,
  options: [],
  about: say("hint"),
  passing: say("detail_pass"),
  unmixed: true,
  lobby: () => "",
  rules: () => ["word", "clue", "vote", "guess", "score"].map((rule) => say(`rule_${rule}`)),
  backdrop(stage) {
    gl.show(cast(), stage);
    stage.prepend(make("div", { className: "backdrop sky market" }));
    cast().model = new WebMarket(calm.matches);
    cast().model.preview();
    return (width, height) => cast().resize(width, height);
  },
  dress() {},
  open: (ui) => new Penyusup(ui),
};

class Penyusup extends Party {
  /** The cues name the winner. */
  saysResult = true;
  /** All leaders win, even when that is everyone. */
  sharesWin = true;

  constructor(ui) {
    super(ui, cast(), say("title"), "market");
    this.chosen = -1;  // a clue, or the word being guessed
    this.lit = -1;     // whose newest clue is lit
    this.said = null;  // { seat, words }: the last ready-made line
    this.timers = [];
    this.cues = [];
    this.board = make("section", { className: "clues", hidden: true });
    this.cover = make("div", { className: "cover", hidden: true });
    this.el.append(this.board);
    ui.body.append(this.cover);
    this.fresh();
    this.sound();
  }

  /** A new match: a skip only lasted for the last one. */
  fresh() {
    this.still = this.ui.table.still = calm.matches;
    this.cast.model = new WebMarket(this.still);
    this.sync();
  }

  sync() { this.cast.model.show(this.ui.table, this.picked); }

  // —— What a seat sees ——

  word(index) { return this.ui.table.words(lang)[index]; }
  myWord() {
    const { table } = this.ui;
    if (table.viewer < 0) return [];
    return [note(table.word >= 0 ? say("word_is", this.word(table.word)) : say("you_impostor"), table.word >= 0 ? "mine" : "mine bad")];
  }
  wordCard(word) {
    const known = word >= 0;
    return make("div", { className: "secret" }, ...(known ? [note(say("secret_word")), make("strong", { textContent: this.word(word) })] : [make("strong", { className: "bad", textContent: say("you_impostor") })]),
      note(say(known ? "look_tip" : "impostor_tip")));
  }

  /** The 12 words; [mark] is the secret one. With [pick] they are buttons. */
  grid({ mark = -1, pick = null } = {}) {
    return make("div", { className: "words" }, ...this.ui.table.words(lang).map((word, i) => {
      if (!pick) return make("span", { textContent: word, className: i === mark ? "mark" : "" });
      const cell = make("button", { type: "button", textContent: word, onclick: () => { audio.play("tap"); pick(i); } });
      cell.setAttribute("aria-pressed", String(i === this.chosen));
      return cell;
    }));
  }

  // —— Painting ——

  paint() {
    const { ui } = this, { table, link } = ui, { phase, viewer: me } = table, name = (seat) => ui.name(seat);
    this.info.textContent = say("round", table.round, table.lastRound, table.title(lang));
    this.paintFrame();
    const targets = this.asking ? [...Array(table.seats).keys()].filter((seat) => seat !== me) : [...table.targets()];
    const clues = table.clues(lang);
    this.paintPlates((seat) => {
      const turn = phase === "clue" && table.acting(seat), said = this.said?.seat === seat ? this.said.words : "";
      return {
        line: said || (turn ? say("picking") : [...table.cluesOf(seat)].map((clue) => clues[clue]).join(" · ")),
        marks: table.voting && table.hasVoted(seat) ? "✓" : "",
        can: !this.beating && targets.includes(seat), picked: this.picked === seat, lit: !!said || this.lit === seat,
      };
    });
    const mine = phase === "clue" && me >= 0 && table.acting(me);
    this.el.classList.toggle("choosing", mine);
    this.board.hidden = !mine;
    if (mine) this.paintClues(clues);
    const looks = table.spoken && phase === "look";
    this.cover.hidden = !looks;
    if (looks) swap(this.cover, [table.round, table.turn], () => [this.peekCard(table.turn)]); else delete this.cover.dataset.key;
    if (!looks) this.cover.replaceChildren();

    const ready = [...Array(table.seats).keys()].filter((seat) => table.isReady(seat)).length;
    const put = (key, top, mid, low, lowKey = key) => {
      swap(this.top, ["top", ...key], top);
      swap(this.mid, ["mid", ...key, this.asking], mid);
      swap(this.low, ["low", ...lowKey], low);
    };
    const none = () => [], next = () => (me >= 0 && table.isReady(me) ? [note(say("waiting", ready, table.seats))]
      : [button(say(phase === "look" ? "got_it" : "next_round"), () => ui.act(() => (table.spoken ? table.advance() : table.done())))]);
    const key = [table.round, phase];
    if (this.beating && table.decided) return this.announce([say("who")], () => put(["scene"], () => [heading(say("who"))], none, none));
    if (phase === "look") {
      if (table.spoken) return put(key, none, none, none);
      return this.announce([say(table.word >= 0 ? "secret_word" : "you_impostor")], () => put(key, () => [this.wordCard(table.word)], none, next, [...key, table.isReady(me), ready]));
    }
    if (phase === "clue") {
      const title = mine ? say("your_clue") : say("their_clue", name(table.turn));
      return this.announce([title], () => put([...key, table.given, title], () => [heading(title), ...this.myWord()], () => [this.grid({ mark: table.word })], none));
    }
    if (phase === "talk") {
      return this.announce([say("who")], () => put(key, () => [heading(say("who")), note(say("talk", name(table.starter)))], () => [this.grid()],
        () => [row(button(say("accuse_nobody"), () => ui.act(() => table.accuse(-1)), { className: "secondary" }),
          button(this.picked >= 0 ? say("accuse", name(this.picked)) : say("tap_player"), () => ui.act(() => table.accuse(this.picked)), { disabled: this.picked < 0 }))], [...key, this.picked]));
    }
    if (table.voting) {
      const title = say(phase === "revote" ? "tie" : "who"), voted = [...Array(table.seats).keys()].filter((seat) => table.hasVoted(seat)).length, done = table.hasVoted(me);
      this.announce([title], () => put(key, () => [heading(title), ...this.myWord()],
        () => [note(this.asking ? say("about_who") : say("quick_talk"), this.asking ? "bad" : ""), this.chips(table.claimIds(), (id) => say(`claim_${id}`))],
        () => [this.count = note(""), ...(done ? [] : [row(button(say("abstain"), () => ui.act(() => table.vote(-1)), { className: "secondary" }),
          button(this.picked >= 0 ? say("choose", name(this.picked)) : say("tap_player"), () => ui.act(() => table.vote(this.picked)), { disabled: this.picked < 0 }))])], [...key, this.picked, done]));
      this.count.textContent = say("voted_count", voted, table.seats);
      return;
    }
    if (phase === "guess") {
      const guessing = table.spoken || table.impostor === me, theirs = say("their_guess", name(table.impostor));
      return this.announce([say("caught"), guessing && !table.spoken ? say("guess_tip") : theirs], () => put([...key, this.chosen],
        () => [heading(say("caught")), note(guessing && !table.spoken ? say("guess_tip") : theirs), ...(guessing ? [] : this.myWord())],
        () => [guessing ? this.grid({ pick: (i) => { this.chosen = i; this.paint(); } }) : this.grid({ mark: table.word })],
        () => (guessing ? [button(this.chosen >= 0 ? say("guess_word", this.word(this.chosen)) : say("guess"), () => ui.act(() => table.guessWord(this.chosen)), { disabled: this.chosen < 0 })] : [])));
    }
    // The round's result, also behind the match's.
    const title = say(table.caught ? "caught" : "escaped"), guessed = table.guess;
    const outcome = [say("was", name(table.impostor)), say("word_is", this.word(table.word)),
      ...(table.caught ? [guessed < 0 ? say("guess_none") : say(guessed === table.word ? "guess_right" : "guess_wrong", this.word(guessed))] : [])];
    this.announce([title, ...outcome], () => put(key, () => [heading(title), ...outcome.map((words) => note(words))], () => [this.scores()], table.finished ? none : next, [...key, me >= 0 && table.isReady(me), ready]));
  }

  /** Paints a panel and tells screen readers what it says. */
  announce(words, paint) {
    paint();
    this.ui.say(words.join(". "));
  }

  scores() {
    const { ui } = this, { table } = ui;
    const order = [...Array(table.seats).keys()].sort((a, b) => table.score(b) - table.score(a) || a - b);
    return make("ul", { className: "tally" }, ...order.map((seat) => make("li", {}, face(ui.avatar(seat), ui.link.frameOf(seat)), make("span", { textContent: ui.name(seat) }),
      make("i", { textContent: table.gained(seat) ? `+${table.gained(seat)}` : "" }), make("b", { textContent: table.score(seat) }))));
  }

  /** My turn: everybody's clues, the words and the 16 clues to pick from. */
  paintClues(clues) {
    const { ui } = this, { table } = ui;
    swap(this.board, [table.round, table.given, this.chosen], () => {
      const number = (seat) => { const el = make("em", { textContent: seat + 1 }); el.style.setProperty("--seat", COLORS[seat]); return el; };
      return [
        make("ul", { className: "given" }, ...[...Array(table.seats).keys()].map((seat) => make("li", { className: seat === table.viewer ? "now" : "" }, number(seat),
          make("span", {}, make("b", { textContent: ui.name(seat) }), make("small", { textContent: [...table.cluesOf(seat)].map((clue) => clues[clue]).join(" · ") || (seat === table.viewer ? say("picking") : "–") }))))),
        make("div", { className: "known" }, ...this.myWord(), this.grid({ mark: table.word })),
        make("div", { className: "choices" }, ...clues.map((clue, i) => {
          const by = table.giver(i), chip = make("button", { type: "button", disabled: by >= 0, onclick: () => { audio.play("tap"); this.chosen = i; this.paint(); this.board.querySelector('[aria-pressed="true"]')?.focus(); } }, clue);
          if (by >= 0) chip.append(number(by)); else chip.setAttribute("aria-pressed", String(i === this.chosen));
          return chip;
        }), button(this.chosen >= 0 ? say("give_clue", clues[this.chosen]) : say("your_clue"), () => ui.act(() => table.giveClue(this.chosen)), { disabled: this.chosen < 0 })),
      ];
    });
  }

  /** Around one page: [seat] looks at the word while holding a button. */
  peekCard(seat) {
    const { ui } = this, { table } = ui, last = [...Array(table.seats).keys()].filter((one) => !table.isReady(one)).length === 1;
    const secret = make("div", { className: "secret" }), hold = button(say("hold"), null, { className: "secondary hold" });
    const done = button(say(last ? "start_talk" : "pass_on"), () => ui.act(() => table.done()), { disabled: true });
    const hide = () => { secret.replaceChildren(note(say("no_peek"))); hold.classList.remove("held"); };
    const show = () => {
      if (hold.classList.contains("held")) return;
      audio.play("card");
      secret.replaceChildren(this.wordCard(table.peek(seat)));
      hold.classList.add("held");
      done.disabled = false;
    };
    hold.onpointerdown = (event) => { hold.setPointerCapture(event.pointerId); show(); };
    hold.onpointerup = hold.onpointercancel = hold.onlostpointercapture = hold.onblur = hide;
    hold.oncontextmenu = (event) => event.preventDefault();
    hold.onkeydown = (event) => { if (event.key === " " || event.key === "Enter") { event.preventDefault(); show(); } };
    hold.onkeyup = hide;
    hide();
    return make("div", { className: "card" }, make("h2", { textContent: say("give_phone", ui.name(seat)) }), secret, hold, done);
  }

  // —— Playing ——

  tap(seat) {
    if (this.asking) return this.tell(seat);
    const { table, ui } = this.ui;
    const targets = [...table.targets()];
    if (!targets.includes(seat)) { if (ui.canPoint) ui.point(seat); return; }
    this.picked = seat;
    this.sync();
    this.paint();
  }

  claim(seat, id, target) {
    const said = this.said = { seat, words: target >= 0 ? say(`say_${id}`, this.ui.name(target)) : say(`claim_${id}`) };
    this.cast.model.claim(seat, target);
    this.paint();
    this.ui.wait(SAID_MS).then(() => { if (this.said === said) { this.said = null; this.paint(); } });
  }

  async play() {
    const { ui } = this, { table } = ui, { phase, round, given } = table;
    table.settle();
    if (table.phase !== phase || table.round !== round) this.asking = "";
    if (table.phase !== phase || table.round !== round || table.given !== given) this.picked = this.chosen = -1;
    if (this.redealt()) this.fresh(); else this.sync();
    if (table.cues.length) this.sound();
    if (table.given > given) {
      const lit = this.lit = [...Array(table.seats).keys()].find((seat) => table.cluesOf(seat).includes(this.newest(given))) ?? -1;
      ui.wait(CLUE_LIT_MS).then(() => { if (this.lit === lit) { this.lit = -1; this.paint(); } });
    }
    this.paint();
    await this.watch();
    this.paint();
  }

  /** The clue given after the first [given] ones, in turn order. */
  newest(given) {
    const { table } = this.ui, seat = (table.starter + Math.max(given, table.given - 1)) % table.seats;
    return [...table.cluesOf(seat)].at(-1);
  }

  /** The shared cues in time; new ones cancel those still waiting. */
  sound() {
    this.cues = [...this.ui.table.cues];
    this.schedule(0);
  }

  schedule(from) {
    this.timers.forEach(clearTimeout);
    this.timers = this.cues.map(({ cue, at }) => setTimeout(() => {
      this.cues = this.cues.filter((one) => one.at > at);
      if (EFFECT[cue]) audio.play(EFFECT[cue]); else audio.say(cue.slice("SAY_".length).toLowerCase());
    }, at - from));
  }

  /** The rest of the match goes without scenes, and what this one was going to say is said now. */
  skip() {
    this.ui.table.still = true;
    super.skip();
    if (this.cues.length) this.schedule(this.cues[0].at);
  }

  heading() {
    const { table, link } = this.ui, leaders = [...table.leaders()];
    if (leaders.length < 2) return "";
    return !link.shared && leaders.includes(link.me) ? say("shared_win") : say("shared_names", leaders.map((seat) => link.nameOf(seat)).join(", "));
  }
  /** By points; the places only tell the leaders from the rest. */
  record(seat) {
    const { table } = this.ui, points = table.score(seat);
    return { score: points || undefined, place: 1 + [...Array(table.seats).keys()].filter((other) => table.score(other) > points).length };
  }
  detail() { return this.ui.link.shared ? "" : say("result_detail", this.ui.table.score(this.ui.link.me)); }
  score() { return this.scores(); }

  close() {
    this.timers.forEach(clearTimeout);
    super.close();
  }
}
