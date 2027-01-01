# Krida protocol v1

Same bytes on every transport (BLE, LAN, online). Source of truth:
`shared/src/commonMain/kotlin/com/ardeman/krida/core/protocol/`.

## Constants

| Name | Value |
|---|---|
| Protocol version | `1` |
| Max players | `4` (host + 3 guests) |
| BLE service UUID | `6b72a1d0-4b1e-4c8a-9b8e-6b7269646101` |
| BLE `toHost` characteristic (guest → host, write) | `6b72a1d0-4b1e-4c8a-9b8e-6b7269646102` |
| BLE `toGuest` characteristic (host → guest, notify) | `6b72a1d0-4b1e-4c8a-9b8e-6b7269646103` |
| BLE `room` characteristic (host → guest, read, UTF-8 code) | `6b72a1d0-4b1e-4c8a-9b8e-6b7269646104` |
| Bonjour / NSD service type | `_krida._tcp` |
| Reconnect grace | 60 s |

Example: `{"type":"hello","protocol":1,"name":"Ayu","platform":"ios"}`

The room code (4 chars, e.g. `KRD4`) is put in the BLE advertisement when it fits: Android
hosts put it in service data; iOS hosts put it in the local name as `Krida-KRD4`. A 128-bit
service UUID plus that name often exceeds the 31-byte ADV limit on iOS, so the name is
dropped — guests that only see the service UUID connect and read the `room` characteristic
before joining. The QR code is `krida://join?room=KRD4`.

## Messages

JSON, UTF‑8, with a `type` discriminator. Game-specific data (`move`, `state`) is an
opaque JSON value owned by each game's `GameRules`.

| type | Direction | Fields |
|---|---|---|
| `hello` | guest → host | `protocol`, `name`, `platform`, `rejoinToken?`, `invite?`, `avatar?` |
| `welcome` | host → guest | `seat`, `roomCode`, `game`, `rejoinToken` |
| `reject` | host → guest | `reason` (`version`, `full`, `started`) |
| `lobby` | host → each guest | `players`, `you` (receiver's seat; seats compact when someone leaves), `capacity?` (selected lobby size; absent = game maximum), `options?` (the host's rule options; see below) |
| `color` | guest → host | `color` (pawn colour wanted, before the game starts) |
| `intent` | guest → host | `seq`, `move` |
| `state` | host → all | `seq`, `turn`, `finished`, `state`, `players`, `last?` |
| `invalid` | host → guest | `seq`, `reason` |
| `matched` | relay (matchmaker) → player | `role` (`host` or `guest`), `code?` (6-char room code, only on host; optional, new in quick match) |
| `ping` / `pong` | both | `t` |
| `emote` | guest → host, then host → all | `id` (preset from `Emotes`), `seat?` (filled by the host when fanning out) |
| `point` | guest → host, then host → all | `spot` (a place the game names), `seat?` (filled by the host when fanning out) |
| `claim` | guest → host, then host → all | `id` (preset from `WerewolfClaims`), `seat?`, `target?` (required for target claims) |
| `bye` | both | — |

`seq` in `intent` is the guest's own counter; `seq` in `state` is the host's state version.
A guest that sees a gap simply waits for the next full `state` — every `state` is a full
snapshot, so there is no diffing to get wrong.

`ping` only measures the link for the seat dots; answer every one with a `pong` carrying the same
`t`. Apps send it every second over Bluetooth and Wi‑Fi and every 10 s online (older apps: every
second everywhere), so never treat missing pings as a dropped player.

Each entry in `players` is `{seat, name, platform, connected?, local?, bot?, color?, avatar?, cosmetics?}`. `bot: true`
marks a computer player; bots run only on the host, which moves for them like any other
seat, so guests just show them (e.g. as "Komputer") and never act for them. Older guests
ignore the field. The host may add bots to the lobby before the game starts and remove
them again; the seats after a removed one move up, as when a guest leaves.

`options` (optional) in `lobby` is the rule options the host chose, as game-specific JSON,
so guests can show the rules before the game starts: congklak `{ "tembakAfterStore": true }`
plus optional `storeEndsTurn` (default false: the last seed in your store still grants another turn),
ular tangga the `UlarTanggaOptions` fields (`bounceBack`, `sixToEnter`, `firstFinishEnds`,
`sixRollsAgain`), ludo the `LudoOptions` fields (`sixToEnter`, `sixRollsAgain`,
`captureRollsAgain`, `firstFinishEnds`, `blocksStopPassing`; the last added 2026-11-12, and
older guests ignore it, so they may ring a token the host then refuses), balok the `BalokOptions`
field `clearPlaysAgain`. Fields at their default may be left out. An omitted
`blocksStopPassing` still means opponents may jump a tower; quick match and the app's
normal rule send `true` (2026-12-17). The game's `state` still carries
the options the game is played with. Older hosts leave it out (guests then show no rules in
the lobby); older guests ignore it.

`color` (optional) is the seat's pawn colour in games where players pick one (ular tangga:
`0` red, `1` blue, `2` green, `3` yellow); it is absent in other games. Every new seat,
guest or bot, gets the first free colour. A guest asks for another with `color`; the host
grants it when no other seat holds it and the game has not started, and answers with a
`lobby` either way, so a refused guest sees the colour it still has. The colours go into the
game's state when it starts. Older guests ignore the field; older hosts drop the `color`
message, so the guest keeps its colour.

`avatar` (optional) is the signed-in player's emoji (`e{emoji}-{bg}`, or `a{emoji}-{bg}` when it
moves), a shape picked in an older app (`{shape}-{bg}-{fg}`, with a zero in front, `03-4-13`,
when it moves) or a Google picture URL, sent in `hello` and copied onto that seat in `players`. Unsigned seats, bots and
older peers leave it out; phones then show the numbered seat mark. On rejoin the host takes
the latest name and avatar from `hello`. Emoji avatars came after 1.0.24: older apps don't know
the value and show the neutral person mark in rooms, and the account's default mix in the
friends list. Newer apps draw a shape as its matching emoji on the same background
(`Avatar.Mix.emoji`), while the value itself stays, so older apps keep drawing the shape. An
emoji index a phone doesn't know falls back the same way; the list only grows at the end.
Older apps read the zero in front as the same shape. The host does not check
who has Plus for a moving avatar, as with `cosmetics`.

`cosmetics` (optional) is the seat's equipped looks (`frame`, `title`, `emotes`, `dice`,
`congklakBoard`, `congklakSeeds`, `ludoPawns`, `ularBoard`, `gapleTiles`, `kapalShips`,
`balokPieces`, `werewolfRing`), sent in `hello` and copied onto that seat in `players`.
`title` is omitted when the player has no title.
Fields at their free default may be omitted. Unknown ids fall back to the free default on
the drawing phone. Older peers ignore the field. See [mockups/cosmetics.md](mockups/cosmetics.md).

The host also sends a `state` with the same `seq` when only `players` changed during a
game: a guest dropped out (`connected: false`), rejoined, or was handed to the computer.
Guests take the new `players` from it and keep the game state as it is. When a guest has been
gone 15 s, the host may let a bot play its seat (`HostSession.replaceWithBot`), so the seat
turns `bot: true` and keeps its name. A guest that sends its `rejoinToken` in `hello` gets the
seat back at any time while the game runs (also after a `bye` or a restart), and `bot` goes
back to `false`. Older hosts only take a token back within the reconnect grace (60 s from the
drop) and answer later ones with `reject` `started`. Guests show the 15 s countdown from the snapshot that first shows the seat
`connected: false`. Older guests drop same-`seq` snapshots and catch up on the next move.

`last` (optional, `{seat, move}`) is the move that produced this snapshot, so every device
can animate it (e.g. congklak sowing). It is absent on the first snapshot. Animate it only
when the snapshot's `seq` is exactly one more than the previous one; after a gap or a rejoin,
just show the snapshot. `GuestSession.lastMove` already applies this rule.

Games with fog of war (perang kapal) still use one authoritative state on the host, but each
guest's `state` payload is a **per-seat view**: opponent ships are omitted until sunk, and
`last` omits an opponent's placement move so coordinates do not leak. The host UI must apply
the same view for the local seat before drawing. Older peers that somehow joined a perang
kapal room would see the filtered JSON only; the `protocol` version is unchanged.

In every game with per-seat views `turn` is computed from the view that guest gets, never from
the full state, so it cannot name a seat the view hides. When the view does not show who acts,
`turn` is the game's fallback (0), as it already is when nobody has to act.

