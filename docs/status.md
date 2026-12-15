# Status and open work

What is still open outside the online plan (`docs/online.md` has its own steps). Update this
file in the same commit when an item is done or a new one comes up. Last updated 2026-12-15.

## Next

- **Krida Partner (2026-12-14):** 20% on the first purchase and 5% on up to three
  renewals of an initial monthly plan. Relay with Partner and manual withdrawals is
  deployed (2026-12-14). `PARTNER_PAYOUT_KEY` is set in the relay (2026-12-14); the
  owner keeps it in a password manager. Replacing the key without migrating encrypted
  data makes outstanding destinations and receipts unreadable. Open: confirm owner
  email step-up in production, production order reconciliation and refund
  notifications; verify the renewal sequence against store records after a real
  purchase. The owner enters net IDR in the Partner order queue after 30 days. Legal
  and tax review follows later ([decisions.md](decisions.md)).

- **Public launch of /uji/, /ajak/ and /merch/ (2026-12-14):** tester guards built
  (legacy password takeover closed, flood limits, rename log and cap, reject-all, hide a
  public name, Settings page) and weekly merch guards built (8-player field, 14-day
  accounts, one phone/address per account, shared-IP flags and ship/cancel on `/uji/`).
  Merch orders opened 2026-12-14 (`MERCH_ENABLED`); legal review and IARC still open.
- **Tester point redemption (2026-12-14):** relay and site deployed 2026-12-14; the
  game's link row ships with the next app release
  ([decisions.md](decisions.md)). Account → Link tester account shows an 8-character code
  (10 minutes, single use); the tester enters it in the Tukar poin card on `/uji/`
  (`relay/src/uji-redeem.ts`, `uji_links`, `uji_link_codes`, `uji_redemptions`). Balance
  is verified reports minus the ledger; 50 ★ for 2 points through `progress`, and
  `frame_tester` for 5 points through `cosmetics`. Open: on both phones, link, redeem and check that stars and the frame arrive after a sync;
  a staff unlink (none yet: ask the owner to fix links in D1). Cosmetics sync takes Plus,
  season, cup and tester items from the relay's records since 2026-12-15 (relay
  deployed on push). Still trusted from the phone: star totals and star items, and the looks sent
  to other players in a room. Later: a store-free Plus grant, and merch
  through `prize_points` once merch redemption is open.

- **Google Play (2026-12-14):** production access granted. Recheck monetization setup
  and RTDN. Weekly entry is free and merchandise points are weekly only. Plus prizes
  are digital. Deploy relay and web, check both phones, update IARC and review rules
  before enabling redemption.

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
  `krida_plus_monthly` was created in both stores on 2026-12-13
  with Indonesia pricing of Rp19.000 per month. On 2026-12-14 added Rp149.000 yearly.
  Play base plans `monthly` and `yearly` are **Active** (2026-12-14), and Play RTDN
  is linked to `projects/pamer-studio/topics/krida-play-rtdn` (**Send test notification**
  succeeded, HTTP 200). Apple subscriptions `6846652589`
  and `6846863349` need review screenshots and submission
  with the next app version ([store.md](store.md)). Relay Plus
  notification routes are live (2026-12-13). All four verification secrets are in
  Cloudflare, and the dedicated Krida Plus Relay key authenticated to StoreKit sandbox.
  Play accepted a Krida-only order and subscription grant for
  `krida-play-billing@pamer-studio.iam.gserviceaccount.com` (API state `INVITED`;
  verify against a test purchase). The `pamer-studio` Pub/Sub topic `krida-play-rtdn`
  allows the Google Play notification publisher. Signed webhook validation is live
  (Worker version `44313d3b-d3fb-41fb-9567-95db04c63f74`). Apple Sandbox V2 TEST
  reported SUCCESS. Authenticated Pub/Sub subscription `krida-play-rtdn-push`
  delivered a synthetic test to the Worker (HTTP 204). Play Console hid monetization
  setup and the official RTDN test during production-access review.
  The current debug build is installed on the iPhone 17. Remote launch timed out.
  Next: open Shop on that iPhone with an Apple sandbox tester and verify Subscribe
  and Restore. The Pixel was offline from the Mac; run the Play license test when
  monetization setup is available and the phone is connected. Apple production
  notifications are still unconfigured. Legal check needed before weekly
  tournament merch prizes go live. **Cups** mockup approved 2026-12-13
  ([mockups/tournaments.md](mockups/tournaments.md)); hub through results,
  Swiss/bracket advance, weekly prizes and weekly prize-point ledger are in.
  Cup rules pages EN/ID are in; [Merch redemption](merch.md) built for Google and Apple accounts (web + relay).
  Apple Services ID `com.ardeman.krida.web` set up 2026-12-14. Open: live checks, legal review and IARC. Redemption disabled by default. Revised join flow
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
  gone). Open: confirm on phone that peeks/votes via board chips feel right at 5–8 seats.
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
  across, balak enam opens, pass when no tile fits, one hand decides the winner). Mockup approved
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

