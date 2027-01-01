// Werewolf, as the apps' WerewolfView: the village with everyone's plates and one panel. Around one
// page the night goes from hand to hand behind a cover, with the same card for every role.
import { WebVillage } from "@rules";
import * as audio from "../audio.js";
import { make, text } from "../dom.js";
import * as gl from "../gl.js";
import { face } from "../people.js";
import { calm, Cast } from "./cast.js";
import { button, heading, note, Party, row, swap } from "./party.js";

const say = (name, ...values) => text(`werewolf_${name}`, ...values);
const CLASSIC = "werewolf_village_classic";
const FEED = 48, HOLD_MS = 5000; // Everyone keeps the page at least this long at night.
const PROMPT = { werewolf: "pick_victim", seer: "peek", doctor: "protect", witch: "poison_someone" };
const ASK = { vote: "vote_lynch", sheriff_elect: "vote_sheriff", hunter: "hunter_shoot", successor: "name_successor" };
const PHASE = { night: "night", discuss: "discuss", vote: "vote", sheriff_elect: "election", hunter: "hunter", successor: "successor", finished: "result" };
const WAKE = { werewolf: "wolves_wake", seer: "seer_wake", doctor: "doctor_wake", witch: "witch_wake" };

let made = null, look = CLASSIC, built = "";
/** The scene, with a village of its own for every match. */
function village() {
  const model = new WebVillage(look);
  if (!made) made = new Cast(model);
  else {
    made.model = model;
    if (built !== look) made.build();
  }
  built = look;
  return made;
}

export const werewolf = {
  id: "werewolf",
  seats: { min: 5, max: 8, usual: 8 },
  turned: false,
  options: [],
  about: say("hint"),
  passing: say("detail_pass"),
  unmixed: true,
  lobby: () => "",
  rules: () => ["setup", "wolves", "town", "sheriff", "win"].map((rule) => say(`rule_${rule}`)),
  backdrop(stage) {
    const cast = village();
    gl.show(cast, stage);
    stage.prepend(make("div", { className: "backdrop sky night" }));
    cast.model.preview();
    return (width, height) => cast.resize(width, height);
  },
  dress(player) { look = player?.villageId ?? CLASSIC; },
  open: (ui) => new Werewolf(ui),
};

const roleName = (role) => say(`role_${role || "unknown"}`);
const tag = (role, words = roleName(role)) => make("b", { className: `role ${role}`, textContent: words });

class Werewolf extends Party {
  /** The narrator names the winner. */
  saysResult = true;

  constructor(ui) {
    super(ui, village(), say("title"), "village");
    this.cover = make("div", { className: "cover", hidden: true });
    ui.body.append(this.cover);
    this.fresh(false);
    this.announce(null);
  }

  /** A new match. */
  fresh(renew = true) {
    if (renew) village();
    this.still = calm.matches;
    this.claims = [];
    this.heal = null;     // the witch's answer about tonight's victim
    this.sinks = [];      // who falls in a scene that has not ended yet
    this.told = new Set();
    this.reading = !this.ui.link.shared && this.ui.table.day === 1 && this.ui.table.night; // the role card is open
    this.picked = -1;
    this.sync();
  }

  sync() {
    const { table } = this.ui, me = table.viewer;
    const focus = this.picked >= 0 ? this.picked : table.voting ? table.topVoted : me >= 0 && table.alive(me) ? me : -1;
    this.cast.model.show(table, focus);
  }

  // —— Painting ——