Gaple uses the same per-seat views: each guest's `state` carries only its own hand in
`hands` (the others are empty lists until `roundOver`, when every hand is shown), `handCounts`
for everyone, and never the set-aside tiles (`aside`). Every played tile is public, so `last`
is sent unchanged. Seats with no fitting tile are skipped by the host and listed in
`lastPasses`; there is no pass intent. With `options.match` off, a hand ends the game:
`finished` and `winner` are set together. With it on, a hand that leaves every score below
250 sets `roundOver` and `roundWinner` and leaves `finished` false; seat 0 then sends
`{"next":true}` to deal the next hand, which the previous winner opens with any tile. The
first seat or team to 250 sets `finished` and `winner`. `{"next":true}` is legal only
between hands while the game is not finished.
`options.draw` (optional, default `false`) turns on drawing with 2–3 seats: the host moves
set-aside tiles into a stuck seat's hand until one fits, and lists how many each seat drew
in `lastDraws` (optional, one count per seat, empty when nobody drew). There is still no
draw intent. `options.match` (optional, default `false`) plays several hands to 250; an
omitted field stays one hand, so an older host keeps its meaning. New apps and quick match
send `true`. `roundDoubled` (optional, default `false`) is true when the hand ended because
the last tile fit both open ends and the leftover pips were doubled; `roundPoints` already
holds the doubled number. Older peers ignore the new fields; the `protocol` version is unchanged.

Congklak's `state` carries `tembakAfterStore` (optional, default `false`): the host's choice
of the Indonesian tembak rule, under which a tembak only counts once the turn's sowing has
passed the mover's own store. It also carries `storeEndsTurn` (optional, default `false`):
when true, the last seed in the mover's own store ends the turn instead of granting another.
Guests play and animate by the flags in the state. A guest from before a field ignores it
and may animate such a move the old way; the next full snapshot puts its board right.

Balok's `state` carries `clearPlaysAgain` (optional, default `false`): when true, a placement
that clears a row or column leaves `turn` on the same seat. Guests take the turn from the
state, so an older guest plays along; it only lacks the rule line in its help.

Ular tangga opens with a dice-off that sets the play order, thrown by the players one at a
time as ordinary moves. While `opening` (optional, default `false`) is true, `turn` is the
seat to throw and a move is that seat's throw, rolled by the host. `openingRolls` (optional,
default empty) holds the rounds, one array per round with a roll per seat: `0` for a seat
that does not throw that round, or has not thrown yet. Everyone throws in the first round;
seats whose throws so far are all equal throw another round between themselves, until every
seat's throws differ. When the dice-off ends, `order` (optional, default empty = seat order)
lists the seats in play order, higher throws first, `firstTurn` is its first seat, and turns
go round in that order. `lastRoll`/`lastSeat` stay absent during the dice-off; guests find
each throw as the newly filled entry of the last round. No ular tangga guest has shipped
before these fields, so they replace the earlier host-rolled dice-off without a version bump.

Ludo, congklak, balok and perang kapal open with the same optional fields: `opening`
(default `false`), `openingRolls` (default empty) and, except congklak, `order` (default
empty = seat order). Congklak has two seats and alternates after the off, so it has no
`order`. While `opening` is true a move is a throw: the host rolls and ignores the payload.
Ludo then keeps using its die. Congklak, balok and perang kapal use the die only to set
the order. Perang kapal throws before ships are placed; `placing` stays true during the
off, and the first seat of `order` shoots first once both fleets are ready. Gaple and
werewolf have no dice-off. Older peers ignore the fields and may play the old order until
a full snapshot. The `protocol` version is unchanged.

It also carries `colors` (optional, default empty): each seat's pawn colour, `0` red, `1`
blue, `2` green, `3` yellow, all different. Empty means seat order (seat 0 red, seat 1 blue,
...). Hosts fill it from the lobby colours.

`emote` is a preset reaction during a running game (nearby or online). The catalog lives in
`Emotes` (`nice`, `lets_go`, `awesome`, `oops`, `hmm`, `ready`); there is no free text. A guest
sends `{type:"emote",id}` only; the host checks the id, enforces a 2 s cooldown per seat,
fills `seat`, and fans the same message out to every guest (including the sender). A local
host player uses the same fan-out. Unknown ids are dropped. Older peers drop the unknown
type; no protocol bump.

`point` is a tap on the board during a running nearby or online game. `spot` is an index the
game already uses: an Urut card, a Congklak pit, an Ular square, a Ludo cell (`row * 15 + col`),
a Perang Kapal radar cell (battle only), a Balok cell (`row * 8 + col`), a Gaple line tile, or a
Werewolf / Penyusup / Kata seat. A guest sends `{type:"point",spot}` only; the host checks
`spot` is in `0..255`, enforces a 400 ms cooldown per seat, fills `seat`, and fans the same
message out to every guest (including the sender). A local host player uses the same fan-out.
Each app and the browser page draw the sender's avatar, slightly transparent, on that place
for about 2 s. The browser has no Nearby, so it points only in online rooms. A tap that is a
legal move stays a move. Older peers drop the unknown type; no protocol bump.

`claim` is a Werewolf discussion chip (no free text). Catalog in `WerewolfClaims`
(`suspect`, `trust`, `saw_wolf`, `i_seer`, `i_doctor`, `i_villager`, `i_hunter`, `pass`).
A guest sends `{type:"claim",id,target?}`; claims that need a target require `target` (a
living seat other than the sender). The host checks id/target, enforces a 3 s cooldown per
seat, fills `seat`, and fans out. Older peers drop the unknown type; no protocol bump.

`art_want` and `art` pass on moving avatar pictures in a nearby room (Bluetooth or Wi-Fi, never
the relay), so avatars also move without internet. A phone that lacks the picture of a moving
emoji in `players` sends `{type:"art_want",emoji,at}`: a guest to the host, the host to the guest
who wears it. The answer is `{type:"art",emoji,at,size,data}`, `data` being up to 540 bytes from
byte `at` in Base64 and `size` the whole file (at most 200,000 bytes). The asker sends the next
`art_want` only after each answer, so a move waits behind one slice at most. A phone answers only
for an emoji that moves in this room (a guest: its own) and that it has, and stays silent
otherwise; the asker tries three times 4 s apart, then rests 20 s. It keeps the file only when it
matches `Avatar.motionDigest`. Still avatars and Google pictures send nothing. Older peers drop
both types; no protocol bump. Code: `AvatarShare`.

In game `penyusup` the same `claim` message uses the `PenyusupClaims` catalog instead:
`suspect`, `trust`, `odd_clue`, `too_vague` (all need `target`) and `know_word`.

Penyusup (`penyusup`, 3–8 seats) `state` names its category by `pack` id; `word`, `clues[].clue`
and `guess` are indices into that shared pack, so a released pack never reorders its words or
clues. `phase` is `look`, `clue`, `talk` (one phone only), `vote`, `revote`, `guess`, `result` or
`finished`. Each guest gets its own view: `word` is -1 for the impostor until the round ends,
`impostor` is -1 for the others until the impostor is caught or escapes, and during a vote another
seat's vote is -2 (voted, hidden); -1 is an abstention and null means not voted. A move sets one of
`clue`, `vote`, `guess`, `accuse`, `done`, or `advance` (seat 0 only, the host timer). This is a new
game id; the `protocol` version is unchanged.

Kata berantai (`kata_berantai`, 2–8 seats) `state` names its `category` by id; `opener` and
`chain[].word` are the words themselves, so a guest never needs the same word list. `phase` is
`intro`, `play` or `finished`; `lang` is `id`, `en` or `both`. `used` is always empty for guests. A
move sets one of `word`, `miss` (the player gives up or ran out of time; seat 0 may send it for a
late turn) or `advance` (seat 0 only, ends the intro). `invalid` reasons are `need_word`,
`wrong_letter`, `word_used`, `wrong_category` and `not_listed`. The lobby options carry `lang`.
This is a new game id; the `protocol` version is unchanged.

Urut angka (`urut_angka`, 2–6 seats) `state` has `numbers`, one per place on the table; a card that
is face down is 0 for every guest, and `seen` is always empty for guests. `open` lists the places
opened this turn in order, `shown` is the card everyone sees for a moment, `best` the furthest
number per seat. `phase` is `opening` (dice-off), `play`, `miss`, `hint` or `finished`. A move sets
`card` (a place), `miss` (the player ran out of time; seat 0 may send it for a late turn), `auto`
(the host picks a card for this seat) or `advance` (seat 0 only, closes the shown cards); a move
with none of them is the dice throw. The lobby options carry `cards` (9, 12 or 16; five or six
players play 12 instead of 9). This is a new game id; the `protocol` version is unchanged.

