# books

An e-reader for a [Calibre-Web](https://github.com/janeczku/calibre-web) or
[Calibre-Web Automated](https://github.com/crocodilestick/Calibre-Web-Automated)
library. Highlights are saved to the library, and the reading position is shared
with Calibre-Web's own browser reader.

- **Library:** "on tablet" lists downloaded books, most recently opened first,
  with progress. "library" lists the server's books, newest first, with search.
  Tap a book to open it; it downloads on first open. Long-press a downloaded book
  to remove it from the tablet (its highlights and position stay saved).
- **Reading:** EPUB, paginated. Tap the left or right of the page (or swipe) to
  turn it; tap the middle for the menu (contents, highlights, type size, font,
  spacing, page turn). Page keys and volume keys turn pages too.
- **Page turns** sweep: the old page is cut back from the edge (right to left
  going forward, left to right going back) with a dark line at the cut, showing
  the new page underneath. The text never moves, and each frame changes only a
  narrow strip, which suits e-ink far better than a slide. It takes 280 ms in the
  panel's fast waveform, then the page is repainted cleanly in the normal one.
  "Aa → page turn → instant" switches it off. (`Sweep.java`; it is timed from
  display frames because e-ink tablets set Android's animator duration scale to
  0.) Scrolling the library also uses the fast waveform.
- **Highlighting:** draw over text with the pen, like a highlighter; the
  highlight snaps to whole words. With a finger, long-press, adjust the selection,
  and choose "highlight" or "note". Tap a highlight to add a note or delete it.
  The highlights panel lists them all.

## What is saved where

| | On the tablet | On the server |
| --- | --- | --- |
| Book file | `files/books/{id}.epub` | Calibre library (read only) |
| Position | `files/books/{id}.json` | The user's bookmark (`/ajax/bookmark`), the same one Calibre-Web's browser reader uses |
| Highlights and notes | `files/books/{id}.json` | The book's **Highlights** custom column |

The tablet copy is the source of truth. Changes are queued in
`files/pending.json` and uploaded on every change, when the app resumes, and
every minute after a failure. Offline reading works for downloaded books.

When a book opens, the server's bookmark wins unless the tablet has a newer
position that hasn't been uploaded, so reading in the browser carries over. If
the tablet has no highlights for a book, for example after a reinstall, they
are read back from the column.

### The Highlights column

Calibre-Web has no annotation storage, and Calibre-Web Automated only forwards
Kobo highlights to Hardcover. So highlights go into a custom column on the
book: lookup name `highlights`, type "Long text, like comments", created once.
Calibre-Web can't create columns; use Calibre, or in the CWA container:

```sh
calibredb add_custom_column --library-path /calibre-library highlights "Highlights" comments
```

then restart Calibre-Web. The app finds the column by its name, "Highlights",
and writes it through Calibre-Web's own book-edit endpoint, so the account needs
edit permission. Without the column, highlights stay on the tablet and upload
once it appears.

The column holds readable HTML, shown on the book's page in Calibre-Web and in
Calibre:

```html
<p><abbr title="epubcfi(/6/18!/4/2/2[chapter001],/32/1:89,/58/1:351)">Chapter 1: Humanity's Special Power · 12%</abbr></p>
<blockquote>A human brain can learn to navigate wider-ranging paths</blockquote>
<p><em>the note, if any</em></p>
```

Each highlight's location (an EPUB CFI) rides in the `abbr` title, which the
server's HTML sanitiser keeps, so the app can redraw highlights from the column
alone. Editing the column by hand is fine as long as that structure stays.
The app rewrites the whole column whenever the book's highlights change.

## Ink Home

Ink Home's "books" list shows the books most recently opened here. It reads
`RecentProvider` (`content://local.inkbooks.recent/books`: id, title, authors,
fraction, opened). The provider is guarded by the signature permission
`local.inkbooks.permission.READ_RECENT`, so only apps signed with the same key
can read it. A row opens with an explicit `ACTION_MAIN` intent carrying
`bookId`. It has to be MAIN, because Android 13 blocks explicit intents that
match none of the activity's filters. Install books before Ink Home so the
permission exists when Ink Home is installed.

## Account

The sign-in page asks for the server URL, username and password. The password
is kept in the app's private storage (`shared_prefs/server.xml`) so the app can
sign in again when the session expires. "⋯" in the library signs out.

## Build and install

```sh
make books                                   # build/inkbooks.apk
BOOKS_URL=https://books.example.com make books  # pre-fill the server on sign-in
adb install -r apps/books/build/inkbooks.apk
```

`scripts/fetch-deps.sh` fetches [foliate-js](https://github.com/johnfactotum/foliate-js)
(MIT, the EPUB engine) at a pinned commit into the ignored `deps/`. The UI font
is iA Writer Mono S from the host's installed fonts (`FONTS=` to change). The
build reuses InkDraw's Android tools and signing key (`../inkdraw/scripts/env.sh`).

## Layout

- `android/src/local/inkbooks/`
  - `MainActivity`: the WebView, the page's local `/api/*` routes, and the
    `Android` bridge. Also replaces the system text-selection menu with the
    page's own.
  - `Library`: local files and the upload queue.
  - `Server`: the Calibre-Web client. It uses a session cookie and the page's
    CSRF token, the same endpoints the web UI uses.
  - `Sweep`: the page-turn sweep overlay.
  - `Epd`: e-ink waveform switching, shared with InkDraw.
- `web/`: the page, plain ES modules with no build step. `app.js` has the
  library, the reader, touch and pen handling, and the column format.

Debugging: the WebView is inspectable (`chrome://inspect`, or forward
`localabstract:webview_devtools_remote_<pid>`). Logs use the tag `InkBooks`.
