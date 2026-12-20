package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * Paint only; performs no reads or writes. Parent owns background, heading, chrome and navigation.
 * All rectangles come from {@link PodSettingsLayout}, which also performs hit testing. Fills and edges use
 * the shared translucent control palette; text and glyphs are opaque. All text goes through the supplied
 * {@link SafeBitmapText}, never native fonts.
 */
final class PodSettingsArtwork {
    private PodSettingsArtwork() {}

    static void draw(Canvas canvas, Paint paint, SafeBitmapText font, PodSettingsState state, int pressedAction) {
        if (canvas == null || paint == null || font == null) return;
        if (state == null) state = PodSettingsState.initial();
        // Widget setup and Screenshot & camera styles first, then brightness.
        card(canvas, paint, font, PodSettingsLayout.OPEN_SETUP, PodSettingsLayout.LABEL_SETUP,
                pressedAction == PodSettingsLayout.OPEN_SETUP);
        card(canvas, paint, font, PodSettingsLayout.OPEN_CAPTURE, PodSettingsLayout.LABEL_CAPTURE,
                pressedAction == PodSettingsLayout.OPEN_CAPTURE);
        brightness(canvas, paint, font, state, pressedAction);
        card(canvas, paint, font, PodSettingsLayout.OPEN_DEBUGGING, PodSettingsLayout.LABEL_DEBUGGING,
                pressedAction == PodSettingsLayout.OPEN_DEBUGGING);
        card(canvas, paint, font, PodSettingsLayout.OPEN_ACCESS, PodSettingsLayout.LABEL_ACCESS,
                pressedAction == PodSettingsLayout.OPEN_ACCESS);
        // Android's Low Power Standby: grey while it can't be read or changed (no Shizuku or Root).
        checkRow(canvas, paint, font, PodSettingsLayout.bounds(PodSettingsLayout.LOW_POWER_STANDBY),
                PodSettingsLayout.LABEL_STANDBY, state.lowPowerStandby == 1,
                state.standbyChangeable && pressedAction == PodSettingsLayout.LOW_POWER_STANDBY, state.standbyChangeable,
                LowPowerStandby.defaultLabel());
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
    }

    private static void brightness(Canvas c, Paint p, SafeBitmapText font, PodSettingsState state, int pressedAction) {
        boolean available = state.brightnessAvailable();
        boolean known = state.brightnessPercent >= 0;
        boolean pressed = available && pressedAction == PodSettingsLayout.BRIGHTNESS;

        // Label with the value right beside it.
        String label = PodSettingsLayout.LABEL_BRIGHTNESS;
        float size = PodSettingsLayout.LABEL_SIZE;
        font.draw(c, p, label, PodSettingsLayout.LABEL_X, PodSettingsLayout.LABEL_BASELINE, size,
                available || state.busy ? PodUi.TEXT : PodUi.DISABLED_TEXT, Paint.Align.LEFT, false);
        String value = known ? state.brightnessPercent + "%" : "--";
        font.draw(c, p, value,
                PodSettingsLayout.LABEL_X + font.width(label, size, false) + PodSettingsLayout.VALUE_GAP,
                PodSettingsLayout.LABEL_BASELINE, size,
                available ? PodUi.TEXT : PodUi.DISABLED_TEXT, Paint.Align.LEFT, false);
        resetBrightness(c,p,font,state.brightnessResetAvailable(),
                pressedAction == PodSettingsLayout.RESET_BRIGHTNESS);

        // Track, filled part and thumb.
        float left = PodSettingsLayout.TRACK_LEFT, right = PodSettingsLayout.TRACK_RIGHT;
        float cy = PodSettingsLayout.TRACK_CY, half = PodSettingsLayout.TRACK_HEIGHT * .5f;
        float thumb = PodSettingsLayout.thumbX(state.brightnessPercent);
        fillAndEdge(c, p, new RectF(left, cy - half, right, cy + half), half,
                available ? PodWidgetControlPalette.FILL : PodWidgetControlPalette.DISABLED_FILL,
                available ? PodWidgetControlPalette.BORDER : PodWidgetControlPalette.DISABLED_BORDER, 1f);
        if (available && thumb > left) {
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(PodUi.ACTIVE);
            c.drawRoundRect(new RectF(left + .5f, cy - half + .5f, thumb, cy + half - .5f),
                    half - .5f, half - .5f, p);
        }
        float tr = PodSettingsLayout.THUMB_RADIUS;
        if (pressed) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(PodWidgetControlPalette.tint(0x65E6FF, 0x33));
            c.drawCircle(thumb, cy, PodSettingsLayout.THUMB_HALO_RADIUS, p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x55000000);
        c.drawCircle(thumb, cy + 2f, tr, p);
        p.setColor(available ? PodUi.TEXT : PodWidgetControlPalette.DISABLED_FILL);
        c.drawCircle(thumb, cy, tr, p);
        stroke(p, available ? PodUi.ACTIVE : PodWidgetControlPalette.DISABLED_BORDER, 2f);
        c.drawCircle(thumb, cy, tr - 1f, p);
        p.setStyle(Paint.Style.FILL);

        // Status copy, only when there is something to say.
        String message = state.brightnessMessage();
        if (message != null && !message.isEmpty()) {
            int color = state.brightnessStatus == PodBrightnessPolicy.UNCONFIRMED && !state.busy
                    ? PodUi.WARNING : PodUi.SECONDARY;
            font.draw(c, p, font.ellipsize(message, PodSettingsLayout.STATUS_WIDTH,
                            PodSettingsLayout.STATUS_SIZE, false),
                    PodSettingsLayout.STATUS_X, PodSettingsLayout.STATUS_BASELINE,
                    PodSettingsLayout.STATUS_SIZE, color, Paint.Align.CENTER, false);
        }
    }

