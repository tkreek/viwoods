#!/usr/bin/env bash
# Remove the bind mount from deploy-stock.sh and verify the stock APK is back.
set -euo pipefail
SERIAL=${SERIAL:-TZ240901YMX00166}
APK=/product/app/Wread_SE03_2.10.12.53_20260905_21-41-28/Wread_SE03_2.10.12.53_20260905_21-41-28.apk
STOCK_SHA=be4c94287299a32dcb8d803919cd83bc8f2ab5a0eabd0c1e9ce53949dae2327b
D="adb -s $SERIAL"
$D shell su 0 sh -c "'am force-stop com.wisky.read; while grep -q \" ${APK} \" /proc/mounts; do umount $APK; done'"
got=$($D shell su 0 sha256sum $APK | cut -d' ' -f1)
[[ $got == "$STOCK_SHA" ]] || { echo "stock APK hash mismatch: $got" >&2; exit 1; }
echo "stock reader restored"
