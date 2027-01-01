# Decisions

Product and design decisions already made with the owner, so they are not reopened or undone
by accident. Newest notes at the bottom of each section. When a decision changes, edit it here
in the same commit as the code.

## How we work

- **Mockup first for UI.** New screens or a redesign start as a mockup the owner approves, then
  Android in one session, iOS in the next. Approved mockups: UI rework (home, game, end of
  game) and nearby play (host lobby, guest waiting, join, connecting/errors).
- **Both platforms the same.** Every screen and feature ships on Android and iOS with the same
  layout and copy; see [design.md](design.md).
- **Test on the physical devices** (an iPhone and a Pixel XL), not simulators or emulators: the
  build Mac has little memory. Install with `./scripts/install-ios.sh` /
  `./scripts/install-android.sh` ([install.md](install.md)). If no device is connected, build
  only and say what still needs a look on a device.
- **Debug installs sit beside the store app** (owner, 2026-12-20): a build from the install
  scripts uses `com.ardeman.krida.debug`, the name Krida Debug, a DEBUG banner on the icon
  and a faint DEBUG label on the menu die. The label does not take taps or shift the
  layout. It does not replace the App Store or Play app.
- **iOS builds need JDK 21:** set `JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home`,
  or the shared-framework build phase fails with "Unable to locate a Java Runtime".
- Time Android startup with a release build (`assembleRelease`); debug Compose is ~5× slower.

## Look and feel

- **Portrait optional on every shape** (owner, 2026-11-30): menus, rooms and upright-friendly
  games follow the window — phone, iPhone Duo (outer + inner), Galaxy Z Fold cover +
  unfolded inner, iPad. Layout from aspect ratio: tall → stacked portrait; wide/square →
  today’s two-column landscape (scaled). Cover punch-hole still clears one corner only.
  Wide boards (congklak; gaple if needed) **force landscape** while open, then free rotation
  again after leave. Landscape 874 × 402 stays the design baseline; portrait / cover sizes
  are second layouts of the same components ([mockups/portrait.md](mockups/portrait.md)).
  Android and iOS ship adaptive layouts (Ludo + menus/rooms first).
  **Rotate button** (owner, 2026-12-03): next to sound/music; flips portrait ↔ landscape when
  the system rotation lock holds the phone still (congklak/gaple stay landscape-locked).
- **Board taps in nearby and online games** (owner, 2027-01-01): a tap on the board shows the
  sender's avatar, slightly transparent, on that place for a moment, so others can hint or
  bluff (for example the next Urut card). Nearby and online only; this phone stays quiet.
  A tap that is a legal move stays a move. Same fan-out as emotes; no protocol bump.
  The browser game has no Nearby, so it points only in online rooms (owner, 2027-01-01).
- **Claymorphism like the website** (owner, 2026-12-11): app cards, dialogs, buttons, chips,
  pickers and the in-game overlays (seat pills, seat cards, countdown, emotes) use the web's
  clay recipe: cream `surface` (`#FFF7EC` light), gradient rim, warm shade below-right, light
  glow above-left, inner highlight and shade. Pressed buttons, picker tracks, chosen chips
  and code wells are pressed in. The 3D boards and the brown game header stay as they are.
  Shared helpers: `ui/Clay.kt` and `Support/Clay.swift`.
- **Backdrop:** the terracotta radial glow on every screen and the website; apps follow the
  system light/dark setting. 3D boards render on a transparent view so the glow shows behind
  them. Rejected: plain cream/sand, sage green, an outline on the die.
- **Voxel 3D**, generated in code; no textures.
  **Smooth pieces** (owner, 2026-12-08): pieces may be smooth instead of boxy, the soft
  vinyl-toy look of the marketing shorts. Shapes are signed-distance solids meshed in `shared/`
  (surface nets) with lighting still baked into vertex colours from the normals, so both
  platforms keep the unlit path and look identical (iOS, which can't read vertex colours,
  maps each smooth piece's light and glint onto a small gradient tile in its palette
  texture). Rejected for now: real lit materials
  (two lighting engines to match by hand, more GPU cost) and just finer boxes (still stepped).
  Ludo pawns first, then Ular Tangga pawns (owner, 2026-12-08; one shared `SmoothPawn`), then
  Congklak seeds (cream oval pebble and rounder brown seed, ~500 triangles each; seeds spin,
  so their highlight sits on top).
  Boards stay boxy: smooth meshing would blur cell borders and cost far too many triangles;
  if boards get softer it will be beveled box edges instead. Exception (owner, 2026-12-08):
  the Congklak board is one carved piece of wood with no markings, so it is smooth too, with
  bowls for pits and stores, a matte finish, faint grain and a round gold ring (~43k
  triangles; ~95k for the whole scene with seeds). Ular Tangga snakes are smooth too (owner,
  2026-12-08): swept tubes with raised bands, round heads, eyes and a tongue, one mesh per
  colour (~41k triangles for all nine). Its grid, numbers and ladders stay boxy. Perang Kapal
  ships and pegs are smooth too (owner, 2026-12-08; the Ludo board was skipped): each ship is
  one rounded, tapered hull with rounded deck blocks, its part colours as shades of one base
  (~32k triangles a fleet), and pegs are round (~720 triangles a hit, ~400 a miss). The sea
  grid and the gold target ring stay boxy. Gaple dominoes are smooth too (owner, 2026-12-08):
  rounded tiles with round domed pips, a red one for the 1 (~2k triangles for 6|6), built
  directly as rounded boxes and turned studs (`Solid`) rather than on the grid, which would
  spend far more triangles on flat faces. A smooth mesh may now join pieces of several base
  colours. The felt table and the dashed end markers stay boxy. Werewolf villagers and
  graves are smooth too (2026-12-08): rounded-block chibis with a turned straw hat (~4–5k
  triangles each) and a rounded gravestone with a plain name plate, no cross or other
  religious sign (owner, 2026-12-08). The clearing, huts, pines, campfire and the floating
  icons (badge, bubble, Zzz, moon) stay boxy. Balok blocks are soft rounded cubes
  (2026-12-08), still one white mesh tinted per seat; the board stays boxy. Other pieces wait
  for the owner.
- **Colour choice in rooms is the four logo colours** (owner, 2026-12-07): Merah, Biru, Hijau, Kuning,
  even when the game has only two seats. A two-player game still uses two of them. Werewolf
  has no pawn colours in rooms; on this phone see "Player colours".
- **Player colours on this phone** (owner, 2026-12-28): every seat of every game picks its own
  colour, people and computers. Picking a colour another seat plays switches the two, and the choice
  is remembered. Every game offers eight, except Ludo, whose board has four coloured homes. The board games
  use the four logo colours plus purple, teal, pink and gray (`UlarTanggaBoard.PALETTE`); Penyusup, Kata
  Berantai, Urut Angka and Werewolf have softer tones, worn by the figures too. Replaces "pass-and-play
  keeps seat colours". Rooms stay at four, which is all released apps can draw. Rules in `LocalSeats`.
- **Kata Berantai seat tiles** (owner, 2026-12-28): on this phone each of the eight seats is a person,
  a computer or empty, as in Urut Angka, instead of "pass the phone" or "against computers".
- **Penyusup and Werewolf seat tiles** (owner, 2026-12-28): the same tiles, people and computers mixed
  (Penyusup from 3, Werewolf from 5); [mockup](mockups/satu-hp.md). The open board never shows a
  secret and nobody is called "you". Penyusup with only people keeps spoken clues; mixed, people hold
  to see the word, give clue chips and vote in turn. Werewolf: every living person gets the phone each
  night behind the pass cover, with one card layout and height for every role, everyone picks someone
  and "Done" waits 5 seconds, so a turn gives no role away; no role calls. Computers move after the
  last person. By day people talk and vote in the open; only the talk is timed. One person against
  computers plays as before. Rules in `OnePhone.kt`.
- **Werewolf deaths line** (owner, 2026-12-28): "Tadi malam Fitri gugur", not "Fajar · Fitri gugur",
  which reads as a player called Fajar. The phase is "Pagi" in Indonesian for the same reason.
- **Loading screen** (wordmark + spinning die) at start until the menu's board preview is ready
  (0.7–3 s) and before each game until the board's first frame. The menu pictures are made
  on a simulator with `scripts/bake-card-previews.sh` and shipped in the build, so a fresh
  install shows them without drawing each board. Congklak has a second picture
  (`congklak-tall`) for tall cards, such as on a tablet in landscape. Every other loading indicator
  reuses that same animated cube/K logo at a compact size, on both platforms.
- **Menu:** left card switches games (arrows and swipe); right is one **play card** with a
  "Play on: This phone | Nearby friends" picker, seat tiles and rule options. The buttons
  that start a game (Start, Join, Create room) sit on that game's board preview and follow
  the play card's choice (owner, 2026-12-17). "Join with code" only shows for nearby play.