  paint() {
    const { ui } = this, { table, link } = ui, { phase, viewer: me, night } = table, name = (seat) => ui.name(seat);
    const running = this.beating || table.finished, title = this.beating === "dawn" ? say("phase_dawn") : say(`phase_${PHASE[phase]}`);
    this.info.textContent = `${say("day_n", table.day)} · ${title}`;
    this.scene.classList.toggle("night", night && this.beating !== "lynch");
    this.paintFrame();
    const targets = this.targets();
    this.paintPlates((seat) => {
      const out = !table.alive(seat) && !this.sinks.includes(seat);
      const role = table.finished ? "" : table.revealed(seat) || (seat !== me && table.role(seat)) || (seat === table.peeked ? table.peekedRole : "");
      return {
        line: [out ? say("dead") : "", role ? roleName(role) : ""].filter(Boolean).join(" · "),
        marks: `#${seat + 1}${table.sheriff === seat ? " ★" : ""}${table.hasVoted(seat) ? " ✓" : ""}`,
        can: targets.includes(seat), picked: this.picked === seat, out,
      };
    });
    this.paintCover();

    const fallen = [...table.deaths()].filter((seat) => seat !== me), byDay = [...table.causes()].some((cause) => cause === "lynch" || cause === "hunter");
    const news = running || night ? "" : fallen.length ? say(byDay ? "day_deaths" : "dawn_deaths", fallen.map(name).join(", "))
      : table.discussing && !table.deaths().length ? say("peaceful_night") : "";
    const role = me >= 0 ? table.role(me) : "";
    const top = (words, ...more) => {
      ui.say([news, words].filter(Boolean).join(". "));
      swap(this.top, [role, news, words, ...more, table.finished], () => [
        make("div", { className: "status" }, ...(role ? [make("button", { type: "button", className: "tag", disabled: table.finished, onclick: () => { this.reading = true; this.paint(); } }, tag(role))] : []),
          ...(news ? [note(news, fallen.length ? "bad" : "")] : [])), heading(words), ...more.map((line) => note(line))]);
    };
    const low = (key, build) => swap(this.low, key, build);
    if (running) { top(title); swap(this.mid, [], () => []); return low([], () => []); }
    if (table.discussing) return this.paintTalk(top, low);

    const living = [...table.living()], voted = table.voting ? [say("vote_progress", living.filter((seat) => table.hasVoted(seat)).length, living.length)] : [];
    if (night) swap(this.mid, [], () => []); else this.paintFeed();
    if (link.shared) {
      if (night) { top(say("waiting_others")); return low([], () => []); }
      const seat = table.turn;
      top(`${name(seat)}: ${say(ASK[phase])}`, say("tap_hint"), ...voted);
      return low([phase, seat, this.picked], () => [row(...(phase === "vote" ? [button(say("abstain"), () => ui.act(() => table.abstain()), { className: "secondary" })] : []),
        button(this.picked >= 0 ? text("penyusup_choose", name(this.picked)) : text("penyusup_tap_player"), () => ui.act(() => table.pick(this.picked)), { disabled: this.picked < 0 }))]);
    }
    if (!table.canAct) {
      const gone = !table.alive(me);
      top(say(gone ? "you_died" : "waiting_others"), ...voted);
      if (gone) this.paintFeed();
      return low([], () => []);
    }
    const witch = night && role === "witch";
    if (witch && this.healing()) {
      top(say("heal_ask"));
      return low(["heal"], () => [button(say("heal"), () => this.answer(true)), button(say("skip_heal"), () => this.answer(false), { className: "secondary" })]);
    }
    top(say(night ? PROMPT[role] ?? "waiting_others" : ASK[phase]), ...(targets.length ? [say("tap_hint")] : []), ...voted);
    if (witch) return low(["poison", this.heal], () => [button(say("skip_poison"), () => ui.act(() => table.potions(!!this.heal, -1)), { className: "secondary" })]);
    low([phase], () => (phase === "vote" ? [button(say("abstain"), () => ui.act(() => table.abstain()), { className: "secondary" })] : []));
  }

  paintTalk(top, low) {
    const { ui } = this, { table, link } = ui, me = table.viewer;
    if (link.shared) {
      top(text("pass_talk"));
      swap(this.mid, [], () => []);
      return low(["talk"], () => [button(text("pass_start_vote"), () => ui.act(() => table.openVote()))]);
    }
    const alive = table.alive(me), living = [...table.living()], ready = ` · ${living.filter((seat) => table.isReady(seat)).length} / ${living.length}`;
    top(say(alive ? "phase_discuss" : "you_died"), ...(this.asking ? [text("penyusup_about_who")] : !this.claims.length && alive ? [say("discuss_hint")] : []));
    this.paintFeed();
    low(["talk", alive, this.asking, ready, table.isReady(me)], () => (!alive ? [] : [this.chips(table.claimIds(), (id) => say(`claim_${id}`, "…")),
      table.isReady(me) ? note(say("discuss_you_ready") + ready) : button(say("discuss_ready") + ready, () => ui.act(() => table.ready()))]));
  }

  paintFeed() {
    const name = (seat) => this.ui.name(seat);
    swap(this.mid, ["feed", this.claims], () => [make("ul", { className: "feed" }, ...this.claims.map(({ seat, id, target }) =>
      make("li", { textContent: say("claim_bubble", name(seat), say(`claim_${id}`, target >= 0 ? name(target) : "")) })))]);
    this.mid.scrollTop = this.mid.scrollHeight;
  }

