package app.inairos.toolkit;

/** Clock-only layout in logical Pod pixels; does not change shared widget chrome. */
final class ClockFaceLayout {
    static final float CENTER_X = 208f;
    static final float DAY_BASELINE = 101f;
    static final float TIME_CENTER_Y = 163f;
    static final float TIME_SIZE = 82f;
    static final float TIME_MAX_WIDTH = 256f;
    static final float PERIOD_BASELINE = 219f;
    static final float DATE_BASELINE = 246f;
    static final float ROW_MAX_WIDTH = 216f;
    static final float DIAL_RADIUS = 162f;
    static final float DIAL_CENTER_Y = 163f;

    private ClockFaceLayout() {}

    static String timePattern(boolean twentyFourHour) {
        return twentyFourHour ? "HH:mm" : "h:mm";
    }

    /** Fit measured glyphs, including the wider bitmap font used by the helper. */
    static float fitSize(float preferred, float measuredWidth, float maxWidth) {
        if (!Float.isFinite(measuredWidth) || measuredWidth <= 0f) return preferred;
        return preferred * Math.min(1f, maxWidth / measuredWidth);
    }
}
