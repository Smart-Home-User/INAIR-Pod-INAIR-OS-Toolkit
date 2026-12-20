package app.inairos.toolkit;

/** Stable page IDs; new pages must not renumber saved widget mappings. */
final class WidgetPages {
    static final int SHORTCUTS = 8;
    static final int DEBUGGING = 9;
    static final int CONTROLS = 10;
    static final int CAMERA = 11;
    static final int BLUETOOTH_MOUSE = 12;
    static final int REMOTE_CONTROLS = 13;
    static final int POD_SETTINGS = 14;
    /** Pod Settings child page (keep awake, page indicator, screenshots). */
    static final int WIDGET_SETUP = 15;
    /** A photo filling the round screen; shows + Choose photo until one is chosen. */
    static final int WALLPAPER = 16;
    // Existing child IDs remain valid inside their hubs.
    static final int TV_REMOTE = 17;
    static final int COUNT = 18;
    static final int DECK_COUNT = 12;
    static final int SIZE = 416;
    static final int SHEET_HEIGHT = SIZE * COUNT;
    static final String NAVIGATION_TITLE = "Widget Navigation";
    static final String VOLUME_TITLE = "Pod Media Volume";
    static final String CAMERA_TITLE = "USB Camera";
    static final String REMOTE_TITLE = "Remote Controls";
    static final String POD_SETTINGS_TITLE = "Pod Settings";
    static final String WIDGET_SETUP_TITLE = "Widget setup";
    static final String WALLPAPER_TITLE = "Wallpaper";
    // One Pod page heading style: bold, primary text colour, one size. Pages whose heading sits in
    // the top row share its baseline; Navigation, debugging and volume keep their layout rows.
    static final float TITLE_SIZE = 16f;
    static final float TITLE_BASELINE = 78f;
    static int[] defaultOrder() { return new int[]{0, WALLPAPER, SHORTCUTS, 7, REMOTE_CONTROLS, 2, 3, CAMERA, 4, 5, 6, POD_SETTINGS}; }
    /** Pages shown before any setting is saved: all of them. */
    static int[] defaultVisible() {
        return defaultOrder();
    }
    static boolean isRemotePage(int page) { return page == 1 || page == BLUETOOTH_MOUSE || page == REMOTE_CONTROLS || page == TV_REMOTE; }
    static boolean isPodSettingsPage(int page) { return page == DEBUGGING || page == CONTROLS || page == WIDGET_SETUP || page == POD_SETTINGS; }
    static int deckPage(int page) {
        if (page < 0 || page >= COUNT) return -1;
        if (isRemotePage(page)) return REMOTE_CONTROLS;
        return isPodSettingsPage(page) ? POD_SETTINGS : page;
    }
    static boolean isDeckPage(int page) { return page >= 0 && page < COUNT && deckPage(page) == page; }
    /** Keep the first legacy child position, unless an explicit group position already exists. */
    static int[] deckOrder(int[] pages) {
        if (pages == null) return new int[0];
        // Most opens pass the already normalized deck. Still give the caller an owned array.
        if (pages.length <= DECK_COUNT && canonical(pages)) return pages.clone();
        boolean[] explicit = new boolean[COUNT];
        for (int page : pages) if (isDeckPage(page)) explicit[page] = true;
        int[] out = new int[DECK_COUNT]; boolean[] seen = new boolean[COUNT]; int count = 0;
        for (int page : pages) {
            int id = deckPage(page);
            if (id >= 0 && explicit[id] && page != id) continue;
            if (id >= 0 && !seen[id]) { seen[id] = true; out[count++] = id; }
        }
        return java.util.Arrays.copyOf(out, count);
    }
    private static boolean canonical(int[] pages) {
        if (COUNT > Integer.SIZE) return false;
        int seen = 0;
        for (int id : pages) {
            if (!isDeckPage(id) || (seen & (1 << id)) != 0) return false;
            seen |= 1 << id;
        }
        return true;
    }
    private WidgetPages() {}
}