    private static void resetBrightness(Canvas c, Paint p, SafeBitmapText font, boolean enabled, boolean pressed) {
        RectF bounds=new RectF(PodSettingsLayout.RESET_LEFT,PodSettingsLayout.RESET_TOP,
                PodSettingsLayout.RESET_RIGHT,PodSettingsLayout.RESET_BOTTOM);
        fillAndEdge(c,p,bounds,PodSettingsLayout.RESET_RADIUS,
                !enabled ? PodWidgetControlPalette.DISABLED_FILL
                        : pressed ? PodWidgetControlPalette.PRESSED_FILL : PodWidgetControlPalette.FILL,
                enabled ? PodWidgetControlPalette.BORDER : PodWidgetControlPalette.DISABLED_BORDER,1f);
        String label="Reset "+PodBrightnessPolicy.RESET_PERCENT+"%";
        float size=PodSettingsLayout.RESET_TEXT_SIZE;
        font.draw(c,p,label,bounds.centerX(),bounds.centerY()-font.bounds(label,size,false).centerY(),
                size,enabled ? PodUi.CYAN : PodUi.DISABLED_TEXT,Paint.Align.CENTER,false);
    }

    /** A checkbox row (Widget setup page keep-awake choices); bounds from {@link PodWidgetSetupLayout}. */
    static void checkRow(Canvas c, Paint p, SafeBitmapText font, float[] b, String label,
            boolean checked, boolean pressed) {
        checkRow(c, p, font, b, label, checked, pressed, true);
    }

    /** A check row; a disabled one has a dim box and grey text (its check, if any, stays grey too). */
    static void checkRow(Canvas c, Paint p, SafeBitmapText font, float[] b, String label,
            boolean checked, boolean pressed, boolean enabled) {
        checkRow(c, p, font, b, label, checked, pressed, enabled, "");
    }

    /** {@code note}: a short muted aside after the label ("Default: On"), left out when it doesn't fit. */
    static void checkRow(Canvas c, Paint p, SafeBitmapText font, float[] b, String label,
            boolean checked, boolean pressed, boolean enabled, String note) {
        if (b == null) return;
        row(c, p, font, b, label, checked, pressed, enabled);
        note(c, p, font, b, label, note);
    }

