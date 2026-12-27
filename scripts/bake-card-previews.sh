#!/bin/sh
# Draws the menu card pictures on the booted iPhone simulator and copies them
# into the iOS and Android builds as WebP (needs cwebp: brew install webp).
# Re-run when a board's menu picture changes. Name the cards to draw only those:
#   scripts/bake-card-previews.sh penyusup
# congklak-tall is the picture of a tall card: draw it on a booted iPad.
# A picture already in the build is used as is, so delete its files and rebuild first.
set -e
command -v cwebp >/dev/null || { echo "bake-card-previews: install cwebp first" >&2; exit 1; }
cd "$(dirname "$0")/.."
names=${*:-congklak ular ludo perang gaple balok werewolf penyusup}
want=$(echo $names | wc -w)

udid=$(xcrun simctl list devices booted | sed -n 's/.*(\([A-F0-9-]*\)) (Booted).*/\1/p' | head -n 1)
if [ -z "$udid" ]; then
  echo "bake-card-previews: boot the iPhone simulator first" >&2
  exit 1
fi

# Launch so a missing picture is drawn, then read the cache this install wrote.
xcrun simctl terminate "$udid" com.ardeman.krida.debug >/dev/null 2>&1 || true
xcrun simctl launch "$udid" com.ardeman.krida.debug >/dev/null
data=$(xcrun simctl get_app_container "$udid" com.ardeman.krida.debug data)
cache="$data/Library/Caches/card-previews-3"

for _ in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30; do
  n=0
  for name in $names; do
    if ls "$cache/$name-"[0-9]*.png >/dev/null 2>&1; then n=$((n + 1)); fi
  done
  if [ "$n" -ge "$want" ]; then break; fi
  sleep 1
done
if [ -z "$cache" ]; then
  echo "bake-card-previews: no pictures were written" >&2
  exit 1
fi

ios=ios/Krida/Resources/card-previews
android=androidApp/src/main/assets/card-previews
mkdir -p "$ios" "$android"
for name in $names; do
  png=$(find "$cache" -name "$name-[0-9]*.png" | head -n 1)
  frame=$(echo "$png" | sed 's/\.png$/.frame/')
  if [ -z "$png" ] || [ ! -f "$frame" ]; then
    echo "bake-card-previews: missing $name" >&2
    exit 1
  fi
  size=$(basename "$png" .png | sed "s/^$name-//")
  w=${size%x*}
  h=${size#*x}
  cwebp -quiet -q 85 -alpha_q 100 "$png" -o "$android/card-preview-$name.webp"
  cp "$android/card-preview-$name.webp" "$ios/card-preview-$name.webp"
  # The sidecar is in points of this card. Store it as fractions so any phone can scale it.
  awk -v w="$w" -v h="$h" '{ printf "%.6f %.6f %.6f %.6f\n", $1/w, $2/h, $3/w, $4/h }' "$frame" > "$ios/card-preview-$name.txt"
done
echo "bake-card-previews: wrote $ios and $android"
