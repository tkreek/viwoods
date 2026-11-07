#!/usr/bin/env python3
"""Derive the skin's fonts.xml from the stock one.

sans-serif (the system default), sans-serif-condensed and monospace become
iA Writer Mono S with its real bold and italic files. Roboto is kept as the
first fallback family so glyphs iA Writer lacks still use the stock face
before falling through to Noto. Everything else is left byte-for-byte.

usage: make_fonts_xml.py STOCK_FONTS_XML OUT_FONTS_XML
"""
import re
import sys

stock_path, out_path = sys.argv[1:]
xml = open(stock_path, encoding='utf-8').read()

IA = ('iAWriterMonoS', [
    (400, 'normal', 'Regular'),
    (700, 'normal', 'Bold'),
    (400, 'italic', 'Italic'),
    (700, 'italic', 'BoldItalic'),
])


def family(name):
    prefix, faces = IA
    fonts = ''.join(
        f'        <font weight="{w}" style="{s}" postScriptName="{prefix}-{v}">{prefix}-{v}.ttf</font>\n'
        for w, s, v in faces)
    return f'<family name="{name}">\n{fonts}    </family>'


for name in ['sans-serif', 'sans-serif-condensed', 'monospace']:
    pattern = re.compile(r'<family name="%s">.*?</family>' % re.escape(name), re.S)
    xml, n = pattern.subn(lambda _: family(name), xml, count=1)
    if n != 1:
        sys.exit(f'stock fonts.xml has no <family name="{name}">')

marker = '<!-- fallback fonts -->'
if xml.count(marker) != 1:
    sys.exit('stock fonts.xml has no single fallback marker')
roboto = (marker + '\n'
          '    <!-- inkskin: stock Roboto first, for glyphs iA Writer Mono S lacks -->\n'
          '    <family>\n'
          '        <font weight="400" style="normal">RobotoStatic-Regular.ttf</font>\n'
          '    </family>')
xml = xml.replace(marker, roboto)

open(out_path, 'w', encoding='utf-8').write(xml)