  /** My role, or around one page the person whose turn it is tonight. */
  paintCover() {
    const { ui } = this, { table, link } = ui, me = table.viewer;
    const card = link.shared && !this.beating && !ui.busy ? table.card() : null, reading = this.reading && me >= 0 && !this.beating && !table.finished;
    this.cover.hidden = !card && !reading;
    this.cover.classList.toggle("solid", !!card);
    if (this.cover.hidden) { delete this.cover.dataset.key; return this.cover.replaceChildren(); }
    swap(this.cover, card ? [table.deals, table.day, card.seat] : ["role", table.role(me)], () => {
      if (card) return [this.passCover(card)];
      audio.play("card");
      const role = table.role(me);
      return [make("div", { className: "card" }, note(say("role_title")), make("h2", {}, tag(role)), note(say(`role_blurb_${role}`)), button(text("penyusup_got_it"), () => { this.reading = false; this.paint(); }))];
    });
  }

  passCover(card) {
    return make("div", { className: "card" }, make("h2", { textContent: text("penyusup_give_phone", this.ui.name(card.seat)) }), note(text("penyusup_no_peek")),
      button(text("penyusup_got_it"), () => { audio.play("card"); this.cover.replaceChildren(this.nightCard(card)); }));
  }

  /** One height and one flow for every role, so nobody can tell them apart from a distance. */
  nightCard(card) {
    const { ui } = this, { table } = ui, name = (seat) => ui.name(seat), { role, acts } = card;
    const seer = acts && role === "seer", witch = acts && role === "witch", mates = [...card.mates], theirs = [...card.matePicks];
    let pick = -1, heal = false, held = false;
    const chosen = note("", "chosen"), done = button(text("pass_night_done"), () => { done.disabled = true; table.finishNight(pick, heal); this.paint(); });
    const choices = [...card.targets].map((seat) => ({ seat, el: make("button", { type: "button", textContent: `${seat + 1}  ${name(seat)}`, onclick: () => { audio.play("tap"); pick = witch && pick === seat ? -1 : seat; refresh(); } }) }));
    const extra = card.canHeal ? make("button", { type: "button", className: "heal", textContent: say("heal"), onclick: () => { audio.play("tap"); heal = !heal; refresh(); } })
      : note(role !== "werewolf" ? "" : mates.length ? text("pass_wolf_mates", mates.map((mate, i) => (theirs[i] < 0 ? name(mate) : `${name(mate)} → ${name(theirs[i])}`)).join(", ")) : text("pass_wolf_alone"));
    const refresh = () => {
      for (const { seat, el } of choices) {
        // What the seer learned stands.
        el.disabled = (seer && pick >= 0) || (witch && !card.canPoison);
        el.setAttribute("aria-pressed", String(seat === pick));
      }
      if (card.canHeal) extra.setAttribute("aria-pressed", String(heal));
      chosen.textContent = pick < 0 ? "" : seer ? `${name(pick)}: ${roleName(table.peek(pick))}` : text("pass_your_pick", name(pick));
      done.disabled = !held || (pick < 0 && card.needsPick);
    };
    ui.wait(HOLD_MS).then(() => { held = true; refresh(); });
    refresh();
    const grid = make("div", { className: "chips picks" }, ...choices.map(({ el }) => el));
    grid.style.setProperty("--rows", Math.ceil(table.living().length / 2));
    return make("div", { className: "card night-card" }, note(`${name(card.seat)} · ${say("role_title")}`), make("h2", { textContent: roleName(role) }), note(say(`role_blurb_${role}`), "blurb"),
      make("div", { className: "extra" }, extra), heading(acts ? say(PROMPT[role]) : text("pass_suspect")), grid, chosen, done);
  }

  // —— Playing ——

  healing() { return this.ui.table.healLeft && this.heal === null; }

  /** Whom a tap may be about now. */
  targets() {
    const { table } = this.ui, me = table.viewer;
    if (this.beating || table.finished) return [];
    if (this.asking) return [...table.living()].filter((seat) => seat !== me);
    if (table.night && me >= 0 && table.role(me) === "witch" && (this.healing() || !table.poisonLeft)) return [];
    return [...table.targets()];
  }

  answer(heal) {
    const { ui } = this, { table } = ui;
    this.heal = heal;
    if (table.poisonLeft) this.paint(); else ui.act(() => table.potions(heal, -1));
  }

  tap(seat) {
    const { ui } = this, { table, link } = ui;
    if (this.asking) return this.tell(seat);
    if (!this.targets().includes(seat)) { if (ui.canPoint) ui.point(seat); return; }
    if (link.shared) {
      this.picked = seat;
      this.sync();
      return this.paint();
    }
    ui.act(() => (table.night && table.role(link.me) === "witch" ? table.potions(!!this.heal, seat) : table.pick(seat)));
  }

  claim(seat, id, target) {
    this.claims = [...this.claims, { seat, id, target }].slice(-FEED);
    this.cast.model.claim(seat, target);
    this.paint();
  }

  /** The first scene, before any move. */
  idle() { this.scenes(); }

