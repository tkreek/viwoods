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

    /** Returns the selection, or null to fall back to the stock implementation. */
    public static TextWordsContainer select(TextSelectionHelper helper, float x, float y,
                                            float xInit, float yInit, Matrix matrix) {
        try {
            if (AppSP.get().isDouble || !AppState.get().isAllowTextSelection) {
                return null;
            }
            TextWord[][] pageText = helper.getPageText();
            if (pageText == null || pageText.length == 0) {
                return null;
            }
            float[] pts = {xInit, yInit, x, y};
            Matrix inverse = new Matrix();
            if (matrix != null && matrix.invert(inverse)) {
                inverse.mapPoints(pts);
            }

            // Reading-order word list, skipping the same words stock skips, and assigning
            // startIndex exactly as stock does (onMarkText relies on it).
            List<TextWord> words = new ArrayList<TextWord>();
            List<RectF> rects = new ArrayList<RectF>();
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
            if (words.isEmpty()) {
                return null;
            }
            int a = nearest(words, rects, pts[0], pts[1]);
            int b = nearest(words, rects, pts[2], pts[3]);
            if (a < 0 || b < 0) {
                return null;
            }
            int lo = Math.min(a, b);
            int hi = Math.max(a, b);

            TempHolder.get().textFromPage = helper.page;
            PageImageState state = PageImageState.get();
            state.cleanCurrentSelectedWord();
            for (int i = lo; i <= hi; i++) {
                state.addSelectedWord(words.get(i));
            }
            TextWordsContainer selected = state.getCurrentMarkedWords();
            TextWordSorter.sortTextWords(selected.getWordList());
            return selected;
        } catch (Throwable t) {
            Log.w("ReadLab", "selection failed, using stock selection", t);
            return null;
        }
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
    private static int nearest(List<TextWord> words, List<RectF> rects, float px, float py) {
        int best = -1;
        float bestDy = Float.MAX_VALUE;
        float bestDx = Float.MAX_VALUE;
        for (int i = 0; i < words.size(); i++) {
            String w = words.get(i).w;
            if (w == null || w.trim().isEmpty()) {
                continue;
            }
            RectF r = rects.get(i);
            float dy = py < r.top ? r.top - py : (py > r.bottom ? py - r.bottom : 0f);
            float dx = px < r.left ? r.left - px : (px > r.right ? px - r.right : 0f);
            // Same line when within half a pixel; then prefer the horizontally nearest word.
            if (dy < bestDy - 0.5f || (Math.abs(dy - bestDy) <= 0.5f && dx < bestDx)) {
                best = i;
                bestDy = dy;
                bestDx = dx;
            }
        }
        return best;
    }
}
