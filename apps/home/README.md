# Ink Home

A simplified AiPaper home screen. It has a full-height wallpaper, a
clock, and an Omarchy "Solitude" panel listing recent notes and books plus
quick app links, set in iA Writer Mono S. The panel is about 68% opaque, so the
wallpaper shows through. "+ new" is a filled button. The wallpaper runs under a
transparent status bar. The status icons (time, Wi-Fi, battery) are white, on a
small tab in the top-right corner styled like the panel.

**Wallpaper.** Ink Home shows the system wallpaper: the one applied in Viwoods
Settings → General → Wallpaper and Signature, which is also the lock, boot and
power-off screen. Long-press the clock to open that page. The `inkskin` module
copies the applied image to `files/wallpaper.png` and Ink Home redraws when it
changes ([how](../skin/README.md#one-wallpaper-everywhere)). Before the first sync
it shows a built-in copy of the first wallpaper below.

`wallpapers.tsv` is also the source of the System Wallpaper list (the
[Settings skin](../tui/README.md) fills its first six slots). In order:

1. London Thames, New York and Steam station, from
   [simoz/omarchy-1800-theme](https://github.com/simoz/omarchy-1800-theme)
2. Alpine, from [simoz/omarchy-outpost-theme](https://github.com/simoz/omarchy-outpost-theme)
3. Orchard stop, from [simoz/omarchy-haven-theme](https://github.com/simoz/omarchy-haven-theme)
4. The vendor's misty mountains (last)

The pixel art is MIT-licensed. `wallpapers.tsv` lists each image's URL at a
pinned commit, its SHA-256, and a 3:4 crop. The crop places the subject above
the panel, because the clock's dark text needs a light sky behind it.
`scripts/make_wallpapers.py` downloads each image once into the ignored
`local/home/wallpapers/`, verifies it, crops it, and converts it to 1920×2560
grayscale. To add a wallpaper, add a line to `wallpapers.tsv`.

Build from the monorepo root with `make home`. Output: `build/inkhome.apk` in
this app directory. The vendor's misty mountains are copied from the local
settings APK at build time, and the font from the host's installed font files.
`SETTINGS_APK` and `WALLPAPER` select the vendor APK and image resource, for
example `WALLPAPER=res/o0.png make home`.

The "all" app list hides Android's own Settings (Viwoods Settings is the one to
use; the system one still opens from other apps) and shortens Calibre-Web
Companion to "calibre" and the reader ("Learning") to "library". Both are set in `AppsActivity.java` (`HIDDEN`, `NAMES`).

The launcher reads the vendor's exported notes provider and opens notes with
their existing document IDs. Books come from the [books app](../books/README.md)
when it is installed: the books most recently opened there, with progress, read
from its provider (`content://local.inkbooks.recent/books`, guarded by a
signature permission both apps' shared key satisfies). Tapping one opens it in
the books app; "books ›" opens the app. Without the books app, the list falls
back to the Viwoods reader's provider. It does not migrate or duplicate
content.

Reinstalling Ink Home makes Android forget it as the default launcher; restore
it with `adb shell cmd package set-home-activity local.inkhome/.HomeActivity`.
