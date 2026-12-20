package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/** Artwork and wording for the Utilities Accuracy link and its information page. */
final class UtilityAccuracyArtwork {
    private static final String LABEL = "Accuracy";
    private static final float LINK_SIZE = 16f, LINK_CENTER_X = 208f, LINK_CENTER_Y = 240f;
    private static final float ICON_RADIUS = 7.5f, ICON_STROKE = 1.6f, ICON_GAP = 6f;

    // Page rows: title, then four short groups and a caution, centered on the round screen.
    private static final float CENTER = 208f, RADIUS = 208f, MARGIN = 18f, MAX_WIDTH = 300f;
    private static final String[] ROWS = {
            "Accuracy",
            "Compass and level",
            "about 1° from other apps",
            "Magnetic field",
            "about 1 µT from other apps",
            "Sound Meter tones vs iPhone",
            "0.6 dB apart at 1 kHz",
            "0.8 dB apart at 4 kHz with Auto",
            "Pod readings with pink noise",
            "2.9–4.6 dB below the NIOSH app on iPhone 7",
            "Up to 16.6 dB below iPhone XS Max",
            "Estimates only. Results vary."
    };
    private static final float[] SIZES = {WidgetPages.TITLE_SIZE, 12f, 15f, 12f, 15f, 12f, 14f, 14f, 12f, 14f, 14f, 13f};
    private static final float[] BASELINES = {78f, 112f, 132f, 160f, 180f, 208f, 228f, 246f, 276f, 295f, 313f, 346f};
    private static final boolean[] BOLD = {true, true, false, true, false, true, false, false, true, false, false, false};
    private static final int[] COLORS = {
            PodUi.TEXT,
            PodUi.SECONDARY, PodUi.TEXT,
            PodUi.SECONDARY, PodUi.TEXT,
            PodUi.SECONDARY, PodUi.TEXT, PodUi.TEXT,
            PodUi.SECONDARY, PodUi.TEXT, PodUi.TEXT,
            PodUi.TEXT
    };

    private static final String DETAILS =
            "In side-by-side comparisons with other apps, compass and level readings were within "
            + "about 1° and magnetic field readings were within about 1 µT.\n\n"
            + "In separate tone checks, the Pod and iPhone differed by 0.6 dB at 1 kHz and 0.8 dB "
            + "at 4 kHz. The 4 kHz check used Auto high-pitch correction.\n\n"
            + "With pink noise, the Pod read 2.9–4.6 dB lower than the NIOSH app on an iPhone 7. "
            + "In a separate run with an iPhone XS Max, the difference reached 16.6 dB.\n\n"
            + "In the same-position tests, the Pod’s top microphone and iPhone’s bottom microphone "
            + "each faced the speaker from the same marked spot. Distance and playback volume "
            + "stayed fixed within each pair.\n\n"
            + "Use these readings as estimates. Results vary with the device, frequency and settings.";

    private static final class Ink {
        final SafeBitmapText font;
        final float left, width, capCenter;
        Ink(SafeBitmapText font) {
            this.font = font;
            RectF label = font.bounds(LABEL, LINK_SIZE, false);
            RectF cap = font.bounds("A", LINK_SIZE, false);
            left = label.left;
            width = label.width();
            capCenter = cap.centerY();
        }
    }

    private static volatile Ink ink;

    private UtilityAccuracyArtwork() { }

    /** Cyan "Accuracy" and a drawn circled i, one group centered at 208,240. */
    static void link(Canvas c, Paint p, SafeBitmapText font, boolean pressed) {
        Ink m = ink;
        if (m == null || m.font != font) ink = m = new Ink(font);
        int color = pressed ? PodUi.TEXT : PodUi.CYAN;
        float outer = ICON_RADIUS + ICON_STROKE * .5f;
        float total = m.width + ICON_GAP + outer * 2f;
        float left = LINK_CENTER_X - total * .5f;
        float baseline = LINK_CENTER_Y - m.capCenter;
        font.draw(c, p, LABEL, left - m.left, baseline, LINK_SIZE, color, Paint.Align.LEFT, false);

        int savedColor = p.getColor();
        Paint.Style savedStyle = p.getStyle();
        float savedWidth = p.getStrokeWidth();
        Paint.Cap savedCap = p.getStrokeCap();
        boolean savedAlias = p.isAntiAlias();
        p.setAntiAlias(true);
        p.setColor(color);
        p.setStrokeCap(Paint.Cap.ROUND);
        float cx = left + m.width + ICON_GAP + outer, cy = LINK_CENTER_Y;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(ICON_STROKE);
        c.drawCircle(cx, cy, ICON_RADIUS, p);
        c.drawLine(cx, cy - .6f, cx, cy + 3.6f, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(cx, cy - 3.4f, 1.15f, p);
        p.setColor(savedColor);
        p.setStyle(savedStyle);
        p.setStrokeWidth(savedWidth);
        p.setStrokeCap(savedCap);
        p.setAntiAlias(savedAlias);
    }

    /** Back glyph, title and the grouped test results. Every row is kept inside the round margin. */
    static void page(Canvas c, Paint p, SafeBitmapText font) {
        int savedColor = p.getColor();
        Paint.Style savedStyle = p.getStyle();
        float savedWidth = p.getStrokeWidth();
        Paint.Cap savedCap = p.getStrokeCap();
        Paint.Join savedJoin = p.getStrokeJoin();
        boolean savedAlias = p.isAntiAlias();
        p.setAntiAlias(true);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(PodUi.SECONDARY);
        WidgetNavigationGlyphs.drawBackChevron(c, p, 96f, 54f);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < ROWS.length; i++) row(c, p, font, i);
        p.setColor(savedColor);
        p.setStyle(savedStyle);
        p.setStrokeWidth(savedWidth);
        p.setStrokeCap(savedCap);
        p.setStrokeJoin(savedJoin);
        p.setAntiAlias(savedAlias);
    }

    /** Draws one centered row, shrinking it only if the round screen would cut it. */
    private static void row(Canvas c, Paint p, SafeBitmapText font, int i) {
        float size = SIZES[i], base = BASELINES[i];
        float limit = Math.min(MAX_WIDTH, 2f * Math.min(half(base - size * .95f), half(base + size * .25f)));
        float width = font.width(ROWS[i], size, BOLD[i]);
        if (width > limit && width > 0f) size = Math.max(8f, size * limit / width);
        font.draw(c, p, ROWS[i], CENTER, base, size, COLORS[i], Paint.Align.CENTER, BOLD[i]);
    }

    /** Half the usable width at height y, 18 px inside the circular screen edge. */
    private static float half(float y) {
        float dy = y - CENTER;
        return (float) Math.sqrt(Math.max(0f, RADIUS * RADIUS - dy * dy)) - MARGIN;
    }

    /** The settings dialog supplies its own title. */
    static String details() {
        return DETAILS;
    }
}