- **Path (owner, 2026-11-13):** App Store → production submit (not TestFlight as the goal).
  Play → closed testing first, then production later. **App Store 1.0.4 is public**
  (2026-11-16, `https://apps.apple.com/app/id6832093929`). Landing page hero links there;
  Relay and web deployed (`6d907fa`, 2026-12-14); `GET /v1/testers` called (HTTP 200)
  to freeze Founding Tester membership. Direct store links replace closed testing instructions. The home page links to
  the tester page (`/uji/`, `/en/test/`), invite page (`/ajak/`, `/en/invite/`), and
  sign-in (`/masuk/`, `/en/login/`), adapted from Bilah Aksara's tester ledger in Krida
  clay cards: an email and password, your own reports, 1 point and a listed name only
  after a report passes, and one invite code (`KR-…`) that adds 1 point once. Masuk/sandi
  follow Bilah's forgot-in-card + account helper; tester rate limits sit in D1
  (`uji_rate_limits`); staff review/role need email step-up + `uji_admin_audit`;
  `uji_ui` hint cookie avoids guest flash. iPhone stays the public App Store. Points
  are not redeemable; store-unlock / cash referral stays later. The owner signs in
  with `OWNER_PASSWORD` (`wrangler secret put` in `relay/`, email `mail@ardeman.com`).
  Relay has `send_email` for `uji@krida.ardeman.com`. `krida.ardeman.com` is a
  Cloudflare Email Sending subdomain (2026-12-14: `cf-bounce` MX/SPF/DKIM and DMARC
  `p=reject` on the subdomain; Zoho MX on `ardeman.com` untouched); destination
  `mail@ardeman.com` is verified. Without that subdomain, sends were accepted but never
  arrived. A relay deploy may blip
  sockets; mid-game should resume within grace. Verify both store links after the Play launch.
- Play: create the app, upload the AAB to closed testing, the `hapus_iklan` product. Enter
  Data safety from `docs/store.md` (AdMob + online relay rows) when uploading.
  **Apply for production** granted (2026-12-14). **1.0.12 / versionCode 13** AAB built
  (14.8 MB install size), uploaded via Play Developer API, and submitted to **Production**
  (177 countries + rest of world, 2026-12-14); the public Play listing is live the same day
  and the landing marks Android as available. iOS **build 14** uploaded with
  altool (VALID) and App Store version **1.0.12** created with it and both What's New texts
  (2026-12-14). Review screenshots (Shop's Plus card) added to both Plus subscriptions.
  Plus is sold in every country (owner, 2026-12-14): Apple prices equalized from the
  Indonesia price in all 175 territories (US$0.99 / US$7.99), available in new territories,
  both `READY_TO_SUBMIT`; Play base plans priced in all 174 regions plus other regions
  (regions version 2026/01). **1.0.12 (build 14)** submitted for App Review together with
  both Plus subscriptions and the Krida Plus group (2026-12-14, through the website: the API
  refuses first subscriptions with `FIRST_SUBSCRIPTION_MUST_BE_SUBMITTED_ON_VERSION`; add
  the version, each subscription and the group to one draft). Release after approval.
  Production App Store Server Notifications V2 URL set to the relay (2026-12-14).
  **1.0.13** (2026-12-15): the 1.0.12 App Review submission was cancelled (it also took the
  Plus subscriptions out of review) and that version renamed 1.0.13 with build 15, the new
  portrait/landscape screenshots and What's New; resubmitted on the website with both
  subscriptions and the group in one draft (2026-12-15), Waiting for Review. Play: listing images
  replaced (phone, 7", 10", feature graphic, id + en-US) and versionCode 14 rolled out to
  production at 100% (2026-12-15, through the API).
  **1.0.14** (2026-12-15): Play production rollout completed at 100% for versionCode 15.
  Apple build 16 validated and uploaded. Replaced the pending 1.0.13 submission with
  1.0.14, retaining the screenshots and updating both locales. App Store Connect
  confirmed all four items waiting for review (app, Plus group, monthly and yearly
  subscriptions), with automatic release after approval.
- Check the card counters on a phone: "2–4 players · N online" on one line and "N played"
  beside the tagline, in both languages and on the narrowest card.
- Play app signing SHA-256 added to `web/public/.well-known/assetlinks.json` (2026-11-14;
  keep upload + debug fingerprints too). Live after the next web deploy.
- App Store version **1.0** (build **1**): rejected 2026-11-14 for guideline **2.1**
  (demo account / Sign-in required checked with empty credentials). Fixed same day:
  unchecked Sign-in required, Notes + Reply that sign-in is optional (Apple/Google for
  friends only; no username/password), resubmitted → **Waiting for Review**. Listing
  (id+en, no Android per 2.3.10), age 4+, Games/Board, free, worldwide, App Privacy from
  `docs/store.md`. Review-notes template in `docs/store.md`. IAP `hapus_iklan` with the
  version.
- Store listing copy in `docs/store.md` updated for all five games (2026-11-13). Graphics:
  editor + decks in `../project-pamerstudio-node/store-screenshots/` (phone, 7″/10″,
  iPhone/iPad, FG, App Store header/search creatives); older refs under `docs/brand/store/`.
- Link the AdMob apps to the store listings after publishing (needs a **public** Play page).
  iOS (AdMob app `~9588102946`): store link found App Store 1.0.4, but verify failed
  2026-11-16 — AdMob crawls `sellerUrl` `https://krida.ardeman.com/app-ads.txt`, which
  404'd. File added at `web/public/app-ads.txt` (same line as `ardeman.com/app-ads.txt`:
  `google.com, pub-4887874546732768, DIRECT, f08c47fec0942fa0`). After deploy to main:
  open that URL (plain text, not the 404 page), then AdMob **Check for updates**.
