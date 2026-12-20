package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

/**
 * Artwork for the live camera's secondary tools, in the 416 px round Pod screen (centre 208,208):
 * rotate 90 degrees and zoom level (the bottom row's outer slots, beside switch-camera and record),
 * the expanded zoom slider pill, and the settings pill above the style picker. Pure drawing: no
 * state, no hit testing, no resources. Every method leaves the Paint and Canvas as it found them.
 */
final class CameraToolsArtwork {
    private CameraToolsArtwork() {}

    /** Bottom-row slots, the same 19 px round buttons as Stop camera and the picture button. */
    private static final float ROTATE_X = 55f, ZOOM_X = 361f, ROW_Y = 298f, BUTTON_RADIUS = 19f;
    private static final float ZOOM_MIN = 1f, ZOOM_MAX = 4f;
    /** Zoom pill (40 high) with its minus, plus and thin track. */
    private static final float ZOOM_LEFT = 78f, ZOOM_RIGHT = 338f, ZOOM_TOP = 209f, ZOOM_BOTTOM = 249f,
            ZOOM_MINUS_X = 100f, ZOOM_PLUS_X = 316f, TRACK_LEFT = 128f, TRACK_RIGHT = 288f, TRACK_Y = 229f;
    /** Settings pill (36 high), above the style picker (top 147). */
    private static final float SETTING_LEFT = 94f, SETTING_RIGHT = 322f, SETTING_TOP = 107f, SETTING_BOTTOM = 143f;

    /** The Pod's dark round-button fill and rim (Stop camera, Rotate-Curved.svg), and the dark pills. */
    private static final int BUTTON_FILL = Color.argb(215, 12, 16, 22);
    private static final int BUTTON_RIM = Color.argb(120, 255, 255, 255);
    private static final int PILL_FILL = Color.argb(215, 30, 34, 40);
    private static final int TRACK_OFF = Color.argb(90, 255, 255, 255);

    /** What a method changes on the Paint, so it can put it back. */
    private static final class Saved {
        final int color;
        final Paint.Style style;
        final float width, textSize;
        final Paint.Cap cap;
        final Paint.Join join;
        final Shader shader;
        final ColorFilter filter;
        final Typeface typeface;
        final Paint.Align align;
        final boolean bitmapFilter;

        Saved(Paint p) {
            color = p.getColor(); style = p.getStyle(); width = p.getStrokeWidth(); textSize = p.getTextSize();
            cap = p.getStrokeCap(); join = p.getStrokeJoin(); shader = p.getShader(); filter = p.getColorFilter();
            typeface = p.getTypeface(); align = p.getTextAlign(); bitmapFilter = p.isFilterBitmap();
        }

        void restore(Paint p) {
            p.setColor(color); p.setStyle(style); p.setStrokeWidth(width); p.setTextSize(textSize);
            p.setStrokeCap(cap); p.setStrokeJoin(join); p.setShader(shader); p.setColorFilter(filter);
            p.setTypeface(typeface); p.setTextAlign(align); p.setFilterBitmap(bitmapFilter);
        }
    }

    private static void fill(Canvas c, Paint p, int color) {
        p.setShader(null); p.setColorFilter(null);
        p.setStyle(Paint.Style.FILL); p.setColor(color);
    }

    private static void stroke(Paint p, float width, int color) {
        p.setShader(null); p.setColorFilter(null);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(width); p.setColor(color);
        p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
    }

