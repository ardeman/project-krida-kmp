import sow from "@res/raw/sfx_sow.m4a?url";
import store from "@res/raw/sfx_store.m4a?url";
import capture from "@res/raw/sfx_capture.m4a?url";
import win from "@res/raw/sfx_win.m4a?url";
import lose from "@res/raw/sfx_lose.m4a?url";
import die from "@res/raw/sfx_die.m4a?url";
import turn from "@res/raw/sfx_turn.m4a?url";
import tap from "@res/raw/sfx_tap.m4a?url";
import card from "@res/raw/sfx_card.m4a?url";
import link from "@res/raw/sfx_link.m4a?url";
import out from "@res/raw/sfx_out.m4a?url";
import peek from "@res/raw/sfx_peek.m4a?url";
import life from "@res/raw/sfx_life.m4a?url";
import miss from "@res/raw/sfx_miss.m4a?url";
import step from "@res/raw/sfx_step.m4a?url";
import place from "@res/raw/sfx_place.m4a?url";
import shatter from "@res/raw/sfx_shatter.m4a?url";
import domino from "@res/raw/sfx_domino.m4a?url";
import shuffle from "@res/raw/sfx_shuffle.m4a?url";
import hit from "@res/raw/sfx_hit.m4a?url";
import sunk from "@res/raw/sfx_sunk.m4a?url";
import vote from "@res/raw/sfx_vote.m4a?url";
import unmask from "@res/raw/sfx_unmask.m4a?url";
import escape from "@res/raw/sfx_escape.m4a?url";
import night from "@res/raw/sfx_night.m4a?url";
import dawn from "@res/raw/sfx_dawn.m4a?url";
import shot from "@res/raw/sfx_shot.m4a?url";
import bell from "@res/raw/sfx_bell.m4a?url";
import fire from "@res/raw/sfx_fire.m4a?url";
import fall from "@res/raw/sfx_fall.m4a?url";
import gong from "@res/raw/sfx_gong.m4a?url";
import kendang from "@res/raw/sfx_kendang.m4a?url";
import flourish from "@res/raw/sfx_flourish.m4a?url";
import balok from "@res/raw/bgm_balok.m4a?url";
import gaple from "@res/raw/bgm_gaple.m4a?url";
import perang_kapal from "@res/raw/bgm_perang_kapal.m4a?url";
import congklak from "@res/raw/bgm_congklak.m4a?url";
import urut_angka from "@res/raw/bgm_urut_angka.m4a?url";
import kata_berantai from "@res/raw/bgm_kata_berantai.m4a?url";
import ular_tangga from "@res/raw/bgm_ular_tangga.m4a?url";
import ludo from "@res/raw/bgm_ludo.m4a?url";
import penyusup from "@res/raw/bgm_penyusup.m4a?url";
import werewolf from "@res/raw/bgm_werewolf_night.m4a?url";
import werewolf_day from "@res/raw/bgm_werewolf_day.m4a?url";
import werewolf_vote from "@res/raw/bgm_werewolf_vote.m4a?url";
import { lang } from "./strings.js";

