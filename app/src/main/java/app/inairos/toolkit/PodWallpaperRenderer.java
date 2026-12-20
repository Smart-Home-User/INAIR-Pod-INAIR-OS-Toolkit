package app.inairos.toolkit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;

/**
 * Draws the Wallpaper page's photo into a 416x416 round frame: fill or whole photo, black or blurred surround,
 * zoom and position from {@link PodWallpaperLayout}, then the dim. Used by the helper (the live page) and by the app
 * (settings preview). Bitmap-only drawing: no fonts, no reads, no display changes. Main thread (or one owner).
 */
final class PodWallpaperRenderer {
    // Every widget window has a renderer, even when the Wallpaper page is hidden.
    private Paint paint;
    private Matrix matrix;
    private Path circle;
    private Bitmap photo, blurred;

    private void prepareDrawing() {
        if (circle!=null) return;
        paint=new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        matrix=new Matrix();
        circle=new Path();
        circle.addCircle(PodWallpaperLayout.CENTER, PodWallpaperLayout.CENTER, PodWallpaperLayout.CENTER, Path.Direction.CW);
    }

    boolean hasPhoto() { return photo != null && !photo.isRecycled(); }
    int width() { return hasPhoto() ? photo.getWidth() : 0; }
    int height() { return hasPhoto() ? photo.getHeight() : 0; }

    /** Uses {@code value} (null removes). The caller owns the photo and recycles it after replacing it here. */
    void setPhoto(Bitmap value) {
        if (value == photo) return;
        release();
        photo = value != null && !value.isRecycled() ? value : null;
    }

    /** Drops the photo reference and recycles the blurred copy (made here). */
    void release() {
        if (blurred != null && !blurred.isRecycled()) blurred.recycle();
        photo = null; blurred = null;
    }

    /** Draws the photo frame (black outside the photo, circle-clipped). Nothing but black without a photo. */
    void draw(Canvas canvas, int fit, int surround, int dim, float zoom, float panX, float panY) {
        prepareDrawing();
        int saved = canvas.save();
        canvas.clipPath(circle);
        canvas.drawColor(Color.BLACK);
        if (hasPhoto()) {
            fit = PodWallpaperLayout.sanitizeFit(fit);
            if (fit == PodWallpaperLayout.FIT_WHOLE && PodWallpaperLayout.sanitizeSurround(surround) == PodWallpaperLayout.SURROUND_BLUR) {
                Bitmap soft = blurred();
                if (soft != null) {
                    paint.setColorFilter(null); paint.setAlpha(255);
                    canvas.drawBitmap(soft, null, new RectF(0f, 0f, PodWallpaperLayout.SIZE, PodWallpaperLayout.SIZE), paint);
                    canvas.drawColor(Color.argb(115, 0, 0, 0));
                }
            }
            float[] place = PodWallpaperLayout.placement(fit, photo.getWidth(), photo.getHeight(), zoom, panX, panY);
            matrix.reset();
            matrix.postScale(place[2], place[2]);
            matrix.postTranslate(place[0], place[1]);
            paint.setAlpha(255);
            canvas.drawBitmap(photo, matrix, paint);
            int level = PodWallpaperLayout.sanitizeDim(dim);
            if (level > 0) canvas.drawColor(Color.argb(Math.round(level * 2.55f), 0, 0, 0));
        }
        canvas.restoreToCount(saved);
    }

    /** A soft, colour-only copy covering the circle (tiny downscale, then filtered upscale), made once per photo. */
    private Bitmap blurred() {
        if (!hasPhoto()) return null;
        if (blurred != null && !blurred.isRecycled()) return blurred;
        int w = photo.getWidth(), h = photo.getHeight(), side = Math.min(w, h);
        Rect crop = new Rect((w - side) / 2, (h - side) / 2, (w - side) / 2 + side, (h - side) / 2 + side);
        Bitmap tiny = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888);
        new Canvas(tiny).drawBitmap(photo, crop, new Rect(0, 0, 20, 20), paint);
        blurred = Bitmap.createScaledBitmap(tiny, 416, 416, true);
        if (blurred != tiny) tiny.recycle();
        return blurred;
    }
}
