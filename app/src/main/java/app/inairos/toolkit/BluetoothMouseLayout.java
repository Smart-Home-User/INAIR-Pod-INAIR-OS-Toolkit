package app.inairos.toolkit;

/**
 * Bluetooth Mouse geometry in 416x416 logical Pod pixels. Pure Java: artwork and hit testing read the same
 * rectangles, so what is drawn is what is tapped. Hit rectangles are half-open (left/top inclusive,
 * right/bottom exclusive) and never overlap each other, except RADIO_ALONE and GUIDE_ALONE inside RESUME_PAD (* either the pair or the wide button is drawn, never both). In the device controls they also stay clear of the parent's
 * exit control (centre 320,54 radius 30), the left header control around 96,54, the top status band
 * (y 0..40) and bottom navigation (y >= 364).
 */
final class BluetoothMouseLayout {
    static final int SELECTOR = 1, PRIMARY = 2, PAIR = 3, SETTINGS = 4, GUIDE = 5,
            PICKER_BACK = 6, PREVIOUS = 7, NEXT = 8, REFRESH = 9, ROW_BASE = 100;
    static final int MAX_ROWS = 5;

    static final float SIZE = 416f, CENTER = 208f, SAFE_RADIUS = 204f;
    static final float TITLE_BASELINE = 78f;
    // Guide sits above the mode selector, between Back and Settings on the round screen.
    static final float CONNECTED_SETTINGS_X = 312f, CONNECTED_SETTINGS_Y = 54f,
            CONNECTED_GUIDE_X = 208f, CONNECTED_GUIDE_Y = 22f, CONNECTED_TOOL_RADIUS = 20f;
    /**
     * The input mode's name with a chevron, in a dropdown pill (as the compass's north dropdown). In
     * the top row, between Back and Settings. A tap opens the mode list (drawn in the device list's place, so the
     * helper's routing is unchanged). Its target stays out of the touch surface and clear of Back's (96,54 radius 30)
     * and Settings' (312,54 radius 20) targets.
     */
    static final int MODE = 15;
    static final float MODE_Y = 64f;
    private static final float[] MODE_RECT = {128f, MODE_Y - 20f, 288f, MODE_Y + 20f};
    /**
     * The modes don't fit the device list's five rows, so the mode list is a grid of tiles, two across and up to
     * four down, in the device rows' area. The helper learns it from the row count it is sent: MODE_GRID + n means a
     * grid of n tiles (taps ROW_BASE + i, as rows). Device lists stay 0..5.
     */
    static final int MODE_GRID = 16;
    /**
     * A key mode on a device paired before the keys: its face shows a Re-pair button here (on the touch surface;
     * the app sees the tap in its own touch frames, so the Pod's routing is unchanged).
     */
    private static final float[] REPAIR_RECT = {128f, 280f, 288f, 320f};
    static float[] repairRect() { return REPAIR_RECT.clone(); }
    static boolean onRepair(float x, float y) { return contains(REPAIR_RECT, x, y); }
    // The mode list has no Back of its own (the Pod's top-left chevron is Back there), so its tiles start
    // where the Remote Controls cards do (y 118, was 134 under the Back row).
    static final float TILE_TOP = 118f, TILE_HEIGHT = 56f, TILE_GAP = 8f, TILE_LEFT = 64f, TILE_WIDTH = 140f;
    /** Seven modes take a fourth row, so every row is a little lower. */
    private static final float FOUR_TOP = 104f, FOUR_HEIGHT = 47f, FOUR_GAP = 7f;
    static float modeHintBaseline(int tiles) { return tiles > 6 ? 337f : 328f; }

