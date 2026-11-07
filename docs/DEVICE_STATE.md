# AiPaper device state

Device: Viwoods AiPaper, serial `TZ240901YMX00166`, Android 13, firmware 3.15.15.

## Restored data

The pre-unlock backup was refreshed and verified before the user-authorized
bootloader unlock/factory reset. Restoration has completed:

- Reinstalled all 23 saved APK packages/updates, including Ink Home, InkDraw,
  Obsidian, and ChatGPT.
- Restored selected credential/device-protected app data and all saved shared
  files, with old app IDs translated to the new IDs and SELinux contexts repaired.
- Verified 11,498 notes/reader/shared-storage files against their saved SHA-256
  hashes. The notes and reader SQLite databases passed quick checks.
- Saved database baselines: 274 note/folder records, 894 page resources, 26 book
  records, and 98 text annotations. Existing handwritten notes and an EPUB were
  opened and visually checked after restoration.
- Restored 110 explicit app-operation settings and previous runtime grants.
  Ink Home is the default launcher. See "Removed apps" below for the
  current list of removed and disabled apps.
- Reloaded the vendor account provider after restoration; the previous Viwoods
  account session and libraries are visible. Other apps may still need sign-in
  where credentials depend on keys cleared by the reset.

Android's fresh system credentials and keys were retained. No old Android
system/security directory was blindly restored. Disposable extraction/transfer
staging was removed after verification; the verified backup remains intact at
`local/reader/backups/pre-unlock-current/`.

## Removed apps

Kept by design: patched reader (`com.wisky.read`) and its dictionary
(`com.wisky.dict`), Paper (`com.wisky.notewriter`), InkDraw, Ink Home, Magisk,
the handwriting and Latin keyboards, Viwoods Settings, Viwoods AI, the Viwoods
app store, FM Radio, Clock, Google Keep, NYT, The Economist, Calibre-Web Companion,
Chrome, Obsidian, and ChatGPT.

Google Play services, Google Services Framework, and Play Store were disabled
after the restore and were re-enabled with `pm enable` (2026-11-07) so Keep and
Chrome sign-in work; a Google account still has to be added on the device.

**Vendor/system apps removed for user 0 with data kept** (`pm uninstall -k --user 0`).
They remain in the system image; restore one with
`adb shell cmd package install-existing <package>`:

- `com.wisky.schedule`, `com.wisky.memo`, `com.wisky.meeting` (earlier session)
- `com.amazon.kindle`, `com.marvel.unlimited`, `com.microsoft.office.onenote`,
  `com.vitalsource.bookshelf`, `wp.wattpad`
- `com.debug.loggerui`, `com.mediatek.gnss.nonframeworklbs`,
  `com.android.quicksearchbox`, `com.android.calendar`,
  `com.google.android.apps.turbo`
- `com.wisky.email`, `com.wisky.screencast`,
  `com.wisky.transfer`, `com.wisky.lantransfer`, `com.wisky.captureLog`
  (Knowledge Base clipping), `com.viwoods.viwoodsrepository` (Knowledge Base)
- Keyboards: `com.wisky.wiskyime` (Pinyin), `com.wisky.wiskyime.korean`,
  `com.wisky.wiskyime.mozc`, `com.google.android.inputmethod.pinyin`

- Second pass: MediaTek factory/test tools (`com.mediatek.aovtestapp`,
  `.atmwifimeta`, `.autodialer`, `.emcamera`, `.lbs.em2.ui`, `.sensorhub.ui`,
  `.simrecovery`, `.ygps`, `.miravision.ui`), MediaTek background services
  (`com.mediatek.voicecommand`, `.voiceunlock`, `.location.mtkgeofence`,
  `.location.lppe.main`), `com.android.emergency`,
  `com.google.android.configupdater`, `com.android.egg`,
  `com.android.dreams.basic`, `com.android.wallpaper.livepicker`,
  `com.android.wallpaperpicker`, `com.android.wallpapercropper`,
  `com.android.musicfx`, `com.android.bluetoothmidiservice`,
  `com.android.traceur`, `com.android.bips`,
  `com.android.printservice.recommendation`, `com.android.bookmarkprovider`,
  `com.android.dynsystem`, `com.android.inputmethod.latin` (AOSP keyboard),
  `com.google.android.apps.restore`, `com.google.android.onetimeinitializer`,
  `com.google.android.syncadapters.calendar`. Verified afterwards with a reboot:
  clean boot, no crashes, reader patch active, Ink Home is home.

Deliberately kept: Engineer Mode (`com.mediatek.engineermode`, hardware
diagnostics), telephony services and providers (queried by the system even
without a SIM), print spooler, `com.wisky.ocr` (Paper handwriting recognition),
`com.wisky.share`, `com.wisky.viwoods.choosefile`, and the stock launchers
(`com.android.launcher3` provides the recents screen; `com.wisky.se01` is the
fallback home).

NYT is blocked from running in the background (`cmd appops set com.nytimes.android
RUN_ANY_IN_BACKGROUND ignore`, `am set-standby-bucket com.nytimes.android
restricted`). Undo with `RUN_ANY_IN_BACKGROUND allow` and bucket `active`.

- Later: `org.mozilla.firefox` (Firefox).

