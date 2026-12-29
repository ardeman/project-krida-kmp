# UI design guide

How Krida's screens look and how to build a new one so it matches the rest. Read this before
touching any screen on Android (`androidApp/`) or iOS (`ios/`). Brand marks and the palette
source are in [brand.md](brand.md); this file covers the app UI built on top of them.

The rule behind everything here: **a new screen is assembled from the existing pieces, not
drawn from scratch.** Before writing a card, button, header or status view, find the one that
already exists (tables below) and reuse it. If two screens need the same thing, move it into
`ui/Theme.kt` / `Support/Theme.swift` instead of copying it.

## Platform parity

Android and iOS show the same screen with the same layout, spacing, copy and states. When you
build or change a screen on one platform, do the other in the matching file (see
[structure.md](structure.md)) or note in the commit and roadmap that it is still open. Names
match across platforms: `RoomLobby`, `JoinScreen`, `ConnectingScreen` exist on both.

## Layout

- **Portrait optional on every shape.** Landscape baseline: **874 × 402 pt**. Home and
  room screens fill a larger stage; a status card stays about 480 wide. Tall windows
  (phone portrait, Duo / Fold **cover**) use the
  stacked portrait layout (**402 × 874** phone, **320 × 700** cover). Wide or square windows
  (phone landscape, unfolded **Duo / Fold inner**, iPad) keep the two-column landscape layout,
  scaled. Pick by aspect ratio, not device name (`LocalTallWindow` on Android). Wide games
  (congklak; gaple if needed) lock landscape for the session; if the OS still opens upright,
  `LandscapeStage(forceLandscape)` turns the UI. See [mockups/portrait.md](mockups/portrait.md).
  Android: `LocalTallWindow`. iOS: `tallWindow` environment + `OrientationGate`.
- **Scale on iOS.** Every size in SwiftUI is multiplied by `s` (`@Environment(\.uiScale)`):
  `24 * s`, `Theme.font(16 * s)`. It is 1 on phones and up to 1.5 on iPad / unfolded inner.
  Android scales through the stage density, so use plain `dp`/`sp`.
- **Insets.** Android: `.windowInsetsPadding(gameInsets)`. iOS: a foldable cover camera is
  `@Environment(\.punchHole)` — clear **only that corner** with `.clearPunchHole`, never the
  whole side (the rest of the strip is usable). The Dynamic Island sits on one side in
  landscape; game HUDs clear that side with `gameHudSafePadding` (the empty side stays usable).
  Portrait home puts the die, **Krida** letters (Congklak-title size) and account crown on one
  inline peach row **below** the status / island band (so time + signal stay free); Account /
  NearbyFrame keep the back button inline with the title on that same row. The brown game card
  starts flush under the brand row — it does not climb into the status band. Every portrait
  game HUD (back, title, sound, rules) starts under that same band; the peach gradient covers
  Metal there so the status band matches the rest of the screen. Portrait shows
  the system status bar; landscape boards stay immersive. Landscape menus keep the full wordmark
  row.
- **Two columns when wide, stack when tall.** Landscape has little height: cards side by side
  (`Row`/`HStack` with 14 spacing). Tall windows stack the same cards. A single centred card
  is fine for status screens.
- **No scrolling to reach the main action.** Primary button visible without scrolling on
  874 × 402 landscape and on the agreed portrait / cover sizes once mocked. On a shorter
  portrait home the game card shrinks (down to 140) so Start stays above the more-below
  chevron.

## Tokens

Use only `Theme.*`. Never hardcode a hex colour, `Color.White` background or a system font in a
screen. The exceptions already in the code (player colours, `okGreen`) live at the top of the
file that owns them.

| Token | Use |
|---|---|
| `backdropBrush` (Android) / `backdropGradient` (iOS) | Full-screen background of every non-game screen |
| `surface` | Cards (cream `#FFF7EC` in light, so the clay highlight shows) |
| `surfaceSoft`, `highlight`, `raised` | Inner panels, selected rows, raised tiles |
| `ink` / `muted` | Main text / secondary text and icons |
| `accent` | Primary button fill, selected state, links |
| `line` | Dividers, dashed empty seats, the countdown track (clay surfaces use the rim instead) |
| `border` | Secondary button border when not accent-tinted, dashed empty seats |
| `chip` | Chips, code pills, the circle behind a status icon |
| `error` | Failure icon and its circle (`error` at 14 % alpha) |
| White on `accent` | Text on primary buttons and selected chips |

Text: `Theme.font(size, weight)` (Android adds the colour as third argument). The face is SF
Rounded on iOS and Nunito on Android (`Theme.fontFamily`, also the default for unstyled `Text`).
Sizes in use:

