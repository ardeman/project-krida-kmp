# Ranked play and leaderboards mockup

Draft for phase 4 of [progression.md](../progression.md) (2026-12-12). Open
[the light and dark mockup](ranked.svg). Landscape panels are 874 × 402. English is shown
for review; Indonesian copy is below. **Not approved yet** — no ranked code until this
mockup is signed off.

Competitive rating for **online, all-human** rooms only. No wagering, no stars bought with
money, no bots in ranked. Account required. Casual online / nearby / this-phone stay as
today.

## Where it shows

### Create room (online)

Right card under Private / Public: a **Ranked** switch (off by default).

- Private + Ranked: invite-only, still rates.
- Public + Ranked: discoverable ranked lobbies (same public discovery, ranked flag on the
  room).
- Guest without an account: Ranked is muted with "Sign in to play ranked".
- Starting with any computer seat (or filling empty seats with bots) turns Ranked off and
  shows a short tip: "Ranked needs people only".

### Join → Find a match

Before search: the same Ranked switch. Ranked queues never offer "fill with bots"; the
match offer is humans only. Solo timeout still falls back to a **casual** computer game
(no rating).

### Lobby

A **Ranked** chip next to Public / Private (same style as the public chip). Guests see it
on the join card. If the host turns Ranked off mid-lobby, the chip goes and no one is
rated for that start.

### Result card

Under the existing rewards row (XP / stars), signed-in players in a ranked finish see:

`Silver · 1240  +18` (tier · rating · delta)

- Loss: red-tinted delta (`−14`); draw / equal finish: `±0` or small shared delta (exact
  formula at implementation).
- Guests / casual / bot rooms: no rating row.
- Disputed or incomplete consensus (below): no delta; muted "Rating pending…" then
  "Not counted" if the window expires.

### Leaderboards (from Progress)

On the Progress screen, a third entry under the level header: **Ranks** / **Peringkat**
(opens Leaderboards). Or a tab next to Today / Achievements when tall.

Leaderboards screen (`NearbyFrame`: back + "Ranks"):

| Control | Options |
|---|---|
| Game chip row | Congklak · Ludo · Ular · Gaple · Kapal · Balok · Werewolf |
| Scope | Global · Friends |
| Period | This week · Season |

List: rank, avatar+frame, name, rating (and tier badge). Sticky bottom row: **You** with
your place even when off-screen. Empty friends list: "Add friends to compare". Season
footer: "Season ends in 12d · Gold frame for top 100" (cosmetic reward only).

## Rules

- Counts only when every occupied seat is a signed-in human on **online** transport, and
  the room was Ranked at start. Nearby, LAN, this phone, quick-match bot fills, and
  unsigned guests never change rating.
- One rating number **per game** (not a single cross-game MMR in v1).
- Weekly board resets Monday 00:00 UTC (ISO week on the relay). A season is a UTC
  calendar quarter. Rating does not reset. When the quarter closes, the global top 100
  of each game receive `frame_season` and `title_top100` (earned, not sold).
- Leaving mid-game: treated as a loss for the leaver once consensus locks; host leave still
  ends the room ("Host left") with no rating for anyone (same as today for play).

## Result integrity (proposed)

**Multi-client consensus** — keeps the relay free of game rules ([online.md](../online.md)).

```
Host broadcasts finished state
  → each signed-in human seat POSTs /v1/ranked/report
     { roomId, game, seats[], digest, outcome }
  → relay accepts rating only if every human seat's digest matches
     within ~20 s
  → else no rating change (stars / XP grants stay as today)
```

- `digest` is a short hash of the final authoritative `state` fields that decide the
  winner (game-specific; exact fields at implementation).
- Host cannot unilaterally invent a win: guests must agree.
- Colluding clients can still lie together; good enough until tournaments need more
  (phase 6 may revisit). Relay **replay** of shared rules in JS is rejected for this
  phase so the Worker stays rules-blind.

After approval, record this choice in [decisions.md](../decisions.md).

## Numbers (placeholders for the mockup)

| Bit | Placeholder |
|---|---|
| Start rating | 1000 |
| Tier bands | Bronze · Silver · Gold · Master (cutoffs TBD) |
| Typical win / loss | about +20 / −16 (K-factor TBD) |
| Season reward (top 100) | `frame_season` and `title_top100` (earned, not sold) |

Exact ELO / placement formula is not part of this mockup.

## Copy

| English | Indonesian |
|---|---|
| Ranked | Peringkat |
| Ranks | Peringkat |
| Sign in to play ranked | Masuk untuk main peringkat |
| Ranked needs people only | Peringkat hanya untuk pemain |
| Global | Global |
| Friends | Teman |
| This week | Minggu ini |
| Season | Musim |
| Rating pending… | Peringkat menunggu… |
| Not counted | Tidak dihitung |
| Add friends to compare | Tambah teman untuk membandingkan |
| Season ends in 12d · Gold frame for top 100 | Musim berakhir 12 hr · Bingkai emas untuk 100 besar |

## After approval

1. Record consensus integrity in `decisions.md`.
2. Shared rating helpers + digest builders per game; tests.
3. Relay: ranked room flag, `/v1/ranked/report`, leaderboard reads, D1 tables.
4. Android + iOS: Create/Join toggles, lobby chip, result row, Leaderboards screen.
5. Protocol: optional `ranked` on room metadata (no `protocol` bump if additive).
6. Privacy / store lines if leaderboards expose display names more widely.
7. Device check: two signed-in phones, ranked private room, agree on result, see ±rating
   and leaderboard row.