- **Seat tiles:** tapping cycles person → computer → empty; at least 2 seats filled and at least
  1 person. Congklak: seat 1 is always a person.
- **Rule chips explain themselves:** a hint line under the options says what the chosen or last
  tapped option does.
- **Ads:** banner on menus only (not in game, not in room lobbies), interstitial when leaving
  a game (HUD back or result Menu) and after Play again / next Gaple round against computers,
  when one is ready — plays immediately, no confirm gate (owner 2026-11-14); rewarded ad for a
  hint from the hard bot still opens behind a short gate with "Remove ads" (AdMob forbids
  overlaying the creative). A one-time "Remove ads" purchase turns them off. Audience
  General / 13+, not Families. (Owner 2026-11-14: every finish; also on quit via back or Menu;
  interstitial no gate; rewarded keeps gate.)
  **Gap (owner, 2026-11-22):** at most one interstitial per 3 minutes, counted from when the
  last one closed (`Krida.INTERSTITIAL_GAP_MS`); a finish inside the gap goes straight on.
  Video creatives felt too long when every finish showed one. Rewarded ads have no gap.
  **Stars from a voluntary ad (owner, 2026-12-12):** Progress has "Watch an ad", 10 stars,
  3 times a day. Buying Remove ads turns off banners and interstitials only. That buyer
  can still watch this ad, and the stars are paid only after it plays — not for free.
  Hints and Double stars stay free when ads are removed. These stars are what a later
  weekly cup will charge to enter.
  **Leave-first (owner, 2026-12-04):** `Ads.afterGame` runs its continuation before
  `show`/`present`, so a null creative, gap, remove-ads, or a hung full-screen show cannot
  trap the player on a dead board (second back to leave). The interstitial overlays the
  menu / next board when one is ready.
- **iOS ATT (owner path after App Review 5.1.2, 2026-11-15):** keep personalized ads; show
  the system App Tracking Transparency prompt after any UMP consent sheet and before ad
  requests. App Privacy in Connect discloses Device ID used to track for Third-Party
  Advertising. (Alternative of non-personalized-only / no ATT was not chosen.)

## Language and audio

- Indonesian and English. Indonesian devices get Indonesian; every other locale gets English.
  The app also has an ID | EN picker beside the sound toggles. The website is Indonesian at `/`
  and English at `/en/`.
- **Word language (owner, 2026-12-27):** a game that checks typed words has a "Bahasa kata / Word
  language" choice apart from the app language, which it follows until one is picked. In Kata
  Berantai the host picks Indonesian, English or both for the room. Penyusup has no such choice:
  the wire carries only indices, so each player reads words and clues in their own app language
  and one table can mix languages.
- Voice lines exist in both languages (same voice) and switch live with the in-app language. They
  stay mono AAC at 64 kbps: re-encoded to 40 kbps they sounded broken (owner, 2026-12-25).
- **Music follows the moment (owner, 2026-12-10):** each game has its loop and werewolf switches
  between night, day and vote loops. Tracks crossfade, and the music dips while a voice line plays.
  HE-AAC loops at 48 kbps (smaller downloads, owner, 2026-12-15); encode new ones the same way:
  `afconvert -f m4af -d aach -b 48000`.
