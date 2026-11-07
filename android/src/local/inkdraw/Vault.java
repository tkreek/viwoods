package local.inkdraw;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Drawings live in the Obsidian vault's Excalidraw folder, in the Obsidian Excalidraw plugin's
 * format (parsing/serialising happens in the page, web/src/obsidian.js). This class only moves
 * text in and out of that one folder, with three safety nets:
 *  - every write goes to a hidden temp file in the same folder, then replaces the file in one rename;
 *  - before the first overwrite of a file in a session, the original is copied to app-private
 *    backups (files/vault-backups);
 *  - if the file's content changed on disk since we read it (e.g. synced from another device; the
 *    check hashes content because sync keeps old timestamps), the save goes to a
 *    "(tablet conflict ...)" copy instead of overwriting.
 */
final class Vault {
    static final File STORAGE = Environment.getExternalStorageDirectory();
    private static final int KEEP_BACKUPS = 50;
    private File dir;

    private final File backups;
    private final SharedPreferences prefs;
    // Content hash of each file as we last read or wrote it. Sync tools (Obsidian Sync etc.) keep
    // the remote modification time, so mtime alone cannot tell us the file changed underneath.
    private final Map<String, String> knownHash = new HashMap<>();
    private final Set<String> backedUp = new HashSet<>();

    Vault(Context c) {
        backups = new File(c.getFilesDir(), "vault-backups");
        prefs = c.getSharedPreferences("vault", Context.MODE_PRIVATE);
        String saved = prefs.getString("folder", null);
        dir = saved == null ? null : new File(saved);
    }

    boolean hasAccess() {
        return Environment.isExternalStorageManager();
    }

    /** The chosen drawings folder, or null if none has been chosen (or it disappeared). */
    synchronized File folder() {
        return dir != null && dir.isDirectory() ? dir : null;
    }

    synchronized boolean setFolder(String path) {
        File f = new File(path);
        if (!f.isDirectory() || !f.canWrite() || !insideStorage(f)) {
            return false;
        }
        dir = f;
        knownHash.clear();
        backedUp.clear();
        prefs.edit().putString("folder", f.getAbsolutePath()).remove("last").apply();
        return true;
    }

    /** True when the folder is inside an Obsidian vault (an ancestor has a .obsidian folder). */
    boolean isObsidian() {
        for (File d = folder(); d != null && insideStorage(d); d = d.getParentFile()) {
            if (new File(d, ".obsidian").isDirectory()) {
                return true;
            }
        }
        return false;
    }

