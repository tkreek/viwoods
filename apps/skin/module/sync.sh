#!/system/bin/sh
# Make Ink Home, the boot screen and the power-off screens follow the system wallpaper.
# Viwoods Settings saves the applied wallpaper (without the signature) as src_paper.png;
# the lock screen itself is written by Settings. Runs as root from service.sh, and by
# hand after install. Skips work when the wallpaper is unchanged since the last sync.
set -u
MODDIR=${0%/*}
SRC=/data/user_de/0/com.wisky.setting.se01/files/src_paper.png
STATE=/data/local/inkskin
HOME_DIR=/data/user/0/local.inkhome
POWEROFF=/data/local/iflytek/wallpaper
[ -f "$SRC" ] || { echo "no system wallpaper yet"; exit 0; }
mkdir -p "$STATE" && chmod 700 "$STATE"
sum=$(/system/bin/sha256sum "$SRC" | cut -d' ' -f1)
[ "$sum" = "$(cat "$STATE/last" 2>/dev/null)" ] && exit 0
echo "$(date) syncing $sum"
OUT=$STATE/out
rm -rf "$OUT" && mkdir -p "$OUT"
# Settings may still be writing; take a copy once the size is stable.
prev=-1
for i in 1 2 3 4 5 6 7 8 9 10; do
  size=$(/system/bin/stat -c %s "$SRC")
  [ "$size" = "$prev" ] && break
  prev=$size; sleep 1
done
cp "$SRC" "$OUT/src.png"
CLASSPATH=$MODDIR/inksync.dex /system/bin/app_process /system/bin local.inkskin.Sync \
  "$OUT/src.png" "$MODDIR/lowbat-overlay.png" "$OUT" || { echo "sync tool failed"; exit 1; }

ok=1
# Boot screen: Magisk mounts the module's copy over /system/media at the next boot.
B=$MODDIR/system/media/bootanimation.zip
cp "$OUT/bootanimation.zip" "$B.new" && chmod 644 "$B.new" &&
  chcon u:object_r:system_file:s0 "$B.new" && mv "$B.new" "$B" || ok=0

# Power-off screens, read by the vendor's ENotePopWindowManagerService.
mkdir -p "$POWEROFF"
for f in poweroff_wallpaper.jpg power_off_low_battery.jpg; do
  cp "$OUT/$f" "$POWEROFF/$f.new" && chown system:system "$POWEROFF/$f.new" &&
    chmod 660 "$POWEROFF/$f.new" && chcon u:object_r:system_data_file:s0 "$POWEROFF/$f.new" &&
    mv "$POWEROFF/$f.new" "$POWEROFF/$f" || ok=0
done

# Ink Home: files/wallpaper.png in its own data, owned by the app. It watches the file.
if [ -d "$HOME_DIR" ]; then
  # Toybox stat: Magisk runs this under busybox, whose stat has no %C (SELinux context).
  owner=$(/system/bin/stat -c %u "$HOME_DIR"); ctx=$(/system/bin/stat -c %C "$HOME_DIR")
  mkdir -p "$HOME_DIR/files"
  chown "$owner:$owner" "$HOME_DIR/files"; chmod 771 "$HOME_DIR/files"; chcon "$ctx" "$HOME_DIR/files"
  W=$HOME_DIR/files/wallpaper.png
  rm -f "$W.new"
  cp "$OUT/home.png" "$W.new" && chown "$owner:$owner" "$W.new" && chmod 600 "$W.new" &&
    chcon "$ctx" "$W.new" && mv "$W.new" "$W" || ok=0
fi

rm -rf "$OUT"
[ "$ok" = 1 ] || { echo "$(date) sync incomplete; will retry on the next change or boot"; exit 1; }
echo "$sum" > "$STATE/last"
echo "$(date) synced"
