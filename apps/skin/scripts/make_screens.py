#!/usr/bin/env python3
"""Draw the default boot and power-off screens and the low-battery overlay.

The system wallpaper is one of Ink Home's wallpapers (see apps/tui/settings),
applied in Viwoods Settings -> Wallpaper and Signature. Whichever one is applied
becomes the lock screen, and the inkskin sync service (module/sync.sh) copies it
to Ink Home and redraws the boot and power-off screens from it.

The screens built here are only the defaults until the first sync:
bootanimation.zip (a single 1920x2560 frame, like the stock animation),
poweroff_wallpaper.jpg and power_off_low_battery.jpg. lowbat-overlay.png is the
low-battery line on a transparent page; the sync tool lays it over the current
wallpaper.

usage: make_screens.py WALLPAPER_PNG FONT_DIR OUT_DIR
"""
import io
import sys
import zipfile

from PIL import Image, ImageDraw, ImageFilter, ImageFont

W, H = 1920, 2560
DP = 2  # 320 dpi
INK, PAPER = 0, 255
TEXT_TOP = 120 * DP
LOW_BATTERY = 'battery empty · plug in to charge'


def text_mask(font_dir, text):
    mask = Image.new('L', (W, H), 0)
    d = ImageDraw.Draw(mask)
    font = ImageFont.truetype(f'{font_dir}/iAWriterMonoS-Italic.ttf', 20 * DP)
    d.text(((W - d.textlength(text, font=font)) / 2, TEXT_TOP), text, font=font, fill=255)
    return mask


def main(wallpaper, font_dir, out_dir):
    im = Image.open(wallpaper).convert('L')
    if im.size != (W, H):
        im = im.resize((W, H), Image.LANCZOS)
    b = io.BytesIO()
    im.save(b, format='PNG', optimize=True)
    with zipfile.ZipFile(f'{out_dir}/bootanimation.zip', 'w', zipfile.ZIP_STORED) as z:
        z.writestr('desc.txt', f'{W} {H} 1\np 0 1 part0\n')
        z.writestr('part0/01.png', b.getvalue())
    im.save(f'{out_dir}/poweroff_wallpaper.jpg', quality=95)
    # The low-battery line: black text with a thin white edge, readable on any image.
    text = text_mask(font_dir, LOW_BATTERY)
    overlay = Image.new('LA', (W, H), (0, 0))
    overlay.paste((PAPER, 255), (0, 0), text.filter(ImageFilter.MaxFilter(9)))
    overlay.paste((INK, 255), (0, 0), text)
    overlay.save(f'{out_dir}/lowbat-overlay.png', optimize=True)
    low = im.convert('LA')
    low.alpha_composite(overlay)
    low.convert('L').save(f'{out_dir}/power_off_low_battery.jpg', quality=95)


if __name__ == '__main__':
    main(*sys.argv[1:])
