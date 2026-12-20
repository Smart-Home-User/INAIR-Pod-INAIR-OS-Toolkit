package app.inairos.toolkit;

/** UI choice only; never overrides save, caller, receipt or display eligibility. */
final class WidgetScreenshotFeedback {
    static final int TEXT = 0;
    static final int FLASH = 1;
    static int normalize(int mode) { return mode == FLASH ? FLASH : TEXT; }
    static boolean flash(boolean saved,int mode) { return saved && normalize(mode) == FLASH; }
    static int fromSetting(String value) {
        if (value == null) return FLASH; // Android's documented default scale is 1.
        try {
            float scale = Float.parseFloat(value.trim());
            return Float.isFinite(scale) && scale > 0f ? FLASH : TEXT;
        } catch (NumberFormatException invalid) { return TEXT; }
    }
    private WidgetScreenshotFeedback() {}
}
