package app.inairos.toolkit;

/**
 * Pure presentation geometry for the Pod Settings hub in 416x416 logical Pod pixels. No Android dependencies.
 * Artwork paints exactly the rectangles tested here. Everything sits inside the 208px-radius circle
 * (rounded cards retain more than 8px clearance at their closest circular edge), below the
 * standard heading (baseline 78) and above the parent's bottom navigation (near y382).
 *
 * Packing: the full-width Widget setup card y90..128 and Screenshot & camera styles card y134..172 under the title,
 * then brightness (label baseline 200, Reset y178..214, slider y214..250, status baseline 262), two access cards
 * y272..316 and the Low Power Standby row y324..352. The keep-awake rows live on the Widget setup page
 * ({@link PodWidgetSetupLayout}); their action codes stay the same there.
 */
final class PodSettingsLayout {
    static final int BRIGHTNESS = 2000, AWAKE_DEBUGGING = 2001, AWAKE_UTILITIES = 2002, AWAKE_REMOTE = 2003,
            OPEN_DEBUGGING = 2004, OPEN_ACCESS = 2005, BACK = 2006, RESET_BRIGHTNESS = 2007, OPEN_SETUP = 2008,
            LOW_POWER_STANDBY = 2009;
    /** Opens Screenshot & camera styles (drawn on the Widget setup child page, Back returns here). */
    static final int OPEN_CAPTURE = PodWidgetSetupLayout.OPEN_CAPTURE;
    static final int PAGE = 14;

    /** Brightness label, value, track and thumb. */
    static final float LABEL_X = 72f, LABEL_BASELINE = 200f, LABEL_SIZE = 14f, VALUE_GAP = 10f;
    static final float RESET_LEFT = 258f, RESET_RIGHT = 344f, RESET_TOP = 178f, RESET_BOTTOM = 214f;
    static final float RESET_RADIUS = 18f, RESET_TEXT_SIZE = 12f;
    static final float TRACK_LEFT = 72f, TRACK_RIGHT = 344f, TRACK_CY = 232f, TRACK_HEIGHT = 6f;
    static final float THUMB_RADIUS = 10f, THUMB_HALO_RADIUS = 16f;
    static final float SLIDER_LEFT = 56f, SLIDER_RIGHT = 360f, SLIDER_TOP = 214f, SLIDER_BOTTOM = 250f;
    /** A held slider follows only while the finger stays this close to its band (wobble room). */
    static final float SLIDER_FOLLOW_SLOP = 12f;
    /**
     * A finger also grabs the slider from 10 px above its band (left of Reset) down through the status line, so
     * a drag that lands a little off the track moves the slider instead of turning the page.
     */
    static final float SLIDER_GRAB_TOP = SLIDER_TOP - 10f, SLIDER_GRAB_BOTTOM = 270f;
    static final float STATUS_X = 208f, STATUS_BASELINE = 262f, STATUS_SIZE = 12f, STATUS_WIDTH = 288f;

    /** Widget setup and Screenshot & camera styles cards (full width), under the title. */
    static final float SETUP_CARD_LEFT = 54f, SETUP_CARD_RIGHT = 362f, SETUP_CARD_TOP = 90f, SETUP_CARD_BOTTOM = 128f;
    static final float CAPTURE_CARD_TOP = 134f, CAPTURE_CARD_BOTTOM = 172f;

    /** Access cards. */
    static final float CARD_TOP = 272f, CARD_BOTTOM = 316f, CARD_RADIUS = 14f;
    static final float DEBUGGING_CARD_LEFT = 54f, DEBUGGING_CARD_RIGHT = 204f;
    static final float ACCESS_CARD_LEFT = 212f, ACCESS_CARD_RIGHT = 362f;
    static final float CARD_ICON_SIZE = 16f, CARD_ICON_GAP = 7f, CARD_TEXT_SIZE = 13f, CARD_PADDING = 8f;

    /** Android's Low Power Standby, a check row like Widget setup's, below the access cards. */
    static final float STANDBY_TOP = 324f, STANDBY_BOTTOM = 352f;

    /** Child back target: same centre and radius as the standard top-left chevron. */
    static final float BACK_X = 96f, BACK_Y = 54f, BACK_RADIUS = 30f;

    static final String LABEL_BRIGHTNESS = "Pod brightness", LABEL_KEEP_AWAKE = "Keep screen awake on",
            LABEL_DEBUGGING = "Wireless debugging", LABEL_UTILITIES = "Utilities",
            LABEL_REMOTE = "Remote Controls", LABEL_ACCESS = "Shizuku & Root",
            LABEL_SETUP = WidgetPages.WIDGET_SETUP_TITLE, LABEL_STANDBY = LowPowerStandby.TITLE,
            LABEL_CAPTURE = PodWidgetSetupLayout.CAPTURE_TITLE;

    private PodSettingsLayout() {}

    static boolean isChild(int page) { return page == 9 || page == 10 || page == WidgetPages.WIDGET_SETUP; }

    /** Hub control under the point, or 0. BACK is deliberately not answered here. */
    static int actionAt(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return 0;
        if (inReset(x, y)) return RESET_BRIGHTNESS;
        if (inRect(bounds(BRIGHTNESS), x, y) || inBrightnessGrab(x, y)) return BRIGHTNESS;
        if (inRounded(bounds(OPEN_SETUP), x, y)) return OPEN_SETUP;
        if (inRounded(bounds(OPEN_CAPTURE), x, y)) return OPEN_CAPTURE;
        if (inRounded(bounds(OPEN_DEBUGGING), x, y)) return OPEN_DEBUGGING;
        if (inRounded(bounds(OPEN_ACCESS), x, y)) return OPEN_ACCESS;
        if (inRect(bounds(LOW_POWER_STANDBY), x, y)) return LOW_POWER_STANDBY;
        return 0;
    }

