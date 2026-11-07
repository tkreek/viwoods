# Viwoods Wread highlighting handoff

> Historical development notes. The tablet has since been restored and the reader
> patch now survives reboot through Magisk. See the monorepo's
> [current device state](../../docs/DEVICE_STATE.md) for the authoritative status.
> The intermediate states below are retained as provenance.

## Latest device state — bootloader unlocked, 2026-11-06

The user authorized refreshing/replacing the backup and performing the
bootloader unlock, including its factory reset. This is now complete.

- Fastboot confirmed `unlocked: yes`; Android confirms
  `ro.boot.flash.locked=0`, verified boot `orange`, vbmeta state `unlocked`.
- Android completed boot (`sys.boot_completed=1`, bootanimation stopped) and
  reached `com.wisky.modulebootguide.activity.BootGuideActivity`.
- The factory reset removed user apps and data. Earlier deployment/configuration
  descriptions below are historical; they have **not** been restored yet.
- Replacement backup: `/home/tkreek/Work/viwoods-reader/backups/pre-unlock-current/`.
  Its ~5.7 GiB `data.tar.gz` contains 31,664 verified entries, including notes,
  reader data, shared files and installed APKs. Stock boot/security partition
  copies were checked against device hashes. See `VERIFIED.txt`, `SHA256SUMS`,
  `unlock-log.txt`, and `post-unlock-state.txt`. The previous reader-only backups
  were removed after this replacement passed verification.
- The backup omitted four live Unix sockets. SELinux labels were not preserved;
  restore ownership and run restorecon when restoring app data. Keystore-bound
  credentials may require signing in again. Do not blindly restore old Android
  system/security state over the freshly initialized system.
- Factory `su 0` still works. The reset cleared the vendor ADB unlock property;
  its saved value was reapplied. USB debugging access is available again.
- No Magisk, boot-image patch, or persistent reader hook has been installed.
  Unlocking alone does not restore or persist the highlighting changes.
- Actual firmware unlock details and the endian quirk in `get_unlock_ability`
  are recorded in `research/bootloader/README.md`.

The remaining work, if requested, is restoring user content/apps and configuring
reader persistence on the now-unlocked device.

## Goal and current stopping point

Improve the stock reader's highlighting: preserve the selection start across multiple lines; keep highlighting enabled for successive passages; commit on pen-up with undo; make existing highlights easier to select, adjust, and delete.

The user asked to hand this back to Claude once device access was working. **Device access is now working. No highlighting patch has been implemented or installed.**

## Authorization and device access

The user explicitly approved enabling the vendor ADB debug property: **“You can enable it.”** The reviewed community unlock script was then run successfully against serial `TZ240901YMX00166`.

Debug access is **currently enabled**, intentionally left available for the handoff. USB debugging was already authorized. No network ADB listener was enabled. No root manager, boot changes, or persistent helper was installed.

Confirmed directly on this device:

- Model: `Viwoods AiPaper`
- Android: `13`
- Firmware/build display ID: `3.15.15`
- Build type: `userdebug`
- Fingerprint: `Viwoods AiPaper/Viwoods AiPaper/Viwoods AiPaper:13/TP1A.220624.014/mp1V9:userdebug/release-keys`
- `adb shell id`: uid 2000, SELinux shell domain.
- `adb shell su 0 id`: uid 0, SELinux su domain. Root availability was tested with `id` only.
- `adb pull` now works.
- Last inspected foreground screen was Settings, not a backup prompt.

Examples:

```bash
adb -s TZ240901YMX00166 shell id
adb -s TZ240901YMX00166 shell su 0 id
```

Reviewed community repository and unlock script:

`/tmp/claude-1000/-home-tkreek/db5e426a-bcff-4ff9-9065-9eab79b1ac04/scratchpad/dr-km/viwoods-unlock.sh`

