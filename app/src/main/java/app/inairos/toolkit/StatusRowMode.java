package app.inairos.toolkit;

import android.content.Context;

/**
 * The status row at the top of the widgets (battery and Wi-Fi): always shown, shown for a moment after a touch,
 * or off. Same rules and store as {@link PageIndicator} (store widget_display); the helper paints the page background
 * over the drawn row while it is hidden. The close X and back chevron stay.
 */
final class StatusRowMode {
    static final int ALWAYS = PageIndicator.ALWAYS, TOUCH = PageIndicator.TOUCH, OFF = PageIndicator.OFF;
    static final String KEY = "status_row";
    static final String TITLE = "Status row";
    /** App labels; the Pod uses the shorter {@link PodWidgetSetupLayout#STATUS_LABELS}. */
    static final String[] LABELS = PageIndicator.LABELS;
    /** The drawn row ({@link PodStatusArtwork#HEADER} 130,20 - 286,48) with a small margin; clear of X and back. */
    static final int MASK_LEFT = 126, MASK_TOP = 16, MASK_RIGHT = 290, MASK_BOTTOM = 52;

    private StatusRowMode() { }

    static int sanitize(int mode) { return PageIndicator.sanitize(mode); }

    static boolean shown(int mode, long lastTouchAt, long now) { return PageIndicator.shown(mode, lastTouchAt, now); }

    static long hideAt(int mode, long lastTouchAt, long now) { return PageIndicator.hideAt(mode, lastTouchAt, now); }

    static int get(Context context) {
        return sanitize(context.getSharedPreferences("widget_display", Context.MODE_PRIVATE).getInt(KEY, ALWAYS));
    }

    static void set(Context context, int mode) {
        context.getSharedPreferences("widget_display", Context.MODE_PRIVATE).edit().putInt(KEY, sanitize(mode)).apply();
    }
}
