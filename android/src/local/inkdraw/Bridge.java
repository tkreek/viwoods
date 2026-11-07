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
    private final Context context;
    private final Vault vault;
    private final InkOverlay ink;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());

    Bridge(Context c, InkOverlay ink) {
        this.ink = ink;
        this.context = c.getApplicationContext();
        this.vault = new Vault(c);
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

    // ---- drawings in the Obsidian vault (see Vault) ----

    @JavascriptInterface
    public boolean hasVaultAccess() {
        return vault.hasAccess();
    }

    /** Opens Android's "All files access" page for this app. */
    @JavascriptInterface
    public void requestVaultAccess() {
        main.post(() -> {
            android.content.Intent i = new android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    android.net.Uri.parse("package:" + context.getPackageName()));
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(i);
        });
    }

    /** The chosen drawings folder, or null. */
    @JavascriptInterface
    public String folder() {
        java.io.File f = vault.folder();
        return f == null ? null : f.getAbsolutePath();
    }

    @JavascriptInterface
    public boolean chooseFolder(String path) {
        return vault.setFolder(path);
    }

    /** "excalidraw.md" inside an Obsidian vault (plugin format), otherwise "excalidraw". */
    @JavascriptInterface
    public String newFileExtension() {
        return vault.isObsidian() ? "excalidraw.md" : "excalidraw";
    }

    @JavascriptInterface
    public String browse(String path) {
        return vault.browse(path);
    }

    @JavascriptInterface
    public String folderSuggestions() {
        return vault.suggestions();
    }

    @JavascriptInterface
    public boolean makeFolder(String parent, String name) {
        return vault.makeFolder(parent, name);
    }

    @JavascriptInterface
    public String listDrawings() {
        return vault.list();
    }

    @JavascriptInterface
    public String lastDrawing() {
        return vault.lastOpened();
    }

    /** File text, or null if it could not be read. */
    @JavascriptInterface
    public String readDrawing(String name) {
        try {
            return vault.read(name);
        } catch (Exception e) {
            Log.w(MainActivity.TAG, "read " + name + " failed", e);
            return null;
        }
    }

    /** Name actually written (a conflict copy if the file changed on disk), or "" on failure. */
    @JavascriptInterface
    public String writeDrawing(String name, String text) {
        try {
            return vault.write(name, text);
        } catch (Exception e) {
            Log.w(MainActivity.TAG, "write " + name + " failed", e);
            return "";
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