Werewolf `state` may carry `discussReady` (optional boolean list, default empty): during
`discuss`, which living seats have marked ready to open the lynch vote early. A living seat
sends `{"done":true}` to mark ready; when every living seat is ready (or the host timer
sends `{"advance":true}` from seat 0), the phase becomes `vote` and `discussReady` clears.
Older peers ignore the field and still wait for the timer; the `protocol` version is
unchanged.

A Werewolf guest must not learn who holds a night role, so its messages leave that out:
`nightDone` is true only for its own seat and, for wolves, their teammates (false for another
seat means not known), and `last` is sent only to the seat that made the move, by day too.
`turn` is worked out from the guest's own view (see below), so it is 0 at night for a guest
with nothing to do. Released guests use none of these for other seats; the `protocol` version
is unchanged. Hosts from before this change still send them, so guests must not show them.

## BLE framing

BLE writes/notifications are limited by MTU (iOS usually ~185 bytes, Android up to 512).
Every encoded message is split into frames:

```
byte 0     message id (0–255, wraps)
byte 1     frame index
byte 2     frame count
byte 3..   payload slice
```

Max payload per frame = `mtu - 3 (ATT header) - 3 (frame header)`. The receiver
reassembles per sender with `Reassembler`. LAN sends whole messages (length-prefixed) and
the online relay one message per WebSocket frame (see below); neither uses BLE framing.

## Online relay

Online rooms go through a Cloudflare Worker (`relay/`) with one Durable Object per room. The
relay only forwards bytes; the host phone stays authoritative and the messages above are
unchanged. Online room codes are 6 chars from the same alphabet as `RoomCode`
(`RoomCode.generateOnline`), shared as `https://krida.ardeman.com/r/<CODE>`; the QR shows the
same link, and `RoomCode.parseOnline` also takes `krida://join?room=<CODE>` or a typed code.

Connect with a WebSocket to `wss://krida-relay.ardeman.com/v1/rooms/<CODE>`:

- Host: `?role=host&key=<KEY>`. `KEY` is 16–64 chars `[A-Za-z0-9_-]`, random, made by the
  host phone and kept for the room's life. The first host to connect claims the code with its
  key; only the same key can connect as host again (rejoin). A new host socket with the right
  key replaces an old one.
- Guest: `?role=guest`. Allowed once a host has claimed the room, up to 7 guest sockets
  (Werewolf, Penyusup and Kata berantai rooms may hold 8 players; other games stay at their own seat caps).

Every WebSocket message is binary, one whole protocol message per frame:

```
byte 0     kind: 1 data, 2 connected, 3 disconnected, 4 kick (host → relay only)
byte 1     peer
byte 2..   payload (data only): the UTF-8 JSON message
```

On the host's socket `peer` is a guest id (1–255, given by the relay; the transport's peer
id is its decimal string). The relay tags each guest's data with the guest's id, sends
`connected`/`disconnected` as guests come and go, and on a host (re)connect sends
`connected` for every guest already there. The host sends data with `peer` = a guest id, or
`0` for every guest, and `kick` with a guest id to close that guest.

On a guest's socket `peer` is always `0`, the host. The guest gets `connected` when a host is
there (right after joining, or when the host comes back) and `disconnected` when the host
drops. Guests send data with `peer` = `0`.

A relay deploy (or other abnormal close) drops every socket at once. Room storage
(`hostKey`, listing) survives; clients reopen within the reconnect grace and guests send
`hello` with their `rejoinToken`. The host phone must not treat its own link drop as every
guest leaving: seats stay connected until a short resume reconcile, then only peers still
missing are marked gone. Guests in the lobby wait for the socket to return instead of
ending on a transient `disconnected`.

If the host stays away for the reconnect grace (60 s), the relay closes the guests with
`4010` and forgets the room. A host that closes its socket normally (`1000`, leaving the room
on purpose) ends the room at once the same way; a dropped connection gets the grace. Close codes:

| Code | Meaning |
|---|---|
| `4000` | Bad request (code, role, key, or a text frame) |
| `4001` | Room taken: a host with another key holds this code; pick a new code |
| `4004` | No such room (guest joined before any host) |
| `4008` | Kicked by the host |
| `4009` | Room full |
| `4010` | Host left (closed normally) or gone past the grace |
| `4011` | Replaced by a newer host socket |
| `4013` | Message over 64 KB |
| `4029` | Rate limited (bursts of 50, 20 messages/s sustained) |

Every request to the relay, WebSocket upgrades included, can also be refused over HTTP:
`429` `{"error":"slow_down"}` when one address sends too many (try again after `Retry-After`
seconds; the operation itself was fine), and `413` `{"error":"too_large"}` when the body is
over the route's size. The numbers are in [online.md](online.md), "Relay limits".

## Quick match (matchmaker)

Quick match pairs two or more players online without exchanging codes. The relay includes
a matchmaker Durable Object per game and player count.

Connect to `wss://krida-relay.ardeman.com/v1/match/<GAME>/<PLAYER_COUNT>` with a WebSocket:

- The first player to connect gets a 6-char room code and role `host` in a `matched` message.
  They then connect as host to the room endpoint.
- Each subsequent player for up to 20 seconds receives role `guest` in a `matched` message
  with the same 6-char code. They then connect as guest to the room.
- If no guest joins within 20 seconds, the host's connection expires from the queue.
  The host falls back to playing against the computer on their phone, and a game running
  against the computer never pulls in a human later (no rejoin from quick match into a
  computer-only game).

Players that cancel during the wait (close the WebSocket) are removed from the queue.

### Opt-in group search

Android and iOS clients add `?flow=group` to the same match URL. It uses a separate
`GroupMatchmaker` Durable Object namespace so legacy clients keep their existing flow.
Valid selections are `congklak/2`, `perang_kapal/2`, `ular_tangga/2`–`/4`, `ludo/2`–`/4`,
`gaple/2`–`/4` and `balok/2`–`/4`,
using the shared game IDs. All group events are JSON text WebSocket frames, independent of
game-session messages and binary room framing. Clients close the socket to cancel.

`any=1` (optional, 2026-12-27) beside `flow=group` searches without a player count: the relay
ignores the count in the URL beyond checking it, queues every such search of a game together at
its usual size (`USUAL_SEATS` in `relay/src/group-matchmaker.ts`: two-player games 2, Werewolf 8,
Penyusup 5, others 4), and with `public=1` also joins public rooms of any other size; `seats` in
`matched` is then that room's size. A group holding a search without `any=1` only joins rooms of
its own `target`. Clients still put the usual size in the URL, so an older relay works as before.

Relay events:

| type | Fields / meaning |
|---|---|
| `queue` | `humans` (including you), `target`, `bots` (empty seats), `remaining` (seconds), `offer` (20 s elapsed), `accepted` (your agreement), `agreed` (number who agreed), `revision` (composition/offer version) |
| `prepare_host` | `code`, `humans`, `bots`, `target`; this player opens the host room first |
| `preparing` | Same counts/code; other players wait for host readiness |
| `matched` | `role` (`host`, `guest`, or group-only `solo`), `code` for online roles; `humans`, `bots`, `target` for online roles, `target` for solo |
| `match_error` | Room preparation failed or a participant left during preparation; retry with a fresh search |

Optional group-flow fields: `queue` adds `acceptedHumans` (your humans-only vote) and
`agreedHumans` (number voting for that choice), both defaulting to false/zero. Preparation
and match events may include `seats`, the agreed total; absent means `target`. `target`
remains the original search selection. `humans` and `bots` always describe the actual room.

Vote timer (optional fields): once the offer opens for two or more humans, `queue` adds
`voteRemaining`, the seconds left in a 15 s vote; absent means no limit (a lone player).
Any join or leave clears the votes and restarts the timer. When every human has voted and
one choice has more votes, it starts at once. When the timer runs out, the choice with more
votes starts for everyone (undecided players go along); a tie or no votes at all sends the
group back to searching for another 20 s, and that `queue` carries `restart`: `"no_votes"`
or `"tie"`. Unanimous agreement still starts immediately. Clients that ignore these fields
still work: they see the group start or the offer close.

