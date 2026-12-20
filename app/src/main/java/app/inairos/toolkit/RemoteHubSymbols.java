package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;

final class RemoteHubSymbols {
    private static final float STROKE = 1.6f;
    private static final float TILT_DEGREES = 12f;

    private RemoteHubSymbols() {}

    /** Tilted handheld remote with two wireless arcs on top; nominal box 34x38 around x,y. */
    static void remote(Canvas c, Paint p, float x, float y, int color) {
        int count = c.save();
        boolean aa = p.isAntiAlias();
        Paint.Style style = p.getStyle();
        Paint.Cap cap = p.getStrokeCap();
        int oldColor = p.getColor();
        float oldWidth = p.getStrokeWidth();
        try {
            p.setAntiAlias(true);
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);

            c.translate(x, y);
            c.rotate(TILT_DEGREES);

            // Body
            c.drawRoundRect(-8f, -8f, 8f, 19f, 4f, 4f, p);
            // Wireless arcs above the body
            c.drawArc(-5f, -14f, 5f, -4f, 240f, 60f, false, p);
            c.drawArc(-9f, -18f, 9f, 0f, 240f, 60f, false, p);
            // D-pad
            c.drawCircle(0f, 2f, 5f, p);
            // Minimal buttons
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(0f, 2f, 1.3f, p);
            c.drawCircle(-3.2f, 12.5f, 1.5f, p);
            c.drawCircle(3.2f, 12.5f, 1.5f, p);
        } finally {
            p.setAntiAlias(aa);
            p.setColor(oldColor);
            p.setStyle(style);
            p.setStrokeWidth(oldWidth);
            p.setStrokeCap(cap);
            c.restoreToCount(count);
        }
    }

    /** 24x18 cast screen with lower-left signal arcs and a filled Play triangle. */
    static void castPlay(Canvas c, Paint p, float x, float y, int color) {
        int count = c.save();
        boolean aa = p.isAntiAlias();
        Paint.Style style = p.getStyle();
        Paint.Cap cap = p.getStrokeCap();
        int oldColor = p.getColor();
        float oldWidth = p.getStrokeWidth();
        try {
            p.setAntiAlias(true);
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);

            c.translate(x, y);

            // Screen
            c.drawRoundRect(-12f, -9f, 12f, 9f, 2.5f, 2.5f, p);
            // Signal arcs, centred on the lower-left corner of the screen
            c.drawArc(-13f, 1.5f, -5f, 9.5f, 270f, 90f, false, p);
            c.drawArc(-16f, -1.5f, -2f, 12.5f, 270f, 90f, false, p);

            // Signal dot and Play triangle
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(-9f, 5.5f, 1.1f, p);
            c.drawPath(playTriangle(), p);
        } finally {
            p.setAntiAlias(aa);
            p.setColor(oldColor);
            p.setStyle(style);
            p.setStrokeWidth(oldWidth);
            p.setStrokeCap(cap);
            c.restoreToCount(count);
        }
    }

    private static android.graphics.Path playTriangle() {
        android.graphics.Path t = new android.graphics.Path();
        t.moveTo(2f, -4.5f);
        t.lineTo(8.5f, -1f);
        t.lineTo(2f, 2.5f);
        t.close();
        return t;
    }
}