| Role | Size / weight |
|---|---|
| Screen title (in the frame header) | 20 Black |
| Status card title | 22 Black |
| Card title | 18–20 Black |
| Body / detail | 14 Bold, `muted` |
| Small label above a control ("Pemain", "Tembak") | 13 ExtraBold, `muted` |
| Button | 16 (inside the button styles) |

## Shapes and spacing

| Thing | Value |
|---|---|
| Card | corner 20, clay on `surface`, padding 24 horizontal × 22 vertical (status cards) or 20 |
| Button | height 44, corner 14 |
| Chip / segmented option / small tile | corner 12, height 44 |
| Code pill | corner 8, `chip`, monospace |
| Gap between cards | 14 |
| Gap inside a card | 12 |
| Gap between buttons in a row | 10 |
| Frame padding | 24 sides (landscape), **16 sides in portrait** (home, rooms; `frameSide(tall)`), 16 top, 18 bottom |
| Minimum touch target | 44 |

### Clay

Every surface on the backdrop is clay, the same recipe as the website: a gradient rim, a warm
shade below-right, a light glow above-left, and an inner highlight and shade. Don't draw a
flat fill with a `line` border.

| Need | Android (`ui/Clay.kt`) | iOS (`Support/Clay.swift`) |
|---|---|---|
| Raised slab (card, dialog, button, pill, seat) | `Modifier.clay(shape, fill, Clay.Card / Control / Tile, border)` | `.clay(shape, fill:, size: .card / .control / .tile, border:)` |
| Pressed in (picker track, code well, pressed button) | `Modifier.clayInset(shape, fill)` | `.clayInset(shape, fill:)` |
| Toggle chip | `Modifier.clayChip(shape, on)` | `.clayChip(shape, on:)` |
| Button face | built into `PrimaryButton` / `SecondaryButton` | `pressableClay`, built into the button styles |

Sizes: `Card` for cards and dialogs, `Control` for buttons, pills and popups, `Tile` for seat
tiles and chosen segments. `border` replaces the rim for a live seat (its colour) or a chosen
option (accent). Android `clay` clips what follows, like the old card. A Compose popup is
sized to its content, so pad the panel by `ClayMargin` and move the popup offset back by the
same amount, or the shadow is cut off. Android cards: `Modifier.card()` (in
`nearby/NearbyScreens.kt`); iOS: `.nearbyCard(s)`.

## Components to reuse

| Need | Android (`ui/Theme.kt` unless noted) | iOS (`Support/Theme.swift` unless noted) |
|---|---|---|
| Main action | `PrimaryButton` | `.buttonStyle(PrimaryButtonStyle())` |
| Cancel / back / secondary | `SecondaryButton(tint = Theme.muted)` | `SecondaryButtonStyle(tint: Theme.muted)` |
| Round icon button (back, sound, close) | `CircleIconButton` | `CircleIconButton` |
| Screen header with back, title, place line | `NearbyFrame` (`nearby/NearbyScreens.kt`) | `NearbyFrame` (`Nearby/NearbyScreens.swift`) |
| Waiting / failure status | `ConnectingScreen` layout | `ConnectingScreen` layout |
| Game name | `gameTitle(game)` | `gameTitle` in `NearbyScreens.swift` |
| "Online · lewat internet" / "Teman dekat · Bluetooth" | `subtitle(online)` | `placeLine(online)` |
| Seat tiles, colour swatches, dashed empty seat | `NearbyScreens.kt` | `NearbyScreens.swift` |
| Cover while the phone changes hands (name, colour, optional note) | `PassCover` (`ui/PassCover.kt`) | `PassCover` (`Support/PassCover.swift`) |
| Loading | `LoadingIndicator` / `LoadingScreen` (`ui/Loading.kt`) | `LoadingIndicator` / `LoadingScreen` (`Support/Loading.swift`) |
| Countdown | `CountdownRing` / `CountdownNotice` (`ui/CountdownRing.kt`) | `CountdownRing` / `CountdownNotice` (`Support/CountdownRing.swift`) |
| Players in a 2-player game (congklak): opponent pill on top, your pill below the board | `PillTopBar`, `OpponentPill`, `PlayerPill` (`ui/SeatPills.kt`) | same names (`Support/SeatPills.swift`) |
| Players in ular tangga, ludo, gaple, perang kapal, and balok: one card, two a row. The avatar stays fully visible in the pawn colour; a mark (square, score, or ships) sits in the tile corner above it. Optional detail line. The live seat is outlined in its colour | `PlayerSeat` (`ui/PlayerSeat.kt`) | `PlayerSeat` (`Support/PlayerSeat.swift`) |
| Quiet 4-dot link cue under seat tiles / in congklak pills (Nearby / Online only) | `LinkDots` (`ui/LinkDots.kt`); filled from `HostSession` / `GuestSession` ping RTT | `LinkDots` (`Support/LinkDots.swift`) |
| Tap sound | built into the buttons | `.tapSound(...)` (built into the button styles) |

