package app.inairos.toolkit;

/**
 * Hit regions match the app-rendered editor; helper never dispatches widget intents.
 * Modes: 0 the widget, 1 resize by value (− / +), 2 the remove question, 3 the Menu,
 * 4 resize with handles (the helper draws and drags those; see {@link AndroidWidgetResize}).
 */
final class AndroidWidgetControls {
    static final int MENU = 27, BACK = 28, NARROWER = 29, WIDER = 30, SHORTER = 31, TALLER = 32,
            REMOVE_ASK = 33, REMOVE = 34, MENU_VALUE = 39, MENU_HANDLES = 40, EXIT = 41,
            RESIZE_BEGIN = 42, RESIZE_END = 43, RESIZE_CANCEL = 44,
            /** Cancel under the waiting hint (PodEmptyFace.cancelHit); the app ignores it unless setup is waiting. */
            SETUP_CANCEL = 2120;  // Not 45: that is the Sound Meter's weighting button
    static final int MODE_WIDGET = 0, MODE_VALUE = 1, MODE_REMOVE = 2, MODE_MENU = 3, MODE_HANDLES = 4;

    /** Menu buttons, top to bottom: Resize by value, Resize with handles, Remove widget. */
    static final float MENU_LEFT = 98, MENU_RIGHT = 318, MENU_HEIGHT = 46;
    static final float[] MENU_TOPS = {132, 190, 248};
    /** Resize by value: the width and height − / + rows. */
    static final float VALUE_LEFT = 78, VALUE_RIGHT = 338, WIDTH_TOP = 144, HEIGHT_TOP = 224, VALUE_HEIGHT = 46;

    static int actionAt(int mode, float x, float y) {
        return actionAt(mode, x, y, false);
    }

    /**
     * @param emptyPage no widget is set up, so the page is the "+ Add widget" page: the Cancel pill's place under the
     *     waiting hint answers SETUP_CANCEL (the app treats it as a page tap when nothing waits, as before)
     */
    static int actionAt(int mode, float x, float y, boolean emptyPage) {
        if (Math.hypot(x - 96, y - 54) < 30)
            return mode == MODE_WIDGET ? MENU : BACK;
        if (mode == MODE_REMOVE) {
            if (y >= 239 && y <= 293 && x >= 78 && x <= 338)
                return x < 208 ? MENU : REMOVE;
            return 0;
        }
        if (mode == MODE_VALUE) {
            if (x >= VALUE_LEFT && x <= VALUE_RIGHT) {
                if (y >= WIDTH_TOP && y <= WIDTH_TOP + VALUE_HEIGHT) return x < 208 ? NARROWER : WIDER;
                if (y >= HEIGHT_TOP && y <= HEIGHT_TOP + VALUE_HEIGHT) return x < 208 ? SHORTER : TALLER;
            }
            return 0;
        }
        if (mode == MODE_MENU) {
            if (x < MENU_LEFT || x > MENU_RIGHT) return 0;
            int[] actions = {MENU_VALUE, MENU_HANDLES, REMOVE_ASK};
            for (int i = 0; i < MENU_TOPS.length; i++)
                if (y >= MENU_TOPS[i] && y <= MENU_TOPS[i] + MENU_HEIGHT) return actions[i];
            return 0;
        }
        if (mode == MODE_HANDLES) return 0;
        if (emptyPage && PodEmptyFace.cancelHit(x, y)) return SETUP_CANCEL;
        return x >= 78 && x <= 338 && y >= 100 && y <= 320 ? 26 : 0;
    }

    /**
     * The next screen after an action, shared by the app and the Pod helper so both agree.
     * Back from a Menu choice returns to the Menu; Back from the Menu returns to the widget.
     */
    static int nextMode(int mode, int action) {
        return switch (action) {
            case MENU -> mode == MODE_WIDGET || mode == MODE_REMOVE ? MODE_MENU : mode;
            case BACK -> mode == MODE_VALUE || mode == MODE_REMOVE || mode == MODE_HANDLES ? MODE_MENU : MODE_WIDGET;
            case MENU_VALUE -> mode == MODE_MENU ? MODE_VALUE : mode;
            case MENU_HANDLES -> mode == MODE_MENU ? MODE_HANDLES : mode;
            case REMOVE_ASK -> mode == MODE_MENU ? MODE_REMOVE : mode;
            case REMOVE -> mode == MODE_REMOVE ? MODE_WIDGET : mode;
            case EXIT -> MODE_WIDGET;
            default -> mode;
        };
    }

    static boolean isAction(int action) {
        return action >= MENU && action <= REMOVE || action >= MENU_VALUE && action <= RESIZE_CANCEL || action == SETUP_CANCEL;
    }
}
