# Stars, level and missions mockup

Approved by the owner 2026-12-12: phase 2 of [progression.md](../progression.md). Open
[the light and dark mockup](stars.svg). Landscape panels are 874 × 402. English is shown
for review; Indonesian copy is below.

Free rewards for playing: XP → level on the home strip, Bintang earned from wins /
missions / streak / achievements, synced when signed in. No shop yet (phase 3). No
protocol change for rooms; guests stay device-only.

## Where it shows

### Home (every session)

Beside the account crown: a **compact progress pill** that opens Progress.

| Bit | Shows |
|---|---|
| Level | `Lv 7` in accent |
| Bar | XP into the current level (cream track, gold fill) |
| Stars | ★ balance (gold star + number) |

Portrait: the pill sits left of the crown on the same peach brand row (shrinks the spacer).
Landscape: between wordmark and crown. Guests see the same pill; a muted caption under
Progress says "Sign in to keep stars on every phone".

### Progress screen (tap the pill)

Reuses the room frame (back + title "Progress" / "Progres"). Two cards side by side
(stack when tall):

- **Left — Today:** login streak (day N of 7, flame), then the **3 daily missions** with
  progress `2/3`, a claim pill when done, and "Resets at midnight" (device local).
- **Right — Achievements:** scrollable list, one row per unlock (badge, title, ★ reward or
  "Done"). Locked rows stay muted with the target. The badge is drawn in code: a game glyph
  (congklak seeds, Ludo die, ladder, domino, ship, Balok blocks, Werewolf moon; trophy for
  "play every game", flame for the 7-day streak) on a disc in the game card's colour, inside
  a tier ring: bronze for a first win, gold for 10 wins, accent for the special ones. Locked:
  grey silhouette on a `track` disc, faded ring. Unlocked: a small accent check bottom right.

No shop link yet; stars are for later cosmetics.

### Result card (after the finale)

When the phone finishes a game for **you** (not a pure spectator, not a bot seat):

1. Existing card (title, ranking, history chip) unchanged.
2. A new **rewards row** under the detail: `+25 XP` · `+5 ★` (count-up 0.4 s, same
   reduce-motion rules as phase 1).
3. If a mission or achievement completed this game, a second chip: `Mission · +10 ★`.
4. Optional **Double stars** pill (rewarded ad, existing gate, once per finished game).
   `hapus_iklan` / later Plus: doubles for free without the ad. The button vanishes after
   claim or dismiss.
5. Level-up: a short toast over the card (`Level 8!`) with a soft haptic; does not block
   To menu / Play again.

Pass-and-play: only the human seat that just acted as "you" for that phone earns (same
seat `GameRecords` already tracks). Computers never earn. A draw still grants finish XP
(no win stars). Leaving mid-game earns nothing.

## Numbers (proposed)

| Source | XP | Stars |
|---|---|---|
| Finish a game (any outcome) | +10 | — |
| Win (1st, or your team in werewolf/gaple partners) | +15 more (25 total) | +5 |
| Claim a daily mission | — | +10 |
| Login streak day 1–6 (open the app that calendar day) | — | +2 |
| Streak day 7 | — | +15, then resets to day 1 |
| Achievement unlock | — | +20 |

**Level curve:** XP needed for level *n* → *n*+1 is `80 + 20×n` (Lv1→2: 100, Lv2→3: 120,
…). Soft-cap none in this phase; show `Lv N` even past 50.

**Daily missions:** exactly 3, drawn each local midnight from a fixed pool (shared ids so
Android and iOS count the same). Examples:

| Id | English | Counter |
|---|---|---|
| `play_any_1` | Play 1 game | finished games today |
| `win_any_1` | Win 1 game | wins today |
| `win_congklak_1` | Win 1 congklak | … |
| `win_ludo_1` | Win 1 ludo | … |
| `roll_six_3` | Roll 3 sixes | sixes you roll (ludo / ular) |
| `clear_line_2` | Clear 2 lines | balok clears |
| `capture_3` | Capture 3 times | congklak / ludo captures |
| `play_online_1` | Finish 1 online game | online finishes |

At most one mission per game id in the same day. Counters come from shared
`ProgressEvents` emitted by each game host path (and local this-phone), so both platforms
agree.

**Achievements (v1 set, permanent):** first win per game (7), "10 wins in \<game\>" (7),
"Play every game once" (1), "7-day streak once" (1). Each awards +20 ★ the first time only.

## Double stars