`NearbyFrame` is internal on Android; iOS should expose its existing frame when adapting
quick match. Room-related screens reuse it rather than build their own header.

Every loading indicator uses the startup cube/K renderer and its 2.4-second turn, including
room connection and matchmaking. Use the compact `LoadingIndicator` in cards and the full
`LoadingScreen` with the wordmark for startup and board loading. Do not introduce system
spinners.

## Screen patterns

**Room / online screen** (lobby, join, quick match):

```
[‹]  Congklak                          ← NearbyFrame: CircleIconButton + gameTitle (20 Black)
     🌐 Online · lewat internet         ← place line (13 Bold, muted, globe or nearby/antenna icon)
┌───────────────┐  ┌───────────────┐
│ left card     │  │ right card    │   ← one or two cards, 14 apart, filling the height
└───────────────┘  └───────────────┘
```

**Status screen** (searching, connecting, not found, timed out, error): one centred card,
width 480, inside `NearbyFrame`, in this order:

1. The shared 64 cube/K `LoadingIndicator` while waiting, using the startup animation; a
   `CountdownRing` instead whenever the wait has a known length (every timer uses it).
   After a failure, a 64 circle with `error` at 14 % and the error icon.
2. Title, 22 Black.
3. Detail, 14 Bold muted, from a string resource, never a raw error or exception text.
4. Optional info row (room code pill, seconds left).
5. Buttons: `SecondaryButton` (Cancel while waiting, Back after a failure) then
   `PrimaryButton` for the way forward (Try again, Reconnect, Play the computer), each at
   least 130 wide. Every button does something; no placeholder handlers.

The back button in the header and the system back gesture do the same as the Cancel/Back
button.

## Copy

- Every string in both languages (see `AGENTS.md`): Android `values/strings.xml` (English) and
  `values-in/strings.xml` (Indonesian); iOS `Localizable.xcstrings`, whose **keys are the
  Indonesian text** with explicit `en` and `id` values. A `Text("Play Online")` with an English
  key that isn't in the catalog shows English to Indonesian players.
- Same wording on both platforms; the Android English string and the iOS `en` value match.
- Reuse existing strings before adding new ones (`nearby_cancel`, `nearby_try_again`,
  `congklak_back` …).
- Tone: short, friendly, informal Indonesian ("kamu", not "Anda").

## Checklist before calling a screen done

- [ ] Built from the components above; no new card, button or header style.
- [ ] Same layout and states on Android and iOS (or the missing one is noted).
- [ ] Fits an 874 × 402 landscape phone without scrolling to the main action; checked in light
      and dark. If the screen allows portrait, also check the portrait layout.
- [ ] iOS sizes use `* s`; colours and fonts only from `Theme`.
- [ ] All text in EN + ID; no raw error messages shown.
- [ ] Back button, system back and Cancel agree; every button works.
- [ ] A dialog or popup that can be closed also closes on a tap outside it, with the same
      result as its Close / Not now (Android `closeOnTap` + `keepTaps`; iOS `.onTapGesture`
      on the scrim, `OutsideTouch` for a floating menu). Results and dice-off stay.
- [ ] A card or scrim over a game never traps the player: either its dim lets taps through
      (iOS `.allowsHitTesting(false)`, Android no `clickable` on the scrim) so the header's
      back, settings and help still work, or the card has its own way out (Menu, Close,
      Continue). An iOS `Color` scrim blocks taps even without a gesture. The board ignores
      moves itself while the card is up (see `DiceOffCover`).
- [ ] Leaving a game stops its `GameLifetime`, updates, timers, renderer audio callbacks
      and effects/voice; closed tables ignore delayed actions. Check exit during animation,
      a computer's pause and a held die. Menu music/taps continue. The iOS lifetime helper
      regression check is `./scripts/test-ios-game-lifetime.sh`. On iOS the screen-removal
      cleanup goes in `.onGameRemoval`, not `.onDisappear`: a full-screen ad (Play again, a
      hint) fires `onDisappear` on the board under it, and stopping then leaves a dead game.
      `exit()` does the full cleanup itself.
- [ ] Compose state is in `remember { }` (a bare `mutableStateOf` in a composable resets on
      every recomposition); timers and clients are stopped when the screen goes away.

## Known gaps

- Quick match now reuses the native room frame, card, buttons and segmented picker on
  both platforms, with matching EN/ID copy, retry, cleanup, player counts and unanimous
  agreement. Cross-phone checks of the group flow remain pending; see
  [the implementation notes](mockups/matchmaking.md).
- The home game card is a carousel on both platforms (`HorizontalPager` / page `TabView`),
  with a finger-follow swipe and matching ease on the arrows.
