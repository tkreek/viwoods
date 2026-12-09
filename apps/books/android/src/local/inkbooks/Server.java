package local.inkbooks;

import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Client for a Calibre-Web (Automated) server, using the endpoints its own web pages use:
 * a login session (cookie) plus the page's CSRF token for posts. One instance per app; all
 * calls block, so callers run them off the main thread. Calls are serialised because the
 * session and token are shared.
 *
 *   /ajax/listbooks                      book list (JSON), with search and sort
 *   /cover/{id}/md, /download/{id}/epub  cover, book file
 *   /read/{id}/epub                      the web reader's page, holding the user's bookmark
 *   /ajax/bookmark/{id}/EPUB             set the bookmark (an EPUB CFI, as epub.js writes)
 *   /admin/book/{id}                     edit form: finds the Highlights custom column
 *   /ajax/editbooks/custom_column_{n}    set a custom column's value
 */
final class Server {
    /** The custom column (lookup name "highlights", type long text) highlights are written to. */
    static final String COLUMN_LABEL = "Highlights";

    private static final Pattern CSRF = Pattern.compile("name=\"csrf_token\" value=\"([^\"]+)\"");
    private static final Pattern BOOKMARK = Pattern.compile("bookmark: \"([^\"]*)\"");
    private static final int TIMEOUT_MS = 20000;

    private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
    private String base;
    private String user;
    private String pass;
    private String csrf;
    private boolean loggedIn;
    /** custom_column_N id of the Highlights column; 0 = not looked up, -1 = absent. */
    private int highlightsColumn;

    static final class HttpException extends IOException {
        final int code;

        HttpException(int code, String msg) {
            super(msg);
            this.code = code;
        }
    }

    synchronized void configure(String base, String user, String pass) {
        this.base = base == null ? null : base.replaceAll("/+$", "");
        this.user = user;
        this.pass = pass;
        loggedIn = false;
        csrf = null;
        highlightsColumn = 0;
        cookies.getCookieStore().removeAll();
    }

    synchronized boolean configured() {
        return base != null && user != null && pass != null;
    }

    /** Logs in; throws with a readable message on failure. */
    synchronized void login() throws IOException {
        if (!configured()) {
            throw new IOException("not signed in");
        }
        cookies.getCookieStore().removeAll();
        loggedIn = false;
        String page = text(request("GET", "/login", null, false));
        String token = match(CSRF, page);
        String form = "csrf_token=" + enc(token) + "&username=" + enc(user) + "&password=" + enc(pass)
                + "&remember_me=on&next=%2F";
        HttpURLConnection c = request("POST", "/login", form, false);
        int code = c.getResponseCode();
        String to = c.getHeaderField("Location");
        c.disconnect();
        if (code != 302 || to == null || to.contains("/login")) {
            throw new IOException("wrong username or password");
        }
        loggedIn = true;
        csrf = null;
    }

    /** GET returning the body as text, logging in first (or again) as needed. */
    synchronized String get(String path) throws IOException {
        return text(authed("GET", path, null, null));
    }

