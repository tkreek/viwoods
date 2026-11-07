package com.wisky.moduleread.activity;

import android.util.Log;
import android.widget.RadioButton;

/** Wread Lab: open books with the highlight (select-by-pen) tool active instead of writing. */
public final class ReadLabDefaults {
    private ReadLabDefaults() {
    }

    /** Called in ReaderMainActivityEx.prepareForLoadBook just before it reads the button state. */
    public static void selectHighlightTool(RadioButton selectByPen) {
        if (selectByPen != null && !selectByPen.isChecked()) {
            Log.w("ReadLab", "defaulting to highlight tool");
            selectByPen.setChecked(true);
        }
    }
}