    /** JSON {path, parent, dirs: [...]} for the in-app folder browser. */
    String browse(String path) {
        File d = path == null || path.isEmpty() ? STORAGE : new File(path);
        if (!d.isDirectory() || !insideStorage(d)) {
            d = STORAGE;
        }
        File[] subs = d.listFiles(f -> f.isDirectory() && !f.getName().startsWith("."));
        StringBuilder sb = new StringBuilder("{\"path\":").append(quote(d.getAbsolutePath()))
                .append(",\"parent\":").append(d.equals(STORAGE) ? "null" : quote(d.getParent()))
                .append(",\"dirs\":[");
        if (subs != null) {
            java.util.Arrays.sort(subs, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (int i = 0; i < subs.length; i++) {
                sb.append(i > 0 ? "," : "").append(quote(subs[i].getName()));
            }
        }
        return sb.append("]}").toString();
    }

    /** One-tap choices: Excalidraw folders of Obsidian vaults found in common places. */
    String suggestions() {
        StringBuilder sb = new StringBuilder("[");
        int n = 0;
        for (String root : new String[]{"Obsidian", "Documents", "Documents/Obsidian", ""}) {
            File[] vaults = new File(STORAGE, root).listFiles(f -> f.isDirectory() && new File(f, ".obsidian").isDirectory());
            if (vaults == null) {
                continue;
            }
            for (File v : vaults) {
                File ex = new File(v, "Excalidraw");
                sb.append(n++ > 0 ? "," : "").append("{\"path\":").append(quote((ex.isDirectory() ? ex : v).getAbsolutePath()))
                        .append(",\"label\":").append(quote("Obsidian: " + v.getName() + (ex.isDirectory() ? " / Excalidraw" : "")))
                        .append('}');
            }
        }
        return sb.append(']').toString();
    }

    boolean makeFolder(String parent, String name) {
        if (name == null || name.isEmpty() || name.contains("/") || name.startsWith(".")) {
            return false;
        }
        File f = new File(parent, name);
        return insideStorage(f) && (f.isDirectory() || f.mkdirs());
    }

    private static boolean insideStorage(File f) {
        try {
            String root = STORAGE.getCanonicalPath();
            String p = f.getCanonicalPath();
            return p.equals(root) || p.startsWith(root + "/");
        } catch (IOException e) {
            return false;
        }
    }

    /** JSON array of {name, mtime} for drawings, newest first. */
    String list() {
        File base = folder();
        File[] files = base == null ? null : base.listFiles((d, n) -> !n.startsWith(".")
                && (n.endsWith(".excalidraw.md") || n.endsWith(".excalidraw")));
        StringBuilder sb = new StringBuilder("[");
        if (files != null) {
            java.util.Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            for (int i = 0; i < files.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append("{\"name\":").append(quote(files[i].getName()))
                        .append(",\"mtime\":").append(files[i].lastModified()).append('}');
            }
        }
        return sb.append(']').toString();
    }

    synchronized String read(String name) throws IOException {
        File f = file(name);
        byte[] bytes = Files.readAllBytes(f.toPath());
        String text = new String(bytes, StandardCharsets.UTF_8);
        knownHash.put(name, sha256(bytes));
        prefs.edit().putString("last", name).apply();
        return text;
    }

    /** Returns the name actually written (differs when a conflict copy was made). */
    synchronized String write(String name, String text) throws IOException {
        File f = file(name);
        String target = name;
        String known = knownHash.get(name);
        if (f.exists() && known != null && !known.equals(sha256(Files.readAllBytes(f.toPath())))) {
            String stamp = new SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.ROOT).format(new Date());
            String base = name.replaceAll("\\.excalidraw(\\.md)?$", "");
            String ext = name.substring(base.length());
            target = base + " (tablet conflict " + stamp + ")" + ext;
            Log.w(MainActivity.TAG, name + " changed on disk; saving to " + target);
            f = file(target);
        } else if (f.exists() && backedUp.add(name)) {
            backup(f);
        }
        File tmp = new File(f.getParentFile(), "." + f.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        try {
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        knownHash.put(target, sha256(text.getBytes(StandardCharsets.UTF_8)));
        if (!target.equals(name)) {
            knownHash.remove(name);
            prefs.edit().putString("last", target).apply();
        }
        return target;
    }

    String lastOpened() {
        String last = prefs.getString("last", null);
        return last != null && file(last).exists() ? last : null;
    }

    private void backup(File f) {
        try {
            backups.mkdirs();
            String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
            Files.copy(f.toPath(), new File(backups, stamp + " " + f.getName()).toPath(),
                    StandardCopyOption.REPLACE_EXISTING);
            File[] all = backups.listFiles();
            if (all != null && all.length > KEEP_BACKUPS) {
                java.util.Arrays.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
                for (int i = 0; i < all.length - KEEP_BACKUPS; i++) {
                    all[i].delete();
                }
            }
        } catch (IOException e) {
            Log.w(MainActivity.TAG, "vault backup failed", e);
        }
    }

    /** Only plain names inside the chosen folder: no paths, no hidden files. */
    private File file(String name) {
        File base = folder();
        if (base == null) {
            throw new IllegalStateException("no drawings folder chosen");
        }
        if (name == null || name.isEmpty() || name.contains("/") || name.contains("\\") || name.startsWith(".")
                || !(name.endsWith(".excalidraw.md") || name.endsWith(".excalidraw"))) {
            throw new IllegalArgumentException("bad drawing name: " + name);
        }
        return new File(base, name);
    }

    private static String sha256(byte[] bytes) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String quote(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            if (ch == '"' || ch == '\\') {
                sb.append('\\').append(ch);
            } else if (ch < 0x20) {
                sb.append(String.format(Locale.ROOT, "\\u%04x", (int) ch));
            } else {
                sb.append(ch);
            }
        }
        return sb.append('"').toString();
    }
}
