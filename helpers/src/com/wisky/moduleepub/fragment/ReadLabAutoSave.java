package com.wisky.moduleepub.fragment;

import android.util.Log;

import com.foobnix.model.AppState;
import com.foobnix.widget.text.TextWordState;
import com.foobnix.widget.text.TextWordsContainer;

/** Wread Lab: commit a new pen highlight as soon as the pen lifts, with no Save tap. */
public final class ReadLabAutoSave {
    private ReadLabAutoSave() {
    }

    /**
     * Called from BaseReaderFragment.onAnchorStateChange(true), before the popup is scheduled.
     * Only new selections made with the pen highlight tool are saved; tapping an existing
     * highlight (state ADDED/UPDATED) and finger selections still show the menu.
     * Returns true if the selection was saved and the popup should not be shown.
     */
    public static boolean maybeAutoSave(BaseReaderFragment fragment) {
        try {
            if (!AppState.get().isSelectTexByTouch) {
                return false;
            }
            TextWordsContainer selected = fragment.currentSelectedWords;
            if (selected == null || selected.getState() != TextWordState.NEW) {
                return false;
            }
            Log.d("ReadLab", "auto-saving new highlight");
            fragment.onMarkText();
            return true;
        } catch (Throwable t) {
            Log.w("ReadLab", "auto-save failed, showing the menu instead", t);
            return false;
        }
    }
}