Client actions are `{ "type": "accept_bots", "revision": <queue revision> }`, `{ "type": "keep_searching" }`, and
`{ "type": "host_ready" }`. The first two only apply after the offer. Computer seats
require every human's explicit agreement. A new arrival or departure clears all prior
agreement and changes `revision`; stale agreement actions are ignored. Keep searching resets
the group's 20 s window and clears agreement while keeping its players together. A full human group proceeds immediately. A lone player who accepts
gets `matched` with `role: "solo"` and starts a local game with `target - 1` computers.

After the offer, `{ "type": "accept_humans", "revision": <queue revision> }` votes to
start with only the humans found (at least two). A unanimous choice starts at once;
otherwise the vote timer above decides. Changing a vote replaces that player's previous choice. Membership changes and continuing
the search clear both kinds of votes. Unanimous humans-only agreement produces zero bots
and `seats` equal to the human count. A lone player may instead send
`{ "type": "play_solo", "revision": <queue revision>, "seats": <total> }` to choose
2–4 total seats for ular tangga or two for congklak, including themselves. The relay checks
the revision, game limit and lone membership before returning `matched` with `role: "solo"`
and the chosen `seats`; the client starts locally with `seats - 1` computers. Earlier group
clients retain their existing computer-fill choice and cannot cast humans-only votes.
Both apps' solo buttons instead close the match socket and start the selected local game
directly, so this path also works before the updated relay is deployed. Leaving removes
the player from the queue as with cancellation; any concurrent arrival stays in the queue.

For online groups the selected host opens the room socket, then sends `host_ready` only
after that socket opens. The relay then sends `matched` with the same code to every player
and closes the match sockets normally. It fails the whole group if preparation takes over
15 s. The host waits for the expected humans before adding the agreed computers; Start
stays disabled until the agreed seats are filled. Quick-match lobbies do not offer manual
computer-seat changes. Computers still run only on the authoritative host.

Queue membership, deadlines and agreement live in socket attachments, and alarms implement
the deadlines, so a Durable Object waking from hibernation preserves the search. A completed
group never admits new queued players.

## Ranked rooms (optional)

A host may add `ranked=1` beside `public=1` on the room WebSocket query. The lobby
message gains optional `ranked` (boolean, default false). It is true only while every
seat is a person. Older peers ignore the field. Ranked quick-match tickets add
`ranked=1` to `?flow=group&public=1` and never fill a computer. Public discovery stores
ranked rooms apart from casual rooms, so each search only sees its own kind.

Signed-in clients POST `/v1/ranked/report` with `roomId`, `game`, `digest`, `mySeat`,
`humans` and `places`. `digest` is FNV-1a 32-bit hex of `game:place,place,…` (place 1
is best, one number per seat). The relay stores a rating only when every human seat
posts the same digest and a distinct `mySeat` within 20 seconds. GET `/v1/ranked`
returns a leaderboard plus `seasonKey` (`2026-Q4`) and `daysLeft`. A row may include
`title` (`title_top100`) when that player has the season title equipped. Neither endpoint
is part of the game-session byte protocol, and `protocol` stays at 1. Seasons are UTC
calendar quarters. The first ranked request after a quarter change grants `frame_season`
and `title_top100` to each account in the global top 100 of any game. Rating does not reset.

## Public online rooms (optional discovery extension)

A new host may add `game=<GAME>&seats=<TOTAL>&public=1` to its existing authenticated
room WebSocket query. Valid combinations are congklak/2, perang_kapal/2, ular_tangga/2–4,
ludo/2–4, gaple/2–4 and balok/2–4. Omitting
`public=1` keeps the room private; omitting all metadata retains legacy room behavior.
Metadata is fixed on the first authenticated host connection; another key cannot publish
or change the room. Public/private controls discovery, not access by code or QR.

Binary relay kind `5` is optional host → relay lobby status, with peer `0` and UTF-8 JSON
payload `{ "bots": <count>, "started": <boolean> }`. It is never forwarded to guests.
Guests cannot send status. Hosts resend their latest status after reconnecting; `started`
is monotonic for the room lifetime. The relay also recognizes outgoing host `lobby`/`state`
envelopes for seat count and start lifecycle; game-specific rules/state remain on the host.
Existing kinds retain their meanings and the game-session protocol remains v1.

New group-search clients add `&public=1` to `?flow=group`. Their tickets stay separate from
older clients' groups. Before preparing a new group room, the matchmaker checks public
lobbies for the same game and selected total seats (any size with `any=1`). It also checks while waiting, so new
public rooms can receive queued groups. A group is transferred together only when it fits.
When none fits, existing full-group preparation, offers and local fallback remain unchanged.

A public-room match sends `{ "type": "matched", "role": "guest", "code": <CODE>,
"reservation": <TOKEN>, "target": <TOTAL>, "seats": <TOTAL> }`. `reservation` is a new
optional field. That guest connects using `?role=guest&reservation=<TOKEN>`. Tokens hold
one seat each for 15 seconds, are consumed once, and are omitted on socket reconnect.
Reservations, live sockets and computer seats count toward lobby capacity; code joins
cannot take held seats. Cancelled in-flight transfers release reservations. After a
match is delivered, abandoned tokens expire automatically. If a host fills seats with
computers or starts before admission, the relay can reject a reservation with `4009`;
clients retain the existing failure/retry flow. Started games still admit ordinary rejoin
connections for the host to validate using their session rejoin token.

Room publication, reservation and release use internal DO fetches unreachable through the
public Worker router. Rooms without a connected host, closed/started rooms, and full
lobbies cannot provide new reservations. The authoritative room rechecks eligibility and
serializes reservations with manual admissions. Public hosts keep their settings and
manual Start; matching into an existing room does not elect another host.

## Players online and games played

`GET https://krida-relay.ardeman.com/v1/stats` returns, per game id, the people connected to
online rooms (`games`) and the games played on every phone so far (`played`), for the
counters on the home game cards:

```json
{ "games": { "congklak": 4, "ludo": 3 }, "played": { "congklak": 1250, "ludo": 980 } }
```

A game with nobody online, or never played, is left out. `played` is optional: an older
relay does not send it.

`POST /v1/played` with `{ "games": { "ludo": 2 } }` adds games played. The phone whose
`HostSession` starts or restarts a game (this phone, nearby or online) counts it, so a game
with several phones counts once. Counts wait on the phone until the relay answers 200, so
offline games are sent later. Each count must be a whole number from 1 to 50 and each id a
known game; anything else gets 400 and the phone drops that batch. One address may add 200
games an hour (429 after that; the phone keeps the counts). The body carries nothing else:
no account, device or seat. The browser game counts the games it hosts the same way, sent as JSON so the
browser asks the relay first. After 1.0.24, debug builds, emulators and simulators send nothing. The relay also adds each batch to a total per game for the day it
arrives (Jakarta time); only the owner's usage view reads those.

For the online counts, each room counts its open host and guest sockets (computer seats are
not counted) and reports to one internal stats Durable Object on every
join and leave, and again at most every 2 minutes while its sockets send messages. A room
that has not reported for 10 minutes no longer counts. The answer is cached for 30 seconds.
Clients must treat a missing game or a failed request as zero.

## Accounts

Optional sign-in, served by the relay over HTTPS (`relay/src/accounts.ts`). JSON bodies; an
error is `{"error":"<code>"}` with a 4xx/5xx status. Rooms and matchmaking do not use
accounts. Users and sessions live in Cloudflare D1: the provider's user id, a display name
(at most 24 characters), the chosen avatar, for Google accounts the picture URL, and the
creation time. For Partner codes we compare the provider email if supplied but do not store it on the game account.