    /** Voice: Delete, the mic and Enter, on the touch surface (the app sees the touches in its own frames). */
    static final int VOICE_MIC_KEY = 1, VOICE_DELETE_KEY = 2, VOICE_ENTER_KEY = 3;
    static final float VOICE_Y = 238f, VOICE_MIC = 47f, VOICE_SIDE = 26f, VOICE_DELETE_X = 96f, VOICE_ENTER_X = 320f;
    static int voiceKey(float x, float y) {
        if (Math.hypot(x - CENTER, y - VOICE_Y) <= VOICE_MIC + 12f) return VOICE_MIC_KEY;
        if (Math.hypot(x - VOICE_DELETE_X, y - VOICE_Y - 8f) <= VOICE_SIDE + 18f) return VOICE_DELETE_KEY;
        if (Math.hypot(x - VOICE_ENTER_X, y - VOICE_Y - 8f) <= VOICE_SIDE + 18f) return VOICE_ENTER_KEY;
        return 0;
    }
    static int modeGridRows(int tiles) { return MODE_GRID + Math.max(1, Math.min(BluetoothInputMode.COUNT, tiles)); }
    static boolean modeGrid(int rowCount) { return rowCount > MODE_GRID && rowCount <= MODE_GRID + BluetoothInputMode.COUNT; }
    /**
     * The device list with the group menu in place of its title (once a device group exists): GROUPED + n rows. A tap
     * on the menu is GROUP_MENU.
     */
    static final int GROUPED = 32, GROUP_MENU = 17;
    static final float GROUP_Y = 70f;
    private static final float[] GROUP_RECT = {130f, 52f, 286f, 88f};
    static boolean grouped(int rowCount) { return rowCount >= GROUPED && rowCount <= GROUPED + MAX_ROWS; }
    /** Device list rows, or mode grid tiles. */
    static int listRows(int rowCount) {
        return modeGrid(rowCount) ? rowCount - MODE_GRID : grouped(rowCount) ? rowCount - GROUPED : clampRows(rowCount);
    }
    static boolean holdableRow(int action, int rows) {
        return action >= ROW_BASE && action < ROW_BASE + listRows(rows);
    }
    /** What the app may send the helper as a row count. */
    static boolean validRowCount(int rowCount) { return rowCount >= 0 && rowCount <= MAX_ROWS || modeGrid(rowCount) || grouped(rowCount); }
    /** Tile {@code i} of {@code n} {left, top, right, bottom}: row-major, a lone last tile centred. */
    static float[] modeTile(int i, int n) {
        if (i < 0 || i >= n) return null;
        int row = i / 2;
        boolean lone = i == n - 1 && n % 2 == 1;
        float left = lone ? CENTER - TILE_WIDTH / 2f : TILE_LEFT + (i % 2) * (TILE_WIDTH + TILE_GAP);
        boolean four = n > 6;
        float height = four ? FOUR_HEIGHT : TILE_HEIGHT;
        float top = (four ? FOUR_TOP : TILE_TOP) + row * (height + (four ? FOUR_GAP : TILE_GAP));
        return new float[]{left, top, left + TILE_WIDTH, top + height};
    }

    /**
     * The wide button on the device controls page: "Use trackpad" when connected, otherwise Connect,
     * Cancel or Choose device. Right of the Bluetooth button, below the status line, clear of the toolbar (ends
     * y=130). 56 px tall, the same as the round Bluetooth button. Between Bluetooth and Guide, centred.
     */
    static final int RESUME_PAD = 10;
    /**
     * The Bluetooth on/off button on the device controls page. A round button (Bluetooth symbol with a
     * short status word under it, inside) left of the wide button, on one row below the status line (baseline
     * 148). Its turn-off confirmation is a second tap on this same button.
     */
    static final int RADIO = 11;
    // The row sits 40 px lower (in every state) to make room for Disconnect above it.
    // The row is centred: Bluetooth (left), the wide button (140 px, was 166) and Guide (right), 14 px apart.
    private static final float[] RADIO_RECT = {66f, 204f, 126f, 264f};
    private static final float[] RESUME_PAD_RECT = {138f, 204f, 278f, 264f};
    /** The round Bluetooth button as drawn: centre and radius (inside RADIO_RECT), 14 px from the wide button. */
    static final float RADIO_CX = 96f, RADIO_CY = 234f, RADIO_RADIUS = 28f;
    /**
     * Guide on the button row, right of the wide button: the guide book with "Guide" under it, no outline,
     * laid out like the round Bluetooth button (same centre height and size), 14 px from the wide button.
     */
    // Guide has no outline, so the 14 px gap is measured to its word (about 33 px wide at 12 px bold):
    // it sat 26 px from the wide button while Bluetooth sat 14 px away. The wide button, Disconnect and the status line
    // stay on the screen's centre line.
    static final float GUIDE_HALF = 16.5f, ROW_GAP = 14f;
    static final float GUIDE_CX = 278f + ROW_GAP + GUIDE_HALF;  // 308.5
    private static final float[] GUIDE_RECT = {279f, 204f, 339f, 264f};
    /** First baseline of the hint or explanation under the button row. */
    static final float MESSAGE_BASELINE = 292f;
    /**
     * The round Bluetooth button when there is no wide button. Then Bluetooth and Guide are drawn as a
     * centred pair, 14 px apart (centres RADIO_PAIR_CX and GUIDE_PAIR_CX). Their targets lie inside the wide button's
     * area and are checked first; the controller maps a tap there to the pair or the wide button according to what
     * was drawn (the only overlapping targets).
     */
    static final int RADIO_ALONE = 12, GUIDE_ALONE = 14;
    // The pair's gap is measured to Guide's word too (it was 26 px), and the pair stays centred.
    static final float GUIDE_PAIR_CX = 243f, RADIO_PAIR_CX = GUIDE_PAIR_CX - GUIDE_HALF - ROW_GAP - 28f;  // 184.5
    private static final float[] RADIO_ALONE_RECT = {154.5f, 204f, 213f, 264f};
    private static final float[] GUIDE_ALONE_RECT = {213f, 204f, 273f, 264f};
    /**
     * "Disconnect", centred under the status line (baseline 148) and above the button row, shown only while a
     * device is connected (the same action as Disconnect in the device list). As wide as the wide button and
     * exactly above it, 13 px from the status baseline and from the row (drawn 161..193).
     */
    static final int DISCONNECT = 13;
    private static final float[] DISCONNECT_RECT = {138f, 159f, 278f, 195f};

