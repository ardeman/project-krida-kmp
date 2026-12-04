# Portrait and foldable layout mockup

Proposal for optional portrait and foldables (owner decision 2026-11-30). Open
[the mockup](portrait.svg). English is shown for review; implementation must include
matching Indonesian copy.

Approved by the owner (2026-11-30). Android and iOS adaptive stage, menu, rooms and Ludo
HUD shipped 2026-11-30; ular tangga, perang kapal and werewolf tall HUDs 2026-12-03.

## Goal

The app must be usable in **every orientation the device offers**, including:

| Device | Displays / shapes |
|---|---|
| Phone | Portrait and landscape |
| iPhone Duo | Outer cover + inner; each portrait and landscape; cover punch-hole camera |
| Galaxy Z Fold (e.g. Fold 8) | Cover + unfolded inner; portrait and landscape; no forced letterbox |

Pick layout from the **window aspect ratio**, not from a device name. Congklak (and gaple if
needed) still **force landscape** while that game is open.

## Design sizes

| Shape | Size (pt / dp) | Layout |
|---|---|---|
| Phone landscape (baseline) | **874 × 402** | Two columns (today) |
| Phone portrait | **402 × 874** | Stacked |
| Cover / Duo outer (narrow) | **320 × 700** | Stacked; clear punch-hole corner only |
| Unfolded inner / large square | **720 × 720** cap | Two columns, scaled up (same as today’s large-screen stage) |

Menus already shrink the left column on a narrow stage; keep that. Do **not** rotate the UI
90° to fake landscape once real portrait layouts ship (`LandscapeStage` turn stays only as a
fallback for landscape-locked games on an upright window).

## Home (Ludo selected)

**Tall window** (phone portrait, cover):

1. Die mark and account in the peach status / Dynamic Island ears; **Krida** letters on the
   next line under the die (peach, Congklak-title size, not on the brown card). Punch hole
   clears the leading corner on cover. Landscape keeps the full wordmark + account row.
2. **Game card** full width, top edge flush under the die + letters block (peach stays in the
   ears; brown does not reach the physical top).
3. **Play card** full width; Start visible without scrolling on 402 × 874 / 320 × 700.
4. Sound / language and banner at the bottom.

**Wide or square window** (phone landscape, unfolded inner):

- Keep today’s two-column home (game card | play card), scaled to fit.

## Game (Ludo · your turn · roll)

**Tall:** seats in a row under the header; board centred; die at the bottom.  
**Wide / square:** today’s left seats / centre board / right die.

Ular tangga and perang kapal follow the same pattern after Ludo. Room frames: centred card;
stack only when the window is tall.

## Out of scope for v1

- Congklak / gaple portrait boards (locked landscape; stage may still turn on an upright window).
- Flex / tabletop half-screen modes as a separate layout.
- A persistent “portrait mode” preference. System rotation when unlocked; a rotate
  button flips orientation when the system lock is on (decision 2026-12-03).
- Redesigning components or copy.

## Next after approval

1. [x] Record the sizes and aspect-ratio rule in `docs/design.md`.
2. [x] Android: free rotation where supported; lock landscape for congklak (/ gaple); adaptive
   home + Ludo; Fold cover + inner smoke.
3. [x] iOS: same + Duo cover punch hole in portrait.
4. [x] Extend HUD pattern to ular tangga, perang kapal and werewolf.
5. Device checks (phone portrait; Duo / Fold cover + inner if available).
