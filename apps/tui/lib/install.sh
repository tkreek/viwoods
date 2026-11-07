#!/usr/bin/env bash
# Stage build/APP/APP-tui.apk and its Magisk module: lib/install.sh APP [--now]
# Active from the next boot; --now also mounts it immediately.
# Device-changing. Undo: su -c 'touch /data/adb/modules/MODULE/disable' and reboot.
set -euo pipefail
TUI=$(cd "$(dirname "$0")/.." && pwd -P)
APP=${1:?usage: install.sh APP [--now]}
. "$TUI/$APP/skin.conf"
SERIAL=${SERIAL:-TZ240901YMX00166}
ADB=(adb -s "$SERIAL")
APK=$TUI/build/$NAME/$NAME-tui.apk
[ -f "$APK" ] || { echo "build it first: lib/build.sh $APP" >&2; exit 1; }
digest=$(sha256sum "$APK" | cut -d' ' -f1)
SRC=/data/local/$MODULE/$NAME-tui.apk
stage=$(mktemp -d); trap 'rm -rf "$stage"' EXIT
cp "$TUI/lib/service.sh" "$stage/"
touch "$stage/skip_mount"
printf 'id=%s\nname=Ink TUI skin: %s\nversion=1\nversionCode=1\nauthor=local\ndescription=Bind-mounts the TUI-skinned %s (resources only) after boot\n' \
  "$MODULE" "$NAME" "$PACKAGE" > "$stage/module.prop"
printf 'PACKAGE=%s\nSOURCE=%s\nTARGET=%s\nSTOCK_SHA256=%s\nPATCHED_SHA256=%s\n' \
  "$PACKAGE" "$SRC" "$TARGET" "$STOCK_SHA256" "$digest" > "$stage/skin.conf"
"${ADB[@]}" push -q "$APK" "/data/local/tmp/$NAME-tui.apk"
"${ADB[@]}" shell rm -rf "/data/local/tmp/$MODULE-module"
"${ADB[@]}" push -q "$stage" "/data/local/tmp/$MODULE-module"
"${ADB[@]}" shell "su -c 'set -e
M=/data/adb/modules/$MODULE
mkdir -p /data/local/$MODULE \$M
cp /data/local/tmp/$NAME-tui.apk $SRC.new
chmod 644 $SRC.new && chcon u:object_r:system_file:s0 $SRC.new && mv $SRC.new $SRC
rm -f \$M/paper.conf
cp -a /data/local/tmp/$MODULE-module/. \$M/
chown -R 0:0 \$M /data/local/$MODULE
chmod 755 /data/local/$MODULE \$M \$M/service.sh
chmod 644 \$M/module.prop \$M/skin.conf \$M/skip_mount
restorecon -RF \$M
chcon u:object_r:system_file:s0 $SRC
rm -rf /data/local/tmp/$NAME-tui.apk /data/local/tmp/$MODULE-module
sha256sum $SRC'"
echo "expected $digest"
if [ "${2:-}" = --now ]; then
  "${ADB[@]}" shell "su -c 'sh /data/adb/modules/$MODULE/service.sh; tail -1 /data/local/$MODULE/boot.log'"
fi
