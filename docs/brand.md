# Brand

Every brand asset is generated from one geometry by `scripts/brand.swift`. Don't edit the
outputs by hand: change the script and run it again from the repo root:

```sh
swift scripts/brand.swift path/to/Baloo2[wght].ttf
```

The font is Baloo 2 (OFL, `github.com/google/fonts/tree/main/ofl/baloo2`). It is only used to
outline the "Krida" letters into paths, so no font ships in the apps or on the web.

## Marks

- **App icon (`docs/brand/icon.svg`):** a cream isometric die on the accent colour. The top
  face has four pips in the four player colours: play together, nearby over BLE or online, up
  to 4 players. The right face has one big wood pip: play alone against the computer. The left
  face shows a voxel K, for Krida.
- **Debug icon:** the same die with a dark DEBUG banner, drawn by `scripts/debug-icon.swift`.
  Debug installs use it so they are not mistaken for the store app.
- **Wordmark (`docs/brand/wordmark.svg`, `wordmark-dark.svg`):** the same die as the app icon,
  followed by "Krida" in Baloo 2 ExtraBold. The die is a little taller than the capitals and
  centred on them. Only the letters change colour between light and dark mode, so the die is
  identical everywhere: icon, favicon and header.
- Use the die alone where space is square or tiny (icons, favicon, avatars). Use the wordmark
  in headers. Don't recolour the die, and don't set "Krida" in plain text where the wordmark fits.
- The spinning loading-screen die extends the three visible logo faces: the K represents five,
  with two wood pips opposite it, and six wood pips sit opposite the single pip. The colored
  four remains on top throughout the spin.

## Palette

| Token | Light | Dark | Use |
|---|---|---|---|
| Aksen | `#C9783A` | `#E39A5C` | Icon background, links, primary actions |
| Latar (backdrop) | radial glow `#F7D7B5` → `#E39A5C` | glow `#3A2A1E` → `#120E0B` | Behind menus, 3D boards and the website: the glow sits top-left (35 %, 25 %) and fades to the edge colour; solid stand-in is the edge colour |
| Krem | `#FFF7EC` | — | Die top, cards on the web |
| Malam | `#1B1612` | — | Dark surfaces (cards are `#2A221C`) |
| Tinta | `#2B211A` | `#F6EADC` | Text, wordmark letters |
| Kayu terang / Kayu / Kayu gelap | `#E3A66B` / `#B8743F` / `#8F552A` | same | Wood: boards, the K and the single pip on the die use Kayu gelap, so they stand out from the accent background |

The apps and the website follow the system's light or dark setting. The 3D boards render on a transparent view, so the backdrop gradient shows around them.

Player colours, seat 1–4: Merah `#D6453D`, Biru `#2F6FD1`, Hijau `#3E9A4F`, Kuning `#F0B429`.

## Where the outputs live

| Platform | Files |
|---|---|
| iOS | `ios/Krida/AppIcon.icon` (Icon Composer document: die and marks as two SVG layers on the accent fill; the system renders Liquid Glass, dark, tinted and the fallback for older iOS). Preview it with Icon Composer or `ictool`. `ios/Krida/Assets.xcassets`: `AccentColor`, `Wordmark` (vector SVG, light and dark) |
| Android | `res/mipmap-anydpi-v26/ic_launcher*.xml` (adaptive and themed icon), `res/drawable/ic_launcher_*.xml`, `res/drawable/krida_wordmark.xml`, `res/values*/brand_colors.xml` |
| Web | `web/public/favicon.svg`, `web/public/apple-touch-icon.png`, `web/src/components/Wordmark.astro`. Share previews: `web/public/og.png` (Indonesian) and `og-en.png` (English), 1200×630, with the full tablet and phone bezels inside the frame, built by `docs/brand/social/build-og.py`. |
