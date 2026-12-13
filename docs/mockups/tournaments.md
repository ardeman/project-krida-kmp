# Tournaments (Cups) mockup

Approved by the owner 2026-12-13: phase 6 of [progression.md](../progression.md). Open
[the light and dark mockup](tournaments.svg). Landscape panels are 874 × 402. English is
shown for review; Indonesian copy is below. Results, next rounds, prize credit and cup rules pages are in;
merch redeem / IARC remain.

Free **weekly cup** for every signed-in player (stars + cosmetics) and **Plus tournaments**
per game (prize points for website merch). No wagering, no bots, fixed prizes shown before
entry. Rules: [decisions.md](../decisions.md) ("Tournaments"), [progression.md](../progression.md).

## Revised join flow (approved by the owner 2026-12-13, all six decisions as proposed)

Open [the revised flow mockup](tournaments-flow.svg). Built on Android and iOS; in landscape
the strip sits at the top of the play column, beside the header. The first version shipped, but joining
a cup is hard to follow. What players hit today, on both platforms:

1. **Hidden:** Cups is only reachable via Progress → Today → Cups. Home says nothing.
2. **No time:** the hub card says only "Upcoming"; the detail shows check-in in UTC.
3. **Easy to miss:** after Enter the player must come back for a 20-minute window, with no
   reminder, and the 10 ★ are lost if they miss it.
4. **Enter looks active with 2 ★:** the "Need 10 ★" state from this mockup isn't built.
5. **No sequence:** enter → check in → play → standings is never shown.

### What changes

| # | Change | Panel |
|---|---|---|
| A | **Cups strip on home**, under the header and above the game card: one line, trophy, cup + local time, one action. It changes with your step: *Enter* → *You're in · we'll remind you* → **Check-in is open · Check in** (accent fill) → *Checked in · tables drawn 21.20* → *Round 2 · your table is ready*. Guests see the line with Sign in. Hidden when no cup is open to you. Progress → Cups stays. | 1 |
| B | **Local time everywhere**: device time zone; in Indonesia the zone name is WIB / WITA / WIT, elsewhere the system short name. ID uses `21.00`, EN `21:00`. Under 24 h: "today" / "in 3h". | 1, 2, 4 |
| C | **Three steps** on cup detail (and "Step 1 of 3" on the hub card): ① Enter ② Check in ③ Play. Done steps get a tick, the current one is filled. Standings follow Play. | 2, 3, 4 |
| D | **Reminder**: on Enter the phone schedules a local notification for when check-in opens, and a second 5 minutes before it closes if this phone hasn't checked in. Cancel removes both. Tapping one opens the cup and checks you in at once. Local notifications work on iOS and Android with no relay push and no Firebase. | 3 |
| E | **Not enough stars**: Enter is muted, "Need 10 ★ · You have 2 ★", next to **Watch an ad · +10 ★** (the existing Progress reward ad, 3 a day). | 2 |
| F | **Refund on early cancel**: Cancel before check-in opens returns the 10 ★. Once check-in opens, leaving or not showing up keeps the fee (it stops empty seats). Replaces "no refund" from the first version. | 2 |
| G | **After check-in**: a status card says what happens next ("Tables are drawn at 21.20 WIB. Stay nearby — your first table opens here."), with the count checked in. Your first table opens by itself when it is ready, if Krida is open. | 3 |

### Decisions for the owner (all approved as proposed; see decisions.md "Cups join flow")

1. **Star refund (F):** full refund before check-in opens, none after? Or also refund
   players who checked in but got no table?
2. **Notifications (D):** local notifications on both platforms (proposed), or relay push
   on iOS too (works if the app was killed for days, needs APNs work)? **Permission:**
   ask with our own card right after the first Enter (iOS already asks after sign-in;
   Android 13+ needs `POST_NOTIFICATIONS`). If refused, the strip and detail say
   "Reminders off · turn on in Settings".
3. **Home placement (A):** strip under the header (proposed), a trophy in the header pill
   with a dot, or a chip on the featured game's card?
4. **Local time (B):** "Sab 21.00 WIB" / "Sat 21:00 WIB" as proposed?
5. **Plus cup time:** Plus check-in is daily 16:00 UTC = **23.00 WIB** (01.00 WIT). Move it
   to 13:00 UTC = 20.00 WIB? The weekly cup (Sat 14:00 UTC = 21.00 WIB) is fine as is.
6. **Watch-ad button (E):** show it beside a muted Enter, or only the muted Enter?

### New copy

| English | Indonesian |
|---|---|
| Weekly cup · Ludo | Piala mingguan · Ludo |
| Check-in Sat 21:00 WIB · in 2 days | Absen Sab 21.00 WIB · 2 hari lagi |
| You're in · we'll remind you | Sudah daftar · nanti diingatkan |
| Check-in is open · closes 21:20 WIB | Absen dibuka · tutup 21.20 WIB |
| Checked in · tables drawn 21:20 WIB | Sudah absen · meja diundi 21.20 WIB |
| Round 2 · your table is ready | Babak 2 · mejamu siap |
| Enter · Check in · Play | Daftar · Absen · Main |
| Step 1 of 3 | Langkah 1 dari 3 |
| Need 10 ★ · You have 2 ★ | Butuh 10 ★ · Kamu punya 2 ★ |
| Watch an ad · +10 ★ | Tonton iklan · +10 ★ |
| Cancel before 21:00 → 10 ★ back | Batal sebelum 21.00 → 10 ★ kembali |
| Ludo cup check-in is open | Absen piala Ludo dibuka |
| Tap to check in · closes 21:20 WIB | Ketuk untuk absen · tutup 21.20 WIB |
| 5 minutes left to check in | Absen tinggal 5 menit |
| You're checked in | Kamu sudah absen |
| Tables are drawn at 21:20 WIB. Stay nearby — your first table opens here. | Meja diundi pukul 21.20 WIB. Tetap di dekat HP — meja pertamamu terbuka di sini. |
| Leave cup | Keluar piala |
| Reminders off · turn on in Settings | Pengingat mati · nyalakan di Pengaturan |
| today · in 3h | hari ini · 3 jam lagi |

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
