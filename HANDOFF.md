# Handoff

Goal: an Excalidraw app that works well on the Viwoods AiPaper (Android 13, firmware 3.15.15, serial TZ240901YMX00166). Approach agreed with the user: real Excalidraw in a WebView, plus a native fast-ink layer for pen freehand that becomes Excalidraw `freedraw` elements on pen-up; e-ink tuning; save into the Obsidian vault.

## Status (2026-11-06)

1. **Fast-ink spike: passed.** The SDK sample (`scripts/build-ink-sample.sh`) on this AiPaper/3.15.15 reports "Viwoods fast ink active" (bound `android.os.enote.ENoteSetting`, `setWritingInputlistener` proxy). The user's test: 4,329 events, 58 strokes, 2,112 renders, 0 failures. (The SDK was validated upstream only on the AiPaper Mini 3.14.5.) Fast-ink strokes do not appear in `screencap`: they go to the panel directly.
2. **Offline Excalidraw app: working.** `local.inkdraw` renders Excalidraw 0.18.1 offline; drawing works; autosave writes `/data/data/local.inkdraw/files/current.excalidraw`. External requests are refused (offline only).
3. **Next: fast-ink bridge.** Overlay a view running `ViwoodsInkController` above the WebView while Excalidraw's active tool is the pen/freedraw (report `appState.activeTool` through the bridge). On pen-up, convert view coordinates to scene coordinates (`scrollX`, `scrollY`, `zoom` from the API; divide by devicePixelRatio, about 2.17 here) and add a `freedraw` element with pressures via `api.updateScene`. Pen touches on Excalidraw UI (toolbar/islands) must still reach the WebView; fingers always go to the WebView (pan/zoom).
4. Then: the pen's eraser end -> Excalidraw eraser; greyscale palette; Obsidian vault save (`/sdcard/Obsidian`, probably needs all-files access or SAF) with multiple drawings; a home-screen entry in Ink Home (viwood-patches repo).

## Gotchas

- APKs targeting API 30+ must store `resources.arsc` uncompressed (`doNotCompress: - arsc` in apktool.yml), or the install fails with `INSTALL_FAILED_VERIFICATION_FAILURE` (integrity parser error in logcat).
- npm 11 skips install scripts (esbuild's postinstall); the build still works because esbuild ships its arm64 binary as an optional dependency.
- Pinned web versions: @excalidraw/excalidraw 0.18.1, react/react-dom 18.3.1, vite 6.4.4, @vitejs/plugin-react 4.3.4.
