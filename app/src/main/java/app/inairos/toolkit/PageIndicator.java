package app.inairos.toolkit;

import android.content.Context;

/**
 * The page indicator at the bottom of the widgets (chevrons and "n / count"): always shown, shown for a moment
 * after a touch, or off (then pages change by swiping). Pure policy plus the stored setting (store widget_display, like
 * the keep-awake choices). The helper hides the drawn indicator and ignores its taps while it is not shown.
 */
final class PageIndicator {
    static final int ALWAYS = 0, TOUCH = 1, OFF = 2;
    /** How long "On touch" keeps it after the last touch. */
    static final long SHOW_MS = 3000L;
    static final String KEY = "page_indicator";
    static final String TITLE = "Page indicator";
    /** App labels; the Pod uses the shorter {@link PodWidgetSetupLayout#INDICATOR_LABELS}. */
    // "On touch", the Pod's own name for it.
    static final String[] LABELS = {"Always", "On touch", "Off"};
    /** Footer glyph band (chevrons at y 400 plus the page label), painted over with the page background when hidden. */
    static final int MASK_LEFT = 150, MASK_TOP = 386, MASK_RIGHT = 266, MASK_BOTTOM = 414;

    private PageIndicator() { }

    static int sanitize(int mode) { return mode == TOUCH || mode == OFF ? mode : ALWAYS; }

    /** Whether the indicator is shown now; {@code lastTouchAt} is the latest touch-down (uptime ms, 0 = none). */
    static boolean shown(int mode, long lastTouchAt, long now) {
        mode = sanitize(mode);
        if (mode == ALWAYS) return true;
        if (mode == OFF) return false;
        return lastTouchAt > 0L && now >= lastTouchAt && now - lastTouchAt < SHOW_MS;
    }

    /** When "On touch" next needs a redraw to hide it (uptime ms), or -1. */
    static long hideAt(int mode, long lastTouchAt, long now) {
        return sanitize(mode) == TOUCH && shown(mode, lastTouchAt, now) ? lastTouchAt + SHOW_MS : -1L;
    }

    static int get(Context context) {
        return sanitize(context.getSharedPreferences("widget_display", Context.MODE_PRIVATE).getInt(KEY, ALWAYS));
    }

    static void set(Context context, int mode) {
        context.getSharedPreferences("widget_display", Context.MODE_PRIVATE).edit().putInt(KEY, sanitize(mode)).apply();
    }
}
