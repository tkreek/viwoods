package com.wisky.modulebookshelf.adapter;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Wread Lab: library labels show the book's own title instead of its file name.
 *
 * EPUB: the package document's dc:title. PDF: the document-info /Title (literal or hex
 * string) or the XMP dc:title, when stored uncompressed near the start or end of the file. The main title is kept: a subtitle after ':' and a trailing "(series...)"
 * or "[annotated]" note are dropped, because the label is a single short line under the
 * cover. Otherwise the stock label (the file name without extension) is tidied: underscores
 * become spaces and download-site tags such as "(Z-Library)" are removed.
 *
 * Results are cached per path and file size/modification time, so each file is read once
 * per process. Any failure falls back to the tidied stock label.
 */
public final class ReadLabTitles {
    private static final Map<String, String[]> CACHE = new HashMap<>();
    private static final int MAX_ENTRY = 1 << 20;
    private static final int PDF_WINDOW = 1 << 16;

    private static final Pattern FULL_PATH = Pattern.compile("full-path\\s*=\\s*[\"']([^\"']+)[\"']");
    private static final Pattern DC_TITLE = Pattern.compile(
            "<(?:[A-Za-z0-9]+:)?title\\b[^>]*>(.*?)</(?:[A-Za-z0-9]+:)?title>",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern PDF_TITLE = Pattern.compile("/Title\\s*\\(((?:\\\\.|[^\\\\)])*)\\)");
    private static final Pattern PDF_HEX_TITLE = Pattern.compile("/Title\\s*<([0-9A-Fa-f\\s]+)>");
    private static final Pattern XMP_TITLE = Pattern.compile("<dc:title\\b[^>]*>(.*?)</dc:title>", Pattern.DOTALL);
    private static final Pattern ENTITY = Pattern.compile("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);");
    private static final Pattern SITE_TAGS = Pattern.compile(
            "(?i)[ _]*(\\((z-library|1lib\\.[a-z]+|libgen[^)]*)\\)|z_library_sk,?|_?1lib_sk,?)");
    private static final Pattern COPY_SUFFIX = Pattern.compile("\\(\\d+\\)$");
    private static final Pattern TRAILING_NOTE = Pattern.compile("\\s*(\\([^()]*\\)|\\[[^\\[\\]]*\\])$");

    private ReadLabTitles() {
    }

    /** Called with the stock label (file name, no extension) and the book's local path. */
    public static String title(String stock, String path) {
        String t = null;
        try {
            t = fromFile(path);
        } catch (Throwable ignored) {
            // fall back to the file name
        }
        return t != null ? t : tidy(stock);
    }

    private static String fromFile(String path) throws Exception {
        if (path == null || path.isEmpty()) {
            return null;
        }
        File f = new File(path);
        if (!f.isFile()) {
            return null;
        }
        String key = path + '\n' + f.length() + '\n' + f.lastModified();
        synchronized (CACHE) {
            String[] hit = CACHE.get(path);
            if (hit != null && hit[0].equals(key)) {
                return hit[1];
            }
        }
        String lower = path.toLowerCase(Locale.ROOT);
        String raw = lower.endsWith(".epub") ? epubTitle(f) : lower.endsWith(".pdf") ? pdfTitle(f) : null;
        String t = raw == null ? null : shorten(clean(raw));
        if (t != null && (t.isEmpty() || t.equalsIgnoreCase("untitled") || t.equalsIgnoreCase("unknown")
                || t.matches("(?i).*\\.(pdf|epub|docx?|indd|qxd)$") || t.matches("(?i)^microsoft (word|powerpoint) - .*"))) {
            t = null;
        }
        synchronized (CACHE) {
            CACHE.put(path, new String[]{key, t});
        }
        return t;
    }

    private static String epubTitle(File f) throws Exception {
        try (ZipFile z = new ZipFile(f)) {
            String container = entry(z, "META-INF/container.xml");
            if (container == null) {
                return null;
            }
            Matcher m = FULL_PATH.matcher(container);
            if (!m.find()) {
                return null;
            }
            String opf = entry(z, m.group(1));
            if (opf == null) {
                return null;
            }
            Matcher t = DC_TITLE.matcher(opf);
            return t.find() ? t.group(1) : null;
        }
    }

    private static String entry(ZipFile z, String name) throws Exception {
        ZipEntry e = z.getEntry(name);
        if (e == null) {
            return null;
        }
        try (InputStream in = z.getInputStream(e)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0 && out.size() < MAX_ENTRY) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /** The /Title of an uncompressed info dictionary, looked for at the end, then the start. */
    private static String pdfTitle(File f) throws Exception {
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            long len = r.length();
            long[] starts = {Math.max(0, len - PDF_WINDOW), 0};
            for (long start : starts) {
                byte[] buf = new byte[(int) Math.min(PDF_WINDOW, len - start)];
                r.seek(start);
                r.readFully(buf);
                String text = new String(buf, StandardCharsets.ISO_8859_1);
                String last = null;
                for (Matcher m = PDF_TITLE.matcher(text); m.find(); ) {
                    last = pdfString(m.group(1));
                }
                for (Matcher m = PDF_HEX_TITLE.matcher(text); last == null && m.find(); ) {
                    last = pdfHex(m.group(1));
                }
                Matcher x = XMP_TITLE.matcher(text);
                if (last == null && x.find()) {
                    byte[] utf8 = x.group(1).getBytes(StandardCharsets.ISO_8859_1);
                    last = new String(utf8, StandardCharsets.UTF_8);
                }
                if (last != null && !clean(last).isEmpty()) {
                    return last;
                }
            }
            return null;
        }
    }

    /** A PDF literal string: UTF-16BE with a byte-order mark, or PDFDocEncoding (~Latin-1). */
    private static String pdfString(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                if (n >= '0' && n <= '7') {
                    int v = n - '0';
                    for (int k = 0; k < 2 && i + 1 < s.length() && s.charAt(i + 1) >= '0' && s.charAt(i + 1) <= '7'; k++) {
                        v = v * 8 + (s.charAt(++i) - '0');
                    }
                    b.append((char) (v & 0xff));
                } else {
                    b.append(n == 'n' ? ' ' : n == 'r' ? ' ' : n == 't' ? ' ' : n);
                }
            } else {
                b.append(c);
            }
        }
        String t = b.toString();
        if (t.length() >= 2 && t.charAt(0) == 0xfe && t.charAt(1) == 0xff) {
            byte[] bytes = t.substring(2).getBytes(StandardCharsets.ISO_8859_1);
            return new String(bytes, StandardCharsets.UTF_16BE);
        }
        return t;
    }

    /** A PDF hex string, e.g. <feff0053...>: UTF-16BE with a byte-order mark, else Latin-1. */
    private static String pdfHex(String hex) {
        hex = hex.replaceAll("\\s", "");
        if ((hex.length() & 1) == 1) {
            hex = hex + "0";
        }
        byte[] b = new byte[hex.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        }
        if (b.length >= 2 && (b[0] & 0xff) == 0xfe && (b[1] & 0xff) == 0xff) {
            return new String(b, 2, b.length - 2, StandardCharsets.UTF_16BE);
        }
        return new String(b, StandardCharsets.ISO_8859_1);
    }

    private static String clean(String s) {
        s = s.replace("<![CDATA[", "").replace("]]>", "").replaceAll("<[^>]*>", "");
        Matcher m = ENTITY.matcher(s);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String e = m.group(1);
            String r;
            if (e.startsWith("#x")) {
                r = new String(Character.toChars(Integer.parseInt(e.substring(2), 16)));
            } else if (e.startsWith("#")) {
                r = new String(Character.toChars(Integer.parseInt(e.substring(1))));
            } else {
                r = e.equals("amp") ? "&" : e.equals("lt") ? "<" : e.equals("gt") ? ">"
                        : e.equals("quot") ? "\"" : "'";
            }
            m.appendReplacement(out, Matcher.quoteReplacement(r));
        }
        m.appendTail(out);
        return out.toString().replaceAll("[\\s\\u0000]+", " ").trim();
    }

    /** "The Box: How the Shipping..." -> "The Box"; "Fellowship (Lord of the Rings, 1)" -> "Fellowship". */
    private static String shorten(String t) {
        int colon = t.indexOf(':');
        if (colon >= 2) {
            t = t.substring(0, colon).trim();
        }
        for (Matcher m = TRAILING_NOTE.matcher(t); m.find() && m.start() >= 2; m = TRAILING_NOTE.matcher(t)) {
            t = t.substring(0, m.start()).trim();
        }
        return t;
    }

    /** "The_Parasitic_Mind_How_Infectious_Ide_z_library_sk,_1lib_sk," -> "The Parasitic Mind How Infectious Ide". */
    static String tidy(String stock) {
        if (stock == null) {
            return "";
        }
        String t = stock.replaceAll("(?i)\\.(epub|pdf|mobi|azw3?|txt|docx?|fb2|cbz|djvu)$", "");
        t = SITE_TAGS.matcher(t).replaceAll("");
        t = COPY_SUFFIX.matcher(t.trim()).replaceAll("");
        t = t.replace('_', ' ').replaceAll("\\s+", " ").trim();
        int open = t.lastIndexOf('(');
        if (open >= 2 && t.indexOf(')', open) < 0) {
            t = t.substring(0, open).trim();   // "Factfulness (Hans Rosling, Ola Roslin..." was cut short
        }
        while (t.endsWith(".") || t.endsWith(",")) {
            t = t.substring(0, t.length() - 1).trim();
        }
        return t.isEmpty() ? stock : t;
    }
}
