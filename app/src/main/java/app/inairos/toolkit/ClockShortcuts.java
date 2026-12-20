package app.inairos.toolkit;

/** Shared clock artwork and touch geometry, in the Pod's 416-pixel coordinates. */
final class ClockShortcuts {
    static final int WIFI_CLOSE=37;
    static final int WIFI = 35;
    static final int CAST = 36;
    static final float WIFI_X = 164f;
    static final float CAST_X = 252f;
    static final float Y = 294f;
    static final float CAPTION_BASELINE = Y + 34f;
    static final float CAPTION_SIZE = 13f;
    static final float DIVIDER_TOP = Y - 17f;
    static final float DIVIDER_BOTTOM = CAPTION_BASELINE + 4f;
    static final float VISUAL_RADIUS = 30f;
    static final float TOUCH_RADIUS = 41f;

    private ClockShortcuts() {}

    static int actionAt(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return 0;
        if (inside(x, y, WIFI_X)) return WIFI;
        if (inside(x, y, CAST_X)) return CAST;
        return 0;
    }

    static int tapAction(float downX, float downY, float upX, float upY) {
        int action = actionAt(downX, downY);
        if (action == 0 || actionAt(upX, upY) != action) return 0;
        float dx = upX - downX, dy = upY - downY;
        return dx * dx + dy * dy <= 22f * 22f ? action : 0;
    }

    private static boolean inside(float x, float y, float centerX) {
        float dx = x - centerX, dy = y - Y;
        return dx * dx + dy * dy <= TOUCH_RADIUS * TOUCH_RADIUS;
    }
}