| Request | Body / query | Reply |
|---|---|---|
| `POST /v1/auth/apple` | `{identityToken, authorizationCode?, name?}` from the native sheet | `{token, user}` |
| `GET /v1/auth/google/start` | `?challenge=` base64url SHA-256 of a 32-byte random verifier; on the site also `merch`, `login` or `settings` = `id\|en`, the page to come back to; a debug app adds `app=debug` | 302 to Google |
| `GET /v1/auth/google/callback` | Google's `code` and `state` | a page that opens `krida://auth?code=…` (or `?error=cancelled\|expired\|failed`); a debug start opens `krida-debug://auth` instead |
| `GET /v1/auth/apple/start` | `?challenge=` as for Google, a site target as below | 302 to Apple (`form_post`, no scope, `nonce` = `state`) |
| `POST /v1/auth/apple/callback` | Apple's form post: `state`, `id_token` (audience: the Services ID) | 302 to the site page it started from with `#code=…` (or `#error=apple_unavailable\|cancelled\|expired\|failed`) |
| `POST /v1/auth/exchange` | `{code, verifier}` | `{token, user}` |
| `GET /v1/me` | `Authorization: Bearer <token>`, optional `X-Krida-Device` | `{user}`, or 401 |
| `PATCH /v1/me` | Bearer, `{name?, avatar?}` | `{user}`; or `bad_name` / `bad_avatar` (400) |
| `POST /v1/auth/signout` | Bearer | 204; ends that session |
| `DELETE /v1/me` | Bearer | 204; deletes the account, its sessions, friend code and friendships |
| `GET /v1/friends` | Bearer | `{code, friends}`: the account's friend code and its friends |
| `POST /v1/friends` | Bearer, `{code}` | `{friend}`; or `code_not_found` (404), `own_code` (400), `already_friends` or `friends_full` (409), `too_many_tries` (429) |
| `DELETE /v1/friends/{id}` | Bearer | 204; ends the friendship for both players |
| `POST /v1/invites` | Bearer, `{friendId, code, key}` | `{id, ttlMs}`; or `not_friends` or `not_host` (403), `room_closed` or `already_invited` (409), `too_many_invites` (429) |
| `GET /v1/inbox` | Bearer, WebSocket upgrade | the account's invites inbox (below) |
| `POST /v1/push-token` | Bearer, `{token, env?, lang?, bundle?}` | 204; stores an iPhone's APNs device token with that session (below) |
| `GET /v1/progress` | Bearer | Progress snapshot (XP, stars, missions, achievements) |
| `POST /v1/progress/sync` | Bearer, Progress snapshot JSON | Merged snapshot: counters by max, stars within the relay's limits (below) |
| `POST /v1/progress/grant` | Bearer, `{key, xp?, stars?}` | Snapshot after applying the grant; the relay sets the amounts (below), a duplicate `key` is a no-op, an unknown one is `bad_request` |
| `GET /v1/cosmetics` | Bearer | Cosmetics snapshot (`owned[]`, `equipped`) |
| `POST /v1/cosmetics/sync` | Bearer, Cosmetics snapshot JSON | Star items paid for or dropped, granted items from the relay's records (below), equipped kept when owned |
| `POST /v1/cosmetics/buy` | Bearer, `{itemId}` | `{cosmetics, stars}` after a star spend; `insufficient_stars` (400) |

`user` is `{id, name, provider, avatar?, picture?}` with `provider` `"apple"` or `"google"`;
`name` may be empty (the apps then show "Player"). `avatar` is absent until the player picks
one: then it is an emoji `e{emoji}-{bg}` (emoji `0`–`177`, colour `0`–`13`), `a{emoji}-{bg}`
when it moves, a mix `{shape}-{bg}-{fg}` from an older app (shape `0`–`11`,
background ≠ symbol) or, when they chose the Google picture, that picture's URL. `picture` is only for
Google accounts (the current Google profile picture URL) so the edit screen can offer it;
clients load a picture only from `https://lh3.googleusercontent.com/`. `PATCH /v1/me` takes
`avatar` as the emoji or mix string or `"g"` (Google picture; refused for Apple, or when no picture
is stored). Players pick only the emoji. While an account has Plus (`active` or `grace`;
Remove ads does not count) every reply gives its avatar in the moving form, the default mix
included; the relay stores only the still form, whichever is sent. Leave `avatar` out
to keep it; `name` is trimmed and cut to 24 characters and may not be empty. `token` is 32
random bytes, base64url; the relay stores only its hash. The Apple identity token is checked
against Apple's keys (issuer, audience = the store bundle id or the debug bundle id, expiry).
The Google flow runs in the browser with the relay as the OAuth client; the app's code works
once, for two minutes, and only together with the verifier, so another app receiving the
`krida://auth` redirect cannot use it. A debug install starts Google with `app=debug` and
comes back on `krida-debug://auth`. With the Sign in with Apple key configured, deletion also
revokes the app's access at Apple.

Progress (phase 2, [mockups/stars.md](mockups/stars.md)): the relay keeps one JSON snapshot
per account (`totalXp`, `stars`, streak, daily missions, achievements, lifetime counters)
and a set of grant keys for idempotency. Guests keep progress on the device only. Deleting
the account deletes the ledger.

The relay counts the stars (`relay/src/stars.ts`); every credit and spend is a `star_log`
row. Per account and UTC day, grants and sync together add at most 275 stars. Achievements
come on top: 20 each, at most 200 a day and 320 in all. Plus, cup, tester and invite stars are
written by the relay and do not count.

- **grant** takes only these keys, and the sent amounts just tell a win from a loss and
  whether achievements landed with it: `finish:{game}:{uuid}` (25 XP and 5 stars for a win,
  else 10 XP), `double:{uuid}` (the card's stars, at most 65), `claim:{mission}:{day}` (10,
  three per day), `ad:{day}:{1-3}` (10), `streak:{day}` (2, or 15 on the seventh day).
  `{day}` is the player's own date, from 35 days back (a phone that was offline) to one day
  ahead of the UTC day. Late rewards count against the day they arrive.
- **sync** never lowers the balance. A higher `stars` raises it only by what is left of the
  day, plus 20 per achievement the relay did not know. `stars: 0` claims nothing.
- **First sign-in** may also bring 500 stars earned as a guest, once. The price of items
  bought as a guest comes out of the same 500.

Apps after 1.0.14 treat the relay's balance as final (shared `StarOutbox`, `StarSync` on each
platform). Signing in hands over the phone's stars and items once (`progress/sync`, then
`cosmetics/sync`). From then on every reward and purchase waits in an outbox on the phone
until the relay answers, is sent oldest first with the same key on each try, and syncs send
`stars: 0`. The phone shows the relay's balance plus the outbox. A 4xx other than 401, 403,
408 and 429 drops the operation; a refused purchase takes the item back. Older apps keep the
higher of the two numbers.

Local wins cannot be proven, so this bounds cheating and does not prevent it. `totalXp` and
the counters are still the phone's word. Privacy: XP, stars and achievement ids for signed-in
players.

Cosmetics (phase 3, [mockups/cosmetics.md](mockups/cosmetics.md)): owned item ids and the
equipped loadout live in a separate D1 row. `buy` deducts stars from the progress ledger
server-side. A star item in the phone's `owned` that the relay has not sold (a purchase made
offline, or as a guest) is paid from the balance, then from the day's remaining stars, and
dropped when both fall short. Granted items come from its own records on every read and sync:
Plus items from an `active` / `grace` subscription, the season frame and title from season
rewards, `frame_tester` from tester redemptions and `title_cup` from cup prizes. Any other
id is dropped, and an equipped item that is not owned returns to its default.
Guests keep cosmetics on the device only.
Deleting the account deletes cosmetics with it.

Krida Plus (phase 5, [mockups/plus.md](mockups/plus.md)): the relay stores verified
subscription status in D1 (`plus`). `GET /v1/plus` returns `{status, periodEnd?, store?}`
(`none` / `active` / `grace` / `expired` / `refunded`). `POST /v1/plus/verify` (Bearer)
accepts `{store:"play"|"apple", purchaseToken?, originalTransactionId?}`, checks Play
Publisher or the App Store Server API, upserts the row, grants `plus_stars:{period}` once
per paid month (100 ★). Play base plan `yearly` under `krida_plus_monthly` and Apple
`krida_plus_yearly` use the same annual schedule. Progress reads and sync catch up
monthly anniversaries within the verified term, up to twelve grants. Plus cosmetics
are `frame_plus`, `emotes_plus`, `dice_ocean` and `dice_orchid`. Optional progress field
`matchCounts` max-merges counters keyed by `game:online|local:win|other` per device.
Historic `lifetimeWins` remains separate from the rate denominator.
`POST /v1/plus/play-rtdn` and `POST /v1/plus/apple` take store notifications (no Bearer).
A local store receipt never means the Shop card says "You're on Plus".

Seven free days (`plus_trials`, `src/trial.ts`): `POST /v1/plus/trial` (Bearer, no body) starts them, once per sign-in
identity, and answers as `GET /v1/plus`; 409 `trial_used` or `already_plus` otherwise. `GET /v1/plus` adds the optional
`trialEnd` (ms) while they run, or `trialAvailable: true` before they are used, and neither for a subscriber. `status` stays the
store's, so an app that doesn't know the fields sees no Plus. While they run the relay grants the Plus looks,
the moving avatar and Plus cups, never `plus_stars`. Deleting the account keeps the identity's hash without the account id.

