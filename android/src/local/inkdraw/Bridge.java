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

    Bridge(Context c) {
        file = new File(c.getFilesDir(), "current.excalidraw");
        tmp = new File(c.getFilesDir(), "current.excalidraw.tmp");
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

    @JavascriptInterface
    public void ready() {
        Log.i(MainActivity.TAG, "excalidraw ready");
    }
}
