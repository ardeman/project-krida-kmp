import sow from "@res/raw/sfx_sow.m4a?url";
import store from "@res/raw/sfx_store.m4a?url";
import capture from "@res/raw/sfx_capture.m4a?url";
import win from "@res/raw/sfx_win.m4a?url";
import lose from "@res/raw/sfx_lose.m4a?url";
import die from "@res/raw/sfx_die.m4a?url";
import turn from "@res/raw/sfx_turn.m4a?url";
import tap from "@res/raw/sfx_tap.m4a?url";
import bgm from "@res/raw/bgm_congklak.m4a?url";

import { lang } from "./strings.js";

const files = { sow, store, capture, win, lose, die, turn, tap };
const VOLUME = { sow: 0.45, store: 0.6, die: 0.6, tap: 0.4 };
// Voice lines, by name: `your_turn` or `your_turn_en`.
const spoken = import.meta.glob("@res/raw/vo_{your_turn,their_turn,shoot,win,lose,draw,dice_off,roll_again,die_1,die_2,die_3,die_4,die_5,die_6}{,_en}.m4a", { query: "?url", import: "default", eager: true });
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
export let muted = localStorage.getItem("krida.muted") === "1";

/** Call from a tap: browsers allow sound only after one. */
export function startAudio() {
  playing = true;
  if (!context) {
    context = new AudioContext();
    for (const [name, url] of Object.entries(files)) load(name, url);
    for (const [name, url] of Object.entries(lines)) if (name.endsWith("_en") === (lang === "en")) load(`say:${name.replace(/_en$/, "")}`, url);
    music.src = bgm;
  }
  sync();
}

export function stopAudio() { playing = false; sync(); }

export function toggleMuted() {
  muted = !muted;
  localStorage.setItem("krida.muted", muted ? "1" : "0");
  sync();
}

function load(name, url) {
  fetch(url).then((r) => r.arrayBuffer()).then((b) => context.decodeAudioData(b)).then((b) => { buffers[name] = b; }).catch(() => {});
}

function start(name, volume) {
  if (muted || !playing || document.hidden || !buffers[name]) return null;
  const source = context.createBufferSource(), gain = context.createGain();
  source.buffer = buffers[name];
  gain.gain.value = volume;
  source.connect(gain).connect(context.destination);
  source.start();
  return source;
}

export const play = (name) => { start(name, VOLUME[name] ?? 1); };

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
  if (playing && !muted && !document.hidden) {
    context.resume();
    music.play().catch(() => {});
  } else {
    music.pause();
    context.suspend();
  }
}
document.addEventListener("visibilitychange", sync);
