package local.inkhome;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * A quiet e-ink home screen: a Viwoods lock-screen illustration, a clock, and one Omarchy
 * "Solitude" panel listing recent notes and books by name plus a few app shortcuts.
 */
public class HomeActivity extends Activity {
    private static final int RECENT = 5;
    private static final String[][] APPS = {
            {"chatgpt", "com.openai.chatgpt"},
            {"obsidian", "md.obsidian"},
            {"excalidraw", "local.inkdraw"},
            {"settings", "com.wisky.setting.se01"},
    };

    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView clock;
    private TextView date;
    private LinearLayout notesList;
    private LinearLayout booksList;
    private final BroadcastReceiver tick = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateClock();
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setWindowAnimations(0);
        setContentView(build());
        Theme.lightStatusBar(getWindow());
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateClock();
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(tick, f);
        refresh();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            unregisterReceiver(tick);
        } catch (IllegalArgumentException ignored) {
            // not registered
        }
    }

    @Override
    public void onBackPressed() {
        // Home stays home.
    }

    private View build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFFFFFFFF);

        ImageView wall = new ImageView(this);
        wall.setScaleType(ImageView.ScaleType.CENTER_CROP);
        try (InputStream in = getAssets().open("wallpaper.png")) {
            Bitmap bmp = BitmapFactory.decodeStream(in);
            wall.setImageBitmap(bmp);
        } catch (Exception e) {
            android.util.Log.w(Data.TAG, "no wallpaper", e);
        }
        root.addView(wall, new FrameLayout.LayoutParams(-1, -1));

        int pad = Theme.dp(this, 40);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(pad, Theme.dp(this, 56), pad, pad);
        root.addView(column, new FrameLayout.LayoutParams(-1, -1));

        clock = Theme.text(this, "", 84, Theme.BACKGROUND);
        date = Theme.text(this, "", 22, Theme.SELECTION);
        date.setTypeface(Theme.italic(this));
        column.addView(clock);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-2, -2);
        dl.topMargin = Theme.dp(this, 10);
        column.addView(date, dl);

        View spacer = new View(this);
        column.addView(spacer, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Theme.panel(this));
        int pp = Theme.dp(this, 28);
        panel.setPadding(pp, pp, pp, pp);
        column.addView(panel, new LinearLayout.LayoutParams(-1, -2));

        notesList = section(panel, "notes", Data::notesHome, "+ new", v -> Data.newNote(this));
        gap(panel, 26);
        booksList = section(panel, "books", Data::booksHome, null, null);
        gap(panel, 26);
        panel.addView(header("apps", null, null, null));
        gap(panel, 10);
        panel.addView(appsRow());
        return root;
    }

    private interface IntentSource {
        Intent get();
    }

    private LinearLayout section(LinearLayout panel, String title, IntentSource home,
                                 String action, View.OnClickListener onAction) {
        panel.addView(header(title, home, action, onAction));
        gap(panel, 6);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        panel.addView(list, new LinearLayout.LayoutParams(-1, -2));
        return list;
    }

    private View header(String title, IntentSource home, String action, View.OnClickListener onAction) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView t = Theme.text(this, title, 18, Theme.ACCENT);
        t.setLetterSpacing(0.12f);
        if (home != null) {
            t.setText(title + "  ›");
            t.setOnClickListener(v -> start(home.get()));
        }
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        if (action != null) {
            TextView a = Theme.text(this, action, 18, Theme.ACCENT);
            a.setOnClickListener(onAction);
            row.addView(a);
        }
        return row;
    }

    private View appsRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (String[] app : APPS) {
            row.addView(appLink(app[0], v -> Data.launch(this, app[1])));
        }
        View fill = new View(this);
        row.addView(fill, new LinearLayout.LayoutParams(0, 1, 1f));
        row.addView(appLink("all …", v -> start(new Intent(this, AppsActivity.class))));
        return row;
    }

    private TextView appLink(String label, View.OnClickListener l) {
        TextView t = Theme.text(this, label, 22, Theme.FOREGROUND);
        int p = Theme.dp(this, 8);
        t.setPadding(0, p, Theme.dp(this, 30), p);
        t.setOnClickListener(l);
        return t;
    }

    private TextView item(String name, String right, View.OnClickListener l) {
        TextView t = Theme.text(this, "· " + name, 22, Theme.FOREGROUND);
        int p = Theme.dp(this, 7);
        t.setPadding(0, p, 0, p);
        if (l != null) {  // setOnClickListener(null) would still make it swallow taps
            t.setOnClickListener(l);
        }
        return t;
    }

    private View bookRow(Data.Book b) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = item(b.name, null, null);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView pct = Theme.text(this, b.percent + "%", 18, Theme.BRIGHT_FOREGROUND);
        pct.setPadding(Theme.dp(this, 16), 0, 0, 0);
        row.addView(pct);
        row.setOnClickListener(v -> Data.openBook(this, b));
        return row;
    }

    private void gap(ViewGroup parent, int dp) {
        parent.addView(new View(this), new LinearLayout.LayoutParams(1, Theme.dp(this, dp)));
    }

    private void start(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(i);
        } catch (Exception e) {
            android.util.Log.w(Data.TAG, "could not start " + i, e);
        }
    }

    private void updateClock() {
        Date now = new Date();
        clock.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(now));
        date.setText(new SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now).toLowerCase(Locale.getDefault()));
    }

    private void refresh() {
        new Thread(() -> {
            List<Data.Note> notes = Data.notes(this, RECENT);
            List<Data.Book> books = Data.books(this, RECENT);
            main.post(() -> {
                notesList.removeAllViews();
                for (Data.Note n : notes) {
                    notesList.addView(item(n.locked ? n.name + "  (locked)" : n.name, null, v -> Data.openNote(this, n)));
                }
                if (notes.isEmpty()) {
                    notesList.addView(Theme.text(this, "· no notes yet", 22, Theme.BRIGHT_FOREGROUND));
                }
                booksList.removeAllViews();
                for (Data.Book b : books) {
                    booksList.addView(bookRow(b));
                }
                if (books.isEmpty()) {
                    booksList.addView(Theme.text(this, "· no books yet", 22, Theme.BRIGHT_FOREGROUND));
                }
            });
        }, "inkhome-refresh").start();
    }
}
