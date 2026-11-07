package local.inkhome;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;

/** Omarchy "Solitude" palette and iA Writer Mono S, the user's desktop theme and font. */
final class Theme {
    static final int BACKGROUND = Color.parseColor("#101315");
    /** The panel lets the wallpaper show through: about 68% opaque. */
    static final int PANEL = (0xAD << 24) | (BACKGROUND & 0x00FFFFFF);
    static final int SELECTION = Color.parseColor("#343d41");
    static final int ACCENT = Color.parseColor("#798186");
    static final int FOREGROUND = Color.parseColor("#cacccc");
    static final int BRIGHT_FOREGROUND = Color.parseColor("#a5aeb4");
    static final int BORDER = Color.parseColor("#a8adb0");

    private static Typeface regular;
    private static Typeface italic;

    private Theme() {
    }

    /**
     * Keep the system status bar (time, Wi-Fi, battery) readable on e-ink: white bar, dark icons.
     * Must run after setContentView (the insets controller needs the decor view).
     */
    static void lightStatusBar(android.view.Window w) {
        w.setStatusBarColor(0xFFFFFFFF);
        android.view.WindowInsetsController c = w.getInsetsController();
        if (c != null) {
            c.setSystemBarsAppearance(android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
        }
    }

    /**
     * Draw under a transparent status bar (dark icons). The home screen puts a white
     * cutout behind the icons; see {@link #cutout}.
     */
    static void edgeToEdge(android.view.Window w) {
        w.setDecorFitsSystemWindows(false);
        w.setStatusBarColor(0x00000000);
        android.view.WindowInsetsController c = w.getInsetsController();
        if (c != null) {
            c.setSystemBarsAppearance(android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
        }
    }

    /** White tab behind the status icons, with the panel border along its open edges. */
    static android.graphics.drawable.Drawable cutout(Context c) {
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(0xFFFFFFFF);
        GradientDrawable edge = new GradientDrawable();
        edge.setColor(BACKGROUND);
        android.graphics.drawable.LayerDrawable d =
                new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{edge, fill});
        int b = dp(c, 2);
        d.setLayerInset(1, b, 0, 0, b);  // border on the left and bottom only
        return d;
    }

    /** A filled, square button: light fill, dark text. */
    static TextView button(Context c, CharSequence s) {
        TextView t = text(c, s, 18, BACKGROUND);
        t.setBackgroundColor(FOREGROUND);
        t.setPadding(dp(c, 14), dp(c, 6), dp(c, 14), dp(c, 6));
        return t;
    }

    static Typeface font(Context c) {
        if (regular == null) {
            regular = Typeface.createFromAsset(c.getAssets(), "fonts/iAWriterMonoS-Regular.ttf");
        }
        return regular;
    }

    static Typeface italic(Context c) {
        if (italic == null) {
            italic = Typeface.createFromAsset(c.getAssets(), "fonts/iAWriterMonoS-Italic.ttf");
        }
        return italic;
    }

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    static TextView text(Context c, CharSequence s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(font(c));
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER_VERTICAL);
        return t;
    }

    /** The Omarchy window look: dark panel with a thin light border, square corners. */
    static GradientDrawable panel(Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(PANEL);
        d.setStroke(dp(c, 2), BORDER);
        return d;
    }
}