const files = { sow, store, capture, win, lose, die, turn, tap, card, link, out, peek, life, miss, step, place, shatter, domino, shuffle, hit, sunk, vote, unmask, escape, night, dawn, shot, bell, fire, fall, gong, kendang, flourish };
const songs = { congklak, urut_angka, kata_berantai, balok, gaple, perang_kapal, ular_tangga, ludo, penyusup, werewolf, werewolf_day, werewolf_vote }; // By game id; werewolf's own is for the night.
const VOLUME = { sow: 0.45, store: 0.6, die: 0.6, tap: 0.4, card: 0.7, link: 0.8, out: 0.8, peek: 0.7, life: 0.8, miss: 0.7, step: 0.45, place: 0.5, shatter: 0.9, domino: 0.6, shuffle: 0.7, hit: 0.85, vote: 0.6, unmask: 0.9, escape: 0.9, night: 0.75, dawn: 0.7, shot: 0.85, bell: 0.8, fire: 0.8, fall: 0.8, kendang: 0.9, flourish: 0.9 };
// Voice lines, by name: `your_turn` or `your_turn_en`.
const spoken = import.meta.glob("@res/raw/vo_{your_turn,their_turn,shoot,win,lose,draw,dice_off,roll_again,die_1,die_2,die_3,die_4,die_5,die_6,urut_wrong,urut_time,urut_hint,kata_life,kata_out,kata_food,kata_animals,kata_plants,kata_places,kata_things,kata_jobs,kata_sports,kata_nature,line_clear,combo,no_room,domino,gaple_block,pass,place_ships,hit,miss,sunk,ladder,snake,pick,home,captured,look,clue,who,revote,caught,escaped,guess,intro,night,wolves_wake,seer_wake,doctor_wake,witch_wake,dawn,peaceful,you_died,hunter_shot,successor,election,day,new_head,vote,lynched,no_lynch,town_win,wolves_win}{,_en}.m4a", { query: "?url", import: "default", eager: true });
const lines = Object.fromEntries(Object.entries(spoken).map(([path, url]) => [path.match(/vo_(\w+)\.m4a/)[1], url]));
const buffers = {};
let voice = null;
const music = new Audio();
music.loop = true;
const MUSIC = 0.35, DUCKED = MUSIC * 0.35;
music.volume = MUSIC;
music.preload = "none";
let context;
let playing = false;
/** Two switches, as in the apps: effects with the voice, and music. Before, one button turned off both. */
const MUTED = { sound: "krida.soundOff", music: "krida.musicOff" };
if (localStorage.getItem("krida.muted") === "1") for (const key of Object.values(MUTED)) localStorage.setItem(key, "1");
localStorage.removeItem("krida.muted");
/** Whether `sound` or `music` is on. */
export const isOn = (kind) => localStorage.getItem(MUTED[kind]) !== "1";

/** Call from a tap: browsers allow sound only after one. */
export function startAudio() {
  playing = true;
  if (!context) {
    context = new AudioContext();
    for (const [name, url] of Object.entries(files)) load(name, url);
    for (const [name, url] of Object.entries(lines)) if (name.endsWith("_en") === (lang === "en")) load(`say:${name.replace(/_en$/, "")}`, url);
  }
  sync();
}

/** The song of game [id], from now on. */
export function setMusic(id) {
  if (music.dataset.song === id) return;
  music.dataset.song = id;
  music.src = songs[id];
  sync();
}

export function stopAudio() { playing = false; sync(); }

export function toggle(kind) {
  localStorage.setItem(MUTED[kind], isOn(kind) ? "1" : "0");
  if (!isOn("sound")) voice?.stop();
  sync();
}

function load(name, url) {
  fetch(url).then((r) => r.arrayBuffer()).then((b) => context.decodeAudioData(b)).then((b) => { buffers[name] = b; }).catch(() => {});
}

function start(name, volume, rate = 1) {
  if (!isOn("sound") || !playing || document.hidden || !buffers[name]) return null;
  const source = context.createBufferSource(), gain = context.createGain();
  source.buffer = buffers[name];
  source.playbackRate.value = rate;
  gain.gain.value = volume;
  source.connect(gain).connect(context.destination);
  source.start();
  return source;
}

export const play = (name, rate) => { start(name, VOLUME[name] ?? 1, rate); };

/** Speaks a line over the music, in place of the one still speaking. */
export function say(line) {
  const next = start(`say:${line}`, 1);
  if (!next) return;
  voice?.stop();
  voice = next;
  music.volume = DUCKED;
  next.onended = () => { if (voice === next) { voice = null; music.volume = MUSIC; } };
}

function sync() {
  if (!context) return;
  const heard = playing && !document.hidden;
  if (heard) context.resume(); else context.suspend();
  if (heard && isOn("music") && music.src) music.play().catch(() => {}); else music.pause();
}
document.addEventListener("visibilitychange", sync);
