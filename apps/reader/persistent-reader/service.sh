#!/system/bin/sh
# Mount only after PackageManager has scanned the original vendor-signed APK.
set -eu
umask 077
MODDIR=${0%/*}
. "$MODDIR/reader.conf"
mkdir -p /data/local/readlab
exec >>/data/local/readlab/boot.log 2>&1
echo "Starting Ink Reader at $(date)"
cat /proc/sys/kernel/random/boot_id
while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 1; done
[ "$(/system/bin/sha256sum "$SOURCE" | cut -d' ' -f1)" = "$PATCHED_SHA256" ] || {
  echo 'Patched APK checksum mismatch; leaving stock reader active.'
  exit 1
}
/system/bin/chcon u:object_r:system_file:s0 "$SOURCE"
/system/bin/am force-stop com.wisky.read
# Zygote can be replaced during first boot. Refresh its PIDs and tolerate a
# process disappearing between pidof and nsenter; PID 1 remains authoritative.
for pass in 1 2 3; do
for target_pid in 1 $(/system/bin/pidof zygote64 || true) $(/system/bin/pidof zygote || true); do
  [ -e "/proc/$target_pid/ns/mnt" ] || continue
  actual=$(/system/bin/nsenter -t "$target_pid" -m -- /system/bin/sha256sum "$TARGET" | cut -d' ' -f1)
  if [ -z "$actual" ] && [ ! -e "/proc/$target_pid/ns/mnt" ]; then
    continue
  fi
  if [ "$actual" = "$PATCHED_SHA256" ]; then
    continue
  fi
  if [ "$actual" != "$STOCK_SHA256" ]; then
    echo "Reader version changed in namespace $target_pid; refusing to replace it."
    exit 1
  fi
  if ! /system/bin/nsenter -t "$target_pid" -m -- /system/bin/mount -o bind,ro "$SOURCE" "$TARGET"; then
    [ ! -e "/proc/$target_pid/ns/mnt" ] && continue
    exit 1
  fi
done
sleep 1
done
/system/bin/am force-stop com.wisky.read
actual=$(/system/bin/nsenter -t 1 -m -- /system/bin/sha256sum "$TARGET" | cut -d' ' -f1)
[ "$actual" = "$PATCHED_SHA256" ] || exit 1
echo "PATCH_ACTIVE $PATCHED_SHA256"
# Boot scanned the stock four-dex APK; our APK has a fifth helper dex. Its
# generated VDEX cannot be reused. Remove only this reader's generated cache.
cache_key=$(printf '%s' "${TARGET#/}" | tr '/' '@')@classes
for arch in arm arm64; do
  for suffix in dex vdex art; do
    rm -f "/data/dalvik-cache/$arch/$cache_key.$suffix"
  done
done
/system/bin/cmd package compile -m speed -f com.wisky.read
echo 'Reader optimization finished.'
