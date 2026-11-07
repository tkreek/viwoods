#!/system/bin/sh
# inkskin late start: keep Ink Home, the boot screen and the power-off screens in step
# with the system wallpaper chosen in Viwoods Settings (see sync.sh).
MODDIR=${0%/*}
LOG=/data/local/inkskin/sync.log
mkdir -p /data/local/inkskin && chmod 700 /data/local/inkskin
exec >>"$LOG" 2>&1
while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done
sh "$MODDIR/sync.sh"
# Settings deletes and rewrites src_paper.png, so watch the directory, not the file.
DIR=/data/user_de/0/com.wisky.setting.se01/files
while true; do
  if [ -d "$DIR" ]; then
    # No event mask: toybox 0.8.6 drops close-write events when one is given (and labels
    # moves the wrong way round). w = written, m/y = moved; sync.sh skips unchanged files.
    /system/bin/inotifyd - "$DIR" 2>/dev/null | while read -r event _ file; do
      case "$event:$file" in
        [wmy]:src_paper.png) sh "$MODDIR/sync.sh" ;;
      esac
    done
  fi
  sleep 30
done