This sets `persist.wisky.hold_enable_adb` to the vendor debug value contained in the script. Unlike the older handoff's uncertainty, it **has now been tested on this Android 13 AiPaper**. Use the script's `off` action when debugging is finished to relock access; this has not yet been done because work is being handed over.

## Original APK and analysis

Project root: `/home/tkreek/Work/viwoods-reader`

- Original APK: `original/Wread-2.10.12.53.apk`
- Size: `424276092` bytes
- SHA-256: `be4c94287299a32dcb8d803919cd83bc8f2ab5a0eabd0c1e9ce53949dae2327b`
- Hash record: `original/SHA256SUMS`
- APK inventory: `analysis/apk-contents.json`
- Readable Java: `analysis/jadx/sources/`
- Decoded manifest, resources, and authoritative smali: `analysis/apktool/`
- Logs: `analysis/jadx.log`, `analysis/apktool.log`

Apktool decoding completed successfully. JADX processed all 10,950 units but exited with 158 decompilation errors. Many relevant reader classes decompiled successfully; consult smali before implementing changes rather than assuming reconstructed Java is exact.

Package is `com.wisky.read`, Wread `2.10.12.53`, versionCode 353. System APK path:

`/product/app/Wread_SE03_2.10.12.53_20260905_21-41-28/Wread_SE03_2.10.12.53_20260905_21-41-28.apk`

The stock app is vendor-signed. It has not been replaced, resigned, disabled, or otherwise modified. Reader data/notes have **not** been backed up: the backup so far is the APK, not the user's annotations or books. Back up relevant data coherently before any experiment that mutates original-reader state.

## Tools prepared locally

Despite the earlier handoff, `jadx` and `apktool` were not installed/on PATH here. Official release artifacts were downloaded into this project and verified against GitHub release SHA-256 digests:

- JADX **1.5.6**: `tools/jadx/bin/jadx`
- apktool **3.0.3**: `tools/apktool_3.0.3.jar`
- Existing system ADB **37.0.0**, Java **27**.
- No reverse-engineering MCP was installed; the CLI tools are working.

JADX needs writable XDG paths in this sandbox. The command used was:

```bash
cd /home/tkreek/Work/viwoods-reader
XDG_CONFIG_HOME="$PWD/tools/xdg/config" \
XDG_CACHE_HOME="$PWD/tools/xdg/cache" \
XDG_DATA_HOME="$PWD/tools/xdg/data" \
JAVA_OPTS='-Xmx2g' \
tools/jadx/bin/jadx --no-res -j 2 -d analysis/jadx \
  original/Wread-2.10.12.53.apk
```

Apktool command used:

```bash
java -Xmx2g -jar tools/apktool_3.0.3.jar d -j 2 --no-debug-info \
  -p tools/apktool-framework -o analysis/apktool \
  original/Wread-2.10.12.53.apk
```

## Relevant code found

Paths below are relative to `analysis/jadx/sources/`.

### Selection engine

`com/foobnix/widget/text/TextSelectionHelper.java`

- `selectText(...)` around line 68: transforms drag coordinates, clears and rebuilds selected words, and chooses single-line versus multi-line selection.
- `handleSingleTapSelection(...)` around line 171.
- `handleMultiTapSelection(...)` around line 181.
- `hasTextAtPoint(...)` tests text under the cursor.
- Multi-line mode uses word rectangles and a coordinate-derived selection rectangle. This is a promising investigation point, **not a confirmed root cause** of the user's losing-the-start issue.

`com/foobnix/widget/image/BasePageImageView.java`

- `selectText(...)` around line 554 delegates to the helper and updates `PageImageState`.
- `isDeviceSelectOnBlank(...)` around line 567.
- `canResumeDeviceSelect(...)` around line 572.
- `onTouchEvent(...)` around line 589 and inner `ImageSimpleGestureListener.onTouchEvent(...)` around line 690 handle stylus down/move/up.
- Down captures `xInit/yInit` unless resuming a selection. Move selects using those initial coordinates. Up dispatches selected-text events and handles existing highlights/eraser behavior.
- Several resume/blank-selection workarounds are keyed to **device ID 2**, rather than just tool type. Inspect real stylus event traces before deciding whether that matters here.

