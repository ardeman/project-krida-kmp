#!/usr/bin/env bash
# Rebuilds the emoji avatar pictures (Noto Emoji) for Android, iOS and the site.
# Needs ffmpeg 9+, cwebp and img2webp. The order and indices live in `Avatar.EMOJI` (shared/).
#   still:    github.com/googlefonts/noto-emoji, Apache 2.0
#   animated: googlefonts.github.io/noto-emoji-animation, CC BY 4.0 (resized, 10 frames a second)
set -euo pipefail
cd "$(dirname "$0")/.."
CODES="1f602 1f60e 1f929 1f973 1f61c 1f60d 1f438 1f984 1f47b 1f916 1f525 1f680 1f600 1f607 1f913 1f634 1f920 1f63a 1f405 1f981 1f43c 1f43b 1f98a 1f407 1f412 1f427 1f989 1f422 1f419 1f98b 1f335 1f349 1f35c 26bd 1f3b2 1f451 1f331 1fa81 2b50 1f31b 1f31e 1f338 1f343 2764 1f4a7 1f30b 1f970 1f917 1f914 1f60c 1f622 1f62d 1f631 1f621 1f912 1f44b 1f44d 1f44e 1f44c 270c 1f91e 1faf6 1f44f 1f64c 1f91d 1f64f 270a 1f4aa 1f9e0 1f441 1f431 1f410 1f426 1f41f 1f41d 1f43e 1f33f 1f340 1f341 1f339 1f337 1f490 2728 1f308 2601 1f327 26a1 2744 1f30a 1f30d 1f34e 1f34a 1f34d 1f347 1f353 1f96d 1f951 1f955 1f966 1f96c 1f957 1f373 1f357 1f362 1f35e 1f354 1f355 1f366 1f369 1f36a 1f382 2615 1f375 1f9cb 1f37d 1f3c0 1f3be 1f3f8 1f3af 1f3a3 1f3b8 1f3ac 1f389 1f381 1f388 1f383 1f386 1f3c6 1f947 1f48e 2708 1f697 1f695 1f68c 1f3cd 1f6b2 26fd 1f3e0 1f4bb 1f4f7 1f4fa 1f50b 1f4a1 1f4da 270f 2702 1f393 1f4e6 1f512 1f514 23f0 23f3 1f45f 1f48d 1f37c 1fa99 1f4b8 1f6d2 1f9f9 1f5d1 2699 1f321 1fa7a 1fa78 1f499 1f49a 1f49c 1f494 1f4af 1f4ac 2705 274c 2753 2757 26a0 1f4c8 1f4c9 1f4ca"
work="$(mktemp -d)"
echo "Working in $work"
for c in $CODES; do
  curl -sf -o "$work/$c.png" "https://raw.githubusercontent.com/googlefonts/noto-emoji/main/2D/png/128/emoji_u$c.png"
  cwebp -quiet -q 75 -alpha_q 80 -m 6 "$work/$c.png" -o "$work/emoji-$c.webp"
done
# A published moving picture never changes, since phones check its digest: only new ones are made.
for c in $CODES; do
  [ -f "web/public/emoji/emoji-$c-anim.webp" ] && continue
  curl -sf -o "$work/$c.src" "https://fonts.gstatic.com/s/e/notoemoji/latest/$c/512.webp"
  mkdir "$work/$c"
  ffmpeg -v error -i "$work/$c.src" -vf "fps=10,scale=112:112:flags=lanczos" -pix_fmt rgba "$work/$c/%03d.png" </dev/null
  frames=(-d 100 "$work/$c"/*.png)
  # Some fly in and out of an empty picture: hold the whole one, or keep the part that shows it.
  hold=""
  case "$c" in
    1f331) frames=(-d 100 "$work/$c"/02[3-9].png "$work/$c"/03?.png "$work/$c"/04[0-3].png) ;;
    1f41d) frames=(-d 100 "$work/$c"/03[89].png "$work/$c"/04?.png "$work/$c"/050.png "$work/$c"/001.png) ;;
    1f4a7) hold=004 ;; 1fa78) hold=006 ;; 1f308) hold=009 ;; 1f341) hold=010 ;; 1f382) hold=007 ;; 1f45f) hold=004 ;;
  esac
  if [ -n "$hold" ]; then
    frames=(-d 2000 "$work/$c/$hold.png" -d 100)
    for f in "$work/$c"/*.png; do [[ "$f" > "$work/$c/$hold.png" ]] && frames+=("$f"); done
    for f in "$work/$c"/*.png; do [[ "$f" < "$work/$c/$hold.png" ]] && frames+=("$f"); done
  fi
  img2webp -loop 0 -min_size -lossy -q 35 -m 4 "${frames[@]}" -o "$work/emoji-$c-anim.webp" >/dev/null
done
# The apps ship the still pictures; the site has both, and the apps download a moving one from it.
for dir in androidApp/src/main/assets/emoji ios/Krida/Resources/emoji web/public/emoji; do
  mkdir -p "$dir"
  for c in $CODES; do cp "$work/emoji-$c.webp" "$dir/"; done
done
for f in "$work"/emoji-*-anim.webp; do [ -f "$f" ] && cp "$f" web/public/emoji/; done

out=shared/src/commonMain/kotlin/com/ardeman/krida/core/account/AvatarMotion.kt
{
  echo "package com.ardeman.krida.core.account"
  echo
  echo "/** Digests of the moving pictures in web/public/emoji. Written by scripts/build-emoji-avatars.sh. */"
  echo "internal object AvatarMotion {"
  echo "    /** By [Avatar.EMOJI] index: the first 16 hex digits of the file's SHA-256. */"
  echo "    val DIGESTS: List<String> = listOf("
  for c in $CODES; do
    echo "        \"$(shasum -a 256 "web/public/emoji/emoji-$c-anim.webp" | cut -c1-16)\", // $c"
  done
  echo "    )"
  echo "}"
} > "$out"