    /** Vertical inset between a hit rectangle and its drawn control, so neighbours show a gap. */
    static final float VISUAL_INSET = 2f;

    // Main page rows (left, top, right, bottom).
    // Settings is a 40x40 icon target left of the host selector. Guide moved to the button row, so the selector
    // reaches 366 (where Guide was); Settings + selector stay centred (50..366).
    private static final float[] SETTINGS_RECT = {50f, 90f, 90f, 130f};
    private static final float[] SELECTOR_RECT = {94f, 90f, 366f, 130f};

    // Five 37px rows (33px buttons, 4px apart) still end above the footer divider (y=321).
    static final float ROW_TOP = 134f, ROW_PITCH = 37f, ROW_LEFT = 72f, ROW_RIGHT = 334f;
    /** Holding a device row this long opens its menu, delivered as ROW_MENU_BASE + row. */
    static final int ROW_MENU_BASE = 200;
    static final long LONG_PRESS_MS = 550L;
    /** Scroll-position rail, right of the rows. */
    static final float RAIL_X = 344f, RAIL_TOP = 134f, RAIL_BOTTOM = 322f, RAIL_WIDTH = 4f;
    /**
     * Connect/Disconnect/Cancel/Set up, centred; clear of the exit control (ends y=84). The list has no Back of its
     * own: the Pod's top-left chevron is its Back (actionAt maps it to PICKER_BACK while a list is open).
     */
    private static final float[] PICKER_PRIMARY_RECT = {138f, 88f, 278f, 128f};
    private static final float[] REFRESH_RECT = {300f, 88f, 340f, 128f};
    private static final float[] PREVIOUS_RECT = {84f, 328f, 146f, 364f};
    private static final float[] PICKER_PAIR_RECT = {150f, 328f, 266f, 364f};
    private static final float[] NEXT_RECT = {270f, 328f, 332f, 364f};

    private BluetoothMouseLayout() {}

    static boolean insideSafeCircle(float x, float y) {
        return Float.isFinite(x) && Float.isFinite(y)
                && Math.hypot(x - CENTER, y - CENTER) <= SAFE_RADIUS;
    }

    static int clampRows(int rowCount) { return Math.max(0, Math.min(MAX_ROWS, rowCount)); }

    /**
     * Connected-view finger area includes the status artwork. Back, Settings and Guide own their
     * targets. Only meaningful while connectedPad is true.
     */
    static boolean padHit(float x, float y) {
        return insideSafeCircle(x, y)
                && RemoteControlsLayout.actionAt(RemoteControlsLayout.BLUETOOTH_PAGE, x, y)
                != RemoteControlsLayout.MENU && connectedToolAt(x, y) == 0;
    }
    private static int connectedToolAt(float x, float y) {
        if (Math.hypot(x - CONNECTED_SETTINGS_X, y - CONNECTED_SETTINGS_Y) <= CONNECTED_TOOL_RADIUS) return SETTINGS;
        // Keep Guide's hit area with its icon when the dropdown moves.
        if (x >= CONNECTED_GUIDE_X - 40f && x < CONNECTED_GUIDE_X + 40f
                && y >= CONNECTED_GUIDE_Y - 20f && y < CONNECTED_GUIDE_Y + 20f) return GUIDE;
        if (contains(MODE_RECT, x, y)) return MODE;
        return 0;
    }

    /** The mode name's target on the trackpad screen {left, top, right, bottom}. */
    static float[] modeRect() { return MODE_RECT.clone(); }