- **One song per game, on Indonesian instruments (owner, 2026-12-26):** no two games share a loop,
  and a new game ships with its own (owner, 2026-12-27), its effects and voice lines included.
  Each keeps a popular theme but is played on traditional instruments only (no synths, electric
  guitar or drum kit):
  - menu and lobby: city pop on Sundanese angklung, kacapi and calung
  - Ular Tangga: funk on Betawi gambang kromong
  - Ludo: ska on Minahasan kolintang and tifa
  - Perang Kapal: light rock on Batak hasapi and taganing
  - Balok: light dubstep on Balinese jegog and gangsa
  - Kata Berantai: boom bap on Minang talempong, gandang and saluang
  - Urut Angka: lo-fi chill on Dayak sape and kulintangan (2026-12-27)
  - Gaple: kopdut on ketipung, gambus and suling
  - Penyusup: a sneaky spy swing on a keroncong ensemble
  - Congklak: calm Javanese siter and gender
  - Werewolf: gong and rebab at night, sasando and tifa by day, bedug for the vote

  Few layers, short motifs and gaps: full songs in the same styles were "cool but not game music".
  A loop with a beat is cut on the bar (Pamer Studio's `krida/scripts/beat-loop.mjs`), never faded
  over itself.
- **Penyusup sounds (owner, 2026-12-24):** seven narrator lines in both
  languages (same voice) and three effects. When each plays is shared code (`PenyusupCues`); the
  reveal waits for the motion so the sound never gives the result away.
- **Kata Berantai sounds (owner, 2026-12-25):** ten narrator lines in both languages (a
  lost life, out of lives, the eight categories) and two effects. When each plays is shared code
  (`KataCues`); the last five seconds of one's own turn tick.
- **Urut Angka sounds (2026-12-27):** three narrator lines in both languages (wrong card, time up,
  the hint) beside the shared turn, win and lose lines. Wrong card and time up are said only for
  people on this device. Its effects are shared ones; when each plays is `UrutCues`. "Wrong card"
  waits 0.35 s, until the card has turned over (owner, 2026-12-28).

## Congklak

- Traditional rules: sowing runs clockwise, each player's store is on their left.
- **Tembak (capture) rule** is a pre-game option, default the Indonesian rule: a capture only
  counts once this turn's sowing has passed your own store ("Past store"); the other option is
  "Anytime". A "once per game" reading was rejected.
- **Who starts:** Me / Opponent / Random, default Random. Rock-paper-scissors start was rejected.
- **Last seed in your store** (owner, 2026-12-06): pre-game option, default "Play again"
  (the traditional extra turn). The other option is "Next player": the turn passes. Quick
  match stays on Play again.
- **Play card** (owner, 2026-12-06): "Past store" and "Next player" are toggle chips under
  Rules, same as ular tangga and ludo, with one hint for the last tapped chip. Who starts
  stays Me / Opponent / Random. The two seat tiles use the same red and blue as perang kapal.
  Board seeds stay cream and tan.
- **Computer strength** (owner, 2026-12-06): medium looks one move ahead and slips into a
  random legal hole about half the time, so it is much weaker than hard, which searches five
  plies and does not slip. Easy stays a random legal hole. Do not close that gap.
  `BotTest.congklakMediumStaysMuchWeakerThanHard` locks the depths, the slip rate, and hard
  winning at least 9 of 10 games. The shared-tests workflow runs it on every push that
  changes `shared/`.
- Game screen: gold rings only on playable pits, never on the stores; store labels instead;
  "seeds in hand" count while sowing.
- Seeds come in two colors, one per side: cream seeds start in seat 0's holes, tan in seat
  1's (owner, 2026-11-12). They keep their color as they are sown.
- **No sow-path camera zoom** (owner, 2026-11-14): the board stays on the whole-board view
  while seeds are sown (no ease in/out onto the path).
- **No gameplay camera zoom** (owner, 2026-11-14): ludo, ular tangga and gaple stay on the
  whole-board / whole-table view (no ease in/out onto the die, mover, pick rings or open
  ends). Menu card previews may still frame a tight still.
- Deferred, each its own task: multiple rounds with burnt (hangus) holes (probably a protocol
  bump) and the simultaneous first move.

## Who goes first

- **Dice-off (owner, 2026-12-07):** ludo, ular tangga, congklak, perang kapal and balok
  each throw a die at the start. The highest throw plays first, then the next highest,
  and so on. Ties rethrow among themselves until every seat differs. Computers throw
  themselves. The host rolls. Ular tangga and ludo then keep playing with the die, in
  that order. Congklak, perang kapal and balok use the die only to set the order.
  Congklak no longer has a Me / Opponent / Random chip. Perang kapal no longer picks
  the first shooter at random; the first seat of the order shoots first, after both
  fleets are placed. Gaple opens the first hand with the highest double; with match to 250
  on, the winner of a hand leads the next (owner, 2026-12-19). Werewolf stays by role at night.

## Ular tangga

- Fixed board, defined in code. Default rules: land exactly on 100 (an overshoot stays put),
  a 6 rolls again, play goes on until one player is left. Options: bounce back, a 6 to enter,
  first to finish ends the game, no extra roll on 6.
- **First player by dice-off:** every player throws, ties rethrow among themselves, the throws
  set the whole play order. Played by hand (bots throw by themselves).
- 3D die: tap for a short toss, hold to spin and release for a long throw. Both players see the
  same throw ([dice-animation.md](dice-animation.md)).
- **Pawn colours** are picked in room lobbies (a colour another person holds is disabled). A
  computer's colour can be taken: you switch with that computer. On this phone every
  seat picks its own (2026-12-28).

## Nearby and online rooms

- **LAN lives under Nearby** (2026-11-12): no fourth Play-on tile. Nearby means same place —
  Bluetooth (BLE) or Wi‑Fi/hotspot (Bonjour `_krida._tcp`). When Nearby is selected, a
  Bluetooth | Wi‑Fi control chooses the radio (default Bluetooth, so today's nearby stays
  the same). Same 4-letter codes, lobby and join screens as BLE. Offline LAN is README
  multiplayer roadmap step 6; built 2026-11-12 (phone checks still open).
  **Joining tries both** (2026-12-28): the 4-letter code does not say which radio the host is on, so a
  guest searches on the picked one and, after 3 s, on the other too; the first to reach the host wins
  (`EitherTransport`). Android adds Bluetooth only when it is already allowed.
- Join by QR code or by typing the 4-character code. The QR holds the room link
  `krida://join?room=ABCD`. No new dependencies for QR: shared Kotlin encoder, VisionKit on iOS,
  Google code scanner on Android (no camera permission).
- The host can add computers to empty seats in an ular tangga room; host + one computer can
  start. Not offered for congklak, which has its own vs-computer mode.
- Online play goes through our Cloudflare Workers relay (plan and steps in
  [online.md](online.md)). A dropped player gets a 15 s countdown, then a computer plays the
  seat; they can rejoin and take it back any time during the game ("Rejoin / Forget" on the
  menu).
- **Finding a room asks for no player count (owner, 2026-12-27):** in every game, so more searches
  meet. The search joins a public room of any size that has space; without one, all searches of
  a game wait in one queue for its usual table (two-player games 2, Werewolf 8, Penyusup 5, the
  rest 4). After 20 s the vote below still starts with fewer. Creating a room still asks. Older
  apps keep their chosen size and share the queue when it is the usual one.
- **Quick match (the chosen total was dropped on 2026-12-27, above):** search for the selected total (2 for congklak; 2–4 for ular tangga).
  Ular tangga defaults to four seats. Full human groups proceed immediately. After 20 s,
  two or three humans vote to start with just those humans or fill the remaining seats
  with computers; they can also keep searching together or cancel. Every player sees the
  live tally (a dot per player) as a poll. The vote lasts 15 s (decided 2026-11-10): it ends
  early once everyone has voted and one choice leads; at the deadline the choice with more
  votes wins, and a tie or no votes searches again for 20 s with a note saying why.
  Membership changes clear the votes and restart the timer.
- **Quick match uses standard rules (2026-11-10):** a matched group always plays the default
  rules (`StandardRules` in shared: ular tangga defaults; congklak tembak after the store),
  whatever the matched host saved. Who goes first is the dice-off, not a saved rule. Custom rules stay in rooms someone
  creates; a public room plays its host's rules. The Join room search card says so.
- **Countdowns look the same everywhere (2026-11-10):** a draining ring with the seconds in
  the middle, red for the last 5 s: quick-match search, the vote, and a dropped player's wait.
  A lone player can choose 2–4 total seats (including themselves) against 1–3 computers
  locally; congklak stays at two total seats. A partial human group stays online.
- **Matchmaking UI alignment approved:** reuse the room header and compact status cards;
  see [mockup](mockups/matchmaking.svg). Implement Android first, then iOS next session.
- **Public rooms and combined joining (2026-11-10):** online home offers Create room and
  Join room. Creation puts Room setup on the left and Private / Public plus Create room
  on the right; default Private. Public rooms are discoverable by matchmaking and still
  accept code/QR joins. Private rooms accept code/QR only. Join room combines searching
  with manual code/QR. Search prefers an available public lobby for the same game and
  selected total seats, then retains group matchmaking and its existing fallback offers.
  Waiting groups stay together. Existing public-room hosts keep their rule choices and
  manual Start; full, started and disconnected rooms cannot receive matches. Approved
  [mockup](mockups/public-rooms.md). Android and relay first, then iOS (done 2026-11-10).
- **Accounts are optional** (2026-11-11): playing never needs one. Sign in with Apple (iOS)
  and Google (both) from an account button on the menu; the relay keeps only the provider's
  user id and a display name in D1, no email. Google runs as a browser flow through the
  relay, so no sign-in SDK is added. Deleting the account is in the app.
- **Sign-ins expire after 180 days unused** (agent, 2026-11-12, asked for by the owner): the
  relay keeps a session's last use (updated at most every 10 minutes
  since 2026-12-27, so the owner's list can show the time) and a daily cron
  (`cleanUpAccounts`) deletes sessions unused for 180 days, their push tokens and expired
  sign-in challenges. The player just signs in again. Accounts themselves are never removed
  for inactivity.
- **Friends** (2026-11-11): every account has one fixed friend code. Adding by code or
  `/f/CODE` link is instant and mutual, with no request to accept; either player can remove
  the other. A friend row shows only the display name. Approved
  [mockup](mockups/friends.md).
- **No Firebase** (2026-11-11): Android gets no FCM push. Invites on Android show while the
  app is open (over the relay) or come as a share link; iOS may use APNs.
- **Name and avatar** (2026-11-12): a signed-in player can set and change their name, and
  it replaces the device name on their seat in rooms. Avatars are a shape + colour mix
  drawn in code (any of 12 shapes with independent background and symbol colours) or the
  Google profile picture; no photo uploads. Plan: step 10d in [online.md](online.md).
  Approved [mockup](mockups/profile.md).
- **Emoji avatars** (owner, 2026-12-28): avatars are one of 178 emoji, in nine themes, on one of the 14 colours, or
  the Google picture. One uniform set of pictures on every phone and the site (Noto Emoji), not
  the system font. Every avatar moves by itself while its owner has Krida Plus (Remove ads does
  not count) and stands still otherwise; there is no still or moving choice. The relay decides
  it for accounts. The movement is Google's (Animated Noto Emoji, CC BY 4.0, credited on the
  terms page), at 112 px and 10 frames a second. Only the still pictures ship in the app (0.4 MB),
  as in Catat Saja: a phone downloads a moving one (about 45 KB) from the site when it first
  shows and keeps it, and shows the still one until then. In a nearby room without internet the
  phones pass on the moving avatars in use there, nothing else (protocol.md). A phone accepts
  only a picture with the digest the app knows, so a published one never changes. Every emoji in
  the list needs an animation in that set. The twelve shapes players had picked show as the matching
  emoji on the same background; the stored value stays so older apps still draw the shape. This
  replaces the shape and symbol pickers. Computers keep their icon. Movement stops with reduced
  motion, off screen, in the background and below 24 dp.
- **Computer seats** (2026-11-16, names updated 2026-12-10): every game picks a short
  Indonesian given name from shared `BotNames` (unique in the room; suffix if the pool is
  exhausted), assigns `Avatar.botMix(seat)` on the wire, and shows a desktop/computer icon
  on that generated background (not a human shape). Lobby “Computer” / “+ Computer” labels
  stay as the action name; seated bots use the picked given name.
- **Host leave confirm** (2026-11-16): when the host of a linked room (nearby or online)
  backs out of the lobby or a mid-game board, show a confirm that leaving closes the room
  for everyone. Guests and local / pass-and-play leave without it.
- **Notification permission** (iPhone, 2026-11-12): asked right after sign-in, never at
  launch. The app shows its own card first (what the notifications are for, Not now /
  Allow); the iOS question comes only after Allow, so a Not now does not use it up.
- **Invites** (2026-11-12): only the host of an online room invites, and only friends. An
  invite is delivered over a per-account inbox WebSocket while the friend's app shows a
  menu, and lasts 2 minutes. No switch to turn invites off yet. Approved
  [mockup](mockups/invites.md).
- **Players online on the game cards** (owner, 2026-12-10): each home game card adds the
  number of people in that game's online rooms (lobby or playing, host and guests) after the
  player range, e.g. "2–4 players · 12 online". Only online rooms count: nearby, this-phone
  and computer games never reach the relay. Hidden when nobody is online. The app asks the
  relay every minute while the cards are shown.
