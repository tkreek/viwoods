# TUI skins for vendor apps

Resource-only restyles of stock Viwoods apps, in the spirit of Omarchy. The
display is black and white, so the skins are about shape, density and type,
not colour. Text uses the system font, iA Writer Mono S, from
[the system skin](../skin/README.md).

| App | Package | Module | Look |
| --- | --- | --- | --- |
| [Paper](paper/tui.py) | `com.wisky.notewriter` 1.8.9 | `inkpaper` | Tiled framed panes (library), framed tool column, square shapes, solid rules, boxed page indicator |
| [Files](files/tui.py) | `com.wisky.viwoods.files` 1.7.0 | `inkfiles` | Modelled on Flea: slim bar with a hairline, dense list rows, borderless grid, thin square popups |
| [Settings](settings/tui.py) | `com.wisky.setting.se01` 2.8.0 | `inksettings` | Stock look; the System Wallpaper list shows Ink Home's pixel art ([one wallpaper everywhere](../skin/README.md#one-wallpaper-everywhere)) |

The Paper and Files skins lowercase the app's own interface strings. Formats, date patterns,
URLs, keys and markup are skipped, and so are strings that could be stored or
transmitted, such as Files' app-type and directory names. Names of notes,
folders and files are data and keep their case.

## How it works

- `lib/tuilib.py`: helpers that edit an `apktool d -s` tree (view attributes,
  dimens, shapes, strings). Every edit fails the build if its target is
  missing or unchanged, so a vendor update can't silently produce a half
  skin.
- `APP/tui.py`: the edits for one app. `APP/skin.conf`: its package, Magisk
  module, system APK path and stock SHA-256.
- `lib/build.sh APP` builds `build/APP/APP-tui.apk` from the private stock
  APK (`local/APP/original/`, decode cached in `local/APP/decoded/`). The build
  verifies that every dex file and native library is byte-identical to stock.
  That keeps the system's precompiled code valid and leaves behaviour
  unchanged. Measured on Paper, cold start and memory were the same as stock.
- `lib/install.sh APP [--now]` (device-changing) stages the APK and a Magisk
  module running `lib/service.sh`. After boot completes, which is after
  PackageManager has scanned the vendor-signed APK, the script bind-mounts the
  skinned APK over the system one in the init and zygote mount namespaces. If
  the stock APK ever changes, for example after a firmware update, it refuses
  and leaves the stock app running. `--now` also mounts immediately, and it
  replaces an earlier hand-mounted build. Log:
  `/data/local/MODULE/boot.log` (`SKIN_ACTIVE <sha256>`). App data is never
  touched.

```sh
make paper && bash apps/tui/lib/install.sh paper --now
make files && bash apps/tui/lib/install.sh files --now
make settings && bash apps/tui/lib/install.sh settings --now
```

## Undo

```sh
adb -s TZ240901YMX00166 shell "su -c 'touch /data/adb/modules/inkpaper/disable'"   # or inkfiles
adb -s TZ240901YMX00166 reboot
```

Remove the `disable` file and reboot to re-enable it.

## Limits

These are set in app code, which the skins don't change:
- Paper: the selected library tab is bold.
- Paper: pen names in the pen popup come from the vendor's shared pen settings.
- Files: the grid always has five columns.
- The ≡ menu in both apps is the vendor's system navigation overlay.
