package com.foobnix.widget.image;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Looper;
import android.util.Log;
import android.view.MotionEvent;

import com.foobnix.model.AppState;
import com.foobnix.widget.text.TextSelectionHelper;
import com.foobnix.widget.text.TextWordState;
import com.foobnix.widget.text.TextWordsContainer;

import org.ebookdroid.droids.mupdf.codec.TextWord;

import java.lang.reflect.Method;
import java.util.List;

/**
 * Wread Lab highlighting helpers, called from small hooks in the app's smali.
 * Lives in com.foobnix.widget.image for package access to BasePageImageView.
 */
public final class ReadLabHighlight {
    private static final String TAG = "ReadLab";
    /** Same colour as the stock highlight (PageImageView.paintWords). */
    private static final int FILL = 0x552572AC;
    /** Pen movement (px) below which a pen-down/up counts as a tap. */
    private static final float TAP_SLOP = 16f;

    private static Paint fill;
    private static Paint line;
    private static Method updateAnchor;

    private ReadLabHighlight() {
    }

    /**
     * Replaces PageImageView.onDraw's per-word loop. Words that sit on the same line and
     * follow each other are drawn as one continuous band instead of one box per word,
     * so the spaces between words are highlighted too and nothing is painted twice.
     */
    public static void drawWords(PageImageView view, Canvas canvas, List<TextWord> words) {
        if (words == null || words.isEmpty()) {
            return;
        }
        if (fill == null) {
            fill = new Paint();
            fill.setColor(FILL);
            line = new Paint();
            line.setColor(0xFF000000);
            line.setStrokeWidth(2f);
        }
        boolean underline = AppState.get().isDrawSelectedTextWithLine;
        RectF run = null;
        TextWord prev = null;
        for (TextWord word : words) {
            // Stock rule: a bare space is only drawn when it sits on the previous word's row.
            if (" ".equals(word.w) && !TextSelectionHelper.isSameRow(prev, word)) {
                continue;
            }
            RectF r = view.transform(word, word.number);
            if (word.w != null && !word.w.isEmpty()) {
                prev = word;
            }
            if (r == null || r.width() <= 0f || r.height() <= 0f) {
                continue;
            }
            if (run != null && continuesRun(run, r)) {
                run.union(r);
            } else {
                flush(canvas, run, underline);
                run = new RectF(r.left, r.top, r.right, r.bottom);
            }
        }
        flush(canvas, run, underline);
    }

    /** Same line (mostly overlapping vertically) and the next word, not a jump backwards or far away. */
    private static boolean continuesRun(RectF run, RectF r) {
        float overlap = Math.min(run.bottom, r.bottom) - Math.max(run.top, r.top);
        float minHeight = Math.min(run.height(), r.height());
        if (overlap < minHeight * 0.5f) {
            return false;
        }
        float gap = r.left - run.right;
        return gap > -minHeight && gap <= Math.max(run.height(), r.height()) * 2f;
    }

    private static void flush(Canvas canvas, RectF run, boolean underline) {
        if (run == null) {
            return;
        }
        canvas.drawRect(run, fill);
        if (underline) {
            canvas.drawLine(run.left, run.bottom, run.right, run.bottom, line);
        }
    }

    /**
     * Replaces BasePageImageView.selectText's post(invalidate): redraw right away when on the
     * UI thread (post() delays it by a main-loop turn, often a whole frame).
     */
    public static void invalidateNow(BasePageImageView view) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            view.invalidate();
        } else {
            view.postInvalidate();
        }
    }

    /**
     * Called at the start of ACTION_UP. In pen highlight mode, a tap (no real movement) on an
     * existing highlight selects that highlight and shows its menu, just as a finger tap does,
     * instead of starting a new one-word selection. Returns true if the event was consumed.
     */
    public static boolean onPenUp(BasePageImageView$ImageSimpleGestureListener listener, MotionEvent event) {
        try {
            BasePageImageView view = listener.this$0;
            if (!view.isLongPress || !AppState.get().isSelectTexByTouch) {
                return false;
            }
            float dx = Math.abs(event.getX() - view.xInit);
            float dy = Math.abs(event.getY() - view.yInit);
            if (dx > TAP_SLOP || dy > TAP_SLOP) {
                return false;
            }
            TextWordsContainer hit = view.textSelectionHelper.findSelectedText(event.getX(), event.getY(), view.getConcatMatrix());
            if (hit == null) {
                return false;
            }
            Log.d(TAG, "pen tap on highlight id=" + hit.getId());
            PageImageState.get().cleanAllSelectedState(view.bookPage);
            hit.setState(TextWordState.ADDED);
            hit.setSelected(true);
            TextWordsContainer copy = hit.clone();
            copy.setSelected(false);
            PageImageState.get().setCurrentMarkedWords(copy);
            if (updateAnchor == null) {
                updateAnchor = BasePageImageView.class.getDeclaredMethod("updateAnchorBySelectedTexts", TextWordsContainer.class);
                updateAnchor.setAccessible(true);
            }
            updateAnchor.invoke(view, copy);
            view.isLongPress = false;
            view.isIgnoreClick = false;
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "onPenUp failed, falling back to stock behaviour", t);
            return false;
        }
    }
}
