# Cosmetics mockup

Approved for phase 3 of [progression.md](../progression.md) (2026-12-12). Open
[the light and dark mockup](cosmetics.svg). Landscape panels are 874 × 402. English is shown
for review; Indonesian copy is below.

Spend Bintang on looks only: per-game board / piece skins, avatar frames, and emote packs.
No paid currency, no gameplay advantage. Voxel meshes and colours built in code (no
textures), so the install stays under the size budget.

## Where it shows

### Home

The Progress pill stays. Beside it (or under Progress on the Progress screen): a **Shop**
entry — a secondary pill "Shop" / "Toko" that opens the shop. No new home clutter beyond
that one control.

### Shop + Locker (one screen, two tabs)

Reuses `NearbyFrame` (back + title "Shop" / "Toko"). Two tabs under the header:

| Tab | Shows |
|---|---|
| **Shop** | Catalogue grid: icon preview, name, ★ price (or "Plus"), Owned / Buy |
| **Locker** | Owned items grouped by slot; tap to Equip / Equipped |

Filters as a chip row: All · Congklak · Ludo · Ular · Gaple · Kapal · Balok · Werewolf ·
Frame · Emotes. Default **All**. Tall windows stack the filter then the grid.

Buy spends stars immediately (confirm chip: "Buy for 80 ★?" Cancel / Buy). Not enough
stars → muted Buy + "Need 20 more ★". Plus-only items: locked for non-Plus with "Krida
Plus" chip (opens a short Plus teaser card in this phase — paywall lands in phase 5; until
then the chip is disabled copy only, or we ship Plus-only items as locked placeholders).

**Proposed for this phase:** Plus-only items are listed and show "Coming with Plus"; they
cannot be bought yet. Free / star items work fully.

### In play

- Equipped board / piece skin replaces the default look on **this phone** always.
- In nearby / online rooms, each seat's equipped cosmetics travel on the wire (below) so
  everyone sees that player's frame, pawn skin and emote pack. Unknown ids → default.
- This-phone vs computers: only your cosmetics matter; bots stay default.

## Catalogue (v1)

Ids are stable strings. Prices in ★. All drawn in code.

### Avatar frames (seat ring / Account badge)

| Id | Name | Price | Notes |
|---|---|---|---|
| `frame_default` | None | free (owned) | Current ring |
| `frame_gold` | Gold ring | 60 | Soft gold rim |
| `frame_seed` | Seed wreath | 80 | Congklak-seed dots |
| `frame_plus` | Plus badge | Plus | Reserved; locked until phase 5 |

### Emote packs

| Id | Name | Price | Contents |
|---|---|---|---|
| `emotes_default` | Classic | free | Today's six presets |
| `emotes_ramai` | Ramai | 100 | Four extra bilingual presets (e.g. "Mantap!", "Sabar…") |
| `emotes_plus` | Plus pack | Plus | Locked until phase 5 |

Equipped pack = which extras appear in the emote picker; default always available.

### Per-game skins

One **board** (or table) skin and one **piece** skin slot per game that needs them. v1 ships
a small set; more rows can land later without a protocol bump (unknown ids fall back).

| Game | Slot | Id | Name | Price |
|---|---|---|---|---|
| Congklak | board | `congklak_board_teak` | Teak | free |
| Congklak | board | `congklak_board_ebony` | Ebony | 120 |
| Congklak | seeds | `congklak_seeds_classic` | Classic | free |
| Congklak | seeds | `congklak_seeds_jade` | Jade | 80 |
| Ludo | pawns | `ludo_pawn_classic` | Classic | free |
| Ludo | pawns | `ludo_pawn_clay` | Clay chibi | 100 |
| Ludo | dice | `dice_classic` | Classic | free |
| Ludo | dice | `dice_gold` | Gold pips | 60 |
| Ular tangga | board | `ular_board_classic` | Classic | free |
| Ular tangga | board | `ular_board_batik` | Batik path | 120 |
| Gaple | tiles | `gaple_tile_classic` | Classic | free |
| Gaple | tiles | `gaple_tile_ivory` | Ivory | 100 |
| Perang kapal | ships | `kapal_ship_classic` | Classic | free |
| Perang kapal | ships | `kapal_ship_pinisi` | Pinisi | 100 |
| Balok | pieces | `balok_classic` | Classic | free |
| Balok | pieces | `balok_candy` | Soft candy | 80 |
| Werewolf | ring | `werewolf_village_classic` | Classic | free |
| Werewolf | ring | `werewolf_village_dusk` | Dusk lights | 120 |

