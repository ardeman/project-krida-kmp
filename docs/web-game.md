# Krida in the browser (experiment)

Status 2026-12-30: a local prototype of all ten games, nine of them in 3D: against the computer, several
people on one screen, and online as host or guest. Live since 2026-12-30 at `krida.ardeman.com/main/` and
`/en/play/`, built in by the site's deploy ("On the site" below). The apps are unchanged by it, `relay/` has a small addition (below) and `shared/` got two Werewolf fixes found here
([status.md](status.md)). Code: `experiments/web-game/`.

- `shared/src/commonMain` is compiled to JavaScript as it is, so the rules, computer player, board
  and seed shapes, seed positions and camera are the apps' own.
- `src/jsMain/kotlin/` is the small layer JavaScript calls, `app/` is the page: Three.js draws the
  board, HTML the rest. Sounds and the font come from `androidApp/src/main/res`. How a game plugs in
  is under "Adding a game".
- The menu is the apps' home: the wordmark, level, stars, shop and account on top, the game card with the
  board, arrows (or a swipe) and the buttons that start, then the play card; beside the game card when the
  screen is wide. The wordmark opens the landing page in the same language (`/` or `/en/`). Wide menus and the other frames share one width, height and side inset, and the play card lines up
  with the game card. Icons and the wordmark are the Android files (`app/icons.js`). Differences: no "Nearby", ads
  or player counts. "Play on" is this device or online; on this device a tap turns a seat into a person,
  a computer or empty, as in the apps, except in Penyusup and Werewolf, where the others are all of one kind.
- The room screens are the apps' too: finding a player or typing a code side by side, the waiting room with the
  code beside the seats (pawn colors, computers, friends to invite), and one card with the turning die for
  everything in between (`app/loading.js`). An upright screen stacks the cards. Differences: no QR scanner, a
  pasted invite link becomes its code, and "Create room" takes its choices from the play card in the menu.
- The account screen is the apps' too (`app/profile.js`): the player, friend code, "Edit" and "Sign out" beside the friends.
  Editing (`app/profile-edit.js`) has the apps' name field and avatar picker; its small pictures stand still.
- Progress, Ranks and Shop are the apps' too (`app/panel.js`): today beside the badges (`app/badges.js`) and the Plus
  statistics, and Krida Plus beside the items. Differences: Ranks has the ten games to pick from, beside the
  standings when the screen is wide, and shows avatars and tiers; no partner code or restore, and the Plus card says the
  subscription is managed in the app.
- Upright phones get Congklak turned on its side, as in the apps; Urut has an upright layout.
- The dice-off uses the shared `DieSketch`, so the die, its throw and landing are the apps'.
- Built size: 469 KB of gzipped JavaScript, 84 KB font, effects and voice lines, and 315 to 373 KB of
  music per game (loaded on Start; Werewolf has three such songs).

The Congklak table does what the apps' does: levels, both rule options, 15 s turns with autopilot,
avatars, reactions, board taps, link dots, voice lines, leaving and rejoining. Differences: hints cost no ad, so
they are off in online rooms. In an online room a tap that is not a move shows the sender's
avatar on that place for a moment, as in the apps; a game on this page stays quiet.

Urut Angka has the apps' cards, sounds, 9, 12 or 16 cards and 2 to 6 players. The page that runs the
rules is the clock, as the native host is. Hidden numbers never reach a guest; a host's page knows
them, as a phone host does, and shows only open cards.

Kata Berantai has the apps' rules, words, clocks, sounds and 2 to 8 players. There is no 3D: the page
shows hearts, the word and a text field, and shrinks to what the phone's keyboard leaves. The host
judges every word, so a guest reads the reason for a refusal after its answer. As in the apps, a refused
word costs no time, a turn that runs out costs a life without autopilot, and people sharing a page get a
"turn of" cover before their 15 s start. A player search takes words of both languages.

