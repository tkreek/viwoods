# Handoff

Goal: an Excalidraw app that works well on the Viwoods AiPaper (Android 13, firmware 3.15.15, serial TZ240901YMX00166). Approach agreed with the user: real Excalidraw in a WebView, plus a native fast-ink layer for pen freehand that becomes Excalidraw `freedraw` elements on pen-up; e-ink tuning; save into the Obsidian vault.

## Status (2026-11-06)

1. **Fast-ink spike: passed.** The SDK sample (`scripts/build-ink-sample.sh`) on this AiPaper/3.15.15 reports "Viwoods fast ink active" (bound `android.os.enote.ENoteSetting`, `setWritingInputlistener` proxy). The user's test: 4,329 events, 58 strokes, 2,112 renders, 0 failures. (The SDK was validated upstream only on the AiPaper Mini 3.14.5.) Fast-ink strokes do not appear in `screencap`: they go to the panel directly.
2. **Offline Excalidraw app: working.** `local.inkdraw` renders Excalidraw 0.18.1 offline; drawing works; autosave writes `/data/data/local.inkdraw/files/current.excalidraw`. External requests are refused (offline only).
3. **Fast-ink bridge: built, awaiting a real-pen test.** `android/.../InkOverlay.java` sits above the WebView; while `appState.activeTool.type == "freedraw"` (reported by `Bridge.setPenMode`), it runs `ViwoodsInkController`, consumes stylus MotionEvents on the canvas (fingers, the eraser end, and pen taps inside the UI rects reported by the page fall through to the WebView), draws live ink into a bitmap that is a PixelCopy snapshot of the screen (refreshed 350 ms after scene/scroll/zoom changes), and on pen-up sends the points (CSS px, with pressure) to `window.inkBridge.commitStroke`. That builds a `freedraw` element (`viewportCoordsToSceneCoords`, `restoreElements`, `updateScene` with `CaptureUpdateAction.IMMEDIATELY`, so it is undoable). Verified: fast ink starts in the app; a synthetic commit through Chrome DevTools (`adb forward tcp:9333 localabstract:webview_devtools_remote_<pid>`) produced a valid freedraw element (fractional index assigned).
   - **Must target SDK 30**: at targetSdk 33 the app runs as `untrusted_app`, SELinux denies `find WritingProducer`, and the vendor native ink library segfaults (null deref after a 5 s wait). At targetSdk 30 the domain is `untrusted_app_30`, which is allowed.
   Original plan for this step: Overlay a view running `ViwoodsInkController` above the WebView while Excalidraw's active tool is the pen/freedraw (report `appState.activeTool` through the bridge). On pen-up, convert view coordinates to scene coordinates (`scrollX`, `scrollY`, `zoom` from the API; divide by devicePixelRatio, about 2.17 here) and add a `freedraw` element with pressures via `api.updateScene`. Pen touches on Excalidraw UI (toolbar/islands) must still reach the WebView; fingers always go to the WebView (pan/zoom).
4. Then: the pen's eraser end -> Excalidraw eraser; greyscale palette; Obsidian vault save (`/sdcard/Obsidian`, probably needs all-files access or SAF) with multiple drawings; a home-screen entry in Ink Home (viwood-patches repo).

## Gotchas

- APKs targeting API 30+ must store `resources.arsc` uncompressed (`doNotCompress: - arsc` in apktool.yml), or the install fails with `INSTALL_FAILED_VERIFICATION_FAILURE` (integrity parser error in logcat).
- npm 11 skips install scripts (esbuild's postinstall); the build still works because esbuild ships its arm64 binary as an optional dependency.
- Pinned web versions: @excalidraw/excalidraw 0.18.1, react/react-dom 18.3.1, vite 6.4.4, @vitejs/plugin-react 4.3.4.

## Handwriting keyboard (Viwoods smart IME) - 2026-11-06

- The vendor IME (`com.wisky.smartime`) captures pen strokes over the whole screen through the ENote native writing path (`ENoteWriting.setEnabledV2`, owned by one process at a time; -22 means another process holds it). Its own window is only the bottom strip (y 2292-2560).
- Found: the SDK sample app, left running with fast ink active, held the writing ownership, so the IME fell back to its strip. It has been uninstalled. **Our own fast-ink controller must never stay active in the background** (stop on pause: done in `InkOverlay.onPause`).
- Found: pen (and palm) touches outside Excalidraw's text editor also reach the page, and Excalidraw ends editing on a pointerdown elsewhere, closing the IME. `main.jsx` `installHandwritingGuard()` swallows all pointer, touch and mouse events outside `.excalidraw-wysiwyg` and outside the UI while editing. Editing finishes via the toolbar/panels or when the keyboard closes (MainActivity watches IME insets and calls `inkBridge.finishText()`, which blurs the editor). Verified by injection: finger and pen taps and strokes outside keep editing; a toolbar tap ends it. The keyboard-close path is NOT yet verified (the test collided with the user using the tablet).
- Simulated `input stylus` events arrive as pointerType "pen", but their touch/mouse compatibility events carry no stylus flag.
- Safety: `Bridge` copies `current.excalidraw` to `files/backups/drawing-<stamp>.excalidraw` on every app open (keeps 20). At 17:49 the saved scene held a single rectangle; the user's earlier test drawing (box "This is Hi" + strokes) was not in it; the cause is unknown (user clearing or test interference).
- WebView debugging is enabled; drive the page with `adb forward tcp:9333 localabstract:webview_devtools_remote_<pid>` + CDP `Runtime.evaluate`.
