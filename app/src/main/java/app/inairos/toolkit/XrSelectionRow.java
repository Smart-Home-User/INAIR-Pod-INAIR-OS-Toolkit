package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** Draws the XR-only "Display Mode Selection" checkbox row in logical card coordinates. */
final class XrSelectionRow {
    private static final int TOOLKIT_BLUE = Color.rgb(102, 166, 255);
    private static final int PENDING = Color.rgb(102, 166, 255);
    private static final int SUCCESS = Color.rgb(78, 205, 139);
    private static final int SECONDARY = Color.rgb(176, 185, 197);
    private static final int NAVY = Color.rgb(10, 22, 40);

    private static final float ROW_L = 32f, ROW_T = 627f, ROW_R = 728f, ROW_B = 675f, ROW_RADIUS = 12f;
    private static final float BOX_X = 44f, BOX_Y = 637f, BOX_SIZE = 28f, BOX_RADIUS = 6f;
    private static final float LABEL_X = 88f, LABEL_BASELINE = 658.4f, LABEL_SIZE = 18f;
    private static final int DISABLED_ALPHA = 100;

    private XrSelectionRow() {}

    static void draw(DisplayModePanel panel, Canvas canvas, Paint paint, float left, float top,
            float scale, boolean checked, boolean pending, boolean enabled, boolean focused,
            boolean hovered) {
        // Fresh Paint: the caller's Paint is never modified.
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int dim = enabled ? 255 : DISABLED_ALPHA;

        float boxL = left + BOX_X * scale, boxT = top + BOX_Y * scale;
        float boxR = boxL + BOX_SIZE * scale, boxB = boxT + BOX_SIZE * scale;
        RectF box = new RectF(boxL, boxT, boxR, boxB);
        float radius = BOX_RADIUS * scale;

        if (checked) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(withAlpha(pending ? PENDING : SUCCESS, dim));
            canvas.drawRoundRect(box, radius, radius, p);

            Path check = new Path();
            check.moveTo(boxL + 7f * scale, boxT + 14.5f * scale);
            check.lineTo(boxL + 12f * scale, boxT + 19.5f * scale);
            check.lineTo(boxL + 21f * scale, boxT + 9f * scale);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3.2f * scale);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(withAlpha(NAVY, dim));
            canvas.drawPath(check, p);
        } else {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2f * scale);
            p.setColor(withAlpha(pending ? PENDING : SECONDARY, dim));
            float inset = 1f * scale;
            canvas.drawRoundRect(new RectF(boxL + inset, boxT + inset, boxR - inset, boxB - inset),
                    radius - inset, radius - inset, p);
        }

        panel.drawText(canvas, p, "Display Mode Selection", left + LABEL_X * scale,
                top + LABEL_BASELINE * scale, LABEL_SIZE * scale,
                withAlpha(Color.WHITE, dim), Paint.Align.LEFT, true);

        if (enabled && (focused || hovered)) {
            Paint o = new Paint(Paint.ANTI_ALIAS_FLAG);
            o.setStyle(Paint.Style.STROKE);
            o.setStrokeWidth(2f * scale);
            o.setColor(TOOLKIT_BLUE);
            float half = scale;
            canvas.drawRoundRect(new RectF(left + ROW_L * scale + half, top + ROW_T * scale + half,
                    left + ROW_R * scale - half, top + ROW_B * scale - half),
                    ROW_RADIUS * scale, ROW_RADIUS * scale, o);
        }
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha * Color.alpha(color) / 255, Color.red(color), Color.green(color),
                Color.blue(color));
    }
}
