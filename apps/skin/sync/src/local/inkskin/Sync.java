package local.inkskin;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Redraws the screens that follow the system wallpaper. Run as root by module/sync.sh
 * through app_process:
 *
 *   CLASSPATH=inksync.dex app_process /system/bin local.inkskin.Sync SRC OVERLAY OUT_DIR
 *
 * SRC is the wallpaper Viwoods Settings saved (src_paper.png: the image without the
 * signature). It is scaled to cover 1920x2560 on white (a transparent wallpaper becomes
 * white). OUT_DIR receives home.png (for Ink Home), bootanimation.zip (one stored frame,
 * as the stock animation), poweroff_wallpaper.jpg, and power_off_low_battery.jpg (with
 * OVERLAY, the low-battery line, on top). sync.sh moves them into place.
 */
public final class Sync {
    private static final int W = 1920;
    private static final int H = 2560;

    private Sync() {
    }

    public static void main(String[] args) throws Exception {
        Bitmap src = BitmapFactory.decodeFile(args[0]);
        if (src == null) {
            throw new IllegalArgumentException("cannot decode " + args[0]);
        }
        File out = new File(args[2]);
        Bitmap screen = cover(src);
        src.recycle();

        byte[] png = encode(screen, Bitmap.CompressFormat.PNG, 100);
        write(new File(out, "home.png"), png);
        writeBootAnimation(new File(out, "bootanimation.zip"), png);
        write(new File(out, "poweroff_wallpaper.jpg"), encode(screen, Bitmap.CompressFormat.JPEG, 95));

        Bitmap overlay = BitmapFactory.decodeFile(args[1]);
        if (overlay != null) {
            new Canvas(screen).drawBitmap(overlay, null, new Rect(0, 0, W, H), new Paint(Paint.FILTER_BITMAP_FLAG));
        }
        write(new File(out, "power_off_low_battery.jpg"), encode(screen, Bitmap.CompressFormat.JPEG, 95));
        System.out.println("synced " + args[0]);
    }

    /** Scale to cover the screen, centred, on white. */
    private static Bitmap cover(Bitmap src) {
        Bitmap dst = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(dst);
        c.drawColor(Color.WHITE);
        float scale = Math.max((float) W / src.getWidth(), (float) H / src.getHeight());
        int w = Math.round(src.getWidth() * scale);
        int h = Math.round(src.getHeight() * scale);
        int x = (W - w) / 2;
        int y = (H - h) / 2;
        c.drawBitmap(src, null, new Rect(x, y, x + w, y + h), new Paint(Paint.FILTER_BITMAP_FLAG));
        return dst;
    }

    private static byte[] encode(Bitmap b, Bitmap.CompressFormat format, int quality) {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        b.compress(format, quality, bo);
        return bo.toByteArray();
    }

    /** bootanimation.zip entries must be stored, not deflated. */
    private static void writeBootAnimation(File f, byte[] frame) throws Exception {
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            stored(z, "desc.txt", (W + " " + H + " 1\np 0 1 part0\n").getBytes("US-ASCII"));
            stored(z, "part0/01.png", frame);
        }
    }

    private static void stored(ZipOutputStream z, String name, byte[] data) throws Exception {
        ZipEntry e = new ZipEntry(name);
        e.setMethod(ZipEntry.STORED);
        e.setSize(data.length);
        e.setCompressedSize(data.length);
        CRC32 crc = new CRC32();
        crc.update(data);
        e.setCrc(crc.getValue());
        z.putNextEntry(e);
        z.write(data);
        z.closeEntry();
    }

    private static void write(File f, byte[] data) throws Exception {
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(data);
        }
    }
}
