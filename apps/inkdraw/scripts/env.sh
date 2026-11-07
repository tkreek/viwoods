# Shared tools and private signing key live outside the source tree.
MONOREPO=$(git -C "$REPO" rev-parse --show-toplevel)
READER_DATA=${VIWOODS_RE:-$MONOREPO/local/reader}
TOOLS=${VIWOODS_TOOLS:-$READER_DATA/tools}
BT=$(echo "$TOOLS"/build-tools/*/)
ANDROID_JAR=$(echo "$TOOLS"/platforms/android-33*/android.jar)
APKTOOL="$TOOLS/apktool_3.0.3.jar"
APKTOOL_FRAMEWORK="$TOOLS/apktool-framework"
KEYSTORE=${KEYSTORE:-$READER_DATA/keys/readlab.jks}
KEYPASS=${KEYPASS:-readlab}
SERIAL=${SERIAL:-TZ240901YMX00166}

# package <apktool-project-dir> <out.apk>: build, align, sign
package_apk() {
  java -jar "$APKTOOL" b -p "$APKTOOL_FRAMEWORK" -o "$2.unsigned" "$1" >/dev/null
  python3 "$REPO/scripts/zipalign.py" "$2.unsigned" "$2.aligned"
  "$BT/apksigner" sign --alignment-preserved --ks "$KEYSTORE" --ks-pass "pass:$KEYPASS" \
    --key-pass "pass:$KEYPASS" --out "$2" "$2.aligned" 2>/dev/null
  rm -f "$2.unsigned" "$2.aligned" "$2.idsig"
}
