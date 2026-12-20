package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.List;

/**
 * The Detected resolutions popup and its entry link on the Display tab. Everything is in popup design units
 * (760 wide, {@link PopupControlLayout#SYSTEM_CARD_HEIGHT} tall): the caller translates and scales the canvas, and
 * the same geometry below serves {@link #draw} and {@link #hit}, so what is drawn is what can be hit. The hit
 * geometry uses plain floats only (no Android types) so it can run in isolated tests.
 */
final class HdmiResolutionPopup {
    /** Rows shown at once; more lines scroll with the UP and DOWN arrows. */
    static final int VISIBLE_ROWS = 7;
    static final int NONE = 0, CLOSE = 1, UP = 2, DOWN = 3, OUTSIDE = 4;

    // Palette shared with Window Controls (DisplayModePanel's private constants, kept in step by hand).
    private static final int TEXT = Color.rgb(245, 247, 250);
    private static final int SECONDARY = Color.rgb(176, 185, 197);
    private static final int P_LABEL = Color.rgb(152, 162, 175);
    private static final int DISABLED_TEXT = Color.rgb(116, 122, 132);
    private static final int BLUE_BRIGHT = Color.rgb(102, 166, 255);
    private static final int LINK = Color.rgb(101, 230, 255);
    private static final int LINK_ACTIVE = Color.rgb(170, 241, 255);
    private static final int LINK_HOVER_FILL = Color.rgb(35, 43, 54);
    private static final int G_ROW = Color.argb(17, 255, 255, 255);
    private static final int G_FOCUS_FILL = Color.argb(46, 102, 166, 255);
    private static final int PANEL_TOP = Color.rgb(24, 33, 54), PANEL_BOTTOM = Color.rgb(14, 19, 32);
    private static final int SCRIM = Color.argb(206, 8, 11, 19);
    private static final int RULE = Color.argb(26, 255, 255, 255);
    private static final int RULE_STRONG = Color.argb(48, 255, 255, 255);

    // The entry link sits in the 2D output heading: label baseline 314 (first row top 296), track from 324. The pill
    // stays inside 295..321 so it never touches the options; the hit box reaches up into the free gap under the tabs.
    private static final float CARD_WIDTH = 760f;
    private static final float LINK_RIGHT = 723f, LINK_SIZE = 17f, LINK_BASELINE = PopupControlLayout.STATUS_CENTER + 6f;
    private static final float LINK_CHEVRON_WIDTH = 8f, LINK_CHEVRON_HALF = 6f, LINK_PAD = 10f;
    private static final float LINK_PILL_TOP = PopupControlLayout.STATUS_CENTER - 13f,
            LINK_PILL_BOTTOM = PopupControlLayout.STATUS_CENTER + 13f;

    // The modal: a centred navy panel; heights follow the rows so short lists stay compact.
    private static final float PANEL_LEFT = 30f, PANEL_RIGHT = 730f, PANEL_RADIUS = 28f, PAD = 28f;
    private static final float TITLE_BASELINE = 52f, TITLE_SIZE = 26f;
    private static final float CLOSE_WIDTH = 50f, CLOSE_HEIGHT = 48f, CLOSE_INSET_TOP = 16f, HIT_SLOP = 4f;
    private static final float HEADER_BASELINE = 138f, HEADER_SIZE = 16f, HEADER_RULE = 152f;
    /** The display name's band, as tall as Window Controls' own, with the name centred in it. */
    private static final float BAND_TOP = 68f, BAND_BOTTOM = BAND_TOP + PopupControlLayout.BAND_BOTTOM - PopupControlLayout.BAND_TOP,
            NAME_CENTER = BAND_TOP + PopupControlLayout.STATUS_CENTER - PopupControlLayout.BAND_TOP;
    private static final float LIST_TOP_ROWS = 158f, LIST_TOP_STATE = 126f, BOTTOM_PAD = 20f;
    private static final float ROW_HEIGHT = 58f, STATE_BODY = 168f;
    private static final float ARROW_SIZE = 48f, RAIL_GAP = 12f;
    private static final float RES_SIZE = 22f;
    static final float RATES_SIZE = 20f;
    private static final float COL_RESOLUTION = 16f, COL_RATES = 202f, ROW_TEXT_PAD = 16f;

    /** Under the list, for XR glasses only, while no 3D or ultrawide size is listed. */
    static final String NOTE_TITLE = "3840 x 1080 not listed?",
            NOTE = "Try turning on Full SBS 3D or 32:9 ultrawide in your glasses.";
    private static final float NOTE_GAP = 6f, NOTE_HEIGHT = 70f, NOTE_PAD = 19f, NOTE_TITLE_SIZE = 17f, NOTE_SIZE = 16.5f;

