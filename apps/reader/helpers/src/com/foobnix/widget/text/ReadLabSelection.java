package com.foobnix.widget.text;

import android.graphics.Matrix;
import android.graphics.RectF;
import android.util.Log;

import com.foobnix.model.AppSP;
import com.foobnix.model.AppState;
import com.foobnix.sys.TempHolder;
import com.foobnix.widget.image.PageImageState;

import org.ebookdroid.droids.mupdf.codec.TextWord;

import java.util.ArrayList;
import java.util.List;

/**
 * Wread Lab replacement for TextSelectionHelper.selectText.
 *
 * Stock selection treats a multi-line drag as a rectangle and takes every word fully inside
 * it, so a pen tip drifting a few pixels above or below a line grabs that whole line (and a
 * tap that wobbles across a line gap highlights a full line). Here each end of the stroke is
 * snapped to its nearest word - nearest line first, then nearest word on that line - and the
 * selection is every word between the two in reading order, like a normal text cursor.
 */
public final class ReadLabSelection {
    private ReadLabSelection() {
    }

    // Per-page cache: rebuilding the word list and transforming every word on each pen move
    // was the largest remaining cost while dragging.
    private static TextWord[][] cachedText;
    private static TextSelectionHelper cachedHelper;
    private static RectF cachedFirst;
    private static final List<TextWord> words = new ArrayList<TextWord>();
    private static final List<RectF> rects = new ArrayList<RectF>();
    // Flat copies for the hot nearest() loop: bounds of real (non-blank) words only.
    private static float[] bounds = new float[0];
    private static int[] boundIndex = new int[0];
    private static int boundCount;
    private static int lastLo = -1;
    private static int lastHi = -1;
    private static boolean unchanged;

    /** Returns the selection, or null to fall back to the stock implementation. */
    public static TextWordsContainer select(TextSelectionHelper helper, float x, float y,
                                            float xInit, float yInit, Matrix matrix) {
        unchanged = false;
        try {
            if (AppSP.get().isDouble || !AppState.get().isAllowTextSelection) {
                return null;
            }
            TextWord[][] pageText = helper.getPageText();
            if (pageText == null || pageText.length == 0) {
                return null;
            }
            if (!cacheValid(helper, pageText)) {
                rebuild(helper, pageText);
            }
            if (words.isEmpty()) {
                return null;
            }
            float[] pts = {xInit, yInit, x, y};
            Matrix inverse = new Matrix();
            if (matrix != null && matrix.invert(inverse)) {
                inverse.mapPoints(pts);
            }
            int a = nearest(pts[0], pts[1]);
            int b = nearest(pts[2], pts[3]);
            if (a < 0 || b < 0) {
                return null;
            }
            int lo = Math.min(a, b);
            int hi = Math.max(a, b);

            PageImageState state = PageImageState.get();
            TextWordsContainer selected = state.getCurrentMarkedWords();
            List<TextWord> list = selected.getWordList();
            if (lo == lastLo && hi == lastHi && list.size() == hi - lo + 1
                    && !list.isEmpty() && list.get(0) == words.get(lo)) {
                unchanged = true;  // same words as the last move: skip the redraw
                return selected;
            }
            TempHolder.get().textFromPage = helper.page;
            state.cleanCurrentSelectedWord();
            selected = state.getCurrentMarkedWords();
            // Words are already unique and in reading order, so add them in one go instead of
            // addSelectedWord()'s per-word contains() check plus a sort.
            selected.getWordList().addAll(words.subList(lo, hi + 1));
            lastLo = lo;
            lastHi = hi;
            return selected;
        } catch (Throwable t) {
            Log.w("ReadLab", "selection failed, using stock selection", t);
            return null;
        }
    }

    /** True once after a select() call that left the selection exactly as it was. */
    public static boolean consumeUnchanged() {
        boolean u = unchanged;
        unchanged = false;
        return u;
    }

    private static boolean cacheValid(TextSelectionHelper helper, TextWord[][] pageText) {
        if (pageText != cachedText || helper != cachedHelper || words.isEmpty()) {
            return false;
        }
        // The transform depends on the rendered page size; recheck it on the first word.
        RectF now = helper.transform(words.get(0));
        return cachedFirst != null && now.left == cachedFirst.left && now.top == cachedFirst.top
                && now.right == cachedFirst.right && now.bottom == cachedFirst.bottom;
    }

    // Reading-order word list, skipping the same words stock skips, and assigning startIndex
    // exactly as stock does (onMarkText relies on it).
    private static void rebuild(TextSelectionHelper helper, TextWord[][] pageText) {
        words.clear();
        rects.clear();
        lastLo = -1;
        lastHi = -1;
        TextWord prev = null;
        int length = 0;
        for (TextWord[] row : pageText) {
            if (row == null) {
                continue;
            }
            for (TextWord word : row) {
                if (skip(word, prev)) {
                    continue;
                }
                word.startIndex = length;
                length += word.w == null ? 0 : word.w.trim().length();
                words.add(word);
                rects.add(helper.transform(word));
                if (word.w != null && !word.w.isEmpty()) {
                    prev = word;
                }
            }
        }
        if (bounds.length < words.size() * 4) {
            bounds = new float[words.size() * 4];
            boundIndex = new int[words.size()];
        }
        boundCount = 0;
        for (int i = 0; i < words.size(); i++) {
            String w = words.get(i).w;
            if (w == null || w.trim().isEmpty()) {
                continue;
            }
            RectF r = rects.get(i);
            int k = boundCount * 4;
            bounds[k] = r.left;
            bounds[k + 1] = r.top;
            bounds[k + 2] = r.right;
            bounds[k + 3] = r.bottom;
            boundIndex[boundCount++] = i;
        }
        cachedText = pageText;
        cachedHelper = helper;
        cachedFirst = words.isEmpty() ? null : rects.get(0);
    }

    private static boolean skip(TextWord word, TextWord prev) {
        if (word == null) {
            return true;
        }
        RectF o = word.getOriginal();
        if (o == null || o.width() == 0f || o.height() == 0f || word.left < 0f || word.top < 0f
                || word.right < 0f || word.bottom < 0f) {
            return true;
        }
        return " ".equals(word.w) && !TextSelectionHelper.isSameRow(prev, word);
    }

    /** Index of the real (non-blank) word nearest to (px, py): vertical distance first. */
    private static int nearest(float px, float py) {
        int best = -1;
        float bestDy = Float.MAX_VALUE;
        float bestDx = Float.MAX_VALUE;
        float[] b = bounds;
        for (int n = 0; n < boundCount; n++) {
            int k = n * 4;
            float left = b[k], top = b[k + 1], right = b[k + 2], bottom = b[k + 3];
            float dy = py < top ? top - py : (py > bottom ? py - bottom : 0f);
            if (dy > bestDy + 0.5f) {
                continue;
            }
            float dx = px < left ? left - px : (px > right ? px - right : 0f);
            // Same line when within half a pixel; then prefer the horizontally nearest word.
            if (dy < bestDy - 0.5f || dx < bestDx) {
                best = boundIndex[n];
                bestDy = dy;
                bestDx = dx;
            }
        }
        return best;
    }
}