  async play() {
    const { table } = this.ui, { phase, day, peeked } = table, votes = this.votes(), turn = table.turn;
    const key = this.key();
    table.settle();
    const again = this.redealt();
    if (again) this.fresh();
    if (again || table.phase !== phase || table.day !== day) { this.asking = ""; this.heal = null; }
    if (again || table.phase !== phase || table.turn !== turn) this.picked = -1;
    if (table.voting && table.phase === phase && this.votes() > votes) audio.play("vote");
    if (table.peeked >= 0 && table.peeked !== peeked) audio.play("peek");
    this.sync();
    if (again || this.key() !== key) this.announce(again ? null : phase);
    await this.scenes();
    this.paint();
  }

  votes() { const { table } = this.ui; return [...table.living()].filter((seat) => table.hasVoted(seat)).length; }
  key() { const { table } = this.ui; return `${table.phase} ${table.day} ${[...table.deaths()]}`; }

  /** Plays every scene the board still owes. */
  scenes() { return (this.running ??= this.run().finally(() => { this.running = null; })); }

  async run() {
    for (let beat = this.ui.table.beat(); beat; beat = this.ui.table.beat()) {
      this.sinks = [...beat.sinks];
      this.cast.model.play(beat);
      this.beating = beat.name;
      if (beat.name === "lynch") audio.play("fire"); else if (beat.name === "dawn" && this.sinks.length) audio.play("fall");
      if (this.still) this.cast.skip(); else this.cast.wake();
      this.paint();
      await this.cast.over();
      this.sinks = [];
      this.beating = false;
      this.paint();
    }
  }

  /** The narrator, one line after the other; a new phase cuts the old one off. */
  async announce(previous) {
    const { ui } = this, { table } = ui, { phase, day, viewer: me } = table;
    const deaths = [...table.deaths()], causes = [...table.causes()], calls = [...table.calls()], town = table.townWon;
    const turn = this.speech = {}, stale = () => this.speech !== turn;
    audio.setMusic(phase === "night" ? "werewolf" : table.voting ? "werewolf_vote" : "werewolf_day");
    const effect = async (name, ms) => { if (stale()) return; audio.play(name); await ui.wait(ms); };
    const line = async (name, ms = 0) => { if (stale()) return; audio.say(name); await ui.wait(ms); };
    const dawn = async () => {
      const key = `${day} ${deaths}`;
      if (this.told.has(key) || (deaths.length && causes.every((cause) => cause === "lynch"))) return;
      this.told.add(key);
      await effect("dawn", 350);
      await line(deaths.length ? "dawn" : "peaceful", 4300);
      if (deaths.includes(me) && causes[deaths.indexOf(me)] !== "lynch") await line("you_died", 1800);
    };
    const voted = previous === "vote";
    if (previous === "hunter" && causes.includes("hunter")) await effect("shot", 900);
    switch (phase) {
      case "night":
        if (!previous && day === 1) await line("intro", 4900);
        else if (voted) await line(causes.includes("lynch") ? "lynched" : "no_lynch", 4300);
        await effect("night", 350);
        await line("night", 5000);
        for (const role of calls) if (WAKE[role]) await line(WAKE[role], 4100);
        return;
      case "hunter": case "successor":
        if (voted) await line("lynched", 4300); else await dawn();
        return line(phase === "hunter" ? "hunter_shot" : "successor");
      case "sheriff_elect":
        await dawn();
        return line("election");
      case "discuss":
        await dawn();
        if (previous === "sheriff_elect" || previous === "successor") { await effect("bell", 700); await line("new_head", 2500); }
        return line("day");
      case "vote": return line("vote");
      default: await ui.wait(400); return line(town ? "town_win" : "wolves_win");
    }
  }

  heading() { return say(this.ui.table.townWon ? "town_wins" : "wolves_win"); }
  /** A side wins, not a player. */
  champions() {
    const { table, link } = this.ui, side = table.townWon ? "town" : "wolves", mine = !link.shared && [...table.places()][link.me] === 1;
    return {
      banner: mine ? say(table.townWon ? "town_wins_you" : "wolves_win_you") : this.heading(),
      entries: [{ name: text(`finale_team_${side}`), color: table.townWon ? "#3e9b4f" : "#c0392b", mine }],
    };
  }
  detail() { return say("day_n", this.ui.table.day); }
  /** Everyone's role, open now. */
  score() {
    const { ui } = this, { table } = ui;
    return make("ul", { className: "roles" }, ...[...Array(table.seats).keys()].map((seat) => {
      const role = table.revealed(seat) || table.role(seat);
      return make("li", {}, face(ui.avatar(seat), ui.link.frameOf(seat)), tag(role, `${ui.name(seat)} · ${roleName(role)}`));
    }));
  }
}