    private HdmiResolutionPopup() {}

    // ---------------------------------------------------------------- entry link

    /** Cyan "Detected resolutions" and a drawn right chevron at the right end of the external display strip. */
    static void drawLink(DisplayModePanel panel, Canvas c, Paint p, boolean focused) {
        float chevronRight = LINK_RIGHT, chevronLeft = chevronRight - LINK_CHEVRON_WIDTH;
        float spaces = panel.measureTextWidth("  ", LINK_SIZE, true);
        float textRight = chevronLeft - spaces;
        float textWidth = panel.measureTextWidth("Detected resolutions", LINK_SIZE, true);
        int color = focused ? LINK_ACTIVE : LINK;
        if (focused) {
            RectF pill = new RectF(textRight - textWidth - LINK_PAD, LINK_PILL_TOP,
                    chevronRight + LINK_PAD, LINK_PILL_BOTTOM);
            fillRound(c, p, pill, LINK_HOVER_FILL, 12f);
            strokeRound(c, p, pill, LINK, 12f, 1.5f);
        }
        panel.drawText(c, p, "Detected resolutions", textRight, LINK_BASELINE, LINK_SIZE, color,
                Paint.Align.RIGHT, true);
        float centerY = (LINK_PILL_TOP + LINK_PILL_BOTTOM) / 2f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(2f);
        p.setColor(color);
        c.drawLine(chevronLeft, centerY - LINK_CHEVRON_HALF, chevronRight, centerY, p);
        c.drawLine(chevronRight, centerY, chevronLeft, centerY + LINK_CHEVRON_HALF, p);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStyle(Paint.Style.FILL);
    }

    static float linkLeft(DisplayModePanel panel) {
        return LINK_RIGHT - LINK_CHEVRON_WIDTH - panel.measureTextWidth("  ", LINK_SIZE, true)
                - panel.measureTextWidth("Detected resolutions", LINK_SIZE, true) - LINK_PAD;
    }

    static boolean linkHit(DisplayModePanel panel, float x, float y) {
        return y >= PopupControlLayout.BAND_TOP && y <= PopupControlLayout.BAND_BOTTOM
                && x <= LINK_RIGHT + LINK_PAD && x >= linkLeft(panel);
    }

    // ---------------------------------------------------------------- shared geometry (plain floats)

    private static int shownRows(int rowCount) {
        return Math.max(0, Math.min(rowCount, VISIBLE_ROWS));
    }

    private static boolean overflows(int rowCount) {
        return rowCount > VISIBLE_ROWS;
    }

    private static float listTop(int rowCount) {
        return rowCount > 0 ? LIST_TOP_ROWS : LIST_TOP_STATE;
    }

    private static float bodyHeight(int rowCount) {
        return rowCount > 0 ? shownRows(rowCount) * ROW_HEIGHT : STATE_BODY;
    }

    private static float panelHeight(int rowCount, boolean note) {
        return listTop(rowCount) + bodyHeight(rowCount) + (note ? NOTE_GAP + NOTE_HEIGHT : 0f) + BOTTOM_PAD;
    }

    private static float panelTop(int rowCount, boolean note) {
        return Math.round((PopupControlLayout.SYSTEM_CARD_HEIGHT - panelHeight(rowCount, note)) / 2f);
    }

    /** {left, top, right, bottom} */
    private static float[] panelRect(int rowCount, boolean note) {
        float top = panelTop(rowCount, note);
        return new float[]{PANEL_LEFT, top, PANEL_RIGHT, top + panelHeight(rowCount, note)};
    }

    private static float[] closeRect(int rowCount, boolean note) {
        float top = panelTop(rowCount, note) + CLOSE_INSET_TOP;
        return new float[]{PANEL_RIGHT - PAD - CLOSE_WIDTH, top, PANEL_RIGHT - PAD, top + CLOSE_HEIGHT};
    }

    private static float[] upRect(int rowCount, boolean note) {
        float top = panelTop(rowCount, note) + listTop(rowCount);
        return new float[]{PANEL_RIGHT - PAD - ARROW_SIZE, top, PANEL_RIGHT - PAD, top + ARROW_SIZE};
    }

    private static float[] downRect(int rowCount, boolean note) {
        float bottom = panelTop(rowCount, note) + listTop(rowCount) + bodyHeight(rowCount);
        return new float[]{PANEL_RIGHT - PAD - ARROW_SIZE, bottom - ARROW_SIZE, PANEL_RIGHT - PAD, bottom};
    }

