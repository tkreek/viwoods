package local.inkbooks;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * An e-reader for a Calibre-Web (Automated) library. The UI is a page in a WebView
 * (assets/web: the library list and a foliate-js reader); this activity serves it from a
 * fake HTTPS origin, along with a small local API backed by Library and Server:
 *
 *   /api/books?offset=&limit=&search=&sort=&order=   the server's book list (JSON)
 *   /api/local                       books on the tablet, last opened first
 *   /api/cover/{id}                  cover (cached)
 *   /api/file/{id}.epub              the book (downloaded on first open)
 *   /api/remote/{id}                 the server's bookmark and Highlights column
 *
 * Writes go through the "Android" JavaScript interface (Bridge).
 */
public class MainActivity extends Activity {
    static final String TAG = "InkBooks";
    static final String ORIGIN = "https://appassets.androidplatform.net";
    private static final Map<String, String> MIME = new HashMap<>();

    static {
        MIME.put("html", "text/html");
        MIME.put("js", "text/javascript");
        MIME.put("css", "text/css");
        MIME.put("json", "application/json");
        MIME.put("svg", "image/svg+xml");
        MIME.put("png", "image/png");
        MIME.put("ttf", "font/ttf");
    }

    private WebView web;
    private Library library;
    private final Epd epd = new Epd("local.inkbooks", () -> getWindow().getDecorView().invalidate());
    /** A book is open: page turns stay in the normal waveform (see dispatchTouchEvent). */
    private volatile boolean reading;
    private Sweep sweep;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    /** Page-turn sweep length; the panel draws it in the fast waveform. */
    private static final long SWEEP_MS = 280;
    /** If the page never reports the new page drawn, drop the overlay after this. */
    private static final long SWEEP_TIMEOUT_MS = 1500;
    private final Runnable sweepTimeout = () -> sweep.cancel();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setWindowAnimations(0);
        WebView.setWebContentsDebuggingEnabled(true);
        DebugSocket.start();
        library = new Library(this);
        launchBook = getIntent().getIntExtra("bookId", 0);

