#!/usr/bin/env python3
"""Regenerate patches/0001-highlighting.patch from the decoded stock tree.

Usage: gen_patch_0001.py  (reads ~/Work/viwoods-reader/analysis/apktool)
"""
import os
import pathlib
import shutil
import subprocess
import tempfile

RE = pathlib.Path(os.environ.get("VIWOODS_RE", pathlib.Path.home() / "Work/viwoods-reader")) / "analysis/apktool"
OUT = pathlib.Path(__file__).resolve().parent.parent / "patches/0001-highlighting.patch"

FILES = [
    "smali_classes2/com/foobnix/widget/image/PageImageView.smali",
    "smali_classes2/com/foobnix/widget/image/BasePageImageView$ImageSimpleGestureListener.smali",
    "smali_classes2/com/foobnix/widget/image/BasePageImageView.smali",
    "smali_classes3/com/wisky/moduleepub/fragment/BaseReaderFragment.smali",
    "smali_classes3/com/wisky/moduleread/activity/ReaderMainActivityEx.smali",
    "smali_classes2/com/foobnix/widget/text/TextSelectionHelper.smali",
]


def replace_once(text, old, new, where):
    assert text.count(old) == 1, (where, old[:70], text.count(old))
    return text.replace(old, new)


def in_method(path, signature, old, new):
    s = path.read_text()
    i = s.index(signature)
    j = s.index(".end method", i)
    path.write_text(s[:i] + replace_once(s[i:j], old, new, signature) + s[j:])


def edit(path, old, new):
    path.write_text(replace_once(path.read_text(), old, new, path.name))


def apply(b):
    # C: continuous per-line highlight bands
    in_method(b / FILES[0], ".method protected onDraw(", "    :goto_0\n", """    :goto_0
    # ReadLab: draw continuous per-line bands instead of one box per word
    invoke-static {p0, p1, v2}, Lcom/foobnix/widget/image/ReadLabHighlight;->drawWords(Lcom/foobnix/widget/image/PageImageView;Landroid/graphics/Canvas;Ljava/util/List;)V

    goto :cond_7

""")

    # B: pen tap on an existing highlight opens its menu
    edit(b / FILES[1], "    if-ne v10, v12, :cond_2f\n\n", """    if-ne v10, v12, :cond_2f

    # ReadLab: a pen tap on an existing highlight opens its menu
    invoke-static {v0, v1}, Lcom/foobnix/widget/image/ReadLabHighlight;->onPenUp(Lcom/foobnix/widget/image/BasePageImageView$ImageSimpleGestureListener;Landroid/view/MotionEvent;)Z

    move-result v5

    if-eqz v5, :readlab_not_tap

    return v12

    :readlab_not_tap
""")
    for f in ["isIgnoreClick:Z", "isLongPress:Z", "xInit:F", "yInit:F"]:
        edit(b / FILES[2], f".field private {f}", f".field public {f}")
    edit(b / FILES[2], ".field private final textSelectionHelper:", ".field public final textSelectionHelper:")

    # A: auto-save new pen highlights
    edit(b / FILES[3], ".field private currentSelectedWords:", ".field public currentSelectedWords:")
    in_method(b / FILES[3], ".method public onAnchorStateChange(Z)V",
              "    :cond_0\n    const-wide/16 v0, 0x96\n", """    :cond_0
    # ReadLab: save a new pen highlight right away instead of waiting for the Save button
    invoke-static {p0}, Lcom/wisky/moduleepub/fragment/ReadLabAutoSave;->maybeAutoSave(Lcom/wisky/moduleepub/fragment/BaseReaderFragment;)Z

    move-result v0

    if-eqz v0, :readlab_show_popup

    return-void

    :readlab_show_popup
    const-wide/16 v0, 0x96
""")

    # D: open books with the highlight tool selected
    in_method(b / FILES[4], ".method protected final prepareForLoadBook()Z",
              "    invoke-virtual {v1}, Lcom/wisky/moduleread/activity/UIWrapper;->getRbSelectByPen()Landroid/widget/RadioButton;\n\n    move-result-object v1\n",
              """    invoke-virtual {v1}, Lcom/wisky/moduleread/activity/UIWrapper;->getRbSelectByPen()Landroid/widget/RadioButton;

    move-result-object v1

    # ReadLab: default to the highlight tool instead of writing
    invoke-static {v1}, Lcom/wisky/moduleread/activity/ReadLabDefaults;->selectHighlightTool(Landroid/widget/RadioButton;)V
""")

    # E: snap both ends of a stroke to words and select between them in reading order
    edit(b / FILES[5], ".field private page:I", ".field public page:I")
    in_method(b / FILES[5], ".method public selectText(FFFFLandroid/graphics/Matrix;I)",
              "    .locals 15\n", """    .locals 15

    # ReadLab: word-snapping selection instead of the stock rectangle test
    invoke-static/range {p0 .. p5}, Lcom/foobnix/widget/text/ReadLabSelection;->select(Lcom/foobnix/widget/text/TextSelectionHelper;FFFFLandroid/graphics/Matrix;)Lcom/foobnix/widget/text/TextWordsContainer;

    move-result-object v0

    if-eqz v0, :readlab_stock_select

    return-object v0

    :readlab_stock_select
""")

    # F: responsiveness - skip redraws when the selection did not change, redraw immediately
    sig = ".method public selectText(FFFFI)Lcom/foobnix/widget/text/TextWordsContainer;"
    in_method(b / FILES[2], sig,
              "    move-result-object p1\n\n    invoke-static {}, Lcom/foobnix/widget/image/PageImageState;",
              """    move-result-object p1

    # ReadLab: nothing changed since the last pen move -> no state update, no redraw
    invoke-static {}, Lcom/foobnix/widget/text/ReadLabSelection;->consumeUnchanged()Z

    move-result p2

    if-eqz p2, :readlab_selection_changed

    return-object p1

    :readlab_selection_changed
    invoke-static {}, Lcom/foobnix/widget/image/PageImageState;""")
    in_method(b / FILES[2], sig,
              """    new-instance p2, Lcom/foobnix/widget/image/BasePageImageView$$ExternalSyntheticLambda0;

    invoke-direct {p2, p0}, Lcom/foobnix/widget/image/BasePageImageView$$ExternalSyntheticLambda0;-><init>(Lcom/foobnix/widget/image/BasePageImageView;)V

    invoke-virtual {p0, p2}, Lcom/foobnix/widget/image/BasePageImageView;->post(Ljava/lang/Runnable;)Z
""", """    # ReadLab: redraw now instead of post()ing the invalidate to the next loop turn
    invoke-static {p0}, Lcom/foobnix/widget/image/ReadLabHighlight;->invalidateNow(Lcom/foobnix/widget/image/BasePageImageView;)V
""")


with tempfile.TemporaryDirectory() as t:
    t = pathlib.Path(t)
    for side in ("a", "b"):
        for f in FILES:
            (t / side / f).parent.mkdir(parents=True, exist_ok=True)
            shutil.copy(RE / f, t / side / f)
    apply(t / "b")
    diff = subprocess.run(["diff", "-ru", "a", "b"], cwd=t, capture_output=True, text=True).stdout
    OUT.write_text(diff)
    print(f"wrote {OUT} ({diff.count('@@ ') // 2} hunks)")