Android Files (`com.android.documentsui`) is hidden rather than removed: only its
launcher entry is disabled (`su -c 'pm disable --user 0
com.android.documentsui/.LauncherActivity'`; undo with `pm enable`). It is also
the system file/folder picker used by Obsidian, Chrome, ChatGPT and Paper imports.

Installed later: kleeamp 0.5.10 (`stream.cliamp.mobile`, the Android client of
cliamp), from its GitHub release. The APK's SHA-256 and signing key (`8b1326b1…`)
were checked against the published values.

`com.google.android.apps.wellbeing` remains disabled (`pm enable` to undo).

**User-installed apps fully uninstalled**, including their data (reinstall from
an APK to restore): Google Docs, Contact Keys, Play Protect verifier
(`com.google.android.verifier`), KOReader, Librera, Kobo, Libby, Plexamp, Chess.

The reader, Paper, InkDraw, Settings, and Ink Home were relaunched afterwards
without crashes, and a book opened with the patch active. When a book opens, the
reader logs `Failed to find provider info for com.wisky.FloatingContentProvider`;
this is the removed clipping app and is not an error.

## System skin

Magisk module `inkskin` ([apps/skin](../apps/skin/README.md)) makes iA Writer
Mono S the system sans-serif and monospace font and replaces the boot screen.
Since 2026-11-07 there is one wallpaper everywhere: the one applied in Viwoods
Settings → Wallpaper and Signature (whose System Wallpaper list now shows the
pixel art, from the `inksettings` skin) is the lock screen, and the module's
watcher syncs it to Ink Home, the boot screen and the power-off screens in
`/data/local/iflytek/wallpaper/`. Current: London Thames. Verified: applying a
wallpaper in Settings updated Ink Home within about 6 seconds, and the boot
screen followed after a reboot; watcher log `/data/local/inkskin/sync.log`.
The Local Image wallpaper picker needs Viwoods Files, which is installed. The quick-settings panel still shows tiles for
removed apps (Memo, WLAN Transfer, WLAN Cast), which are hard-coded in the
vendor SystemUI.

## TUI skins (Paper, Viwoods Files, Settings)

Magisk module `inkpaper` ([apps/tui](../apps/tui/README.md)) bind-mounts a
resources-only restyle of Paper after boot (tiled framed panes, square shapes,
solid rules, lowercase labels). Stock dex and native libraries are unchanged.
Verified after a reboot: `SKIN_ACTIVE` in `/data/local/inkpaper/boot.log`,
no crashes, and Ink Home still lists notes.

Viwoods Files was restored (`cmd package install-existing com.wisky.viwoods.files`)
and is skinned the same way by module `inkfiles`, in the style of Flea, Omarchy's
file manager: slim bar, hairline rules, dense list rows, borderless grid. Its
view setting was switched from grid to list. Log: `/data/local/inkfiles/boot.log`.

Viwoods Settings is bind-mounted by module `inksettings` with only its System
Wallpaper images replaced (the pixel art in the first six slots; no logo since 2026-11-07). Verified after a reboot: `SKIN_ACTIVE` in
`/data/local/inksettings/boot.log`, no crashes.

## Boot and reader persistence

- Bootloader unlocked; Android verified boot is orange. SELinux is enforcing.
- Active slot: `b`. Official Magisk 31.1 is installed using the tablet's own stock
  `boot_b` image; the final image uses unmodified official Magisk binaries.
- Original kernel retained; encryption and verity options retained. No vbmeta
  partition was flashed. The inactive slot was not changed.
- Boot image SHA-256:
  `205e2d7679c0f283f85c71f3828e5ffd47aec402892ac1503efb3122b0b32829`.
- Patched reader SHA-256 (since 2026-11-07: real library titles, no left rail):
  `d10b1685cee681fcb84f00c91edecd513cf168e778eb14e4208f4ae965d48110`.
- The `inkreader` module applies the reader bind mount after completed boot,
  after PackageManager checks the original vendor signature. The patch was
  verified active after installation and again after an ordinary reboot without
  redeployment.
- The module clears only this reader's generated ART artifacts before compiling:
  boot scans the stock four-dex APK, whereas the patch adds a fifth helper dex.
  Reusing that stock VDEX would make native optimization fail.
- Main restored apps were compiled for native execution. The temporary
  `pm.dexopt.install=verify` setting used during bulk installation was returned
  to its original `speed-profile` value.

Runtime log: `/data/local/readlab/boot.log`. Module source and disable/rollback
commands: [persistent-reader README](../apps/reader/persistent-reader/README.md).

## Root and recovery

USB debugging remains enabled for this work. No network ADB listener was enabled.
Root now uses Magisk syntax:

```sh
adb -s TZ240901YMX00166 shell "su -c 'id'"
```

The shell UID has the same root access it had before Magisk. USB debugging was
returned to its normal shell identity after setup.

The verified stock boot images remain in the backup's `partitions/` directory.
There is also an on-device stock boot backup under `/data/magisk_backup_*`.
Do not relock the bootloader while a modified boot image is installed.

Historical investigations are retained in `apps/reader/HANDOFF.md`,
`apps/reader/research/bootloader/`, `apps/inkdraw/HANDOFF.md`, and
`docs/history/reader-analysis-handoff.md`. Those describe earlier intermediate
states; this file is the current-state reference.
