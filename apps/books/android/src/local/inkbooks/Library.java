package local.inkbooks;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Books on the tablet and their reading state, and the upload queue.
 *
 *   files/books/{id}.epub   the book, downloaded from the server on first open
 *   files/books/{id}.json   its state, written by the page: {book, position, highlights,
 *                           highlightsHtml, opened}. Highlights are the page's own format; the
 *                           page also renders them to highlightsHtml for the server column.
 *   files/pending.json      {id: {"position": stamp, "highlights": stamp}} not yet uploaded;
 *                           an upload clears a flag only if no newer save re-stamped it
 *
 * The local copy is the truth while reading offline; the queue is retried on every save,
 * on resume, and after a failure (with backoff).
 */
final class Library {
    private static final String PREFS = "server";
    private static final long RETRY_MS = 60_000;

    private final Context context;
    private final File dir;
    private final File pendingFile;
    private final SharedPreferences prefs;
    final Server server = new Server();
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable retry = this::sync;
    private boolean syncQueued;

    Library(Context c) {
        context = c.getApplicationContext();
        dir = new File(c.getFilesDir(), "books");
        dir.mkdirs();
        pendingFile = new File(c.getFilesDir(), "pending.json");
        prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        server.configure(prefs.getString("url", null), prefs.getString("user", null), prefs.getString("pass", null));
    }

    // ---- account ----

    boolean signedIn() {
        return server.configured();
    }

    String account() {
        return prefs.getString("user", "") + " @ " + prefs.getString("url", "");
    }

    /** Checks the login against the server, then keeps it. Returns "" or an error message. */
    String signIn(String url, String user, String pass) {
        url = url.trim();
        if (!url.startsWith("http")) {
            url = "https://" + url;
        }
        server.configure(url, user.trim(), pass);
        try {
            server.login();
        } catch (IOException e) {
            Log.w(MainActivity.TAG, "sign in failed", e);
            server.configure(prefs.getString("url", null), prefs.getString("user", null), prefs.getString("pass", null));
            return e.getMessage() == null ? e.toString() : e.getMessage();
        }
        prefs.edit().putString("url", url.replaceAll("/+$", "")).putString("user", user.trim())
                .putString("pass", pass).apply();
        return "";
    }

    void signOut() {
        prefs.edit().clear().apply();
        server.configure(null, null, null);
    }

    // ---- local books ----

    File epub(int id) {
        return new File(dir, id + ".epub");
    }

    private File stateFile(int id) {
        return new File(dir, id + ".json");
    }

    /** Downloads the book if it isn't on the tablet yet. */
    File fetch(int id) throws IOException {
        File f = epub(id);
        if (!f.exists()) {
            server.download("/download/" + id + "/epub/" + id + ".epub", f);
        }
        return f;
    }

    synchronized JSONObject state(int id) {
        try {
            return new JSONObject(read(stateFile(id)));
        } catch (IOException | JSONException e) {
            return new JSONObject();
        }
    }

    /** Books on the tablet, most recently opened first: [{book, position, opened, highlightCount}]. */
    synchronized JSONArray local() {
        return local(dir);
    }

    static JSONArray local(File dir) {
        File[] files = dir.listFiles((d, n) -> n.endsWith(".json"));
        JSONObject[] list = new JSONObject[files == null ? 0 : files.length];
        for (int i = 0; i < list.length; i++) {
            try {
                JSONObject s = new JSONObject(read(files[i]));
                JSONObject o = new JSONObject();
                o.put("book", s.optJSONObject("book"));
                o.put("position", s.optJSONObject("position"));
                o.put("opened", s.optLong("opened"));
                JSONArray h = s.optJSONArray("highlights");
                o.put("highlightCount", h == null ? 0 : h.length());
                list[i] = o;
            } catch (IOException | JSONException e) {
                list[i] = new JSONObject();
            }
        }
        Arrays.sort(list, (a, b) -> Long.compare(b.optLong("opened"), a.optLong("opened")));
        JSONArray out = new JSONArray();
        for (JSONObject o : list) {
            if (o.has("book")) {
                out.put(o);
            }
        }
        return out;
    }

