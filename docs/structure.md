# Code structure

Where things live, and which Android file matches which iOS file. The top-level layout is in
`README.md`; the layers and transports in [architecture.md](architecture.md).

## Shared (`shared/src/commonMain/kotlin/`)

Everything both apps must agree on: game rules (`GameRules<State, Move>` per game), bots, board
geometry and meshes (`CongklakBoard`, `UlarTanggaBoard`), the protocol (`Message`, codec,
chunker), sessions (`HostSession`, `GuestSession`, `GuestJoin`), computer display names
(`BotNames`), room codes and the QR encoder (`QrCode`), and seat helpers (`LocalSeats`).
Tests in `shared/src/commonTest/`.

If both apps would need the same logic, it goes here, not twice in the apps.

## App files, side by side

Android paths are under `androidApp/src/main/kotlin/com/ardeman/krida/`, iOS under `ios/Krida/`.
A change to one side usually needs the same change in the file on the same row.

| Area | Android | iOS |
|---|---|---|
| App entry, navigation, menu, play card | `MainActivity.kt` | `KridaApp.swift`, `ContentView.swift` |
| Theme, buttons, landscape stage | `ui/Theme.kt` | `Support/Theme.swift` |
| Manual rotate (system lock) | `ui/Orientation.kt` | `OrientationGate` in `Support/Theme.swift` |
| Loading screen | `ui/Loading.kt` | `Support/Loading.swift` |
| Sounds | `ui/Sounds.kt` | `Support/Sounds.swift` |
| Board task lifetime | `ui/GameLifetime.kt` (`rememberGameLifetime`) | `Support/GameLifetime.swift` |
| Language picker | `ui/Language.kt` | `Support/Language.swift` |
| 3D view host | `ui/VoxelStage.kt` | (RealityKit `ARView` in each scene) |
| Congklak screen | `congklak/CongklakScreen.kt` | `Congklak/CongklakView.swift` |
| Congklak 3D | `congklak/BoardRenderer.kt`, `Glb.kt` | `Congklak/BoardScene.swift` |
| Congklak menu preview | `congklak/BoardPreview.kt` | `Congklak/BoardPreview.swift` |
| Menu card pictures (built in) | `src/main/assets/card-previews/` | `Krida/Resources/card-previews/` |
| Congklak table (host/guest glue) | `congklak/CongklakTable.kt` | `Congklak/CongklakTable.swift` |
| Congklak settings | `congklak/CongklakSettings.kt` | (inside `CongklakTable.swift` / `ContentView.swift`) |
| Ular tangga screen | `ulartangga/UlarTanggaScreen.kt` | `UlarTangga/UlarTanggaView.swift` |
| Ular tangga 3D | `ulartangga/UlarTanggaRenderer.kt` | `UlarTangga/UlarTanggaScene.swift`, `UlarTanggaPreview.swift` |
| Ular tangga table + settings | `ulartangga/UlarTanggaTable.kt`, `UlarTanggaSettings.kt` | `UlarTangga/UlarTanggaTable.swift` |
| Ludo screen | `ludo/LudoScreen.kt` | `Ludo/LudoView.swift` |
| Ludo 3D | `ludo/LudoRenderer.kt` | `Ludo/LudoScene.swift`, `LudoPreview.swift` |
| Ludo table + settings | `ludo/LudoTable.kt`, `LudoSettings.kt` | `Ludo/LudoTable.swift` |
| Perang kapal screen | `perangkapal/PerangKapalScreen.kt` | `PerangKapal/PerangKapalView.swift` |
| Perang kapal 3D | `perangkapal/PerangKapalRenderer.kt` | `PerangKapal/PerangKapalScene.swift`, `PerangKapalPreview.swift` |
| Perang kapal table + settings | `perangkapal/PerangKapalTable.kt`, `PerangKapalSettings.kt` | `PerangKapal/PerangKapalTable.swift` |
| Gaple screen (hand, round card) | `gaple/GapleScreen.kt` | `Gaple/GapleView.swift` |
| Gaple 3D (meshes in shared `GapleScene.kt`) | `gaple/GapleRenderer.kt` | `Gaple/GapleRenderer.swift`, `GaplePreview.swift` |
| Gaple table + settings | `gaple/GapleTable.kt`, `GapleSettings.kt` | `Gaple/GapleTable.swift` |
| Werewolf screen | `werewolf/WerewolfScreen.kt` | `Werewolf/WerewolfView.swift` |
| Werewolf table + settings | `werewolf/WerewolfTable.kt`, `WerewolfSettings.kt` | `Werewolf/WerewolfTable.swift` |
| Werewolf village ring | `werewolf/WerewolfRenderer.kt` (+ shared `WerewolfVillage`) | `Werewolf/WerewolfScene.swift` |
| Penyusup screen | `penyusup/PenyusupScreen.kt` | `Penyusup/PenyusupView.swift` |
| Penyusup table + settings | `penyusup/PenyusupTable.kt`, `PenyusupSettings.kt` | `Penyusup/PenyusupTable.swift` |
| Penyusup night market | `penyusup/PenyusupRenderer.kt` (+ shared `PenyusupMarket`) | `Penyusup/PenyusupScene.swift`, `PenyusupPreview.swift` |
| Kata berantai screen + preview | `kata/KataScreen.kt` | `Kata/KataView.swift` |
| Kata berantai table + settings | `kata/KataTable.kt`, `KataSettings.kt` | `Kata/KataTable.swift` |
| Urut angka screen + preview | `urut/UrutScreen.kt` | `Urut/UrutView.swift` |
| Urut angka 3D table | `urut/UrutRenderer.kt` | `Urut/UrutScene.swift` |
| Urut angka table + settings | `urut/UrutTable.kt`, `UrutSettings.kt` | `Urut/UrutTable.swift` |
| Werewolf menu preview | (in screen / MainActivity) | `Werewolf/WerewolfPreview.swift` |
| Balok screen | `balok/BalokScreen.kt` | `Balok/BalokView.swift` |
| Balok board | `balok/BalokRenderer.kt` (+ shared `BalokBoard`) | `Balok/BalokScene.swift` |
| Balok table + settings | `balok/BalokTable.kt`, `BalokSettings.kt` | `Balok/BalokTable.swift` |
| Room state (nearby and online) | `nearby/NearbyRoom.kt` | `Nearby/NearbyRoom.swift` |
| Lobby, join, QR, connecting screens | `nearby/NearbyScreens.kt` | `Nearby/NearbyScreens.swift` |
| Saved room for rejoin | `nearby/LastRoom.kt` | `Nearby/LastRoom.swift` |
| Dropped-player countdown | `online/Waiting.kt` | `Nearby/Waiting.swift` |
| Preset reactions (emotes) | `ui/Emotes.kt` (+ `core/protocol/Emotes.kt`) | `Support/Emotes.swift` |
| Board taps (pointing) | `ui/BoardPoints.kt` (+ `core/protocol/Points.kt`) | `Support/BoardPoints.swift` |
| Seat link dots (Nearby / Online) | `ui/LinkDots.kt` (+ `core/session/LinkQuality.kt`) | `Support/LinkDots.swift` |
| Player seat card (ludo, ular, gaple, perang kapal, balok) | `ui/PlayerSeat.kt` | `Support/PlayerSeat.swift` |
| Progress (stars, XP, missions) | `progress/Progress.kt`, `ProgressUi.kt` (+ `core/progress/`) | `Progress/Progress.swift`, `ProgressScreen.swift` |
| Cosmetics (shop / locker) | `cosmetics/CosmeticsStore.kt`, `CosmeticsUi.kt` (+ `core/progress/Cosmetics.kt`) | `Progress/CosmeticsStore.swift`, `CosmeticsScreen.swift` |
| Account (sign-in, sign out, delete, friends) | `account/Account.kt`, `AccountScreen.kt` | `Account/Account.swift`, `AccountScreen.swift` |
| Friend invites (inbox, invite card, lobby picker) | `account/Invites.kt`, `account/InviteCard.kt`, `nearby/InvitePicker.kt` | `Account/Invites.swift`, `Account/InviteCard.swift`, `Nearby/InvitePicker.swift` |
| Invite notifications (iPhone only, APNs) | none (no Firebase) | `Account/Push.swift` |
| Online create/join setup | `playonline/OnlineRoomScreens.kt` | `PlayOnline/OnlineRoomScreens.swift` |
| Quick match | `playonline/PlayOnlineScreens.kt`, `QuickMatchClient.kt` | `PlayOnline/PlayOnlineScreens.swift`, `QuickMatchClient.swift` |
| Players online and games played on the game cards | `online/PlayersOnline.kt`, `GamesPlayedSender.kt` (+ `core/session/GamesPlayed.kt`) | `PlayOnline/PlayersOnline.swift`, `GamesPlayedSender.swift` |
| BLE | `ble/BleHostTransport.kt`, `BleGuestTransport.kt` | `Transport/BleHostTransport.swift`, `BleGuestTransport.swift` |
| LAN | `lan/LanTransport.kt` | `Transport/LanTransport.swift` |
| Online (WebSocket to the relay) | `online/OnlineTransport.kt` | `Transport/OnlineTransport.swift` |
| Ads, remove-ads purchase | `ads/Ads.kt`, `ads/Billing.kt` | `Ads/Ads.swift`, `Store.swift`, `AdIds.swift` |
| Check for update (at launch, menu) | `update/AppUpdate.kt`, `UpdateOfferCard.kt` | `Support/AppUpdate.swift` |
| Card for the owner's other apps (menu; list parsing in `shared/` `core/more/MoreApps.kt`) | `ui/MoreApps.kt` | `Support/MoreApps.swift` |
| What’s New after update | `update/WhatsNew.kt`, `WhatsNewCard.kt` | `Support/WhatsNew.swift` |
| Strings | `res/values/strings.xml` (EN), `res/values-in/strings.xml` (ID) | `Localizable.xcstrings`, `InfoPlist.xcstrings` |
| Audio | `res/raw/` | `Audio/` |

