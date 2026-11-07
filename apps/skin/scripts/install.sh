#!/usr/bin/env bash
# Stage build/inkskin as the Magisk module "inkskin". Fonts and the boot-screen mount
# take effect on the next reboot; the wallpaper sync runs once now (Ink Home and the
# power-off screens update immediately) and then from the module's service.sh.
# Device-changing. Disable: su -c 'touch /data/adb/modules/inkskin/disable' and reboot.
set -euo pipefail
REPO=$(cd "$(dirname "$0")/.." && pwd -P)
SERIAL=${SERIAL:-TZ240901YMX00166}
ADB=(adb -s "$SERIAL")
[ -f "$REPO/build/inkskin/module.prop" ] || { echo "run scripts/build.sh first" >&2; exit 1; }
"${ADB[@]}" shell rm -rf /data/local/tmp/inkskin
"${ADB[@]}" push "$REPO/build/inkskin" /data/local/tmp/inkskin >/dev/null
"${ADB[@]}" shell "su -c 'set -e
M=/data/adb/modules/inkskin
rm -rf \$M.new && cp -r /data/local/tmp/inkskin \$M.new
chown -R 0:0 \$M.new
find \$M.new -type d -exec chmod 755 {} +
find \$M.new -type f -exec chmod 644 {} +
chmod 755 \$M.new/service.sh \$M.new/sync.sh
chcon -R u:object_r:system_file:s0 \$M.new/system
[ -f \$M/disable ] && touch \$M.new/disable
rm -rf \$M && mv \$M.new \$M
rm -rf /data/local/tmp/inkskin
ls -lZR \$M | grep -E \"ttf|xml|zip|dex|sh\"
rm -f /data/local/inkskin/last
sh \$M/sync.sh'"
echo "inkskin staged; reboot to apply fonts and start the wallpaper watcher."