    /** Saves the page's state for a book and queues what changed for upload. */
    synchronized void save(int id, String json, boolean position, boolean highlights) {
        try {
            write(stateFile(id), json);
            RecentProvider.changed(context);
            if (position || highlights) {
                JSONObject pending = pending();
                JSONObject p = pending.optJSONObject(String.valueOf(id));
                if (p == null) {
                    p = new JSONObject();
                }
                long stamp = System.nanoTime();
                if (position) {
                    p.put("position", stamp);
                }
                if (highlights) {
                    p.put("highlights", stamp);
                }
                pending.put(String.valueOf(id), p);
                write(pendingFile, pending.toString());
            }
        } catch (IOException | JSONException e) {
            Log.e(MainActivity.TAG, "save " + id + " failed", e);
        }
        if (position || highlights) {
            sync();
        }
    }

    synchronized void remove(int id) {
        epub(id).delete();
        RecentProvider.changed(context);
    }

    synchronized boolean isPending(int id, String what) {
        JSONObject p = pending().optJSONObject(String.valueOf(id));
        return p != null && p.optLong(what) != 0;
    }

    synchronized int pendingCount() {
        return pending().length();
    }

    // ---- upload ----

    /** Uploads everything queued, off the main thread. */
    void sync() {
        synchronized (this) {
            if (syncQueued || !signedIn()) {
                return;
            }
            syncQueued = true;
        }
        main.removeCallbacks(retry);
        net.execute(() -> {
            synchronized (this) {
                syncQueued = false;
            }
            boolean failed = false;
            JSONObject pending;
            synchronized (this) {
                pending = pending();
            }
            for (java.util.Iterator<String> it = pending.keys(); it.hasNext(); ) {
                String key = it.next();
                int id = Integer.parseInt(key);
                JSONObject what = pending.optJSONObject(key);
                JSONObject s = state(id);
                try {
                    long posStamp = what == null ? 0 : what.optLong("position");
                    long hlStamp = what == null ? 0 : what.optLong("highlights");
                    if (posStamp != 0) {
                        JSONObject pos = s.optJSONObject("position");
                        if (pos != null && !pos.optString("cfi").isEmpty()) {
                            server.setBookmark(id, pos.optString("cfi"));
                        }
                        done(id, "position", posStamp);
                    }
                    if (hlStamp != 0) {
                        if (server.setHighlights(id, s.optString("highlightsHtml"))) {
                            done(id, "highlights", hlStamp);
                        } else {
                            Log.i(MainActivity.TAG, "no " + Server.COLUMN_LABEL + " column yet; keeping highlights queued");
                            failed = true;
                        }
                    }
                } catch (IOException e) {
                    Log.w(MainActivity.TAG, "upload " + id + " failed: " + e);
                    failed = true;
                }
            }
            if (failed) {
                main.postDelayed(retry, RETRY_MS);
            }
        });
    }

    /** Runs a server read off the main thread. */
    void background(Runnable r) {
        net.execute(r);
    }

    private synchronized void done(int id, String what, long stamp) {
        try {
            JSONObject pending = pending();
            JSONObject p = pending.optJSONObject(String.valueOf(id));
            if (p != null && p.optLong(what) == stamp) {
                p.remove(what);
                if (p.length() == 0) {
                    pending.remove(String.valueOf(id));
                }
                write(pendingFile, pending.toString());
            }
        } catch (IOException e) {
            Log.e(MainActivity.TAG, "pending write failed", e);
        }
    }

    private JSONObject pending() {
        try {
            return new JSONObject(read(pendingFile));
        } catch (IOException | JSONException e) {
            return new JSONObject();
        }
    }

    // ---- files ----

    static String read(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int off = 0;
            int n;
            while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) {
                off += n;
            }
            return new String(b, 0, off, StandardCharsets.UTF_8);
        }
    }

    /** Write to a temporary file, then rename, so a crash never leaves half a file. */
    static void write(File f, String s) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (OutputStream o = new FileOutputStream(tmp)) {
            o.write(s.getBytes(StandardCharsets.UTF_8));
        }
        if (!tmp.renameTo(f)) {
            throw new IOException("cannot write " + f);
        }
    }
}
