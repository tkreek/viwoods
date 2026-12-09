# Viwoods

Reader improvements, a simplified home screen, and Excalidraw for the Viwoods
AiPaper, with shared build tools and device-restoration documentation.

| Project | Source | Build |
| --- | --- | --- |
| Patched stock reader | `apps/reader/` | `make reader` |
| Ink Home launcher | `apps/home/` | `make home` |
| Excalidraw / InkDraw | `apps/inkdraw/` | `make inkdraw` |
| books: e-reader for a Calibre-Web library, highlights saved to it | `apps/books/` | `make books` ([how it syncs](apps/books/README.md)) |
| Reader boot module | `apps/reader/persistent-reader/` | [Setup and rollback](apps/reader/persistent-reader/README.md) |
| System skin (font, wallpaper sync to Ink Home, boot and power-off) | `apps/skin/` | `make skin` ([install and undo](apps/skin/README.md)) |
| Vendor app skins: Paper, Viwoods Files, Settings wallpapers | `apps/tui/` | `make paper`, `make files`, `make settings` ([install and undo](apps/tui/README.md)) |

The reader adds word-snapped highlighting, automatic saving on pen-up, easier
highlight selection, and faster dragging. Ink Home lists recent notes and books
over a wallpaper. InkDraw combines Excalidraw with the tablet's native ink APIs
and supports drawing files in an Obsidian vault.

## Build

From this directory:

```sh
make check
make home
make inkdraw
make reader
```

Outputs are `apps/home/build/inkhome.apk`, `apps/inkdraw/build/inkdraw.apk`, and
`apps/reader/build/wread-patched.apk`. `make reader-lab` builds the isolated
experimental reader instead. Builds do not install, flash, or reset the tablet.

The existing local tools are configured on this machine. A fresh checkout also
needs Java, Node/npm, Python with Pillow, Android build tools/platform files,
apktool, a signing key, and the owner's stock APKs/decoded reader tree. These
large or private inputs are deliberately excluded from Git:

```text
local/
  reader/       stock reader APK, decoded analysis, tools, keys, verified backup
  launcher/     vendor launcher/settings APKs, analysis, extracted wallpapers
  legacy/       preserved original working directories and Git repositories
```

`VIWOODS_RE`, `VIWOODS_TOOLS`, and `SETTINGS_APK` can override the local input
locations. InkDraw additionally supports `KEYSTORE`, `KEYPASS`, and `SERIAL`.
Ink Home uses the locally installed iA Writer Mono S font at build time.

## Device

See [current device state](docs/DEVICE_STATE.md) for restoration verification,
boot-image details, root access, and the reader's reboot-persistence behavior.
The full verified pre-unlock backup is in
`local/reader/backups/pre-unlock-current/`; it is not part of this repository's
tracked files.

After rebuilding the reader, stage its boot module with:

```sh
python3 apps/reader/scripts/install-reader-module.py
adb -s TZ240901YMX00166 reboot
```

This is a device-changing action. It requires the already configured Magisk/root
environment described in the device notes. The historical backup/unlock/restore
scripts are retained for provenance; they are not routine build commands and
must not be used to repeat the factory reset or overwrite the preserved backup.

## History and compatibility

Both original Git histories are preserved, including their original commit IDs:
14 reader/launcher commits and 6 InkDraw commits. The former working directories
were retained under ignored `local/legacy/`. The old workspace names remain
symlinks to their new locations, so earlier paths and notes still resolve.

The generated web bundle was removed from the current tracked tree; rebuilding
InkDraw generates it from the pinned npm dependencies. No remote repository has
been configured or published.
