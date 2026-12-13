# Tournaments (Cups) mockup

Approved by the owner 2026-12-13: phase 6 of [progression.md](../progression.md). Open
[the light and dark mockup](tournaments.svg). Landscape panels are 874 × 402. English is
shown for review; Indonesian copy is below. Hub/detail, entry/check-in/cancel, round-1
pairing, and standings/bracket reads are in; match results and later rounds come next.

Free **weekly cup** for every signed-in player (stars + cosmetics) and **Plus tournaments**
per game (prize points for website merch). No wagering, no bots, fixed prizes shown before
entry. Rules: [decisions.md](../decisions.md) ("Tournaments"), [progression.md](../progression.md).

## Where it shows

### Progress → Cups

On Progress, a fourth entry under the level header next to Today / Achievements / Ranks:
**Cups** / **Piala**. Opens the Cups hub (`NearbyFrame`: back + "Cups").

### Shop → Plus card

While subscribed (or on the offer card), a muted line **Cups** opens the Cups hub. Without
Plus, Plus-event Enter still routes to the Plus card.

### In a cup match

Same online table UI as today. No extra HUD chrome. After the match ends, a short result
line on the way back to standings: "Match win · standings updated" (or loss / host left).
Not a separate SVG panel.

### Portrait

Hub cards stack; cup detail scrolls with Enter / Check in pinned at the bottom (same rule
as other mockups). No separate portrait SVG.

## Screens

### 1. Cups hub

Two cards side by side (stack when tall):

| Card | Content |
|---|---|
| **Weekly cup** | Featured game this UTC week · "Check-in in 2h" · prizes one-liner · **Enter · 10 ★** |
| **Plus · Congklak** | "Open now" · prize points one-liner · **Enter** (Plus) |

More Plus events (other games) sit below or as a horizontal chip row when several are open.
Empty / ended: "No Plus cups open" / "Weekly cup ended · next Monday".

Guest: both primary buttons become **Sign in**.

### 2. Cup detail

Opened from a hub card. Title = cup name (e.g. "Weekly · Ludo" or "Plus · Congklak").

| Block | Content |
|---|---|
| Schedule | Check-in window (e.g. Sat 14:00–14:20 UTC) · then rounds |
| Prizes | Fixed table (place → reward), visible before Enter |
| Actions | **Enter · 10 ★** (weekly) or **Enter** (Plus) · **Rules** |
| Fine print | "Apple and Google are not sponsors." · no staking |

Already entered, before check-in: button becomes **Check in** when the window opens, else
"You're in · check-in Sat 14:00 UTC".

Without Plus on a Plus cup: Enter muted → tap opens Plus card. Not enough stars on weekly:
Enter muted "Need 10 ★".

### 3. Check-in

After Enter (or at window time): countdown ring, "128 checked in", **Cancel** (forfeits
entry fee for weekly — stars not refunded in v1 placeholder; call out in Rules).

When check-in closes: "Finding table…" then the phone joins / hosts a private online room
for the pairing (humans only). Same reconnect grace as normal online play.

### 4. Standings / bracket

- **Weekly:** Swiss standings list — rank, name, W–L, score. Sticky **You** row.
- **Plus (≤16, mockup shows 8):** bracket; live match highlighted; tap a finished match for
  the short result.

Back returns to Cups hub. A finished cup keeps a read-only standings view until the next
week / event.

## Rules (product)

- Account required. Guests see the hub but cannot enter.
- **Weekly:** one featured game per UTC week; entry **10 ★** (placeholder); open to every
  signed-in player. Prizes: stars + cosmetics only.
- **Plus:** per game; Active or Grace Plus; **no star fee**. Winners get **prize points**
  (redeem on the website for Krida merch only — phase 7). Legal check before Plus prizes
  go live.
- Computers never fill a tournament seat. Nearby / this-phone / bot fills never count.
- Timed check-in, then Swiss pairings into private online rooms (host from the queue).
  Weekly UI = Swiss table; Plus UI = bracket for small fields.
- Host leave / failed consensus: that match does not advance either side until Rules say
  otherwise (placeholder: both get a bye or replay — decide at implementation; mockup
  shows "Match void · see Rules").
- Result integrity reuses phase 4 multi-client consensus where a cup match must confirm
  the winner; phase 6 may tighten later if needed.
- Official rules (EN/ID) in app sheet + web page before store contests go live. Age-rating
  / IARC updates when shipping.

## Numbers (placeholders)

| Bit | Placeholder |
|---|---|
| Weekly entry | 10 ★ |
| Weekly 1st / 2nd / 3rd | 50 ★ + `title_cup` / 25 ★ / 10 ★ |
| Plus 1st / 2nd / 3rd | 100 / 50 / 25 prize points |
| Check-in length | 20 minutes |
| Weekly Swiss rounds | 4 (field size TBD) |
| Plus bracket | 8 or 16 players |

Exact pairing algorithm and prize point economy are not part of this mockup.

## Copy

| English | Indonesian |
|---|---|
| Cups | Piala |
| Weekly cup | Piala mingguan |
| Plus cup | Piala Plus |
| Enter · 10 ★ | Ikut · 10 ★ |
| Enter | Ikut |
| Check in | Absen |
| You're in · check-in Sat 14:00 UTC | Sudah daftar · absen Sab 14:00 UTC |
| Sign in | Masuk |
| Need 10 ★ | Butuh 10 ★ |
| Check-in in 2h | Absen dalam 2 jam |
| Open now | Sedang dibuka |
| No Plus cups open | Tidak ada piala Plus |
| Weekly cup ended · next Monday | Piala mingguan selesai · Senin depan |
| Finding table… | Mencari meja… |
| Cancel | Batal |
| Rules | Aturan |
| Apple and Google are not sponsors. | Apple dan Google bukan sponsor. |
| Match win · standings updated | Menang · klasemen diperbarui |
| Match void · see Rules | Pertandingan batal · lihat Aturan |
| Redeem for Krida merch on the website | Tukar merch Krida di situs |
| Standings | Klasemen |
| Bracket | Bagan |

## After approval

1. Record any format tweaks in [decisions.md](../decisions.md).
2. Relay: cup definitions, entry, check-in, pairings, standings/bracket reads; D1 + DO as
   needed; humans-only rooms; prize credit after confirmed results.
3. Shared helpers + tests for entry eligibility (stars / Plus) and standings models.
4. Android + iOS: Progress Cups entry, hub, detail, check-in, standings/bracket; Plus card
   link; EN/ID strings.
5. In-app Rules sheet + web rules page (EN/ID); store listing and age-rating / IARC when
   contests ship.
6. **Legal check** before Plus tournament prize points go live.
7. Device check: signed-in weekly enter + check-in; Plus subscriber enter; guest / no-Plus /
   low-stars muted paths.
