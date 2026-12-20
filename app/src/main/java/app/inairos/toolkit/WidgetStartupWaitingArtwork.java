package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Shader;

/** Presentation of reported startup stages, never a readiness authority. */
final class WidgetStartupWaitingArtwork {
    private static final float ROW_SIZE = 18f;
    private static final float MARK_RADIUS = 7f;
    private static final float MARK_GAP = 14f;
    private static final float[] ROW_BASELINES = {226f, 266f, 306f};
    private static final int INK_ON_AMBER = Color.rgb(8, 12, 17);

    static void draw(Context context, Canvas canvas, Paint paint) {
        draw(context, canvas, paint, WidgetStartupProgress.WAIT_SERVICE, false);
    }

    static void draw(Context context, Canvas canvas, Paint paint,
            WidgetStartupProgress progress, boolean root) {
        draw(context,canvas,paint,progress,root,0);
    }

    static void draw(Context context, Canvas canvas, Paint paint,
            WidgetStartupProgress progress, boolean root,int dots) {
        if (progress == null) progress = WidgetStartupProgress.WAIT_SERVICE;
        Shader shader = paint.getShader();
        Paint.Style style = paint.getStyle();
        int color = paint.getColor();
        float strokeWidth = paint.getStrokeWidth();
        Paint.Cap cap = paint.getStrokeCap();
        ColorFilter filter = paint.getColorFilter();
        boolean bitmapFilter = paint.isFilterBitmap();
        try {
            paint.setColorFilter(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(PodWidgetBackground.shader());
            canvas.drawCircle(208f, 208f, 208f, paint);
            paint.setShader(null);

            SafeBitmapText text = SafeBitmapText.get(context);
            // The title baseline keeps clear of the caller's Close target (296..344 x 30..78).
            text.draw(canvas, paint, progress.title, 208f, 114f,
                    fit(text, progress.title, 24f, 270f, true),
                    progress.attention ? PodUi.WARNING : PodUi.TEXT, Paint.Align.CENTER, true);
            text.draw(canvas, paint, progress.line1(), 208f, 146f,
                    fit(text, progress.line1(), 18f, 310f, false),
                    PodUi.TEXT, Paint.Align.CENTER, false);
            text.draw(canvas, paint, progress.line2, 208f, 172f,
                    fit(text, progress.line2, 17f, 310f, false),
                    PodUi.SECONDARY, Paint.Align.CENTER, false);

            String[] labels = {progress==WidgetStartupProgress.CHOOSE_ACCESS?"Privileged access":root ? "Root access" : "Shizuku access",
                    "Toolkit controls", "Your widgets"};
            float widest = 0f;
            for (String label : labels) widest = Math.max(widest, text.width(label, ROW_SIZE, false));
            float block = MARK_RADIUS * 2f + MARK_GAP + widest;
            float markX = 208f - block / 2f + MARK_RADIUS;
            float textX = markX + MARK_RADIUS + MARK_GAP;

            for (int i = 0; i < 3; i++) {
                boolean done = i < progress.completed;
                boolean active = i == progress.completed;
                boolean attention = active && progress.attention;
                boolean current = i == progress.animatedRow();
                float baseline = ROW_BASELINES[i];
                float cy = baseline - 6.5f;
                int labelColor;
                if (done) {
                    drawDone(canvas, paint, markX, cy);
                    labelColor = PodUi.TEXT;
                } else if (attention) {
                    drawAttention(canvas, paint, markX, cy);
                    labelColor = PodUi.WARNING;
                } else if (current) {
                    drawCurrent(canvas, paint, markX, cy);
                    labelColor = PodUi.TEXT;
                } else {
                    drawPending(canvas, paint, markX, cy);
                    labelColor = withAlpha(PodUi.SECONDARY, 190);
                }
                text.draw(canvas, paint, labels[i], textX, baseline, ROW_SIZE, labelColor,
                        Paint.Align.LEFT, false);
                if(current&&dots>0){
                    // A fixed gutter after the label: no text or checklist layout shifts.
                    float start=textX+text.width(labels[i],ROW_SIZE,false)+8f;
                    paint.setShader(null);paint.setStyle(Paint.Style.FILL);paint.setColor(PodUi.WARNING);
                    for(int dot=0;dot<Math.min(3,dots);dot++)
                        canvas.drawCircle(start+dot*6f,baseline-1.6f,1.6f,paint);
                }
            }
        } finally {
            paint.setShader(shader);
            paint.setStyle(style);
            paint.setColor(color);
            paint.setStrokeWidth(strokeWidth);
            paint.setStrokeCap(cap);
            paint.setColorFilter(filter);
            paint.setFilterBitmap(bitmapFilter);
        }
    }

    private static void ring(Canvas canvas, Paint paint, float x, float y, int color) {
        paint.setShader(null);
        paint.setColorFilter(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(color);
        canvas.drawCircle(x, y, MARK_RADIUS, paint);
    }

    private static void drawPending(Canvas canvas, Paint paint, float x, float y) {
        ring(canvas, paint, x, y, withAlpha(PodUi.SECONDARY, 110));
    }

    private static void drawCurrent(Canvas canvas, Paint paint, float x, float y) {
        ring(canvas, paint, x, y, PodUi.WARNING);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(x, y, 2.6f, paint);
    }

    private static void drawAttention(Canvas canvas, Paint paint, float x, float y) {
        paint.setShader(null);
        paint.setColorFilter(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(PodUi.WARNING);
        canvas.drawCircle(x, y, MARK_RADIUS + 1f, paint);
        paint.setColor(INK_ON_AMBER);
        canvas.drawRect(x - 1.1f, y - 4.6f, x + 1.1f, y + 1.2f, paint);
        canvas.drawCircle(x, y + 4f, 1.3f, paint);
    }

    private static void drawDone(Canvas canvas, Paint paint, float x, float y) {
        ring(canvas, paint, x, y, PodUi.SUCCESS);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(2.2f);
        canvas.drawLine(x - 3.6f, y + .2f, x - 1f, y + 3f, paint);
        canvas.drawLine(x - 1f, y + 3f, x + 3.8f, y - 2.8f, paint);
    }

    private static int withAlpha(int rgb, int alpha) {
        return (rgb & 0x00FFFFFF) | (alpha << 24);
    }

    private static float fit(SafeBitmapText text, String value, float size, float maxWidth,
            boolean bold) {
        float width = text.width(value, size, bold);
        return width <= maxWidth || width <= 0f ? size : size * maxWidth / width;
    }

    private WidgetStartupWaitingArtwork() {}
}
