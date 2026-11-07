#!/usr/bin/env python3
"""Regenerate patches/0002-book-titles.patch from the decoded stock tree.

Library labels use the book's own title (ReadLabTitles, in the helper dex) instead of
the file name: the grid and folder views through BookshelfCoverBinder.resolveTitle,
the list view, which reads FileInfo.fileName directly, and both Reading Notes views
(NotesFileInfo.getFileName()). Grid labels wrap to two
lines: the 48dp label box holds two 18.2dp lines of 14sp iA Writer Mono S, so the
grid itself does not change. Its top padding drops from 10dp to 6dp, leaving a gap
above the next row's covers.

Usage: gen_patch_0002.py  (reads local/reader/analysis/apktool, or VIWOODS_RE)
"""
import pathlib
import shutil
import subprocess
import tempfile

from paths import READER_DATA

RE = READER_DATA / "analysis/apktool"
OUT = pathlib.Path(__file__).resolve().parent.parent / "patches/0002-book-titles.patch"
ADAPTER = "smali_classes3/com/wisky/modulebookshelf/adapter/"
FILES = [ADAPTER + "BookshelfCoverBinder.smali", ADAPTER + "BookShelfAdapter$2.smali",
         "res/layout/bookshelf_item_bookshelf.xml",
         ADAPTER + "BookShelfNotesAdapter$1.smali", ADAPTER + "BookShelfNotesAdapter$2.smali"]
NOTES = "Lcom/wisky/libbookshelf/bean/NotesFileInfo;->getFilePath()Ljava/lang/String;"
SIG = "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"
HELPER = "Lcom/wisky/modulebookshelf/adapter/ReadLabTitles;->title(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"


def replace_once(text, old, new, where):
    assert text.count(old) == 1, (where, old[:70], text.count(old))
    return text.replace(old, new)


def apply(b):
    # Grid and folder views: keep the stock method under a new name and wrap it.
    p = b / FILES[0]
    s = replace_once(p.read_text(), f".method public final resolveTitle{SIG}",
                     f""".method public final resolveTitle{SIG}
    .locals 1

    # ReadLab: the book's own title; args are (fileName, filePath, remotePath)
    invoke-virtual {{p0, p1, p2, p3}}, Lcom/wisky/modulebookshelf/adapter/BookshelfCoverBinder;->resolveTitle$stock{SIG}

    move-result-object v0

    invoke-static {{v0, p2}}, {HELPER}

    move-result-object v0

    return-object v0
.end method

.method public final resolveTitle$stock{SIG}""", p.name)
    p.write_text(s)

    # List view: titleTV gets fileName.toString() directly.
    p = b / FILES[1]
    p.write_text(replace_once(p.read_text(), """    iget-object v6, v3, Lcom/wisky/libbase/bean/FileInfo;->fileName:Ljava/lang/String;

    invoke-virtual {v6}, Ljava/lang/String;->toString()Ljava/lang/String;

    move-result-object v6

    const/16 v8, 0x28
""", f"""    iget-object v6, v3, Lcom/wisky/libbase/bean/FileInfo;->fileName:Ljava/lang/String;

    invoke-virtual {{v6}}, Ljava/lang/String;->toString()Ljava/lang/String;

    move-result-object v6

    # ReadLab: the book's own title
    iget-object v8, v3, Lcom/wisky/libbase/bean/FileInfo;->filePath:Ljava/lang/String;

    invoke-static {{v6, v8}}, {HELPER}

    move-result-object v6

    const/16 v8, 0x28
""", p.name))

    # Grid: two-line labels in the same box.
    p = b / FILES[2]
    s = p.read_text()
    tag = s[s.rindex("<TextView", 0, s.index('android:id="@id/titleTV"')):]
    tag = tag[:tag.index("/>") + 2]
    new = replace_once(tag, 'android:maxLines="1"', 'android:maxLines="2"', p.name)
    new = replace_once(new, 'android:paddingTop="@dimen/gwm_dp_10"', 'android:paddingTop="@dimen/gwm_dp_6"', p.name)
    p.write_text(replace_once(s, tag, new, p.name))

    # Reading Notes grid: the name is in v3; p3 (NotesFileInfo) may be null.
    p = b / FILES[3]
    p.write_text(replace_once(p.read_text(), """    :goto_2
    invoke-virtual {p1}, Lcom/wisky/modulebookshelf/adapter/BookShelfNotesAdapter$ItemVH;->getBookshelfBinding()""",
                              f"""    :goto_2
    # ReadLab: the book's own title
    if-eqz p3, :readlab_no_info

    invoke-virtual {{p3}}, {NOTES}

    move-result-object v5

    invoke-static {{v3, v5}}, {HELPER}

    move-result-object v3

    :readlab_no_info
    invoke-virtual {{p1}}, Lcom/wisky/modulebookshelf/adapter/BookShelfNotesAdapter$ItemVH;->getBookshelfBinding()""",
                              p.name))

    # Reading Notes list: the name is in v2; p3 is non-null here.
    p = b / FILES[4]
    p.write_text(replace_once(p.read_text(), """    :cond_2
    invoke-virtual {p1}, Lcom/wisky/modulebookshelf/adapter/BookShelfNotesAdapter$ItemListVH;->getBookshelfBinding()""",
                              f"""    :cond_2
    # ReadLab: the book's own title
    invoke-virtual {{p3}}, {NOTES}

    move-result-object v3

    invoke-static {{v2, v3}}, {HELPER}

    move-result-object v2

    invoke-virtual {{p1}}, Lcom/wisky/modulebookshelf/adapter/BookShelfNotesAdapter$ItemListVH;->getBookshelfBinding()""",
                              p.name))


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
