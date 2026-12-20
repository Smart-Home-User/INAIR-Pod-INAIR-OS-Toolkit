package app.inairos.toolkit;

import android.view.KeyEvent;

/**
 * Reader gesture mode (734, swipes only since 735): which page a swipe turns, how a turn is
 * sent, up/down scrolling, and the center hold-then-slide zoom. Pure decisions so they can be
 * checked without a Pod.
 */
final class ReaderGesture {
    /** How a page turn reaches the focused app (Settings: Turn pages with). */
    static final int LEFT_RIGHT = 0, PAGE_KEYS = 1, SCROLL = 2;
    static final int DEFAULT_METHOD = LEFT_RIGHT;
    static final String[] METHOD_LABELS = {"Left/Right keys", "Page Up/Down keys", "Scroll"};

    static final int NONE = 0, NEXT = 1, PREVIOUS = -1;

    /** A still finger stays within this travel (Pod units); a swipe turns once it passes
     *  TURN_SLOP. Taps turn no pages. */
    static final float TAP_SLOP = GestureCoordinates.MOVE_SLOP;
    static final float TURN_SLOP = GestureCoordinates.MEDIA_SLOP;
    static final int AXIS_NONE = 0, AXIS_PAGES = 1, AXIS_SCROLL = 2;
    /** Up/down swipes scroll the middle of the focused window, like Scroll mode's center. */
    static final int SCROLL_ZONE = 1;
    /** Swipe and hold: the first repeat after this, then one page per interval. */
    static final long REPEAT_DELAY_MS = 600L, REPEAT_INTERVAL_MS = 450L;
    /** A reader can zoom continuously while held or in quick steps. */
    static final int ZOOM_CONTINUOUS = 0, ZOOM_ONE_STEP = 1, DEFAULT_ZOOM_STYLE = ZOOM_CONTINUOUS;
    static final String[] ZOOM_STYLE_LABELS = {"Continuous", "Steps"};
    /** Each step pinches to this scale and immediately lifts. Some readers resize text
     *  during the spread and register only a quick gesture. */
    static final float ZOOM_STEP_IN = 1.4f, ZOOM_STEP_OUT = .72f;
    /** Holding past the dead zone adds a step this often; back near the start, a new slide steps
     *  again after at least the minimum gap. */
    static final long ZOOM_STEP_REPEAT_MS = 600L, ZOOM_STEP_MIN_GAP_MS = 250L;

    /** The scale one step pinches to: up (negative dy) zooms in. */
    static float stepTarget(float dy) { return dy < 0f ? ZOOM_STEP_IN : ZOOM_STEP_OUT; }

    static int zoomStyle(int value) { return value == ZOOM_ONE_STEP ? ZOOM_ONE_STEP : ZOOM_CONTINUOUS; }

    /** Hold the center still this long to arm the zoom (center only; 300 ms). */
    static final long ZOOM_HOLD_MS = 300L;
    /** A small thumb on a small screen wobbles: still means within this travel. */
    static final float ZOOM_HOLD_SLOP = 24f;
    /** Vertical travel after the hold that hands the contact over as a zoom. */
    static final float ZOOM_START = 6f;

    private ReaderGesture() {}

    static int method(int value) {
        return value >= LEFT_RIGHT && value <= SCROLL ? value : DEFAULT_METHOD;
    }

    static String label(int method) { return METHOD_LABELS[method(method)]; }

    /** Mostly sideways turns pages, mostly up/down scrolls; decided once per contact. */
    static int axis(float dx, float dy) {
        int axis = ScrollGesturePolicy.axis(dx, dy);
        return axis == 1 ? AXIS_PAGES : axis == 2 ? AXIS_SCROLL : AXIS_NONE;
    }

    /** Swipe left = next page (like a paper page), right = previous; mostly-vertical = none. */
    static int swipePage(float dx, float dy) {
        if (Math.hypot(dx, dy) < TURN_SLOP || Math.abs(dx) <= Math.abs(dy)) return NONE;
        return dx < 0 ? NEXT : PREVIOUS;
    }

    /** The key for a turn, or KEYCODE_UNKNOWN when the method scrolls instead. */
    static int key(int method, int page) {
        if (page == NONE) return KeyEvent.KEYCODE_UNKNOWN;
        return switch (method(method)) {
            case LEFT_RIGHT -> page == NEXT ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
            case PAGE_KEYS -> page == NEXT ? KeyEvent.KEYCODE_PAGE_DOWN : KeyEvent.KEYCODE_PAGE_UP;
            default -> KeyEvent.KEYCODE_UNKNOWN;
        };
    }

    /** Scroll method: the finger travels from {@code from} to {@code 1 - from} of the window
     *  height; next page moves the finger up so the content below comes into view. */
    static float scrollFrom(int page) { return page == NEXT ? .7f : .3f; }

    /** True once the finger has slid far enough after the hold for the zoom to start. */
    static boolean zoomStarts(float dy) { return Math.abs(dy) >= ZOOM_START; }

    // Continuous zoom: after the hold the finger works like a joystick. Its distance from
    // where it rested sets the zoom speed; holding keeps zooming; back near the start stops.
    /** Travel from the rest point that does not zoom, so a resting thumb does not drift. */
    static final float ZOOM_DEAD_ZONE = 12f;
    /** Travel beyond the dead zone at which the zoom reaches full speed. */
    static final float ZOOM_FULL_SPEED_TRAVEL = 80f;
    /** Full speed: the zoom doubles (or halves) about every 0.6 s, in e-folds per second. */
    static final float ZOOM_MAX_RATE = (float) (Math.log(2) / 0.6);
    /** One injected pinch zooms this far, then lifts and the next starts (fits small windows). */
    static final float ZOOM_CHAIN_IN = 1.8f, ZOOM_CHAIN_OUT = .65f;
    static final long ZOOM_TICK_MS = 16L, ZOOM_CHAIN_GAP_MS = 120L;
    /** Resting this long lifts the current pinch, so the app keeps the zoom while the thumb rests. */
    static final long ZOOM_REST_LIFT_MS = 600L;

    /** Zoom speed in e-folds per second: up (negative dy) zooms in, down zooms out. */
    static float zoomRate(float dy) {
        if (!Float.isFinite(dy)) return 0f;
        float past = Math.abs(dy) - ZOOM_DEAD_ZONE;
        if (past <= 0f) return 0f;
        float rate = Math.min(1f, past / ZOOM_FULL_SPEED_TRAVEL) * ZOOM_MAX_RATE;
        return dy < 0f ? rate : -rate;
    }

    /** The pinch scale after {@code dtMs} at the speed set by {@code dy}. */
    static float stepScale(float scale, float dy, long dtMs) {
        long dt = Math.max(0L, Math.min(100L, dtMs));
        return scale * (float) Math.exp(zoomRate(dy) * dt / 1000.0);
    }

    /** This pinch has zoomed its share: lift it and start the next one. */
    static boolean chainDue(float scale) { return scale >= ZOOM_CHAIN_IN || scale <= ZOOM_CHAIN_OUT; }

    /** The center hold arms the zoom once the finger stayed put for a whole hold. */
    static boolean zoomArms(float travel) { return Float.isFinite(travel) && travel <= ZOOM_HOLD_SLOP; }

    /** After the finger moved, a new hold needs real stillness, so a slow scroll never arms. */
    static boolean zoomRearms(float travel) { return Float.isFinite(travel) && travel <= TAP_SLOP; }
}