- Offered only when the result granted at least 1 ★ (a win, or a mission/achievement that
  landed on this card).
- Multiplies **that card's star grant** (win + any claim chips on the card), not the whole
  balance. XP is never doubled.
- Uses the existing rewarded gate copy pattern ("Watch an ad" / "Hapus iklan"); no new
  interstitial.

## Storage and sync

- **Guest:** SharedPreferences / UserDefaults via a small `ProgressStore` on each platform,
  driven by shared pure helpers (`Progression`, `Missions`, `Achievements`) for XP math,
  mission pick and achievement checks.
- **Signed in:** relay D1 ledger. On sign-in the phone **uploads device progress once** and
  the relay **keeps the max** of each counter (stars, XP, streak, achievement flags,
  today's mission progress) so a second phone never loses the higher side. Since 2026-12-15
  stars rise only within the relay's limits ([protocol.md](../protocol.md)). After that,
  grants go through `POST /v1/progress/grant` with an idempotency key per grant.
- Deleting the account deletes the ledger. Sign-out keeps the last synced snapshot on the
  device (playable offline); next sign-in re-merges with max.

### Relay (proposed)

| Call | Body / result |
|---|---|
| `GET /v1/progress` | `{ xp, level, stars, streak, streakDay, missions[], achievements[], dayKey }` |
| `POST /v1/progress/sync` | device snapshot → merged snapshot (first sign-in / reinstall) |
| `POST /v1/progress/grant` | `{ key, kind, amount?, meta? }` → updated snapshot (duplicate key = same result) |

Privacy / store: the relay keeps XP, stars, streak and achievement ids for signed-in
players; guests stay on device. Update [privacy](../) page and [store.md](../store.md) in
the same ship.

## Rules for the implementation

- Shared owns the numbers and mission/achievement definitions; platforms only store, draw
  UI and call the relay.
- Respect reduce motion: no count-up, instant numbers; level toast still shows.
- Ads interstitial after the card's buttons stays as today; Double stars is separate and
  earlier on the card.
- No cosmetics, shop, ranked or Plus in this phase.
- Size: star glyph drawn in code (vector), no new bitmap assets.

## Copy

| English | Indonesian |
|---|---|
| Progress | Progres |
| Level 8! | Level 8! |
| Lv 7 | Lv 7 |
| Today | Hari ini |
| Achievements | Lencana |
| Day 3 of 7 | Hari ke-3 dari 7 |
| Resets at midnight | Reset tengah malam |
| Claim | Ambil |
| Double stars | Gandakan bintang |
| +25 XP · +5 ★ | +25 XP · +5 ★ |
| Mission · +10 ★ | Misi · +10 ★ |
| Sign in to keep stars on every phone | Masuk agar bintang tersimpan di setiap ponsel |
| Play 1 game | Main 1 kali |
| Win 1 game | Menang 1 kali |
| Win 1 congklak | Menang 1 congklak |
| Roll 3 sixes | Lempar 3 angka 6 |
| Clear 2 lines | Hapus 2 baris |
| Capture 3 times | Tangkap 3 kali |
| Finish 1 online game | Selesaikan 1 main online |
| First congklak win | Menang congklak pertama |
| 10 congklak wins | 10 kali menang congklak |
| Play every game once | Mainkan semua permainan |
| 7-day streak | Streak 7 hari |

## Proposed answers to open bits

- **Timezone:** device local midnight for missions and streak (simpler; no server clock
  fight for guests).
- **Who earns:** only the local "you" seat; spectators and bots never.
- **Merge:** max on first sync, then server ledger with idempotent grants.
- **Werewolf / gaple partners:** a win for your team counts as a win for stars/XP.
- **Streak:** opening the app (reaching the menu) counts; no need to finish a game.

## After approval

Shared helpers + tests first, then Android UI (home pill, Progress, result row), then iOS
the same, then relay + smoke, then privacy/store lines. Device check: guest earn → sign-in
merge on two phones.

## Implementation (2026-12-12)

Shared `core/progress/` (`Progression`, `Missions`, `Achievements`, `ProgressEngine`) with
JVM tests. Android `progress/` and iOS `Progress/` store on device, home pill + Progress
screen, result rewards + Double stars on every game’s result card. Relay
`GET/POST /v1/progress*` in `accounts.ts` (D1 snapshot + grant keys); deploy with the next
relay push. `play_online` mission currently counts any linked game (`canEmote` / `linked`),
not only the WebSocket transport. Open: phone checks; privacy/store console paste when
shipping.
