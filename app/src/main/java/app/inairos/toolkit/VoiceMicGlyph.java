package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/** The microphone on the voice question: lines only (no font), so the helper and Toolkit draw the same one. */
final class VoiceMicGlyph {
    private VoiceMicGlyph() {}

    /**
     * A microphone about 25 px tall at {@code size} 1, centered on (cx, cy); {@code off}: crossed out (the microphone
     * stopped). Leaves the paint filled.
     */
    static void draw(Canvas canvas, Paint paint, float cx, float cy, float size, int color, boolean off) {
        canvas.save();
        canvas.translate(cx, cy);
        canvas.scale(size, size);
        paint.setShader(null);
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.6f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawRoundRect(new RectF(-6f, -13f, 6f, 4f), 6f, 6f, paint);
        canvas.drawArc(new RectF(-10f, -12f, 10f, 8f), 0f, 180f, false, paint);
        canvas.drawLine(0f, 8f, 0f, 12f, paint);
        canvas.drawLine(-5f, 12f, 5f, 12f, paint);
        if (off) canvas.drawLine(-11f, -13f, 11f, 12f, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
        canvas.restore();
    }

    /** The same microphone as an icon of {@code size} pixels, for a link that has no room for its words. */
    static android.graphics.drawable.Drawable icon(int size, int color) {
        android.graphics.drawable.Drawable icon = new android.graphics.drawable.Drawable() {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override public void draw(Canvas canvas) {
                android.graphics.Rect box = getBounds();
                VoiceMicGlyph.draw(canvas, paint, box.exactCenterX(), box.exactCenterY() + box.height() / 56f,
                        box.height() / 28f, color, false);
            }

            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
        icon.setBounds(0, 0, size, size);
        return icon;
    }
}
