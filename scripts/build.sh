#!/usr/bin/env bash
# Build the isolated "Wread Lab" clone with patches applied.
# Usage: scripts/build.sh [--no-patches]
set -euo pipefail

REPO=$(cd "$(dirname "$0")/.." && pwd)
RE=${VIWOODS_RE:-$HOME/Work/viwoods-reader}
BT=$(echo "$RE"/tools/build-tools/*/)
OUT=$REPO/build
WORK=$OUT/work
KEY=$RE/keys/readlab.jks

mkdir -p "$OUT"
rm -rf "$WORK"
cp -a --reflink=auto "$RE/analysis/apktool" "$WORK"

python3 "$REPO/scripts/clone.py" "$WORK"

if [[ "${1:-}" != "--no-patches" ]]; then
  shopt -s nullglob
  for p in "$REPO"/patches/*.patch; do
    echo "applying $(basename "$p")"
    patch -d "$WORK" -p1 --no-backup-if-mismatch -s < "$p"
  done
fi

java -Xmx4g -jar "$RE/tools/apktool_3.0.3.jar" b -j 8 \
  -p "$RE/tools/apktool-framework" -o "$OUT/unsigned.apk" "$WORK"

python3 "$REPO/scripts/zipalign.py" "$OUT/unsigned.apk" "$OUT/aligned.apk"

if [[ ! -f "$KEY" ]]; then
  mkdir -p "$(dirname "$KEY")"
  keytool -genkeypair -keystore "$KEY" -storepass readlab -keypass readlab \
    -alias readlab -keyalg RSA -keysize 3072 -validity 10000 \
    -dname "CN=Wread Lab (local test build)"
fi
"$BT/apksigner" sign --alignment-preserved --ks "$KEY" --ks-pass pass:readlab --key-pass pass:readlab \
  --out "$OUT/wread-lab.apk" "$OUT/aligned.apk"
rm -f "$OUT/unsigned.apk" "$OUT/aligned.apk" "$OUT"/*.idsig
ls -la "$OUT/wread-lab.apk"
