package com.wisky.moduleepub.fragment;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.foobnix.model.AppState;
import com.foobnix.widget.image.PageImageState;
import com.foobnix.widget.text.TextWordState;
import com.foobnix.widget.text.TextWordsContainer;

/** Wread Lab: commit a new pen highlight as soon as the pen lifts, with no Save tap. */
public final class ReadLabAutoSave {
    private static final String TAG = "ReadLab";
    private static Handler handler;
    // Not private: read by the anonymous Runnable, and dex has no nestmate access.
    static boolean pending;

    private ReadLabAutoSave() {
    }

    /**
     * Called from BaseReaderFragment.onAnchorStateChange(true), before the popup is scheduled.
     * Only new selections made with the pen highlight tool are saved; tapping an existing
     * highlight (state ADDED/UPDATED) and finger selections still show the menu.
     * Returns true when the popup should not be shown.
     *
     * The save is posted rather than done inline: this runs in the middle of the app's
     * "show selection handles" sequence, where hiding the handles is a no-op (they are not
     * visible yet) and the sequence re-shows them afterwards. One main-loop turn later the
     * sequence has finished, so onMarkText()'s hideTextSelectors(true) actually hides them.
     */
    public static boolean maybeAutoSave(final BaseReaderFragment fragment) {
        try {
            if (!AppState.get().isSelectTexByTouch) {
                return false;
            }
            TextWordsContainer selected = fragment.currentSelectedWords;
            if (selected == null || selected.getState() != TextWordState.NEW) {
                return false;
            }
            if (pending) {
                return true;
            }
            pending = true;
            if (handler == null) {
                handler = new Handler(Looper.getMainLooper());
            }
            handler.post(new Runnable() {
                @Override
                public void run() {
                    pending = false;
                    try {
                        int words = PageImageState.get().getCurrentMarkedWords().getWordList().size();
                        Log.w(TAG, "auto-saving highlight, words=" + words);
                        if (words > 0) {
                            fragment.onMarkText();
                        }
                        fragment.hideTextSelectors(true);
                    } catch (Throwable t) {
                        Log.w(TAG, "deferred auto-save failed", t);
                    }
                }
            });
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "auto-save failed, showing the menu instead", t);
            return false;
        }
    }
}
