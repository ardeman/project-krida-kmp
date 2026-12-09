# Balok UI mockup

Draft for review. Open [the light and dark mockup](balok.svg). Landscape panels are 874 × 402.
Portrait panels are 402 × 874. English is shown for review; implementation must include the
Indonesian copy below.

An 8×8 block puzzle, the same play as Wood Crush: three pieces in a tray, drag one onto the
board, a full row or column clears. Pieces do not rotate. Working name **Balok**, game id
`balok`. Blocks are wood until placed, then they take that player's colour. The shipped board
is voxel wood on the usual backdrop. This SVG is the layout only.

## Rules (v1)

- **Seats:** 2–4. Each seat is a person or a computer. At least two seats filled, at least one person.
- **Board:** one shared 8×8 grid.
- **Tray:** three pieces. Place any one of them on empty cells. No rotation. A piece fits
  only when every cell of it is empty.
- **Turn:** one placement. When the tray is empty, three new pieces arrive.
- **Who goes first:** everyone throws a die. The highest plays first, then the next
  highest. A tie throws again. The die is only for the order; play has no die after that.
- **Clear:** a full row or a full column disappears. Several can clear from one placement.
  The player who placed scores 1 for each cell of the piece, plus 8 for each line cleared.
- **Clear animation** (both phones, the same burst, about half a second):
  1. The finished line flashes gold and swells (2D overlay).
  2. Each block cracks into four small cubes on the voxel board (shared `BalokShatter`,
     Filament / RealityKit) that fly outward, lift, spin and fade. A row and a column
     together burst on the cross.
  3. **+8** per line floats in the placer's colour and adds onto their score.
  4. The cells are empty holes again, then the turn passes.
  Status during the burst: **Line!** / **Baris!** A short wood crack plays with it. No
  extra animation when a placement clears nothing.
- **Out:** if none of the pieces left in the tray fit, that player is out and the turn passes.
  The game ends when one player is left.
- **Win:** the biggest score. A tie goes to the last player still in.
- **Modes:** this phone (pass-and-play or bots), nearby, online. Rooms reuse the existing
  screens. No new lobby.
- **Bots:** place the fitting piece that clears the most lines, else the largest piece that
  fits. Easy sometimes picks a smaller fit. Covered in shared tests when coded.

## Home

- Add **Balok** to the game switch. Card face: a wood board with a bar, a square and an L.
  Tagline "Clear a full line." / "Habiskan satu baris."
- Play card matches the others: **Play on** (This phone | Nearby | Online), seat tiles for
  2–4, one **Start**. No rule chips. Hint: place a block, a full row or column clears, no
  piece fits and you are out.
  "Letakkan balok. Baris atau kolom penuh hilang. Tidak ada yang muat, kamu gugur."

## Game screen

- **Portrait:** four score chips (red, blue, green, yellow), the 8×8 board, then the three
  pieces. The second row is one cell short of a clear.
- **Landscape:** the board on the left, the three pieces on the right.
- Header: back, **Balok**, sound, rules help. No die.
- Status: **Your turn** / **Giliranmu** · place a block / letakkan balok.
- **Line clear** panels are the burst, one frame in: gold line, cracking cubes, **+8**.
- Nearby and online add the usual 4-dot link cue on each score chip.

## Result

Same result card as the other games: rank by score, **To menu** / **Ke menu** and
**Play again** / **Main lagi** (host only in a room).

## Copy

| English | Indonesian |
|---|---|
| Clear a full line. | Habiskan satu baris. |
| Your turn | Giliranmu |
| Place a block. | Letakkan balok. |
| A full row or column clears. | Baris atau kolom penuh hilang. |
| Line! | Baris! |
| No piece fits, you are out. | Tidak ada yang muat, kamu gugur. |

## Implementation

- Shared rules and bot (2026-12-06): `BalokGame`, `BalokBot`.
- Android this-phone screen (2026-12-07): menu card, 2–4 seats, voxel board, tray, line burst.
- iOS this-phone screen (2026-12-07): the same screen.
- Nearby and online (2026-12-07): both apps host and join the existing room screens.
  The relay allows `balok` for 2–4 seats. A room uses seat-index colours.