- **Games played on the game cards** (owner, 2026-12-10): each card's tagline line ends with
  how many times that game was played on every phone, shortened ("1.2k played", "1,2 rb
  dimainkan"); hidden at zero. One game started (or restarted) counts once, by the hosting
  phone, in every mode including this phone and computer games. Phones send only the game id
  and a count, queued while offline. The privacy pages and store privacy answers say so.
- Relay deploys on push to `main` touching `relay/`. A deploy may blip WebSockets; mid-game
  rooms resume within the reconnect grace (host key + guest rejoin tokens). Prefer
  `workflow_dispatch` for risky releases if many lobbies are busy.

## Ludo

- Free-for-all only for v1 (2–4 seats, four tokens each). Partner teams (2v2) are deferred.
- Default rules match common Indonesian/app Ludo: a 6 leaves the yard onto the colour’s
  start square; a 6 rolls again; three 6s in a row burn that third roll and end the turn;
  landing exactly on the home stretch finish is required; capturing a lone opponent token
  sends it to the yard and grants another roll. A colour's start square only holds that
  colour: others may pass over it but cannot stop there (owner, 2026-12-17). The four starred
  safe squares (eight steps past each start) and the home stretch are safe; two or more of
  the same colour on one square form a block (safe, and others cannot land there). A block
  shows as a tower: same-colour tokens stack on one another (lowest pawn at the bottom), and
  colours sharing a safe square stand apart in the cell (`LudoBoard.tokenSpot`; owner,
  2026-11-12). The
  board mesh shows those stars, home-entrance arrows (into each finish lane, not on the
  start squares), coloured yard pads and a four-triangle centre, matching a classic
  Ludo board. Non-play yard colour and inner cream are continuous slabs (not gapped
  tiles); only the four yard slot pads keep spacing, with cream padding between them.
- Host options (same idea as ular tangga): no-6-to-enter, no extra roll on 6, no extra roll
  on capture, first to finish ends the game, and "Tower blocks" (`blocksStopPassing`).
  On is now the normal rule (owner, 2026-12-17): a tower of two or more stops every
  opponent, including a bigger tower. One token cannot pass just because another tower
  sits behind it, because a roll moves a single token. Your own tokens can still pass.
  Off remains the casual rule where a tower is only safe from landing. The wire default
  stays off so an omitted field still means jumping; quick match and a one-time settings
  migration send it on. Quick match will use the defaults
  (`StandardRules.ludo`).
- Pawn colours are the same four as ular tangga (red, blue, green, yellow), picked in room
  lobbies and when a lone person plays computers on this phone (switch with a computer).
- **Roll timer (2026-11-10; ular tangga 2026-11-11):** when it is a local player's turn to
  throw, a 15 s countdown (`Krida.ROLL_TURN_MS`) sits above the die (`CountdownRing`). Holding
  the die pauses it; at 0 the phone rolls a short toss. Same on ludo and ular tangga (tap /
  hold / long toss and the countdown).
- **Board facing (2026-11-10):** each phone orbits the camera so that player's pawn colour
  sits bottom-left (`LudoBoard.cameraEyeFor`; corners are red→green→yellow→blue clockwise,
  not colour-index order). Pass-and-play keeps seat 0's colour there; guests and the host
  each see their own side.
- **Board layout (2026-11-10):** classic corners — red bottom-left, blue top-left, yellow
  top-right, green bottom-right — with matching clockwise starts, home stretches, stars
  (start+8) and centre triangles.
- Shared rules and board path geometry first; UI mockup approved
  ([mockups/ludo.md](mockups/ludo.md)); Android done, then iOS.

## Perang kapal

- Fourth game (2026-11-12). Classic Battleship; game id `perang_kapal`. Mockup approved
  ([mockups/perang-kapal.md](mockups/perang-kapal.md)).
- **English name (owner, 2026-11-14):** show **Battleship** in English; Indonesian stays
  **Perang kapal** (same pattern as ular tangga → Snakes & ladders).
- **Player HUD (owner, 2026-11-14):** left-column tiles like ular tangga / ludo / gaple, not
  congklak pills.
- **2 seats only.** This phone is person vs computer, or two people passing the phone behind
  a "Pass the phone to …" cover (owner, 2026-11-12; first decided as vs computer only).
  Nearby / Online allow person / computer seats like the other 2-player games.
- **Computer strength** (owner, 2026-12-06): on this phone the play card offers Easy, Medium
  and Hard, the same row as congklak. Easy wanders more often; hard hunts on a checkerboard
  until it hits. Quick match stays on Medium. A shot the timer fires is still the easy shot.
- **10 × 10 grid**, fleet 5 / 4 / 3 / 3 / 2 (Kapal induk, perang, penjelajah, selam, perusak).
  Ships orthogonal, no overlap or overhang; **may touch**. Default: alternate **one shot**
  per turn (hit does not grant another). Quick match uses `StandardRules.perangKapal`.
- **"Hit, go again" (owner, 2026-12-08):** a rule chip on the setup screen, off by default and
  saved on the device. When on, a hit lets the same player fire again until a miss; otherwise
  the turn passes as usual. The host's choice applies to this phone, nearby and online rooms
  and is shown to guests in the lobby. Quick match always plays it off.
- Shared rules / board / bot first, then Android (both done 2026-11-12), then iOS. Voxel
  grids, no textures. Fog of war: `PrivateStateRules` + per-seat `state` payloads from
  `HostSession`; simultaneous placement via `GameRules.actingSeats`.
- Placement and board (owner, 2026-11-12, both platforms): ships are voxel models, not
  boxes; the tray shows the ships themselves, to tap then place or to drag and drop; a tap
  on a placed ship turns it (no Rotate button); in battle the opponent's grid is large and
  your own a small view-only copy.
- **Turning a crowded ship (owner, 2026-11-12):** a tap on a placed ship turns it around its
  middle; when that spot is taken or off the board it turns on the tapped cell, then on any
  other of its cells, sliding along the new line to wherever it fits
  (`PerangKapalGame.turnedBow(fleet, ship, tapped)`). Only a ship with no free turn stays put.
- **Placement timer (owner, 2026-11-12):** placing the fleet has a countdown, 60 s
  (`Krida.PLACE_FLEET_MS`), shown as a ring beside "Place your fleet". At 0 the phone places
  the ships still missing at random, as the easy computer would
  (`PerangKapalGame.timeoutFleet`), and taps Ready. Ships already on the ocean stay where the
  player put them (agent's choice; the computer itself places a whole random fleet). The pass
  cover stops it; each person's placing turn starts a fresh countdown.
- **Firing timer (owner, 2026-11-12):** each shot has 15 s (`Krida.PLAY_TURN_MS`), the ring
  above the fleet lists; at 0 the phone fires the easy computer's shot
  (`PerangKapalGame.timeoutMove`). Auto-play after a timeout applies as in the other games: a
  player who let the placement or firing timer run out gets their later shots fired after
  `Krida.AUTO_PLAY_MS` until they tap the radar themselves. **Autopilot button (owner,
  2026-11-12):** while that seat is on auto, the timer slot shows a circle button the same
  size as the countdown ring (play icon); tapping it clears auto without needing a move, and
  the next local turn gets a normal countdown again. Same control in every timed game.

- Added by the agent, not asked for (tell the owner if they should go): placing a ship
  selects the next ship not yet on the ocean; a gold ring marks the last shot; a peg on a
  ship stands on its deck so hits on your own ships show.

## Gaple

- Fifth game (2026-11-12); game id `gaple`. Rules and mockup in
  [mockups/gaple.md](mockups/gaple.md).
- **Drawing option (owner, 2026-11-12):** a "Drawing" setting (Off / Until it fits) for 2–3
  seats; the host draws for a stuck seat automatically, no draw button. Off keeps the
  traditional no-draw rule.
- **Player HUD (owner, 2026-11-13):** gaple uses ular tangga / ludo left-column tiles for
  every seat count (2, 3 or 4), two a row — not congklak pills. Same rule in
  `docs/design.md`. Perang kapal also uses those tiles (owner, 2026-11-14).
- **Larger table on screen (owner, 2026-11-14):** camera fit uses the felt
  (`GapleScene.fitBounds`); left/right hands sit on the felt edge (not the outer rim) so
  they stay clear of the seat tiles without shrinking the board. Your hand is larger
  face-up voxels on the near rim; status pills sit in the left column.
- **End rings after pick (owner, 2026-11-13):** board end rings stay hidden on your turn
  until you tap a tile. One legal end → plays there immediately; both → only those two
  rings light; tap a ring to place. Avoids showing both empty ends before a pick so
  players don't tap the wrong side. No camera zoom onto the ends (owner, 2026-11-14).
  When both ends show the same number (always the second move, after the double opener) the
  tile plays on the right end straight away (`GapleGame.autoEnd`): the choice changes nothing,
  and a tester read the ring prompt as the game ignoring taps (agent, 2026-11-19).
- **One hand (owner, 2026-12-06):** a game is one deal, like the other games. Whoever empties
  their hand wins; if nobody can play, the lowest pips win. Their score is the pips left in
  the other hands. There is no match to 100. Play again starts a new game.
- **Match to 250 (owner, 2026-12-19):** optional, default on. Each hand still scores the
  leftover pips; scores add up and the first to 250 wins. After the first hand the previous
  winner opens the next hand with any tile, so it need not be balak 6. Off keeps the one-hand
  game. The wire default stays off so an omitted field still means one hand; the apps and
  quick match send it on.
- **Double when the last tile fits both ends (owner, 2026-12-19):** if someone goes out
  with a tile that fits both open ends, the leftover pips are doubled. Same number on both
  ends counts: the tile can go on either side. A gaple (nobody can play) does not double.
  The match target stays 250.
- **Partners score both teams (owner, 2026-12-19):** with partners, the winning team scores
  team A's leftover pips plus team B's, including the winner's partner. Without partners the
  winner still scores only the other hands. Doubling applies to that total.
- **Ad between rounds (owner, 2026-11-12; every finish 2026-11-14):** against computers only,
  Play again opens with the shared interstitial (`Ads.afterGame`) when one is ready; none
  in rooms, none after "Remove ads".
- **Turn timer in every game (owner, 2026-11-12):** no game may wait forever on a player.
  Each turn has a countdown and at 0 the phone moves for the player. Gaple: 15 s
  (`Krida.PLAY_TURN_MS`), then `GapleGame.timeoutMove` (what the easy computer would play,
  owner 2026-11-12; first the heaviest fitting tile); the round-end
  card also counts down and the host deals on. Congklak: 15 s to pick a pit
  (`Krida.PLAY_TURN_MS`), then the phone plays what the easy computer would pick
  (`CongklakGame.timeoutMove`, a random hole with seeds) as if the player tapped it (owner,
  2026-11-12); the ring sits on the far right (top: beside the speaker; bottom: trailing
  edge) and stops while seeds are sown (owner, 2026-11-13).
  **Auto-play after a timeout (owner, 2026-11-12):** once a player on this phone lets a
  timer run out, the phone plays that player's later turns (roll, pick, move) after a short
  pause (`Krida.AUTO_PLAY_MS`, 0.8 s) with no countdown, as the easy computer would, until the
  player acts themselves (taps or holds the die, taps a token, pit or tile) or taps the
  autopilot button in the timer slot (owner, 2026-11-12). The button stays on screen while
  any local seat is on auto — including during opponents' turns — until tapped (owner,
  2026-11-13). Every timed game, on Android and iOS. The flag is per seat on this phone and
  is not sent to other phones.   Ludo:
  after a roll with more than one token to choose, 15 s to pick (`Krida.PLAY_TURN_MS`), then
  the easy computer's pick (`LudoGame.timeoutMove`, any legal token). **Ular tangga / ludo
  timer on the seat tile (owner, 2026-11-13):** the countdown and autopilot sit under that
  seat's left-column tile (reserved slot, like congklak's pill), not above the die, so the
  die column stays put. Perang kapal: 60 s to place the fleet, 15 s per shot (see the perang
  kapal section).