    /**
     * Rotate 90 degrees: Rotate-Curved.svg at 1:1. A dark, white-rimmed button holding a white
     * counterclockwise curved arrow above an unboxed "90°". The numerals are vector strokes (this
     * method has no text helper to depend on), so it looks the same in the app and in helpers.
     */
    static void rotate(Canvas c, Paint p) {
        if (c == null || p == null) return;
        Saved saved = new Saved(p);
        int count = c.save();
        try {
            fill(c, p, BUTTON_FILL);
            c.drawCircle(ROTATE_X, ROW_Y, BUTTON_RADIUS, p);
            stroke(p, 1.5f, BUTTON_RIM);
            c.drawCircle(ROTATE_X, ROW_Y, BUTTON_RADIUS, p);

            // SVG space (circle centre 19,19). The arrow-over-numerals mass sits ~1.4 px high of centre
            // because the arrow is lighter than the numerals; 1 px down balances it by eye.
            c.translate(ROTATE_X - 19f, ROW_Y - 19f + 1f);
            stroke(p, 2.2f, Color.WHITE);
            Path arrow = new Path();
            arrow.moveTo(29.95f, 15.6f);
            arrow.cubicTo(26.95f, 8.46f, 17.84f, 6.48f, 11.2f, 12.28f);
            arrow.moveTo(11.51f, 7.51f);
            arrow.lineTo(10.63f, 12.97f);
            arrow.lineTo(16.18f, 13.27f);
            c.drawPath(arrow, p);

            c.translate(9.1f, 18.7f);
            c.scale(0.98f, 0.98f);
            stroke(p, 1.93f, Color.WHITE);
            Path nine = new Path();
            nine.moveTo(5.5f, 3.5f);
            nine.cubicTo(5.5f, 5.2f, 4.45f, 6.95f, 1.85f, 9.42f);
            nine.moveTo(5.5f, 3.16f);
            nine.cubicTo(5.5f, 4.95f, 4.5f, 6.04f, 2.82f, 6.04f);
            nine.cubicTo(1.01f, 6.04f, 0f, 4.83f, 0f, 3.05f);
            nine.cubicTo(0f, 1.2f, 1.17f, 0f, 2.78f, 0f);
            nine.cubicTo(4.58f, 0f, 5.5f, 1.49f, 5.5f, 3.16f);
            nine.lineTo(5.5f, 3.5f);
            c.drawPath(nine, p);
            c.drawRoundRect(new RectF(8.98f, 0f, 14.79f, 9.39f), 2.9f, 2.9f, p);
            stroke(p, 1.36f, Color.WHITE);
            c.drawCircle(18.55f, 0.55f, 1.35f, p);
        } finally {
            c.restoreToCount(count);
            saved.restore(p);
        }
    }

    /**
     * Zoom level button, 1× to 4×; with {@code expanded}, also the slider pill above it and the button
     * turns active (blue with a cyan rim, as the selected style segment does). The level is clamped;
     * a non-finite level reads 1×.
     */
    static void zoom(Canvas c, Paint p, SafeBitmapText text, float level, boolean expanded) {
        if (c == null || p == null || text == null) return;
        float value = Float.isFinite(level) ? Math.max(ZOOM_MIN, Math.min(ZOOM_MAX, level)) : ZOOM_MIN;
        Saved saved = new Saved(p);
        int count = c.save();
        try {
            if (expanded) {
                float mid = (ZOOM_TOP + ZOOM_BOTTOM) / 2f, half = (ZOOM_BOTTOM - ZOOM_TOP) / 2f;
                fill(c, p, PILL_FILL);
                c.drawRoundRect(new RectF(ZOOM_LEFT, ZOOM_TOP, ZOOM_RIGHT, ZOOM_BOTTOM), half, half, p);
                // Minus and plus: the picture panel's step buttons, without their rings.
                stroke(p, 2.5f, Color.WHITE);
                c.drawLine(ZOOM_MINUS_X - 7f, mid, ZOOM_MINUS_X + 7f, mid, p);
                c.drawLine(ZOOM_PLUS_X - 7f, mid, ZOOM_PLUS_X + 7f, mid, p);
                c.drawLine(ZOOM_PLUS_X, mid - 7f, ZOOM_PLUS_X, mid + 7f, p);
                float thumb = TRACK_LEFT + (TRACK_RIGHT - TRACK_LEFT) * (value - ZOOM_MIN) / (ZOOM_MAX - ZOOM_MIN);
                fill(c, p, TRACK_OFF);
                c.drawRoundRect(new RectF(TRACK_LEFT, TRACK_Y - 2f, TRACK_RIGHT, TRACK_Y + 2f), 2f, 2f, p);
                p.setColor(PodUi.CYAN);
                c.drawRoundRect(new RectF(TRACK_LEFT, TRACK_Y - 2f, Math.max(TRACK_LEFT + 4f, thumb), TRACK_Y + 2f),
                        2f, 2f, p);
                p.setColor(Color.WHITE);
                c.drawCircle(thumb, TRACK_Y, 7f, p);
            }
            fill(c, p, expanded ? PodUi.PRIMARY_FILL : BUTTON_FILL);
            c.drawCircle(ZOOM_X, ROW_Y, BUTTON_RADIUS, p);
            stroke(p, 1.5f, expanded ? PodUi.CYAN : BUTTON_RIM);
            c.drawCircle(ZOOM_X, ROW_Y, BUTTON_RADIUS, p);
            drawLevel(c, p, text, value);
        } finally {
            c.restoreToCount(count);
            saved.restore(p);
        }
    }