Cups / tournaments (phase 6, [mockups/tournaments.md](mockups/tournaments.md)): browse is
public. `GET /v1/cups` returns `{weekly, plus[]}` cup summaries. `GET /v1/cups/:id` returns
one cup. Each cup has `id`, `kind` (`weekly`|`plus`), `game`, `title`, `checkInAt`,
`checkInEnd` (Unix ms), `entryStars` (0), `prizes` (`[{place, label, stars?, item?, points?}]`), `status`
(`upcoming`|`check_in`|`live`|`ended`), `checkedInCount`, `minPlayers` (check-ins the cup
needs to run), `prizesAwarded`, and optional `calledOff: true` when fewer than `minPlayers`
checked in (no tables are drawn). With a Bearer session, each cup also includes
`me: {entered, checkedIn, cancelled, match?, refunded?}`; `refunded` is the stars given
back to a checked-in player when the cup was called off (the balance arrives through
progress sync).
Auth is optional for GET.

`POST /v1/cups/:id/enter` (Bearer) registers while `upcoming` or `check_in`. Weekly is free.
Plus needs active or grace. Check-in and cancel use the same endpoints as before.
Legacy active weekly entries get their original fee back on cancellation or before
round one is drawn, even for no-shows. A legacy cancellation includes `stars` and
`refunded` when a refund is paid. Plus check-in opens daily at 13:00 UTC (20.00 WIB); weekly stays
Saturday 14:00 UTC (21.00 WIB). The weekly cup is `live` from check-in close until its ISO
week ends (Monday 00:00 UTC); Plus cups are one per game per UTC day
(`plus-<game>-YYYY-MM-DD`), `live` from check-in close until the day ends.

When status is `live`/`ended`, GET lazily pairs round 1 (2 seats; werewolf 5; Plus capped
at 8) and advances further rounds when every non-bye match in the prior round is `done` or
`void`. Weekly stops after 4 Swiss rounds (or too few players); Plus is single-elim to a
champion. `me.match` is the latest **ready** table for that user (`host`/`guest`/`bye`).
`GET /v1/cups/:id/standings` returns Swiss `{format:"swiss", rows:[…]}` or Plus
`{format:"bracket", rounds:[{round, matches:[…]}]}` plus `prizesAwarded`.

`POST /v1/cups/matches/:id/report` (Bearer) is multi-client consensus like ranked: body
`{digest, mySeat, places, humans}` with the same FNV-1a `digest` as `/v1/ranked/report`.
All human seats must agree within 20 s; else `void` (neither advances). On `done`, place 1
becomes `winner_user_id`. When the field is finished, both kinds credit 50/25/10 ★ and
`title_cup` for 1st; only weekly credits 100/50/25 into `prize_points` (exposed as `prizePoints` on
`GET /v1/me`). The web Google start route accepts optional `merch=id|en` for a fixed Krida
merch redirect with a single-use code in the URL fragment. PKCE exchange is unchanged.
`play=id|en` does the same for the browser game (`/main/`, `/en/play/`), and the site
(`https://krida.ardeman.com`) may call these from the browser: `GET` and `PATCH /v1/me` (not `DELETE`), `GET /v1/plus`, `POST /v1/plus/trial`, `/v1/progress*`,
`/v1/cosmetics*`, `/v1/friends*`, `/v1/invites`, `/v1/ranked*`, `/v1/cups*`, `/v1/merch`, exchange and sign-out.
The Apple start route does the same for the website; Apple's user id is the app's when the
Services ID is grouped under the app's App ID, so it is the same account.
Bearer `GET /v1/merch` returns `{enabled,prices,balance,orders}` without shipping details.
With a tester session it shows the linked game account, adds `view: {name, provider}`, and
answers `not_linked` (409) when there is none; `POST` always needs the game session.
POST to the same route with `{action:"redeem",id,sku,size?,country:"ID",recipient,phone,address,postal,consent}`
or `{action:"cancel",id}` returns the same shape. IDs are client UUIDs. Duplicate IDs,
insufficient points or closed orders return 409. See [operations](merch.md).

Friends (step 10b): every account has one friend code, 8 chars from the `RoomCode` alphabet,
made on the first `GET /v1/friends` and never changed. `POST /v1/friends` accepts the code in
any case, with spaces or hyphens. Adding is instant and mutual: one stored pair puts each
player in the other's list, and either can remove it. `friend` and each entry of `friends` is
`{id, name, avatar?}` with the same resolved `avatar` as on `user`; the list is sorted by
name. An account has at most 100 friends, and may send 20 well-formed codes per ten minutes.
The share link is `https://krida.ardeman.com/f/CODE`; the web page behind it opens
`krida://friend?code=CODE`.

Invites (step 10c, `relay/src/inbox.ts`): the host of an online room invites a friend with
`POST /v1/invites`: `code` is the room, `key` the room's host key (so only the host can
invite). The room must be waiting with a seat open and a `game` in its listing, else
`room_closed`. An invite lasts 2 minutes (`ttlMs`); a friend has one live invite per room,
and an account may send 30 per ten minutes. The relay ends an invite early when its room
starts, fills or closes.

A browser cannot set `Authorization` on a WebSocket: it opens the inbox with the protocols
`krida, <token>` (`Sec-WebSocket-Protocol`), and the relay answers `krida` only.

The invited app keeps the inbox WebSocket open while it is signed in and in front (up to
1.0.21 only while it shows a menu), and shows an invite on a menu only. It carries JSON text frames. Relay → app:

| Message | Fields | Meaning |
|---|---|---|
| `invite` | `id`, `from` (`{id, name, avatar?}`), `code`, `game`, `seats`, `players`, `ttlMs` | a friend invites this account to room `code`; `players` of `seats` are taken; valid for `ttlMs` more milliseconds. Invites still open are sent again on every connect |
| `invite_end` | `id` | the invite is over (answered on another device, or its room started, filled or closed) |

App → relay: `{"type":"dismiss","id":…}` when the player answers (Not now or Join); the
invite is dropped and the account's other devices get `invite_end`. A join that answers an
invite sends its `id` as `invite` in `hello`, so the host can show that friend as joined
(`HostSession.joinedInvites`). After 1.0.21 the app also sends `{"type":"status","playing":true}`
when a game board opens (any mode, not a lobby) and `false` when it closes, and `true` again on a
new socket opened during a game. A socket that sent none counts as not playing. The relay keeps it with the socket only. Rooms themselves still know nothing about accounts.
Account deletion closes the inbox and drops its invites.

iPhone notifications (step 10c-2, `relay/src/push.ts`): an iPhone that allowed notifications
sends its APNs device token (hex) with `POST /v1/push-token`; `env` is `"sandbox"` for a
debug build (default production) and `lang` `"id"` or `"en"` (default), the language the
relay writes the notification in. `bundle` is the app's bundle id; the debug id
`com.ardeman.krida.debug` is kept so APNs uses that topic, and any other value uses the
store id. A token belongs to one session: sending it again moves or
updates it, sign-out and account deletion remove it, and an account keeps its 4 newest. Each
invite then also goes to those tokens through APNs as "NAME invites you to play GAME", with
`code` and `invite` (the invite id) beside `aps`, and is not delivered after the invite's
two minutes. A token APNs refuses is dropped. Without the APNs key the relay sends nothing.
Android gets no push.

## Tester ledger

The marketing site keeps tester accounts on the relay (`/uji/`, `/ajak/`, and the EN
paths). An account is an email and a password (PBKDF2), separate from a game sign-in.
`POST /v1/testers/reports` takes `name`, `contact`, `device` (`android`, `iphone`, or
`other`), `summary`, `detail`, and for a new account `password` plus
`password_confirm`. Up to four pictures may repeat the field `shot` (PNG, JPEG,
or WebP). Each picture, and all of them together, must be 1.5 MB or smaller.
The site shrinks pictures before sending. Staff read one with
`GET /v1/testers/shot?id=` and pick another with `n` from 0 to 3 (omitted `n`
is the first). Staff reports include `image_count`. More than four pictures
answers `shot_count`. The first report creates the account and the response
includes `token`.
Later calls send `Authorization: Bearer <token>`.