    /** Whether a held slider follows a finger at this height (its grab zone plus SLIDER_FOLLOW_SLOP). */
    static boolean onSlider(float y) {
        return Float.isFinite(y) && y >= SLIDER_GRAB_TOP - SLIDER_FOLLOW_SLOP && y <= SLIDER_GRAB_BOTTOM + SLIDER_FOLLOW_SLOP;
    }

    /** The slider's wider grab zone (see {@link #SLIDER_GRAB_TOP}); Reset is answered before it. */
    static boolean inBrightnessGrab(float x, float y) {
        return Float.isFinite(x) && Float.isFinite(y) && x >= SLIDER_LEFT && x < SLIDER_RIGHT
                && y >= SLIDER_GRAB_TOP && y < SLIDER_GRAB_BOTTOM;
    }

    /** A sideways swipe starting here doesn't turn the page (the slider row and its status line). */
    static boolean sliderGuards(float x, float y) {
        return Float.isFinite(x) && Float.isFinite(y) && x >= SLIDER_LEFT - 16f && x <= SLIDER_RIGHT + 16f
                && y >= SLIDER_GRAB_TOP && y < CARD_TOP - 2f;
    }

    /** Slider x to 0..100, clamped at the track ends; -1 for a nonfinite value. */
    static int percentAt(float x) {
        if (!Float.isFinite(x)) return -1;
        float fraction = (x - TRACK_LEFT) / (TRACK_RIGHT - TRACK_LEFT);
        return Math.round(Math.max(0f, Math.min(1f, fraction)) * 100f);
    }

    /** Thumb centre x for a percent; out-of-range or unknown values rest at the left end. */
    static float thumbX(int percent) {
        int value = percent < 0 ? 0 : Math.min(100, percent);
        return TRACK_LEFT + (TRACK_RIGHT - TRACK_LEFT) * value / 100f;
    }

    /** {left, top, right, bottom} of the action's painted and touch shape, or null. */
    static float[] bounds(int action) {
        switch (action) {
            case BRIGHTNESS: return new float[]{SLIDER_LEFT, SLIDER_TOP, SLIDER_RIGHT, SLIDER_BOTTOM};
            case RESET_BRIGHTNESS: return new float[]{RESET_LEFT, RESET_TOP, RESET_RIGHT, RESET_BOTTOM};
            case OPEN_SETUP: return new float[]{SETUP_CARD_LEFT, SETUP_CARD_TOP, SETUP_CARD_RIGHT, SETUP_CARD_BOTTOM};
            case OPEN_CAPTURE: return new float[]{SETUP_CARD_LEFT, CAPTURE_CARD_TOP, SETUP_CARD_RIGHT, CAPTURE_CARD_BOTTOM};
            case OPEN_DEBUGGING: return new float[]{DEBUGGING_CARD_LEFT, CARD_TOP, DEBUGGING_CARD_RIGHT, CARD_BOTTOM};
            case OPEN_ACCESS: return new float[]{ACCESS_CARD_LEFT, CARD_TOP, ACCESS_CARD_RIGHT, CARD_BOTTOM};
            case LOW_POWER_STANDBY: return new float[]{PodWidgetSetupLayout.ROW_LEFT, STANDBY_TOP,
                    PodWidgetSetupLayout.ROW_RIGHT, STANDBY_BOTTOM};
            case BACK: return new float[]{BACK_X - BACK_RADIUS, BACK_Y - BACK_RADIUS,
                    BACK_X + BACK_RADIUS, BACK_Y + BACK_RADIUS};
            default: return null;
        }
    }

    /** Child back: circular target around the standard chevron. */
    static boolean backAt(float x, float y) {
        return Float.isFinite(x) && Float.isFinite(y) && Math.hypot(x - BACK_X, y - BACK_Y) <= BACK_RADIUS;
    }

    private static boolean inReset(float x, float y) {
        if (x < RESET_LEFT || x >= RESET_RIGHT || y < RESET_TOP || y >= RESET_BOTTOM) return false;
        float cx=Math.max(RESET_LEFT+RESET_RADIUS,Math.min(RESET_RIGHT-RESET_RADIUS,x));
        float cy=(RESET_TOP+RESET_BOTTOM)*.5f;
        return Math.hypot(x-cx,y-cy)<=RESET_RADIUS;
    }

    static boolean inRect(float[] r, float x, float y) {
        return r != null && x >= r[0] && x < r[2] && y >= r[1] && y < r[3];
    }

    /** Half-open rounded rectangle using the card radius the artwork paints. */
    static boolean inRounded(float[] r, float x, float y) {
        if (!inRect(r, x, y)) return false;
        float cx = x < r[0] + CARD_RADIUS ? r[0] + CARD_RADIUS : x > r[2] - CARD_RADIUS ? r[2] - CARD_RADIUS : x;
        float cy = y < r[1] + CARD_RADIUS ? r[1] + CARD_RADIUS : y > r[3] - CARD_RADIUS ? r[3] - CARD_RADIUS : y;
        return Math.hypot(x - cx, y - cy) <= CARD_RADIUS;
    }
}
