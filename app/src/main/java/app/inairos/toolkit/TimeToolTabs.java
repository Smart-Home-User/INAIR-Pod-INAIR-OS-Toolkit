package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

/** Shared Time-tab presentation for the app renderer and physical Pod feedback overlay. */
final class TimeToolTabs {
    static void draw(Canvas canvas, Paint paint, SafeBitmapText font, int mode, int pressed) {
        panel(canvas, paint, pressed);
        selector(canvas, paint, font, TimeToolLayout.TIMER, "Timer", mode != 2);
        selector(canvas, paint, font, TimeToolLayout.STOPWATCH, "Stopwatch", mode == 2);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        paint.setColor(Color.rgb(47, 60, 69));
        canvas.drawLine(TimeToolLayout.TAB_DIVIDER_X, TimeToolLayout.TAB_DIVIDER_TOP,
                TimeToolLayout.TAB_DIVIDER_X, TimeToolLayout.TAB_DIVIDER_BOTTOM, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    static void drawPressed(Canvas canvas, Paint paint, SafeBitmapText font, int mode, int tab) {
        if (tab != 1 && tab != 2) return;
        TimeToolLayout.Box box = tab == 1 ? TimeToolLayout.TIMER : TimeToolLayout.STOPWATCH;
        // Replace the already-rendered tab before applying translucent feedback, like Media controls.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        paint.setShader(PodWidgetBackground.shader());
        canvas.drawRect(box.left(), box.top(), box.right(), box.bottom(), paint);
        paint.setShader(null);
        panel(canvas, paint, tab);
        selector(canvas, paint, font, box, tab == 1 ? "Timer" : "Stopwatch",
                tab == 1 ? mode != 2 : mode == 2);
        paint.setStyle(Paint.Style.FILL);
    }

    private static void selector(Canvas canvas, Paint paint, SafeBitmapText font,
            TimeToolLayout.Box box, String label, boolean selected) {
        float size = TimeToolLayout.TAB_LABEL_SIZE;
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        float baseline = box.centerY() - font.bounds("Timer Stopwatch", size, true).centerY();
        font.draw(canvas, paint, label, box.centerX(), baseline, size,
                selected ? PodUi.ACTIVE : PodUi.SECONDARY, Paint.Align.CENTER, true);
        if (selected) {
            float half = font.width(label, size, true) / 2f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.5f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(PodUi.ACTIVE);
            canvas.drawLine(box.centerX() - half, TimeToolLayout.TAB_UNDERLINE_Y,
                    box.centerX() + half, TimeToolLayout.TAB_UNDERLINE_Y, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private static void panel(Canvas canvas, Paint paint, int tab) {
        if (tab != 1 && tab != 2) return;
        TimeToolLayout.Box box = tab == 1 ? TimeToolLayout.TIMER : TimeToolLayout.STOPWATCH;
        RectF bounds = new RectF(box.left(), box.top(), box.right(), box.bottom());
        bounds.inset(6f, 4f);
        bounds.bottom += 2f;
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(PodWidgetControlPalette.PRESSED_FILL);
        canvas.drawRoundRect(bounds, bounds.height() / 2f, bounds.height() / 2f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f);
        paint.setColor(PodWidgetControlPalette.PRESSED_BORDER);
        canvas.drawRoundRect(bounds, bounds.height() / 2f, bounds.height() / 2f, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private TimeToolTabs() {}
}
