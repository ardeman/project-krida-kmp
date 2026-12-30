# Data of players without an account

Everything to publish when the apps start reporting players without an account (`POST /v1/install`,
[protocol.md](protocol.md)). **Nothing here is live and the reports are off** (`SIGNED_OUT_REPORTS` /
`signedOutReports` in `InstallReport`). The privacy pages say today that nothing is sent, which is true, so
don't change them before the release that turns it on. Written 2026-12-30 from the code as it is.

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

Set the date at the top to the release day and replace `1.0.XX` with the last version that sends nothing.

**"Singkatnya" / "In short"**, after the line about game counts:

> Kalau kamu main tanpa akun, versi aplikasi setelah 1.0.XX mengirim ID acak, tipe perangkat, dan jumlah
> pertandingan per permainan, supaya kami tahu berapa banyak aplikasi Krida yang dipakai dan apa yang dimainkan.

> If you play without an account, app versions after 1.0.XX send a random ID, your device model and the number of
> matches per game, so we know how many copies of Krida are in use and what is played.

**"Main tanpa akun" / "Playing without an account"**, instead of the whole paragraph:

> Mulai versi setelah 1.0.XX, selama kamu tidak masuk akun, aplikasi mengirim ke relay: ID acak yang dibuat aplikasi
> khusus untuk ini, tipe perangkat, versi sistem operasi, versi aplikasi, dan jumlah pertandingan yang selesai per
> permainan, termasuk yang dimainkan offline. Relay juga menyimpan kapan ID itu pertama dan terakhir terlihat. Kami
> memakainya untuk mengetahui berapa banyak aplikasi Krida yang dipakai, perangkat apa yang perlu didukung, dan permainan
> apa yang dimainkan. Hanya pemilik Krida yang bisa melihatnya, satu baris untuk tiap aplikasi yang terpasang.
>
> Di Uni Eropa, Wilayah Ekonomi Eropa, Inggris Raya, dan Swiss, aplikasi bertanya dulu, dan
> hanya kepada pemain berusia 16 tahun ke atas. Umurmu tidak disimpan atau dikirim. Tanpa persetujuanmu, ID itu tidak
> dibuat dan data ini tidak dikirim. Pilihanmu bisa diubah kapan saja di Pengaturan → Data pemakaian; kalau kamu menarik
> persetujuan, datanya dihapus dari relay.
>
> ID ini bukan ID iklan atau ID bawaan perangkatmu, tidak memuat nama atau kontak, tidak dibagikan, dan tidak dipakai untuk
> iklan. Saat kamu masuk akun, data ini dihapus dari relay dan tidak dihubungkan dengan akunmu. Kalau aplikasi tidak
> dipakai lagi atau dihapus, datanya terhapus 90 hari setelah terakhir terlihat. Cadangan database bisa masih memuatnya
> paling lama 90 hari setelah itu.

> From versions after 1.0.XX, while you are not signed in, the app sends the relay: a random ID the app makes only for
> this, your device model, operating system version, app version, and the number of finished matches per game,
> including ones played offline. The relay also keeps when that ID was first and last seen. We use this to know how
> many copies of Krida are in use, which devices to support, and which games are played. Only Krida's owner can see it, one
> row for each installed app.
>
> In the European Union, the European Economic Area, the United Kingdom and Switzerland, the app asks first, and only
> players aged 16 or over. Your age is not saved or sent. Without your
> consent the ID is not made and this data is not sent. You can change your choice at any time in Settings → Usage data;
> if you withdraw your consent, the data is deleted from the relay.
>
> The ID is not your advertising ID or an ID built into your device, carries no name or contact, is not shared, and is not
> used for ads. When you sign in, this data is deleted from the relay and is not linked to your account. If the
> app is no longer used or is uninstalled, the data is deleted 90 days after it was last seen. Database backups can still
> hold it for at most 90 days after that.

**"Akun" / "Account"**, the sentence about progress without an account:

> Tanpa akun, progres dan kosmetik hanya di perangkat, kecuali jumlah pertandingan yang dijelaskan di Main tanpa akun.

> Guests keep progress and cosmetics only on the device, except the match counts described in Playing without an account.

**"Menghapus data" / "Deleting data"**, the first sentence:

> Tanpa akun, menghapus aplikasi sudah menghapus semua data Krida di perangkatmu; data di relay yang dijelaskan di Main
> tanpa akun terhapus 90 hari setelah terakhir terlihat, atau langsung kalau kamu masuk akun.

> Without an account, uninstalling the app deletes all Krida data on your device; the data on the relay described in
> Playing without an account is deleted 90 days after it was last seen, or at once when you sign in.

Link the section names to `#tanpa-akun` and `#without-account`.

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

1. Turn both switches on, and test on real phones: signed out, sign in, sign out, and the card with the region set to
   Germany.
2. Send the Play form with the release; publish the App Store answers when it goes on sale.
3. Put the texts on both privacy pages, and take "the apps do not send them yet" out of `UsersPage.astro`.
