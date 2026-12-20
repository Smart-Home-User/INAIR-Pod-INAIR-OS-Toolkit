package app.inairos.toolkit;

/**
 * Pure geometry and rules for the Wallpaper page (page 16) in 416x416 Pod pixels. No Android.
 *
 * <p>Fit: Fill circle covers the whole round screen (edges cropped); Whole photo fits the entire photo inside the
 * circle (its diagonal equals the diameter) with a black or blurred surround. Pinch zooms 1x..4x and a drag moves a
 * zoomed photo; the pan is the photo centre's offset from the screen centre, clamped so a filled photo still covers
 * the 416px square. Long-press opens a menu of {@link #CELL_COUNT} cells (actions {@code ACTION_*}, sent to the app);
 * with no photo the page offers to choose one (like the Android Widget page) and has no menu.
 */
final class PodWallpaperLayout {
    static final int FIT_FILL = 0, FIT_WHOLE = 1;
    static final int SURROUND_BLACK = 0, SURROUND_BLUR = 1;
    static final int[] DIM_LEVELS = {0, 30, 60};
    static final float MIN_ZOOM = 1f, MAX_ZOOM = 4f;
    static final float CENTER = 208f, SIZE = 416f;

    // Helper -> app actions (onWidgetAction). 2100.. is free of other Widget Deck actions.
    static final int ACTION_CHOOSE = 2100, ACTION_MENU = 2101, ACTION_FILL = 2102, ACTION_WHOLE = 2103,
            ACTION_BLACK = 2104, ACTION_BLUR = 2105, ACTION_DIM = 2106, ACTION_RESET = 2107, ACTION_PREFERRED = 2108,
            ACTION_CHANGE = 2109, ACTION_REMOVE = 2110, ACTION_MENU_CLOSE = 2111,
            /** "Keep current photo" on the Change photo page (shown while a new photo is chosen). */
            ACTION_KEEP = 2112,
            /** Cancel under the waiting hint on the empty page (PodEmptyFace.cancelHit): stops waiting for a display. */
            ACTION_CANCEL_SETUP = 2113;
    static final int FIRST_ACTION = ACTION_CHOOSE, LAST_ACTION = ACTION_CANCEL_SETUP;
    static final int CELL_COUNT = 9;

    // Menu: five rows of 36px with 8px gaps from y96; two 140px columns or one wide cell.
    static final float MENU_TOP = 96f, ROW_HEIGHT = 36f, ROW_GAP = 8f, LEFT = 64f, RIGHT = 352f, COLUMN_GAP = 8f,
            CELL_RADIUS = 12f, CELL_TEXT_SIZE = 12f;
    /** Menu scrim and title band. */
    static final float MENU_TITLE_BASELINE = 78f;
    /** Overlay band always drawn over the photo; the status row above and indicator below show with the chrome. */
    static final float CHROME_TOP = 90f, CHROME_BOTTOM = 364f;
    /** How long a tap shows the status row and page indicator. */
    static final long CHROME_MS = 3000L;
    static final long LONG_PRESS_MS = 600L, DOUBLE_TAP_MS = 300L;
    static final float TAP_SLOP = 12f, DOUBLE_TAP_SLOP = 40f;

    // Change photo page: the same page with its hint moved up and a Keep current photo button (the current photo
    // stays saved until a new one is chosen). Everything sits above the footer band (taps below y 350 are the footer's).
    static final String KEEP_LABEL = "Keep current photo", WAITING = "Photo picker opens when INAIR is ready";
    static final float CHANGE_HINT_BASELINE = 286f;
    static final float KEEP_LEFT = 128f, KEEP_TOP = 316f, KEEP_RIGHT = 288f, KEEP_BOTTOM = 344f, KEEP_TEXT_SIZE = 12f;
    /** While changing, the choose target stops above the hint so it cannot overlap the Keep button. */
    static final float CHANGE_CHOOSE_BOTTOM = 270f;

    private PodWallpaperLayout() { }

    static int sanitizeFit(int fit) { return fit == FIT_WHOLE ? FIT_WHOLE : FIT_FILL; }
    static int sanitizeSurround(int surround) { return surround == SURROUND_BLACK ? SURROUND_BLACK : SURROUND_BLUR; }
    static int sanitizeDim(int dim) {
        for (int level : DIM_LEVELS) if (level == dim) return dim;
        return 0;
    }
    static int nextDim(int dim) {
        dim = sanitizeDim(dim);
        for (int i = 0; i < DIM_LEVELS.length; i++) if (DIM_LEVELS[i] == dim) return DIM_LEVELS[(i + 1) % DIM_LEVELS.length];
        return 0;
    }
    static boolean isAction(int action) { return action >= FIRST_ACTION && action <= LAST_ACTION; }

    /**
     * Helper settings {fit, surround, dim, menuOpen, removeArmed, applyFraming, hasPhoto, changing}. While changing
     * the app sends hasPhoto 0 (the helper shows the app's choose-photo page; the photo stays loaded) and changing 1. An 834 sender's
     * seven values read as not changing. Null for any other length.
     */
    static final int CONFIG_LENGTH = 8, CONFIG_HAS_PHOTO = 6, CONFIG_CHANGING = 7;
    static int[] normalizeConfig(int[] config) {
        if (config == null || config.length < CONFIG_LENGTH - 1 || config.length > CONFIG_LENGTH) return null;
        int[] out = new int[CONFIG_LENGTH];
        System.arraycopy(config, 0, out, 0, config.length);
        return out;
    }

