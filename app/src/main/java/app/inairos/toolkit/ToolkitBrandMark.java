package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** The Toolkit brand mark from the main page header, drawn at any size (designed at 46 units). */
final class ToolkitBrandMark extends View {
    private final Paint markPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path markPath = new Path();

    ToolkitBrandMark(Context context) {
        super(context);
        setContentDescription("INAIR OS Toolkit");
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        draw(canvas, markPaint, markPath, getWidth() / 2f, getHeight() / 2f,
                Math.min(getWidth(), getHeight()));
    }

    /** Distance from the center to the visible tile edge, outer border stroke included. */
    static float visibleHalf(float size) { return size * 22f / 46f; }

    /**
     * Draws the mark centered at (cx, cy) in a square of {@code size} pixels. Shapes only, so the
     * privileged popup can draw it too. The paint's style, color, stroke and cap are restored.
     */
    static void draw(Canvas canvas, Paint paint, Path path, float cx, float cy, float size) {
        float unit = size / 46f;
        Paint.Style style = paint.getStyle();
        int color = paint.getColor();
        float stroke = paint.getStrokeWidth();
        Paint.Cap cap = paint.getStrokeCap();
        boolean antiAlias = paint.isAntiAlias();
        paint.setAntiAlias(true);
        float outer = 21f * unit;
        RectF frame = new RectF(cx - outer, cy - outer, cx + outer, cy + outer);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.BLACK);  // black shows as see-through on the glasses
        canvas.drawRoundRect(frame, 13f * unit, 13f * unit, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f * unit);
        paint.setColor(PodUi.CYAN);
        canvas.drawRoundRect(frame, 13f * unit, 13f * unit, paint);
        float radius = 12f * unit;
        RectF ring = new RectF(cx - radius, cy - radius, cx + radius, cy + radius);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStrokeWidth(3f * unit);
        int[] segmentColors = {PodUi.CYAN, Color.rgb(61, 151, 255),
                Color.rgb(46, 119, 245), PodUi.VIOLET};
        for (int segment = 0; segment < 4; segment++) {
            paint.setColor(segmentColors[segment]);
            canvas.drawArc(ring, -86f + segment * 90f, 72f, false, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.BLACK);
        canvas.drawCircle(cx, cy, radius - 4f * unit, paint);
        float tipX = cx + 8f * unit;
        float tipY = cy + 7f * unit;
        path.reset();
        path.moveTo(cx - 1f * unit, cy - 1f * unit);
        path.lineTo(tipX - 2f * unit, tipY + 2f * unit);
        path.lineTo(tipX + 2f * unit, tipY - 2f * unit);
        path.close();
        paint.setColor(PodUi.VIOLET);
        canvas.drawPath(path, paint);
        paint.setColor(PodUi.CYAN);
        canvas.drawCircle(tipX, tipY, 3.5f * unit, paint);
        paint.setStyle(style);
        paint.setColor(color);
        paint.setStrokeWidth(stroke);
        paint.setStrokeCap(cap);
        paint.setAntiAlias(antiAlias);
    }
}
