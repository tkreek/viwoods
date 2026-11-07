#!/usr/bin/env bash
# Build the Excalidraw app: web bundle (web/dist) + Android shell -> build/inkdraw.apk
set -euo pipefail
REPO=$(cd "$(dirname "$0")/.." && pwd -P)
source "$REPO/scripts/env.sh"
OUT=$REPO/build/app
(cd "$REPO/web" && { [[ -d node_modules ]] || npm ci --no-audit --no-fund; } && npm run build >/dev/null)
rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/proj/assets"
cp -r "$REPO/android/AndroidManifest.xml" "$REPO/android/apktool.yml" "$REPO/android/res" "$OUT/proj/"
cp -r "$REPO/web/dist" "$OUT/proj/assets/web"
SRC=$(find "$REPO/android/src" -name '*.java')
if [[ -d $REPO/deps/vw-ink-sdk ]]; then
  SRC="$SRC $(find "$REPO/deps/vw-ink-sdk/viwoods-ink/src/main/java" -name '*.java')"
fi
javac --release 11 -nowarn -cp "$ANDROID_JAR" -d "$OUT/classes" $SRC
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 30 --lib "$ANDROID_JAR" \
  --output "$OUT/proj" $(find "$OUT/classes" -name '*.class')
package_apk "$OUT/proj" "$REPO/build/inkdraw.apk"
ls -la "$REPO/build/inkdraw.apk"