Balok has the apps' board, blocks, line blast, sounds, rule option and 2 to 4 players. A piece is
dragged, or tapped and then placed by its top-left cell, which also works with a keyboard. Bought
Balok pieces color a player's blocks, and own lines count for the daily mission.

Gaple has the apps' table, tiles, rule options (to 250, partners, drawing), score card between hands,
sounds and 2 to 4 players. An upright phone shows it on its side, as Congklak. On one screen every hand
lies face down until the next person takes over.

Perang Kapal has the apps' ships, grids, "Hit, go again" option, sounds, 60 s to place and 15 s to
fire. Ships are dragged, or picked and tapped into place; a tap turns one. Both sides of a room place at
once: a ship shows on the ocean at once and is sent when the host has answered the one before it. A guest
only ever receives its own fleet and the ships it sank. On one screen a cover hides both boards between turns.

Ular Tangga and Ludo have the apps' boards, pawns, rule options, sounds and 2 to 4 players, and share the
die: it waits on the screen, a tap tosses it, holding it spins it and a release throws it far, where every
player sees it land on the same spot. The dice-off is thrown on the board too. Holding the die pauses the
countdown. Ludo rings the tokens that may move; each is also a button for the keyboard. Each player picks a
pawn color while a room waits. Bought dice, Ular Tangga boards and Ludo pawns are shown, and own sixes and
Ludo captures count for the missions. Difference: pawn colors can't be picked for games on one page.

Penyusup (3 to 8 players) and Werewolf (5 to 8) have the apps' night market and village, moved by the shared
animators, with name plates over the players that are also the buttons to vote, pick or accuse; plates that
would cover each other move apart. Beside the scene, or under it on an upright screen, one panel says what to
do. Quick talk, the scenes with their "Skip", the narrator and Werewolf's three songs are the apps'. A page
only shows what its own player may know, also when it is the host. On one screen Penyusup is spoken: each
person holds a button to see the word, then the group talks. Werewolf goes around at night behind a cover,
with one card of the same height for every role, and only the talk is timed. Differences: on one page either
everyone is a person or one plays computers, and Werewolf's result lists everybody's role.

The rest is the apps' too: the winner finale (`app/finale.js` draws the shared `WinFinale` on a canvas of its own),
then the result card with personal bests and wins (`app/records.js`, on this device only); sound and music apart in
the sound menu; ID | EN on the play card and at sign-in, which goes to the other address and keeps `?room=`. Games the
page starts are counted by the relay (`app/played.js`), also for the "played" numbers in the apps.

## Adding a game

- Kotlin: a `Game` in the list in `WebLink.kt` (rules, options, bot) and its board, a `WebTable`
  (`WebCongklak.kt`, `WebUrut.kt`, `WebKata.kt`, `WebBalok.kt`, `WebGaple.kt`, `WebKapal.kt`,
  `WebUlar.kt`, `WebLudo.kt`, `WebPenyusup.kt`, `WebWerewolf.kt`). Games where people talk and act at the
  same time extend `WebParty`, which has ready-made lines and more than one host clock. Local games, hosting and joining (`WebLocal`, `WebHost`, `WebRoom`)
  are the same code for every game.
- Page: a module in `app/games/`, listed in `index.js`, which describes what it has to offer: seats,
  options, texts, the board behind the menu and the view during a game. `main.js` keeps the menu,
  rooms, invites, dice-off, turn timer, ranked and result. All boards share one WebGL canvas (`gl.js`);
  a game without a board hides it. `seats.js` draws the players of games for more than two.
- Also: its music and sounds in `audio.js`, its id in `PLAYABLE` in `panel.js`, its texts in `WANTED` in
  `vite.config.js`.

## Who can play

The browser is for Krida Plus, apart from the room in a shared link ([decisions.md](decisions.md),
"Playing in a browser").

| | Computer, one screen | Create, find, join by code | The room in the link |
|---|---|---|---|
| Krida Plus (`active` or `grace`) | yes | yes | yes, with the account's name and avatar |
| Signed in without Plus | no | no | yes, with the account's name and avatar |
| No account | no | no | yes, with a typed name |