    private static void row(Canvas c, Paint p, SafeBitmapText font, float[] b, String label,
            boolean checked, boolean pressed, boolean enabled) {
        if (!enabled) {
            float cy = (b[1] + b[3]) * .5f, size = PodWidgetSetupLayout.CHECK_SIZE;
            float left = b[0] + PodWidgetSetupLayout.CHECK_LEFT_OFFSET;
            fillAndEdge(c, p, new RectF(left, cy - size * .5f, left + size, cy + size * .5f),
                    PodWidgetSetupLayout.CHECK_RADIUS, PodWidgetControlPalette.DISABLED_FILL,
                    PodWidgetControlPalette.DISABLED_BORDER, 1.5f);
            if (checked) {
                Path check = new Path();
                check.moveTo(left + 4.5f, cy + .5f);
                check.lineTo(left + 8f, cy + 4f);
                check.lineTo(left + 13.5f, cy - 4f);
                stroke(p, PodUi.DISABLED_TEXT, 2f);
                c.drawPath(check, p);
                p.setStyle(Paint.Style.FILL);
            }
            float textSize = PodWidgetSetupLayout.ROW_TEXT_SIZE;
            String text = font.ellipsize(label, b[2] - b[0] - PodWidgetSetupLayout.ROW_TEXT_OFFSET - 4f, textSize, false);
            font.draw(c, p, text, b[0] + PodWidgetSetupLayout.ROW_TEXT_OFFSET,
                    cy - font.bounds(label, textSize, false).centerY(), textSize, PodUi.DISABLED_TEXT,
                    Paint.Align.LEFT, false);
            return;
        }
        float cy = (b[1] + b[3]) * .5f;
        if (pressed) {
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(PodWidgetControlPalette.tint(0x65E6FF, 0x1E));
            c.drawRoundRect(new RectF(b[0], b[1], b[2], b[3]), PodWidgetSetupLayout.ROW_RADIUS,
                    PodWidgetSetupLayout.ROW_RADIUS, p);
        }
        float size = PodWidgetSetupLayout.CHECK_SIZE;
        float left = b[0] + PodWidgetSetupLayout.CHECK_LEFT_OFFSET;
        RectF box = new RectF(left, cy - size * .5f, left + size, cy + size * .5f);
        fillAndEdge(c, p, box, PodWidgetSetupLayout.CHECK_RADIUS,
                checked ? PodWidgetControlPalette.SELECTED_FILL
                        : pressed ? PodWidgetControlPalette.PRESSED_FILL : PodWidgetControlPalette.FILL,
                checked || pressed ? PodUi.ACTIVE : PodUi.SECONDARY, 1.5f);
        if (checked) {
            Path check = new Path();
            check.moveTo(left + 4.5f, cy + .5f);
            check.lineTo(left + 8f, cy + 4f);
            check.lineTo(left + 13.5f, cy - 4f);
            stroke(p, PodUi.TEXT, 2f);
            c.drawPath(check, p);
            p.setStyle(Paint.Style.FILL);
        }
        float textSize = PodWidgetSetupLayout.ROW_TEXT_SIZE;
        String text = font.ellipsize(label, b[2] - b[0] - PodWidgetSetupLayout.ROW_TEXT_OFFSET - 4f, textSize, false);
        font.draw(c, p, text, b[0] + PodWidgetSetupLayout.ROW_TEXT_OFFSET,
                cy - font.bounds(label, textSize, false).centerY(), textSize,
                pressed ? PodUi.TEXT : PodUi.SECONDARY, Paint.Align.LEFT, false);
    }

    private static void note(Canvas c, Paint p, SafeBitmapText font, float[] b, String label, String note) {
        if (note == null || note.isEmpty()) return;
        float textSize = PodWidgetSetupLayout.ROW_TEXT_SIZE, x = b[0] + PodWidgetSetupLayout.ROW_TEXT_OFFSET
                + font.width(label, textSize, false) + NOTE_GAP;
        if (x + font.width(note, textSize, false) > b[2] - 4f) return;
        font.draw(c, p, note, x, (b[1] + b[3]) * .5f - font.bounds(label, textSize, false).centerY(), textSize,
                PodUi.DISABLED_TEXT, Paint.Align.LEFT, false);
    }

    private static final float NOTE_GAP = 10f;

