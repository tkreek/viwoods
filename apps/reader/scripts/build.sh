#!/usr/bin/env bash
# Build the patched reader.
# Usage: scripts/build.sh [--stock] [--no-patches]
#   default:  isolated "Wread Lab" clone (com.wisky.readlab) -> build/wread-lab.apk
#   --stock:  same patches as the real package (com.wisky.read) -> build/wread-patched.apk,
#             for scripts/deploy-stock.sh (bind-mounted over the system APK)
set -euo pipefail

STOCK=0
PATCHES=1
for a in "$@"; do
  case $a in
    --stock) STOCK=1 ;;
    --no-patches) PATCHES=0 ;;
    *) echo "unknown option $a" >&2; exit 2 ;;
  esac
done

REPO=$(cd "$(dirname "$0")/.." && pwd -P)
MONOREPO=$(git -C "$REPO" rev-parse --show-toplevel)
RE=${VIWOODS_RE:-$MONOREPO/local/reader}
BT=$(echo "$RE"/tools/build-tools/*/)
OUT=$REPO/build
WORK=$OUT/work
KEY=$RE/keys/readlab.jks

mkdir -p "$OUT"
rm -rf "$WORK"
cp -a --reflink=auto "$RE/analysis/apktool" "$WORK"

if [[ $STOCK == 0 ]]; then
  python3 "$REPO/scripts/clone.py" "$WORK"
  NAME=wread-lab.apk
else
  NAME=wread-patched.apk
fi

if [[ $PATCHES == 1 ]]; then
  shopt -s nullglob
  for p in "$REPO"/patches/*.patch; do
    echo "applying $(basename "$p")"
    patch -d "$WORK" -p1 --no-backup-if-mismatch -s < "$p"
  done
fi

java -Xmx4g -jar "$RE/tools/apktool_3.0.3.jar" b -j 8 \
  -p "$RE/tools/apktool-framework" -o "$OUT/unsigned.apk" "$WORK"

if [[ $PATCHES == 1 ]]; then
  # Java helpers called by the smali hooks, shipped as an extra classes5.dex.
  H=$OUT/helpers
  rm -rf "$H" && mkdir -p "$H/stubs" "$H/classes" "$H/dex"
  javac --release 11 -nowarn -d "$H/stubs" $(find "$REPO/helpers/stubs" -name '*.java')
  javac --release 11 -XDstringConcat=inline -cp "$H/stubs" -d "$H/classes" \
    $(find "$REPO/helpers/src" -name '*.java')
  if javap -c -p $(find "$H/classes" -name '*.class') | grep -q invokedynamic; then
    echo "helpers must not use invokedynamic (no desugaring)" >&2; exit 1
  fi
  java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 30 --no-desugaring \
    --output "$H/dex" $(find "$H/classes" -name '*.class') 2>&1 | grep -v '^Warning' || true
  python3 - "$OUT/unsigned.apk" "$H/dex/classes.dex" <<'EOF'
import sys, zipfile
apk, dex = sys.argv[1:]
with zipfile.ZipFile(apk, "a") as z:
    assert "classes5.dex" not in z.namelist()
    z.write(dex, "classes5.dex", compress_type=zipfile.ZIP_STORED)
EOF
fi

python3 "$REPO/scripts/zipalign.py" "$OUT/unsigned.apk" "$OUT/aligned.apk"

if [[ ! -f "$KEY" ]]; then
  mkdir -p "$(dirname "$KEY")"
  keytool -genkeypair -keystore "$KEY" -storepass readlab -keypass readlab \
    -alias readlab -keyalg RSA -keysize 3072 -validity 10000 \
    -dname "CN=Wread Lab (local test build)"
fi
"$BT/apksigner" sign --alignment-preserved --ks "$KEY" --ks-pass pass:readlab --key-pass pass:readlab \
  --out "$OUT/$NAME" "$OUT/aligned.apk"
rm -f "$OUT/unsigned.apk" "$OUT/aligned.apk" "$OUT"/*.idsig
ls -la "$OUT/$NAME"