- Added by the agent, not asked for: passes are automatic (the host skips a seat with no
  fitting tile and lists it in `lastPasses`), so there is no Pass button. A double at a turn
  of the line lies lengthwise in the L-shaped corner instead of across. If no double is dealt
  in round 1 (possible with 2–3 seats), the heaviest tile opens.

## Werewolf

- Sixth game (2026-11-16); game id `werewolf`. Mockup:
  [mockups/werewolf.md](mockups/werewolf.md).
- **Seats:** 5–8 (person / computer). **No BLE.** Nearby is **Wi‑Fi / LAN only**; Online
  unchanged. **This phone** vs computers is allowed for practice (owner, 2026-11-16).
  `Krida.MAX_PLAYERS` raised to 8 so this game can fill; other games stay at their own
  `maxPlayers` (≤ 4).
- **Roles (dealt):** Serigala, Penduduk, Peramal (exact role on peek), Dokter, Pemburu,
  Penyihir (heal and poison once each). Counts by lobby size in the mockup.
- **Kepala desa (Sheriff):** public elected badge (not a dealt card); lynch vote ×2; names a
  successor on death. Not the same as Pemburu or Peramal.
- **Day talk:** structured **claim chips**, not free text or voice (owner, 2026-11-16).
  Discussion phase: pick a preset claim and often a target seat (e.g. “I suspect …”,
  “I am Seer …”, “I protected …”). Host fans out like emotes; bilingual catalog; cooldown.
  Emotes stay for quick reactions. No free-text chat, no voice. Living players can tap
  **Ready** (`WerewolfMove.done`); when every living seat is ready, discussion ends early
  and the lynch vote opens (owner, 2026-12-10). The discuss timer still advances otherwise.
- **Bots:** easy / normal / hard for night actions and votes; mid-game hand-off to bot;
  quick match may fill empty seats with computers (final count 5–8).
- **Timers:** night 45 s, discuss 60 s, election / vote / hunter / successor 20 s
  (`Krida.WEREWOLF_*` constants).
- **Village board (owner 2026-12-03, `1A 2A 3A 4A`):** centre panel is a persistent
  code-drawn voxel villager ring (alive/dead, Kepala desa badge, vote / self highlight).
  Night / Dawn / Lynch and a short town/wolves **win pose** are ~2 s motions on that cast —
  not separate cutscenes. Skip once → auto-skip later beats that match for that player;
  phase timer does not wait. Mockup:
  [mockups/werewolf-village.md](mockups/werewolf-village.md). Android + iOS built
  2026-12-03; device checks open.
- **Board seat indicators (owner 2026-12-10):** remove the left/tall seat strip; float
  compact near-full nameplates above each villager (avatar / #, name, link dots, own role,
  Kepala desa, Voted, Eliminated). Tap your chip for the role card. Shared
  `WerewolfVillage.seatLabelAnchor`; Filament / RealityKit project to native overlays.
- **Village v2 (owner 2026-12-07, "build it now", no storyboard):** clearing with campfire,
  huts and pines; chibis with eyes, arms and four headwear styles. Villagers sleep at night
  (Zzz, stars, moon, glowing eyes in the trees, never tied to a seat), turn to whoever
  makes a claim (speaker hops with a bubble), face their open vote target, fall and leave a
  gravestone when eliminated (lynch: walk toward the fire first). Win: town jumps and
  spins; wolves: villagers cower, fire dims. All motion in shared
  `WerewolfVillageAnimator`; renderers only copy matrices. Panel header is one line and the
  action area sizes to its content so the village gets the height.

## Link quality on seats

- Small **4-dot** link/latency cue on the bottom of each player seat tile, every game that
  has seats over a link (Nearby / Online). Fills by measured quality (ping / recent
  delivery); empty or dim when unknown / local-only / bots. Keep it quiet — not a large
  signal-strength HUD (owner, 2026-11-16).
- **Online pings every 10 s, not every second (owner, 2026-12-27).** They only feed the dots,
  yet were most of an online game's billed relay messages. A sample lasts 25 s there. Bluetooth,
  Wi‑Fi and same-phone play keep 1 s and 5 s. A dropped player is noticed from the closed
  socket, never from pings. Interim: server-hosted rooms (below) need no pings.

## Online host

- **The server is where online rooms are heading (owner, 2026-12-27).** Every phone becomes a
  guest, so a game survives any one phone leaving, and it should cost the least relay requests:
  replies to players leave the server for free and no link pings are needed. A phone as host with
  other phones as backup was considered and dropped: it costs more and would hand hidden cards
  and roles to other phones.
- Move over one game at a time, starting with Congklak quick match, once its compute cost is
  measured on Cloudflare. Until then online rooms stay phone-hosted, and rooms made by older
  apps stay so after. Nearby and same-phone play always keep a phone as host, for play without
  internet. Design and what is missing: [server-host.md](server-host.md).
- **The transition ends with a cleanup (owner, 2026-12-27).** Once every online game is
  server-hosted and the app versions that host on a phone are no longer in use, delete what is
  left unused; the list is in [server-host.md](server-host.md), "Cleanup after the move".

## Playing in a browser

- **An account opens everything, a shared link opens one room (owner, 2026-12-30).** Signed-in
  players get an experience like the phone's in the browser. Without an account a browser plays
  only in the room whose link a phone player shared: no computer game, no other room. A prototype
  with all ten games exists; what it covers is in [web-game.md](web-game.md).
- **The browser is for Krida Plus (owner, 2026-12-30, built in the prototype).** This replaces "an account opens
  everything" above: playing in the browser needs Plus, from the free 7 days, bought in the app, or
  bought through the Dahlunas project. A guest without an account may still play in the room whose link
  a phone player shared, and only there.
- **Seven free days of Krida Plus (owner, 2026-12-30).** Every account, new or existing, gets 7 days of Plus once.
  They start when the player taps "Start 7 free days", not at sign-in, and stop by themselves. They
  open everything Plus does, Plus cups included, except the 100 monthly stars, which would reward making new accounts.
  The browser has them first; the apps get them in the release after 1.0.25, because older apps would show
  them as a paid subscription and hide the buy button. In the Shop the start button sits above the prices, and the prices stay
  while the days run.

## Game lineup

