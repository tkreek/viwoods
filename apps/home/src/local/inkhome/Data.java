package local.inkhome;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Recent notes, read from the same exported provider the Viwoods launcher uses, and recent
 * books from the books app (apps/books, a Calibre-Web reader), with the intents that open
 * them. Without the books app, books come from the Viwoods reader as before (see
 * HANDOFF.md, "Ink Home").
 */
final class Data {
    static final String TAG = "InkHome";
    static final String NOTES_PKG = "com.wisky.notewriter";
    static final String READ_PKG = "com.wisky.read";
    static final String BOOKS_PKG = "local.inkbooks";
    static final Uri INKBOOKS_URI = Uri.parse("content://local.inkbooks.recent/books");
    private static final Uri NOTES_URI = Uri.parse("content://com.wisky.libnotewriter.contentprovider.FileInfoProvider/file_info");
    private static final Uri BOOKS_URI = Uri.parse("content://com.wisky.ReadContentProvider/query");
    private static final int FLAG_NO_ANIMATION = Intent.FLAG_ACTIVITY_NO_ANIMATION;

    static final class Note {
        String id;
        String name;
        boolean locked;
    }

    static final class Book {
        String id;
        String name;
        String path;      // Viwoods reader only
        int percent;
        boolean inkbooks; // from the books app
    }

    private Data() {
    }

    static List<Note> notes(Context c, int limit) {
        List<Note> out = new ArrayList<>();
        try (Cursor cur = c.getContentResolver().query(NOTES_URI,
                new String[]{"id", "fileName", "fileState"}, "fileType = ?", new String[]{"20"},
                "lastModifiedTime DESC")) {
            if (cur == null) {
                return out;
            }
            while (cur.moveToNext() && out.size() < limit) {
                int state = cur.getInt(2);
                if ((state & 4) != 0) {  // deleted (same rule as the stock launcher)
                    continue;
                }
                Note n = new Note();
                n.id = cur.getString(0);
                n.name = cur.getString(1);
                n.locked = (state & 2) != 0;
                out.add(n);
            }
        } catch (Exception e) {
            Log.w(TAG, "notes query failed", e);
        }
        return out;
    }

    /** True if the books app is installed (its list replaces the Viwoods reader's). */
    static boolean hasInkBooks(Context c) {
        return c.getPackageManager().resolveContentProvider("local.inkbooks.recent", 0) != null;
    }

    static List<Book> books(Context c, int limit) {
        return hasInkBooks(c) ? inkBooks(c, limit) : viwoodsBooks(c, limit);
    }

    private static List<Book> inkBooks(Context c, int limit) {
        List<Book> out = new ArrayList<>();
        try (Cursor cur = c.getContentResolver().query(INKBOOKS_URI, null, null, null, null)) {
            while (cur != null && cur.moveToNext() && out.size() < limit) {
                Book b = new Book();
                b.inkbooks = true;
                b.id = String.valueOf(cur.getInt(cur.getColumnIndexOrThrow("id")));
                b.name = cur.getString(cur.getColumnIndexOrThrow("title"));
                b.percent = Math.round(100 * cur.getFloat(cur.getColumnIndexOrThrow("fraction")));
                out.add(b);
            }
        } catch (Exception e) {
            Log.w(TAG, "books app query failed", e);
        }
        return out;
    }

    private static List<Book> viwoodsBooks(Context c, int limit) {
        List<Book> out = new ArrayList<>();
        try (Cursor cur = c.getContentResolver().query(BOOKS_URI, null, null, null, null)) {
            if (cur == null) {
                return out;
            }
            List<long[]> order = new ArrayList<>();
            List<Book> all = new ArrayList<>();
            int iId = cur.getColumnIndexOrThrow("bookId");
            int iName = cur.getColumnIndexOrThrow("bookName");
            int iPath = cur.getColumnIndexOrThrow("bookPath");
            int iPage = cur.getColumnIndexOrThrow("pageIndexShow");
            int iCount = cur.getColumnIndexOrThrow("pageCount");
            int iTime = cur.getColumnIndexOrThrow("upDataTime");
            while (cur.moveToNext()) {
                Book b = new Book();
                b.id = cur.getString(iId);
                b.path = cur.getString(iPath);
                b.name = prettyName(cur.getString(iName));
                int count = cur.getInt(iCount);
                b.percent = count > 0 ? Math.min(100, Math.round(100f * cur.getInt(iPage) / count)) : 0;
                if (b.path == null || b.path.isEmpty()) {
                    continue;
                }
                order.add(new long[]{cur.getLong(iTime), all.size()});
                all.add(b);
            }
            order.sort((a, b) -> Long.compare(b[0], a[0]));
            for (long[] o : order) {
                if (out.size() >= limit) {
                    break;
                }
                out.add(all.get((int) o[1]));
            }
        } catch (Exception e) {
            Log.w(TAG, "books query failed", e);
        }
        return out;
    }

