#!/usr/bin/env python3
"""Generate a disposable EPUB for highlighting tests. Usage: make_test_epub.py out.epub

Each paragraph is numbered and every sentence is tagged (P3.S2 ...) so screenshots
show exactly which span a highlight covered.
"""
import sys
import zipfile

WORDS = ("river lantern quiet harbor meadow copper window orchard silver morning "
         "anchor thistle canvas ember hollow pebble willow signal garden marble").split()


def sentence(p, s):
    body = " ".join(WORDS[(p * 7 + s * 3 + i) % len(WORDS)] for i in range(14))
    return f"P{p}.S{s} {body.capitalize()}."


chapters = []
for c in range(1, 4):
    paras = "\n".join(
        f"<p>{' '.join(sentence(p, s) for s in range(1, 6))}</p>" for p in range(c * 100 + 1, c * 100 + 13)
    )
    chapters.append(f"""<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"><head><title>Chapter {c}</title></head>
<body><h1>Chapter {c}</h1>
{paras}
</body></html>""")

opf_items = "\n".join(f'<item id="c{i}" href="c{i}.xhtml" media-type="application/xhtml+xml"/>' for i in range(1, 4))
opf_spine = "\n".join(f'<itemref idref="c{i}"/>' for i in range(1, 4))
nav_points = "\n".join(
    f'<navPoint id="n{i}" playOrder="{i}"><navLabel><text>Chapter {i}</text></navLabel><content src="c{i}.xhtml"/></navPoint>'
    for i in range(1, 4)
)

with zipfile.ZipFile(sys.argv[1], "w") as z:
    z.writestr(zipfile.ZipInfo("mimetype"), "application/epub+zip", compress_type=zipfile.ZIP_STORED)
    z.writestr("META-INF/container.xml", """<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
<rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>""", compress_type=zipfile.ZIP_DEFLATED)
    z.writestr("OEBPS/content.opf", f"""<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="2.0" unique-identifier="id">
<metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
<dc:title>Highlight Test Book</dc:title><dc:creator>Wread Lab</dc:creator>
<dc:language>en</dc:language><dc:identifier id="id">wread-lab-highlight-test</dc:identifier>
</metadata>
<manifest><item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
{opf_items}</manifest>
<spine toc="ncx">{opf_spine}</spine>
</package>""", compress_type=zipfile.ZIP_DEFLATED)
    z.writestr("OEBPS/toc.ncx", f"""<?xml version="1.0" encoding="utf-8"?>
<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
<head><meta name="dtb:uid" content="wread-lab-highlight-test"/></head>
<docTitle><text>Highlight Test Book</text></docTitle>
<navMap>{nav_points}</navMap></ncx>""", compress_type=zipfile.ZIP_DEFLATED)
    for i, ch in enumerate(chapters, 1):
        z.writestr(f"OEBPS/c{i}.xhtml", ch, compress_type=zipfile.ZIP_DEFLATED)
