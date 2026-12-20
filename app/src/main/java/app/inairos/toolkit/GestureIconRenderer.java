package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** Shared vector gesture symbols adapted from the nebulaOS Toolkit selector. */
final class GestureIconRenderer {
    enum Type { DPAD, SCROLL, SWIPE, MEDIA, VOLUME, POINTER, AIR_MOUSE, READER, DRAW, WINDOW_DISTANCE, VOICE }

    private GestureIconRenderer() {}

    static void draw(Canvas canvas, Paint paint, Path path, Type type,
            float cx, float cy, int color, float unit) {
        Paint.Style previousStyle = paint.getStyle();
        float previousStrokeWidth = paint.getStrokeWidth();
        Paint.Cap previousStrokeCap = paint.getStrokeCap();
        Paint.Join previousStrokeJoin = paint.getStrokeJoin();
        int previousColor = paint.getColor();
        paint.setColor(color);
        paint.setStrokeWidth(1.8f * unit);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        path.reset();
        switch (type) {
            case AIR_MOUSE:
                // Pod capsule, touchscreen, Home and side key; no cable or port.
                canvas.save();
                canvas.translate(cx, cy); canvas.scale(unit, unit);
                canvas.rotate(18);
                paint.setColor(0xFFD6DAE1); paint.setStrokeWidth(1.15f);
                path.moveTo(-5.5f, -9);
                path.cubicTo(-5.5f, -17, 5.5f, -17, 5.5f, -9);
                path.lineTo(5.5f, 9);
                path.cubicTo(5.5f, 17, -5.5f, 17, -5.5f, 9);
                path.close(); canvas.drawPath(path, paint);
                paint.setColor(0xFF929BA8);
                path.reset(); path.moveTo(1, -14.6f);
                path.cubicTo(6, -14.6f, 7.5f, -11, 7.5f, -7);
                path.lineTo(7.5f, 9);
                path.cubicTo(7.5f, 14, 3, 16, 0, 14.8f);
                canvas.drawPath(path, paint);
                paint.setColor(0xFFD6DAE1);
                canvas.drawOval(-4, -12, 4, -3, paint);
                canvas.drawOval(-1.35f, -.7f, 1.35f, 2.4f, paint);
                canvas.drawLine(6.5f, -2.5f, 6.5f, 1.2f, paint);
                canvas.restore();
                paint.setColor(0xFF48C9E7); paint.setStrokeWidth(1.6f * unit);
                canvas.drawArc(cx - 15*unit, cy - 7*unit, cx - 7*unit, cy + 7*unit, 130, 100, false, paint);
                canvas.drawArc(cx + 7*unit, cy - 7*unit, cx + 15*unit, cy + 7*unit, -50, 100, false, paint);
                break;
            case VOLUME:
                path.moveTo(cx - 8f * unit, cy - 3f * unit);
                path.lineTo(cx - 4f * unit, cy - 3f * unit);
                path.lineTo(cx + 1f * unit, cy - 8f * unit);
                path.lineTo(cx + 1f * unit, cy + 8f * unit);
                path.lineTo(cx - 4f * unit, cy + 3f * unit);
                path.lineTo(cx - 8f * unit, cy + 3f * unit);
                path.close();
                canvas.drawPath(path, paint);
                canvas.drawArc(cx - 3f * unit, cy - 6f * unit,
                        cx + 9f * unit, cy + 6f * unit, -48f, 96f, false, paint);
                break;
            case WINDOW_DISTANCE:
                // The smaller, distant window is partly obscured by the near one.
                canvas.save();
                canvas.translate(cx, cy);
                canvas.scale(unit, unit);
                paint.setStrokeWidth(1.8f);
                path.moveTo(-3f, -6f);
                path.lineTo(-3f, -9f);
                path.lineTo(10f, -9f);
                path.lineTo(10f, 1f);
                path.lineTo(7f, 1f);
                canvas.drawPath(path, paint);
                canvas.drawRoundRect(-10f, -3f, 4f, 8f, 1.5f, 1.5f, paint);
                canvas.restore();
                break;
            case READER:
                // An open book: two pages meeting at the spine.
                for (int side = -1; side <= 1; side += 2) {
                    path.moveTo(cx, cy - 6f * unit);
                    path.quadTo(cx + side * 4.5f * unit, cy - 8.5f * unit, cx + side * 9f * unit, cy - 7f * unit);
                    path.lineTo(cx + side * 9f * unit, cy + 6.5f * unit);
                    path.quadTo(cx + side * 4.5f * unit, cy + 5f * unit, cx, cy + 8f * unit);
                }
                path.moveTo(cx, cy - 6f * unit);
                path.lineTo(cx, cy + 8f * unit);
                canvas.drawPath(path, paint);
                break;
            case VOICE:
                canvas.save();
                canvas.translate(cx, cy);
                canvas.scale(unit, unit);
                paint.setStrokeWidth(1.8f);
                canvas.drawRoundRect(-4.2f, -10f, 4.2f, 3f, 4.2f, 4.2f, paint);
                path.moveTo(-8f, -1.4f);
                path.cubicTo(-8f, 9.2f, 8f, 9.2f, 8f, -1.4f);
                path.moveTo(0f, 6.6f);
                path.lineTo(0f, 10.6f);
                path.moveTo(-4f, 10.6f);
                path.lineTo(4f, 10.6f);
                canvas.drawPath(path, paint);
                canvas.restore();
                break;
            case DRAW:
                // A drawn stroke (a loose S) with its starting dot.
                path.moveTo(cx - 7f * unit, cy - 6f * unit);
                path.cubicTo(cx + 2f * unit, cy - 12f * unit, cx + 9f * unit, cy - 4f * unit, cx + 1f * unit, cy);
                path.cubicTo(cx - 7f * unit, cy + 4f * unit, cx - 2f * unit, cy + 12f * unit, cx + 8f * unit, cy + 7f * unit);
                canvas.drawPath(path, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(cx - 7f * unit, cy - 6f * unit, 2.2f * unit, paint);
                break;
            case MEDIA:
                paint.setStyle(Paint.Style.FILL);
                path.moveTo(cx - 6f * unit, cy - 8f * unit);
                path.lineTo(cx + 8f * unit, cy);
                path.lineTo(cx - 6f * unit, cy + 8f * unit);
                path.close();
                canvas.drawPath(path, paint);
                break;
            case DPAD:
                canvas.save();
                canvas.translate(cx - 12f * unit, cy - 12f * unit);
                canvas.scale(unit, unit);
                paint.setStyle(Paint.Style.FILL);
                path.moveTo(15f, 7.5f);
                path.lineTo(15f, 2f);
                path.lineTo(9f, 2f);
                path.lineTo(9f, 7.5f);
                path.lineTo(12f, 10.5f);
                path.close();
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(7.5f, 9f);
                path.lineTo(2f, 9f);
                path.lineTo(2f, 15f);
                path.lineTo(7.5f, 15f);
                path.lineTo(10.5f, 12f);
                path.close();
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(9f, 16.5f);
                path.lineTo(9f, 22f);
                path.lineTo(15f, 22f);
                path.lineTo(15f, 16.5f);
                path.lineTo(12f, 13.5f);
                path.close();
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(16.5f, 9f);
                path.lineTo(13.5f, 12f);
                path.lineTo(16.5f, 15f);
                path.lineTo(22f, 15f);
                path.lineTo(22f, 9f);
                path.close();
                canvas.drawPath(path, paint);
                canvas.restore();
                break;
            case SWIPE:
                canvas.save();
                canvas.translate(cx - 12f * unit, cy - 12f * unit);
                canvas.scale(unit, unit);
                paint.setStyle(Paint.Style.FILL);
                path.moveTo(18.89f, 14.75f);
                path.lineTo(14.8f, 12.71f);
                path.cubicTo(14.52f, 12.57f, 14.22f, 12.5f, 13.91f, 12.5f);
                path.lineTo(13f, 12.5f);
                path.lineTo(13f, 6.5f);
                path.cubicTo(13f, 5.67f, 12.33f, 5f, 11.5f, 5f);
                path.cubicTo(10.67f, 5f, 10f, 5.67f, 10f, 6.5f);
                path.lineTo(10f, 17.24f);
                path.lineTo(6.75f, 16.5f);
                path.cubicTo(6.42f, 16.43f, 6.07f, 16.53f, 5.83f, 16.78f);
                path.lineTo(5f, 17.62f);
                path.lineTo(9.54f, 22.41f);
                path.cubicTo(9.92f, 22.79f, 10.68f, 23f, 11.21f, 23f);
                path.lineTo(17.37f, 23f);
                path.cubicTo(18.37f, 23f, 19.21f, 22.27f, 19.35f, 21.28f);
                path.lineTo(19.98f, 16.82f);
                path.cubicTo(20.1f, 15.97f, 19.66f, 15.14f, 18.89f, 14.75f);
                path.close();
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(20.13f, 3.87f);
                path.cubicTo(18.69f, 2.17f, 15.6f, 1f, 12f, 1f);
                path.cubicTo(8.4f, 1f, 5.31f, 2.17f, 3.87f, 3.87f);
                path.lineTo(2f, 2f);
                path.lineTo(2f, 7f);
                path.lineTo(7f, 7f);
                path.lineTo(4.93f, 4.93f);
                path.cubicTo(5.93f, 3.64f, 8.63f, 2.5f, 12f, 2.5f);
                path.cubicTo(15.37f, 2.5f, 18.07f, 3.64f, 19.07f, 4.93f);
                path.lineTo(17f, 7f);
                path.lineTo(22f, 7f);
                path.lineTo(22f, 2f);
                path.lineTo(20.13f, 3.87f);
                path.close();
                canvas.drawPath(path, paint);
                canvas.restore();
                break;
            case SCROLL:
                canvas.save();
                canvas.translate(cx - 12f * unit, cy - 12f * unit);
                canvas.scale(unit, unit);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.7f);
                path.moveTo(7.5f, 2f);
                path.cubicTo(4.2f, 2f, 1.8f, 4.7f, 1.8f, 8f);
                path.lineTo(1.8f, 15.5f);
                path.cubicTo(1.8f, 19.3f, 4.2f, 22f, 7.5f, 22f);
                path.cubicTo(10.8f, 22f, 13.2f, 19.3f, 13.2f, 15.5f);
                path.lineTo(13.2f, 8f);
                path.cubicTo(13.2f, 4.7f, 10.8f, 2f, 7.5f, 2f);
                path.close();
                path.moveTo(7.5f, 2f);
                path.lineTo(7.5f, 6f);
                path.moveTo(1.8f, 9.2f);
                path.cubicTo(3.4f, 8.6f, 4.9f, 7.8f, 6.2f, 7.8f);
                path.moveTo(13.2f, 9.2f);
                path.cubicTo(11.6f, 8.6f, 10.1f, 7.8f, 8.8f, 7.8f);
                path.moveTo(7.5f, 6.1f);
                path.cubicTo(6.7f, 6.1f, 6.2f, 6.7f, 6.2f, 7.5f);
                path.lineTo(6.2f, 10.1f);
                path.cubicTo(6.2f, 10.9f, 6.7f, 11.5f, 7.5f, 11.5f);
                path.cubicTo(8.3f, 11.5f, 8.8f, 10.9f, 8.8f, 10.1f);
                path.lineTo(8.8f, 7.5f);
                path.cubicTo(8.8f, 6.7f, 8.3f, 6.1f, 7.5f, 6.1f);
                canvas.drawPath(path, paint);
                path.reset();
                paint.setStrokeWidth(2f);
                path.moveTo(16f, 7f);
                path.lineTo(18.8f, 4.1f);
                path.lineTo(21.6f, 7f);
                path.moveTo(18.8f, 8.8f);
                path.lineTo(18.8f, 10f);
                path.moveTo(16f, 17f);
                path.lineTo(18.8f, 19.9f);
                path.lineTo(21.6f, 17f);
                path.moveTo(18.8f, 14f);
                path.lineTo(18.8f, 15.2f);
                canvas.drawPath(path, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(18.8f, 12f, 1.3f, paint);
                canvas.restore();
                break;
            case POINTER:
                canvas.save();
                canvas.translate(cx - 12f * unit, cy - 12f * unit);
                canvas.scale(unit, unit);
                paint.setStyle(Paint.Style.FILL);
                path.moveTo(13f, 1.07f);
                path.lineTo(13f, 9f);
                path.lineTo(20f, 9f);
                path.cubicTo(20f, 4.92f, 16.95f, 1.56f, 13f, 1.07f);
                path.close();
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(4f, 15f);
                path.cubicTo(4f, 19.42f, 7.58f, 23f, 12f, 23f);
                path.cubicTo(16.42f, 23f, 20f, 19.42f, 20f, 15f);
                path.lineTo(20f, 11f);
                path.lineTo(4f, 11f);
                path.close();
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(11f, 1.07f);
                path.cubicTo(7.05f, 1.56f, 4f, 4.92f, 4f, 9f);
                path.lineTo(11f, 9f);
                path.close();
                canvas.drawPath(path, paint);
                canvas.restore();
                break;
        }
        // This renderer is shared by guide navigation and other Canvas surfaces.
        // Restore every mutable property so a stroked icon (notably Volume) cannot
        // turn the text or bullets drawn after it into outlined/glowing shapes.
        paint.setStyle(previousStyle);
        paint.setStrokeWidth(previousStrokeWidth);
        paint.setStrokeCap(previousStrokeCap);
        paint.setStrokeJoin(previousStrokeJoin);
        paint.setColor(previousColor);
    }
}
