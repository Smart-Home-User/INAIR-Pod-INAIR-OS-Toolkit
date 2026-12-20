package app.inairos.toolkit;

import android.graphics.RectF;

/**
 * The Android Widget page's size and limits as the app sends them to the Pod helper with each page
 * picture, so the helper can draw grab bars and follow a drag without asking the app. Same rules and
 * math as the Widget Deck page's preview ({@link AndroidWidgetPodPreview}); only the grab area is
 * larger, for a finger on the Pod's small touchscreen.
 */
final class AndroidWidgetResize {
    static final int MODE = 0, WIDTH = 1, HEIGHT = 2, MIN_WIDTH = 3, MAX_WIDTH = 4, MIN_HEIGHT = 5,
            MAX_HEIGHT = 6, FLAGS = 7, SCALE = 8, TRIMMED = 9, HAS_WIDGET = 10, HAS_INFO = 11, LENGTH = 12;
    /** On the Widget Deck page a handle can be grabbed from 26 units away; under a finger, 40. */
    static final float GRAB_RADIUS = 40f;

    private AndroidWidgetResize() {}

    static boolean valid(int[] s) {
        if (s == null || s.length != LENGTH || s[MODE] < 0 || s[MODE] > 4) return false;
        for (int i = WIDTH; i <= MAX_HEIGHT; i++) if (s[i] < 60 || s[i] > AndroidWidgetStore.MAX_LAYOUT) return false;
        return s[MIN_WIDTH] <= s[MAX_WIDTH] && s[MIN_HEIGHT] <= s[MAX_HEIGHT]
                && s[FLAGS] >= 0 && s[FLAGS] <= 3 && s[SCALE] >= 25 && s[SCALE] <= 100
                && bit(s[TRIMMED]) && bit(s[HAS_WIDGET]) && bit(s[HAS_INFO]);
    }

    private static boolean bit(int value) { return value == 0 || value == 1; }

    /** The − / + buttons can change something. */
    static boolean canResize(int[] s) {
        return valid(s) && s[HAS_INFO] == 1 && (s[MIN_WIDTH] < s[MAX_WIDTH] || s[MIN_HEIGHT] < s[MAX_HEIGHT]);
    }

    /** As on the Widget Deck page: no handles on a trimmed widget or one that doesn't resize. */
    static boolean handlesAllowed(int[] s) {
        return canResize(s) && s[TRIMMED] == 0 && s[FLAGS] != 0;
    }

    static boolean canRemove(int[] s) { return valid(s) && s[HAS_WIDGET] == 1; }

    /** Menu choices the page shows as unavailable do nothing. */
    static boolean allows(int[] s, int action) {
        return switch (action) {
            // With no widget there is nothing for the Menu to change, and the page doesn't show it.
            case AndroidWidgetControls.MENU -> !valid(s) || canRemove(s) || s[MODE] != AndroidWidgetControls.MODE_WIDGET;
            case AndroidWidgetControls.MENU_VALUE -> canResize(s);
            case AndroidWidgetControls.MENU_HANDLES -> handlesAllowed(s);
            case AndroidWidgetControls.REMOVE_ASK -> canRemove(s);
            default -> true;
        };
    }

    /** How much the widget is scaled on the Pod screen (it is shown at most 260 × 220). */
    static float fit(int[] s, int width, int height) {
        return AndroidWidgetStore.fitScale(width, height, s[SCALE]);
    }

    /** The widget's box on the Pod screen at this size, centred. */
    static void setBox(int[] s, int width, int height, RectF out) {
        float fit = fit(s, width, height), halfW = width * fit / 2f, halfH = height * fit / 2f;
        out.set(208f - halfW, 208f - halfH, 208f + halfW, 208f + halfH);
    }

    /** {sx, sy} of the handle under a finger at (x, y), or null; same choice as the Widget Deck page. */
    static int[] handleAt(int[] s, float x, float y) {
        if (!handlesAllowed(s)) return null;
        return AndroidWidgetPodPreview.handleAt(s[WIDTH], s[HEIGHT], fit(s, s[WIDTH], s[HEIGHT]), s[FLAGS], x, y, GRAB_RADIUS);
    }

    /** The size a drag from {@code handle} to (x, y) asks for; {@code dragScale} is the fit when it started. */
    static void dragged(int[] s, int[] handle, float dragScale, int startWidth, int startHeight,
                        float x, float y, int[] out) {
        int width = handle[0] == 0 ? startWidth
                : AndroidWidgetPodPreview.dragSize(handle[0], x, dragScale, s[MIN_WIDTH], s[MAX_WIDTH]);
        int height = handle[1] == 0 ? startHeight
                : AndroidWidgetPodPreview.dragSize(handle[1], y, dragScale, s[MIN_HEIGHT], s[MAX_HEIGHT]);
        out[0] = width;
        out[1] = height;
    }
}