    /** "The_Infinity_Machine.epub" -> "The Infinity Machine". */
    static String prettyName(String file) {
        if (file == null) {
            return "";
        }
        String s = file.replaceAll("(?i)\\.(epub|pdf|mobi|azw3?|txt)$", "");
        s = s.replaceAll("_z_library.*$", "").replace('_', ' ').trim();
        return s.replaceAll("\\s+", " ");
    }

    static void openNote(Context c, Note n) {
        Intent home = notesHome();
        Intent open = new Intent();
        if (n.locked) {
            open.setComponent(new ComponentName(NOTES_PKG, "com.wisky.modulenotemanager.encrypt.UnlockNoteActivity"));
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | FLAG_NO_ANIMATION | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        } else {
            open.setComponent(new ComponentName(NOTES_PKG, "com.wisky.modulenotetaking.NoteTakingActivity"));
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | FLAG_NO_ANIMATION);
        }
        open.putExtra("EXTRA_NAME_NOTE_ID", n.id);
        startStack(c, home, open);
    }

    static void newNote(Context c) {
        Intent open = new Intent();
        open.setComponent(new ComponentName(NOTES_PKG, "com.wisky.modulenotetaking.NoteTakingActivity"));
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | FLAG_NO_ANIMATION);
        startStack(c, notesHome(), open);
    }

    static Intent notesHome() {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.setComponent(new ComponentName(NOTES_PKG, "com.wisky.modulenotemanager.SidebarNoteManagerActivity"));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | FLAG_NO_ANIMATION | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        return i;
    }

    static Intent booksHome(Context c) {
        if (hasInkBooks(c)) {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.setClassName(BOOKS_PKG, BOOKS_PKG + ".MainActivity");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | FLAG_NO_ANIMATION);
            return i;
        }
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.setComponent(new ComponentName(READ_PKG, "com.wisky.modulebookshelf.activity.BookShelfActivity"));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | FLAG_NO_ANIMATION);
        return i;
    }

    static void openBook(Context c, Book b) {
        if (b.inkbooks) {
            // MAIN, to match the activity's launcher filter: Android 13 blocks explicit
            // intents to another app's activity that don't match one of its filters.
            Intent open = new Intent(Intent.ACTION_MAIN);
            open.setClassName(BOOKS_PKG, BOOKS_PKG + ".MainActivity");
            open.putExtra("bookId", Integer.parseInt(b.id));
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | FLAG_NO_ANIMATION);
            try {
                c.startActivity(open);
            } catch (Exception e) {
                Log.w(TAG, "could not open book " + b.id, e);
            }
            return;
        }
        boolean epub = b.path.toLowerCase().endsWith("epub");
        Intent open = new Intent(Intent.ACTION_MAIN);
        open.setComponent(new ComponentName(READ_PKG, epub
                ? "com.wisky.moduleread.activity.ReadEpubMainActivity"
                : "com.wisky.moduleread.activity.ReadMainActivity"));
        open.putExtra("filePath", b.path);
        open.putExtra("fileId", b.id);
        open.putExtra("fileName", b.name);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | FLAG_NO_ANIMATION);
        startStack(c, booksHome(c), open);
    }

    /** Like the stock launcher: the list screen underneath, so Back returns to it. */
    private static void startStack(Context c, Intent under, Intent top) {
        try {
            c.startActivities(new Intent[]{under, top});
        } catch (Exception e) {
            Log.w(TAG, "could not open " + top.getComponent(), e);
            try {
                c.startActivity(under);
            } catch (Exception ignored) {
                // nothing else to try
            }
        }
    }

    static void launch(Context c, String pkg) {
        Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) {
            Log.w(TAG, "no launcher activity for " + pkg);
            return;
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | FLAG_NO_ANIMATION);
        c.startActivity(i);
    }
}
