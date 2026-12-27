# Server-hosted online rooms (experiment)

Status 2026-12-27: works for Congklak, locally and on a temporary Cloudflare Worker (deleted after
measuring); no app uses it. The released apps, `shared/` and
`relay/` are unchanged by it. Code: `experiments/server-host/`.

## Why

Online rooms run on the host's phone. When the host leaves, the room ends; when it drops, everyone
waits up to 60 s. Here the Durable Object is the host instead. Bluetooth and Wi‑Fi rooms would keep
a phone as host.

The owner chose this as the direction for online rooms on 2026-12-27; see
[decisions.md](decisions.md), "Online host".

## How it works

- `shared/src/commonMain` is compiled to JavaScript as it is, in a Gradle build of its own.
- `ServerRoom` wraps the apps' `HostSession` with nobody sitting at it. Every phone joins as a
  guest over the existing WebSocket format; the server is peer `0`. The guest side needs no
  protocol change.
- Each input that matters is stored with its time, and all chance comes from one stored seed.
  After a sleep or a crash the room is rebuilt by replaying the inputs.
- Alarms replace the host app's ticker: a dropped seat goes to a computer after 15 s, and
  computers move after a fixed 2 s. The room is forgotten 60 s after the last player is gone.

## Run it

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
./gradlew -p experiments/server-host compileProductionExecutableKotlinJs
node experiments/server-host/scripts/test.mjs    # starts and stops its own local server
node experiments/server-host/scripts/bench.mjs
```

The test plays with the apps' `GuestSession`: full games, an illegal move, a third player, the
first player leaving and coming back, and the server killed mid-game.

## Measured (Node 24 on the owner's Mac, 200 games)

| | |
|---|---|
| One message | 0.05 ms median, 0.16 ms p99 |
| Rebuilding a whole game | 2.4 ms median, 4.2 ms worst |
| First message after loading | 7 ms |
| Worker size | 970 KB, 158 KB gzipped (test guest included) |

Not measured: slower games (computers that search deeper, Balok, Werewolf).

## Measured on Cloudflare (2026-12-27)

40 rooms at human pace from one Mac, figures from Cloudflare's own analytics, average per room:

| | Normal (4–12 s a move, whole game, about 6 min) | Slow (15–30 s, cut at 12 min) | One player leaves |
|---|---|---|---|
| Billed duration | 0.100 GB-s | 0.106 GB-s | 0.086 GB-s |
| Rows written | 139 | 141 | 132 |
| Rows read | 517 | 1,109 | 311 |
| Messages from phones | 50 | 34 | 30 |

- Requests: about 7 a normal game (estimate: 3 connections, messages at 20 to 1, alarms).
- An answer took 53–58 ms (median), about 280 ms (p95), 0.97 s at worst. No socket dropped.
- **Storage writes are the cost, not compute.** Past the included monthly amounts, a million normal
  games cost about $139 in rows written, $1.25 in duration and $1 in requests. The 50 million
  included rows last for about 360,000 games a month.
- Each message wrote three rows: its log entry, the alarm that `schedule()` set or deleted every
  time, and the log entry's deletion at the end. Reduced since, see below.
- The phone-hosted relay for comparison: 12 rooms with over 400 outgoing messages in the six days
  before averaged 0.51 GB-s and 25 rows written, with link pings every second. So server hosting
  uses less duration and fewer requests but more storage writes, and as written costs more at scale.
- Scaling: 300 rooms (600 players) opened at once from one address with no drop; answers took 37 ms
  median, 311 ms p95, 2.3 s at worst, and creating a room 1.3 s median, 3.3 s at worst. After the
  last room was cleared, Cloudflare recorded no activity at all.

### Fewer writes (2026-12-28)

The alarm is touched only when its time changes, the room is cleared with one `deleteAll()`, and an
ordinary wake no longer logs who is present. Old and new code played 26 rooms each side by side on
local servers (12 whole games, 6 where a player leaves, 8 slow ones cut at 3 min), counting each write:

| Rows written per room | Before | After |
|---|---|---|
| Log entries | 42 | 38 |
| Deleting them | 42 | 1 (`deleteAll()`) |
| Alarm | 46 | 9 |
| Table, room data | 7 | 6 |
| Total | 138 | 54 |

Confirmed on Cloudflare the same day: 40 rooms at human pace again, average per room, slow games
cut at 6 min instead of 12:

| | Normal | One player leaves | Slow (6 min) |
|---|---|---|---|
| Rows written | 56 (was 139) | 54 (was 132) | 25 |
| Rows read | 377 (was 517) | 204 (was 311) | 189 |
| Billed duration | 0.084 GB-s (was 0.100) | 0.065 GB-s (was 0.086) | 0.051 GB-s |

- `deleteAll()` is not billed per log entry: that would have given about 90 rows.
- Past the included amounts, a million normal games cost about $56 in rows written (was $139), $1 in
  duration and $1 in requests (requests not measured again). The 50 million included rows last for
  about 900,000 games a month (was 360,000).
- Every normal game finished and no socket dropped; answers took 50 ms (median), 332 ms (p95), 1.8 s
  at worst.
- Most of what is left is one row per move, which is what lets a room survive a restart.

To repeat it: build (above), then from `experiments/server-host/`:

```sh
KEY=$(openssl rand -hex 16)
W=../../relay/node_modules/.bin/wrangler
$W deploy -c wrangler.measure.toml --var KEY:$KEY
HOST=<the printed workers.dev host> KEY=$KEY node scripts/measure.mjs > rooms.json   # BURST=300 for the burst
$W delete -c wrangler.measure.toml
```

A new address can take a minute to answer, and flips between ready and not at first: wait for about
20 good answers in a row. Query `durableObjectsPeriodicGroups` by object name (the
room code) before deleting; it lags up to half an hour, so compare its outgoing messages with
`received` in `rooms.json` first.

## Open before real use

- Apps: creating a room and quick match must use a server room, with every player as guest. The
  lobby needs new messages for Start, adding computers, rule options and play again; the
  experiment starts by itself with two players and has no rematch.
- Released apps host on their phone, so both kinds of room must work side by side.
- Replaying breaks when a deploy changes the rules mid-game. Real use needs a snapshot of
  `HostSession`, or a rules version kept with the room.
- Chance and rejoin tokens come from one 32-bit seed, which a player might work out. Real use
  needs a secure source, stored with each input.
- Missing next to the relay: rate limits, public listing, invites, stats, ranked.
- The computer's pace should follow each move's animation length.
- Timers of Werewolf, Penyusup, Kata Berantai and Urut Angka live in the apps' host code and
  would move to the server.

## Cleanup after the move

Only when every online game is server-hosted and no app version in use still hosts online on a
phone (check the versions seen by the relay, and raise the minimum version if needed). Remove:

- Apps: `OnlineHostTransport`, its reconnect handling in the host tables (`awaitingResume`,
  `onResumeReconcile`) and the online "host left" wait.
- `shared/`: `relayed` in `HostSession` and `GuestSession`, `RELAY_PING_MS`, `RELAY_STALE_MS`
  and their tests.
- Relay: the phone host role in rooms and quick match, with its close codes and tests.
- `experiments/server-host/`, once the real server code replaces it.
- Docs that describe phone-hosted online rooms.

Keep `HostSession`, `pingLinks` and the link dots: Bluetooth, Wi‑Fi and same-phone play use them,
and the server runs `HostSession` too.
