package local.inkbooks;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Books on the tablet, most recently opened first, for Ink Home's "books" list:
 *
 *   content://local.inkbooks.recent/books  ->  id, title, authors, fraction, opened
 *
 * Read only, and guarded by the signature permission local.inkbooks.permission.READ_RECENT
 * (apps signed with the same key: Ink Home). Open a row with
 * Intent(ACTION_MAIN).setClassName("local.inkbooks", "local.inkbooks.MainActivity")
 * .putExtra("bookId", id).
 */
public final class RecentProvider extends ContentProvider {
    static final String[] COLUMNS = {"id", "title", "authors", "fraction", "opened"};

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        MatrixCursor out = new MatrixCursor(COLUMNS);
        JSONArray list = Library.local(new java.io.File(getContext().getFilesDir(), "books"));
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            JSONObject b = o == null ? null : o.optJSONObject("book");
            if (b == null || !new java.io.File(getContext().getFilesDir(), "books/" + b.optInt("id") + ".epub").exists()) {
                continue;
            }
            JSONObject pos = o.optJSONObject("position");
            out.addRow(new Object[]{b.optInt("id"), b.optString("title"), b.optString("authors"),
                    pos == null ? 0.0 : pos.optDouble("fraction", 0), o.optLong("opened")});
        }
        out.setNotificationUri(getContext().getContentResolver(), uri);
        return out;
    }

    /** Tells readers of the list (Ink Home) that it changed. */
    static void changed(android.content.Context c) {
        c.getContentResolver().notifyChange(Uri.parse("content://local.inkbooks.recent/books"), null);
    }

    @Override
    public String getType(Uri uri) {
        return "vnd.android.cursor.dir/vnd.local.inkbooks.book";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("read only");
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        throw new UnsupportedOperationException("read only");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException("read only");
    }
}
