package local.inkbooks;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * E-ink waveform control through the vendor's android.os.enote.ENoteSetting (reflection;
 * absent on other devices, where every call is a no-op).
 *
 * Normally the app runs in the vendor's "Mix" mode (1, DU): good greys, but each screen
 * update takes about 300 ms. While two fingers are down, or one finger drags (scrolling
 * the library), the app switches to "Quick Refresh" (4), a fast binary waveform; the caller
 * excludes drags in a book, where a swipe is a page turn. A moment after the fingers lift
 * it switches back and repaints the whole window in Mix, which clears most of the fast
 * waveform's ghosting.
 *
 * The per-app mode only applies while the app's "mode ability" (the refresh-mode switch
 * on the vendor's per-app display page) is on, so it is turned on at resume.
 */
final class Epd {
    private static final int MODE_MIX = 1;
    private static final int MODE_QUICK = 4;
    /** Lift-to-cleanup delay: consecutive pans stay fast, and the last frame is drawn. */
    private static final long SETTLE_MS = 350;
    /** A single pointer counts as dragging once it moves this far from where it went down. */
    private static final float DRAG_SLOP_PX = 16;
    /** After switching back: let the mode take effect before repainting. */
    private static final long REPAINT_MS = 120;

    private final String pkg;
    private final Runnable repaint;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Object enote;
    private Method setAppMode;
    private Method setAbility;
    private boolean fast;
    private float downX;
    private float downY;

    private final Runnable settle = this::settle;

    Epd(String pkg, Runnable repaint) {
        this.pkg = pkg;
        this.repaint = repaint;
        try {
            Class<?> c = Class.forName("android.os.enote.ENoteSetting");
            enote = c.getMethod("getInstance").invoke(null);
            setAppMode = c.getMethod("setAppMode", String.class, int.class);
            setAbility = c.getMethod("setAppModeAbility", String.class, int.class);
        } catch (Throwable t) {
            enote = null;
            Log.i(MainActivity.TAG, "no vendor EPD control: " + t);
        }
    }

    /** Whether this tablet has the vendor control (else every call is a no-op). */
    boolean available() {
        return enote != null;
    }

    void onResume() {
        call(setAbility, pkg, 1);
        call(setAppMode, pkg, MODE_MIX);
        fast = false;
    }

    void onPause() {
        main.removeCallbacks(settle);
        main.removeCallbacks(repaint);
        if (fast) {
            fast = false;
            call(setAppMode, pkg, MODE_MIX);
        }
    }

    /**
     * Called for every touch event. Two fingers go fast at once; a single pointer once it
     * drags, if dragAllowed (false while the gesture needs no page redraw).
     */
    void onTouch(android.view.MotionEvent e, boolean dragAllowed) {
        int action = e.getActionMasked();
        if (action == android.view.MotionEvent.ACTION_POINTER_DOWN && fingers(e) >= 2) {
            goFast();
        } else if (action == android.view.MotionEvent.ACTION_DOWN) {
            downX = e.getX();
            downY = e.getY();
            if (fast) {
                main.removeCallbacks(settle);   // a new gesture before cleanup: stay fast
            }
        } else if (action == android.view.MotionEvent.ACTION_MOVE && !fast && dragAllowed
                && Math.hypot(e.getX() - downX, e.getY() - downY) > DRAG_SLOP_PX) {
            goFast();
        } else if ((action == android.view.MotionEvent.ACTION_UP
                || action == android.view.MotionEvent.ACTION_CANCEL) && fast) {
            main.removeCallbacks(settle);
            main.postDelayed(settle, SETTLE_MS);
        }
    }

    /**
     * Fast waveform for an animation the page runs by itself (a page-turn slide), then
     * back to Mix and a clean repaint ms later. Callable from any thread.
     */
    void burst(long ms) {
        main.post(() -> {
            goFast();
            main.removeCallbacks(settle);
            main.postDelayed(settle, ms);
        });
    }

    private void goFast() {
        main.removeCallbacks(settle);
        main.removeCallbacks(repaint);
        if (!fast) {
            fast = true;
            call(setAppMode, pkg, MODE_QUICK);
        }
    }

    private void settle() {
        if (!fast) {
            return;
        }
        fast = false;
        call(setAppMode, pkg, MODE_MIX);
        main.postDelayed(repaint, REPAINT_MS);
    }

    private static int fingers(android.view.MotionEvent e) {
        int n = 0;
        for (int i = 0; i < e.getPointerCount(); i++) {
            if (e.getToolType(i) == android.view.MotionEvent.TOOL_TYPE_FINGER) {
                n++;
            }
        }
        return n;
    }

    private void call(Method m, Object... args) {
        if (enote == null || m == null) {
            return;
        }
        try {
            m.invoke(enote, args);
        } catch (Throwable t) {
            Log.w(MainActivity.TAG, "EPD " + m.getName() + " failed", t);
        }
    }
}
