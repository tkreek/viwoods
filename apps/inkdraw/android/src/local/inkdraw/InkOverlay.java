package local.inkdraw;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.View;
import android.view.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.vwunofficial.ink.ViwoodsBitmapProvider;
import io.github.vwunofficial.ink.ViwoodsInkAction;
import io.github.vwunofficial.ink.ViwoodsInkConfig;
import io.github.vwunofficial.ink.ViwoodsInkController;
import io.github.vwunofficial.ink.ViwoodsInkEvent;
import io.github.vwunofficial.ink.ViwoodsInkRenderer;
import io.github.vwunofficial.ink.ViwoodsInkStartResult;

/**
 * Transparent layer above the WebView. While Excalidraw's freedraw (pencil) tool is active,
 * pen strokes on the canvas are drawn through the Viwoods fast-ink path (straight to the
 * panel, no normal screen refresh) and handed to Excalidraw as a freedraw element on pen-up.
 * Fingers, the pen's eraser end, and pen taps on Excalidraw's UI fall through to the WebView.
 *
 * The fast path repaints dirty rects from getInkBitmap(), so that bitmap is a snapshot of
 * the screen under this view (PixelCopy) with live ink drawn on top.
 */
final class InkOverlay extends View implements ViwoodsBitmapProvider, ViwoodsInkRenderer {
    interface Sink {
        /** Points as [x, y, pressure] in CSS pixels, relative to the WebView. */
        void commitStroke(String pointsJson);
    }

    private static final int DIRTY_PAD = 24;
    private static final long SNAPSHOT_DELAY_MS = 350;

    private final Window window;
    private final Sink sink;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ViwoodsInkController controller;
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect dirty = new Rect();
    private final List<float[]> stroke = new ArrayList<>();
    private final List<RectF> uiRects = new ArrayList<>();

    private Bitmap bitmap;
    private Canvas canvas;
    private boolean penMode;
    private boolean running;
    private boolean ignoreStroke;
    private boolean strokeActive;
    private boolean passThrough;
    private float lastX;
    private float lastY;
    private float density = 1f;
    private float penWidthPx = 4f;

    InkOverlay(Context c, Window window, Sink sink) {
        super(c);
        this.window = window;
        this.sink = sink;
        setBackgroundColor(Color.TRANSPARENT);
        setWillNotDraw(true);
        pen.setColor(Color.BLACK);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
        controller = new ViwoodsInkController(this, this, this,
                ViwoodsInkConfig.builder()
                        .renderBatchSize(2)
                        .dirtyRectPaddingPx(DIRTY_PAD)
                        .invalidateView(false)
                        .build(),
                msg -> Log.i(MainActivity.TAG, "ink: " + msg));
    }

    // ---- state from the page (UI thread) ----

    void setPenMode(boolean on) {
        if (penMode == on) {
            return;
        }
        penMode = on;
        Log.i(MainActivity.TAG, "pen mode " + on);
        if (on) {
            start();
        } else {
            stop();
        }
    }

    /** CSS-pixel rects of Excalidraw UI (toolbar, menus, popups) the pen must still reach. */
    void setUiRects(float[] flat, float dpr) {
        density = dpr;
        uiRects.clear();
        for (int i = 0; i + 3 < flat.length; i += 4) {
            uiRects.add(new RectF(flat[i] * dpr, flat[i + 1] * dpr, flat[i + 2] * dpr, flat[i + 3] * dpr));
        }
    }

    void setPenWidth(float cssWidth, float dpr) {
        density = dpr;
        penWidthPx = Math.max(2f, cssWidth * dpr);
    }

    /** The drawing changed underneath (commit, scroll, zoom): re-snapshot soon. */
    void sceneChanged() {
        main.removeCallbacks(snapshot);
        main.postDelayed(snapshot, SNAPSHOT_DELAY_MS);
    }

    void onResume() {
        if (penMode) {
            start();
        }
    }

    void onPause() {
        stop();
    }

    private void start() {
        if (running || getWidth() == 0) {
            return;
        }
        ensureBitmap();
        ViwoodsInkStartResult r = controller.startWithResult();
        running = controller.isRunning();
        Log.i(MainActivity.TAG, "fast ink " + (r.started ? "active" : r.status + ": " + r.detail));
        sceneChanged();
    }

    private void stop() {
        if (running) {
            controller.stop();
            running = false;
        }
    }

    /** True while the native fast-ink path owns pen strokes on the canvas (freedraw). */
    boolean drawsPen() {
        return running;
    }