## Other parts

| Part | Where |
|---|---|
| Online relay (Cloudflare Worker, Durable Object per room, matchmaker, accounts in D1) | `relay/src/` |
| Website (home, privacy, changelog) | `web/src/` (`privasi`/`en/privacy`, `catatan`/`en/changelog`) |
| Browser game (online rooms point on the board) | `experiments/web-game/` (`app/points.js`) |
| "How to play" web pages | `web/src/guides.ts` (list of games), `web/src/components/howto/`. They repeat the rules in `shared/`: update both when a rule changes, and add a page with each new game |
| Brand generator | `scripts/brand.swift` → outputs listed in [brand.md](brand.md) |
| Device install | `scripts/install-android.sh`, `scripts/install-ios.sh` (see [install.md](install.md)) |
| Commit-message hook | `scripts/git-hooks/commit-msg` |
| CI and deploys | `.github/workflows/` |

## Adding a game

1. Rules, bot, board geometry and tests in `shared/`.
2. One package per platform (`<game>/` on Android, `<Game>/` on iOS) with screen, 3D, table and
   settings, following congklak and ular tangga.
3. A card in the menu's game switch and a play-card variant in `MainActivity.kt` /
   `ContentView.swift`.
   Bind the board's asynchronous work to the native `GameLifetime`; stop it on explicit
   exit and screen removal. Detach updates/render callbacks, leave the table, stop tickers
   and game audio, and reject late moves/restarts after leaving. Test exiting during an
   animation, a pending computer turn and a held gesture before adding another game.
4. Rooms work through the game-agnostic `NearbyRoom` once the game's table has host and guest
   variants.