    /** Decode size keeping the aspect ratio, longest side at most {@code maxSide}. */
    static int[] targetSize(int width, int height, int maxSide) {
        if (width <= 0 || height <= 0) return new int[]{1, 1};
        float scale = Math.min(1f, maxSide / (float) Math.max(width, height));
        return new int[]{Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale))};
    }

    /** Photo pixels to screen pixels at zoom 1. */
    static float baseScale(int fit, int width, int height) {
        if (width <= 0 || height <= 0) return 1f;
        return sanitizeFit(fit) == FIT_WHOLE ? SIZE / (float) Math.hypot(width, height)
                : Math.max(SIZE / width, SIZE / height);
    }

    /** {zoom, panX, panY} clamped for this photo and fit. */
    static float[] clamp(int fit, int width, int height, float zoom, float panX, float panY) {
        float z = Float.isFinite(zoom) ? Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom)) : MIN_ZOOM;
        float s = baseScale(fit, width, height) * z;
        float maxX = Math.max(0f, width * s / 2f - CENTER), maxY = Math.max(0f, height * s / 2f - CENTER);
        float x = Float.isFinite(panX) ? Math.max(-maxX, Math.min(maxX, panX)) : 0f;
        float y = Float.isFinite(panY) ? Math.max(-maxY, Math.min(maxY, panY)) : 0f;
        return new float[]{z, x, y};
    }

    /** {left, top, scale}: where the photo's top-left lands and its scale. */
    static float[] placement(int fit, int width, int height, float zoom, float panX, float panY) {
        float[] c = clamp(fit, width, height, zoom, panX, panY);
        float s = baseScale(fit, width, height) * c[0];
        return new float[]{CENTER + c[1] - width * s / 2f, CENTER + c[2] - height * s / 2f, s};
    }

    /** The choose target on the empty page (icon, title and link), like the Android Widget page's setup area. */
    static boolean chooseHit(float x, float y) {
        return chooseHit(x, y, false);
    }

    /** On the Change photo page the choose target ends above the hint and the Keep button. */
    static boolean chooseHit(float x, float y, boolean changing) {
        return Float.isFinite(x) && Float.isFinite(y) && x >= 78f && x <= 338f && y >= 100f
                && y <= (changing ? CHANGE_CHOOSE_BOTTOM : 320f);
    }

    /** The Keep current photo button (with a little slop), only on the Change photo page. */
    static boolean keepHit(float x, float y) {
        return Float.isFinite(x) && Float.isFinite(y) && x >= KEEP_LEFT - 6f && x <= KEEP_RIGHT + 6f
                && y >= KEEP_TOP - 4f && y <= KEEP_BOTTOM + 4f;
    }

    /** Menu cell under the point, or 0 (outside every cell: the menu closes). */
    static int menuActionAt(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return 0;
        for (int action : cells()) {
            float[] b = cell(action);
            if (b != null && x >= b[0] && x < b[2] && y >= b[1] && y < b[3]) return action;
        }
        return 0;
    }

    static int[] cells() {
        return new int[]{ACTION_FILL, ACTION_WHOLE, ACTION_BLACK, ACTION_BLUR, ACTION_DIM, ACTION_RESET,
                ACTION_PREFERRED, ACTION_CHANGE, ACTION_REMOVE};
    }

    /** {left, top, right, bottom} of a menu cell, or null. */
    static float[] cell(int action) {
        return switch (action) {
            case ACTION_FILL -> half(0, false);
            case ACTION_WHOLE -> half(0, true);
            case ACTION_BLACK -> half(1, false);
            case ACTION_BLUR -> half(1, true);
            case ACTION_DIM -> half(2, false);
            case ACTION_RESET -> half(2, true);
            case ACTION_PREFERRED -> wide(3);
            case ACTION_CHANGE -> half(4, false);
            case ACTION_REMOVE -> half(4, true);
            default -> null;
        };
    }

    /** The surround choice only matters for Whole photo. */
    static boolean cellEnabled(int action, int fit, boolean preferred) {
        if (action == ACTION_BLACK || action == ACTION_BLUR) return sanitizeFit(fit) == FIT_WHOLE;
        if (action == ACTION_PREFERRED) return !preferred;
        return cell(action) != null;
    }

    /** Actions after which the menu stays open (choices that show their effect). */
    static boolean keepsMenu(int action) {
        return action == ACTION_FILL || action == ACTION_WHOLE || action == ACTION_BLACK || action == ACTION_BLUR
                || action == ACTION_DIM;
    }

    private static float top(int row) { return MENU_TOP + row * (ROW_HEIGHT + ROW_GAP); }

    private static float[] half(int row, boolean right) {
        float width = (RIGHT - LEFT - COLUMN_GAP) / 2f;
        float left = right ? RIGHT - width : LEFT;
        return new float[]{left, top(row), left + width, top(row) + ROW_HEIGHT};
    }

    private static float[] wide(int row) { return new float[]{LEFT, top(row), RIGHT, top(row) + ROW_HEIGHT}; }
}
