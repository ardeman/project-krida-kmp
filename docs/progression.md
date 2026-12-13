# Progression, rewards and subscription plan

Make Krida more fun to come back to: livelier animations, free rewards for playing, cosmetics,
ranked play, a subscription and tournaments with merch prizes. Agreed with the owner
2026-12-12; the rules below are in [decisions.md](decisions.md) ("Progression and
subscription"). One phase per session, each with an approved mockup before UI code
([design.md](design.md)), Android and iOS the same, every string in English and Indonesian.

## Ground rules

- **No wagering, ever.** Nothing is staked on a game, won from another player or lost on a
  loss.
- **Bintang / Stars** are the only in-game currency: earned by playing (wins, missions,
  streaks, achievements, rewarded ads), never sold, never cashed out. Stars buy cosmetics.
  There is no paid currency and no gem top-up.
- **Krida Plus subscription** (auto-renewable, Play Billing / StoreKit 2): no ads, free hints,
  entry to Plus tournaments, a monthly stars bonus and a Plus badge/frame. It helps pay for
  the relay. Existing `hapus_iklan` buyers keep ad-free and free hints forever; they still
  need Plus for Plus tournaments.
- **Tournaments.**
  - **Free weekly cup** for every signed-in player: prizes are trophies, badges, cosmetics
    and stars only.
  - **Plus tournaments** (subscribers only), every game: winners also get **prize points**
    that are redeemed on the website for Krida merch (t-shirts, stickers, souvenirs).
  - Prizes are fixed by us and never funded by subscriptions or entries. Prize points are
    not money, can't be transferred or sold, and only buy merch.
  - Official rules (EN/ID, in app and on the web) are shown before entry and say Apple and
    Google are not sponsors (App Store 5.3.1 / 5.3.2).
- **No random paid boxes**; no paid advantage in any game; cosmetics change looks only.
- Audience stays General / 13+, not Families. Re-answer the App Store age-rating questions
  (contests: yes) and the Play IARC form when tournaments ship.
- Account required for stars sync, Plus and tournaments; guests keep stars on the device.
- Size budget: all cosmetics are voxel meshes or colours built in code, no textures.

## Risk the owner accepted

Plus tournaments run on every game, including dice and shuffled-tile games (ludo, ular
tangga, gaple). Paying (the subscription) + chance + a prize of value can read as a lottery or
gambling, also under Indonesian law (KUHP 303). Mitigations in the plan: merch only (no
pulsa, vouchers or wallet credit), a free weekly cup open to everyone, fixed prizes, no
staking, official rules. **Before Plus tournament prizes go live, get a legal check** of the
rules and prize scheme for Indonesia and the store policies.

## Phases

### 1. Juice (no economy)

Approved mockup (2026-12-12): [mockups/celebration.md](mockups/celebration.md). Phase 1 juice
is in; next progression phase is stars / XP when you pick it up.

- [x] Win finale in all seven games, Android and iOS (2026-12-12): hit-stop, push-in, banner,
      gong shockwave, voxel fireworks, board breaks into a trophy or podium. Shared
      `WinFinale`; see the mockup's "Implementation" notes for what differs from the plan.
- [x] Result card (2026-12-12): "So close!" / Nyaris, detail stats, "new best!", score
      count-up, mine-row highlight, soft confetti, local win/best history. Shared
      `ResultFeel`; `GameRecords` / `ResultPanel` on each platform.
- [x] Loss / draw ending: "Nyaris!" when within the game's margin; draw still uses the equal
      icon (congklak).
- [x] In-play haptics + Getar / Vibration toggle (2026-12-12): capture, six, ladder, snake,
      line clear; soft-double when your ludo token is captured. Finale uses the same switch.
      Pit / token bounce still open.
- [x] Reduce motion on the finale and the card count-up / confetti (Android animator scale /
      iOS `accessibilityReduceMotion`).

### 2. Profile, stars and missions

Approved mockup (2026-12-12): [mockups/stars.md](mockups/stars.md). Built 2026-12-12 on
Android and iOS (shared `progress/`, home pill, Progress screen, result rewards + Double
stars, relay `/v1/progress`). Relay live on `main` (2026-12-12); open: phone checks.

- [x] Player level from XP (every finished game; more for a win), shown on the home pill.
- [x] Stars for wins, 3 daily missions ("Win 1 congklak", "Roll 3 sixes"), 7-day login
      streak, achievements per game. Mission counters come from shared game events, so both
      platforms count the same.
- [x] Rewarded ad: "double stars" once per game (no gap, keeps its gate).
- [x] Relay: profile + stars ledger in D1, synced on sign-in; device-only for guests.
      Deployed with the stars / cosmetics pushes to `main` (2026-12-12); accounts smoke
      covers grant idempotency.

### 3. Cosmetics

Approved mockup (2026-12-12): [mockups/cosmetics.md](mockups/cosmetics.md). Built 2026-12-12
on Android and iOS (shared `Cosmetics` / `CosmeticsEngine`, Shop + Locker, congklak board /
seed skins, avatar frames, emote packs, optional `cosmetics` on `hello` / `players`, relay
`/v1/cosmetics`). Relay live; dice gold, gaple ivory and balok candy apply in play
(2026-12-12). Ludo clay, ular batik, kapal pinisi and werewolf dusk apply locally too
(2026-12-12). Peer Ludo pawns and Balok pieces follow wire cosmetics per seat
(2026-12-13). Open: phone checks.

- [x] Per-game skins: congklak board/seeds, dice gold, gaple ivory, balok candy, ludo clay,
      ular batik, kapal pinisi and werewolf dusk applied locally; avatar frames and emote
      packs.
- [x] Shop screen (stars prices) and a locker to equip; Plus-only items listed as
      "Coming with Plus".
- [x] Equipped skins shown to other players: optional `cosmetics` field in `hello` /
      `players` ([protocol.md](protocol.md)); unknown ids fall back to default. Frames,
      Ludo pawns and Balok pieces travel; board/dice/ship skins stay on the drawing phone.

### 4. Ranked play and leaderboards

Mockup: [mockups/ranked.md](mockups/ranked.md) (approved 2026-12-12). Built on shared,
Android, iOS and the relay, including season rewards. Relay deployed 2026-12-12.

- [x] Rating per game for online rooms with only people (quick match and private rooms
      opted into "Ranked"); computers and nearby games never count.
- [x] Weekly and season leaderboards (global and friends).
- [x] Season rewards: frames and titles (2026-12-12). UTC quarters. Top 100 of any game
      get `frame_season` and `title_top100` when the quarter closes. Rating does not reset.
      Shop lists them as a season reward; the locker equips them. Ranks shows the days left.
- [x] **Result integrity:** multi-client consensus — each signed-in client posts an end
      digest; the relay accepts rating only when all human seats agree within 20 seconds.
      No shared-rules JS on the Worker.

### 5. Krida Plus subscription

Mockup approved 2026-12-12: [mockups/plus.md](mockups/plus.md). Monthly only, 40 ★ per
paid period, `hapus_iklan` stays on sale. Price is the store's localized price.

- [x] Paywall card on Shop (Android + iOS, 2026-12-12): offer layout, guest sign-in,
      `hapus_iklan` "already yours", Restore / Privacy / Terms. Subscribe stays muted
      ("Subscriptions aren't available") until the store returns a price. The subscribed
      layout is in the card and only shown from a verified status, which is still absent.
- [x] Client Subscribe / price / Manage / Restore wired for `krida_plus_monthly`
      (2026-12-13). Button shows "Subscribe · {price}" when the store returns a product;
      muted until then. Restore re-verifies an available subscription with the relay.
- [x] Relay verifies and tracks status server side (2026-12-13): D1 `plus` row,
      `GET/POST /v1/plus`, Play Publisher + RTDN, App Store Server API + ASN V2. Client
      Active/Grace and ads/Plus cosmetics follow relay only.
- [x] Create monthly products at Rp19.000 in Indonesia and deploy the signed webhook
      relay with store verification credentials (2026-12-13).
- [ ] Finish [store setup and device tests](store.md#krida-plus-launch-checklist):
      official Play RTDN, iPhone sandbox and Play license-test Subscribe/Restore,
      Apple production notifications and review submission.
- [x] `hapus_iklan` stays on sale (owner, 2026-12-12). Ads still key off that purchase
      until Plus status is verified.

### 6. Tournaments

Approved mockup (2026-12-13): [mockups/tournaments.md](mockups/tournaments.md) (+ SVG).
Hub through consensus results, Swiss/bracket advance, weekly star/`title_cup` prizes
and Plus prize-point ledger are in. Merch redeem and IARC remain. Revised join flow
(home strip, local times, three steps, phone reminders, refund before check-in) is in
(2026-12-13).

- [x] Free weekly cup and Plus tournaments per game: Swiss or bracket rounds over online
      rooms, timed check-in, a computer never fills a tournament seat. Weekly cup entry
      spends stars earned from the voluntary rewarded ad (2026-12-12).
- [x] Fixed prizes listed before entry; weekly stars/`title_cup` and Plus prize points
      credited after the field finishes (merch redeem is phase 7).
- [x] Official rules page (in app + web, EN/ID): `/aturan-piala/` and `/en/cup-rules/`;
      Cups Rules opens the locale page (2026-12-13). Store listing and age-rating / IARC
      when contests ship still open.
- [x] Depends on result integrity (phase 4) and Plus (phase 5).

### 7. Merch redemption on the web

- [ ] Signed-in page on `krida.ardeman.com`: prize point balance, merch catalogue, redeem
      with a shipping address (Indonesia first).
- [ ] Orders in D1, fulfilment by hand at first; points refunded if an order is cancelled.
- [ ] Privacy policy update (shipping address), parent consent for players under 18.
- [ ] Web stays zero-JS by default; this page is the exception and is kept small.

### 8. Referral

- [ ] Invite link / code per account (`krida.ardeman.com/undang/CODE`); the invitee attaches
      it when creating an account (Play Install Referrer on Android; code entry or the opened
      link on iOS). One inviter per account, never changed later.
- [ ] Reward: a percentage of the invitee's **first purchase**, either `hapus_iklan` or the
      first paid Plus period (free trials don't count), counted on net store proceeds.
- [ ] Reward stays pending until the refund window passes; a refund or revoke cancels it.
- [ ] Claimed on the web as prize points (merch) or a free Plus month (App Store offer codes
      / Play promo codes; a month can't simply be granted to a subscriber).
- [ ] Cash payout only for verified adults (18+): ID check (KTP), bank or e-wallet account,
      minimum payout, tax withholding (PPh) and a referral terms page (EN/ID).
- [ ] Fraud checks: no self-referral, limits per device and payment, manual review of
      payouts at first.
- [ ] Check App Store and Play policies on referral rewards before launch.

## Open questions for the owner

- Prize points per placing, and the merch catalogue with point prices.
- Referral percentage, pending period, minimum cash payout.