    /** Hit rectangle {left, top, right, bottom} for an action, or null if it is not shown in that mode. */
    static float[] rect(boolean pickerOpen, int action) {
        if (pickerOpen) {
            if (action >= ROW_BASE && action < ROW_BASE + MAX_ROWS) {
                float top = ROW_TOP + (action - ROW_BASE) * ROW_PITCH;
                return new float[]{ROW_LEFT, top, ROW_RIGHT, top + ROW_PITCH};
            }
            switch (action) {
                case PRIMARY: return PICKER_PRIMARY_RECT.clone();
                case REFRESH: return REFRESH_RECT.clone();
                case PREVIOUS: return PREVIOUS_RECT.clone();
                case NEXT: return NEXT_RECT.clone();
                case PAIR: return PICKER_PAIR_RECT.clone();
                default: return null;
            }
        }
        switch (action) {
            case SELECTOR: return SELECTOR_RECT.clone();
            case SETTINGS: return SETTINGS_RECT.clone();
            case GUIDE: return GUIDE_RECT.clone();
            case RESUME_PAD: return RESUME_PAD_RECT.clone();
            case RADIO: return RADIO_RECT.clone();
            case RADIO_ALONE: return RADIO_ALONE_RECT.clone();
            case GUIDE_ALONE: return GUIDE_ALONE_RECT.clone();
            case DISCONNECT: return DISCONNECT_RECT.clone();
            default: return null;
        }
    }

    /** Drawn bounds: the hit rectangle inset vertically, so adjacent controls never touch. */
    static float[] visual(boolean pickerOpen, int action) {
        float[] r = rect(pickerOpen, action);
        if (r == null) return null;
        float inset = pickerOpen && action >= ROW_BASE && action < ROW_BASE + MAX_ROWS
                ? 2f : VISUAL_INSET;
        r[1] += inset;
        r[3] -= inset;
        return r;
    }

    /** Returns an action constant, or 0 for no action. rowCount is capped to 0..5. */
    static int actionAt(boolean connectedPad, boolean pickerOpen, int rowCount, float x, float y) {
        if (RemoteControlsLayout.actionAt(RemoteControlsLayout.BLUETOOTH_PAGE, x, y) == RemoteControlsLayout.MENU
                && (connectedPad || pickerOpen)) return connectedPad ? SELECTOR : PICKER_BACK;
        if (connectedPad) return insideSafeCircle(x,y) ? connectedToolAt(x,y) : 0;
        return actionAt(pickerOpen, rowCount, x, y);
    }

    static int actionAt(boolean pickerOpen, int rowCount, float x, float y) {
        if (!insideSafeCircle(x, y)) return 0;
        if (pickerOpen && modeGrid(rowCount)) {
            // The mode grid: its tiles only. No Back of its own; the Pod's top-left chevron is Back
            // here (actionAt above maps it to PICKER_BACK while a list is open).
            int tiles = listRows(rowCount);
            for (int i = 0; i < tiles; i++) if (contains(modeTile(i, tiles), x, y)) return ROW_BASE + i;
            return 0;
        }
        if (pickerOpen) {
            if (grouped(rowCount) && contains(GROUP_RECT, x, y)) return GROUP_MENU;
            int rows = listRows(rowCount);
            for (int i = 0; i < rows; i++) if (contains(rect(true, ROW_BASE + i), x, y)) return ROW_BASE + i;
            int[] fixed = {PRIMARY, REFRESH, PREVIOUS, NEXT, PAIR};
            for (int action : fixed) if (contains(rect(true, action), x, y)) return action;
            return 0;
        }
        // The pair targets (RADIO_ALONE, GUIDE_ALONE) before RESUME_PAD, which contains them.
        int[] fixed = {SELECTOR, SETTINGS, DISCONNECT, RADIO, GUIDE, RADIO_ALONE, GUIDE_ALONE, RESUME_PAD};
        for (int action : fixed) if (contains(rect(false, action), x, y)) return action;
        return 0;
    }

    /**
     * Every action the Pod screen can send for this page. The app checks a delivered tap against this list; 
     * added MODE to the hit test but not to that check, so the mode name did nothing on the Pod. Rows count only while
     * the device or mode list is open ({@code rows} as the app last sent them).
     */
    static boolean deliverable(int action, boolean pickerOpen, int rows) {
        if (action >= SELECTOR && action <= REFRESH) return true;
        switch (action) {
            case RESUME_PAD: case RADIO: case RADIO_ALONE: case DISCONNECT: case GUIDE_ALONE: case MODE: return true;
            case GROUP_MENU: return pickerOpen && grouped(rows);
            default:
                int count = listRows(rows);  // Grid tiles count as rows
                return pickerOpen && (action >= ROW_BASE && action < ROW_BASE + count
                        || action >= ROW_MENU_BASE && action < ROW_MENU_BASE + count);
        }
    }

    private static boolean contains(float[] r, float x, float y) {
        return r != null && x >= r[0] && x < r[2] && y >= r[1] && y < r[3];
    }
}
