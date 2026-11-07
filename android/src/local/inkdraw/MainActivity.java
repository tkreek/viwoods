package local.inkdraw;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/** Full-screen WebView running the bundled, offline Excalidraw (web/dist -> assets/web). */
public class MainActivity extends Activity {
    static final String TAG = "InkDraw";
    /** A fake HTTPS origin: ES modules and fetch() do not work from file:// URLs. */
    static final String ORIGIN = "https://appassets.androidplatform.net";
    private static final Map<String, String> MIME = new HashMap<>();

    static {
        MIME.put("html", "text/html");
        MIME.put("js", "text/javascript");
        MIME.put("mjs", "text/javascript");
        MIME.put("css", "text/css");
        MIME.put("json", "application/json");
        MIME.put("svg", "image/svg+xml");
        MIME.put("png", "image/png");
        MIME.put("woff2", "font/woff2");
        MIME.put("woff", "font/woff");
        MIME.put("ttf", "font/ttf");
        MIME.put("wasm", "application/wasm");
    }

    private WebView web;
    private Bridge bridge;
    private InkOverlay ink;
    private boolean imeVisible;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setWindowAnimations(0);
        WebView.setWebContentsDebuggingEnabled(true);

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setTextZoom(100);

        ink = new InkOverlay(this, getWindow(), points ->
                web.evaluateJavascript("window.inkBridge && window.inkBridge.commitStroke(" + points + ")", null));
        bridge = new Bridge(this, ink);
        web.addJavascriptInterface(bridge, "Android");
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
                return serveAsset(req.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                // Keep everything inside the app; nothing external is loaded.
                return !req.getUrl().toString().startsWith(ORIGIN);
            }
        });
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.addView(web, new android.widget.FrameLayout.LayoutParams(-1, -1));
        root.addView(ink, new android.widget.FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        // When the handwriting keyboard closes, finish the text being edited in Excalidraw
        // (touches outside the editor are ignored while editing; see main.jsx).
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            boolean ime = insets.isVisible(android.view.WindowInsets.Type.ime());
            if (ime != imeVisible) {
                Log.i(TAG, "keyboard " + (ime ? "shown" : "hidden"));
            }
            if (imeVisible && !ime) {
                web.evaluateJavascript("window.inkBridge && window.inkBridge.finishText()", null);
            }
            imeVisible = ime;
            return v.onApplyWindowInsets(insets);
        });
        web.loadUrl(ORIGIN + "/web/index.html");
    }

    private WebResourceResponse serveAsset(Uri url) {
        if (!url.toString().startsWith(ORIGIN + "/")) {
            // Offline app: refuse anything external (e.g. CDN font fallbacks, telemetry).
            return new WebResourceResponse("text/plain", "utf-8", 404, "Offline", null, null);
        }
        String path = url.getPath();
        if (path == null || path.contains("..")) {
            return null;
        }
        String asset = path.substring(1);
        try {
            InputStream in = getAssets().open(asset);
            String ext = asset.substring(asset.lastIndexOf('.') + 1).toLowerCase();
            String mime = MIME.getOrDefault(ext, "application/octet-stream");
            Map<String, String> headers = new HashMap<>();
            headers.put("Access-Control-Allow-Origin", "*");
            return new WebResourceResponse(mime, mime.startsWith("text") ? "utf-8" : null, 200, "OK", headers, in);
        } catch (IOException e) {
            Log.w(TAG, "missing asset " + asset);
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, null);
        }
    }

    private boolean sideButtonGesture;

    /**
     * Pen side button: when a touch goes down with a stylus/secondary button held, open
     * Excalidraw's context menu there and keep the rest of the gesture from the page.
     * Down/up events are logged (tag InkDraw) to learn how this pen reports its buttons.
     */
    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        int action = e.getActionMasked();
        int buttons = e.getButtonState();
        if (action == android.view.MotionEvent.ACTION_DOWN || action == android.view.MotionEvent.ACTION_UP) {
            Log.w(TAG, "touch " + android.view.MotionEvent.actionToString(action) + " tool=" + e.getToolType(0)
                    + " buttons=" + buttons + " source=0x" + Integer.toHexString(e.getSource())
                    + " device=" + e.getDeviceId() + " pressure=" + e.getPressure());
        }
        int side = android.view.MotionEvent.BUTTON_STYLUS_PRIMARY | android.view.MotionEvent.BUTTON_STYLUS_SECONDARY
                | android.view.MotionEvent.BUTTON_SECONDARY;
        if (action == android.view.MotionEvent.ACTION_DOWN && (buttons & side) != 0) {
            sideButtonGesture = true;
            float d = getResources().getDisplayMetrics().density;
            int[] loc = new int[2];
            web.getLocationInWindow(loc);
            float x = (e.getX() - loc[0]) / d;
            float y = (e.getY() - loc[1]) / d;
            web.evaluateJavascript(String.format(java.util.Locale.ROOT,
                    "window.inkBridge && window.inkBridge.openContextMenu(%.1f,%.1f)", x, y), null);
        }
        if (sideButtonGesture) {
            if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                sideButtonGesture = false;
            }
            return true;
        }
        return super.dispatchTouchEvent(e);
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        Log.w(TAG, "key " + e);
        return super.dispatchKeyEvent(e);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ink.onResume();
    }

    @Override
    protected void onPause() {
        ink.onPause();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        moveTaskToBack(true);
    }

    @Override
    protected void onDestroy() {
        web.destroy();
        super.onDestroy();
    }
}
