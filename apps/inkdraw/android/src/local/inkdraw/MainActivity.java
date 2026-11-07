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
    /** Repaints the whole window (after a fast-waveform gesture); see Epd. */
    private final Epd epd = new Epd("local.inkdraw", () -> getWindow().getDecorView().invalidate());
    private boolean imeVisible;
    /** A keyboard taller than this share of the window is a full keyboard, not the strip. */
    private static final float FULL_KEYBOARD = 0.2f;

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
        // The window lays itself out (edge to edge) so the keyboard can float: the vendor's
        // handwriting keyboard is a ~270 px strip with a transparent background, and letting
        // Android resize the page for it left the window background as a grey band around the
        // strip. Now the strip floats over the canvas, as in other apps; only a full on-screen
        // keyboard (taller than FULL_KEYBOARD of the screen) pushes the page up, so the text
        // being typed stays visible. The status and navigation bars are padded for here.
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xFFFFFFFF));
        getWindow().setStatusBarColor(0xFFFFFFFF);
        getWindow().setNavigationBarColor(0xFFFFFFFF);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars());
            int keyboard = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom;
            boolean full = keyboard > v.getHeight() * FULL_KEYBOARD;
            v.setPadding(bars.left, bars.top, bars.right, full ? keyboard : bars.bottom);
            // When the keyboard closes, finish the text being edited in Excalidraw (touches
            // outside the editor are ignored while editing; see main.jsx).
            boolean ime = insets.isVisible(android.view.WindowInsets.Type.ime());
            if (ime != imeVisible) {
                Log.w(TAG, "keyboard " + (ime ? "shown" : "hidden") + " height=" + keyboard);
            }
            if (imeVisible && !ime) {
                web.evaluateJavascript("window.inkBridge && window.inkBridge.finishText()", null);
            }
            imeVisible = ime;
            return android.view.WindowInsets.CONSUMED;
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

    // ---- leaving handwriting mode ----
    // While the keyboard is up the vendor IME turns pen strokes anywhere into text, and the
    // page ignores touches outside the text box (main.jsx installHandwritingGuard), so a
    // quick finger tap outside the text box commits the text and closes the keyboard (as
    // does closing the keyboard itself). Palms: a tap only counts with no pen activity
    // (hover or touch) in the last PEN_QUIET_MS.
    private static final long TAP_MS = 300;
    private static final float TAP_SLOP_PX = 30;
    private static final long PEN_QUIET_MS = 800;
    private long lastPenAt;
    private long fingerDownAt = -1;
    private float fingerX;
    private float fingerY;

    private void watchFingerTap(android.view.MotionEvent e) {
        int action = e.getActionMasked();
        int tool = e.getToolType(0);
        if (tool == android.view.MotionEvent.TOOL_TYPE_STYLUS || tool == android.view.MotionEvent.TOOL_TYPE_ERASER) {
            lastPenAt = e.getEventTime();
            fingerDownAt = -1;
            return;
        }
        if (!imeVisible || tool != android.view.MotionEvent.TOOL_TYPE_FINGER) {
            fingerDownAt = -1;
            return;
        }
        if (action == android.view.MotionEvent.ACTION_DOWN) {
            fingerDownAt = e.getEventTime();
            fingerX = e.getX();
            fingerY = e.getY();
        } else if (action == android.view.MotionEvent.ACTION_POINTER_DOWN || action == android.view.MotionEvent.ACTION_CANCEL) {
            fingerDownAt = -1;
        } else if (action == android.view.MotionEvent.ACTION_MOVE && fingerDownAt >= 0
                && Math.hypot(e.getX() - fingerX, e.getY() - fingerY) > TAP_SLOP_PX) {
            fingerDownAt = -1;
        } else if (action == android.view.MotionEvent.ACTION_UP && fingerDownAt >= 0) {
            boolean quick = e.getEventTime() - fingerDownAt <= TAP_MS;
            boolean penQuiet = e.getEventTime() - lastPenAt > PEN_QUIET_MS;
            fingerDownAt = -1;
            if (quick && penQuiet) {
                float d = getResources().getDisplayMetrics().density;
                int[] loc = new int[2];
                web.getLocationInWindow(loc);
                finishWriting(String.format(java.util.Locale.ROOT,
                        "window.inkBridge && window.inkBridge.finishTextAt(%.1f,%.1f)",
                        (fingerX - loc[0]) / d, (fingerY - loc[1]) / d));
            }
        }
    }

    /** Runs a page call that returns true when it committed the text, then hides the keyboard. */
    private void finishWriting(String js) {
        web.evaluateJavascript(js, result -> {
            if ("true".equals(result)) {
                Log.w(TAG, "writing finished");
                android.view.inputmethod.InputMethodManager imm =
                        getSystemService(android.view.inputmethod.InputMethodManager.class);
                imm.hideSoftInputFromWindow(web.getWindowToken(), 0);
            }
        });
    }
    private boolean hoverButtonDown;      // side button pressed while the pen hovers
    private boolean hoverButtonTouched;   // ...and the pen touched down before release
    private int lastHoverButtons = -1;
    private static final int SIDE = android.view.MotionEvent.BUTTON_STYLUS_PRIMARY
            | android.view.MotionEvent.BUTTON_STYLUS_SECONDARY | android.view.MotionEvent.BUTTON_SECONDARY;

    /**
     * Pen side-button click while hovering (press and release without touching the screen):
     * show/hide Excalidraw's properties panel. Holding the button while touching still opens
     * the context menu (dispatchTouchEvent). Button changes are logged (tag InkDraw).
     */
    @Override
    public boolean dispatchGenericMotionEvent(android.view.MotionEvent e) {
        if (e.getToolType(0) == android.view.MotionEvent.TOOL_TYPE_STYLUS) {
            lastPenAt = e.getEventTime();
            int action = e.getActionMasked();
            int buttons = e.getButtonState();
            if (buttons != lastHoverButtons || action == android.view.MotionEvent.ACTION_BUTTON_PRESS
                    || action == android.view.MotionEvent.ACTION_BUTTON_RELEASE) {
                Log.w(TAG, "hover " + android.view.MotionEvent.actionToString(action) + " buttons=" + buttons);
                lastHoverButtons = buttons;
            }
            boolean pressed = (buttons & SIDE) != 0;
            if (pressed && !hoverButtonDown) {
                hoverButtonDown = true;
                hoverButtonTouched = false;
            } else if (!pressed && hoverButtonDown) {
                hoverButtonDown = false;
                if (!hoverButtonTouched) {
                    Log.w(TAG, "side button click: toggle properties panel");
                    web.evaluateJavascript("window.inkBridge && window.inkBridge.togglePanel()", null);
                }
            }
            if (action == android.view.MotionEvent.ACTION_HOVER_EXIT && !pressed) {
                hoverButtonDown = false;
            }
        }
        return super.dispatchGenericMotionEvent(e);
    }

    /**
     * Pen side button: when a touch goes down with a stylus/secondary button held, open
     * Excalidraw's context menu there and keep the rest of the gesture from the page.
     * Down/up events are logged (tag InkDraw) to learn how this pen reports its buttons.
     */
    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        // Fast e-ink waveform while panning, zooming or dragging, except pen strokes the
        // fast-ink path draws and writing into the handwriting keyboard.
        boolean penTool = e.getToolType(0) == android.view.MotionEvent.TOOL_TYPE_STYLUS;
        epd.onTouch(e, !imeVisible && !(penTool && ink.drawsPen()));
        watchFingerTap(e);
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
            hoverButtonTouched = true;  // a press-and-touch is the context menu, not a panel toggle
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
        epd.onResume();
    }

    @Override
    protected void onPause() {
        epd.onPause();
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
