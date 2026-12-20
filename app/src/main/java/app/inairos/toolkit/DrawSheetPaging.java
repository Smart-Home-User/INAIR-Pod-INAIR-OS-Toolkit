package app.inairos.toolkit;

/**
 * The Draw mode "Your gestures" sheet on the glasses shows 8 gestures per page, with page dots and "2 / 4".
 * A still hold opens the sheet and it stays open after lifting; a swipe left or right turns the page (the
 * Pod ticks; after the last page comes page 1 again), a swipe up or down closes it, taps do nothing, and it closes by
 * itself {@link #AUTO_CLOSE_MS} after the last touch. While it is open, swipes only control the sheet. The timed page
 * flipping and its filling bar are gone. Pure (no Android); the app renders one picture per page and the helper shows
 * them.
 */
final class DrawSheetPaging {
    static final int PER_PAGE = 8;
    /** One picture per page (the 846–863 bar steps are gone with the timed flipping). */
    static final int FRAMES = 1;
    /** Enough pages for DrawGestureStore.MAX_GESTURES (30 = 4 pages of 8). */
    static final int MAX_PAGES = 4;
    /** The sheet closes by itself this long after the last touch. */
    static final long AUTO_CLOSE_MS = 20_000L;
    /** A swipe moves at least this far (Pod coordinates, 0..416) ... */
    static final float SWIPE_MIN = 60f;
    /** ... mostly along one axis (the main axis at least this many times the other). */
    static final float SWIPE_RATIO = 1.5f;
    static final int NONE = 0, LEFT = 1, RIGHT = 2, UP = 3, DOWN = 4;
    /** One byte: how many pages the app pushed (1 = no paging; the single sheet is used). */
    static final String PAGES_KEY = "draw_sheet_pages";
    /** The single sheet's key (GestureNoticePolicy.DRAW_SHEET; kept here so this class stays pure). */
    static final String SHEET_KEY = "draw_sheet";
    private static final String PAGE_PREFIX = "draw_sheet_p";

    private DrawSheetPaging() { }

    /** Pages for {@code gestures} saved gestures (0 for none). */
    static int pages(int gestures) {
        if (gestures <= 0) return 0;
        return Math.min(MAX_PAGES, (gestures + PER_PAGE - 1) / PER_PAGE);
    }

    /** Index of the first gesture on {@code page} (0-based). */
    static int first(int page) { return Math.max(0, page) * PER_PAGE; }

    /** How many gestures {@code page} shows. */
    static int count(int page, int gestures) {
        int left = gestures - first(page);
        return left <= 0 ? 0 : Math.min(PER_PAGE, left);
    }

    /** Asset key of {@code page} (0-based); {@code frame} is 0 since 864 (the key format is kept). */
    static String key(int page, int frame) { return PAGE_PREFIX + (page + 1) + "_f" + frame; }

    /** A paged sheet picture (not the single sheet, its compact notice or the page count). */
    static boolean isPage(String key) {
        if (key == null || !key.startsWith(PAGE_PREFIX) || key.endsWith("_notice")) return false;
        int split = key.indexOf("_f", PAGE_PREFIX.length());
        if (split <= PAGE_PREFIX.length() || split + 2 >= key.length()) return false;
        try {
            int page = Integer.parseInt(key.substring(PAGE_PREFIX.length(), split));
            int frame = Integer.parseInt(key.substring(split + 2));
            return page >= 1 && page <= MAX_PAGES && frame >= 0 && frame < FRAMES;
        } catch (NumberFormatException notPage) {
            return false;
        }
    }

    /** The single sheet or one of its pages (what a still hold shows). */
    static boolean isSheet(String key) { return SHEET_KEY.equals(key) || isPage(key); }

    /** The compact notice for a sheet page is the single sheet's ({@code draw_sheet_notice}). */
    static String noticeBase(String key) { return isPage(key) ? SHEET_KEY : key; }

    /**
     * Which way a finished stroke swiped, from its first to its last point ({@code xy} = x0, y0, x1, y1, ...; y grows
     * downwards): LEFT, RIGHT, UP, DOWN, or NONE for a tap, a short move or a diagonal.
     */
    static int swipe(float[] xy) {
        if (xy == null || xy.length < 4) return NONE;
        float dx = xy[xy.length - 2] - xy[0], dy = xy[xy.length - 1] - xy[1];
        float ax = Math.abs(dx), ay = Math.abs(dy);
        if (ax >= SWIPE_MIN && ax >= SWIPE_RATIO * ay) return dx < 0 ? LEFT : RIGHT;
        if (ay >= SWIPE_MIN && ay >= SWIPE_RATIO * ax) return dy < 0 ? UP : DOWN;
        return NONE;
    }

    /**
     * The page after a sideways swipe: swiping left (the finger moves left) shows the next page, swiping right the
     * previous one, like a carousel; after the last page comes page 1 again (and before page 1 the last). One page stays.
     */
    static int turn(int page, int pages, int swipe) {
        if (pages < 2) return 0;
        if (swipe == LEFT) return (page + 1) % pages;
        if (swipe == RIGHT) return (page + pages - 1) % pages;
        return page;
    }

    /** A swipe up or down closes the sheet. */
    static boolean closes(int swipe) { return swipe == UP || swipe == DOWN; }

    static byte[] encodePages(int pages) { return new byte[] {(byte) Math.max(0, Math.min(MAX_PAGES, pages))}; }

    /** Pages to flip (2..MAX_PAGES), or 0: no paging (missing, malformed, or a single page). */
    static int decodePages(byte[] value) {
        if (value == null || value.length != 1) return 0;
        int pages = value[0];
        return pages >= 2 && pages <= MAX_PAGES ? pages : 0;
    }

    /** "2 / 4" for the sheet header. */
    static String label(int page, int pages) { return (page + 1) + " / " + pages; }
}
