# Krida Plus mockup

Approved for phase 5 of [progression.md](../progression.md) (2026-12-12). The Shop card
is in on Android and iOS (offer state). Subscribe stays muted until
`krida_plus_monthly` is in the stores. "You're on Plus" waits for relay
verification. Open
[the light and dark mockup](plus.svg). Landscape panels are 874 × 402. English is shown
for review; Indonesian copy is below.

A monthly auto-renewable subscription. Stars stay earned, never sold as a pack. Plus
removes ads, makes hints free, grants a monthly star bonus, unlocks the Plus frame and
emote pack, and (later) is the ticket to Plus tournaments. `hapus_iklan` buyers keep
ad-free and free hints forever; they still need Plus for the rest.

**Decided (owner, 2026-12-12):** monthly only for this phase (yearly can be a second
product later). The price is the store's localized price, set in Play Console and App
Store Connect, not hardcoded. Monthly bonus **40 ★** once per paid period. `hapus_iklan`
stays on sale next to Plus.

## Where it shows

### Shop

Same Shop screen (`NearbyFrame`, title "Shop"). The Shop tab gains a Plus card; the
Locker tab does not.

Landscape: Plus card on the left (~280 wide), catalogue grid on the right. The Subscribe
button is on the card, so it is visible without scrolling on 874 × 402.

Tall: the same card on top, then the filter and grid. The card stays short enough that
Subscribe is on screen on a 402 × 874 phone.

"Coming with Plus" on `frame_plus` and `emotes_plus` opens nothing new: those rows stay
in the grid and say "Krida Plus". Buying them is not a star purchase.

The ad gate is unchanged. It still offers Remove ads only. Plus is not added to that sheet.

### Account

When Plus is active, Account shows "Krida Plus" and **Manage subscription** (opens the
store's subscription page). **Restore purchases** sits on the Plus card and on Account.
iOS needs Restore on the paywall.

## Plus card

Not subscribed:

| | |
|---|---|
| Title | Krida Plus |
| Lines | No ads · Free hints · 40 ★ every month · Plus badge and emotes · Plus tournaments |
| Button | Subscribe |
| Fine print | Auto-renews monthly until you cancel. |
| Links | Restore purchases · Privacy · Terms |

The Subscribe label is "Subscribe" plus the store price when the store has returned one
("Subscribe · Rp…"). Until then the button is muted: "Subscriptions aren't available".

If the player already owns `hapus_iklan`, the first two lines read as already included
("No ads · already yours", "Free hints · already yours"). The button still subscribes;
it does not repurchase Remove ads.

Guest (no account): the button is **Sign in to subscribe**. After sign-in, the card
returns to Subscribe. Plus is tied to the account, not only the store receipt on one phone.

Subscribed:

| | |
|---|---|
| Title | You're on Plus |
| Line | Renews monthly. 40 ★ each period. |
| Button | Manage subscription |
| Links | Restore purchases · Privacy · Terms |

Grace (store says billing failed, access not ended yet): same card, plus a muted line
"Renew to keep Plus". Benefits stay on.

Expired, refunded, or revoked: the card returns to Subscribe. The Plus frame and emote
pack lock and unequip. Stars already granted stay. `hapus_iklan` is unaffected.

Restore: "Restored" when a subscription is found, "No subscription found" when it is not.
No second charge.

## What Plus changes

- Banners and interstitials off while Plus is active, same as `hapus_iklan`.
- Hints and Double stars stay free, same as `hapus_iklan`.
- The voluntary star ad on Progress still plays, including for Plus. Stars only after the
  ad finishes. The monthly 40 ★ is separate and does not use the daily ad cap.
- `frame_plus` and `emotes_plus` equip only while Plus is active. They are not kept after
  it ends. Other owned cosmetics stay.
- Plus tournaments are not in this phase. The benefit line is honest about what is coming;
  tapping it does nothing until phase 6.

## Product

One auto-renewable product, id `krida_plus_monthly`, one month, on Play and the App Store.
No free trial in this phase. No second currency.

The app shows the store price and does not grant Plus from a local flag. The relay records
active, grace, expired, and refunded (Play Developer API + RTDN, App Store Server API +
server notifications). That verification is the next step after this screen is approved,
not part of the mockup's first build if the owner wants the screen first — the card must
not claim "You're on Plus" from an unverified receipt.

## Copy

| Key | English | Indonesian |
|---|---|---|
| Title | Krida Plus | Krida Plus |
| No ads | No ads | Tanpa iklan |
| Free hints | Free hints | Petunjuk gratis |
| Monthly stars | 40 ★ every month | 40 ★ setiap bulan |
| Looks | Plus badge and emotes | Lencana dan emot Plus |
| Tournaments | Plus tournaments | Turnamen Plus |
| Already | already yours | sudah kamu punya |
| Subscribe | Subscribe | Berlangganan |
| Unavailable | Subscriptions aren't available | Langganan belum tersedia |
| Sign in | Sign in to subscribe | Masuk untuk berlangganan |
| Active | You're on Plus | Kamu berlangganan Plus |
| Renews | Renews monthly. 40 ★ each period. | Diperpanjang tiap bulan. 40 ★ tiap periode. |
| Grace | Renew to keep Plus | Perpanjang agar Plus tetap aktif |
| Manage | Manage subscription | Kelola langganan |
| Restore | Restore purchases | Pulihkan pembelian |
| Restored | Restored | Dipulihkan |
| None | No subscription found | Tidak ada langganan |
| Fine print | Auto-renews monthly until you cancel. | Diperpanjang tiap bulan sampai dibatalkan. |
| Privacy | Privacy | Privasi |
| Terms | Terms | Ketentuan |
