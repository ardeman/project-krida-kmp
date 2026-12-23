# Penyusup illustration and motion

Approved by the owner (2026-12-23). Open [the animated mockup](penyusup-animation.html) in a browser.
Parent: [penyusup.md](penyusup.md). The page is a 2D sketch of layout and motion; the app draws it
as 3D voxels. The impostor in it is an example.

## Idea

Players sit around a mat at an Indonesian **night market**: stalls, string lights, a slow Ferris
wheel, a ballot box in the middle. One cast and one fixed camera for the whole match, as in the
[Werewolf village](werewolf-village.md), but a place of its own.

## Motions

| Moment | Length | Motion |
|---|---|---|
| Idle | always | light sway and blinks, flickering lights; also the menu card |
| Look | until ready | everyone lifts a card; it goes down when that seat is ready |
| Clue | 2.5 s | the speaker hops, the clue shows in a bubble, others turn to them |
| Vote | 0.6 s each | a paper flies into the box when a seat has voted; never shows for whom |
| Caught | 4 s | a spotlight goes round, stops on the accused, the mask flies off |
| Escaped | 3 s | the impostor puts on the mask and vanishes in smoke |
| Match won | 4 s | the leaders jump under confetti; several on equal points |

**No motion may give the impostor away.** Before the result every seat moves the same way, and the
animator only gets the seat's own view of the state. The spotlight's path is the same length
whoever is accused, and it runs only once the vote is settled.

## Where it shows

- **Your clue turn:** words and clue chips, as in the approved mockup. No scene; the chips need the
  room.
- **Others' turns, vote and results:** the scene fills the board area, with name plates over the
  figures. While voting, tap a figure to pick it; its clue stays on the plate.
- **Pass the phone:** the scene shows for talking, accusing and the result, not while peeking.
- A tap skips a motion, and later ones are then skipped for that player that match. Timers never
  wait. With the system's reduced motion setting, show the end pose only.

## Build

- Built in shared (2026-12-23): `PenyusupMarket` (meshes, camera) and `PenyusupMarketAnimator`
  (all motion), so Filament and RealityKit only copy matrices. It reuses the Werewolf villager,
  bubble and highlight meshes. Your own seat is always at the front.
- The app passes each state to `applyState`; the animator starts the motions itself. Quick talk
  goes through `claim`.
- Still native: the night sky colour, dimming the lights by `gloom`, a warm lamp over the spot
  node (without it the accused stays dark), and the clue text in a bubble above `clueSeat`.
- All meshes from code: no new dependency or image files. Bake the menu card like the others.
- Android (2026-12-23): the scene fills the board area and the controls sit beside it, or under
  it in portrait. The clue board covers the scene instead of hiding it: a hidden `TextureView`
  stops drawing. In the front row the name plates go under the feet, so they hide no faces.
- No new wire fields.
- Sound (card flip, paper, drum roll, smoke puff) is a separate step.