- **Bot thinking pause (owner, 2026-12-19):** before a computer moves, the board waits
  about 1.2 s so the turn reads as thinking, with the existing “thinking…” status. Board
  animations stay at their current speed. Perang kapal battle stays longer (1.6 s, then
  1.4 s) so shot voice lines can finish. Dice-off openings stay at 1.5 s.
- Dam-daman and macanan are dropped from the web page and the plan (owner, 2026-11-12).
  Add either one only if users ask for it. The web page lists only games that exist.
- **Balok** (owner, 2026-12-06): 8×8 block puzzle, game id `balok`, 2–4 players. One shared
  board, three pieces, no rotation. A full row or column clears (1 per block, 8 per line)
  with a gold burst. A player who cannot place is out. The game ends when one player is
  left; the biggest score wins, and a tie goes to the last player still in. Mockup:
  [mockups/balok.md](mockups/balok.md). Shared rules, the this-phone screen, and nearby /
  online rooms are in on Android and iOS. A room uses seat-index colours.
- **Balok "Line, go again" (2026-12-07):** a rule chip on the setup screen, off by default and
  saved on the device. When on, a placement that clears a row or column gives the same player
  another turn; otherwise the turn passes as usual. If that player then has no piece that fits,
  they are out and the turn moves on. The host's choice applies to this phone, nearby and online
  rooms and is shown to guests in the lobby. Quick match always plays it off.

- **Penyusup / Impostor** (owner, 2026-12-23): game id `penyusup`, 3–8 players, one impostor,
  3 rounds. Clues are preset chips online and nearby, never free text; passing one phone uses
  spoken clues. Bluetooth for 3–4 seats, Wi‑Fi above that. A caught impostor who names the word
  gets +1 and the voters keep their point. Mockup and rules:
  [mockups/penyusup.md](mockups/penyusup.md).

- **Kata Berantai / Word Chain** (2026-12-25): the owner set the game: 2–8 players, a word from the
  last letter, no repeats, 15 seconds, a missed turn costs a life, last one standing wins, a new
  category each round. Defaults chosen while building, open to change: words are checked against a
  list inside the app; a refused word costs no life; three lives, two from five players; quick
  match takes Indonesian and English; a drawn screen without a 3D scene, because the keyboard covers
  half of it; not in the weekly cup. Details: [kata-berantai.md](kata-berantai.md).

- **Urut Angka / Number Hunt** (owner, 2026-12-27): approved from the mockup, after a street game in
  a video. 2–6 players open face-down cards in order; one wrong card closes them all and passes the
  turn; the first to open every card in one turn wins. 10 seconds per card, a wrong card shows for
  1.5 seconds, 9, 12 or 16 cards (default 12; quick match always 12). Two rules the video does not
  have: a full round without a new card shows everyone one unseen card, and 9 cards are only for
  2–4 players, because later seats rarely win with more. Details:
  [mockups/urut-angka.md](mockups/urut-angka.md).

## Progression and subscription

- **Plan (owner, 2026-12-12):** animations, free rewards, cosmetics, ranked play, a
  subscription, tournaments and merch redemption, in phases in [progression.md](progression.md).
- **Locker tab name (owner, 2026-12-15):** in Indonesian the shop's Locker tab is
  "Koleksi", not "Lemari" (a household cupboard), on both platforms.
- **No wagering (owner, 2026-12-12):** the game must stay playable for kids, so nothing is
  staked on a game or won from another player. Stars are the only currency: earned by
  playing, never sold. No paid currency or gem top-up.
- **Krida Plus (owner, 2026-12-12):** a subscription that removes ads, helps pay for the
  server and is required for Plus tournaments. `hapus_iklan` buyers keep ad-free.
- **Plus paywall (owner, 2026-12-12):** mockup approved
  ([mockups/plus.md](mockups/plus.md)). The price
  is the store's localized price. 100 ★ each month on both plans. `hapus_iklan` stays on sale.
  Plus frame, emotes, Ocean and Orchid dice and detailed stats require Active or Grace. The voluntary star ad still plays.
- **Plus plans (owner, 2026-12-14):** Rp19.000 monthly or Rp149.000 yearly in Indonesia.
  Both get 100 stars each month. Show all-time wins separately from new per-game
  finish counts, win rates and local/online splits. Old progress lacks match totals.
- **Android font (owner, 2026-12-13):** Android uses Nunito, the closest open rounded face
  to iOS's SF Rounded, whose license limits it to Apple platforms. One Latin-subset variable
  font (`res/font/nunito.ttf`, about 84 KB), OFL license shipped in
  `assets/licenses/nunito-OFL.txt`. iOS keeps SF Rounded.
- **Tournaments (owner, 2026-12-14):** weekly entry is free to all signed-in players,
  with no stars, ads or subscription required. Only weekly awards merchandise points
  (100/50/25 for the top three). Plus cups require Active or Grace and award digital
  prizes only. Both give 50/25/10 stars and the champion title for first place.
  Fixed prizes are shown before entry. Apple and Google are not sponsors. Legal review
  and IARC remain open. This supersedes the entry fees and rewards in the December 13
  [mockups](mockups/tournaments.md). Enter during upcoming or check-in, then check in
  during the window. Weekly uses Swiss standings and Plus uses brackets.
- **Cups pairing (owner, 2026-12-13):** after check-in, lazy round-1 pairing into private
  online rooms (2 seats; werewolf 5). Plus bracket field capped at 8. Host opens the
  assigned code; guest joins. Swiss / bracket reads before result reporting.
- **Cups results (owner, 2026-12-13):** ranked-style digest consensus; void advances neither;
  weekly 4 Swiss rounds then weekly merchandise points to a D1 ledger
  (merch redeem / legal / IARC still open).
- **Cups join flow (owner, 2026-12-13, "Setujui semua"):** revised flow in
  [mockups/tournaments.md](mockups/tournaments.md) ("Revised join flow",
  [tournaments-flow.svg](mockups/tournaments-flow.svg)). A Cups strip under the home
  header shows the featured cup and the player's next step (Enter → You're in → Check in →
  Checked in → table ready); Progress → Cups stays. Times are local: "Sab 21.00 WIB" /
  "Sat 21:00 WIB" (WIB/WITA/WIT in Indonesia, the system short name elsewhere), with
  "today" / "in 3h". Cup detail shows three steps (Daftar → Absen → Main). Reminders are
  local notifications scheduled on the phone on both platforms (check-in opens, and 5
  minutes before it closes), no relay push; a tap opens the cup and checks in. The
  notification question comes after the first Enter, with the app's own card first.
  Plus check-in opens at 20.00 WIB daily and weekly at 21.00 WIB on Saturday.
- **Cups minimum field (owner, 2026-12-13, "go on then"):** a cup runs only when at least
  `max(4, table size)` players check in (4; werewolf 5). Below that, when check-in closes,
  the cup is called off without drawing tables. A prize place needs at least one match won at a table; a bye
  still advances but never earns a prize on its own. Fixed with it: the weekly cup stays
  on its own Saturday and goes `live` after check-in until the ISO week ends (it used to
  roll on to next Saturday and never went live), and Plus cups are one per game per UTC
  day (`plus-<game>-YYYY-MM-DD`), `live` after check-in until the day ends. Weekly
  "Swiss" still advances winners only (a knockout); revisit when fields grow.
- **Weekly merch guards (owner, 2026-12-14):** weekly merch points are paid only when at
  least 8 players check in, and only to accounts at least 14 days old at check-in; stars
  and the title are unchanged. One phone and one address per account (hashes kept after
  the order closes and after account deletion). Check-in IPs are hashed per cup and only
  flag a shared IP on the owner's order queue on `/merch/` (moved from `/uji/` 2026-12-15), never block; they are erased once
  the cup's prizes are out. The owner ships or cancels each order there.
- **Cup rules (owner, 2026-12-13):** canonical EN/ID pages on the site (`/aturan-piala/`,
  `/en/cup-rules/`); Cups detail Rules opens them in the browser (same pattern as Plus terms).
- **Krida Community Tester (owner, 2026-12-14):** public builds from Google Play and
  the App Store. No testing group or fixed duration. Keep the existing website accounts,
  points and reports. At rollout freeze the set of accounts with at least one submitted
  report as Founding Testers. Invite codes alone do not qualify. The permanent badge is
  visible to the account holder and beside already public, approved credits only. Each
  approved report still earns one point. Points become redeemable for in-game rewards
  (see "Tester point redemption" below); they still never turn into money.
- **Invite codes on the site (owner, 2026-12-12):** `/ajak/` and `/en/invite/` share the
  same login. One code per email (`KR-…`) adds 1 point the first time it is made. The
  Uji and Ajakan pages use Bilah's card + tab layout in Krida clay style. Store-unlock
  tokens and cash referral stay out.
