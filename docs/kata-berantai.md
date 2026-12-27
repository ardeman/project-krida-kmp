# Kata Berantai / Word Chain

Game id `kata_berantai`, 2–8 players. Rules: `shared/.../games/KataGame.kt`. Words:
`KataWords.kt` beside it.

## Rules

- Each word starts with the last letter of the one before and belongs to the round's category.
- 15 seconds per turn. Running out of time, or giving up, costs one life. A refused word costs
  nothing: the player may try again while the clock runs.
- Three lives each, two at a table of five or more. Out of lives is out of the match; the last
  one left wins.
- A round ends with a missed turn. The next opens with a new category and a new first word after a
  5 second pause; the player after the one who missed starts. All eight categories come up once before
  any repeats, never the same one twice in a row.
- If no listed word is left to answer with, nobody loses a life and a new round starts. The
  first word of a round always has at least three answers while the lists allow it.
- No word is used twice in a match, first words included.
- If every list runs dry (only in theory), the players with the most lives share the win.

## How a word is checked

A word counts when it is on the list for this category that ships inside the app, so it works
with no network and every player is judged the same. The host's phone checks. Upper and lower
case, spaces and hyphens don't matter: "Nasi Goreng" and "nasigoreng" are one word.

The room's language is Indonesian, English or both. It is the "Bahasa kata / Word
language" choice, apart from the app's language, and starts as the app's language; quick match
always takes both. The lobby and the game screen always show it, so guests know which words count.

A refused player is told why: wrong first letter, already used, on the list of another category, or
not on the list. After a missed turn the game shows one answer that would have counted.

## Limits

- The lists are finite (about 115–240 words per category and language), so a real word can be
  refused. That is why a refusal costs no life.
- No synonym or spelling help: other spellings and regional names count only when listed.
- The host's list decides. Phones on different app versions can hold different lists.
- Computers know the same list, but forget: the fewer answers left, the likelier they give up.
- Apps released before this game cannot join its rooms.

## Changing the words

Add a word to its category in `KataWords.kt` and run `KataTest`. The tests check that a list has no
duplicates and that few words lead nowhere.
