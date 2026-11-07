#!/usr/bin/env bash
# Build the "inkskin" Magisk module tree -> build/inkskin/, plus build/screens/
# (default power-off screens until the first wallpaper sync).
# Systemless overlay of /system/etc/fonts.xml, four iA Writer Mono S files in
# /system/fonts, and /system/media/bootanimation.zip; plus the wallpaper sync
# service (service.sh, sync.sh, inksync.dex, lowbat-overlay.png) that redraws the
# boot and power-off screens and Ink Home's wallpaper from the system wallpaper.
# Does not touch the device.
set -euo pipefail
REPO=$(cd "$(dirname "$0")/.." && pwd -P)
MONOREPO=$(git -C "$REPO" rev-parse --show-toplevel)
STOCK=${SKIN_STOCK:-$MONOREPO/local/skin/stock}          # stock fonts.xml + bootanimation.zip
SETTINGS_APK=${SETTINGS_APK:-$MONOREPO/local/launcher/original/com.wisky.setting.se01.apk}
SCREEN_WALLPAPER=${SCREEN_WALLPAPER:-london-thames}        # an Ink Home wallpaper (wallpapers.tsv name)
FONTS=/usr/share/fonts/ttf-ia-writer
RE=${VIWOODS_RE:-$MONOREPO/local/reader}
BT=$(echo "$RE"/tools/build-tools/*/)
ANDROID_JAR=$(echo "$RE"/tools/platforms/android-33*/android.jar)
OUT=$REPO/build
M=$OUT/inkskin

rm -rf "$M" && mkdir -p "$M/system/etc" "$M/system/fonts" "$M/system/media"
cp "$REPO/module/module.prop" "$REPO/module/service.sh" "$REPO/module/sync.sh" "$M/"
C=$OUT/sync-classes && rm -rf "$C" && mkdir -p "$C"
javac --release 11 -nowarn -XDstringConcat=inline -cp "$ANDROID_JAR" -d "$C" $(find "$REPO/sync/src" -name '*.java')
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 30 --lib "$ANDROID_JAR" \
  --output "$C" $(find "$C" -name '*.class')
mv "$C/classes.dex" "$M/inksync.dex" && rm -rf "$C"
python3 "$REPO/scripts/make_fonts_xml.py" "$STOCK/fonts.xml" "$M/system/etc/fonts.xml"
python3 - "$M/system/etc/fonts.xml" <<'PY'
import sys, xml.etree.ElementTree as ET
ET.parse(sys.argv[1])  # fail the build on malformed XML: a bad fonts.xml can stop zygote
PY
for v in Regular Bold Italic BoldItalic; do cp "$FONTS/iAWriterMonoS-$v.ttf" "$M/system/fonts/"; done
rm -rf "$OUT/screens" && mkdir -p "$OUT/screens"
HOME_APP=$MONOREPO/apps/home
WP=$OUT/wallpapers && rm -rf "$WP" && mkdir -p "$WP" "$MONOREPO/local/home/wallpapers"
python3 "$HOME_APP/scripts/make_wallpapers.py" "$HOME_APP/wallpapers.tsv" "$MONOREPO/local/home/wallpapers" \
  "$SETTINGS_APK" res/Ws.png "$WP" >/dev/null
python3 "$REPO/scripts/make_screens.py" "$(echo "$WP"/??-"$SCREEN_WALLPAPER".png)" "$FONTS" "$OUT/screens"
rm -rf "$WP"
mv "$OUT/screens/bootanimation.zip" "$M/system/media/"
mv "$OUT/screens/lowbat-overlay.png" "$M/"
find "$M" -type f | sort | sed "s|$M/||"
