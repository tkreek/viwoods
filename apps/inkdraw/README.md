# Viwoods Excalidraw

Excalidraw as an app for the Viwoods AiPaper e-ink tablet: the real Excalidraw editor bundled to run offline, with a native low-latency pen path for freehand drawing (planned).

## Layout

- `web/` - Vite + React page embedding `@excalidraw/excalidraw` (pinned), with e-ink CSS (no animations, transitions or shadows; square corners; larger buttons). It talks to the app through `window.Android`.
- `android/` - the Android shell (`local.inkdraw`): a full-screen WebView serving `web/dist` from the APK's assets over `https://appassets.androidplatform.net`, plus `Bridge` (load/save of `files/current.excalidraw`, written atomically). `android/res/` holds the app icon, a black-and-white vector pencil drawn as an adaptive icon. The launch splash screen shows it too.
- `scripts/` - builds without Gradle (the Android Gradle Plugin's aapt2 has no aarch64 build): javac + d8 + apktool, our `zipalign.py`, apksigner.
- `deps/` (not committed) - [vw_ink_sdk_unofficial](https://github.com/jdkruzr/vw_ink_sdk_unofficial), pinned by `scripts/fetch-deps.sh`. It has no license file, so it is fetched, never vendored.

## Build and install

```bash
scripts/fetch-deps.sh
scripts/build-app.sh          # -> build/inkdraw.apk
adb install -r build/inkdraw.apk
scripts/build-ink-sample.sh   # the ink SDK's own sample (spike)
```

Tool paths (Android build-tools r35, platform android-33-ext5, apktool 3.0.3, signing key) are in `scripts/env.sh` and default to those set up in `~/Work/viwoods-reader/tools`.