        web = new BookWebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setTextZoom(100);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                Log.i(TAG, "js: " + m.message() + " (" + m.sourceId() + ":" + m.lineNumber() + ")");
                return true;
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                return serve(req.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                // The book's sections load into iframes from blob: URLs; only top-level
                // navigation away from the app is refused.
                return req.isForMainFrame() && !req.getUrl().toString().startsWith(ORIGIN);
            }
        });
        getWindow().setStatusBarColor(0xFFFFFFFF);
        getWindow().setNavigationBarColor(0xFFFFFFFF);
        sweep = new Sweep(this);
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.addView(web, new android.widget.FrameLayout.LayoutParams(-1, -1));
        root.addView(sweep, new android.widget.FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        web.loadUrl(ORIGIN + "/web/index.html");
    }

    private boolean resumed;
    /** A book to open, from Ink Home (intent extra "bookId"); taken by the page. */
    private volatile int launchBook;

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        int id = intent.getIntExtra("bookId", 0);
        if (id > 0) {
            web.evaluateJavascript("window.app && window.app.openId(" + id + ")", null);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        epd.onResume();
        library.sync();
    }

    @Override
    protected void onPause() {
        // Let the page save the reading position before the app may be killed.
        resumed = false;
        sweep.cancel();
        web.evaluateJavascript("window.app && window.app.pause()", null);
        epd.onPause();
        super.onPause();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        // Fast waveform for scrolling the library; in a book a swipe is a page turn, which
        // the normal waveform draws once and cleanly.
        epd.onTouch(e, !reading);
        return super.dispatchTouchEvent(e);
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.app ? window.app.back() : false", handled -> {
            if (!"true".equals(handled)) {
                moveTaskToBack(true);
            }
        });
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        String js = null;
        if (code == KeyEvent.KEYCODE_PAGE_DOWN || code == KeyEvent.KEYCODE_VOLUME_DOWN
                || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            js = "window.app && window.app.page(1)";
        } else if (code == KeyEvent.KEYCODE_PAGE_UP || code == KeyEvent.KEYCODE_VOLUME_UP
                || code == KeyEvent.KEYCODE_DPAD_LEFT) {
            js = "window.app && window.app.page(-1)";
        }
        if (js != null) {
            web.evaluateJavascript(js, null);
            return true;
        }
        return super.onKeyDown(code, e);
    }

    private void startSweep(int dir) {
        String turn = "window.app && window.app.turnNow(" + dir + ")";
        if (sweep.busy() || web.getWidth() == 0 || !resumed) {
            web.evaluateJavascript(turn, null);
            return;
        }
        int[] at = new int[2];
        web.getLocationInWindow(at);
        android.graphics.Rect area = new android.graphics.Rect(at[0], at[1], at[0] + web.getWidth(), at[1] + web.getHeight());
        android.graphics.Bitmap snap = android.graphics.Bitmap.createBitmap(web.getWidth(), web.getHeight(),
                android.graphics.Bitmap.Config.ARGB_8888);
        try {
            android.view.PixelCopy.request(getWindow(), area, snap, result -> {
            if (result == android.view.PixelCopy.SUCCESS) {
                sweep.show(snap, dir);
                main.postDelayed(sweepTimeout, SWEEP_TIMEOUT_MS);
            } else {
                Log.w(TAG, "page snapshot failed: " + result);
            }
            web.evaluateJavascript(turn, null);
            }, main);
        } catch (IllegalArgumentException e) {
            // No window surface (the app is going to the background): just turn.
            Log.w(TAG, "page snapshot unavailable: " + e.getMessage());
            web.evaluateJavascript(turn, null);
        }
    }

    // ---- local server ----

    private WebResourceResponse serve(Uri url) {
        if (!url.toString().startsWith(ORIGIN + "/")) {
            return error(404, "offline");
        }
        String path = url.getPath();
        if (path == null || path.contains("..")) {
            return error(400, "bad path");
        }
        try {
            if (path.startsWith("/api/")) {
                return api(url, path.substring(5));
            }
            InputStream in = getAssets().open(path.substring(1));
            return response(mime(path), in);
        } catch (Server.HttpException e) {
            return error(e.code, e.getMessage());
        } catch (IOException | JSONException e) {
            Log.w(TAG, "serve " + path + ": " + e);
            return error(503, e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    private WebResourceResponse api(Uri url, String route) throws IOException, JSONException {
        if (route.equals("books")) {
            StringBuilder q = new StringBuilder("/ajax/listbooks?");
            for (String k : new String[]{"offset", "limit", "search", "sort", "order"}) {
                String v = url.getQueryParameter(k);
                if (v != null) {
                    q.append(k).append('=').append(Server.enc(v)).append('&');
                }
            }
            JSONObject list = new JSONObject(library.server.get(q.toString()));
            JSONArray rows = list.optJSONArray("rows");
            Set<Integer> here = new HashSet<>();
            JSONArray local = library.local();
            for (int i = 0; i < local.length(); i++) {
                here.add(local.getJSONObject(i).getJSONObject("book").optInt("id"));
            }
            JSONArray out = new JSONArray();
            for (int i = 0; rows != null && i < rows.length(); i++) {
                JSONObject r = rows.getJSONObject(i);
                JSONObject b = new JSONObject();
                b.put("id", r.optInt("id"));
                b.put("title", r.optString("title"));
                b.put("authors", r.optString("authors"));
                b.put("series", r.optString("series"));
                b.put("seriesIndex", r.optDouble("series_index", 1));
                b.put("hasCover", r.optInt("has_cover") == 1);
                b.put("read", r.optBoolean("read_status"));
                b.put("local", here.contains(r.optInt("id")) && library.epub(r.optInt("id")).exists());
                out.put(b);
            }
            return json(new JSONObject().put("total", list.optInt("total")).put("rows", out).toString());
        }
        if (route.equals("local")) {
            return json(library.local().toString());
        }
        if (route.startsWith("cover/")) {
            int id = Integer.parseInt(route.substring(6));
            File f = new File(getCacheDir(), "cover-" + id);
            if (!f.exists()) {
                library.server.download("/cover/" + id + "/md", f);
            }
            return response("image/webp", new FileInputStream(f));
        }
        if (route.startsWith("file/")) {
            int id = Integer.parseInt(route.substring(5).replace(".epub", ""));
            return response("application/epub+zip", new FileInputStream(library.fetch(id)));
        }
        if (route.startsWith("remote/")) {
            int id = Integer.parseInt(route.substring(7));
            JSONObject o = new JSONObject();
            o.put("bookmark", library.server.bookmark(id));
            String h = library.server.highlights(id);
            o.put("column", h != null);
            o.put("highlightsHtml", h == null ? "" : h);
            return json(o.toString());
        }
        return error(404, "no such route");
    }

    private static String mime(String path) {
        String ext = path.substring(path.lastIndexOf('.') + 1).toLowerCase();
        return MIME.getOrDefault(ext, "application/octet-stream");
    }

    private static WebResourceResponse response(String mime, InputStream in) {
        Map<String, String> headers = new HashMap<>();
        headers.put("Cache-Control", "no-store");
        return new WebResourceResponse(mime, mime.startsWith("text") || mime.endsWith("json") ? "utf-8" : null,
                200, "OK", headers, in);
    }

    private static WebResourceResponse json(String s) {
        return response("application/json", new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8)));
    }

    private static WebResourceResponse error(int code, String msg) {
        return new WebResourceResponse("text/plain", "utf-8", code, "Error", null,
                new ByteArrayInputStream(String.valueOf(msg).getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Text selection's floating toolbar (copy, share, ...) is replaced by the page's own
     * (highlight, note): the WebView keeps the selection, with no menu items to show, so no
     * system toolbar appears. (Activity.onWindowStartingActionMode only sees primary action
     * modes; the selection toolbar is a floating one started on the WebView itself.)
     */
    static final class BookWebView extends WebView {
        BookWebView(android.content.Context c) {
            super(c);
        }

        @Override
        public ActionMode startActionMode(ActionMode.Callback cb, int type) {
            return super.startActionMode(new ActionMode.Callback2() {
                @Override
                public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                    boolean r = cb.onCreateActionMode(mode, menu);
                    menu.clear();
                    return r;
                }

                @Override
                public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                    boolean r = cb.onPrepareActionMode(mode, menu);
                    menu.clear();
                    return r;
                }

                @Override
                public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                    return cb.onActionItemClicked(mode, item);
                }

                @Override
                public void onDestroyActionMode(ActionMode mode) {
                    cb.onDestroyActionMode(mode);
                }

                @Override
                public void onGetContentRect(ActionMode mode, android.view.View view, android.graphics.Rect out) {
                    if (cb instanceof ActionMode.Callback2) {
                        ((ActionMode.Callback2) cb).onGetContentRect(mode, view, out);
                    } else {
                        super.onGetContentRect(mode, view, out);
                    }
                }
            }, type);
        }
    }

    /** window.Android: account, saving state, local files. Called on a WebView binder thread. */
    final class Bridge {
        @JavascriptInterface
        public boolean signedIn() {
            return library.signedIn();
        }

        @JavascriptInterface
        public String account() {
            return library.account();
        }

        /** Blocks while checking the login (the sign-in page shows a spinner). */
        @JavascriptInterface
        public String signIn(String url, String user, String pass) {
            String err = library.signIn(url, user, pass);
            if (err.isEmpty()) {
                library.sync();
            }
            return err;
        }

        /** The book Ink Home asked to open when the app started, once; 0 if none. */
        @JavascriptInterface
        public int takeLaunchBook() {
            int id = launchBook;
            launchBook = 0;
            return id;
        }

        @JavascriptInterface
        public void signOut() {
            library.signOut();
        }

        @JavascriptInterface
        public String state(int id) {
            return library.state(id).toString();
        }

        @JavascriptInterface
        public void save(int id, String json, boolean position, boolean highlights) {
            library.save(id, json, position, highlights);
        }

        @JavascriptInterface
        public boolean pending(int id, String what) {
            return library.isPending(id, what);
        }

        @JavascriptInterface
        public int pendingCount() {
            return library.pendingCount();
        }

        @JavascriptInterface
        public void remove(int id) {
            library.remove(id);
        }

        /**
         * Page turn with a sweep: snapshots the reader, covers it with the snapshot, then
         * has the page turn underneath (app.turnNow), which calls sweepGo once the new page
         * is drawn. If a sweep is still running the page just turns.
         */
        @JavascriptInterface
        public void sweep(int dir) {
            runOnUiThread(() -> startSweep(dir));
        }

        @JavascriptInterface
        public void sweepGo() {
            runOnUiThread(() -> {
                main.removeCallbacks(sweepTimeout);
                epd.burst(SWEEP_MS + 400);
                sweep.go(SWEEP_MS, () -> { });
            });
        }

        /** The turn didn't happen (first or last page): remove the snapshot. */
        @JavascriptInterface
        public void sweepCancel() {
            runOnUiThread(() -> {
                main.removeCallbacks(sweepTimeout);
                sweep.cancel();
            });
        }

        /** Whether the panel can switch to a fast waveform for animations (sweep turns). */
        @JavascriptInterface
        public boolean fastEink() {
            return epd.available();
        }

        @JavascriptInterface
        public void reading(boolean on) {
            reading = on;
        }

        @JavascriptInterface
        public void repaint() {
            runOnUiThread(() -> getWindow().getDecorView().invalidate());
        }
    }
}
