#!/usr/bin/env bash
# Build "Ink Home" (local.inkhome), the simplified e-ink home screen -> build/inkhome.apk
# The fallback wallpaper (the first of wallpapers.tsv) and the font
# (iA Writer Mono S, OFL) are copied in at build time and not committed.
set -euo pipefail
REPO=$(cd "$(dirname "$0")/.." && pwd -P)
MONOREPO=$(git -C "$REPO" rev-parse --show-toplevel)
RE=${VIWOODS_RE:-$MONOREPO/local/reader}
SETTINGS_APK=${SETTINGS_APK:-$MONOREPO/local/launcher/original/com.wisky.setting.se01.apk}
WALLPAPER=${WALLPAPER:-res/Ws.png}   # vendor misty mountains, the last wallpaper
FONTS=/usr/share/fonts/ttf-ia-writer
BT=$(echo "$RE"/tools/build-tools/*/)
ANDROID_JAR=$(echo "$RE"/tools/platforms/android-33*/android.jar)
OUT=$REPO/build
W=$OUT/home-work
KEY=$RE/keys/readlab.jks

rm -rf "$W" "$OUT/home-classes" && mkdir -p "$W/assets/fonts" "$OUT/home-classes"
cp "$REPO/AndroidManifest.xml" "$REPO/apktool.yml" "$W/"
cp "$FONTS/iAWriterMonoS-Regular.ttf" "$FONTS/iAWriterMonoS-Italic.ttf" "$W/assets/fonts/"
mkdir -p "$MONOREPO/local/home/wallpapers"
# The wallpaper normally comes from Viwoods Settings (synced by the inkskin module);
# the first system wallpaper is built in for before the first sync.
WP=$OUT/wallpapers && rm -rf "$WP" && mkdir -p "$WP"
python3 "$REPO/scripts/make_wallpapers.py" "$REPO/wallpapers.tsv" "$MONOREPO/local/home/wallpapers" \
  "$SETTINGS_APK" "$WALLPAPER" "$WP"
cp "$(ls "$WP"/*.png | head -1)" "$W/assets/wallpaper.png" && rm -rf "$WP"

javac --release 11 -nowarn -cp "$ANDROID_JAR" -d "$OUT/home-classes" $(find "$REPO/src" -name '*.java')
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 30 --lib "$ANDROID_JAR" \
  --output "$W" $(find "$OUT/home-classes" -name '*.class')

java -jar "$RE/tools/apktool_3.0.3.jar" b -p "$RE/tools/apktool-framework" -o "$OUT/inkhome-unsigned.apk" "$W"
python3 "$MONOREPO/apps/reader/scripts/zipalign.py" "$OUT/inkhome-unsigned.apk" "$OUT/inkhome-aligned.apk"
"$BT/apksigner" sign --alignment-preserved --ks "$KEY" --ks-pass pass:readlab --key-pass pass:readlab \
  --out "$OUT/inkhome.apk" "$OUT/inkhome-aligned.apk" 2>/dev/null
rm -f "$OUT/inkhome-unsigned.apk" "$OUT/inkhome-aligned.apk" "$OUT"/*.idsig
ls -la "$OUT/inkhome.apk"
