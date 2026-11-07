#!/usr/bin/env bash
# Step 1 spike: build the ink SDK's own sample app (no Gradle; AGP's aapt2 has no aarch64 build).
set -euo pipefail
REPO=$(cd "$(dirname "$0")/.." && pwd -P)
source "$REPO/scripts/env.sh"
SDK=$REPO/deps/vw-ink-sdk
[[ -d $SDK ]] || "$REPO/scripts/fetch-deps.sh"
OUT=$REPO/build/ink-sample
rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/proj/res"
javac --release 11 -nowarn -cp "$ANDROID_JAR" -d "$OUT/classes" \
  $(find "$SDK/viwoods-ink/src/main/java" "$SDK/sample/src/main/java" -name '*.java')
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 26 --lib "$ANDROID_JAR" \
  --output "$OUT/proj" $(find "$OUT/classes" -name '*.class')
cp -r "$SDK/sample/src/main/res/." "$OUT/proj/res/"
sed 's#<manifest xmlns:android="http://schemas.android.com/apk/res/android">#<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="io.github.vwunofficial.ink.sample.direct">#; s#android:name=".MainActivity"#android:name="io.github.vwunofficial.ink.sample.MainActivity"#' \
  "$SDK/sample/src/main/AndroidManifest.xml" > "$OUT/proj/AndroidManifest.xml"
cat > "$OUT/proj/apktool.yml" <<YML
version: 3.0.3
apkFileName: ink-sample.apk
usesFramework:
  ids:
  - 1
sdkInfo:
  minSdkVersion: 26
  targetSdkVersion: 30
doNotCompress:
- arsc
versionInfo:
  versionCode: 1
  versionName: spike
YML
package_apk "$OUT/proj" "$REPO/build/ink-sample.apk"
ls -la "$REPO/build/ink-sample.apk"
