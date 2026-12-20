package app.inairos.toolkit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** Geometry belongs to one preview. Its artwork can change on every draw. */
final class PreviewCircle {
    private static final float INSET = 2f;
    private final Path clip = new Path();
    private final RectF bounds = new RectF();
    private float radius;

    void resize(int width, int height, float radius) {
        this.radius = radius;
        clip.rewind();
        clip.addCircle(width / 2f, height / 2f, radius, Path.Direction.CW);
        bounds.set(INSET, INSET, width - INSET, height - INSET);
    }

    void draw(Canvas canvas, Bitmap image, Paint paint, float strokeWidth) {
        int save = canvas.save();
        canvas.clipPath(clip);
        if (image != null) canvas.drawBitmap(image, null, bounds, paint);
        canvas.restoreToCount(save);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(strokeWidth);
        paint.setColor(PodUi.BORDER);
        canvas.drawCircle(bounds.centerX(), bounds.centerY(), radius, paint);
        paint.setStyle(Paint.Style.FILL);
    }
}