- Sign-in is the site's (`web/public/krida-login.js`), so whoever signed in on another page of
  krida.ardeman.com is signed in here. The page has to live on that domain.
- `relay/` sends a sign-in started with `?play=id|en` back to `/main/` or `/en/play/`, and lets the
  site use the account routes, `GET /v1/plus` among them ([protocol.md](protocol.md), "Accounts"). Deploy it before the page.
- The page asks `GET /v1/plus` when it opens and on "Check again"; when the relay can't answer, it says so
  and opens only the room in the link. Plus that ends while the page is open counts from the next load.
- An account that never used them is offered 7 free days of Plus at the gate; the Shop then shows until when.
  They end like Plus does: from the next load. In development `?plus=trial` shows the offer.
- Open: buying Plus through the Dahlunas project. After the free days the gate only points to the app's Shop.
- The page applies these rules; the relay does not. To it a browser guest is any guest with the
  room's code, as an app without an account is. Someone could edit the page to play the computer,
  which costs and reveals nothing.
- `npm run dev` signs in a made-up player with Plus, as Google and Apple only return to the real domain.
  `?plus=no` and `?plus=unknown` show the page without it.

## Account

Signed-in players have the apps' level, stars, missions, streak, achievements, shop, friends, room
invites and ranked rooms. Rules, prices and texts are the apps': `WebPlayer.kt` wraps the shared
engines, and the build takes the texts from the Android string files (`@texts` in `vite.config.js`).

- **The relay first.** A browser starts empty, so it takes the relay's stars and items before it
  opens the day. Otherwise it would restart the phone's streak and undo what is equipped. It never
  hands over a balance of its own.
- Rewards and purchases wait in the shared `StarOutbox`, stored per account in `localStorage`. Every
  change reads the stored copy first and one tab at a time talks to the relay.
- **No ad rewards**: no "watch an ad" and no "double stars". Nothing replaces them so far.
- The shop sells items of every game, as they belong to the account. Plus is not sold here; its
  items work when the account has it. Missions of games the page lacks say "in the app".
- A finished game counts once, and only if it was played on this page: a reload of the result does
  not. People sharing one screen earn nothing, as in the apps.
- **Ranked**: one rating per room. The page asks again for up to 20 s, until the other seats have
  reported too. Every seat's place counts; a game with a computer in it is not rated. A guest without an account is asked to sign in.
- Invites arrive while the page is in front, and show over the menus only.
- The name and avatar can be changed here. The relay has to allow it for the site, so deploy it before the page.
- **Cups** (`app/cups.js`) are the apps': the strip in the menu, the list, one cup with its steps, prizes and
  standings, and its tables. A drawn table opens by itself while the cup is on screen: the relay's host opens the
  room with the given code, the guest keeps trying until it is there. It is a private room with standard rules and
  no computers or rematch, and its result goes to the relay once. Differences: a browser sends no reminders, and
  the Plus card in the list is the cup the player entered, if any.
- Not here: deleting the account, which stays in the apps because it can't be undone.

## The way to the full app

The owner wants the browser to match the native apps (2026-12-30). The apps have ten games and about
34,000 lines per platform, so it goes in steps, each usable on its own:

1. **Congklak table and online rooms**: built, see above.
2. **Account layer**: built, see "Account". Open: whether anything replaces ad rewards.
3. **Games with a flat or simple board**: gaple, perang kapal, balok, urut, kata. Rules and bots come
   from `shared/`; each needs its screen. One step at a time, see "Stage 3 in steps".
4. **Games with a 3D board**: ular tangga, ludo: built, see above. `app/games/dice-board.js` is their scene and
   die, `dice-table.js` the players, turns and die button.
5. **Talking games**: werewolf, penyusup: built, see above. `app/games/cast.js` draws both scenes from a
   `WebCast` (`WebCast.kt`), `party.js` has the name plates and the panel.

