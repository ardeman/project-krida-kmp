# Penyusup UI mockup

Approved by the owner (2026-12-23). Open [the light and dark mockup](penyusup.svg). Landscape panels
are 874 × 402, portrait panels 402 × 874. The drawing is in Indonesian; English copy is below.

A social deduction word game. Everyone knows the secret word except one player, the impostor.
Working name **Penyusup** (EN **Impostor**), game id `penyusup`. The shared rules are
coded, and Android and iOS have the screens.

Krida has no free text or voice chat, so clues are **preset chips**, not typed words. This keeps
the store content answers as they are and lets computers play.

## Rules (v1)

- **Seats:** 3–8. One impostor at every count.
- **Match:** 3 rounds. Each round draws a new category, word and impostor at random; the same
  player can be the impostor twice.
- **Category board:** 12 words and 16 clues, seen by everyone. Only the others see which word is
  secret. The impostor sees the board with no word marked.
- **Clues:** in turn, each player picks one unused clue chip. 3–4 players give two clues each,
  5–8 players give one. The first player is random and the start moves one seat every round.
- A clue does not have to be true. The app never says that a clue is false before the result.
- **Vote:** after the last clue, discussion and voting share one timer. Everyone picks one other
  player; votes stay hidden until all are in. A tie gets one more vote between the tied players.
  A second tie lets the impostor escape.
- **Guess:** a caught impostor picks one of the 12 words as a last chance.
- **Score:**

| Event | Points |
|---|---|
| Impostor caught | +1 to each player who voted for the impostor in the deciding vote |
| Impostor escapes | +2 to the impostor |
| Caught, but guesses the word | +1 to the impostor; the voters keep theirs |

- **Win:** most points after 3 rounds. Equal points share the place.

### Timers

| Phase | Duration | At 0 |
|---|---|---|
| Look at your word | 15 s | continue |
| Pick a clue | 20 s | a random clue that is left |
| Discuss and vote | 45 s | abstain |
| Second vote | 15 s | abstain |
| Guess the word | 15 s | no guess |

## Modes

- **This phone, pass the phone:** 3–8 people, one phone, no computers. Hold to peek at the word,
  release to hide it, pass on. Clues and discussion are **spoken**, so there are no clue chips;
  the board shows the 12 words and whose turn it is. Voting: the group agrees and taps one player.
  If caught, each other player gets +1.
- **This phone, against computers:** you and 2–7 computers, with clue chips. Practice.
- **This phone, mixed:** people and computers, see [satu-hp.md](satu-hp.md).
- **Nearby:** Wi‑Fi for 3–8, Bluetooth for 3–4 only. Clue chips.
- **Online:** private and public rooms and quick match, 3–8. Clue chips, quick-talk chips and
  emotes.

Quick talk while voting: *I suspect …*, *I trust …*, *Your clue is odd*, *Too vague*, *I know the
word!* Same behaviour and 3 s gap as the Werewolf claim chips, with its own catalog.

## Computers

- **Knows the word:** picks a true clue; harder levels prefer one that fits several words.
- **Impostor:** weighs the 12 words by the clues so far and picks a clue that fits the likely ones.
- **Vote:** suspects false clues first, then very broad ones. Easy adds more chance.
- A computer reads only its own seat's view, never the hidden word.

## Word packs

Packs ship inside the app as shared bilingual data: words, clues and which clue fits which word.
No download and no user-written words. Start with 8: street food, animals, places, jobs, home
things, transport, school, sports. Every pack must pass these tests:

- 12 words, 16 clues, and no two words with the same set of clues.
- Every word fits **at least 8** clues. At most 7 clues are used before the last player, so a
  player who knows the word always has a true one left.
- Every clue fits 3–10 words, so one clue never gives the word away alone.

### Sample pack: Jajanan (street food)

Words: 1 Bakso, 2 Siomay, 3 Martabak manis, 4 Martabak telur, 5 Cilok, 6 Es cendol,
7 Pisang goreng, 8 Seblak, 9 Sate, 10 Klepon, 11 Kerak telor, 12 Batagor.

