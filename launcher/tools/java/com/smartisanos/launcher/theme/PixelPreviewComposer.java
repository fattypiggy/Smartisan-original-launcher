package com.smartisanos.launcher.theme;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;

/**
 * Recomposes a bundled Smartisan theme screenshot as a Pixel 11 Pro screen.
 *
 * <p>The preview JPEGs carry the Smartisan OS status bar (centered clock, mail, dual-SIM
 * signal). The composed bitmap keeps the theme's own status bar texture, removes the Smartisan
 * icons, stretches the bar to the Pixel status bar height so the punch-hole camera sits inside
 * it, and draws the Android 16/17 status bar: clock on the left, signal, Wi-Fi and battery on
 * the right. Geometry is measured on a 1280 px wide Pixel screen (status bar 156 px) and scaled
 * with the output width.
 */
final class PixelPreviewComposer {
    /** Pixel 11 Pro display, 1280 x 2856. */
    static final float SCREEN_ASPECT = 2856f / 1280f;
    private static final float REF_WIDTH = 1280f;
    private static final float STATUS_HEIGHT = 156f;
    private static final int DARK_ICON = 0xff1b1b1b;
    private static final Typeface CLOCK_TYPEFACE = Typeface.create("google-sans-text", Typeface.NORMAL);

    private PixelPreviewComposer() {}

    static Bitmap compose(Bitmap source, int outWidth, int outHeight) {
        if (source == null || outWidth <= 0 || outHeight <= 0) return source;
        int width = source.getWidth();
        int height = source.getHeight();
        if (width <= 0 || height <= 0) return source;
        int[] band = findIconBand(source);
        int sourceStatus;
        Bitmap status;
        if (band != null) {
            // The Smartisan bar is symmetric around its icon row.
            sourceStatus = Math.max(band[1] + 2, Math.min(band[1] + 1 + band[0], height * 12 / 100));
            status = eraseRows(source, sourceStatus, Math.max(0, band[0] - 1),
                    Math.min(sourceStatus - 1, band[1] + 1));
        } else {
            sourceStatus = Math.max(1, Math.round(height * 0.0457f));
            status = Bitmap.createBitmap(width, sourceStatus, Bitmap.Config.ARGB_8888);
            status.eraseColor(averageColor(source, sourceStatus));
        }
        float unit = outWidth / REF_WIDTH;
        int statusHeight = Math.min(outHeight, Math.round(STATUS_HEIGHT * unit));
        Bitmap out = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        canvas.drawBitmap(status, new Rect(0, 0, width, sourceStatus),
                new Rect(0, 0, outWidth, statusHeight), paint);
        canvas.drawBitmap(source, new Rect(0, sourceStatus, width, height),
                new Rect(0, statusHeight, outWidth, outHeight), paint);
        int background = averageColor(status, status.getHeight());
        status.recycle();
        drawStatusBar(canvas, unit, luminance(background) < 150 ? Color.WHITE : DARK_ICON);
        return out;
    }

    /** Rows [first, last] of the bar that carry icons or text, or null if none is found. */
    private static int[] findIconBand(Bitmap source) {
        int width = source.getWidth();
        int limit = Math.max(1, source.getHeight() * 8 / 100);
        int[] row = new int[width];
        int first = -1;
        int last = -1;
        int minimum = Math.max(2, width / 100);
        for (int y = 0; y < limit; y++) {
            source.getPixels(row, 0, width, 0, y, width, 1);
            long sum = 0;
            for (int x = 0; x < width; x++) sum += luminance(row[x]);
            int mean = (int) (sum / width);
            int outliers = 0;
            for (int x = 0; x < width; x++) {
                if (Math.abs(luminance(row[x]) - mean) > 48) outliers++;
            }
            if (outliers >= minimum) {
                if (first < 0) first = y;
                last = y;
            } else if (first >= 0 && y - last > 2) {
                break;
            }
        }
        if (first < 1 || last - first < 2) return null;
        return new int[] {first, last};
    }

    /** Copy of rows [0, rows) with rows [from, to] replaced by the clean texture beside them. */
    private static Bitmap eraseRows(Bitmap source, int rows, int from, int to) {
        int width = source.getWidth();
        Bitmap copy = Bitmap.createBitmap(width, rows, Bitmap.Config.ARGB_8888);
        int[] pixels = new int[width * rows];
        source.getPixels(pixels, 0, width, 0, 0, width, rows);
        int span = to - from + 1;
        for (int y = from; y <= to; y++) {
            int donor = y - span >= 0 ? y - span : y + span;
            if (donor >= rows || (donor >= from && donor <= to)) donor = 0;
            System.arraycopy(pixels, donor * width, pixels, y * width, width);
        }
        copy.setPixels(pixels, 0, width, 0, 0, width, rows);
        return copy;
    }

    private static void drawStatusBar(Canvas canvas, float u, int color) {
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(color);
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        text.setColor(color);
        text.setTypeface(CLOCK_TYPEFACE);
        text.setTextSize(41f * u);
        canvas.drawText("7:30", 51f * u, 92f * u, text);

        float[] lefts = {978f, 992f, 1007f, 1021f};
        float[] tops = {81f, 74f, 66f, 60f};
        for (int i = 0; i < lefts.length; i++) {
            canvas.drawRoundRect(new RectF(lefts[i] * u, tops[i] * u, (lefts[i] + 8f) * u, 95f * u),
                    4f * u, 4f * u, fill);
        }

        Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
        arc.setColor(color);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeWidth(8f * u);
        arc.setStrokeCap(Paint.Cap.ROUND);
        float cx = 1070.5f * u;
        float cy = 90.5f * u;
        for (float radius : new float[] {26.5f, 14f}) {
            float r = radius * u;
            canvas.drawArc(new RectF(cx - r, cy - r, cx + r, cy + r), 224f, 92f, false, arc);
        }
        canvas.drawCircle(cx, cy, 4.5f * u, fill);

        canvas.drawRoundRect(new RectF(1116f * u, 58f * u, 1188f * u, 97f * u), 12f * u, 12f * u, fill);
        canvas.drawRoundRect(new RectF(1191f * u, 69f * u, 1195f * u, 86f * u), 2f * u, 2f * u, fill);
    }

    private static int averageColor(Bitmap bitmap, int rows) {
        int width = bitmap.getWidth();
        rows = Math.max(1, Math.min(rows, bitmap.getHeight()));
        int[] pixels = new int[width * rows];
        bitmap.getPixels(pixels, 0, width, 0, 0, width, rows);
        long r = 0;
        long g = 0;
        long b = 0;
        for (int pixel : pixels) {
            r += Color.red(pixel);
            g += Color.green(pixel);
            b += Color.blue(pixel);
        }
        int count = pixels.length;
        return Color.rgb((int) (r / count), (int) (g / count), (int) (b / count));
    }

    private static int luminance(int color) {
        return (Color.red(color) * 299 + Color.green(color) * 587 + Color.blue(color) * 114) / 1000;
    }
}
