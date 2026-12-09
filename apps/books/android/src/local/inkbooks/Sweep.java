package local.inkbooks;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Choreographer;
import android.view.View;

/**
 * The page-turn sweep: a picture of the old page lying over the reader, which already shows
 * the new page. The picture is cut back from one side with a dark line at its edge, like a
 * page being turned over: forward turns sweep from right to left, backward ones from left to
 * right.
 *
 * Built for e-ink. The text never moves (old text stays until the edge passes it, new text
 * appears where it will stay), and each frame invalidates only the strip the edge crossed, so
 * the panel redraws a narrow band per frame rather than the whole screen.
 *
 * Timed from Choreographer frames, not ValueAnimator: e-ink tablets set the animator
 * duration scale to 0, which makes animators jump straight to their end.
 */
final class Sweep extends View {
    private static final float LINE_DP = 2.5f;

    private final Paint line = new Paint();
    private final float lineW;
    private Bitmap snap;
    private int dir;
    private float edge;
    private Choreographer.FrameCallback frame;

    Sweep(Context c) {
        super(c);
        line.setColor(0xFF000000);
        lineW = LINE_DP * c.getResources().getDisplayMetrics().density;
        setVisibility(GONE);
        setWillNotDraw(false);
    }

    boolean busy() {
        return snap != null;
    }

    /** Covers the reader with the old page (dir 1 = forward, -1 = back); nothing moves yet. */
    void show(Bitmap old, int dir) {
        cancel();
        snap = old;
        this.dir = dir;
        edge = dir > 0 ? getWidth() : 0;
        setVisibility(VISIBLE);
        invalidate();
    }

    /** Runs the sweep; done runs when it has finished (or was cancelled). */
    void go(long ms, Runnable done) {
        if (snap == null || frame != null) {
            return;
        }
        int w = getWidth();
        float from = dir > 0 ? w : 0;
        float to = dir > 0 ? 0 : w;
        long[] start = {0};
        frame = new Choreographer.FrameCallback() {
            @Override
            public void doFrame(long nanos) {
                if (frame != this) {
                    return; // cancelled
                }
                if (start[0] == 0) {
                    start[0] = nanos;
                }
                float t = Math.min(1f, (nanos - start[0]) / 1e6f / ms);
                if (t >= 1f) {
                    hide();
                    done.run();
                    return;
                }
                float prev = edge;
                edge = from + (to - from) * t;
                int pad = (int) Math.ceil(lineW) + 2;
                invalidate((int) Math.min(prev, edge) - pad, 0, (int) Math.max(prev, edge) + pad, getHeight());
                Choreographer.getInstance().postFrameCallback(this);
            }
        };
        Choreographer.getInstance().postFrameCallback(frame);
    }

    /** Drops the overlay at once (the turn failed, or a new one starts). */
    void cancel() {
        if (frame != null) {
            Choreographer.getInstance().removeFrameCallback(frame);
        }
        hide();
    }

    private void hide() {
        frame = null;
        // Not recycled: the render thread may still be drawing the last frame with it.
        snap = null;
        setVisibility(GONE);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (snap == null) {
            return;
        }
        int h = getHeight();
        c.save();
        if (dir > 0) {
            c.clipRect(0, 0, edge, h);
        } else {
            c.clipRect(edge, 0, getWidth(), h);
        }
        c.drawBitmap(snap, 0, 0, null);
        c.restore();
        // The turning page's edge, on the old page's side of the cut.
        float x = dir > 0 ? edge - lineW : edge;
        if (edge > 0 && edge < getWidth()) {
            c.drawRect(x, 0, x + lineW, h, line);
        }
    }
}