| Clue | Fits |
|---|---|
| Gurih | 1, 2, 4, 5, 8, 9, 11, 12 |
| Manis | 3, 6, 7, 10 |
| Disajikan panas | 1, 2, 3, 4, 5, 7, 8, 9, 11, 12 |
| Kenyal | 1, 2, 5, 6, 8, 10 |
| Ada daging/ikan | 1, 2, 4, 9, 12 |
| Bikin kenyang | 1, 3, 4, 7, 8, 9, 11 |
| Bisa pedas | 1, 2, 4, 5, 8, 9, 12 |
| Dari tepung | 1, 2, 3, 4, 5, 6, 7, 8, 10, 12 |
| Ada kelapa/santan | 6, 10, 11 |
| Sekali suap | 1, 2, 5, 9, 10, 12 |
| Dijual di gerobak | 1, 2, 3, 4, 5, 6, 7, 8, 9, 12 |
| Buat camilan | 2, 3, 5, 6, 7, 10, 12 |
| Tanpa daging | 3, 5, 6, 7, 10, 11 |
| Di pasar malam | 3, 4, 6, 7, 9, 10, 11 |
| Khas satu daerah | 2, 5, 8, 9, 11, 12 |
| Pakai telur | 3, 4, 8, 11 |

A script checked this pack against the three rules; it passes.

### Balance check

20,000 simulated rounds per seat count, simple computers, this pack, no talking and no second
vote. A tie counted as an escape.

| Seats | Impostor caught | Caught impostor guesses the word |
|---:|---:|---:|
| 3 | 67% | 57% |
| 4 | 59% | 79% |
| 5 | 39% | 55% |
| 6 | 34% | 68% |
| 7 | 31% | 78% |
| 8 | 30% | 85% |

The guess is easy once all clues are out, so it must not take the win away from the others. That is
why it gives the impostor only +1. Rooms of 5–8 are harder for the group; people who talk should do
better, but that needs a real playtest.

## Screens

- **Home:** add **Penyusup** after Werewolf. Card face: five voxel villagers on purple `#3B2752`,
  one masked. **This phone** has seat tiles (person, computer, empty).
- **Look:** the secret word in green, or the impostor card in the accent colour. The two cards in
  the drawing are examples side by side; a player sees only their own.
- **Clue:** a strip of seats with their clues on top (all 8 fit in one row), then the 12 words
  and the 16 chips, each chip 44 high. A used chip is dashed and carries
  the player's colour. Tap a chip, then confirm.
- **Vote:** one card per other player with their clue(s).
- **Result:** who it was, the word, the guess and the score. Then Next round, or the usual final
  result card.
- Portrait stacks the same parts. The main button is visible without scrolling in both.
- Colour is never the only sign: "Kata: Bakso" is also written above the board.

Illustration and motion: [penyusup-animation.md](penyusup-animation.md).

## Copy

| English | Indonesian |
|---|---|
| Impostor | Penyusup |
| One player doesn't know the word. Find them. | Satu orang tidak tahu katanya. Temukan dia. |
| Pass the phone | Oper HP |
| Against computers | Lawan komputer |
| Give the phone to {name} | Berikan HP ke {name} |
| Don't peek, everyone else. | Yang lain jangan mengintip. |
| Hold to peek | Tahan untuk mengintip |
| Secret word | Kata rahasia |
| Give a true clue, but not too obvious. | Beri petunjuk yang benar, tapi jangan terlalu jelas. |
| You are the impostor | Kamu penyusup |
| You don't know the word. Pretend you do. | Kamu tidak tahu katanya. Berpura-puralah tahu. |
| Your turn · pick a clue | Giliranmu · pilih satu petunjuk |
| Who is the impostor? | Siapa penyusupnya? |
| It's a tie. Vote again. | Seri. Pilih lagi. |
| Impostor caught! | Penyusup tertangkap! |
| The impostor got away! | Penyusup lolos! |
| Guess the word | Tebak katanya |
| Next round | Babak berikutnya |

## Implementation notes

- Shared `GameRules` with `PrivateStateRules`: a remote impostor's view must leave the word out, and
  other seats' views must leave out who the impostor is until the result.
- `actingSeats` returns everyone who has not voted during the vote, as in Werewolf.
- New game id and optional fields only; no `protocol` bump expected. The relay allows the id for
  3–8 seats (2026-12-23).
- Order: shared rules, packs, bot and tests; Android; iOS; relay; then a playtest.

## Owner decisions (approved 2026-12-23)

1. Clue chips online, spoken clues when passing one phone.
2. Bluetooth for 3–4 seats, Wi‑Fi above that.
3. The name Penyusup / Impostor.