- **Masuk UI + uji rate limits (owner, 2026-12-12):** Sign-in matches Bilah's masuk/sandi
  pattern (forgot link inside the card, account helper under it, proper autocomplete;
  Krida nav stays). Tester route rate limits live in D1 (`uji_rate_limits`), not Worker
  memory.
- **Staff step-up + guest chrome (owner, 2026-12-12):** Review and role changes need an
  email OTP (`POST /v1/testers/admin/stepup`, header `x-uji-stepup`, ~15 min;
  `ADMIN_TOKEN` skips). Actions go to `uji_admin_audit`. The site keeps a `uji_ui` hint
  cookie so signed-in chrome does not flash guest UI. Password-reset and OTP mail use
  Workers `send_email` from `uji@krida.ardeman.com` (apex MX stays Zoho; Email Routing
  for that sender must be finished in the dashboard).
- **Krida Partner (owner, 2026-12-14):** keep existing KR codes and community points.
  Attribute one partner at game account creation, at a later sign-in with a code, or on
  the first-purchase screen
  (Plus card, Remove Ads sheet) while the signed-in account has no partner and no paid
  purchase yet (owner, 2026-12-14; `POST /v1/partner/claim`, `partnerOpen` on `/v1/me`).
  The code cannot be changed once set. Only the first paid purchase of Remove
  Ads or Plus earns 20% of net store proceeds, rounded down to whole IDR. If that purchase
  is monthly Plus, its first three paid renewals earn 5% each. Annual Plus and Remove
  Ads have no follow-up commission. Hold each order 30 days before owner review.
  Reverse refunds. Approved commission can be withdrawn from Rp50,000 by verified adults
  via manual bank or e-wallet transfer. Record a unique reference and optional masked
  receipt. Tester points and game currency stay separate and cannot be withdrawn.
- **Partner stays live before legal/tax review (owner, 2026-12-14):** `/ajak/` keeps
  offering commission now; the legal and tax check waits until Krida starts earning
  (owner, 2026-12-15) and does not block promoting Partner. The page leads with
  three steps, keeps the full terms in a collapsible section and states the 18+ rule for
  withdrawals. The site nav calls the page "Partner".
- **One sign-up for tester and partner (owner, 2026-12-14):** the Uji and Partner pages
  share one account, so nobody applies twice. A signed-in user without a `KR-` code gets
  one made on opening `/ajak/` (same `POST /v1/testers/promo`, same one-time point); the
  name and email come from the account and are not asked again.
- **Tester point redemption (owner, 2026-12-14):** testers are not paid; instead points
  buy in-game rewards. Starting prices: 50 stars for 2 points, a tester-only dice or frame
  for 5, one month of Plus for 10 (at most once a month per account), 25 merchandise
  points for 15. Prices may be tuned. Redeeming spends a balance; the lifetime total is
  kept apart so the Founding badge and credits never drop. Invite codes
  add no points (owner, 2026-12-15); the one they gave before cannot be redeemed. Rewards go to a linked game account, never to cash, and nothing is
  tied to store ratings or reviews. Roll out stars and the tester cosmetic first; Plus
  needs a store-free grant, merch waits for merch redemption. Paid testers (per report or
  a monthly panel) are deferred until the legal and tax review.
  Built 2026-12-14: one tester account links to one game account (since 2026-12-15 by Google
  or Apple sign-in on the site, see "One sign-in for the site"), only staff may change a link, and the tester-only reward is
  a profile frame, `frame_tester` (owner chose the frame over a dice skin).
- **Ranked (owner, 2026-12-12):** phase 4 mockup approved
  ([mockups/ranked.md](mockups/ranked.md)). Online, all-human rooms only, off by default.
  Rating starts at 1000 (bronze &lt;1100, silver &lt;1300, gold &lt;1500, master ≥1500).
  Integrity is multi-client consensus: every signed-in seat posts the same end digest
  within 20 seconds or the rating does not change. The relay does not learn game rules.
- **Season rewards (2026-12-12):** a season is a UTC calendar quarter. Rating does not
  reset. At the first ranked request of the next quarter, each account in the global top
  100 of any game receives the season gold frame and the Top 100 title. They are not sold.
  The first time the clock is seen, that quarter opens with no prize for earlier months.
- **Stars / XP (owner, 2026-12-12):** phase 2 mockup approved
  ([mockups/stars.md](mockups/stars.md)): home level pill, Progress screen (missions,
  streak, achievements), result-card XP/stars and Double stars (rewarded), device ledger
  for guests and D1 sync when signed in.
- **Stars are counted by the relay (owner, 2026-12-15):** the phone's star total is only a
  claim. The relay sets each reward and caps a signed-in account at 275 stars a day plus
  achievements, with 500 more at first sign-in for guest stars and items. Balances and items
  from before stay. On a signed-in phone the relay's balance is the final number; rewards
  and purchases made offline are sent later. Details in [protocol.md](protocol.md).
- **Komdigi paperwork waits (owner, 2026-12-16):** the PP Tunas self-assessment and PSE
  registration wait until Krida has a real audience, since the project may not take off. The
  known risk is in [status.md](status.md).
- **Stars for inviting friends (owner, 2026-12-16):** a friend who takes a `KR-` code on a
  game account at most 7 days old and finishes a game on 3 different days within 30 days
  earns the inviter 50 stars and gets 30. At most 5 friends a month pay the inviter. No
  purchase and no age question: it gives teens (13–17) a reward, while cash withdrawal stays
  18+. Commission is never turned into stars, because stars have no price. Promote it
  separately from commission, never to children under 13, and never as a reward for an
  install or a rating. Details in [mockups/invite-stars.md](mockups/invite-stars.md).
- **Achievement badges (owner, 2026-12-13):** each achievement row has its own badge,
  drawn in code on both platforms (no image assets): game glyph on the game card's colour,
  tier from the ring (bronze first win, gold 10 wins, accent for "play every game" and the
  7-day streak). Locked shows a grey silhouette with the progress; unlocked shows full
  colour and a small check. Bronze (`#B87333`) is local to the badge, not a theme token.
  Details in [mockups/stars.md](mockups/stars.md).

## Release

- Store listing text and privacy answers live in [store.md](store.md).
- **Privacy link in the app (owner, 2026-11-13):** the menu always has a "Privacy policy"
  control that opens the site page in the app language (`/privasi/` or `/en/privacy/`).
- **What’s New after update (owner, 2026-11-16):** when the marketing version rises, the home
  menu shows a once-per-version card (current bullets only, EN/ID). Dismiss stores the seen
  version. No full in-app changelog history. Public archive stays on the web (`/catatan/`,
  `/en/changelog/`), source list in [changelog.md](changelog.md); store “What’s New” paste
  blocks stay in [store.md](store.md). No in-app terms or about pages yet.
- **First store publish path (owner, 2026-11-13):** App Store — upload a build and submit
  that version for **production** App Review (no TestFlight tester track as the goal).
  Play — **closed testing** first (required before production), then production later.
  Upload still uses the usual IPA/AAB pipelines; Apple’s upload lands in App Store Connect
  either way.

### Merch catalogue (owner, 2026-12-13)

Stickers cost 100 weekly cup prize points and a T-shirt costs 500. See [merch](merch.md).

### Merch redemption closed (owner, 2026-12-15)

Merch earns nothing by itself, so redemption is closed again; no order had been placed. The
catalogue stays on the site as "coming soon", and weekly cups keep paying prize points.

### Merch sign-in (owner, 2026-12-14)

The merch page shows its catalogue to everyone; signing in is only needed to redeem. It
signs in with the game account, Apple or Google, through the relay. Since 2026-12-15 a tester
session opens it too, to look at only (next section). Tester points reach merch through the
linked game account.

### One sign-in for the site (owner, 2026-12-15)

Merch, Test and Partner share one sign-in: Google, Apple, or email and password. The game's
8-character link code is gone from the apps; the relay and the Test page still take codes
while version 1.0.14 is in use.

- **Linking** happens in Settings (or on merch) by signing in with Google or Apple and
  confirming the account's name. One tester account, one game account. Only staff move a link.
- **Google or Apple, not linked yet:** merch opens at once. Test and Partner ask for an email
  once and mail it a 6-digit code. A new email gets an account without a password; an email
  that already has an account is linked to it, so points, reports and the `KR-` code stay and
  no second account is made. Signing in with the old password links it too.
- **Emails are never matched by themselves.** Sign-up does not check the address, so anyone
  could have registered someone else's email first. The first time an email is proven by a
  sign-in code, a password reset, or a verified Google email that is the same address, an
  unproven password, its sessions and its game link are removed. A code never replaces an
  existing link: it answers `already_linked`, and only a reset or staff frees it. A different
  Google or Apple address does not prove the site email. Signing in on the site with Google
  does, when Google has verified that same address (owner, 2026-12-16): an account already
  linked to that Google account is marked verified and keeps its password and link; an
  unlinked account is linked and, the first time, cleared like a sign-in code. The address
  is not stored, only a hash for 15 minutes. Apple on the site still sends no email. Settings
  can mail a verify code to the site contact; that proof keeps the password, sessions and
  game link. The Settings page shows whether the email is verified.
