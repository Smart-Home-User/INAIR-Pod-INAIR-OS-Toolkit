package app.inairos.toolkit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.Shader;

/**
 * The Wallpaper page's look over the photo: soft scrims behind the status row / close X and the page indicator, the
 * app's overlay drawn in bands, and the chrome following the photo (light photo: light scrim, dark glyphs).
 * Shared by the Pod (helper) and the app's previews (Customize Widget Deck, Wallpaper settings) so they match.
 * The photo must already be drawn into {@code target}; it is sampled before any scrim.
 */
final class WallpaperChromeComposer {
    // Where the photo is sampled: the status row and close X, and the page indicator.
    static final int TOP_INK_LEFT = 126, TOP_INK_TOP = 16, TOP_INK_RIGHT = 344, TOP_INK_BOTTOM = 78;
    static final int FOOT_INK_LEFT = 150, FOOT_INK_TOP = 384, FOOT_INK_RIGHT = 266, FOOT_INK_BOTTOM = 414;

    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private int[] pixels = new int[0];
    private Bitmap scratch;

    /**
     * Draws the overlay ({@code base}, its page in {@code from}) over the photo already in {@code target}:
     * {@code menu} = the long-press menu drawn whole; {@code chrome} = the tap chrome (close X, status row band);
     * {@code status} / {@code footer} = the status row and page indicator as their Always / On touch / Off choice says.
     */
    void compose(Bitmap target, Canvas canvas, Bitmap base, Rect from, Rect to, boolean menu, boolean chrome,
            boolean status, boolean footer) {
        compose(target,canvas,base,from,to,menu,chrome,status,footer,menu||chrome);
    }
    void compose(Bitmap target, Canvas canvas, Bitmap base, Rect from, Rect to, boolean menu, boolean chrome,
            boolean status, boolean footer, boolean close) {
        paint.setShader(null);
        paint.setColorFilter(null);
        paint.setXfermode(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        boolean topLight = !menu && (chrome || status || close)
                && WallpaperChromeInk.light(bandLuminance(target, TOP_INK_LEFT, TOP_INK_TOP, TOP_INK_RIGHT, TOP_INK_BOTTOM));
        boolean footLight = footer
                && WallpaperChromeInk.light(bandLuminance(target, FOOT_INK_LEFT, FOOT_INK_TOP, FOOT_INK_RIGHT, FOOT_INK_BOTTOM));
        int saved = canvas.save();
        Path circle = new Path();
        circle.addCircle(208f, 208f, 208f, Path.Direction.CW);
        canvas.clipPath(circle);
        if (!menu && (chrome || status || close)) {
            // Soft scrims keep the status row, the close/back icons and the indicator readable on any photo.
            paint.setShader(new LinearGradient(0f, 0f, 0f, 112f, WallpaperChromeInk.scrim(topLight),
                    WallpaperChromeInk.scrimEnd(topLight), Shader.TileMode.CLAMP));
            canvas.drawRect(0f, 0f, 416f, 112f, paint);
        }
        if (footer) {
            paint.setShader(new LinearGradient(0f, 330f, 0f, 416f, WallpaperChromeInk.scrimEnd(footLight),
                    WallpaperChromeInk.scrim(footLight), Shader.TileMode.CLAMP));
            canvas.drawRect(0f, 330f, 416f, 416f, paint);
        }
        paint.setShader(null);
        int content=canvas.save();
        if(!close)canvas.clipOutRect(309,43,331,65);
        if (menu) {
            // The open menu is drawn whole (the app leaves the indicator out while it is open).
            canvas.drawBitmap(base, from, to, paint);
        } else {
            part(canvas, base, from, to, 0f, PodWallpaperLayout.CHROME_TOP, 416f, PodWallpaperLayout.CHROME_BOTTOM, false, false);
            if (chrome) part(canvas, base, from, to, 0f, 0f, 416f, PodWallpaperLayout.CHROME_TOP, !status, topLight);
            else if (status) part(canvas, base, from, to, StatusRowMode.MASK_LEFT, StatusRowMode.MASK_TOP,
                    StatusRowMode.MASK_RIGHT, StatusRowMode.MASK_BOTTOM, false, topLight);
            if(close && !chrome)part(canvas,base,from,to,309,43,331,65,false,topLight);
            if (footer) part(canvas, base, from, to, 0f, PodWallpaperLayout.CHROME_BOTTOM, 416f, 416f, false, footLight);
        }
        canvas.restoreToCount(content);
        canvas.restoreToCount(saved);
    }

    void release() {
        if (scratch != null && !scratch.isRecycled()) scratch.recycle();
        scratch = null;
        pixels = new int[0];
    }

    /** Mean luminance of the photo already drawn into {@code target} inside one band. */
    private double bandLuminance(Bitmap target, int left, int top, int right, int bottom) {
        int w = right - left, h = bottom - top;
        if (target == null || target.isRecycled() || w <= 0 || h <= 0) return 0;
        if (pixels.length < w * h) pixels = new int[w * h];
        target.getPixels(pixels, 0, w, left, top, w, h);
        return WallpaperChromeInk.meanLuminance(pixels, w * h);
    }

    /** One band of the overlay; {@code withoutStatus} leaves the status row out (photo shows); {@code darkInk} turns
     *  its grey/white glyphs dark for a light photo (coloured parts keep their colour). */
    private void part(Canvas canvas, Bitmap base, Rect from, Rect to, float left, float top, float right, float bottom,
            boolean withoutStatus, boolean darkInk) {
        if (!darkInk) {
            int saved = canvas.save();
            canvas.clipRect(left, top, right, bottom);
            if (withoutStatus) canvas.clipOutRect(StatusRowMode.MASK_LEFT, StatusRowMode.MASK_TOP, StatusRowMode.MASK_RIGHT, StatusRowMode.MASK_BOTTOM);
            canvas.drawBitmap(base, from, to, paint);
            canvas.restoreToCount(saved);
            return;
        }
        int l = Math.max(0, (int) Math.floor(left)), t = Math.max(0, (int) Math.floor(top));
        int r = Math.min(416, (int) Math.ceil(right)), b = Math.min(416, (int) Math.ceil(bottom));
        int w = r - l, h = b - t;
        if (w <= 0 || h <= 0) return;
        if (scratch == null || scratch.isRecycled()) scratch = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        Canvas sc = new Canvas(scratch);
        sc.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        int saved = sc.save();
        sc.clipRect(left, top, right, bottom);
        if (withoutStatus) sc.clipOutRect(StatusRowMode.MASK_LEFT, StatusRowMode.MASK_TOP, StatusRowMode.MASK_RIGHT, StatusRowMode.MASK_BOTTOM);
        sc.drawBitmap(base, from, to, paint);
        sc.restoreToCount(saved);
        if (pixels.length < w * h) pixels = new int[w * h];
        scratch.getPixels(pixels, 0, w, l, t, w, h);
        for (int i = 0; i < w * h; i++) pixels[i] = WallpaperChromeInk.darken(pixels[i]);
        scratch.setPixels(pixels, 0, w, l, t, w, h);
        Rect band = new Rect(l, t, r, b);
        canvas.drawBitmap(scratch, band, band, paint);
    }
}
