#!/usr/bin/env bash
# Build a TUI-skinned vendor app: lib/build.sh APP   (APP = paper, files, ...)
# -> build/APP/APP-tui.apk. Resources only: the stock dex files and native
# libraries are copied byte for byte (verified below), so the system's
# precompiled code for the app stays valid.
set -euo pipefail
TUI=$(cd "$(dirname "$0")/.." && pwd -P)
APP=${1:?usage: build.sh APP}
. "$TUI/$APP/skin.conf"
MONOREPO=$(git -C "$TUI" rev-parse --show-toplevel)
RE=${VIWOODS_RE:-$MONOREPO/local/reader}
LOCAL=$MONOREPO/local/$NAME
STOCK_APK=$LOCAL/original/$PACKAGE.apk     # pulled from the device, private
DECODED=$LOCAL/decoded                     # apktool d -s of it (cached)
BT=$(echo "$RE"/tools/build-tools/*/)
APKTOOL=(java -Xmx4g -jar "$RE/tools/apktool_3.0.3.jar")
KEY=$RE/keys/readlab.jks
OUT=$TUI/build/$NAME
W=$OUT/work

[ "$(sha256sum "$STOCK_APK" | cut -d' ' -f1)" = "$STOCK_SHA256" ] || { echo "$STOCK_APK is not the stock APK in skin.conf" >&2; exit 1; }
[ -d "$DECODED" ] || "${APKTOOL[@]}" d -q -s -f -p "$RE/tools/apktool-framework" -o "$DECODED" "$STOCK_APK"
mkdir -p "$OUT" && rm -rf "$W"
cp -a --reflink=auto "$DECODED" "$W"
python3 "$TUI/$APP/tui.py" "$W"
"${APKTOOL[@]}" b -q -j 8 -p "$RE/tools/apktool-framework" -o "$OUT/unsigned.apk" "$W" 2>&1 | grep -v '^WARNING' || true
python3 "$MONOREPO/apps/reader/scripts/zipalign.py" "$OUT/unsigned.apk" "$OUT/aligned.apk"
"$BT/apksigner" sign --alignment-preserved --ks "$KEY" --ks-pass pass:readlab --key-pass pass:readlab \
  --out "$OUT/$NAME-tui.apk" "$OUT/aligned.apk" 2>&1 | grep -v '^WARNING' || true
rm -f "$OUT/unsigned.apk" "$OUT/aligned.apk" "$OUT"/*.idsig
python3 - "$STOCK_APK" "$OUT/$NAME-tui.apk" <<'PY'
# The bind-mounted APK must keep the stock code and native libraries exactly.
import sys, zipfile
stock, new = (zipfile.ZipFile(p) for p in sys.argv[1:])
names = [n for n in stock.namelist() if n.endswith('.dex') or n.startswith('lib/')]
for n in names:
    if stock.read(n) != new.read(n):
        sys.exit(f'{n} differs from stock')
    if n.startswith('lib/') and new.getinfo(n).compress_type != zipfile.ZIP_STORED:
        sys.exit(f'{n} must be stored uncompressed')
print(f'{len(names)} dex/native entries identical to stock')
PY
ls -la "$OUT/$NAME-tui.apk"
