package com.wisky.moduleread.activity;

import android.util.Log;
import android.widget.RadioButton;

import com.blankj.utilcode.util.LogUtils;

import java.io.File;

/** Wread Lab: defaults applied each time a book is opened. */
public final class ReadLabDefaults {
    private static final String VERBOSE_MARKER = "/sdcard/Android/data/com.wisky.readlab/files/verbose-log";

    private ReadLabDefaults() {
    }

    /**
     * Called in ReaderMainActivityEx.prepareForLoadBook just before it reads the button state:
     * open books with the highlight (select-by-pen) tool active instead of writing.
     */
    public static void selectHighlightTool(RadioButton selectByPen) {
        quietAppLogging();
        if (selectByPen != null && !selectByPen.isChecked()) {
            Log.w("ReadLab", "defaulting to highlight tool");
            selectByPen.setChecked(true);
        }
    }

    /**
     * The app logs through blankj LogUtils on every pen move (e.g. PageImageState.resetMatrix via
     * getConcatMatrix), and each call builds a stack-trace header: ~27% of the UI thread while
     * dragging a selection. Switch it off unless the marker file VERBOSE_MARKER exists.
     * ReadLab's own Log.w diagnostics are unaffected.
     */
    private static void quietAppLogging() {
        try {
            boolean verbose = new File(VERBOSE_MARKER).exists();
            LogUtils.getConfig().setLogSwitch(verbose);
            Log.w("ReadLab", "app logging " + (verbose ? "on" : "off"));
        } catch (Throwable t) {
            Log.w("ReadLab", "could not change app logging", t);
        }
    }
}
