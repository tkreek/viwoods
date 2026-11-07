# Ink skin

Carries Ink Home's Omarchy "Solitude" look into the rest of the system:

- **System font:** iA Writer Mono S (the desktop's font) replaces Roboto as
  `sans-serif`, `sans-serif-condensed` and `monospace`, with its real bold and
  italic files. Stock Roboto is kept as the first fallback for glyphs iA Writer
  lacks, followed by the usual Noto fallbacks. Apps that ship their own fonts
  are unaffected; book text in the reader keeps the book's font.
- **One wallpaper everywhere:** the wallpaper applied in Viwoods Settings →
  General → Wallpaper and Signature is also Ink Home's background, the boot
  screen and the power-off screens.

## One wallpaper everywhere

The System Wallpaper list in Viwoods Settings shows Ink Home's pixel art
([`apps/home/wallpapers.tsv`](../home/wallpapers.tsv)). These come
from the [Settings skin](../tui/README.md) (`inksettings`). Long-press the clock
on Ink Home to open that page.

Applying a wallpaper there (a system one or a Local Image) sets the lock screen,
with the handwritten signature merged in by Settings. Settings also saves the
plain image as `/data/user_de/0/com.wisky.setting.se01/files/src_paper.png`.
This module's `service.sh` watches that file with `inotifyd`. On a change,
`sync.sh` runs `inksync.dex` (source in `sync/`) through `app_process`. The tool
scales the image to cover 1920×2560 on white and writes:

- Ink Home's `files/wallpaper.png`, owned by the app. Ink Home watches the file
  and redraws.
- The module's `system/media/bootanimation.zip`, a single stored frame. Magisk
  mounts it at the next boot.
- `/data/local/iflytek/wallpaper/poweroff_wallpaper.jpg` and
  `power_off_low_battery.jpg`, the latter with the low-battery line
  (`lowbat-overlay.png`) on top. The vendor's `ENotePopWindowManagerService`
  reads both; a missing or invalid file falls back to the stock image.

A sync takes about 6 seconds. It is skipped when the image hasn't changed since
the last one. It also runs at boot and after `install.sh`. Log:
`/data/local/inkskin/sync.log`.

## Build

```sh
make skin
```

Outputs `build/inkskin/`, the Magisk module tree. The built-in boot screen and
the power-off previews in `build/screens/` use London Thames
(`SCREEN_WALLPAPER=<name from wallpapers.tsv>` to change); the first sync
replaces them on the device. The stock `fonts.xml` and `bootanimation.zip` are
read from the ignored `local/skin/stock/`. They were pulled from the device
before the module was installed. Once the module is active, `/system` shows the
skin's copies, so don't pull them again.

## Install (device-changing)

```sh
bash apps/skin/scripts/install.sh   # Magisk module; fonts on reboot, wallpaper sync now
```

The module overlays `/system/etc/fonts.xml`, adds four font files to
`/system/fonts`, and replaces `/system/media/bootanimation.zip`, all through
Magisk's systemless mount. The wallpaper watcher starts at the next boot.

## Undo

```sh
adb -s TZ240901YMX00166 shell "su -c 'touch /data/adb/modules/inkskin/disable'"   # then reboot
adb -s TZ240901YMX00166 shell "su -c 'rm /data/local/iflytek/wallpaper/po*'"     # power-off screens
```

To restore the stock sleep screen, pick "Transparent wallpaper" (the original
setting) in Wallpaper and Signature.

If a bad `fonts.xml` ever stops the system from booting, ADB and Magisk's
`su` still work during the boot loop. Disable the module as shown above and
reboot. The build parses the generated XML and fails on malformed output.

The vendor's own Display → Font style switcher (`persist.sys.custom_font`)
also still works. It overrides this skin's font for Java UI only, using a
single font file with synthetic bold and italic. Leave it on
"Roboto-Regular", which means "system", to keep this skin's font.