    private static float rowsLeft() {
        return PANEL_LEFT + PAD;
    }

    private static float rowsRight(int rowCount) {
        return overflows(rowCount) ? PANEL_RIGHT - PAD - ARROW_SIZE - RAIL_GAP : PANEL_RIGHT - PAD;
    }

    static float ratesWidth(boolean scrollable) {
        return rowsRight(scrollable ? VISIBLE_ROWS + 1 : 1) - rowsLeft() - COL_RATES - ROW_TEXT_PAD;
    }

    private static boolean inside(float[] r, float x, float y, float slop) {
        return x >= r[0] - slop && x <= r[2] + slop && y >= r[1] - slop && y <= r[3] + slop;
    }

    /**
     * What a point in popup units lands on: CLOSE, UP or DOWN (the arrows only with more than
     * {@link #VISIBLE_ROWS} lines), NONE inside the modal body, OUTSIDE on the dimmed backdrop.
     */
    static int hit(float x, float y, int rowCount, boolean note) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return NONE;
        int rows = Math.max(0, rowCount);
        if (!inside(panelRect(rows, note), x, y, 0f)) return OUTSIDE;
        if (inside(closeRect(rows, note), x, y, HIT_SLOP)) return CLOSE;
        if (overflows(rows)) {
            if (inside(upRect(rows, note), x, y, HIT_SLOP)) return UP;
            if (inside(downRect(rows, note), x, y, HIT_SLOP)) return DOWN;
        }
        return NONE;
    }

    // ---------------------------------------------------------------- drawing

    static void draw(DisplayModePanel panel, Canvas c, Paint p, float cardHeight, List<HdmiModes.Line> lines, int offset,
            boolean checking, boolean note, int focused) {
        int rowCount = lines == null ? 0 : lines.size();
        int maxOffset = Math.max(0, rowCount - VISIBLE_ROWS);
        int start = Math.max(0, Math.min(offset, maxOffset));
        float[] pr = panelRect(rowCount, note);
        RectF panelBox = new RectF(pr[0], pr[1], pr[2], pr[3]);

        // The whole Display page under the popup is dimmed (glasses have one more row), clipped to the card's corners.
        c.save();
        android.graphics.Path clip = new android.graphics.Path();
        clip.addRoundRect(new RectF(0f, 0f, CARD_WIDTH, cardHeight), 32f, 32f,
                android.graphics.Path.Direction.CW);
        c.clipPath(clip);
        p.setStyle(Paint.Style.FILL);
        p.setColor(SCRIM);
        c.drawRect(0f, 0f, CARD_WIDTH, cardHeight, p);
        c.restore();

        drawPanel(c, p, panelBox);
        panel.drawText(c, p, "Detected resolutions", rowsLeft(), pr[1] + TITLE_BASELINE, TITLE_SIZE, TEXT,
                Paint.Align.LEFT, true);
        float[] close = closeRect(rowCount, note);
        DisplayModePanel.drawCloseIcon(c, p, (close[0] + close[2]) / 2f, (close[1] + close[3]) / 2f, 1f, focused == CLOSE);
        panel.drawDisplayStrip(c, p, rowsLeft(), PANEL_RIGHT - PAD, pr[1] + NAME_CENTER, 1f);

        if (rowCount == 0) {
            drawState(panel, c, p, panelBox, pr[1] + listTop(0), checking);
            return;
        }
        drawHeaders(panel, c, p, pr[1], rowsRight(rowCount));
        float top = pr[1] + listTop(rowCount);
        float left = rowsLeft(), right = rowsRight(rowCount);
        int shown = shownRows(rowCount);
        for (int i = 0; i < shown; i++) {
            HdmiModes.Line line = lines.get(start + i);
            float rowTop = top + i * ROW_HEIGHT;
            if (i > 0 && !line.resolution().equals(lines.get(start + i - 1).resolution())) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(RULE);
                c.drawRect(left + ROW_TEXT_PAD, rowTop - .75f, right - ROW_TEXT_PAD, rowTop + .75f, p);
            }
            float baseline = rowTop + ROW_HEIGHT / 2f + 7f;
            float resLeft = left + COL_RESOLUTION, ratesLeft = left + COL_RATES;
            float room = ratesLeft - resLeft - ROW_TEXT_PAD;
            float size = fitSize(panel, line.resolution(), room, RES_SIZE, 16f, true);
            panel.drawText(c, p, fit(panel, line.resolution(), room, size, true),
                    resLeft, baseline, size, TEXT, Paint.Align.LEFT, true);
            panel.drawText(c, p, line.rates(), ratesLeft, baseline, RATES_SIZE, SECONDARY, Paint.Align.LEFT, false);
        }
        if (overflows(rowCount)) drawRail(c, p, rowCount, note, start, maxOffset, focused);
        if (note) drawNote(panel, c, p, top + bodyHeight(rowCount) + NOTE_GAP);
    }

    private static void drawNote(DisplayModePanel panel, Canvas c, Paint p, float top) {
        RectF box = new RectF(rowsLeft(), top, PANEL_RIGHT - PAD, top + NOTE_HEIGHT);
        fillRound(c, p, box, Color.argb(16, 255, 255, 255), 12f);
        fillRound(c, p, new RectF(box.left, top + 10f, box.left + 3f, box.bottom - 10f), BLUE_BRIGHT, 1.5f);
        float left = box.left + NOTE_PAD, room = box.right - NOTE_PAD - left;
        panel.drawText(c, p, NOTE_TITLE, left, top + 29f, fitSize(panel, NOTE_TITLE, room, NOTE_TITLE_SIZE, 13f, true),
                TEXT, Paint.Align.LEFT, true);
        float size = fitSize(panel, NOTE, room, NOTE_SIZE, 13f, false);
        panel.drawText(c, p, fit(panel, NOTE, room, size, false), left, top + 53f, size, SECONDARY, Paint.Align.LEFT, false);
    }

    private static void drawPanel(Canvas c, Paint p, RectF box) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(150, 0, 0, 0));
        p.setMaskFilter(new android.graphics.BlurMaskFilter(18f, android.graphics.BlurMaskFilter.Blur.NORMAL));
        c.drawRoundRect(box.left, box.top + 10f, box.right, box.bottom + 10f, PANEL_RADIUS, PANEL_RADIUS, p);
        p.setMaskFilter(null);
        p.setColor(Color.WHITE);
        p.setDither(true);
        p.setShader(new LinearGradient(0f, box.top, 0f, box.bottom, PANEL_TOP, PANEL_BOTTOM, Shader.TileMode.CLAMP));
        c.drawRoundRect(box, PANEL_RADIUS, PANEL_RADIUS, p);
        p.setShader(new android.graphics.RadialGradient(box.left + box.width() * .25f, box.top, box.width() * .8f,
                Color.argb(34, 132, 170, 255), Color.argb(0, 132, 170, 255), Shader.TileMode.CLAMP));
        c.drawRoundRect(box, PANEL_RADIUS, PANEL_RADIUS, p);
        p.setShader(null);
        // The name's band runs edge to edge behind the side borders.
        DisplayModePanel.drawNameBand(c, p, box.left, box.right, box.top + BAND_TOP, box.top + BAND_BOTTOM, 1f);
        p.setDither(false);
        // The glass edge: bright along the top, fading down the sides.
        RectF edge = new RectF(box);
        edge.inset(.75f, .75f);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f);
        p.setColor(Color.WHITE);
        p.setShader(new LinearGradient(0f, box.top, 0f, box.bottom,
                new int[]{Color.argb(110, 220, 230, 255), Color.argb(36, 220, 230, 255), Color.argb(24, 220, 230, 255)},
                new float[]{0f, .3f, 1f}, Shader.TileMode.CLAMP));
        c.drawRoundRect(edge, PANEL_RADIUS - .75f, PANEL_RADIUS - .75f, p);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
    }

    private static void drawHeaders(DisplayModePanel panel, Canvas c, Paint p, float panelTop, float rowsRight) {
        float left = rowsLeft();
        panel.drawText(c, p, "Resolution", left + COL_RESOLUTION, panelTop + HEADER_BASELINE, HEADER_SIZE, P_LABEL,
                Paint.Align.LEFT, true);
        panel.drawText(c, p, "Refresh rates", left + COL_RATES, panelTop + HEADER_BASELINE, HEADER_SIZE, P_LABEL,
                Paint.Align.LEFT, true);
        p.setStyle(Paint.Style.FILL);
        p.setColor(RULE_STRONG);
        c.drawRect(left, panelTop + HEADER_RULE - .75f, PANEL_RIGHT - PAD, panelTop + HEADER_RULE + .75f, p);
    }

    /** The scroll rail at the list's right: an arrow at each end, a quiet track and thumb between them. */
    private static void drawRail(Canvas c, Paint p, int rowCount, boolean note, int start, int maxOffset, int focused) {
        float[] up = upRect(rowCount, note), down = downRect(rowCount, note);
        drawArrow(c, p, up, true, start > 0, focused == UP);
        drawArrow(c, p, down, false, start < maxOffset, focused == DOWN);
        float cx = (up[0] + up[2]) / 2f, trackTop = up[3] + 10f, trackBottom = down[1] - 10f;
        float track = trackBottom - trackTop;
        if (track <= 12f) return;
        fillRound(c, p, new RectF(cx - 2f, trackTop, cx + 2f, trackBottom), Color.argb(30, 255, 255, 255), 2f);
        float thumb = Math.max(24f, track * VISIBLE_ROWS / rowCount);
        float thumbTop = trackTop + (track - thumb) * (maxOffset == 0 ? 0f : (float) start / maxOffset);
        fillRound(c, p, new RectF(cx - 2f, thumbTop, cx + 2f, thumbTop + thumb), Color.argb(150, 176, 185, 197), 2f);
    }

    private static void drawArrow(Canvas c, Paint p, float[] r, boolean up, boolean enabled, boolean focused) {
        RectF box = new RectF(r[0], r[1], r[2], r[3]);
        fillRound(c, p, box, focused ? G_FOCUS_FILL : enabled ? Color.argb(24, 255, 255, 255) : G_ROW, 14f);
        strokeRound(c, p, box, focused ? BLUE_BRIGHT : Color.argb(enabled ? 70 : 34, 255, 255, 255), 14f,
                focused ? 2.5f : 1.5f);
        float half = 8f, rise = (up ? -4f : 4f), cx = box.centerX(), cy = box.centerY();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(2.6f);
        p.setColor(enabled ? TEXT : DISABLED_TEXT);
        c.drawLine(cx - half, cy - rise, cx, cy + rise, p);
        c.drawLine(cx, cy + rise, cx + half, cy - rise, p);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStyle(Paint.Style.FILL);
    }

    /** A friendly checking or empty state in the list's place; the column headers are left out. */
    private static void drawState(DisplayModePanel panel, Canvas c, Paint p, RectF box, float bodyTop,
            boolean checking) {
        float cx = box.centerX();
        p.setStyle(Paint.Style.FILL);
        if (checking) {
            int[] alpha = {255, 170, 90};
            for (int i = 0; i < 3; i++) {
                p.setColor(Color.argb(alpha[i], Color.red(PodUi.ACTIVE), Color.green(PodUi.ACTIVE), Color.blue(PodUi.ACTIVE)));
                c.drawCircle(cx + (i - 1) * 22f, bodyTop + 34f, 5.5f, p);
            }
        } else {
            // A small display outline with a stand.
            RectF screen = new RectF(cx - 24f, bodyTop + 16f, cx + 24f, bodyTop + 44f);
            strokeRound(c, p, screen, SECONDARY, 6f, 2f);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(SECONDARY);
            c.drawLine(cx - 10f, bodyTop + 52f, cx + 10f, bodyTop + 52f, p);
            p.setStrokeCap(Paint.Cap.BUTT);
            p.setStyle(Paint.Style.FILL);
        }
        float room = box.width() - 2f * PAD;
        String title = checking ? "Checking display modes" : "No resolutions reported";
        String note = checking ? "Asking your display what it supports" : "This display has not shared a mode list";
        panel.drawText(c, p, title, cx, bodyTop + 96f, 22f, TEXT, Paint.Align.CENTER, true);
        float noteSize = fitSize(panel, note, room, 17f, 14f, false);
        panel.drawText(c, p, note, cx, bodyTop + 128f, noteSize, SECONDARY, Paint.Align.CENTER, false);
    }

    // ---------------------------------------------------------------- helpers

    /** Largest size from {@code preferred} down to {@code minimum} at which the text fits {@code room}. */
    private static float fitSize(DisplayModePanel panel, String text, float room, float preferred, float minimum,
            boolean bold) {
        float size = preferred;
        while (size > minimum && panel.measureTextWidth(text, size, bold) > room) size -= .5f;
        return Math.max(minimum, size);
    }

    /** The text, cut with "..." only when it still does not fit at {@code size}. */
    private static String fit(DisplayModePanel panel, String text, float room, float size, boolean bold) {
        if (panel.measureTextWidth(text, size, bold) <= room) return text;
        String value = text;
        while (value.length() > 1 && panel.measureTextWidth(value + "...", size, bold) > room) {
            value = value.substring(0, value.length() - 1);
        }
        return value.trim() + "...";
    }

    private static void fillRound(Canvas c, Paint p, RectF rect, int color, float radius) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawRoundRect(rect, radius, radius, p);
    }

    private static void strokeRound(Canvas c, Paint p, RectF rect, int color, float radius, float width) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setColor(color);
        c.drawRoundRect(rect, radius, radius, p);
        p.setStyle(Paint.Style.FILL);
    }
}