- **Android release ads (2026-11-14):** packaging OK (`scripts/verify-android-release-ads.sh`;
  real ids, `AD_ID`, R8). AdMob UMP **Krida EU consent** published (both Krida apps,
  privacy URL `https://krida.ardeman.com/privasi/`). Closed testing – Alpha **1.0.2 /
  versionCode 3** published. Debug build: Google test banner OK on Pixel XL. Release /
  closed install: production banner can fill on Pixel (TikTok Shop seen 2026-11-14) after
  an initial `Ad failed to load : 3` (NO_FILL). AdMob **Apps to confirm** shows
  `com.ardeman.krida` (**Setup incomplete**, 136 requests / 7d). **Finish setup** → add to
  existing Krida Android (`~5902194713`); do **not** create a second AdMob app.
  **Link to Google Play** still returns “Couldn't find any matching Google Play apps”
  (closed tracks aren’t publicly searchable; store URL 404). **Continue** stays disabled
  until Play links. Next: promote **1.0.2** to Play **production**, then retry Finish
  setup / Link to Play.   Closed **1.0.3 / versionCode 4** AAB for Alpha (interstitial every finish + Remove-ads gate). AAB: `~/Desktop/krida-1.0.3-release.aab`.
  Interstitial when leaving a game (HUD back or result Menu) and on Play again /
  next Gaple round against computers, when ready (Android + iOS, 2026-11-14).
  Interstitial plays immediately (no confirm gate); rewarded still uses a
  **Remove ads** gate (can't overlay AdMob creatives) — see `docs/decisions.md`.
  Remove-ads button and gate no longer wait for a loaded price string (closed
  testers). Play product
  `hapus_iklan` is active (1 purchase option, 2026-11-14). Account **License
  testing** set to Google Groups `google-tester-indonesia@googlegroups.com`
  with `RESPOND_NORMALLY` (2026-11-14; replaced Email lists selection). Real
  money still works for opted-in closed testers on a Play install without that.
  **1.0.4 / versionCode 5** (2026-11-14): quit interstitial (no gate), in-app
  update check, larger gaple board with voxel hand on the rim. AAB:
  `~/Desktop/krida-1.0.4-release.aab` — Play closed testing **sent for review**
  (5 / 1.0.4). App Store **1.0.4** rejected 2026-11-15 (**5.1.2** ATT + **2.1(b)**
  IAP). Fixed and resubmitted 2026-11-15: ATT after UMP (`47c12f9`), IPA **build 6**,
  App Privacy Device ID tracking published, Review Notes + `usesIdfa`, encryption
  exempt. Cancelled the version-only queue, then one submission with **1.0.4** +
  **`hapus_iklan`**. **Live on the App Store** 2026-11-16 (track id `6832093929`).
  **1.0.5 / versionCode 6** (2026-11-17): Werewolf + claim chips (and related polish).
  AAB: `~/Desktop/krida-1.0.5-release.aab` — Play closed testing **sent for review**
  (6 / 1.0.5). Details in `docs/store.md`.
  **1.0.6 / versionCode 7 / iOS build 8** (2026-11-19): gaple fixes (both-ends tile plays at
  once, hand stays on screen on wide phones, clearer turn labels). iOS build 8 uploaded to
  App Store Connect (needs a 1.0.6 version + submit). AAB: `~/Desktop/krida-1.0.6-release.aab`
  uploaded to Play closed testing (alpha, `7 (1.0.6)`, completed) through the Play
  Developer API with gcloud ADC, quota project `pamer-studio`. Export used the Xcode account: the ASC API key
  can't cloud-sign (`Cloud signing permission error`).
  App Store **1.0.6 (build 8)** submitted 2026-11-19 through the ASC API → **Waiting for
  Review** (release after approval). iOS skipped 1.0.5, so its What's New lists Werewolf + claim
  chips and the gaple fixes; description updated from `docs/store.md` (adds werewolf). The
  in-app What's New card on iOS still shows only the gaple lines. 1.0.6 is live on the App
  Store (Ready for Sale, seen 2026-11-22).
  **1.0.7 / versionCode 8 / iOS build 9** (2026-11-22): gaple pass-and-play (2–4 people on one
  phone) and the battleship/gaple tap-aim fix. AAB `~/Desktop/krida-1.0.7-release.aab`
  uploaded to Play closed testing (alpha, `8 (1.0.7)`, completed) through the API. iOS build 9
  uploaded with altool (IPA exported with the Xcode account); App Store **1.0.7** submitted
  2026-11-22 through the ASC API → **Waiting for Review** (release after approval).
  **1.0.8 / versionCode 9 / iOS build 10** (2026-12-03): portrait/foldable layouts + seat link
  dots (Nearby/Online). Threads closed-tester invite posted first (@mr.ardeman). AAB
  `~/Desktop/krida-1.0.8-release.aab` uploaded to Play closed testing (alpha, `9 (1.0.8)`,
  completed) through the Play Developer API. iOS build 10 uploaded with altool; App Store
  **1.0.8** submitted through the ASC API (release after approval).
  **1.0.9 / versionCode 10 / iOS build 11** (2026-12-07): balok, dice-off for who goes first,
  werewolf village v2, congklak go-again rule chip, battleship difficulty, settings cog and
  notch/island layout fixes. Balok, dice-off and the Android village were not checked on a
  phone before release. AAB `~/Desktop/krida-1.0.9-release.aab` for Play closed testing
  (alpha); iOS build 11 uploaded with altool, App Store **1.0.9** submitted through the ASC
  API (release after approval). Store description adds balok (`docs/store.md`).
  **1.0.9 / versionCode 10 / iOS build 11** (2026-12-07): balok, dice-off for who goes first,
  werewolf village v2, congklak go-again rule chip, battleship difficulty, settings cog and
  notch/island layout fixes. Balok, dice-off and the Android village were not checked on a
  phone before release. AAB `~/Desktop/krida-1.0.9-release.aab` for Play closed testing
  (alpha); iOS build 11 uploaded with altool, App Store **1.0.9** submitted through the ASC
  API (release after approval). Store description adds balok (`docs/store.md`).
  **1.0.10 / versionCode 11 / iOS build 12** (2026-12-10): players online and games played
  on the game cards, smoother pieces and boards, balok shatter, werewolf nameplates, narrator
  and early end of discussion, perang kapal keep-firing rule, Indonesian computer names. AAB
  `~/Desktop/krida-1.0.10-release.aab` uploaded to Play closed testing (alpha, `11 (1.0.10)`,
  completed) through the Play Developer API, **available to testers 2026-12-10** (178 countries).
  iOS build 12 uploaded with altool; App Store
  **1.0.10** submitted for review through the ASC API (2026-12-10), **approved 2026-12-11**
  (release after approval; public within 24 h). Game counters privacy:
  Play Data safety App interactions gained the App functionality purpose (sent for review
  with 1.0.10); the App Store label already covered it (Product Interaction, not linked).
  **1.0.11 / versionCode 12 / iOS build 13** (2026-12-11): per-game music (werewolf follows
  night, day and vote), new sound effects, more voice lines, werewolf seat labels as `name #N`,
  softer balok colours, dice-off header and iOS full-screen ad fixes. AAB
  `~/Desktop/krida-1.0.11-release.aab` uploaded to Play closed testing (alpha, `12 (1.0.11)`,
  completed) through the Play Developer API. iOS build 13 uploaded with altool; App Store
  **1.0.11** submitted for review through the ASC API (waiting for review, release after
  approval). Sizes grew with the audio (res/raw 1.8 → 7.1 MB; AAB 28.5 MB, IPA 21.5 MB):
  check the Play and App Store download sizes against the 15 MB budget.
- Once online play ships, prefer `workflow_dispatch` for risky relay releases when many
  lobbies are busy (sockets may still blip; mid-game resumes within grace).

## Deferred game ideas

- Congklak: rounds with "hangus" (burned holes) and a simultaneous start, both from the
  traditional game; bring them up when planning congklak work.
- Ular tangga: a game list at launch, then the mode screen with a game switcher on the left
  card.
