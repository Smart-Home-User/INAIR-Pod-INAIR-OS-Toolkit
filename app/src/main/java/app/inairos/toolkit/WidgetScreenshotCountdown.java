package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** Separate visual-only hold countdown: never part of the widget frame being captured. */
final class WidgetScreenshotCountdown {
    private static final int SIZE = 416;
    private static final float CENTER = SIZE / 2f;
    private static final float DISC_RADIUS = 192f;
    private static final float RING_RADIUS = 150f;
    private static final float RING_STROKE = 14f;
    private static final float CONTENT_RADIUS = RING_RADIUS - RING_STROKE / 2f - 6f;
    // Measured >= 3:1 against the opaque PodUi.SURFACE_RAISED disc.
    private static final int TRACK = Color.rgb(112, 114, 122);

    static Bitmap render(Context context, int step) {
        int progress = Math.max(0, Math.min(100, step));
        boolean ready = progress >= 100;
        int accent = ready ? PodUi.SUCCESS : PodUi.ACTIVE;
        Bitmap bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        SafeBitmapText text = SafeBitmapText.get(context);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(PodUi.SURFACE_RAISED);
        canvas.drawCircle(CENTER, CENTER, DISC_RADIUS, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(PodUi.BORDER);
        canvas.drawCircle(CENTER, CENTER, DISC_RADIUS - 1f, paint);

        RectF ring = new RectF(CENTER - RING_RADIUS, CENTER - RING_RADIUS,
                CENTER + RING_RADIUS, CENTER + RING_RADIUS);
        paint.setStrokeWidth(RING_STROKE);
        paint.setColor(TRACK);
        canvas.drawCircle(CENTER, CENTER, RING_RADIUS, paint);
        paint.setColor(accent);
        if (ready) {
            canvas.drawCircle(CENTER, CENTER, RING_RADIUS, paint);
        } else if (progress > 0) {
            paint.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawArc(ring, -90f, 360f * progress / 100f, false, paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);

        fitted(text, canvas, paint, "Screenshot", 112f, 22f, PodUi.SECONDARY, true);
        if (ready) {
            drawCheck(canvas, paint, accent);
            fitted(text, canvas, paint, "Release both buttons", 266f, 23f, PodUi.TEXT, true);
            fitted(text, canvas, paint, "to capture", 297f, 23f, PodUi.TEXT, true);
        } else {
            text.draw(canvas, paint, progress < 50 ? "2" : "1", CENTER, 236f, 84f,
                    accent, Paint.Align.CENTER, true);
            fitted(text, canvas, paint, "Keep holding", 274f, 22f, PodUi.TEXT, true);
            fitted(text, canvas, paint, "both buttons", 304f, 22f, PodUi.TEXT, true);
        }
        return bitmap;
    }

    private static void drawCheck(Canvas canvas, Paint paint, int color) {
        Path check = new Path();
        check.moveTo(CENTER - 30f, 178f);
        check.lineTo(CENTER - 8f, 202f);
        check.lineTo(CENTER + 32f, 152f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(11f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(color);
        canvas.drawPath(check, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStrokeJoin(Paint.Join.MITER);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Centered text, shrunk (never clipped) to the chord available inside the ring. */
    private static void fitted(SafeBitmapText text, Canvas canvas, Paint paint, String value,
            float baseline, float size, int color, boolean bold) {
        float fitted = size;
        while (fitted > 16f && text.width(value, fitted, bold) > chord(baseline, fitted))
            fitted -= 1f;
        text.draw(canvas, paint, value, CENTER, baseline, fitted, color,
                Paint.Align.CENTER, bold);
    }

    private static float chord(float baseline, float size) {
        float dy = Math.max(Math.abs(baseline - size - CENTER),
                Math.abs(baseline + size * .1f - CENTER));
        float half = (float) Math.sqrt(Math.max(0f, CONTENT_RADIUS * CONTENT_RADIUS - dy * dy));
        return Math.max(0f, 2f * half - 8f);
    }

    private WidgetScreenshotCountdown() {}
}