    private static void card(Canvas c, Paint p, SafeBitmapText font, int action, String label, boolean pressed) {
        float[] b = PodSettingsLayout.bounds(action);
        if (b == null) return;
        RectF r = new RectF(b[0], b[1], b[2], b[3]);
        fillAndEdge(c, p, r, PodSettingsLayout.CARD_RADIUS,
                pressed ? PodWidgetControlPalette.PRESSED_FILL : PodWidgetControlPalette.FILL,
                pressed ? PodWidgetControlPalette.PRESSED_BORDER : PodWidgetControlPalette.BORDER, 1.5f);
        float size = PodSettingsLayout.CARD_TEXT_SIZE, icon = PodSettingsLayout.CARD_ICON_SIZE;
        float gap = PodSettingsLayout.CARD_ICON_GAP;
        if (action == PodSettingsLayout.OPEN_DEBUGGING) {
            String first = "Wireless", second = "debugging";
            float width = Math.max(font.width(first, size, false), font.width(second, size, false));
            float left = r.centerX() - (icon + gap + width) * .5f;
            wirelessIcon(c, p, left + icon * .5f, r.centerY(), pressed ? PodUi.TEXT : PodUi.CYAN);
            float textX = left + icon + gap;
            font.draw(c, p, first, textX, r.centerY() - 3f, size, PodUi.TEXT, Paint.Align.LEFT, false);
            font.draw(c, p, second, textX, r.centerY() + 12f, size, PodUi.TEXT, Paint.Align.LEFT, false);
            return;
        }
        String text = font.ellipsize(label, r.width() - 2f * PodSettingsLayout.CARD_PADDING - icon - gap, size, false);
        float total = icon + gap + font.width(text, size, false);
        float x = r.centerX() - total * .5f, cy = r.centerY();
        int ink = pressed ? PodUi.TEXT : PodUi.CYAN;
        if (action == PodSettingsLayout.OPEN_DEBUGGING) wirelessIcon(c, p, x + icon * .5f, cy, ink);
        else if (action == PodSettingsLayout.OPEN_SETUP) setupIcon(c, p, x + icon * .5f, cy, ink);
        else if (action == PodSettingsLayout.OPEN_CAPTURE) cameraIcon(c, p, x + icon * .5f, cy, ink);
        else rootIcon(c, p, x + icon * .5f, cy, ink);
        font.draw(c, p, text, x + icon + gap, cy - font.bounds(text, size, false).centerY(), size,
                PodUi.TEXT, Paint.Align.LEFT, false);
        p.setStyle(Paint.Style.FILL);
    }

    /** Three signal arcs over a dot, within a 16px box centred on (x,y). */
    private static void wirelessIcon(Canvas c, Paint p, float x, float y, int color) {
        stroke(p, color, 1.8f);
        float base = y + 6f;
        for (float radius : new float[]{4.5f, 8.5f, 12.5f})
            c.drawArc(new RectF(x - radius, base - radius, x + radius, base + radius), 225f, 90f, false, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawCircle(x, base - .5f, 1.4f, p);
    }

    /** Three slider lines with knobs (settings), within a 16px box centred on (x,y). */
    private static void setupIcon(Canvas c, Paint p, float x, float y, int color) {
        stroke(p, color, 1.6f);
        float[] rows = {y - 5f, y, y + 5f}, knobs = {x + 3f, x - 3f, x + 1f};
        for (int i = 0; i < 3; i++) c.drawLine(x - 8f, rows[i], x + 8f, rows[i], p);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 3; i++) {
            p.setColor(color);
            c.drawCircle(knobs[i], rows[i], 2.4f, p);
        }
    }

    /** A camera (body, viewfinder bump and lens), within a 16px box centred on (x,y). */
    private static void cameraIcon(Canvas c, Paint p, float x, float y, int color) {
        stroke(p, color, 1.6f);
        c.drawRoundRect(new RectF(x - 8f, y - 4.5f, x + 8f, y + 6.5f), 2.5f, 2.5f, p);
        Path bump = new Path();
        bump.moveTo(x - 4f, y - 4.5f); bump.lineTo(x - 2.5f, y - 7f); bump.lineTo(x + 2.5f, y - 7f);
        bump.lineTo(x + 4f, y - 4.5f);
        c.drawPath(bump, p);
        c.drawCircle(x, y + 1f, 3.2f, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** Terminal prompt in a rounded frame, within a 16px box centred on (x,y). */
    private static void rootIcon(Canvas c, Paint p, float x, float y, int color) {
        stroke(p, color, 1.6f);
        c.drawRoundRect(new RectF(x - 8f, y - 7f, x + 8f, y + 7f), 3f, 3f, p);
        Path prompt = new Path();
        prompt.moveTo(x - 4.5f, y - 2.5f); prompt.lineTo(x - 1.5f, y); prompt.lineTo(x - 4.5f, y + 2.5f);
        c.drawPath(prompt, p);
        c.drawLine(x + .5f, y + 3f, x + 4.5f, y + 3f, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** Translucent fill plus an edge centred half a stroke inside the bounds, matching the hit shape. */
    static void fillAndEdge(Canvas c, Paint p, RectF r, float radius, int fill, int edge, float width) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(fill);
        c.drawRoundRect(r, radius, radius, p);
        float half = width * .5f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setColor(edge);
        float inner = Math.max(0f, radius - half);
        c.drawRoundRect(new RectF(r.left + half, r.top + half, r.right - half, r.bottom - half), inner, inner, p);
        p.setStyle(Paint.Style.FILL);
    }

    static void stroke(Paint p, int color, float width) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(color);
    }
}
