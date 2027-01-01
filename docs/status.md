# Status and open work

What is still open outside the online plan (`docs/online.md` has its own steps). Update this
file in the same commit when an item is done or a new one comes up. Last updated 2027-01-01.

## Next

- **Board taps (2027-01-01):** nearby and online games show a slightly transparent avatar on
  the place a player taps ([decisions.md](decisions.md)). Built on Android, iOS and the
  browser (online rooms only). Open: a look on two real phones, including Urut hints, Ludo
  camera pan, and Perang Kapal radar.

- **Seven free days of Plus (2026-12-30):** live on the relay and in the browser; built in both apps for the
  release after 1.0.25 ([decisions.md](decisions.md)). Open, with that release: the terms (`ketentuan`, `en/terms`)
  say the days work in the browser and start on the site, so change both sentences the day it goes live, not
  before; "renew automatically without a trial" in [store.md](store.md); and a start from a real account on
  each phone. App Review may ask why a free period isn't an App Store introductory offer: it takes no payment
  and never becomes a subscription.

- **Emoji avatars (2026-12-28):** built on Android, iOS, the relay and the site's user list
  ([decisions.md](decisions.md)); relay and site deploy with the push on 2026-12-28. The relay and the site must be
  live before the app release that has it. Open: a save from a signed-in phone, a moving avatar with a real
  Plus account, a room between a new and an old app, passing a moving avatar on over real
  Bluetooth, and a first download from the live site. Also open:
  `relay/scripts/smoke-accounts.mjs` stops at its first call, `POST /v1/testers/promo` (404).

- **iOS effects and voice going silent (2026-12-28):** music played on while effects and voice lines
  stopped until the app was reopened, twice on the owner's iPhone with Sound on. Never reproduced; the
  likely triggers are a full-screen ad or the QR scanner. `Sounds` now loads voice lines when said and
  renews the effects after both. Open: sound still there after an ad and a scan on the iPhone.
- **Nearby joining tries Bluetooth and Wi‑Fi (2026-12-28):** seen on a simulator with Bluetooth picked
  and a Wi‑Fi room. Open on real phones: Wi‑Fi picked and a Bluetooth room, and Android.

- **Player colours and seat tiles on one phone (2026-12-28):** on Android and iOS
  ([decisions.md](decisions.md)). Played on a simulator and an emulator: Penyusup and Werewolf with
  people and computers mixed. Open: Perang Kapal and Gaple with
  the new colours; Hunter, Witch, successor and two wolves in a mixed Werewolf; Penyusup
  with the impostor a person who gets caught; a real evening with people around one phone.

- **Registered users page (2026-12-24):** owner-only list at `/dashboard/user/` with search, filters
  and pages from the relay ([decisions.md](decisions.md)). The apps now send phone model, OS and app
  version while signed in; filled in only after the next app release. Relay and site deploy with
  the push on 2026-12-24, with the privacy pages updated. Android codes on the list read as shop
  names once the relay is deployed (2026-12-31). Open: a look with the real list; the phone
  details from a running app; Online and Playing (2026-12-25, Playing needs
  the next app release) from a running app. Open before the next app release: the Play Data
  safety and App Privacy rows in [store.md](store.md).

- **Two Werewolf bugs in `shared/` (fixed 2026-12-30, in 1.0.25):** when the wolves won, a town
  player's device did not know the wolves still alive, so ranked reports differed and the game ended as
  disputed; now a finished game shows every role to all. On Hard, a computer wolf could copy a person's pick
  of itself, an illegal move that stops the app; it now ignores picks of itself. Found while building the
  browser version; the host's version counts.
- **Ludo's throw for the play order (fixed 2026-12-26, in 1.0.23):** on both platforms the die
  now flies for it, and the first player's countdown waits for the board to show.
- **Three plain phone videos (2026-12-27):** script, shot list and captions are written for
  [Urut Angka](brand/social/urut-angka.md), [Penyusup](brand/social/penyusup.md) and
  [playing without internet](brand/social/tanpa-internet.md). Open: filming with real people,
  then posting one at a time; Urut Angka waits for 1.0.24 on the App Store.
- **Livelier music (2026-12-26):** all twelve loops are new in both apps, one per game, on Indonesian instruments ([decisions.md](decisions.md)), in
  1.0.23, store text included. Open: a listen on both phones, above all where a loop starts over and
  whether the bass stays clean on the speaker.

- **Other apps card (2026-12-26):** last in the menu's play column ([decisions.md](decisions.md)).
  Shipped in 1.0.22 with three fixed apps. Added in 1.0.23: Catat Saja, the shared list from
  ardeman.com, status tags, scrolling and category filters; checked on a Pixel 9a emulator and an
  iPhone 17e simulator (tall) with a local test list. The list is online since
  2026-12-26 and the iPhone simulator fetched it; Android's live fetch is not checked yet. When Bedug (Android) or Bilah Aksara is listed in a
  store, change its link and status there, not here.

