#!/usr/bin/env python3
"""Regenerate patches/0003-no-library-rail.patch from the decoded stock tree.

Removes the library's left rail (the folder / all-books view switch) and the rule
beside it, so the books use the full width. The library stays in whichever view was
last chosen. The rail's visibility is set in one place,
BookShelfActivity.resetNavigateVisibility(Z), which now always hides it; the layout
also starts it hidden, so it never flashes up on launch.

Usage: gen_patch_0003.py  (reads local/reader/analysis/apktool, or VIWOODS_RE)
"""
import pathlib
import shutil
import subprocess
import tempfile

from paths import READER_DATA

RE = READER_DATA / "analysis/apktool"
OUT = pathlib.Path(__file__).resolve().parent.parent / "patches/0003-no-library-rail.patch"
FILES = ["smali_classes3/com/wisky/modulebookshelf/activity/BookShelfActivity.smali",
         "res/layout/book_activity_book.xml"]


def replace_once(text, old, new, where):
    assert text.count(old) == 1, (where, old[:70], text.count(old))
    return text.replace(old, new)


def apply(b):
    p = b / FILES[0]
    p.write_text(replace_once(p.read_text(), """.method private final resetNavigateVisibility(Z)V
    .locals 4
""", """.method private final resetNavigateVisibility(Z)V
    .locals 4

    # ReadLab: the left rail is never shown
    const/4 p1, 0x0
""", p.name))

    p = b / FILES[1]
    s = p.read_text()
    for view_id in ("bookshelf_navigate_left", "bookshelf_left_splitter"):
        s = replace_once(s, f'android:id="@id/{view_id}"',
                         f'android:id="@id/{view_id}" android:visibility="gone"', p.name)
    p.write_text(s)


with tempfile.TemporaryDirectory() as t:
    t = pathlib.Path(t)
    for side in ("a", "b"):
        for f in FILES:
            (t / side / f).parent.mkdir(parents=True, exist_ok=True)
            shutil.copy(RE / f, t / side / f)
    apply(t / "b")
    diff = subprocess.run(["diff", "-ru", "a", "b"], cwd=t, capture_output=True, text=True).stdout
    OUT.write_text(diff)
    print(f"wrote {OUT} ({diff.count('@@ ')} hunks)")
