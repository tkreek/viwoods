# Reader patches

Patches for the stock Wread reader:

- `0001-highlighting`: word-snapped highlighting, automatic saving on pen-up,
  highlight selection, and dragging optimizations.
- `0002-book-titles`: library and Reading Notes labels show each book's own title (the EPUB's
  `dc:title`, or the PDF's title metadata) instead of its file name, with
  subtitles and trailing "(series…)" notes dropped. Books without a title get a
  tidied file name, with underscores and download-site tags removed. Grid labels
  wrap to two lines. Helper: `helpers/src/.../ReadLabTitles.java`.
- `0003-no-library-rail`: removes the library's left rail (the folder / all-books
  switch) so the books use the full width. The library keeps the view that was
  last chosen.

Each patch is regenerated from the decoded stock tree by `scripts/gen_patch_000N.py`;
edit the script, not the `.patch` file.

Run `make reader` or `make reader-lab` from the monorepo root. Private stock APKs,
decoded sources, tools, keys, and backups live under ignored `local/reader/`.

The [boot module](persistent-reader/README.md) reapplies the patch after reboot.
See [current device state](../../docs/DEVICE_STATE.md) for restoration and
verification results. [HANDOFF.md](HANDOFF.md) preserves the detailed development
history and earlier device states.
