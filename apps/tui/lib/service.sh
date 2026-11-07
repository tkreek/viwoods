#!/system/bin/sh
# Bind-mount a TUI-skinned vendor APK over the stock one, only after
# PackageManager has scanned the original vendor-signed APK (completed boot).
# Resources-only patch: the stock dex is unchanged, so the stock odex stays valid.
# Safe to run again by hand; it skips namespaces that already have the skin and
# replaces an earlier skin build mounted by hand.
set -eu
umask 077
MODDIR=${0%/*}
. "$MODDIR/skin.conf"
LOGDIR=${SOURCE%/*}
mkdir -p "$LOGDIR"
exec >>"$LOGDIR/boot.log" 2>&1
echo "Starting TUI skin for $PACKAGE at $(date)"
cat /proc/sys/kernel/random/boot_id
while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 1; done
[ "$(/system/bin/sha256sum "$SOURCE" | cut -d' ' -f1)" = "$PATCHED_SHA256" ] || {
  echo 'Skinned APK checksum mismatch; leaving the stock app active.'
  exit 1
}
/system/bin/chcon u:object_r:system_file:s0 "$SOURCE"
/system/bin/am force-stop "$PACKAGE"
# Zygote can be replaced during first boot. Refresh its PIDs and tolerate a
# process disappearing between pidof and nsenter; PID 1 remains authoritative.
for pass in 1 2 3; do
for target_pid in 1 $(/system/bin/pidof zygote64 || true) $(/system/bin/pidof zygote || true); do
  [ -e "/proc/$target_pid/ns/mnt" ] || continue
  actual=$(/system/bin/nsenter -t "$target_pid" -m -- /system/bin/sha256sum "$TARGET" | cut -d' ' -f1)
  if [ -z "$actual" ] && [ ! -e "/proc/$target_pid/ns/mnt" ]; then
    continue
  fi
  [ "$actual" = "$PATCHED_SHA256" ] && continue
  # An earlier skin build mounted by hand: detach it and re-check for stock.
  if [ "$actual" != "$STOCK_SHA256" ] && grep -q " $TARGET " "/proc/$target_pid/mountinfo"; then
    /system/bin/nsenter -t "$target_pid" -m -- /system/bin/umount -l "$TARGET" || true
    actual=$(/system/bin/nsenter -t "$target_pid" -m -- /system/bin/sha256sum "$TARGET" | cut -d' ' -f1)
  fi
  if [ "$actual" != "$STOCK_SHA256" ]; then
    echo "$PACKAGE version changed in namespace $target_pid; refusing to replace it."
    exit 1
  fi
  if ! /system/bin/nsenter -t "$target_pid" -m -- /system/bin/mount -o bind,ro "$SOURCE" "$TARGET"; then
    [ ! -e "/proc/$target_pid/ns/mnt" ] && continue
    exit 1
  fi
done
sleep 1
done
/system/bin/am force-stop "$PACKAGE"
actual=$(/system/bin/nsenter -t 1 -m -- /system/bin/sha256sum "$TARGET" | cut -d' ' -f1)
[ "$actual" = "$PATCHED_SHA256" ] || exit 1
echo "SKIN_ACTIVE $PATCHED_SHA256"
