# Congklak in the browser (experiment)

Status 2026-12-30: a local prototype in 3D: against the computer, two people on one screen, and online
as host or guest. Not deployed and not linked from the site; the apps, `shared/` and `web/` are
unchanged by it, `relay/` has a small addition (below). Code: `experiments/web-game/`.

- `shared/src/commonMain` is compiled to JavaScript as it is, so the rules, computer player, board
  and seed shapes, seed positions and camera are the apps' own.
- `WebCongklak.kt` is the small layer JavaScript calls. `app/` is the page: Three.js draws the
  board, HTML the rest. Sounds and the font come from `androidApp/src/main/res`.
- Upright phones get the stage turned on its side, as in the apps.
- The dice-off uses the shared `DieSketch`, so the die, its throw and landing are the apps'.
- Built size: 293 KB of gzipped JavaScript, 84 KB font, effects and voice lines, 373 KB music (loaded
  on Start).

The Congklak table does what the apps' does: levels, both rule options, 15 s turns with autopilot,
avatars, reactions, link dots, voice lines, leaving and rejoining. Differences: hints cost no ad, so
they are off in online rooms.

## Who can play

| | Computer, two players | Create, find, join by code | The room in the link |
|---|---|---|---|
| Signed in | yes | yes | yes, with the account's name and avatar |
| No account | no | no | yes, with a typed name |

- Sign-in is the site's (`web/public/krida-login.js`), so whoever signed in on another page of
  krida.ardeman.com is signed in here. The page has to live on that domain.
- `relay/` sends a sign-in started with `?play=id|en` back to `/main/` or `/en/play/`, and lets the
  site use the account routes ([protocol.md](protocol.md), "Accounts"). Deploy it before the page.
- The page applies these rules; the relay does not. To it a browser guest is any guest with the
  room's code, as an app without an account is. Someone could edit the page to play the computer,
  which costs and reveals nothing.
- `npm run dev` signs in a made-up player, as Google and Apple only return to the real domain.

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
  not. Two players on one screen earn nothing, as in the apps.
- **Ranked**: one rating per room. The page asks again for up to 20 s, until the other seat has
  reported too. A guest without an account is asked to sign in.
- Invites arrive while the page is in front, and show over the menus only.
- Not here: cups, season history, detailed stats, editing the profile, deleting the account.

## The way to the full app

The owner wants the browser to match the native apps (2026-12-30). The apps have ten games and about
34,000 lines per platform, so it goes in steps, each usable on its own:

1. **Congklak table and online rooms**: built, see above.
2. **Account layer**: built, see "Account". Open: whether anything replaces ad rewards, and cups.
3. **Games with a flat or simple board**: gaple, perang kapal, balok, urut, kata. Rules and bots come
   from `shared/`; each needs its screen. One step at a time, see "Stage 3 in steps".
4. **Games with a 3D board**: ular tangga, ludo. Meshes come from `shared/` as Congklak's do.
5. **Talking games**: werewolf, penyusup.

Not possible in a browser: Bluetooth and Wi-Fi rooms, and store purchases.

### Stage 3 in steps

Each step ends with a game that plays against the computer and online, with stars and ranked rooms,
and is committed on its own. The line counts are the iOS screens, as a measure of size.

| Step | Work | iOS screen |
|---|---|---|
| 3a | Split the shared page from the board, a game picker, rooms with more than two players; then **Urut** | 822 |
| 3b | **Kata** | 750 |
| 3c | **Balok** | 1,291 |
| 3d | **Gaple** | 1,431 |
| 3e | **Perang kapal** | 1,497 |

What 3a has to take apart: `app/main.js` holds the menu, room, invite, ranked and result code together with
Congklak's pits, stores and dice-off. In `WebCongklak.kt`, `WebTable`, `WebOnline`, `WebHost` and `WebRoom`
are written for `CongklakState` and two seats, and a room with another game is turned away
(`join.onGame`). Urut goes first because its screen is among the smallest. Test Congklak again after the split:
against the computer, in a room and ranked.

## Online rooms

`?room=<CODE>` opens the join form; signed-in players can also type a code or paste an invite link.
The page is an ordinary guest over the live relay ([protocol.md](protocol.md), "Online relay") with the apps' own
`GuestSession`, so released apps can host it.

- A browser hosts with the apps' `HostSession` and relay socket. As with a phone host, one that is
  switched away stops, and guests wait 15 s; its guests keep their seats when it comes back in time.
  Reloading the host's page ends its room, so the browser asks first.
- "Find a player" uses the apps' group search (`?flow=group&public=1&any=1`), standard rules.
- Its `hello` says `ios` on Apple systems and `android` elsewhere. Released hosts drop a `hello`
  with a platform they don't know, so there is no `web` value.
- The seat's token is kept for an hour, so a reload or a lost connection gets the same seat back.
- Rooms with another game point to the app.
- In a room the player has the apps' 15 s turn limit, then the page plays until it is touched.

Before release: build the page into the site at `/main/` and `/en/play/`, and add a "play in the browser" button to the room
page behind `/r/<CODE>` (`web/src/pages/404.astro`).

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

```sh
npm test                                        # guest and host in memory
node scripts/host.mjs ws://localhost:8787       # a test host on a local relay (`npm run dev` in relay/)
```