### Highlight persistence and popup

`com/wisky/moduleepub/fragment/BaseReaderFragment.java`

- `deleteMarkText()` around line 721.
- `onMarkText()` around line 754 stores the selected words and persists the annotation asynchronously through `TextAnnotationHelper`.
- `onMarkText$lambda$10(...)` around line 795.
- `deleteMarkTextBYId(...)` around line 935.
- `onAnchorStateChange(...)` around line 1230 schedules the selection popup after 150 ms or clears selection on hide.
- `onEvent(...)` handles `MESSAGE_SELECTED_TEXT` by calling `onSelectText()`; the base implementation of `onSelectText()` is empty, so inspect overrides/call chains.
- `showHideTextSelectors(...)` around line 1451 updates selection handles and selected-highlight state.
- `showSelectedTextPop()` around line 1484 displays the action popup and chooses its state based on new versus existing annotation.

`com/wisky/moduleepub/window/SelectedTextPopupWindow.java`

- `mark()` calls `selectTextImpl.onMarkText()`.
- The mark-button callback adds a new highlight or deletes an existing one according to popup state.
- `cancel()` hides handles and clears selection.

`com/wisky/moduleepub/fragment/WriterFragment.java`

- `onAnchorStateChange(...)` around line 1427 coordinates selection and native writing.
- `setSelectTextType(...)` around line 1455 sets `AppState.isSelectTexByTouch` when PEN is selected and stops freehand writing in that mode.

`com/wisky/moduleepub/fragment/ReaderViewImplFragment.java`

- Methods around lines 1258–1280 enable/disable selection and set `isSupportToolEvent` / `isAllowTextSelection`.

Other relevant areas:

- `com/foobnix/widget/image/PageImageState.java`
- `com/foobnix/widget/text/TextWordsContainer.java`
- `com/wisky/moduleepub/note/TextAnnotationHelper.java`
- `com/wisky/moduleepub/note/TextAnnotationPositionPolicy.java`
- `com/wisky/modulereaddb/db/PageTextAnnotation.java`
- `com/wisky/modulereaddb/ReadConfig.java` — paths are largely built through `MyFileUtils.getExternalFilesDir`; inspect actual storage isolation before installing a renamed clone.
- `com/wisky/moduleread/activity/ReaderMainActivityEx.java` — selection mode controls and cancellation.

`AppState.isSupportSelectMultiLines` defaults to **true**, so simply enabling that flag is unlikely to be the whole fix.

## Implementation considerations / next steps

1. The user was asked whether to prioritize EPUB, PDF, or both; no answer was received before this handoff. The shared engine above is promising, but do not assume both formats have identical paths without tracing them.
2. Reproduce using a disposable sample book/document and observe stylus events and selection state. No reproduction or behavioral tests have been performed yet.
3. Keep a gesture's origin stable; distinguish new selection from adjustment of an existing highlight. Commit only new selections on pen-up; do not accidentally create a duplicate when editing an existing highlight.
4. Reuse the app's annotation persistence/deletion mechanisms for commit and undo, accounting for their asynchronous writes.
5. Prefer an isolated experimental app when feasible. Renaming only the manifest package is insufficient: authorities, permission names, hardcoded package references, vendor integrations, and storage paths need review to avoid provider conflicts or touching stock data.
6. Root is now available if an alternative testing approach is needed, but no system APK replacement, boot modification, injection framework, or persistent root helper has been authorized as a concrete deployment step or installed.

## Community references

- https://github.com/dr-km/viwoods-aipaper
- https://xdaforums.com/t/viwoods-ai-paper-reader-adb-unlock.4790758/
- https://github.com/jdkruzr/vw_ink_sdk_unofficial
- https://github.com/jdkruzr/ViwoodsAppDev

