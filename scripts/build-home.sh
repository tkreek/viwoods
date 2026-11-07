#!/usr/bin/env bash
# Build "Ink Home" (local.inkhome), the simplified e-ink home screen -> build/inkhome.apk
# Wallpaper (a Viwoods lock-screen illustration) and font (iA Writer Mono S, OFL) are copied
# in at build time and not committed.
set -euo pipefail
REPO=$(cd "$(dirname "$0")/.." && pwd)
RE=${VIWOODS_RE:-$HOME/Work/viwoods-reader}
SETTINGS_APK=${SETTINGS_APK:-$HOME/Work/viwoods-launcher/original/com.wisky.setting.se01.apk}
WALLPAPER=${WALLPAPER:-res/Ws.png}   # misty mountains; see HANDOFF.md for the others
FONTS=/usr/share/fonts/ttf-ia-writer
BT=$(echo "$RE"/tools/build-tools/*/)
ANDROID_JAR=$(echo "$RE"/tools/platforms/android-33*/android.jar)
OUT=$REPO/build
W=$OUT/home-work
KEY=$RE/keys/readlab.jks

rm -rf "$W" "$OUT/home-classes" && mkdir -p "$W/assets/fonts" "$OUT/home-classes"
cp "$REPO/home/AndroidManifest.xml" "$REPO/home/apktool.yml" "$W/"
cp "$FONTS/iAWriterMonoS-Regular.ttf" "$FONTS/iAWriterMonoS-Italic.ttf" "$W/assets/fonts/"
python3 - "$SETTINGS_APK" "$WALLPAPER" "$W/assets/wallpaper.png" <<'PY'
import io, sys, zipfile
from PIL import Image
apk, name, out = sys.argv[1:]
im = Image.open(io.BytesIO(zipfile.ZipFile(apk).read(name))).convert("L")
if im.size != (1920, 2560):
    im = im.resize((1920, 2560), Image.LANCZOS)
im.save(out, optimize=True)
PY

javac --release 11 -nowarn -cp "$ANDROID_JAR" -d "$OUT/home-classes" $(find "$REPO/home/src" -name '*.java')
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 30 --lib "$ANDROID_JAR" \
  --output "$W" $(find "$OUT/home-classes" -name '*.class')

java -jar "$RE/tools/apktool_3.0.3.jar" b -p "$RE/tools/apktool-framework" -o "$OUT/inkhome-unsigned.apk" "$W"
python3 "$REPO/scripts/zipalign.py" "$OUT/inkhome-unsigned.apk" "$OUT/inkhome-aligned.apk"
"$BT/apksigner" sign --alignment-preserved --ks "$KEY" --ks-pass pass:readlab --key-pass pass:readlab \
  --out "$OUT/inkhome.apk" "$OUT/inkhome-aligned.apk" 2>/dev/null
rm -f "$OUT/inkhome-unsigned.apk" "$OUT/inkhome-aligned.apk" "$OUT"/*.idsig
ls -la "$OUT/inkhome.apk"