`POST /v1/testers/promo` with `{name, contact, password?, password_confirm?}` makes
one invite code per email (`KR-` plus six unambiguous characters). It adds no
points: `points_added` is always 0, and repeating the call returns the same code. Any other
account gets its code on its first `GET /v1/testers/me`.
`GET /v1/testers/me` includes `code` for a user, or a `promos` list for staff (newest 40:
`{code, name, contact, points, joined, purchases, renewals, pending, reversed, approved,
active, stars, stopped}` — the same invite counts as each partner's results card, plus approved
commission IDR and invite stars). `purchases` and `renewals` leave out orders that were reversed;
those stay in `reversed`. An
admin's answer also has what a user's has (`code`, `points`, `partner`, `payout`, `rewards`),
with their own reports in `ownReports`; reviewing their own report or unlinking their own
game account answers `own` (403). There
is no store-unlock token and no cash payout on this ledger.

`POST /v1/testers/login` with `{contact, password}` returns `{ok, token}`. The owner
signs in with `OWNER_EMAIL` and `OWNER_PASSWORD`. `GET /v1/testers/me` returns that
account's reports, or every report when the caller is staff. `POST /v1/testers/review`
with `{id, status}` (`verified` or `rejected`) is staff only: a pass adds 1 point and
inserts the display name into the public list. `GET /v1/testers` returns `{names, foundingNames}`.
The latter is a subset of approved public names. `GET /v1/testers/me` includes the
boolean `founding`. On the first tester request after rollout, the relay creates
`uji_founding` once from distinct existing reporter IDs without touching points.
A pending report qualifies privately. Only approval publishes a name.

`POST /v1/testers/password` changes the password of the signed-in account.
`POST /v1/testers/name` with `{name}` renames the signed-in account (40 characters at most)
and answers `{ok, name}`; a third rename in a day answers `rename_limit`. Every rename,
here or through a report or invite form, lands in the owner's audit list with the old name.
The public list keeps the name approved with each report, so renaming never edits it.

Public launch guards: a legacy account with no password answers `reset_needed` on the
report and invite forms (the reset mail, or a session from Google or Apple, sets its first password). New accounts are
capped per IP per hour, logins per IP and per email, reports per IP and per person, and one
person may have 10 reports waiting (`too_many_pending`). Pictures share a daily budget
(`shot_busy`). New invite codes and tester reports do not mail the owner one by one.
The daily cron mails a digest only when something is new since the last digest: invite
codes, reports, partner purchases, refunds, orders that reached the 30-day review,
withdrawals, merch orders, or store orders. A quiet day sends nothing. A withdrawal
request and a new merch order mail the owner at once, because those wait on a transfer
or a shipment.
`POST /v1/testers/review` takes the optional `name` the reviewer saw; a pass answers
`renamed` (409) when the tester changed it since. With `{id, status: "rejected", all: true}`
it rejects every waiting report from that report's sender and answers `{count}`.
`POST /v1/testers/credit/hide` with `{name}` (staff, step-up) takes one name off the
public list without touching points.
One sign-in for the site (`docs/decisions.md`). These three take the game session (from
`POST /v1/auth/exchange`) as Bearer:

- `POST /v1/testers/social` swaps it for a tester session: `{linked: true, token, owner, contact}`,
  or `{linked: false, name, provider, played}` (`played: false` for an empty game account).
- `POST /v1/testers/social/email` with `{contact, name?}` mails a 6-digit code (10 minutes, 5 tries)
  and answers the same whether or not the email has an account; `mail` (503) when not sent.
  A Google sign-in whose verified address is that contact skips the letter and answers as
  `social/verify`.
- `POST /v1/testers/social/verify` with `{name, code}` makes or finds the email's account,
  links it and answers as `social` plus `passwordCleared`; `code` (401) when wrong or expired,
  `already_linked` (409) when the email has another game account.

`POST /v1/testers/link` with `{game: <game session>}`, as the signed-in tester, links the two;
`already_linked` or `account_taken` (409), `game_session` (401). `{code}` with a code from
`POST /v1/uji-link/code` still works for app versions up to 1.0.14.
`GET /v1/testers/me` adds `linked` (`{name, provider}` or null), `proven` (site email
verified by a mailed code, a password reset, or a Google sign-in whose verified address
is the same) and `hasPassword`; without a password, `POST /v1/testers/password` needs no
`current`. Linking Apple, or Google with a different address, does not set `proven`.
Site Google sign-in asks for the email, compares it, and keeps only a hash for 15 minutes.
`POST /v1/testers/link` adds optional `proven` when that match verifies the signed-in account
and leaves its password and link in place. `POST /v1/testers/social/email` with a matching
Google address skips the letter and answers as `social/verify` (a session, plus
`passwordCleared`).
`POST /v1/testers/email/send` (signed-in) mails a 6-digit code to the site email;
`POST /v1/testers/email/verify` with `{code}` marks `proven` and keeps password, sessions
and the game link. A password reset answers
`unlinked: true` when it removed a link made before the email was proven.

For staff, `GET /v1/testers/me` adds `links`: the newest 100 tester links
(`{contact, name, game, provider, linkedAt, redeemed}`; `provider` is `"apple"` or
`"google"`, or empty when the game row is gone). `POST /v1/testers/unlink` with
`{contact, linkedAt}` (staff, step-up) removes that link so both accounts can link again;
`missing` (404) when the link has changed. Redeemed rewards and spent points stay, and a
once-only reward cannot be redeemed again.
For the owner (not admins), `GET /v1/testers/me` adds `merchOrders`: pending merch orders
with shipping details, account age in days, prize balance and the weekly cups that paid
merch points (`{cup, place, points, field, sharedIp}`). `POST /v1/testers/merch` with
`{id, status: "shipped" | "cancelled"}` (owner, step-up) closes one; a cancel refunds.
`X-Krida-Device` on `GET /v1/me` is optional: `platform;model;os;app`, printable ASCII, for example
`android;Google Pixel 9a;16;1.0.22` or `ios;iPhone18,3;27.2.1;1.0.22`. The relay keeps it on the
session (Apple identifiers as shop names, `relay/src/apple-models.ts`; Android model codes as shop
names when Google Play's device list gives exactly one, `relay/src/android-models.ts`; Android
emulator build names as "Android Emulator"; an Apple identifier ending in " Simulator" as "iPhone
Simulator" or "iPad Simulator"), so it goes with sign-out, expiry and account deletion. The owner's
list shows the same shop names for phones stored before that. A missing or malformed header changes nothing. Any signed-in
request from a session with no platform yet stores just that, read from the app's `User-Agent` (`okhttp/…` or
`Krida/… CFNetwork/…`). The browser game asks `GET /v1/me?from=play` instead: the relay then stores platform
`web`, the browser's name as the model and the system's name, both read from `User-Agent`, without versions.
The site's account pages share that session and don't add it.

### Players without an account

`POST /v1/install`, from signed-out apps (from versions after 1.0.25): `{id, games: {ludo: 3}}` with the same
`X-Krida-Device` header. `id` is a random lowercase UUID v4 the app makes for this; `games` holds the
finished matches so far per game, as totals, so sending twice changes nothing. Unknown games and
bad counts are left out; a bad id or phone is `bad_request` (400). The app sends it at launch, after
each finished match, and at most every 10 minutes on the menu. Once signed in it sends `{id, gone: true}`, which
deletes the row, and forgets the id; the same when a player in Europe, who is asked first, says no. Rows unused for 90 days are deleted. An
emulator, simulator or debug build (app version ending in `-debug`; on iOS after 1.0.24) gets the same
200, but no row is kept.

`POST /v1/testers/users` (owner only; other staff get `owner_required`, 403) lists players, with an
account or without one, 50 at a time. Body, all optional: `q` (part of a name or phone model),
`platform` (`android`, `ios`, `web`, `unknown`, or `test`: players seen only on emulators, simulators and debug builds, left
out of every other answer), `provider` (`google`, `apple`, `none` without an account, `account` for either sign-in), `activity` (`7`, `30` days,
or `idle` for none in 30 days), `plus: true`, `sort`
(`joined`, the default, `active`, both newest first, `name`, or `joined_asc`, `active_asc`,
`name_desc`), and `cursor`, which belongs to the same `sort`. It answers `{users: [{name, provider,
avatar, created, active, online, playing, platform, model, os, app, plus, plusTest, games, tag?}], next, total, more}`: times in ms, `active` the last signed-in request (to within 10 minutes), null
without a session, phone fields null when not known. `avatar` is what the app shows: an emoji, a mix, the Google
picture URL the player chose, or the account's default mix. `next` is the cursor of the next page or null;
`online`: the app is open now, that is, its invites inbox socket is open (up to 1.0.21 a
board or lobby closes it); `playing`: one of its sockets last sent `status` with `playing: true`.
Neither is stored in the database. `games` is finished matches per game id; 0 means played before matches were
counted. A player without an account has `provider: "none"`, an empty name, and `tag`, the first four characters of its id. `plusTest` marks a Plus bought in a store's test mode; `plus` and the
`plus` filter leave it out. `total` comes with the first page only and stops at 1000, with `more: true` beyond that. A bad
value is `bad_request` (400).