The SDK checkout from the original handoff remains at:

`/tmp/claude-1000/-home-tkreek/db5e426a-bcff-4ff9-9065-9eab79b1ac04/scratchpad/vwsdk`

## Session 2026-11-06: isolated clone pipeline (working)

Decisions from the user: **EPUB first**; test via a **side-by-side clone**.

- Backup of stock internal data: `~/Work/viwoods-reader/backups/wread-data-20261106-1551.tgz` (the 2.1 GB `/sdcard/Android/data/com.wisky.read` is not backed up).
- `scripts/build.sh [--no-patches]` builds `build/wread-lab.apk` (package `com.wisky.readlab`, label "Wread Lab"), applying `patches/*.patch` to the decoded tree. About 1.5 minutes.
- `scripts/clone.py` isolation: renamed package/authorities/custom permissions/own actions; INTERNET and MANAGE_EXTERNAL_STORAGE removed; VIEW and login-state intent filters removed; system login/server provider URIs redirected to a stub provider (`clone-smali/.../LoggedOutUserProvider.smali`) that returns an empty cursor, so the app is a logged-out visitor; the startup all-files-access gates are bypassed (storage helpers still fall back to the clone's private dirs).
- Host is aarch64, so Google's `zipalign` cannot run: `scripts/zipalign.py` replaces it, and signing uses `apksigner --alignment-preserved`. Build-tools r35 are in `~/Work/viwoods-reader/tools/build-tools/` (SHA-1 verified). Local key: `~/Work/viwoods-reader/keys/readlab.jks`.
- Test book: `scripts/make_test_epub.py` (tagged P###.S# sentences). Open it with:
  `adb shell am start -n com.wisky.readlab/com.wisky.moduleread.activity.LocalBookOpenActivity -a android.intent.action.VIEW -d file:///sdcard/Android/data/com.wisky.readlab/files/test/highlight-test.epub -t application/epub+zip`
- Verified: the clone installs, launches with an empty library, and opens and renders the EPUB. No highlighting patch has been written yet.

Code-reading note: in `TextSelectionHelper.selectText` multi-line mode, the first line is matched only by words straddling the pen-down y (case 1). If pen-down lands in the leading between lines, case 1 fails and case 3 selects the whole next line, so the start jumps. This is a hypothesis to confirm with real pen traces (`adb logcat | grep -E 'selectText|buildTapRect|onTouchEvent'`).

## Patch 0001: highlighting (2026-11-06)

User feedback on the stock behaviour: gaps between highlighted words; wants auto-save on pen-up; tapping an existing highlight should bring up the menu.

- Helpers in Java (`helpers/src`), compiled against compile-only stubs (`helpers/stubs`) and shipped as `classes5.dex` by `build.sh` (javac `-XDstringConcat=inline`, d8 `--no-desugaring`; the build fails if any `invokedynamic` slips in).
- `patches/0001-highlighting.patch` hooks:
  - `PageImageView.onDraw` -> `ReadLabHighlight.drawWords`: consecutive words on the same line are drawn as one band (no gaps, no double-painting).
  - `ImageSimpleGestureListener.onTouchEvent` ACTION_UP -> `ReadLabHighlight.onPenUp`: in pen-highlight mode, a tap (<16 px movement) on a saved highlight selects it (state ADDED) and shows its menu, like a finger tap does.
  - `BaseReaderFragment.onAnchorStateChange(true)` -> `ReadLabAutoSave.maybeAutoSave`: a NEW selection in pen-highlight mode (`AppState.isSelectTexByTouch`) is saved immediately via `onMarkText()` and no popup is shown. This runs before the 150 ms popup delay, so a quick next stroke cannot cancel it.
  - Fields made public for the helpers: BasePageImageView `isLongPress`, `isIgnoreClick`, `xInit`, `yInit`, `textSelectionHelper`; BaseReaderFragment `currentSelectedWords`.
- Status: builds, installs, opens the book without verifier errors. Waiting on a real-pen test by the user.

### Patch 0001 update: no handles after pen-up, highlight tool by default

- User feedback: resize handles stayed visible after lifting the pen; the reader should open in highlight mode, not write mode.
- Handles: `maybeAutoSave` runs inside `showHideTextSelectors` -> `hideTextSelectors(false)`, where `hideTextSelectors(true)` is a no-op (anchor not yet visible) and the handles are re-shown afterwards. The save is now posted to the main looper, so `onMarkText()` plus `hideTextSelectors(true)` run after the show sequence. Only some saves worked before because of this ordering.
- Default tool: new hook in `ReaderMainActivityEx.prepareForLoadBook` -> `ReadLabDefaults.selectHighlightTool` checks `rbSelectByPen` before the activity reads it, so books open with `SelectTextType.PEN`.
- `scripts/gen_patch_0001.py`, `gen_patch_0002.py` (library titles) and `gen_patch_0003.py` (no library rail) regenerate the patches from the decoded tree; edit them rather than the `.patch` files.
- Helpers must not access private members across inner classes: javac 11 emits nestmate access, and dex has none without desugaring.
- Logging: the vendor build drops `Log.d`/`LOG.d`. Use `Log.w` with tag `ReadLab` for anything that should show in logcat.
- Verified with simulated stylus input (`adb shell input stylus swipe/tap`): opens in highlight mode; two quick highlights 0.3 s apart both saved, no handles or popup; a pen tap on a highlight opens its menu (with delete), which still shows the handles for resizing.

### Patch 0001 update: word-snapping selection

- User feedback: highlighting grabs whole lines too readily; a tap meant for one word sometimes highlights the whole line.
- Cause (stock `TextSelectionHelper.selectText`): a multi-line drag becomes a rectangle and case 3 takes every word fully inside it vertically. A pen tip that starts slightly above a line or ends slightly below one selects that whole line, and a tap that drifts across a line gap does the same.
- Fix: hook at the start of `selectText` -> `ReadLabSelection.select` (falls back to stock if it returns null). Each end of the stroke snaps to the nearest non-blank word (nearest line by vertical distance, then nearest word on that line); the selection is every word between the two in reading order. Stock word skipping and `startIndex` assignment are reproduced, because `onMarkText` relies on them. `TextSelectionHelper.page` is made public for `TempHolder.textFromPage`.
- This applies to finger long-press selection too.
- Status: built and installed; the user's first strokes on it saved 19-, 6- and 1-word highlights. Awaiting the user's verdict.

### Patch 0001 update: drag responsiveness

- User feedback: lag between the pen moving and the highlight following.
- Profiled with root `simpleperf record -p <pid> -g` during `input stylus swipe` (perf.data in `/data/local/tmp`), plus `dumpsys gfxinfo`.
- Before: frames p50 31 ms / p90 61 ms. About 27% of the UI thread went to blankj `LogUtils` (`PageImageState.resetMatrix` logs on every `getConcatMatrix`, and each call builds a stack-trace header); ReadLabSelection took 16% (rebuilding and transforming every word on each move).
- Fixes:
  - `ReadLabDefaults` switches `LogUtils` off when a book opens, unless the marker file `/sdcard/Android/data/com.wisky.readlab/files/verbose-log` exists. `Learning-APP` logs are therefore gone by default; create the marker to get them back.
  - `ReadLabSelection` caches the page's word list, rects and flat bounds (keyed on the pageText array, the helper and the first word's transformed rect); fills the selection list directly (no per-word `contains()`, no sort); reports "unchanged" when the snapped range is the same.
  - `BasePageImageView.selectText`: returns early (no state update, no redraw) when unchanged; `post(invalidate)` is replaced with an immediate `invalidate()` on the UI thread.
- After: p50 23 ms / p90 28 ms; selection about 6.6% of the UI thread; redraws happen only when the selected range changes.
- Not done: the vendor fast e-ink mode (`CommonLibManager.setAppMode(pkg, 4)`, as pinch-zoom uses) during drags could cut panel latency further but may render the light-blue band poorly. It's an experiment to offer the user.
- Known: overlapping highlights stack and darken (the test page is full of overlapping test highlights).

## Patched stock reader deployed (2026-11-06, non-persistent)

User chose to run the patched code as the real `com.wisky.read`, with their existing library, notes and sync.

- Backups taken first (reader force-stopped): `~/Work/viwoods-reader/backups/wread-data-20261106-1654.tgz` (internal) and `wread-external-20261106-1654/` (`/sdcard/Android/data/com.wisky.read`, 7,950 files, 2.2 GB, plus `Download-Learning/`, 14 files of shared-storage books).
- `scripts/build.sh --stock` builds `build/wread-patched.apk`: the same patch and helpers, no clone transforms, package `com.wisky.read`, signed with the local key.
- `scripts/deploy-stock.sh`: pushes to `/data/local/readlab/wread-patched.apk` (root-owned, `system_file` label), force-stops the reader and bind-mounts it read-only over `/product/app/Wread_SE03_.../Wread_SE03_....apk`. PackageManager is not involved, so there is no signature check and no data risk; the stock odex is simply ignored (checksum mismatch). Verified: the app process's mount namespace sees the patched hash; the bookshelf with the user's library loads without crashes.
- `scripts/undeploy-stock.sh`: force-stop, umount, verify the stock SHA-256 `be4c9428...`.
- **Not persistent:** a reboot restores stock. Re-run `scripts/deploy-stock.sh` after each reboot (needs adb debug access and `su`). Making it survive reboots needs a boot-time hook (e.g. Magisk), which has not been authorised. Never put the patched APK where PackageManager scans it at boot: the signature differs from the recorded vendor one.
- Debug ADB remains enabled (needed for redeploys). The Wread Lab clone is still installed.

## Ink Home: simplified home screen (2026-11-06)

User request: a much simpler home screen, a pretty wallpaper, document names instead of rendered previews, Omarchy theming including the system font. Choices: apps ChatGPT and Obsidian; wallpaper from the Viwoods lock screens; 5 recent notes and 5 recent books.

- Standalone app `home/` (package `local.inkhome`), built by `scripts/build-home.sh` -> `build/inkhome.apk`. Code-only UI (no XML resources); compiled against `tools/platforms/android-33-ext5/android.jar` (platform-33-ext5_r01.zip, SHA-1 verified); d8 with normal desugaring; packaged with apktool (it ships an aapt2 that runs here) plus our zipalign and the same signing key.
- Theme: Omarchy **Solitude** (`/usr/share/omarchy/themes/solitude/colors.toml`), font **iA Writer Mono S** (OFL, `/usr/share/fonts/ttf-ia-writer`, the user's Omarchy monospace font), bundled as assets at build time. Android has no supported way to change the system font for vendor apps without modifying `/system`, so the font applies to Ink Home only.
- Wallpaper: a Viwoods lock-screen illustration extracted from the settings APK (`~/Work/viwoods-launcher/original/com.wisky.setting.se01.apk`, `res/Ws.png`: misty mountains). Others: `res/o0.png` (tree and lake), `res/sc.png` ("A memory..." with mountains), `res/V6.png` (clock bridge), `res/hl1.png` (flower), `res/xc.png` (whale), `res/U42.png` (golfer). Switch with `WALLPAPER=res/o0.png scripts/build-home.sh`. Vendor art and the font are gitignored, not committed.
- Apps row: chatgpt, obsidian, excalidraw (`local.inkdraw`, from ~/Work/viwoods-excalidraw), settings, all.
- Data sources (the same as the vendor launcher `com.wisky.se01`, decompiled in `~/Work/viwoods-launcher/analysis`):
  - Notes: `content://com.wisky.libnotewriter.contentprovider.FileInfoProvider/file_info`, `fileType=20`, sorted by `lastModifiedTime DESC`, skipping `fileState & 4` (deleted). Opened with `com.wisky.notewriter/com.wisky.modulenotetaking.NoteTakingActivity` + extra `EXTRA_NAME_NOTE_ID`, on top of `SidebarNoteManagerActivity`; locked notes (`fileState & 2`) go through `...encrypt.UnlockNoteActivity`.
  - Books: `content://com.wisky.ReadContentProvider/query`, sorted by `upDataTime`; opened with `ReadEpubMainActivity` / `ReadMainActivity` + `filePath`, `fileId`, `fileName`, on top of `BookShelfActivity`.
- Set as default: `adb shell cmd package set-home-activity local.inkhome/.HomeActivity`. Revert: `adb shell cmd package set-home-activity com.wisky.se01/com.wisky.modulerlauncher.LauncherMainActivity` (or Settings > Apps > Default apps > Home app). The vendor launcher is untouched.
- Verified: home renders; tapping a note opens NoteTakingActivity; tapping a book opens the patched reader (log `ReadLab: defaulting to highlight tool` on a real book); the Home key returns to Ink Home.

## Removed apps (2026-11-06)

At the user's request, removed for user 0 with app data kept (`pm uninstall -k --user 0`): `com.wisky.schedule` (Daily planner), `com.wisky.memo` (Memo), `com.wisky.meeting` (Meeting notes). They stay in the system image. Restore any of them with:

    adb shell cmd package install-existing com.wisky.memo

The Wread Lab test clone (`com.wisky.readlab`) was fully uninstalled; rebuild it with `scripts/build.sh` if it's needed for experiments again.

Reboot persistence for the patched reader (investigated 2026-11-06): the bootloader is locked (`ro.boot.flash.locked=1`, verified boot green), so Magisk/boot-image routes would not boot, and unlocking wipes userdata. No init hook runs anything from a writable location. Note `ro.adb.secure` is unset: ADB needs no authorization while the vendor debug unlock is on (over USB), so never enable ADB over TCP. Proposed (awaiting the user): a host-side service that re-runs `scripts/deploy-stock.sh` when the tablet is plugged in.

## Background audit (2026-11-06)

- Battery: negligible app drain since the last charge (all apps < 1 mAh over about 30 h; GMS was the top at 0.09 mAh); no wake locks held; the load average of about 10 comes from MediaTek display/driver kthreads in D state (no CPU).
- Memory was the constraint: 3.9 GB RAM, about 0.9 GB available, 1.3 GB in swap. Applied (user's choice): `pm disable-user --user 0 com.google.android.apps.wellbeing` (undo: `pm enable com.google.android.apps.wellbeing`), `am force-stop com.wisky.se01` (the vendor launcher, 116 MB; still installed as the home fallback; it may be restarted by the system).
- Kept: `com.android.launcher3` (MtkLauncher3QuickStep is the recents provider), Play Store, GMS, captureLog (Knowledge base), dict (reader dictionary). Bluetooth left on (user's choice).

## Snappiness (2026-11-06)

- Window/transition/animator scales were already 0 (vendor default).
- The patched reader ran `run-from-apk` (interpreted/JIT: the stock odex doesn't match the bind-mounted APK). `cmd package compile -m speed -f com.wisky.read` compiles the mounted (patched) code; `deploy-stock.sh` now does this after mounting. Also compiled to `speed`: local.inkhome, local.inkdraw, com.android.launcher3 (recents), md.obsidian. Reinstalling an app resets it to `verify` until background dexopt runs; re-run the compile if it feels slow after an update.
- Cold starts after compiling: reader 1.0 s, Excalidraw 1.35 s, notes 1.0 s (`am start -W`).
