# Win celebration mockup

Approved by the owner 2026-12-12: phase 1 of [progression.md](../progression.md). Open
[the light and dark mockup](celebration.svg). Landscape panels are 874 × 402, portrait
402 × 874. English is shown for review; the Indonesian copy is below.

Every game ends with the same moment, then the same result card it has today with more
life in it. No currency, no new screen, no protocol change: each phone plays it locally
from the final state, so the host and the guests see the same thing.

## The finale (about 3 seconds, a tap skips to the card)

Chosen package (owner, 2026-12-12), after research on fighting-game finishers (hit-stop,
slow motion, banner slam), result-screen choreography (Skillz: 2–3 s, staggered reveal,
tap to skip) and Supercell reward flows. Storyboard panels 1–8 in the SVG.

| Time | What happens | Sound | Haptic |
|---|---|---|---|
| 0.0–0.2 s | **Hit-stop**: the winning move freezes, a gold-white flash, cinema bars slide in | low bass thump | heavy tap |
| 0.2–1.0 s | The last move replays in **slow motion**, the 3D camera pushes in on the pit, pawn, tile or cell that decided it | slowed move sound | — |
| 1.0–1.5 s | **Banner slam**: "You win!" / "Ayu wins!" drops in with a bounce, gold **shockwave** rings, voxel **fireworks** in the winner's colour | **gong** | strong hit on the gong, crackle after |
| 1.5–2.2 s | The board **cracks into voxels** that rush to the centre (Balok shatter, reversed) | **kendang** roll building up | rising buzz |
| 2.2–3.0 s | The cubes assemble a spinning **voxel trophy** with a band in the winner's colour, light rays, name plate "You · Champion" | short gamelan flourish | success pattern |
| 3.0 s | The trophy shrinks into the result card, which slides up | — | — |

- **3–4 players** (ludo, ular tangga, balok, gaple, werewolf): a **voxel podium** instead of
  the trophy; pawns hop on 4th → 3rd → 2nd → 1st, confetti over first place.
- **Werewolf**: the team wins; the trophy band is the village or wolf colour and the plate
  lists the winners.
- Everyone sees the same finale in the winner's colour; the loser's phone uses a softer
  haptic and no "Champion" plate for itself.
- Shared `WinFinale` (in `shared/`) describes the cube targets (trophy and podium shapes),
  the timeline and the board-to-trophy mapping, so Filament and RealityKit play the same
  thing. The cubes and trophy are built in code with vertex colours, no assets.
- Sound: gong, kendang and gamelan flourish are new short clips (budget under 150 KB total,
  same format as the current SFX). Haptics: Core Haptics patterns on iOS,
  `VibrationEffect.Composition` on Android (fallback to a one-shot on API 29).
- Performance: at most ~300 cubes on screen; the Pixel XL (API 29) drops fireworks to half.

## Result card

The existing card per game (title, ranking, To menu / Play again), with:

- **Title:** "You win!" with a trophy in a gold circle and a gold card border; a loss is
  "So close!" when you were near (second place, or within the game's margin below), else
  "Ayu wins!".
- **Detail line:** one or two stats from the final state (table below), plus "new best!"
  when it beats this device's record for that game.
- **Scores count up** from 0 in the ranking (0.6 s), your row on a `chip` highlight.
- **Loss line** (optional, a chip row): a kind nudge from local history, e.g. "Best: 2nd ·
  keep going" / "3 wins so far".
- Confetti keeps falling slowly behind the card for a win. Buttons unchanged.

| Game | Banner pill | Card detail | "So close" when |
|---|---|---|---|
| Congklak | 67 seeds · 36 ahead | seeds in your store, captures | lost by ≤ 6 seeds |
| Ludo | — | pawns home, captures | 2nd with 3 home |
| Ular tangga | — | rolls, ladders climbed | 2nd within 10 squares |
| Gaple | round points | rounds won | lost by ≤ 10 points |
| Perang kapal | ships left | hit rate | 1 ship short |
| Balok | points · lines | points, lines, new best | lost by ≤ 20 points |
| Werewolf | Village / Wolves win | your role, days survived | — (team result, no "so close") |

## Small feedback during play

- Haptics: capture (light), rolling a six or a ladder (light), line clear (medium), being
  captured (soft double). One switch with sound in settings ("Getar" / "Vibration"), default on.
- Pit / token bounce when seeds or a pawn land (0.15 s), no new sound.

## Rules for the implementation

- Respects **reduce motion** (Android animator scale 0 / `Settings.Global`, iOS
  `accessibilityReduceMotion`): no slow motion, camera move, shatter or fireworks; the
  trophy (or podium) fades in still, then the card.
- A finale plays once per game; Play again and a new Gaple round skip straight to the board.
- Runs inside the game's `GameLifetime`: leaving, Play again or screen removal stops the
  burst, the count-up and the fanfare at once. A tap skips to the card.
- The interstitial (`Ads.afterGame`) is unchanged: it still comes after the card's buttons.
- Personal bests and the win count are stored on the device only in this phase.

## Copy

| English | Indonesian |
|---|---|
| You win! | Kamu menang! |
| Ayu wins! | Ayu menang! |
| So close! | Nyaris! |
| new best! | rekor baru! |
| 67 seeds · 36 ahead | 67 biji · unggul 36 |
| Best: 2nd · keep going | Terbaik: ke-2 · terus coba |
| 3 wins so far | Sudah 3 kali menang |
| Vibration | Getar |
| You · Champion | Kamu · Juara |
| Ayu · Champion | Ayu · Juara |
| Village wins! / Wolves win! | Warga menang! / Serigala menang! (reuse the werewolf strings) |

## Implementation (2026-12-12)

The finale is in on Android (`ui/WinFinale.kt`, Filament) and iOS (`Support/WinFinale.swift`,
RealityKit), driven by shared `core/games/WinFinale.kt`. Each game wraps its result card in
`WinFinaleGate` and puts `finalePush` on its screen. Differences from the plan above:

- No slow-motion replay of the last move: the whole screen freezes, flashes and pushes in.
- The board does not break itself: the app backdrop fades over it while voxel rubble
  breaks out where it sits. Podium pawns drop in by height rather than hopping one by one.
- Haptics are one-shots (iOS notification / impact generators, Android
  `performHapticFeedback`), not Core Haptics or `VibrationEffect` patterns. The Pixel XL
  plays the full fireworks.
- Werewolf shows one team trophy ("Town · Champion" / "Desa · Juara"), not the winners' names.
- A draw (congklak) or a game without a winner goes straight to the card.
- Debug builds on iOS: `-demoWinFinale <places>` plays it over a sample board and
  `-finaleHold <seconds>` freezes it, for screenshots.

Result card (2026-12-12): in on Android and iOS. Stats use what the final state already
holds (no cumulative capture / roll counters yet — congklak is seeds ± margin, balok /
gaple points, ludo homes, ular square, perang ships + hit rate, werewolf day). Soft
confetti and count-up skip when reduce-motion is on.

In-play haptics + Getar toggle (2026-12-12): settings cog next to sound/music; default on.
Wired on congklak (tembak), ludo (six, capture / being captured), ular tangga (six, ladder /
snake), balok (line clear). Finale haptics honour the same switch.

Still open from this mockup: pit / token bounce (0.15 s) when seeds or a pawn land.

## Later

- Game-specific finales (seeds pour into the winner's store, dominoes fall in a chain,
  ships explode in a row), one game at a time, starting with congklak.
- A shareable "Best moment" clip of the last seconds with the Krida mark.