Not possible in a browser: Bluetooth and Wi-Fi rooms, and store purchases.

Compared with the apps on 2026-12-30, by reading the code. Missing, besides what is named above:

- No players-online and games-played numbers on the game card.
- No vibration.
- No pawn color choice for games on one page, no QR scanner.
- No cup reminders, no invites while the page is closed.
- No What's New card, no list of the owner's other apps.

### Stage 3 in steps

Each step ends with a game that plays against the computer and online, with stars and ranked rooms,
and is committed on its own. The line counts are the iOS screens, as a measure of size.

| Step | Work | iOS screen |
|---|---|---|
| 3a, done | Split the shared page from the board, a game picker, rooms with more than two players; then **Urut** | 822 |
| 3b, done | **Kata** | 750 |
| 3c, done | **Balok** | 1,291 |
| 3d, done | **Gaple** | 1,431 |
| 3e, done | **Perang kapal** | 1,497 |

## Online rooms

`?room=<CODE>` opens the join form; signed-in players can also type a code or paste an invite link.
The page is an ordinary guest over the live relay ([protocol.md](protocol.md), "Online relay") with the apps' own
`GuestSession`, so released apps can host it.

- A browser hosts with the apps' `HostSession` and relay socket. As with a phone host, one that is
  switched away stops, and guests wait 15 s; its guests keep their seats when it comes back in time.
  Reloading the host's page ends its room, so the browser asks first.
- "Find a player" uses the apps' group search (`?flow=group&public=1&any=1`), standard rules. For a table of
  more than two, players who were found can agree after 20 s to start without a full table, alone or
  with computers.
- A room of three or more seats starts from two players; its host can seat computers, unless it is ranked.
- Its `hello` says `ios` on Apple systems and `android` elsewhere. Released hosts drop a `hello`
  with a platform they don't know, so there is no `web` value.
- The seat's token is kept for an hour, so a reload or a lost connection gets the same seat back.
- Rooms with another game point to the app.
- In a room the player has the apps' 15 s turn limit, then the page plays until it is touched.

## On the site

- `/main/` is Indonesian and `/en/play/` English (`?lang=` still overrides); both use the assets in `/main/assets/`.
  `scripts/install-site.mjs` puts the built page into `web/dist`, which `npm run build` in `web/` empties, so it runs last.
- `.github/workflows/pages.yml` does this on every deploy, after the room tests. It also runs when the shared rules or
  an Android text, sound or icon the page uses changes; a new icon has to be added to its `paths`.
- The room page behind `/r/<CODE>` (`web/src/pages/404.astro`) has "Play in the browser", in the visitor's language.
- The pages are `noindex`. The home page links to them with a "Browser" button under the store buttons, in the same
  style, and a note beside it that says it is for Krida Plus with 7 free days (owner, 2026-12-30).
- Open: a full sign-in with Google and Apple on the real domain, and a room with a phone.

## Run it

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
cd experiments/web-game && npm install
npm run rules    # shared Kotlin to JavaScript; again after a change in shared/
npm run dev -- --host
```

`?lang=id` or `?lang=en` overrides the browser's language. In development `?relay=ws://localhost:8787`
picks another relay. Google and Apple don't return to localhost, so the page signs in a made-up player
without the relay; `?token=<session>` signs in as an account of the local relay on port 8787 (add rows
to its `users` and `sessions`).

The page inside the site, as it is deployed (after `npm install` in `web/`):

```sh
(cd ../../web && npm run build) && npm run build && npm run site
npm --prefix ../../web run preview              # /main/, /en/play/ and /r/ABC234
```

```sh
npm test                                        # guest and host in memory
node scripts/host.mjs ws://localhost:8787       # a test host on a local relay (`npm run dev` in relay/)
node scripts/host.mjs ws://localhost:8787 ABC234 urut_angka 3   # another game, waiting for three
```