    /** GET into a file (written to a temporary file, then renamed). */
    synchronized void download(String path, File to) throws IOException {
        HttpURLConnection c = authed("GET", path, null, null);
        File tmp = new File(to.getPath() + ".part");
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(tmp)) {
            copy(in, out);
        } finally {
            c.disconnect();
        }
        if (!tmp.renameTo(to)) {
            throw new IOException("cannot write " + to);
        }
    }

    /** The user's bookmark for a book (the web reader's position), or "". */
    synchronized String bookmark(int id) throws IOException {
        String page = get("/read/" + id + "/epub");
        token(page);
        Matcher m = BOOKMARK.matcher(page);
        return m.find() ? unescapeHtml(m.group(1)) : "";
    }

    synchronized void setBookmark(int id, String cfi) throws IOException {
        post("/ajax/bookmark/" + id + "/EPUB", "bookmark=" + enc(cfi));
    }

    /**
     * The Highlights column's current value for a book, or null if the library has no such
     * column. Also learns the column's id from the book's edit form.
     */
    synchronized String highlights(int id) throws IOException {
        String page = get("/admin/book/" + id);
        token(page);
        Matcher label = Pattern.compile("<label for=\"custom_column_(\\d+)\">\\s*"
                + Pattern.quote(COLUMN_LABEL) + "\\s*</label>", Pattern.CASE_INSENSITIVE).matcher(page);
        if (!label.find()) {
            highlightsColumn = -1;
            return null;
        }
        highlightsColumn = Integer.parseInt(label.group(1));
        Matcher area = Pattern.compile("<textarea[^>]*name=\"custom_column_" + highlightsColumn
                + "\"[^>]*>(.*?)</textarea>", Pattern.DOTALL).matcher(page);
        return area.find() ? unescapeHtml(area.group(1)) : "";
    }

    /** Writes the Highlights column. Returns false if the library has no such column. */
    synchronized boolean setHighlights(int id, String html) throws IOException {
        if (highlightsColumn <= 0) {
            highlights(id);
        }
        if (highlightsColumn < 0) {
            return false;
        }
        post("/ajax/editbooks/custom_column_" + highlightsColumn, "pk=" + id + "&value=" + enc(html));
        return true;
    }

    // ---- plumbing ----

    private void post(String path, String form) throws IOException {
        if (csrf == null) {
            token(get("/me"));
        }
        HttpURLConnection c = authed("POST", path, form, csrf);
        int code = c.getResponseCode();
        c.disconnect();
        if (code == 400) {
            // Stale CSRF token (new session): fetch a fresh one and retry once.
            token(get("/me"));
            c = authed("POST", path, form, csrf);
            code = c.getResponseCode();
            c.disconnect();
        }
        if (code >= 300) {
            throw new HttpException(code, "POST " + path + ": HTTP " + code);
        }
    }

    /** A request that needs the session: logs in if there is none or it has expired. */
    private HttpURLConnection authed(String method, String path, String form, String token) throws IOException {
        if (!loggedIn) {
            login();
        }
        HttpURLConnection c = request(method, path, form, false, token);
        if (expired(c)) {
            c.disconnect();
            login();
            if (token != null) {
                token(get("/me"));
                token = csrf;
            }
            c = request(method, path, form, false, token);
        }
        int code = c.getResponseCode();
        if (code >= 400) {
            c.disconnect();
            throw new HttpException(code, method + " " + path + ": HTTP " + code);
        }
        return c;
    }

    private static boolean expired(HttpURLConnection c) throws IOException {
        int code = c.getResponseCode();
        String to = c.getHeaderField("Location");
        return code == 401 || (code == 302 && to != null && to.contains("/login"));
    }

    private HttpURLConnection request(String method, String path, String form, boolean follow) throws IOException {
        return request(method, path, form, follow, null);
    }

    private HttpURLConnection request(String method, String path, String form, boolean follow, String token)
            throws IOException {
        URL url = new URL(base + path);
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setInstanceFollowRedirects(follow);
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(TIMEOUT_MS * 3);
        c.setRequestMethod(method);
        c.setRequestProperty("User-Agent", "InkBooks/0.1");
        URI uri = URI.create(base);
        StringBuilder jar = new StringBuilder();
        for (HttpCookie k : cookies.getCookieStore().get(uri)) {
            if (jar.length() > 0) {
                jar.append("; ");
            }
            jar.append(k.getName()).append('=').append(k.getValue());
        }
        if (jar.length() > 0) {
            c.setRequestProperty("Cookie", jar.toString());
        }
        if (token != null) {
            c.setRequestProperty("X-CSRFToken", token);
        }
        if (form != null) {
            byte[] body = form.getBytes(StandardCharsets.UTF_8);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream o = c.getOutputStream()) {
                o.write(body);
            }
        }
        c.getResponseCode();
        cookies.put(uri, c.getHeaderFields());
        return c;
    }

    private void token(String page) {
        Matcher m = CSRF.matcher(page);
        if (m.find()) {
            csrf = m.group(1);
        }
    }

    private static String text(HttpURLConnection c) throws IOException {
        try (InputStream in = c.getResponseCode() < 400 ? c.getInputStream() : c.getErrorStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            if (in != null) {
                copy(in, b);
            }
            return b.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
    }

    private static String match(Pattern p, String s) throws IOException {
        Matcher m = p.matcher(s);
        if (!m.find()) {
            Log.w(MainActivity.TAG, "unexpected page: " + s.substring(0, Math.min(200, s.length())));
            throw new IOException("this doesn't look like a Calibre-Web server");
        }
        return m.group(1);
    }

    static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new AssertionError(e);
        }
    }

    private static String unescapeHtml(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&#34;", "\"").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&amp;", "&");
    }
}
