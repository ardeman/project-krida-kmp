# Server-hosted online rooms (experiment)

Status 2026-12-27: works locally for Congklak, not deployed. The released apps, `shared/` and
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

Not measured: CPU and cost on Cloudflare itself, and slower games (computers that search deeper,
Balok, Werewolf).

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