    // ---- touch routing ----

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!running) {
            return false;
        }
        int tool = e.getToolType(0);
        if (tool != MotionEvent.TOOL_TYPE_STYLUS) {
            return false;  // fingers pan/zoom, eraser end erases: Excalidraw handles them
        }
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            passThrough = inUi(e.getX(), e.getY());
        }
        return !passThrough;  // consume pen strokes on the canvas; the fast path draws them
    }

    private boolean inUi(float x, float y) {
        for (RectF r : uiRects) {
            if (r.contains(x, y)) {
                return true;
            }
        }
        return false;
    }

    // ---- fast ink ----

    @Override
    public Bitmap getInkBitmap() {
        return bitmap;
    }

    @Override
    public Rect onInkEvent(ViwoodsInkEvent e) {
        dirty.setEmpty();
        if (canvas == null || !penMode) {
            return dirty;
        }
        if (e.actionType == ViwoodsInkAction.DOWN) {
            ignoreStroke = inUi(e.x, e.y);
            if (ignoreStroke) {
                return dirty;
            }
            main.removeCallbacks(snapshot);
            strokeActive = true;
            stroke.clear();
            add(e);
            lastX = e.x;
            lastY = e.y;
            mark(e.x, e.y, e.x, e.y);
        } else if (e.actionType == ViwoodsInkAction.MOVE && strokeActive && !ignoreStroke) {
            segment(e);
        } else if (e.isUpOrCancel() && strokeActive && !ignoreStroke) {
            segment(e);
            strokeActive = false;
            finishStroke();
        }
        return dirty;
    }

    private void segment(ViwoodsInkEvent e) {
        pen.setStrokeWidth(penWidthPx * (0.6f + 0.8f * clampPressure(e.pressure)));
        canvas.drawLine(lastX, lastY, e.x, e.y, pen);
        mark(lastX, lastY, e.x, e.y);
        lastX = e.x;
        lastY = e.y;
        add(e);
    }

    private void add(ViwoodsInkEvent e) {
        stroke.add(new float[]{e.x / density, e.y / density, clampPressure(e.pressure)});
    }

    private static float clampPressure(float p) {
        return Math.max(0.05f, Math.min(1f, p));
    }

    private void mark(float x1, float y1, float x2, float y2) {
        float pad = penWidthPx * 2;
        dirty.set((int) Math.floor(Math.min(x1, x2) - pad), (int) Math.floor(Math.min(y1, y2) - pad),
                (int) Math.ceil(Math.max(x1, x2) + pad), (int) Math.ceil(Math.max(y1, y2) + pad));
        if (!dirty.intersect(0, 0, getWidth(), getHeight())) {
            dirty.setEmpty();
        }
    }

    private void finishStroke() {
        if (stroke.size() < 2) {
            float[] p = stroke.isEmpty() ? null : stroke.get(0);
            if (p == null) {
                return;
            }
            stroke.add(new float[]{p[0] + 0.5f, p[1] + 0.5f, p[2]});  // a dot
        }
        StringBuilder sb = new StringBuilder(stroke.size() * 24).append('[');
        for (int i = 0; i < stroke.size(); i++) {
            float[] p = stroke.get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append(String.format(Locale.ROOT, "[%.2f,%.2f,%.3f]", p[0], p[1], p[2]));
        }
        sb.append(']');
        final String json = sb.toString();
        main.post(() -> sink.commitStroke(json));
    }

    // ---- background snapshot ----

    private void ensureBitmap() {
        if (bitmap == null || bitmap.getWidth() != getWidth() || bitmap.getHeight() != getHeight()) {
            bitmap = Bitmap.createBitmap(getWidth(), getHeight(), Bitmap.Config.ARGB_8888);
            canvas = new Canvas(bitmap);
            canvas.drawColor(Color.WHITE);
        }
    }

    private final Runnable snapshot = new Runnable() {
        @Override
        public void run() {
            if (!running || strokeActive || getWidth() == 0) {
                return;
            }
            int[] loc = new int[2];
            getLocationInWindow(loc);
            final Bitmap shot = Bitmap.createBitmap(getWidth(), getHeight(), Bitmap.Config.ARGB_8888);
            Rect src = new Rect(loc[0], loc[1], loc[0] + getWidth(), loc[1] + getHeight());
            try {
                PixelCopy.request(window, src, shot, result -> {
                    if (result != PixelCopy.SUCCESS || strokeActive) {
                        shot.recycle();
                        return;
                    }
                    ensureBitmap();
                    canvas.drawBitmap(shot, 0, 0, null);
                    shot.recycle();
                    controller.refreshBitmap();
                }, main);
            } catch (IllegalArgumentException ex) {
                Log.w(MainActivity.TAG, "snapshot failed", ex);
            }
        }
    };

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        if (w > 0 && h > 0) {
            ensureBitmap();
            controller.refreshBitmap();
            if (penMode && !running) {
                start();
            }
            sceneChanged();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        controller.detach();
        super.onDetachedFromWindow();
    }
}