`GET /v1/testers/usage` (owner only; other staff get `owner_required`, 403) returns the
owner dashboard as totals, with no player data: `{today, days, accounts: {total, active7, active30,
created: [{day, count}]}, plus: {play, apple, test}, games: {online, played, days: [{day, games}],
since}, sales, partner, ads}`. Daily lists cover the last `days` (30) days in Jakarta time and leave out empty
days; `since` is the first day with a daily game count. Active accounts are those whose
session was used in the last 7 or 30 days. `accounts` leaves out accounts seen only on emulators,
simulators and debug builds, like the user list below. `plus.play` and `plus.apple` count paid
subscribers only; `plus.test` counts active Sandbox, TestFlight and Play license-tester
subscriptions, which still get Plus in the app. A part that cannot be read is null.
`sales` is `{removeAds: {play, apple}, refunded, missingMoney, money: [{currency, gross, tax,
proceeds, orders, taxed, proceeded}], products: [{product, currency, gross, orders}]}`. Amounts are thousandths of the currency unit.
`tax` or `proceeds` is null unless every counted order in that currency has that amount.
Refunded orders stay out of the money totals. `partner` is `{pending, approved, reversed,
commission, net, paid, held}` in whole rupiah. `ads` is AdMob's estimate: `{connected: false}` until
the relay has its secrets, else `{connected: true, today, currency, days: [{day, earnings: {android,
ios}, impressions, requests, matched}], fetched}`. Its days are Los Angeles days, the only ones AdMob
reports; earnings are thousandths of the currency unit and may have decimals. The relay asks AdMob at
most once an hour and keeps the last answer when AdMob fails; `fetched` (ms) is its age. `POST /v1/remove-ads` takes `{store, receipt}`
and needs no account: the relay checks the store, records the order, and ignores a test purchase.
Lists in `GET /v1/testers/me` are capped, with what still waits first: 80 reports for staff
(`pending` is the full count), 50 of a tester's own, and 100 `partnerOrders` and payouts.
`POST /v1/merch` answers `contact_taken` (409) when the phone or address already belongs to
another account.
`POST /v1/testers/password/forgot` with `{contact}` stores a 30-minute reset and
mails a link when the email binding is set. `POST /v1/testers/password/reset` with
`{token, next, confirm}` sets the new password. A missing account still answers
`{ok: true}` so the reply does not reveal who has signed up.

Per-IP (and per-email for forgot) rate limits live in D1 (`uji_rate_limits`), so
they survive Worker isolate restarts. Over the limit returns `{error:"slow_down"}`
with status 429.

Staff mutations (`POST /v1/testers/review`, `POST /v1/testers/role`,
`POST /v1/testers/unlink`) require an email
step-up: `POST /v1/testers/admin/stepup` with `{}` sends a 6-digit code (10 min), then
`{code}` returns `{ok, token}` (15 min). Clients send `x-uji-stepup: <token>` (CORS
allows that header). Missing step-up answers `{error:"step_up"}` with 403.
`POST /v1/testers/role` with `{contact, role: "admin"|"user"}` is for the owner only
(`owner_required`, 403); `missing` (404) without an account, `unproven` (409) when the email
was never proven (Settings code, sign-in code, or a password reset). `POST /v1/testers/people` with
`{search?, kind?: "admin"|"partner", offset?}` lists the site's accounts for the owner,
20 at a time and without a step-up: `{people: [{name, contact, admin, proven, created}],
more}`. Bearer
`ADMIN_TOKEN` skips the OTP. Actions are written to `uji_admin_audit`; staff
`GET /v1/testers/me` includes a short `audit` list.

These routes are not part of a game room and do not change play.

## Compatibility rule

Never change the meaning of an existing field. Add optional fields only. Bump
`protocol` when a breaking change is unavoidable; the host rejects mismatches with
`reject{reason:"version"}` so players get a clear "update the app" message.

## Invite Friends (Krida Partner)

Optional `partner` on Google start (query, bound to OAuth state) or Apple sign-in
(JSON) uses a website `KR-…` code. A new account takes it on insert; an existing
account takes it under the same rule as `POST /v1/partner/claim` below, else the code
is ignored and the sign-in still succeeds.
A provider email matching the inviter is rejected when available. No automatic install
attribution. The partner cannot see buyer identities or order IDs.

An existing account can still take a code before its first purchase.
`GET /v1/me` adds `partnerOpen` (bool): true while the account has no partner, no
partner order and no Plus row. `POST /v1/partner/claim` takes the game Bearer session
and `{partner}`; it answers `{ok:true}`, 400 `invalid_partner` (unknown code, or the
partner's own tester-linked account) or 409 `already_attributed` / `already_purchased`.
The apps hide the partner field once Remove ads is owned. A Remove ads receipt is also
posted to `/v1/remove-ads`, with or without an account, so the owner dashboard can count it.
Orders purchased before `joined` never count for commission.

`POST /v1/partner/remove-ads` takes the game Bearer session and `{store,receipt}`
(Play purchase token or Apple original transaction ID). The relay checks store data
for referred accounts. Plus verification supplies the initial order. No client price
or commission is accepted. The earliest eligible order after signup earns 20%.
Only an initial monthly Plus order qualifies its first three paid monthly renewals for
5% each. Match buyer, store and original order. The separate `partner_renewals` table
keeps the existing order ledger intact. Play order suffixes ..0 through ..2 identify
renewals. Use order creation time or first observation if order lookup fails. Apple
uses production RENEWAL transactions ranked by purchase time, including reversed
orders. Check for missing transactions against store history before approval.
Order IDs are unique per store. Voided Play purchases and signed Apple refunds/revokes
reverse matching commissions. A reversed first order remains first. On account deletion
the relay removes the game link and keeps a random ledger key for existing orders.

**Invite stars** (`relay/src/invite-stars.ts`). After each new `finish:` grant the relay
checks whether the player is an invited friend who is now active: code entered on an account at
most 7 days old, and finished games on 3 different days (Jakarta time, by arrival) within 30
days of the code. The friend then gets 30 stars, and the `progress/grant` answer already
includes them. The inviter gets 50 stars on the linked game account, for at most 5 friends a
calendar month; without a link they wait until a `GET /v1/testers/me` after linking. One
`invite_rewards` row per friend makes each pay once. `GET /v1/testers/me` adds `inviteStars`
(`{active, onWay, received, waiting, month, monthMax, stopped}`, or null) for code holders.
Staff stop or resume a code with `POST /v1/testers/invite-stars` `{code, stop}` (step-up and
audited; `missing` 404, `own` 403). Commission is not affected.

`GET /v1/testers/me` adds `partner` (joined, purchases, renewals, pending, reversed, approved IDR)
for code holders and `partnerOrders` only for the owner. `purchases` and `renewals` leave out
reversed orders. `POST /v1/testers/partner`
requires the owner session and fresh email step-up. Match the order to the production
store report and check for refunds and self-referrals. Submit
`{action:"approve",store,order,net}` with positive whole IDR after 30 days.
Queue rows include `renewal` (0 for initial, 1–3 for monthly renewals) and `rate`
(20 or 5). The server credits floor(net / 5) or floor(net / 20) once per order. Use `{action:"reverse",store,order}` for
a refund or invalid claim. Both actions are audited. Tester points never count toward withdrawals.

`GET /v1/testers/me` includes partner `payout` (enabled, minimum, balance, history)
or owner `payouts`. POST JSON to `/v1/testers/payout` with id and action.
Partner request includes a UUID, integer amount in IDR (minimum 50000), method
(bank or wallet), provider, number, holder, adult=true and website password.
One pending or processing request reserves funds per partner. Only pending requests
can be cancelled by the partner (cancel). Owner actions require fresh step-up.
After adult identity verification, start (verified=true) rechecks funds and returns
transfer details. Use details to reopen processing requests. Check bank records
before retrying. After external transfer, paid requires confirmed=true, reference
and optionally proof (image data URL up to 750 KB decoded). Reject unpaid requests
with reject, reason and confirmed=true. Final states erase the encrypted destination.
The owner and requesting partner can retrieve a receipt via proof. Refunds after
payment reduce future available funds. No endpoint initiates transfers.
