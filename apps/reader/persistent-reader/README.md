# Reboot-persistent Wread patch

The AiPaper now uses official Magisk 31.1 on active slot `boot_b`. The original
stock boot images remain in the monorepo's ignored
`local/reader/backups/pre-unlock-current/partitions`.
The final boot image uses **unmodified official Magisk binaries**. This firmware
sets `ro.boot.force_normal_boot=1`, which current Magisk handles before checking
for recovery binaries; the older community binary-string workaround is not needed.
Encryption and verity options were retained, and SELinux remains enforcing.

This module has `skip_mount` set. It waits for Android's completed-boot flag,
then mounts the patched APK over the original in init/zygote mount namespaces.
PackageManager must scan the original vendor-signed APK first: the patched APK
has a different signing certificate and must never be overlaid during that scan.

The script checks both stock and patched APK hashes, skips a reader version it
doesn't recognize, tolerates zygote PID replacement, and optimizes the patched
reader after mounting. It clears only the reader's generated ART artifacts first
because stock boot cached four dex files and the patch contains five.
Log: `/data/local/readlab/boot.log`.

## Update the patched reader

From the monorepo root, run `make reader`, then
`python apps/reader/scripts/install-reader-module.py` and reboot. The installer uses atomic
APK replacement so an already-mounted reader keeps its existing inode until the
next reboot. It does not remove an existing module `disable` flag.

## Disable and return to the stock reader

```sh
adb -s TZ240901YMX00166 shell "su -c 'touch /data/adb/modules/inkreader/disable'"
adb -s TZ240901YMX00166 reboot
```

To re-enable it, remove that `disable` file with `su -c` and reboot again.
The reader's saved data is retained in either case. Magisk remains installed.

For full boot-image rollback, enter bootloader mode and flash the verified stock
`boot_b.img` to **boot_b only**. Do not relock the bootloader with a modified boot
image. Firmware or Magisk upgrades require reviewing compatibility again.

Root syntax is now `adb shell "su -c 'COMMAND'"`. The old factory syntax
`su 0 COMMAND` in historical backup/unlock/manual-deployment scripts no longer
applies. Those one-off scripts record the pre-Magisk workflow; do not rerun the
unlock script or overwrite the preserved pre-unlock backup.

The Magisk APK was verified against the SHA-256 digest from its official GitHub
release. See `build/magisk/release.json`, `patch-log-official-init.txt`, and
`flash-official-log.txt` for the exact version and boot preparation output.
