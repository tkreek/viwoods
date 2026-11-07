package local.inkdraw;

import android.content.Context;
import android.util.Log;
import android.webkit.JavascriptInterface;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** window.Android in the page: load/save the current drawing (.excalidraw JSON). */
public class Bridge {
    private final File file;
    private final File tmp;
    private final InkOverlay ink;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());

    Bridge(Context c, InkOverlay ink) {
        this.ink = ink;
        file = new File(c.getFilesDir(), "current.excalidraw");
        tmp = new File(c.getFilesDir(), "current.excalidraw.tmp");
        backupOnOpen(new File(c.getFilesDir(), "backups"));
    }

    private static final int KEEP_BACKUPS = 20;

    /** Safety net: a timestamped copy of the drawing each time the app opens (last 20 kept). */
    private void backupOnOpen(File dir) {
        if (!file.exists() || file.length() == 0) {
            return;
        }
        try {
            dir.mkdirs();
            String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(new java.util.Date());
            Files.copy(file.toPath(), new File(dir, "drawing-" + stamp + ".excalidraw").toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            File[] all = dir.listFiles((d, n) -> n.endsWith(".excalidraw"));
            if (all != null && all.length > KEEP_BACKUPS) {
                java.util.Arrays.sort(all);
                for (int i = 0; i < all.length - KEEP_BACKUPS; i++) {
                    all[i].delete();
                }
            }
        } catch (IOException e) {
            Log.w(MainActivity.TAG, "backup failed", e);
        }
    }

    @JavascriptInterface
    public String load() {
        try {
            return file.exists() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : null;
        } catch (IOException e) {
            Log.w(MainActivity.TAG, "load failed", e);
            return null;
        }
    }

    /** Atomic write: a crash mid-save never leaves a half-written drawing. */
    @JavascriptInterface
    public synchronized void save(String json) {
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(json.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (IOException e) {
            Log.w(MainActivity.TAG, "save failed", e);
            return;
        }
        if (!tmp.renameTo(file)) {
            Log.w(MainActivity.TAG, "save rename failed");
        }
    }

    // Fast-ink state from the page. JavascriptInterface calls arrive on a WebView thread.

    @JavascriptInterface
    public void setPenMode(boolean on) {
        main.post(() -> ink.setPenMode(on));
    }

    /** rectsJson: [left, top, right, bottom, ...] in CSS pixels. */
    @JavascriptInterface
    public void setUiRects(String rectsJson, float dpr) {
        String body = rectsJson.replaceAll("[\\[\\]\\s]", "");
        String[] parts = body.isEmpty() ? new String[0] : body.split(",");
        float[] flat = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            flat[i] = Float.parseFloat(parts[i]);
        }
        main.post(() -> ink.setUiRects(flat, dpr));
    }

    @JavascriptInterface
    public void setPenWidth(float cssWidth, float dpr) {
        main.post(() -> ink.setPenWidth(cssWidth, dpr));
    }

    @JavascriptInterface
    public void sceneChanged() {
        main.post(ink::sceneChanged);
    }

    @JavascriptInterface
    public void ready() {
        Log.i(MainActivity.TAG, "excalidraw ready");
    }
}
