#!/usr/bin/env bash
# Run the patched reader as the real com.wisky.read by bind-mounting build/wread-patched.apk
# over the system APK. Your library, notes and sync stay as they are; no package install
# happens, so there is no signature check. NOT persistent: a reboot restores stock.
# Undo without rebooting: scripts/undeploy-stock.sh
set -euo pipefail
REPO=$(cd "$(dirname "$0")/.." && pwd -P)
SERIAL=${SERIAL:-TZ240901YMX00166}
APK=/product/app/Wread_SE03_2.10.12.53_20260905_21-41-28/Wread_SE03_2.10.12.53_20260905_21-41-28.apk
SRC=/data/local/readlab/wread-patched.apk
LOCAL=$REPO/build/wread-patched.apk
D="adb -s $SERIAL"

[[ -f $LOCAL ]] || { echo "build it first: scripts/build.sh --stock" >&2; exit 1; }
want=$(sha256sum "$LOCAL" | cut -d' ' -f1)
$D push "$LOCAL" /data/local/tmp/wread-patched.apk >/dev/null
$D shell su 0 sh -c "'
set -e
mkdir -p /data/local/readlab && chmod 755 /data/local/readlab
mv /data/local/tmp/wread-patched.apk $SRC
chown root:root $SRC && chmod 644 $SRC && chcon u:object_r:system_file:s0 $SRC
am force-stop com.wisky.read
if grep -q \" ${APK} \" /proc/mounts; then umount $APK; fi
mount -o bind,ro $SRC $APK
'"
got=$($D shell su 0 sha256sum $APK | cut -d' ' -f1)
[[ $got == "$want" ]] || { echo "mount check failed: $got != $want" >&2; exit 1; }
# The stock odex no longer matches, so the reader would run interpreted ("run-from-apk").
# Compile the patched code to native (about a minute); like the mount, it lasts until reboot.
echo "compiling the patched reader (about a minute)..."
$D shell cmd package compile -m speed -f com.wisky.read | tail -1
echo "patched reader active (until reboot). Open a book; logcat tag ReadLab confirms it."