- **Signed in by email, not linked:** merch shows the catalogue and asks for the game account.
  Once linked, email sign-in shows merch points and orders, but redeeming or cancelling needs
  Google or Apple, because a site password must not act as the game account.
- **Two game accounts** (Apple on the iPhone, Google on Android) stay separate; the second one
  cannot take the same email. On merch the newest sign-in wins, so the pages never show two people.
- **Deleted or unlinked game account:** the email account stays and can link again; without a
  password, the reset mail sets one. The owner signs in by email only.
- **Staying signed in (owner, 2026-12-21):** the site keeps its sessions in `localStorage`,
  so closing the tab or browser does not sign out, like the apps. There is no "remember me"
  box or "trust this browser" prompt. A site sign-in lasts while it is used: 30 days unused
  ends it, and 90 days after signing in ends it anyway (the same limits as Bilah Aksara).
  Staff actions still ask for the email step-up, which stays per tab. Sign out ends the
  session in every tab of that browser.

### Partner is the person, Invite Friends the page (owner, 2026-12-15)

Anyone with a site account, from the Test or the Invite page, is a Partner and gets an invite
code without asking; one sign-up serves both pages. Someone who only uses merch with their game
account is a Player. So the page at `/ajak/` (`/en/invite/`) is called "Ajak Teman" ("Invite
Friends"), its tab "Ajak" ("Invite"), and the code "kode ajakan" ("invite code"), no longer
"Krida Partner" and "Kode Partner". The Test page is titled "Community Tester". Paths, `KR-` codes and the commission rules are unchanged.

### Tickets, tester points and stars (owner, 2026-12-15)

Each balance has its own name. "Tiket" ("tickets") come from weekly cups and buy merch; they
were called prize points ("poin hadiah"), and app versions before the rename still say so.
"Poin uji" ("tester points") come from passed reports. Stars buy looks in the app. Not
"token": that is a Ludo piece in English and sounds like crypto. The relay keeps its field
and table names (`points`, `prize_points`). On Invite the commission is one amount, ready to
withdraw, with what is in process and paid beside it; the results card holds counts only.
On the owner (and admin) Invite list, each person's code also shows those counts so the
owner can compare partners without signing in as them (owner, 2026-12-15). A reversed purchase
or renewal is not counted in those purchase totals; it stays in the reversed count (owner, 2026-12-19).

### Admins (owner, 2026-12-15)

The owner picks admins from a list of the site's accounts in Settings (search, filter by role); admins cannot (agent, same day). An
account can become admin once its email is proven (Settings verify, a sign-in code or a
password reset), because admins see testers' emails. The owner's pages drop everything written for
testers, partners and players. An admin keeps it, with their own reports, points, rewards,
invite code and withdrawals, because they may be a player or partner too; they never handle
what is their own (pass or reject a report, undo a game link): the owner or another admin does.

On the account pages the word beside the die in the logo is the signed-in account's role: Owner,
Admin, Partner or Player. Beside it stands what the page is about: tester points ("poin uji") on Test, the commission ready to withdraw on Invite, tickets on Merch, nothing in Settings. Signed out, and on every other page, it is Krida.

### App usage for the owner (owner, 2026-12-15)

A page of its own (`/dashboard/`, `/en/dashboard/`), named Dashboard, shows the owner, not other admins, app usage and store money: accounts, active accounts, Plus
subscribers, Remove ads, games started, buyer payments, tax, store proceeds, and Partner share. It uses data the relay already has,
verified store orders, and one daily total per game. Amounts stay empty when the store did not send them. Phones still send no identifier with game counts, so players
without an account were not counted as people until the user list took them in (below). Admin sign-in lands on the dashboard and its tab comes
first; admins who are not the owner go on to the tester page.

Ad earnings (owner, 2026-12-31) have a section of their own, "Iklan" / "Ads": estimated earnings, impressions,
eCPM, match rate, and earnings per day for Android and iOS. They are AdMob estimates in Los Angeles days, so they
are never added to the store money.

### Registered users for the owner (owner, 2026-12-24)

A page of its own (`/dashboard/user/`, `/en/dashboard/users/`), linked from the Dashboard, lists
registered players for the owner only: name, sign-in method, joined, last active, Plus, and the phone
model, OS and app version. Android codes such as `25053PC47G` show as the shop name (Poco F7) when
Google's device list gives exactly one; a code shared by two phones stays as the phone sent it.
It has search and filters, and the relay answers 50 players at a time. The
Dashboard itself stays totals only. The apps send the phone details only while signed in; they are
kept with the session and deleted with it.
Players without an account are listed too, with the games each player has played (owner, 2026-12-27;
until then they were left out). Off in 1.0.25 (owner, 2026-12-30); on for the release after it
(owner, 2026-12-31), together with the store data forms and the privacy pages. In the EU, EEA, UK and Switzerland the app asks the age first, then for consent, and sends nothing from
players under 16 or without a yes (owner, 2026-12-30; [signed-out-data.md](signed-out-data.md)). Once on, a signed-out app sends a random id made for
this, the phone, and finished matches per game; the page tells them apart by four letters of the id.
Signing in deletes that row, so nobody is listed twice and the id is never tied to an account; unused
rows go after 90 days (owner, 2026-12-30; it was 180). An account's games come from the progress it already syncs. Matches played
before a sign-out stay with the account.
Since 2026-12-27 the list shows the time of last access, and a session without phone details gets its
platform (Android or iOS) from the app's own HTTP client name, so older app versions fill in too.
Emulators, simulators and debug builds, also on real phones, are left out (owner, 2026-12-28), since most
are our own tests: they send no games played, the relay keeps no row for one without an account, and
the list hides players seen only on them. Accounts are kept, and the device filter "Emulator /
debug" shows them. An iPhone debug build says so only after 1.0.24; older ones read as release builds.
An account that also has a release build on a real or unnamed phone stays in the list.
The Dashboard's account totals, active accounts and new accounts per day leave out the same accounts;
Plus and sales do not. Games counted before this can't be told apart.
The page opens sorted by last active, most recent first (owner, 2026-12-27); the relay's own
default stays newest account first.
Online (2026-12-25) is asked live from the invites inbox and not stored. After 1.0.21 the
app keeps that inbox open during games and lobbies too and says when a board is open, shown as
"Sedang bermain" / "Playing"; invites still show on menus only. It does not say which game. Up to
1.0.21 a player in a game or lobby shows as not online.

### Owner mail (owner, 2026-12-19)

The owner is not mailed for each new invite code or tester report. Once a day the relay
sends one digest, and only when something is new since the previous digest. A day with
nothing new sends no mail. A partner withdrawal request and a new merch order still mail
at once: each waits on the owner's confirmation. Admin step-up codes and the relay watch
are unchanged.

Since 2026-12-26 every relay mail is HTML with a plain-text copy, in the site's colors and
fonts (`mailPage` in `relay/src/testers.ts`). The digest carries no links; a mail that asks for
one action (password reset, withdrawal, merch order) has one button.

### Other apps card in the menu (owner, 2026-12-26)

The menu's play column ends with a "More apps from Ardeman" / "Aplikasi lain dari Ardeman" card
that opens the store pages of the owner's other apps: Coba Lagi, Bedug, Bilah Aksara and
Catat Saja (added the same day; a web app, so it always opens its website). It is
Krida's own card, not an ad: no ad account, no tracking. An app not in that platform's store yet
opens its website instead (Bedug on Android, Bilah Aksara on both). Everyone sees it,
players without ads (Remove ads or Plus) included, since it is no ad (owner, same day).

The list is shared by all of the owner's apps instead of being written into each one (same day):
`https://ardeman.com/apps/v1.json`, from `public/apps/` in the profile project
(`project-profile-nextjs`, whose README explains the fields). Krida asks for it at most once a
day, sends no player data, and keeps the last good copy; `MoreApps.BUNDLED` in `shared/` shows
until then. Adding an app or changing a link, label or status needs no Krida release. Each app
has a status tag per platform with fixed labels: Rilis/Released, Beta, Uji tertutup/Closed test,
Web. With more than four apps the list scrolls inside its card and category filters show.

### Update question at launch (owner, 2026-12-29)

When the launch check finds a newer version, the menu asks with a card, Update / Later, instead
of opening the store by itself. Later is remembered for that version; the next version asks
again. Opening an invite (room link, friend link, or on iOS an invite notification) skips the
question until the next launch, without counting as Later. It shows only on the idle menu and
after What's New. The settings row "Check for update" still goes straight to the update.
