# Urut Angka UI mockup

Approved by the owner (2026-12-27). Coded in shared and Android; iOS and the relay are open. Open
[the light and dark mockup](urut-angka.svg). Landscape panels are 874 × 402, portrait panels
402 × 874. The drawing is in Indonesian; English copy is below.

A memory game from a street game the owner found in a video. Numbered cards lie face down. Open
them in order, 1 to the last. One wrong card and they all close. Working name **Urut Angka**
(EN **Number Hunt**), game id `urut_angka`.

## Rules (v1)

- **Seats:** 2–6. On this phone each seat is a person or a computer.
- **Cards:** 12 as standard (1–12), or 9 (quick) or 16 (hard). Shuffled once, then no card moves
  until the game ends. 9 cards is for 2–4 players only. Quick match always plays 12.
- **Who goes first:** the usual dice-off sets the order.
- **Turn:** open cards one at a time, looking for 1, then 2, and so on. A right card stays open and
  the same player goes on.
- **Wrong card:** everyone sees it for 1.5 s, then all cards close and the turn passes. The next
  player starts again from 1.
- **Win:** the first player to open every card in order in one turn. The game ends at once.
- **Other places:** by the furthest number reached in one turn. Equal numbers share the place.
- **Timer:** 10 s for each card, restarted by every right card. At 0 the turn counts as a miss
  and no card is shown. After that the usual auto-play takes the seat, as the easy computer, until
  the player acts.
- **No stalling:** late in the game it can pay to open a known wrong card, so the next player
  learns nothing. If every player in a row misses without showing a new card, the game shows one
  card nobody has seen for 1.5 s, then closes it.

No money, bets or stakes anywhere, unlike the video.

### Balance check

6,000 simulated games per row. Players remember each seen card with the given chance, guess
otherwise, and never stall; the no-stalling rule was not simulated.

| Cards | Players | Memory | Turns (median) | Cards opened (median) | Wins by seat, % |
|---:|---:|---:|---:|---:|---|
| 9 | 4 | 93% | 8 | 20 | 23, 19, 27, 31 |
| 9 | 6 | 93% | 8 | 20 | 27, 29, 18, 6, 7, 13 |
| 12 | 2 | 93% | 11 | 31 | 49, 51 |
| 12 | 4 | 93% | 11 | 31 | 21, 28, 28, 23 |
| 12 | 6 | 93% | 11 | 31 | 10, 9, 15, 23, 25, 18 |
| 12 | 6 | 85% | 12 | 37 | 15, 13, 14, 18, 20, 19 |
| 16 | 4 | 93% | 15 | 48 | 23, 26, 27, 25 |
| 16 | 6 | 93% | 15 | 48 | 15, 20, 22, 19, 13, 11 |

Each miss shows about one new card, so the winning turn tends to land on the same few seats. With
9 cards and 6 players that is too uneven, hence the 2–4 limit. 12 cards with 6 players stays
somewhat uneven when everyone remembers well; the dice-off makes who gets the good seat random.

## Modes

- **This phone:** people pass the phone or lay it on the table, computers fill other seats.
  Nothing is secret between players, so there is no hand-over screen.
- **Nearby:** Bluetooth for 2–4 seats, Wi‑Fi for 5–6.
- **Online:** private and public rooms and quick match.

The host picks the card count; guests see it in the lobby.

## Computers

A computer uses only cards that were shown on the table, never the hidden numbers. It forgets on
purpose: easy often, hard rarely. Exact chances are set by playtest.

## Screens

- **Home:** card face with 1, 2, 3 open and one closed. Setup: Play on, Players, Cards, Start. The
  9 chip is dimmed with 5–6 players.
- **Game:** the target strip always says which number to find, with the countdown ring. Seat cards
  show each player's furthest number and outline the live seat. The board is wood with black cards.
- **Right card:** flips over with a gold edge and a rising note, one step higher per number.
- **Wrong card:** red edge **and** a cross, "Not 5!", then all cards flip closed together.
- **Result:** the usual result card, with every number shown behind it.
- 6 and 9 have no underline (owner, 2026-12-27): the cards always stand upright on screen.
- **The grid never changes during a game.** 12 cards are 4 × 3 in landscape and 3 × 4 in portrait,
  chosen when the game starts. Turning the phone later keeps that grid and only resizes it;
  otherwise every remembered place would be wrong. 9 is 3 × 3 and 16 is 4 × 4 both ways.
- Nearby and online add the usual 4-dot link cue on each seat card.

## Copy

| English | Indonesian |
|---|---|
| Number Hunt | Urut Angka |
| Open 1 to {n}. No mistakes. | Buka 1 sampai {n}. Jangan salah. |
| One wrong card and they all close. | Salah buka, semua kartu tertutup lagi. |
| Cards | Jumlah kartu |
| 9 · quick / 16 · hard | 9 · cepat / 16 · susah |
| Your turn · find {n} | Giliranmu · cari {n} |
| {name} is looking for {n} | {name} mencari {n} |
| Tap a card. | Ketuk satu kartu. |
| Not {n}! | Bukan {n}! |
| Cards close. {name}'s turn. | Kartu ditutup lagi. Giliran {name}. |
| Time's up! | Waktu habis! |
| A hint for everyone | Bocoran untuk semua |
| Furthest {n} | Terjauh {n} |
| {name} wins! | {name} menang! |
| 1 to {n} without a mistake | 1 sampai {n} tanpa salah |

## Implementation notes

- Shared `GameRules` with `PrivateStateRules`: `viewFor` leaves out the number of every closed card
  for all guests, including cards shown earlier. The host's phone holds the real order, as in
  the other games.
- The state keeps which cards have been shown, for the no-stalling rule and the computers.
- New game id and optional fields only; no `protocol` bump expected. The relay must allow the id for
  2–6 seats before online play.
- Cards and board are voxel meshes made in code; no new assets or dependency expected.
- Order: shared rules, computer and tests; Android; iOS; relay and web; then a playtest.

## Approved with the mockup

1. The name Urut Angka / Number Hunt.
2. 10 s per card, and 1.5 s to look at a wrong card.
3. The two rules the video does not have: no stalling, and 9 cards only for 2–4 players.