Dice skin is shared by ludo and ular tangga (one equipped dice id).

## Equipped state

Per player (device + relay when signed in):

```
frame, emotes, dice,
congklakBoard, congklakSeeds,
ludoPawns, ularBoard, gapleTiles, kapalShips, balokPieces, werewolfRing
```

Defaults = the free `*_classic` / `frame_default` / `emotes_default` ids. Equipping an
unowned id is ignored. Buying auto-equips.

## Wire (optional fields, `protocol` stays 1)

On `hello` and each `players[]` entry, optional:

```json
"cosmetics": {
  "frame": "frame_gold",
  "emotes": "emotes_ramai",
  "dice": "dice_gold",
  "congklakBoard": "congklak_board_ebony",
  "congklakSeeds": "congklak_seeds_jade",
  "ludoPawns": "ludo_pawn_clay",
  "ularBoard": "ular_board_batik",
  "gapleTiles": "gaple_tile_ivory",
  "kapalShips": "kapal_ship_pinisi",
  "balokPieces": "balok_candy",
  "werewolfRing": "werewolf_village_dusk"
}
```

Fields may be omitted when default. Host copies the guest's `cosmetics` onto that seat in
`lobby` / `state` `players`. Guests apply peer cosmetics when drawing that seat; unknown or
missing → default. No new message type.

## Storage and sync

- **Guest:** device prefs next to the stars ledger (`CosmeticsStore`).
- **Signed in:** D1 column or JSON blob on the user (`equipped` + `owned[]`);
  `GET/PATCH /v1/cosmetics` (or fold into `/v1/progress` / `/v1/me`). Buy is local spend of
  stars then `POST` ownership; relay checks stars balance server-side when signed in so two
  phones cannot double-spend. Guests spend only the device balance.
- Account deletion removes owned/equipped cosmetics on the relay.

## Rules for the implementation

- Shared catalog (`Cosmetics` ids, prices, slots); platforms draw previews and apply
  materials/colours in Filament / RealityKit.
- Stars never go negative; purchase is atomic with the spend.
- Reduce motion: shop grid is still; no spin on equip.
- Size: each skin is a colour / mesh tweak in code, not a new asset file.

## Copy

| English | Indonesian |
|---|---|
| Shop | Toko |
| Locker | Koleksi |
| Buy | Beli |
| Buy for 80 ★? | Beli seharga 80 ★? |
| Owned | Dimiliki |
| Equip | Pakai |
| Equipped | Dipakai |
| Need 20 more ★ | Kurang 20 ★ |
| Coming with Plus | Menyusul dengan Plus |
| All | Semua |
| Frame | Bingkai |
| Emotes | Emote |

## Proposed answers to open bits

- **v1 scope:** the table above only (one paid alt per slot); more skins later.
- **Plus items:** visible, not purchasable until phase 5.
- **Shop entry:** pill on the home brand row (after Progress) and a Shop button on the
  Progress screen.
- **Auto-equip on buy:** yes.
- **Werewolf / gaple:** skins are visual only; roles and partners unchanged.

## After approval

Shared catalog + ownership helpers and tests → Android shop/locker + apply one game
(congklak) → roll skins to the other games → iOS the same → relay ownership + protocol
field → privacy/store line. Device check: buy, equip, see peer frame in an online room.