    /** "1", "2.5" ... then a drawn ×, centred as one unit. The × is a shape so no font can turn it into a box. */
    private static void drawLevel(Canvas c, Paint p, SafeBitmapText text, float value) {
        int tenths = Math.round(value * 10f);
        String number = tenths % 10 == 0 ? Integer.toString(tenths / 10) : (tenths / 10) + "." + (tenths % 10);
        float size = 13f;
        RectF ink = text.bounds(number, size, true);
        float cross = size * .24f, gap = 1.5f;
        // Keep "2.5×" inside the button, about 30 px of its 38.
        while (ink.width() + gap + 2f * cross > 30f && size > 10f) {
            ink = text.bounds(number, --size, true);
            cross = size * .24f;
        }
        float total = ink.width() + gap + 2f * cross;
        float left = ZOOM_X - total / 2f, baseline = ROW_Y - ink.centerY();
        text.draw(c, p, number, left - ink.left, baseline, size, PodUi.TEXT, Paint.Align.LEFT, true);
        float cx = left + ink.width() + gap + cross, cy = ROW_Y;
        stroke(p, size * .14f + .3f, PodUi.TEXT);
        c.drawLine(cx - cross, cy - cross, cx + cross, cy + cross, p);
        c.drawLine(cx - cross, cy + cross, cx + cross, cy - cross, p);
    }

    /**
     * One secondary setting, "Save size  1440p" or "Video  1280 × 720": a dark pill with the quiet label
     * and its value. Only when {@code canCycle} is the value cyan, with a faint chevron saying a tap
     * moves to the next choice; otherwise the value is plain text and nothing invites a tap.
     */
    static void resolution(Canvas c, Paint p, SafeBitmapText text, String label, String value, boolean canCycle) {
        if (c == null || p == null || text == null) return;
        Saved saved = new Saved(p);
        int count = c.save();
        try {
            float mid = (SETTING_TOP + SETTING_BOTTOM) / 2f, half = (SETTING_BOTTOM - SETTING_TOP) / 2f;
            fill(c, p, PILL_FILL);
            c.drawRoundRect(new RectF(SETTING_LEFT, SETTING_TOP, SETTING_RIGHT, SETTING_BOTTOM), half, half, p);

            // The chevron's lane is kept only when it is drawn, so a fixed value centres on the whole pill.
            float from = SETTING_LEFT + 16f, to = SETTING_RIGHT - (canCycle ? 34f : 16f), room = to - from;
            String name = label == null ? "" : label, shown = value == null ? "" : value;
            shown = text.ellipsize(shown, room * .62f, 14f, true);
            float gap = name.isEmpty() || shown.isEmpty() ? 0f : 8f;
            name = text.ellipsize(name, room - text.width(shown, 14f, true) - gap, 13f, false);
            float labelWidth = text.width(name, 13f, false), valueWidth = text.width(shown, 14f, true);
            float x = (from + to) / 2f - (labelWidth + gap + valueWidth) / 2f, baseline = mid + 4.8f;
            text.draw(c, p, name, x, baseline, 13f, PodUi.SECONDARY, Paint.Align.LEFT, false);
            text.draw(c, p, shown, x + labelWidth + gap, baseline, 14f, canCycle ? PodUi.CYAN : PodUi.TEXT,
                    Paint.Align.LEFT, true);

            if (canCycle) {
                float cx = SETTING_RIGHT - 19f;
                int cyan = PodUi.CYAN;
                stroke(p, 2f, Color.argb(190, Color.red(cyan), Color.green(cyan), Color.blue(cyan)));
                Path next = new Path();
                next.moveTo(cx - 2.5f, mid - 4.5f);
                next.lineTo(cx + 2.5f, mid);
                next.lineTo(cx - 2.5f, mid + 4.5f);
                c.drawPath(next, p);
            }
        } finally {
            c.restoreToCount(count);
            saved.restore(p);
        }
    }
}
