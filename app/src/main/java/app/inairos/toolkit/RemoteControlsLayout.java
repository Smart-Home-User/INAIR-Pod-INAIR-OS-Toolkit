package app.inairos.toolkit;

/** Remote Controls layout in 416 logical Pod pixels. */
final class RemoteControlsLayout {
    static final int OPEN_MEDIA = 1901, OPEN_BLUETOOTH = 1902, TOGGLE_AWAKE = 1903, MENU = 1904, OPEN_TV = 1905;
    static final String TITLE = "Remote Controls";
    static final String AWAKE_LABEL = "Keep screen awake in Remote Controls";

    /** Deck page ids this layout answers for; the launcher is appended after the existing pages. */
    static final int MEDIA_PAGE = 1, BLUETOOTH_PAGE = 12, LAUNCHER_PAGE = 13;

    static final float CARD_LEFT = 58f, CARD_RIGHT = 358f, CARD_RADIUS = 22f;
    static final float BLUETOOTH_TOP = 118f, BLUETOOTH_BOTTOM = 228f;
    static final float MEDIA_TOP = 118f, MEDIA_BOTTOM = 228f;
    static final float BLUETOOTH_LEFT = 58f, BLUETOOTH_RIGHT = 198f, MEDIA_LEFT = 218f, MEDIA_RIGHT = 358f;

    /** Icon medallions (Utilities-style circles), centred in each target; accent arc is centred at ARC_CY. */
    static final float DESCRIPTION_BASELINE = 98f, DESCRIPTION_WIDTH = 280f;
    static final float ICON_CY = 158f, ICON_RADIUS = 29f, BLUETOOTH_ICON_CX = 128f, MEDIA_ICON_CX = 288f;
    static final float ARC_CX = 208f, ARC_CY = 191f, ARC_RADIUS = 85f;
    static final float TITLE_BASELINE = 205f, SUBTITLE_BASELINE = 222f;

    /** The tap area stays wide. The narrower painted row leaves room below the TV description and inside the rim. */
    static final float FOOTER_LEFT = 72f, FOOTER_RIGHT = 344f, FOOTER_TOP = 344f, FOOTER_BOTTOM = 382f;
    static final float FOOTER_CENTER_X = 208f, FOOTER_CENTER_Y = 357f, FOOTER_TEXT_SIZE = 13f;
    static final float FOOTER_CONTENT_WIDTH = 215f;

    /** Child Menu: top-left, same centre and target radius as the parent's native header control. */
    static final float MENU_X = 96f, MENU_Y = 54f, MENU_RADIUS = 30f;

    private RemoteControlsLayout() {}

    /** Card bounds {left, top, right, bottom} for OPEN_BLUETOOTH or OPEN_MEDIA, else null. */
    static float[] card(int action) {
        if (action == OPEN_BLUETOOTH)
            return new float[]{BLUETOOTH_LEFT, BLUETOOTH_TOP, BLUETOOTH_RIGHT, BLUETOOTH_BOTTOM};
        if (action == OPEN_TV) return new float[]{132f,239f,284f,342f};
        if (action == OPEN_MEDIA) return new float[]{MEDIA_LEFT, MEDIA_TOP, MEDIA_RIGHT, MEDIA_BOTTOM};
        return null;
    }

    /** Return one supplied action or0. Launcher13 has cards/footer, children1/12 have Menu. */
    static int actionAt(int page, float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return 0;
        if (page == LAUNCHER_PAGE) {
            if (inCard(card(OPEN_BLUETOOTH), x, y)) return OPEN_BLUETOOTH;
            if (inCard(card(OPEN_TV), x, y)) return OPEN_TV;
            if (inCard(card(OPEN_MEDIA), x, y)) return OPEN_MEDIA;
            if (x >= FOOTER_LEFT && x < FOOTER_RIGHT && y >= FOOTER_TOP && y < FOOTER_BOTTOM) return TOGGLE_AWAKE;
            return 0;
        }
        if (page == MEDIA_PAGE || page == BLUETOOTH_PAGE || page == WidgetPages.TV_REMOTE)
            return Math.hypot(x - MENU_X, y - MENU_Y) <= MENU_RADIUS ? MENU : 0;
        return 0;
    }

    /** Rounded rectangle, half-open, with the same corner radius the artwork draws. */
    private static boolean inCard(float[] r, float x, float y) {
        if (r == null || !(x >= r[0] && x < r[2] && y >= r[1] && y < r[3])) return false;
        float cx = x < r[0] + CARD_RADIUS ? r[0] + CARD_RADIUS : x > r[2] - CARD_RADIUS ? r[2] - CARD_RADIUS : x;
        float cy = y < r[1] + CARD_RADIUS ? r[1] + CARD_RADIUS : y > r[3] - CARD_RADIUS ? r[3] - CARD_RADIUS : y;
        return Math.hypot(x - cx, y - cy) <= CARD_RADIUS;
    }
}
