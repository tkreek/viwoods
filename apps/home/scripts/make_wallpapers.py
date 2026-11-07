#!/usr/bin/env python3
"""Build Ink Home's wallpapers: assets/wallpapers/NN-name.png, 1920x2560 grayscale.

First the pixel-art list in wallpapers.tsv (each downloaded once into a private
cache and checked against its SHA-256, then cropped to a 3:4 window so the
subject sits above the panel), then the vendor's misty-mountains illustration.

usage: make_wallpapers.py WALLPAPERS_TSV CACHE_DIR SETTINGS_APK VENDOR_RES OUT_DIR
"""
import hashlib
import io
import os
import sys
import urllib.request
import zipfile

from PIL import Image

tsv, cache, apk, vendor, out = sys.argv[1:]
W, H = 1920, 2560


def save(im, name):
    im.convert('L').save(f'{out}/{name}.png', optimize=True)


def fetch(name, url, sha):
    path = os.path.join(cache, os.path.basename(url))
    if os.path.exists(path) and hashlib.sha256(open(path, 'rb').read()).hexdigest() == sha:
        return path
    data = urllib.request.urlopen(url, timeout=60).read()
    if hashlib.sha256(data).hexdigest() != sha:
        sys.exit(f'{name}: checksum mismatch for {url}')
    with open(path, 'wb') as f:
        f.write(data)
    return path


n = 0
for line in open(tsv, encoding='utf-8'):
    if not line.strip() or line.startswith('#'):
        continue
    name, url, sha, cx, top, hf = line.rstrip('\n').split('\t')
    im = Image.open(fetch(name, url, sha)).convert('L')
    w, h = im.size
    ch = int(h * float(hf))
    cw = ch * 3 // 4
    x0 = max(0, min(w - cw, int(w * float(cx) - cw / 2)))
    y0 = min(int(h * float(top)), h - ch)
    n += 1
    save(im.crop((x0, y0, x0 + cw, y0 + ch)).resize((W, H), Image.LANCZOS), f'{n:02d}-{name}')

im = Image.open(io.BytesIO(zipfile.ZipFile(apk).read(vendor))).convert('L')
if im.size != (W, H):
    im = im.resize((W, H), Image.LANCZOS)
save(im, f'{n + 1:02d}-mist')
print(f'{n + 1} wallpapers')
