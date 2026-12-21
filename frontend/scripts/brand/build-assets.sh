#!/bin/bash
# Régénère tous les assets raster de la marque à partir des SVG (scripts/brand/gen.py).
# Dépendances : python3, Google Chrome (headless), ImageMagick (magick).
# Usage : bash scripts/brand/build-assets.sh   (depuis frontend/)
set -euo pipefail
cd "$(dirname "$0")/../.."

CHROME="${CHROME:-google-chrome}"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

python3 scripts/brand/gen.py

# rasterise un SVG en PNG via Chrome headless ; $5 = fond (00000000 = transparent)
raster() {
  local svg="$1" out="$2" w="$3" h="${4:-$3}" bg="${5:-00000000}"
  printf '<!doctype html><meta charset="utf-8"><style>html,body{margin:0;padding:0;background:transparent}svg{display:block}</style>%s' \
    "$(cat "$svg")" > "$TMP/page.html"
  "$CHROME" --headless=new --disable-gpu --no-sandbox --hide-scrollbars \
    --default-background-color="$bg" --window-size="$w,$h" \
    --screenshot="$out" "file://$TMP/page.html" 2>/dev/null
}

# favicons (gemme vive, fond transparent)
for s in 16 32 48 64; do raster public/favicon.svg "$TMP/fav-$s.png" "$s"; done
magick "$TMP/fav-16.png" "$TMP/fav-32.png" "$TMP/fav-48.png" -strip public/favicon.ico
cp "$TMP/fav-64.png" public/brand/favicon.png

# tuiles sombres : apple-touch, PWA, maskable
raster public/brand/icon-tile.svg public/brand/apple-touch-icon.png 180
raster public/brand/icon-tile.svg public/brand/icon-192.png 192
raster public/brand/icon-tile.svg public/brand/icon-512.png 512
raster public/brand/icon-maskable.svg public/brand/icon-maskable-512.png 512

# og-image : Inter est chargée depuis node_modules pour un rendu fidèle
F="$(pwd)/node_modules/@fontsource-variable/inter/files"
{
  printf '<!doctype html><meta charset="utf-8"><style>'
  printf "@font-face{font-family:'Inter';font-style:normal;font-weight:100 900;font-display:block;src:url('file://%s/inter-latin-wght-normal.woff2') format('woff2-variations');}" "$F"
  printf "@font-face{font-family:'Inter';font-style:normal;font-weight:100 900;font-display:block;src:url('file://%s/inter-latin-ext-wght-normal.woff2') format('woff2-variations');unicode-range:U+0100-02BA,U+02BD-02C5,U+02C7-02CC,U+02CE-02D7,U+02DD-02FF,U+0304,U+0308,U+0329,U+1D00-1DBF,U+1E00-1E9F,U+1EF2-1EFF,U+2020,U+20A0-20AB,U+20AD-20C0,U+2113,U+2C60-2C7F,U+A720-A7FF;}" "$F"
  printf 'html,body{margin:0;padding:0}svg{display:block}</style>'
  cat public/brand/og.svg
} > "$TMP/og.html"
"$CHROME" --headless=new --disable-gpu --no-sandbox --hide-scrollbars \
  --window-size=1200,630 --screenshot="$TMP/og.png" "file://$TMP/og.html" 2>/dev/null
magick "$TMP/og.png" -strip -define png:compression-level=9 public/brand/og.png

echo 'Assets de marque régénérés.'
identify public/favicon.ico public/brand/og.png public/brand/apple-touch-icon.png