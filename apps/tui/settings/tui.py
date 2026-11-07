#!/usr/bin/env python3
"""Pixel-art system wallpapers for Viwoods Settings (com.wisky.setting.se01).
usage: tui.py DECODED_DIR

Settings -> General -> Wallpaper and Signature -> System Wallpaper lists seven
images, hard-coded in the app as drawables (WallPaperType.getSE03WallPaperList:
ic_wisky_se03_paper_01, _02, _03, _c, _d, _e, _f, then "Transparent
wallpaper"). The first six are replaced with Ink Home's wallpapers in
wallpapers.tsv order; the vendor's clock
bridge (_f) and the transparent option stay. Applying one there sets the lock
screen, and the inkskin module syncs it to Ink Home and the boot and power-off
screens.

Only image files change; the strings and layouts are stock.
"""
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

decoded = pathlib.Path(sys.argv[1])
root = pathlib.Path(__file__).resolve().parents[3]
SLOTS = ['01', '02', '03', 'c', 'd', 'e']
home = root / 'apps/home'
settings_apk = os.environ.get('SETTINGS_APK', str(root / 'local/launcher/original/com.wisky.setting.se01.apk'))

with tempfile.TemporaryDirectory() as t:
    plain = pathlib.Path(t)
    cache = root / 'local/home/wallpapers'
    cache.mkdir(parents=True, exist_ok=True)
    subprocess.run([sys.executable, str(home / 'scripts/make_wallpapers.py'), str(home / 'wallpapers.tsv'),
                    str(cache), settings_apk, 'res/Ws.png', str(plain)], check=True, stdout=subprocess.DEVNULL)
    images = sorted(plain.iterdir())
    if len(images) < len(SLOTS):
        sys.exit(f'settings: {len(images)} wallpapers for {len(SLOTS)} slots')
    for slot, image in zip(SLOTS, images):
        target = decoded / f'res/drawable-nodpi/ic_wisky_se03_paper_{slot}.png'
        if not target.is_file():
            sys.exit(f'settings: missing {target}')
        shutil.copyfile(image, target)
        print(f'settings: paper_{slot} <- {image.name}')
