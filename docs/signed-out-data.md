# Data of players without an account

Everything to publish when the apps start reporting players without an account (`POST /v1/install`,
[protocol.md](protocol.md)). The reports are on in 1.0.26 (`SIGNED_OUT_REPORTS` /
`signedOutReports` in `InstallReport`). The privacy pages describe it and take the
release day as their date. Written 2026-12-30 from the code as it is.

## Consent in the EU and UK

- **EU:** the [EDPB guidelines 2/2023](https://www.edpb.europa.eu/system/files/2024-10/edpb_guidelines_202302_technical_scope_art_53_eprivacydirective_v2_en_0.pdf)
  (paragraphs 44, 53 and 63) put an id that an app stores on the phone and sends to a server under Article 5(3) of the
  ePrivacy Directive. That needs consent unless an exemption applies; the guidelines don't discuss exemptions.
- **UK:** since 2026 there is an exception for statistics, but [summaries of the ICO guidance](https://www.hunton.com/privacy-and-cybersecurity-law-blog/uk-ico-publishes-guidance-on-storage-and-access-technologies)
  limit it to statistics as the only purpose, with a free and simple way to object. A list of single
  installs is hard to call statistics, and the app has no switch to object. The ICO page itself could not be
  read automatically; read it in a browser before relying on this.
- **Decided (owner, 2026-12-30): ask first there.** Built in both apps, behind the same switch. A player without
  an account in the EU, EEA, UK or Switzerland gets a card on the menu; until "I agree" no id is made and
  nothing is sent. "No thanks", Back or a tap outside all mean no, and it isn't asked again. Settings →
  Usage data opens the card again; changing to no deletes the row on the relay. Elsewhere nobody is asked.
- **Who is asked** (`UsageConsent` in `shared/`): any of the phone's region, its time zone and, on Android, the mobile
  network or SIM country points there, or the phone names no country. iOS gives apps no network country.
- **Age first** (owner, 2026-12-30): in some EU countries a player needs a parent's consent up to 16, so the card first
  asks "Under 16" or "16 or over", with 16 for every country. Under 16 counts as no and the consent question isn't
  shown. The age itself is neither kept nor sent. Elsewhere no age is asked.

All of this is a reading by the agent, not legal advice.

Rows are deleted 90 days after the app was last used (owner, 2026-12-30; `INSTALL_TTL_MS` in the relay).

## Privacy pages

The texts are in `web/src/pages/privasi.astro` and `en/privacy.astro` since 2026-12-31 and name 1.0.25 as the last
version that sends nothing. The date at the top is 1 January 2027, the day 1.0.26 was sent to the stores.

## Google Play: Data safety

Send it for review with the release. All rows: collected, **not** shared, not ephemeral, **required** ("optional"
needs a choice for every user in every region, and only players in Europe get one). An id that names no one still has to be declared.

| Data type | What it is here | Purposes |
|---|---|---|
| Device or other IDs | The random id, one per installed app | Analytics |
| App activity → Other actions | Finished matches per game (Google puts gameplay here) | Analytics |
| App info and performance → Other app performance data | Phone model, OS and app version; Google's page names no place for these | Analytics; App functionality |

The first two types are declared already for ads and online rooms: keep those answers and add these purposes.
Deletion requests: the answer stays **Yes** because of accounts. Someone without an account can sign in, withdraw consent (Europe only) or wait
90 days; Google's page seems to accept automatic
deletion within 90 days of collecting as well (read through a summary; check it in the Console). Ours counts from the
last use, so a phone in use stays longer: don't rely on that option.

Source: [Google's Data safety page](https://support.google.com/googleplay/android-developer/answer/10787469).

## App Store Connect: App Privacy

Publish on release day: the last button goes live at once. None of it is used for tracking.

| Data | What it is here | Purposes |
|---|---|---|
| Identifiers → Device ID | The random id, one per installed app | Analytics |
| Usage Data → Product Interaction | Finished matches per game | Analytics |
| Other Data → Other Data Types | Phone model, OS and app version | Analytics, App Functionality |

Answer **linked to the user**. Apple calls data linked when it hangs on an account, device or other detail, and each row
here belongs to one installed app; "not linked" would need the id removed first. Apple's page doesn't
mention an id made per install, so this is the careful reading.

Source: [Apple's App privacy details](https://developer.apple.com/app-store/app-privacy-details/).

## Release day

1. The switches are on (2026-12-31). Still open: a check on real phones (signed out, sign in, sign out, and the
   card with the region set to Germany). The owner asked to send 1.0.26 without waiting for that check (2027-01-01).
2. Play Data safety was updated and sent with 1.0.26 on 2027-01-01. Publish the App Store answers when it goes on sale.
3. Both privacy pages use 1 January 2027 and go live with the push of that release.