- **Urut Angka (2026-12-27):** 2–6 player memory game ([mockups/urut-angka.md](mockups/urut-angka.md)).
  Shared rules, computers and tests are done; Android and iOS have the screens for this phone,
  nearby and online; the relay lists, achievements, mission and badge are in. Checked on emulators
  only: full games against computers on both (Pixel 9a tall, iPhone 17e tall and wide), 6 seats, 9,
  12 and 16 cards, a time-out, autopilot and the result card. The relay and the web
  are deployed (2026-12-27). Open: any match between two phones, nearby and online, a wide
  Android phone (the Pixel 9a emulator restarts when turned), a baked iOS
  menu picture. Its own song, three voice lines, and the web guides (Kata Berantai's too) came with
  1.0.24 (2026-12-27); open: a listen to the song and lines on both phones.
- **iOS result card rewards not paid (seen on iOS 27.3, fixed 2026-12-27, in 1.0.24):** the
  result card's XP, stars, mission progress, ranked and cup reports hung on a view that did not exist yet, so they
  were skipped. The code is shared by every game and dates from 2026-12-12; older iOS versions may
  differ. Checked with Urut Angka and Kata Berantai on the simulator; open: one
  ranked and one cup match on iOS.
- **Players without an account in the owner's user list (2026-12-27):** off in 1.0.25, switched on in both apps
  for 1.0.26 (owner, 2026-12-31), with the new privacy texts. Players in the EU, EEA, UK and Switzerland are
  asked first (seen on the simulator and emulator). Play Data safety went with 1.0.26 on 2027-01-01; the privacy
  pages use that date. Open: a check on real phones (signed out, sign in, sign out, the question), and the App
  Store privacy answers when 1.0.26 goes on sale ([signed-out-data.md](signed-out-data.md)).
- **Server-hosted online rooms (2026-12-27):** Congklak experiment works and was measured on
  Cloudflare; no app uses it. Results and what is missing in [server-host.md](server-host.md).
  Chosen direction for online; storage writes were cut
  by 60% on 2026-12-28, confirmed on Cloudflare; next is Congklak quick
  match on a server room, last is the cleanup listed there.
- **Kata Berantai (2026-12-25):** 2–8 player word chain ([kata-berantai.md](kata-berantai.md)).
  Shared rules, eight bilingual word lists, computers and tests are done; Android and iOS have the
  screens for pass the phone, computers, nearby and online. Checked on one Pixel 9a emulator and one
  iPhone 18 Pro simulator only: keyboard tall and wide, 8 seats, a refused word, a lost life, and the start of a Wi‑Fi match
  between the two. Open: any match between real phones, a listen
  to its own voice lines, effects and music (added 2026-12-25), a native speaker's pass over the
  word lists.

- **iPhone update check (fixed 2026-12-27, in 1.0.24):** Apple's CDN kept answering the old version
  for up to a day, so the app missed a new release; it now asks for a fresh answer every time.

- **Release 1.0.26 (2027-01-01):** 7 free days of Plus, and reports from players without an account.
  Play: build 30 sent to production at 100%, with the Data safety form. App Store: build 31 sent for review,
  released on approval. Open: both going live, the real-phone checks above, the App Store privacy answers on
  the day it goes on sale, and the terms sentences about the free days once the app is live.
- **Release 1.0.25 (2026-12-30):** player colours, mixed seats, rooms of any size, nearby joining, emoji
  avatars and fixes; reports about players without an account are switched off. Play: build 29 sent to
  production at 100%. App Store: build 30 sent for review, released on approval. The Android
  release build was opened on a clean emulator and started Congklak. Open: both going live, and the
  real-phone checks listed above.
- **Release 1.0.24 (2026-12-27):** Urut Angka with its own song, the iOS rewards fix, the iPhone
  update check, the Congklak card on tablets. Play: live since 2026-12-27 (build 28, 100%, with the
  new listing). App Store: live, build 29 (build 28 was withdrawn from review for the card fix). The Android release build was opened on a tablet
  emulator and played Urut Angka. Open: a listen to the song and voice
  lines, a match between two phones.
- **Congklak menu card on tablets:** fixed 2026-12-27, in 1.0.24 (Play build 28, App Store
  build 29). A tall card has its own picture from higher up that fills it, on Android and
  iPad. Seen on a tablet emulator and an iPad simulator.

- **Release 1.0.23 (2026-12-26):** one song per game, Ludo's play-order throw, the fuller list of other
  apps. Live on both stores since 2026-12-26: Play build 26, App Store build 27, which replaced
  1.0.22 there (its What's New also carries the 1.0.22 lines). App Privacy got Other Data
  Types on 2026-12-27. Open: a try on real phones.

- **Release 1.0.22 (2026-12-26, Google Play only):** Kata Berantai, the other apps card, quieter
  Werewolf nights. Build 25, live on Google Play since 2026-12-26 with the Data safety form. Open: Kata
  Berantai between real phones and one Werewolf night on several phones.

- **Release 1.0.21 (2026-12-24):** Penyusup, the Werewolf screen and fixes, the iPhone Duo cover
  menu and the kept play card choices. Play: build 24 released to production, 100%. App Store:
  build 25 passed review the same day and is Ready for Distribution. The owner tests on the production
  apps. Before upload the Android release build was opened on an Android 10 emulator and started a
  Penyusup match against computers; no real phone yet. Listing text with
  Penyusup ([store.md](store.md)) sent 2026-12-25 in both languages: Play short and full
  description, App Store promotional text. Open: the App Store full description, with the next
  app version.

- **Penyusup (2026-12-23):** 3–8 player impostor word game, mockup approved
  ([mockups/penyusup.md](mockups/penyusup.md)). Shared rules, 8 word packs, computers and tests
  are done, and so are the 3D night market and its motions
  ([mockups/penyusup-animation.md](mockups/penyusup-animation.md)). Android and iOS have the
  screens: pass the phone, against computers, nearby and online rooms. Android checked on the
  Pixel 9a emulator, on one phone only. iOS checked on the iPhone 17 and iPhone Duo simulators: a
  match against computers, a pass-the-phone round, 7 and 8 seats, wide and tall, and the start of
  a Wi‑Fi match between the two. The relay code takes Penyusup rooms, quick match, counts, stars and ranked
  results for 3–8 seats, checked on a local relay. Deployed 2026-12-23: the live
  relay accepts the game for 3–8 seats; no online match has been played on it yet. The relay's
  weekly cup list leaves it out on purpose: a longer list changes which game each week gets, even
  mid-week, and released apps can't play it. Open: a full match between two
  real phones (Bluetooth, Wi‑Fi, online); a listen to its own voice lines, effects and music loop
  (added 2026-12-24, not yet heard by the owner or on a phone); a playtest with people.
  Word packs read through 2026-12-24: eight clue lists corrected (for example, an owl has a tail
  and basketball is not one against one). Added 2026-12-24: two achievements (first win, 10 wins), the daily mission
  "win 1 impostor", its place in "play every game", and the baked menu card picture. The relay
  was deployed with these on 2026-12-24.

- **Werewolf screen tidied (2026-12-24):** same layout as Penyusup on Android and iOS (header with
  day, phase and time; village; action card), slim name plates, role icons and colours, all claims
  and Ready visible without scrolling, fallen roles on the result card. Plate placement is shared
  with Penyusup (`SeatPlates`). Also fixed: a fallen Hunter or Sheriff could not pick a target or
  successor (iOS, in released apps too), the village outgrew its panel when an iPhone turned
  mid-game, and the 3D scene went blank in Penyusup when an iPhone Duo was folded or unfolded.
  Checked on the iPhone 17 and iPhone Duo simulators (closed and open, 5 and 8 seats) and Android
  emulators (5 seats, tall and wide); Penyusup plates with 8 seats on both. Released in
  1.0.21. Open: real phones; 8-seat Werewolf on Android; turning an Android device mid-game
  (the Pixel emulator crashes on rotation).

- **iPhone Duo cover menu (2026-12-23):** the menu was pushed off the right edge by the camera
  gap in its top row; fixed, checked on the Duo (closed and open) and iPhone 17 simulators. Released
  in 1.0.21.

- **Play card choices kept (2026-12-23):** the computer's level and the seats in congklak
  and perang kapal, and the pawn colour against computers, now stay after the app is closed,
  like the rules already did. Android and iOS build; closed and reopened on the iPhone 17
  simulator. Released in 1.0.21. Open: the same on Android.

- **Debug installs beside the store app (2026-12-20):** install scripts put
  `com.ardeman.krida.debug` (Krida Debug) on the phone, with a DEBUG banner on the icon
  and a faint DEBUG label on the menu die, so the Play / App Store app stays. The
  label does not take taps or shift the layout. Google sign-in on
  debug returns through `krida-debug://auth`. Relay and site files for debug Apple
  sign-in, push and universal links go live on a push to `main`. The iPhone has
  Krida Debug installed; the store Krida app is not on that phone right now. The
  Pixel was not connected. Open: put the store app back from the App Store or
  TestFlight and confirm both sit together, with the DEBUG icon and die label. Group
  the debug App ID with `com.ardeman.krida` for Sign in with Apple so both apps
  share the same Apple user.

- **Partners score both teams (2026-12-19):** the winning Gaple team scores team A pips
  plus team B pips, including the partner who did not go out ([decisions.md](decisions.md)).
  Play 1.0.20 is published. App Store 1.0.20 is on sale. Open: the round-end
  card on a phone.

- **Seat avatars uncovered (2026-12-19):** score, square, ships, and werewolf seat marks
  sit beside the avatar instead of on its face, on Android and iOS. Play 1.0.20 is
  published. App Store 1.0.20 is on sale. The iPhone debug build is installed;
  the Pixel was not connected. Open: look at the seat cards in a game.

- **6-digit code boxes (2026-12-19):** email codes on the site (Settings verify, Google/Apple
  email step, admin confirmation) use six separate boxes. Built; site deploy follows a push
  to `main`.

- **Owner mail (2026-12-19):** no mail per invite code or tester report. A daily digest
  goes out only when something is new; a withdrawal request or merch order still mails at
  once ([decisions.md](decisions.md)). Relay deploy follows the push to `main`.

- **Gaple match to 250 (2026-12-19):** optional, default on ([decisions.md](decisions.md)).
  Each hand scores leftover pips; first to 250 wins; the previous winner opens the next hand.
  Off keeps one hand. Play 1.0.18 is published. App Store 1.0.18 is waiting for review.
  Not yet played on a phone.

- **Gaple double on both ends (2026-12-19):** going out with a tile that fits both open
  ends doubles the leftover pips ([decisions.md](decisions.md)). A gaple does not double.
  Target stays 250. Play 1.0.19 is published. App Store 1.0.19 is waiting for review.
  Not yet played on a phone.

- **AdMob on the dashboard (2026-12-31):** the "Iklan" section is live and connected with the AdMob login shared
  with `project-pamerstudio-node`; revoking it stops both. December earnings per platform match the AdMob site (checked 2026-12-31).

- **Owner dashboard (2026-12-20):** `/dashboard/` is the owner dashboard: usage, verified store orders, tax and proceeds when the store sends them, and Partner share. `/statistik/` redirects there. Remove ads is counted after the app reports the receipt. Partner waiting, net, held, and paid-out now sit in tiles instead of one leftover line. Signed-in look done 2026-12-21: Plus subscribers now leave out Sandbox, TestFlight and Play tester purchases (shown as "uji"), the games chart says since when it counts, and today's bar is lighter. Section titles got real spacing, an idle Partner section is one line, and the product split shows only from two products on. Games per day is one line per game in game colours, from the first counted day, with today dashed; hovering or tapping a day shows its games beside it. The game list is one column chart: per game a Total bar and a 7-day bar side by side, details on hover. Open, one chat each: change since the previous 7 days and buyer conversion in the tiles; money over time; Android vs iOS and play mode per game (needs new app data). Balok and Congklak share a brown on the homepage and the dashboard; a separate Balok colour is the owner's call.

- **Share preview (2026-12-20, bezels redrawn 2026-12-30):** pasted site links show congklak on a tablet and the game menu on a phone, with the full bezels and margin so a chat preview does not crop the devices. Indonesian pages use `og.png`, English pages `og-en.png`, both 1200×630. Site deploy follows a push to `main`. WhatsApp may keep the old preview until it recrawls. Open: paste the link in a chat after deploy.

- **Bot thinking pause (2026-12-19):** computers wait about 1.2 s before a move
  ([decisions.md](decisions.md)), on Android and iOS. Builds; not yet watched on a phone.
  Open: a this-phone game against a computer, both platforms.

- **Krida Partner (2026-12-14):** 20% on the first purchase and 5% on up to three
  renewals of an initial monthly plan. Relay with Partner and manual withdrawals is
  deployed (2026-12-14). `PARTNER_PAYOUT_KEY` is set in the relay (2026-12-14); the
  owner keeps it in a password manager. Replacing the key without migrating encrypted
  data makes outstanding destinations and receipts unreadable. One production Apple
  Plus monthly order was recorded and its refund notification reversed it
  (2026-12-17). Open: confirm owner email step-up in production, and verify the
  renewal sequence against store records after a real renewal. The owner enters net
  IDR in the Partner order queue after 30 days. Legal
  and tax review waits until Krida starts earning ([decisions.md](decisions.md)).

- **Partner campaign (owner, 2026-12-15):** images, video and captions are ready in
  [brand/social/partner.md](brand/social/partner.md), posted on all five networks on
  2026-12-16. The real purchase and its refund are reversed (2026-12-17). Still open
  on that sheet: a new code from the live page, and a check that the posted rates
  still match the decisions.

- **Tester and referral posts, second round (2026-12-17):** the 16 Dec posts were one
  explainer on every network. Captions are in [brand/social/uji.md](brand/social/uji.md)
  and [brand/social/ajak-loker.md](brand/social/ajak-loker.md). The videos are simulator
  recordings of the game playing, not slideshows, and they have no sound. Not posted.
  Post the tester set first, then the job-notice referral a few days later.

- **Stars for inviting friends (2026-12-16):** built in the relay and on `/ajak/`
  ([mockups/invite-stars.md](mockups/invite-stars.md)), checked with tests only. Open: a real
  friend in production, the 13+ promotion, and later an in-app message and share button.

- **PP Tunas self-assessment, waits until Krida has a real audience (owner, 2026-12-16):** Indonesia's
  child protection rule (PP 17/2025, Permen Komdigi 9/2026) asks electronic system operators,
  games included, to assess their own risk for children; the last date given is 2026-12-31. Krida is
  probably in scope: a Komdigi official said it covers every kind of service operating in Indonesia
  ([InfoPublik](https://infopublik.id/kategori/pp-tunas/997333/kemkomdigi-perkuat-kesiapan-pengawasan-pp-tunas-15-ribu-pse-masuk-cakupan)),
  and no exemption for small developers was found. Who doesn't file may be listed as high risk,
  which means no accounts under 16
  ([Katadata](https://katadata.co.id/digital/teknologi/6aa9345be45f6/daftar-lengkap-plf-kategori-risiko-tinggi-pp-tunas-ada-youtube-dan-telegram)).
  Later: ask sekretariat.tunas@komdigi.go.id (address from news reports) and check PSE
  registration. Sooner if Komdigi writes first, or before digital prizes open.

- **Digital prizes for tickets (2026-12-16):** proposal only, waits for net income of Rp250,000 a
  month ([mockups/digital-prizes.md](mockups/digital-prizes.md)).

- **Public launch of /uji/, /ajak/ and /merch/ (2026-12-14):** tester guards built
  (legacy password takeover closed, flood limits, rename log and cap, reject-all, hide a
  public name, Settings page) and weekly merch guards built (8-player field, 14-day
  accounts, one phone/address per account, shared-IP flags and ship/cancel on `/merch/`).
  Merch orders closed again 2026-12-15, page says coming soon ([merch.md](merch.md)); legal review and IARC still open.
- **Tester point redemption (2026-12-14):** relay and site deployed 2026-12-14
  ([decisions.md](decisions.md)). Linking is by Google or Apple on the site (next item); codes
  from 1.0.14 still work in the Tukar poin card on `/uji/`
  (`relay/src/uji-redeem.ts`, `uji_links`, `uji_link_codes`, `uji_redemptions`). Balance
  is verified reports minus the ledger; 50 ★ for 2 points through `progress`, and
  `frame_tester` for 5 points through `cosmetics`. Link, redeem, stars and frame checked with the 1.0.14 code on the
  Android emulator against a local relay (2026-12-15). Open: the same on a real iPhone and in production;
  then try the staff unlink once on `/uji/` (built 2026-12-15: staff remove a wrong link in
  the game account links card). Cosmetics sync takes Plus,
  season, cup and tester items from the relay's records since 2026-12-15 (relay
  deployed). Star amounts and star items are counted and capped by the relay
  ([protocol.md](protocol.md); relay deployed 2026-12-15). Both
  apps keep rewards and purchases made offline and show the relay's balance (built
  2026-12-15, in the next app release; checked against a local relay on the iPhone simulator
  and the Android emulator). The relay part was deployed 2026-12-15.
  Still trusted from
  the phone: XP, counters, and the looks sent to other players in a room. Later: a store-free Plus grant, and merch
  through `prize_points` once merch redemption is open.

- **One sign-in for the site (2026-12-15):** built in the relay, site and both apps
  ([decisions.md](decisions.md)); checked against a local relay; relay and site
  deployed 2026-12-15. Open: real Google and Apple sign-in from `/masuk/` and `/pengaturan/` in
  production, and the code mail arriving. The apps lose the "Link tester account" button in the
  next release; when 1.0.14 is no longer used, remove `POST /v1/uji-link/code`, the `code` form of
  `POST /v1/testers/link`, `uji_link_codes` and the code field on `/uji/`.

- **Google Play (2026-12-14):** production access granted and the app is public; Plus
  monetization setup and RTDN are done. Weekly entry is free and merchandise points are
  weekly only. Plus prizes are digital. Open: update IARC and review the merch rules.

- **Progression and Krida Plus** (owner, 2026-12-12): phased plan in
  [progression.md](progression.md). Phase 1 juice (finale, result card, Getar haptics) is in
  on Android and iOS (2026-12-12). Open: check on the Pixel and the iPhone; optional pit /
  token bounce. Phase 2 stars / XP / missions ([mockups/stars.md](mockups/stars.md)) built
  2026-12-12 (shared + Android + iOS + relay); relay deployed. Open: phone checks.
  Phase 3 cosmetics Shop/Locker built ([mockups/cosmetics.md](mockups/cosmetics.md));
  congklak + dice gold + gaple ivory + balok candy apply in play; relay deployed.
  Remaining mesh skins apply in play 2026-12-12 (ludo clay, ular batik, kapal pinisi,
  werewolf dusk) on Android and iOS via shared Cosmetics helpers. Peer seat skins for
  Ludo pawns (classic/clay) and Balok pieces (classic/candy) apply from wire cosmetics
  2026-12-13; board/dice skins stay local. Open: phone checks. Phase 4 ranked play built ([mockups/ranked.md](mockups/ranked.md)):
  Casual/Ranked on Create and Find a match, result line, ranks from Progress. Season
  rewards (2026-12-12): UTC quarters, gold frame and Top 100 title for the global top
  100 of any game when the quarter closes. Relay code, including ranked and season
  rewards, deployed 2026-12-12. Watch an ad on Progress grants 10 stars, 3 times a day,
  and Remove ads buyers can still watch it (stars only after the ad plays). Relay
  deployed with that daily cap (`5ab1d2b`). Open: phone checks. Plus paywall card is on
  the Shop screen (Android + iOS, 2026-12-12, [mockups/plus.md](mockups/plus.md)):
  monthly or yearly, 100 ★ per month, Remove ads stays on sale. Client Subscribe / price / Restore
  wired 2026-12-13 (Play Billing SUBS + StoreKit 2); muted until the store returns a
  price; the card does not show "You're on Plus" from a local receipt. Terms pages are
  in the site (`/ketentuan/`, `/en/terms/`), live since 2026-12-13.
  **Plus in the stores:** monthly Rp19.000 and yearly Rp149.000, sold in every country. Play
  base plans are active and RTDN is linked and tested. Both Apple subscriptions are in
  review with 1.0.15, and Apple's production and sandbox notifications point to the relay.
  Setup details and the checklist are in [store.md](store.md). Open: a real test purchase and
  Restore on each phone (Apple sandbox tester on the iPhone, Play license tester on the
  Pixel). The Play purchase also proves the access of
  `krida-play-billing@pamer-studio.iam.gserviceaccount.com`, last seen as `INVITED`.
  Merch orders are closed (2026-12-15) with the legal check still open; finish it before weekly
  tournament merch prizes ship. **Cups** mockup approved 2026-12-13
  ([mockups/tournaments.md](mockups/tournaments.md)); hub through results,
  Swiss/bracket advance, weekly prizes and weekly prize-point ledger are in.
  Cup rules pages EN/ID are in; [Merch redemption](merch.md) built for Google and Apple accounts (web + relay).
  Apple Services ID `com.ardeman.krida.web` set up 2026-12-14. Open: live checks, legal review and IARC. Revised join flow
  (home strip, local times, steps, phone reminders, Plus at 20.00
  WIB) is in on both platforms (2026-12-13); Android reminders use inexact alarms, so
  they can land a few minutes late in Doze and are re-added when the app opens after a
  reboot.
- **Balok** (8×8 block puzzle): shared rules, the this-phone screen, and nearby / online
  rooms are in on Android and iOS (2026-12-07, [mockups/balok.md](mockups/balok.md)).
  The relay allows `balok` rooms of 2–4. Line clear is a 3D shatter on the voxel board
  (shared `BalokShatter`, Filament / RealityKit; gold flash + **+8** stay overlay). iOS
  Simulator demo (`-openBalok -demoBalokShatter`) saw the blast 2026-12-10; same demo
  launched on the physical iPhone 17 (install + `-demoBalokShatter`). Open: confirm the
  clear on that phone, and Android on the Pixel.
- **Portrait optional** (decision 2026-11-30, mockup approved): Android + iOS 2026-11-30 —
  free rotation, congklak/gaple lock landscape (+ stage turn fallback), tall menu/rooms and
  Ludo HUD ([mockups/portrait.md](mockups/portrait.md)). Ular tangga / perang kapal /
  werewolf tall HUDs (seats under header, controls at bottom) 2026-12-03. Checked all
  seven game layouts on the iPhone Duo simulator (iOS 27.2, cover and inner) 2026-12-15.
  Fixed Werewolf’s seat 1 badge overlapping “Election” and verified both the portrait
  cover and unfolded inner display with five players (`-openWerewolf`, day 1, role
  dialog visible). On 2026-12-15, checked seven boards, menus and multiplayer UI
  with local fixtures on iPhone 17, Duo (both screens), iPad Pro 11″ and Android 10
  emulators (Pixel 9, Fold inner, separate cover profile, 10″ tablet).
  - Fixed the portrait reaction picker and bubble placement in Ludo, Ular Tangga,
    Perang Kapal and Werewolf. Checked all four on iPhone 17, Duo cover and iPad.
  - Fixed unbounded nested scrolling in the Android host lobby, Create Room and
    profile. The avatar editor stacks the cards in portrait and shows the shape
    and colour grids. Checked the four Android sizes with local test accounts.
  - Fixed Filament teardown by releasing renderables before their custom material
    instances. Checked the animated finale and menu return, Werewolf and Balok.
    Emulators need OpenGL ES 3.0 or higher as declared in the app manifest.
  - Still open on hardware: live multiplayer, current Android and hinge transitions.
- **Werewolf** (sixth game): shared, Android, iOS and relay capacity (MAX_PLAYERS 8 /
  7 guests) done 2026-11-16 ([mockups/werewolf.md](mockups/werewolf.md)). LAN (Wi‑Fi) +
  Online + **This phone** vs computers (and quick-match “Play with computers”) wired
  2026-11-16; 5–8 seats, bots, Kepala desa. Builds. iOS Simulator smoke
  (`WerewolfSmokeTests`, host + 4 computers via `-openWerewolf`) passed 2026-11-16.
  Next: real phone checks (This phone / Play with computers, then multi-phone). **Claim
  chips** for discussion wired 2026-11-16 (shared `claim` message + Android/iOS UI).
  Phase VO + SFX (Night / Dawn / Day / Vote / Election / win / you died) wired 2026-11-16.
  Host leave confirm (lobby + mid-game, all linked games, Android + iOS) wired 2026-11-16.
  Device checks 2026-11-16: Pixel XL lobby + mid-game Leave room? dialog OK; iOS Simulator
  vs computers OK (BotNames + BotFace, claim chips/feed with seat numbers, Play again,
  Night→Dawn→Election→Discussion). Physical iPhone install + launch OK; host-leave there
  not driven end-to-end (Device Hub kept sticking on the simulator). Pushing relay to
  `main` may blip sockets; mid-game rooms should resume within the reconnect grace
  (2026-12-13: host link-down reconcile + `smoke:resume`).
  **Village board (approved 2026-12-03, `1A 2A 3A 4A`):** persistent voxel villager ring;
  Night + Dawn + Lynch + win pose; auto-skip after one Skip —
  [mockups/werewolf-village.md](mockups/werewolf-village.md). Android + iOS done
  2026-12-03 (`WerewolfVillage` shared meshes; Filament / RealityKit centre panel;
  Skip once → auto-skip). iOS Simulator smoke saw Dawn ring + Skip (2026-12-03); tall
  layout keeps a min ring band above scrolling claims. Open: device checks (Pixel +
  iPhone).
  **Village v2** (2026-12-07): campfire clearing, detailed chibis, sleep / claim / vote /
  grave / win motions in shared `WerewolfVillageAnimator`. iOS Simulator saw day, Dawn grave
  and night (sleepers, Zzz, moon, stars, eyes). Open: Android look on a device (Filament
  path only built), claim-turn and lynch-walk seen on a phone.
  Menu card is the baked village (`card-preview-werewolf`), like the other games.
  **Board seat indicators** (2026-12-10): seat strip removed; compact nameplates above each
  villager on Android + iOS. Night/vote/hunter picks tap those nameplates (bottom chip row
  gone); made slimmer 2026-12-24 (see "Werewolf screen tidied" above). Open: confirm on phone that peeks/votes via board chips feel right at 5–8 seats.
  **Dawn / death once** (2026-12-10): pending bodies until dawn/lynch beat; dawn plays on
  first post-night step (hunter/election/discuss) so election does not re-kill; dawn VO once.
- **What’s New after update:** once-per-marketing-version home card done 2026-11-16
  (Android + iOS; dismiss stores seen marketing version).
- **Seat link dots (all linked games):** 4-dot quality cue under each seat tile (decisions,
  2026-11-16). Built 2026-12-03: shared `LinkQuality` + session `ping`/`pong` RTT,
  `LinkDots` on Android and iOS for every linked game (congklak pills too). Dim for
  local/bot/unknown; host measures each guest, guest measures the host link. Open: device
  check in a Nearby or Online room.
- **Perang kapal** (fourth game): shared, Android and iOS done 2026-11-12
  ([mockups/perang-kapal.md](mockups/perang-kapal.md)); both build, nothing played on a
  device yet. Reworked the same day on the owner's notes (voxel ships, tap/drag placement,
  tap to turn, large radar with a small ocean, two people on one phone). Next: phone checks
  (this phone vs computer first: drag and tap ships from the tray, turn one, Ready, fire,
  hit pegs on ships, the ring on the last shot, result card; then two people on one phone
  with the pass cover; then nearby and online, iPhone ↔ Pixel, both languages and themes).
- **Gaple** (fifth game): rules picked by the owner 2026-11-12 (2–4 seats with partners
  across, balak enam opens, pass when no tile fits). Match to 250 is default on
  (2026-12-19). Mockup approved
  ([mockups/gaple.md](mockups/gaple.md)). Shared rules, board layout, bots, turn-timeout
  move and tests done; relay allows `gaple/2`–`/4` (deploys with the next relay push).
  Android on this phone is done: you against 1–3 computers, partners with 4 seats,
  shared table meshes (`GapleScene.kt`). Android nearby (Bluetooth, Wi‑Fi) and online rooms
  are wired (host, join, computers in empty seats, online create with 2–4 seats and partners,
  quick match without partners); builds, not played on a device yet. iOS matches it: this phone
  (same screen, table and menu card) plus nearby and online rooms (host, join, computers in
  empty seats, 2–4 seat online rooms, partners, quick match); builds, not played on a device
  yet. Next: phone checks (vs computer, then nearby/online iPhone ↔ Pixel). The "Pas!" voice line plays when a seat passes (recorded 2026-11-12).
  End rings light on a dual-fit pick; no camera zoom (2026-11-14).
  Android hand tap (2026-12-18): a tap on a playable tile was ignored because the
  hand handler kept the turn from before it was yours. Fixed; Pixel_XL emulator
  played the tapped tile. Shipped on Play as 1.0.17 versionCode 20. iPhone was not
  released again. Still check on a real phone.
- **Gaple pass-and-play** (owner, 2026-11-19; asked for by a TesBareng tester): built
  2026-11-22 on Android and iOS. On this phone seats 2–4 now cycle person → computer → empty
  (any mix, at least two seats), people are "Player 1…4", and a "Pass the phone to …" cover
  (shared `PassCover`, also used by perang kapal) goes up whenever another person on the
  phone has to play; the turn timer waits behind it. Computers' turns keep the last
  holder's hand on screen. Both build. iOS Simulator check 2026-11-22: two people (cover
  each way, the timer waits behind it) and two people + a computer (timeout autoplay,
  computer turn, cover back) OK. Pixel_XL emulator 2026-11-22, in Indonesian: same two
  tables OK, plus seat cycling and the play-card text, and a cover at the deal when
  Player 2 opens. Not yet on a real phone, nor a full round to the result card.
- **Turn timer in every game** (owner, 2026-11-12): every turn gets a countdown, and at 0 the
  phone moves for the player. Ludo and ular tangga have it (roll timer; ludo also a 15 s
  pick timer, not checked on a device yet), gaple and congklak
  (15 s; congklak plays the easy computer's pick) too. Perang kapal has a 60 s placement
  timer and a 15 s firing timer with auto-play (2026-11-12, both platforms build, not checked
  on a device). Congklak's timer is checked vs computer on
  the iOS simulator and a Pixel XL (plus pass-and-play on iOS), not yet in nearby/online rooms.
- Offline LAN (README roadmap 6): coded under Nearby (Bluetooth | Wi‑Fi control, default
  Bluetooth; decision in `docs/decisions.md`). Android and iOS host/guest transports,
  play-card Link control, join/lobby copy. iOS dual-simulator e2e passes
  (`node scripts/test-ios-lan.mjs`, 2026-11-12). Android dual-emulator and
  Android↔iOS scripts are in (`scripts/test-android-lan.mjs`,
  `scripts/test-cross-lan.mjs`; TCP via `adb forward` because emulator NSD is unreliable).
  Local AVDs (2026-11-12): **Pixel_XL** = API 29 google_apis (stable); **Pixel_9a** =
  Android 16 / API 36 Play Store + `pixel_9a` skin (recreated after a broken `target` that
  showed as API 0 in Device Manager). Dual-AVD / long CLI cold boots overheat this Mac —
  prefer Device Manager and one AVD. Pixel_9a bootlooped on 2026-11-12 because of gesture
  navigation (SurfaceFlinger `RegionSampling` abort on emulator 37.2.13, any GPU mode); it
  is fixed by keeping it on 3-button navigation, not by wiping or GPU flags (commands in
  `.cursor/rules/android-emulators.mdc`). Open: phone LAN checks (same Wi‑Fi and hotspot,
  Android ↔ iOS, leave/rejoin);
  dual-emu / cross only if the Mac can hold two AVDs without thrashing.
- Online step 10b, friends list: relay, web, Android and iOS are built and live
  (`docs/mockups/friends.md`); phone checks open (add/remove by code and `/f/`, both
  themes and languages).
- Online step 10c-1, in-app invites (`docs/mockups/invites.md`): the relay, Android and
  iOS are built and the relay is deployed. Next: check on two signed-in phones (invite from
  each side, Not now, Join, the 2-minute expiry).
- Online step 10c-2, iPhone invite notifications: code done (relay `src/push.ts`, iOS
  `Account/Push.swift`), deployed, and passing end to end on a simulator with real sandbox
  APNs (`node scripts/test-ios-invite-push.mjs`, 2026-11-12). Still open: the same on the
  real iPhone (allow notifications, get invited with the app closed and in the background,
  tap to join; sign out and confirm no notification comes), and production APNs with a
  TestFlight build. Android's in-app invite card has not been checked on a phone; iOS had
  a bug there (the inbox closed after the Account screen was opened), fixed 2026-11-12.
- Online step 10d, name and avatar: coded and deployed (relay + privacy, 2026-11-12).
  Open: phone checks (edit profile, friends/invites, seats; Google + Apple; both themes
  and languages).
- In-game avatars (2026-11-12): multi-device players with an account show their avatar on
  the player tiles in every game (ringed in the seat colour; Ular Tangga in the tile's
  corner, Congklak in the pills) and on the Ludo and Ular Tangga result lists. Builds on
  both platforms; not yet seen in a real two-phone match.
- Step 10a (sign-in) is live on the relay and checked on the iPhone. Still open: the Pixel
  check.

## Device checks the owner hasn't done yet

Short two-phone checklist for every game, riskiest first (Indonesian):
[device-checklist.md](device-checklist.md).

Real users will try online play first; don't push for these, ask whether feedback came in.

- Online: iOS ↔ Android room, rejoin (steps 4–5), public Create/Join and quick match,
  tapping a share link on both phones, emotes in a running game.
- Nearby: iPhone ↔ Pixel ular tangga room checked 2026-11-11 (Pixel joined iPhone host
  lobby over BLE after the `room` characteristic fix).
- Ludo: iPhone and Pixel (menu, this phone, nearby, online). Android and iOS are wired; not checked on a device.
- iPhone: seat tiles and rule hint lines, loading screen, play card, ular tangga board.
- Audio: SFX, voice-over and music not yet listened to by the owner. New lines 2026-11-12:
  ular tangga dice-off ("Throw the die to set the playing order") and perang kapal placement
  ("Drag ships onto your ocean"). The same dice-off now opens ludo, congklak, perang kapal
  and balok (2026-12-07); not checked on a device. Die faces 1–6 (Satu!…Enam! / One!…Six!) spoken after each
  throw on ular tangga and ludo (2026-11-14). Perang kapal: miss / hit / sunk SFX + VO,
  then your/their turn; win/lose at the end (2026-11-14). New lines 2026-12-10: werewolf intro,
  night wake calls (wolves, seer, doctor, witch while alive), vote result, new village head,
  hunter and successor; gaple domino / blocked round, your turn, win/lose; balok line clear,
  combo, no room, your turn, win/lose; "throw the die" and "roll again" on the congklak,
  perang kapal and balok dice card. New SFX the same day: werewolf vote, lynch fire, dawn fall,
  hunter shot, village-head bell, seer peek; balok place / shatter / out; gaple domino clack and
  round shuffle; die clack on the dice card. Music per game and werewolf night / day / vote
  loops with crossfade and a dip under voice lines (2026-12-10); check the store download size
  stays under 15 MB with the extra ~5 MB of audio.
- Gameplay camera zoom removed on ular tangga, ludo, gaple and congklak (2026-11-14);
  boards stay on the whole-board / whole-table view.
- Bilingual: check both languages on the devices.
- Account: iPhone checked 2026-11-11 (Google sign-in and sign out, Apple sign-in and delete
  account). Pixel: sign in with Google, sign out, delete account still open.
- Friends (Android and iPhone): add by code and by link, remove, the errors, both themes
  and languages. Web `/f/` and AASA are live.

## Release setup

- **Current release: 1.0.20** (2026-12-19). Seat avatars stay visible, and with partners
  the winning Gaple team scores both teams' leftover pips. Play: versionCode 23, production
  completed. App Store: build 24 is on sale (READY_FOR_SALE, 2026-12-20).
  App Store 1.0.19 (build 23) was withdrawn while waiting for review, so the App Store goes
  from 1.0.17 to 1.0.20. Play 1.0.19 (versionCode 22) was already public. Not checked on a
  real phone. Notes for every version are in [changelog.md](changelog.md).
- **Path (owner, 2026-11-13):** both stores go straight to production (no TestFlight goal;
  Play closed testing ended with production access, 2026-12-14). Public pages:
  `https://apps.apple.com/app/id6832093929` and
  `https://play.google.com/store/apps/details?id=com.ardeman.krida`.
  Relay and web deployed (`6d907fa`, 2026-12-14); `GET /v1/testers` called (HTTP 200)
  to freeze Founding Tester membership. Direct store links replace closed testing instructions. The home page links to
  the tester page (`/uji/`, `/en/test/`), invite page (`/ajak/`, `/en/invite/`), and
  sign-in (`/masuk/`, `/en/login/`), adapted from Bilah Aksara's tester ledger in Krida
  clay cards: an email and password, your own reports, 1 point and a listed name only
  after a report passes, and one invite code (`KR-…`) that adds no points. Masuk/sandi
  follow Bilah's forgot-in-card + account helper; tester rate limits sit in D1
  (`uji_rate_limits`); staff review/role need email step-up + `uji_admin_audit`;
  `uji_ui` hint cookie avoids guest flash. iPhone stays the public App Store. Points
  buy in-game rewards only (see Tester point redemption above); cash referral stays later. The owner signs in
  with `OWNER_PASSWORD` (`wrangler secret put` in `relay/`, email `mail@ardeman.com`).
  Relay has `send_email` for `uji@krida.ardeman.com`. `krida.ardeman.com` is a
  Cloudflare Email Sending subdomain (2026-12-14: `cf-bounce` MX/SPF/DKIM and DMARC
  `p=reject` on the subdomain; Zoho MX on `ardeman.com` untouched); destination
  `mail@ardeman.com` is verified. Without that subdomain, sends were accepted but never
  arrived. A relay deploy may blip
  sockets; mid-game should resume within grace.
- **Submitting Plus to Apple:** the API refuses first subscriptions
  (`FIRST_SUBSCRIPTION_MUST_BE_SUBMITTED_ON_VERSION`), so use the website and put the app
  version, both subscriptions and the group in one draft. Cancelling an app submission also
  takes the subscriptions out of review; add them again.
- **iOS export:** use the Xcode account. The App Store Connect API key can't cloud-sign
  (`Cloud signing permission error`); it does work for upload and submission.
- **Download size (budget 15 MB):** 1.0.14 downloads at 15.4 MB on recent iPhones (App Store
  Connect; 25.9 MB installed, which is the kind of number the App Store page shows) and
  about 14.8 MB on arm64 Android. After 1.0.14 the music moved to HE-AAC 48 kbps and the
  menu card pictures to WebP (2026-12-15): about 13.5 MB and 12.7 MB expected. Open: listen
  to a music loop restart on both phones before release, then measure the next build. 1.0.22
  first measured 15.2 MB on iPhone 17 (Xcode thinning report) and 14.2 MB on arm64 Android; voice
  lines at 40 kbps saved 0.8 MB but sounded broken on the owner's iPhone (2026-12-25), so they stay
  at 64 kbps. More to save: the iOS app icon renditions (about 2.7 MB per device in 1.0.11).
- **Google Play rules for 2027** (checked against Google's help pages 2026-12-15):
  - **Open, by 2027-01-27:** fill in the precise-location declaration (owner, Play Console;
    text in [store.md](store.md)). The location button rule only covers target API 37+.
  - [Memory and code optimization](https://support.google.com/googleplay/android-developer/answer/18852573),
    from 2027-02-15: the 25% code rule covers games over 50 MB of DEX; Krida has about 8 MB
    and R8 covers about 95%. Memory was 157 MB in congklak and 149 MB in the background
    (debug build, Android 10 emulator) against the tightest game limits of 2.25 GB and 2 GB.
    Bitmap memory (200 MB in the background) is not measured. Google judges player data:
    look at Memory in Android vitals.
  - [Zero-tap sign-in](https://support.google.com/googleplay/android-developer/answer/17492799)
    (Restore Credentials), from April 2027: games are out of scope for now; Google plans
    guidance for games in 2027, so check again.
  - Before moving to target API 37: check the Local Network permission (Wi‑Fi rooms) and the
    date Google requires API 37. Neither is confirmed from an official page yet.
- Check the card counters on a phone: "2–4 players · N online" on one line and "N played"
  beside the tagline, in both languages and on the narrowest card.
- Play app signing SHA-256 added to `web/public/.well-known/assetlinks.json` (2026-11-14;
  keep upload + debug fingerprints too). Live.
- **Past App Review rejections:** 2.1 (Sign-in required was ticked with no credentials; keep
  it unticked, sign-in is optional), 5.1.2 (ATT must be asked, after UMP) and 2.1(b) (the
  `hapus_iklan` purchase must be submitted with the version). Review-notes template in
  [store.md](store.md).
- Store listing copy in `docs/store.md` updated for all five games (2026-11-13). Graphics:
  editor + decks in `../project-pamerstudio-node/store-screenshots/` (phone, 7″/10″,
  iPhone/iPad, FG, App Store header/search creatives); older refs under `docs/brand/store/`.
- **AdMob apps linked to the stores:** done. Both Krida apps show **Ready**, "Ad serving enabled",
  with their store pages linked (checked 2026-12-31).
- **Android release ads (2026-11-14):** packaging OK (`scripts/verify-android-release-ads.sh`;
  real ids, `AD_ID`, R8). AdMob UMP **Krida EU consent** published (both Krida apps,
  privacy URL `https://krida.ardeman.com/privasi/`). Closed testing – Alpha **1.0.2 /
  versionCode 3** published. Debug build: Google test banner OK on Pixel XL. Release /
  closed install: production banner can fill on Pixel (TikTok Shop seen 2026-11-14) after
  an initial `Ad failed to load : 3` (NO_FILL).
  Interstitial when leaving a game (HUD back or result Menu) and on Play again /
  next Gaple round against computers, when ready (Android + iOS, 2026-11-14).
  Interstitial plays immediately (no confirm gate); rewarded still uses a
  **Remove ads** gate (can't overlay AdMob creatives) — see `docs/decisions.md`.
  Play product `hapus_iklan` is active (2026-11-14). Account **License testing** is set to
  Google Groups `google-tester-indonesia@googlegroups.com` with `RESPOND_NORMALLY`;
  anyone outside it pays real money.
- Once online play ships, prefer `workflow_dispatch` for risky relay releases when many
  lobbies are busy (sockets may still blip; mid-game resumes within grace).

## Deferred game ideas

- Congklak: rounds with "hangus" (burned holes) and a simultaneous start, both from the
  traditional game; bring them up when planning congklak work.
- Ular tangga: a game list at launch, then the mode screen with a game switcher on the left
  card.
