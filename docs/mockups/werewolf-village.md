# Werewolf village board

Approved by the owner 2026-12-03 (`1A 2A 3A 4A`). Open [the storyboard](werewolf-village.svg).
Each panel is 874 × 402. English on the SVG; ship EN + ID when built.

The centre panel is a live **voxel village ring** for the whole match. Phase moments are
short motions on that same cast — not separate cutscenes. Chrome stays; the old seat
column is gone — compact nameplates sit above each figure (owner, 2026-12-10).
Parent UI: [werewolf.md](werewolf.md).

## Idea

- **Board:** 5–8 tiny code-drawn chibis in a ring (seat colour / account tint). Always
  visible while the game runs.
- **State on figures:** alive upright; dead dim / seated / sunk; Kepala desa small badge;
  soft highlight on “your seat”, vote target, or acting seat.
- **Atmosphere:** lighting follows phase (night moon, dawn wash, day warm) without swapping
  to a different scene.
- **Beats:** optional ~2 s motions at Night / Dawn / Lynch on the same ring (Skip; timer
  does not wait). After one Skip in a match, later beats auto-skip for that player.

This replaces the “cutscene strip” idea: one cast, one camera, continuous board.

## Layout

```
[ chrome ]    [ village ring + nameplates + phase label ]    [ chrome ]
              [ claim chips / actions under or over ring ]
```

- Landscape: ring in the centre column (today’s phase card slot); left rail is back + title only.
- Tall / portrait: ring under the header (no seat strip), above bottom controls.
- Fixed wide camera — no gameplay zoom.
- Phase actions, claim chips and timers stay native UI on top of / below the ring; they are
  not voxel props. Seat nameplates are native overlays projected from
  `WerewolfVillage.seatLabelAnchor` (not 3D text). Night / vote / hunter picks use those
  nameplates (no bottom seat chip row); claim-target chips in the claim sheet stay.

## Motions (v1)

| Moment | When | Motion |
|--------|------|--------|
| Idle | Always | Light idle sway; dead stay still |
| Night | Enter `NIGHT` | Light dims, moon up; ring huddles slightly — **no wolf reveal** |
| Dawn | Enter `DAWN` | Dawn light; dead sink/fade; peaceful night = stretch only |
| Lynch | Lynch resolves | Focus ring on voted seat; that figure sinks |
| Win | Game over | Town or wolves short pose (~2 s) on the same ring with / before the result card |
| Discuss / vote | Day | Target / top-voted seat gets a soft ground ring (UI still does the pick) |

Optional later: private “you died” flash on your figure only.

**v2 (2026-12-07)** replaces the table above: night = villagers lie down along the ring with
Zzz (no huddle); dawn victims stay down, sink and leave a gravestone; lynch victim walks
toward the fire, falls, gravestone; claims turn heads to the speaker (hop + bubble); open
votes turn voters to their target with a lean; town win jumps + spin, wolves win cower and
the fire dims. Scenery: campfire, huts, pines, stars, moon, glowing eyes in the trees.
Code: `WerewolfVillage` (meshes, camera) and `WerewolfVillageAnimator` (all motion).

**Out of scope v1:** night-action FX (peek / protect / poison), lip-sync, unique role meshes
(beyond tint + Kepala desa badge), free camera. Seat-strip → board nameplates shipped
2026-12-10 (native overlays, not 3D text).

## Skip & timing

- Skip on beat (and tap ring during a beat). Always available.
- One Skip → auto-skip later beats for that player that match.
- Phase rules and timers do not wait on motion; prefer cutting the beat over blocking input.
- No new wire fields for v1 (guests mirror from phase / public deaths like today).

## Audio / platforms

Reuse phase VO / SFX. Same board on Android and iOS (shared timing; native meshes). Menu
card: since 2026-12-07 the real village (`WerewolfVillage.previewState()`), baked with
`scripts/bake-card-previews.sh` like the other games; the wolf-silhouette art is gone.

## Decisions (locked 2026-12-03)

| # | Pick | Meaning |
|---|------|---------|
| 1 | **A** | Persistent village ring for the whole match |
| 2 | **A** | Night + Dawn + Lynch motions (~2 s, Skip) |
| 3 | **A** | Town / wolves win pose in v1 (~2 s) |
| 4 | **A** | Skip once → auto-skip later beats that match (that player) |

Rejected for v1: phase-card-only centre; beats-only ring; Dawn-only motions; no win pose;
per-beat Skip only; settings toggle instead of Skip.
