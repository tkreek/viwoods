#!/usr/bin/env bash
# Build books: web page (web/ + foliate-js + fonts) and Android shell -> build/inkbooks.apk
#
# BOOKS_URL (optional) pre-fills the server on the sign-in page; it is written to the
# APK's assets only, not to the repository.
set -euo pipefail
REPO=$(cd "$(dirname "$0")/.." && pwd -P)
INKDRAW=$REPO/../inkdraw
source "$INKDRAW/scripts/env.sh"
FONTS=${FONTS:-/usr/share/fonts/ttf-ia-writer}
OUT=$REPO/build/app
[[ -d $REPO/deps/foliate-js && -x $REPO/deps/esbuild/node_modules/.bin/esbuild ]] || bash "$REPO/scripts/fetch-deps.sh"

rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/proj/assets/web/foliate/vendor" "$OUT/proj/assets/web/fonts"
cp -r "$REPO/android/AndroidManifest.xml" "$REPO/android/apktool.yml" "$REPO/android/res" "$OUT/proj/"
W=$OUT/proj/assets/web
cp "$REPO/web/"*.html "$REPO/web/"*.css "$REPO/web/"*.js "$W/"
# foliate-js modules (the page imports them as separate ES modules). PDF support
# (pdf.js, vendor/pdfjs) is left out.
F=$REPO/deps/foliate-js
cp "$F"/*.js "$F/LICENSE" "$W/foliate/"
rm -f "$W/foliate/eslint.config.js" "$W/foliate/rollup.config.js" "$W/foliate/reader.js" "$W/foliate/pdf.js"
cp "$F/vendor/zip.js" "$F/vendor/fflate.js" "$W/foliate/vendor/"
cp "$FONTS/iAWriterMonoS-Regular.ttf" "$FONTS/iAWriterMonoS-Italic.ttf" "$FONTS/iAWriterMonoS-Bold.ttf" "$W/fonts/"
printf '{"url": "%s"}\n' "${BOOKS_URL:-}" > "$W/config.json"
# Lower the syntax (private fields and methods, ?., ??) for older Android System WebViews,
# file by file: the page still loads them as separate ES modules. compat.js adds the
# missing built-ins. (zip.js and fflate.js are already plain ES2015+ builds.)
ESB=$REPO/deps/esbuild/node_modules/.bin/esbuild
for f in "$W"/*.js "$W"/foliate/*.js; do
  [[ $f == */compat.js ]] && continue
  "$ESB" "$f" --target=chrome69 --format=esm --charset=utf8 --log-level=warning --outfile="$f" --allow-overwrite
done

javac --release 11 -nowarn -cp "$ANDROID_JAR" -d "$OUT/classes" $(find "$REPO/android/src" -name '*.java')
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 30 --lib "$ANDROID_JAR" \
  --output "$OUT/proj" $(find "$OUT/classes" -name '*.class')
REPO=$INKDRAW package_apk "$OUT/proj" "$REPO/build/inkbooks.apk"
ls -la "$REPO/build/inkbooks.apk"
