package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * The volume overlay frame (416 x 416, transparent except the ring and the percentage). Drawn by the helper with
 * the bundled bitmap font only; see PodVolumeOverlayPolicy for the layout.
 */
final class PodVolumeOverlayArtwork {
    private PodVolumeOverlayArtwork() { }

    static Bitmap render(Context context, int percent, boolean muted) {
        Bitmap bitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float c = PodVolumeOverlayPolicy.CENTER, r = PodVolumeOverlayPolicy.RING_RADIUS;
        RectF ring = new RectF(c - r, c - r, c + r, c + r);
        boolean known = percent >= 0;
        int fill = muted ? PodUi.SECONDARY : PodUi.ACTIVE;

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(PodVolumeOverlayPolicy.RING_STROKE);
        paint.setColor(PodUi.BORDER);
        canvas.drawArc(ring, PodVolumeOverlayPolicy.START, PodVolumeOverlayPolicy.SWEEP, false, paint);
        if (known && percent > 0) {
            paint.setColor(fill);
            canvas.drawArc(ring, PodVolumeOverlayPolicy.START, PodVolumeOverlayPolicy.SWEEP * percent / 100f, false, paint);
        }
        if (known) {
            // The Pod Media Volume thumb: dark gap, coloured dot, grey outline.
            float x = PodVolumeOverlayPolicy.thumbX(percent), y = PodVolumeOverlayPolicy.thumbY(percent);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(PodUi.BG);
            canvas.drawCircle(x, y, PodVolumeOverlayPolicy.THUMB_OUTER, paint);
            paint.setColor(fill);
            canvas.drawCircle(x, y, PodVolumeOverlayPolicy.THUMB_INNER, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f);
            paint.setColor(PodUi.SECONDARY);
            canvas.drawCircle(x, y, PodVolumeOverlayPolicy.THUMB_OUTER, paint);
        }

        String label = PodVolumeOverlayPolicy.label(percent, muted);
        float size = muted ? PodVolumeOverlayPolicy.MUTED_SIZE : PodVolumeOverlayPolicy.LABEL_SIZE;
        SafeBitmapText text = SafeBitmapText.get(context);
        float half = text.width(label, size, true) / 2f + PodVolumeOverlayPolicy.PLATE_PAD;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xE6050506); // keeps the number readable over anything INAIR draws there
        canvas.drawRoundRect(new RectF(c - half, PodVolumeOverlayPolicy.PLATE_TOP, c + half,
                PodVolumeOverlayPolicy.PLATE_BOTTOM), PodVolumeOverlayPolicy.PLATE_RADIUS,
                PodVolumeOverlayPolicy.PLATE_RADIUS, paint);
        text.draw(canvas, paint, label, c, PodVolumeOverlayPolicy.LABEL_BASELINE, size,
                muted ? PodUi.SECONDARY : PodUi.TEXT, Paint.Align.CENTER, true);
        return bitmap;
    }
}
