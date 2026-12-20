package app.inairos.toolkit;

/** Pure policy for the two INAIR external window modes and seven remappable inputs. */
final class ExternalShortcutPolicy {
    static final int UNKNOWN = -1;
    static final int MULTI = 0;   // dp_single_window_mode=0
    static final int SINGLE = 1;  // dp_single_window_mode=1
    static final int LONG_HOME = 0;
    static final int CENTER_HOME = 1;
    static final int CENTER_VOLUME = 2;
    static final int BOTTOM_HOLD = 3;
    static final int TOP_HOLD = 4;
    static final int LEFT_HOLD = 5;
    static final int RIGHT_HOLD = 6;
    static final int COUNT = 7;

    private ExternalShortcutPolicy() {}

    static boolean validMode(int mode) { return mode == SINGLE || mode == MULTI; }

    /** Actions offered only in XR multi-window (the two one-way fullscreen actions join these). */
    static boolean multiOnly(int action) {
        return action == AppPreferences.ShortcutAction.RECENTER_VIEW.code
                || action == AppPreferences.ShortcutAction.TOGGLE_APP_FULLSCREEN.code
                || action == AppPreferences.ShortcutAction.MAKE_APP_FULLSCREEN.code
                || action == AppPreferences.ShortcutAction.GO_TO_DESKTOP.code
                || WindowPositionRules.positionAction(action);  // The window positions
    }

    /** The fullscreen actions (the toggle and the two one-way ones). */
    static boolean fullscreenAction(int action) {
        return action == AppPreferences.ShortcutAction.TOGGLE_APP_FULLSCREEN.code
                || action == AppPreferences.ShortcutAction.MAKE_APP_FULLSCREEN.code
                || action == AppPreferences.ShortcutAction.GO_TO_DESKTOP.code;
    }
    static boolean validSource(int source) { return source >= LONG_HOME && source <= RIGHT_HOLD; }
    static String suffix(int mode) { return mode == MULTI ? "_multi" : "_single"; }
    static int safeAction(int mode, int source, int action) {
        if (!validMode(mode) || !validSource(source)) return source == LONG_HOME
                ? AppPreferences.HomeAction.INAIR_DEFAULT.code
                : source <= CENTER_VOLUME ? AppPreferences.ShortcutAction.NATIVE_DEFAULT.code
                : AppPreferences.ShortcutAction.NONE.code;
        if (mode == SINGLE && multiOnly(action))
            return source == CENTER_HOME || source == CENTER_VOLUME
                    ? AppPreferences.ShortcutAction.NATIVE_DEFAULT.code
                    : AppPreferences.ShortcutAction.NONE.code;
        if (source == LONG_HOME) {
            return AppPreferences.HomeAction.fromCode(action).code == action
                    && action != AppPreferences.HomeAction.PREFERRED_WIDGET.code
                    ? action : AppPreferences.HomeAction.INAIR_DEFAULT.code;
        }
        if (source == CENTER_HOME || source == CENTER_VOLUME) {
            boolean valid = AppPreferences.ShortcutAction.fromCode(action).code == action
                    && action != AppPreferences.ShortcutAction.NONE.code
                    && action != AppPreferences.ShortcutAction.PREFERRED_WIDGET.code;
            return valid ? action : AppPreferences.ShortcutAction.NATIVE_DEFAULT.code;
        }
        boolean validEdge = ShortcutSlots.displayAction(action) || action == AppPreferences.ShortcutAction.WINDOW_CONTROLS.code
                || action == AppPreferences.ShortcutAction.GESTURE_CONTROLS.code
                || action == AppPreferences.ShortcutAction.TOGGLE_GESTURES.code
                || action == AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.code
                || action == AppPreferences.ShortcutAction.LAUNCH_APP.code
                || action == AppPreferences.ShortcutAction.APP_DRAWER.code
                || action == AppPreferences.ShortcutAction.NONE.code
                || action == AppPreferences.ShortcutAction.RECENTER_VIEW.code
                || action == AppPreferences.ShortcutAction.RECENTER_CURSOR.code
                || action == AppPreferences.ShortcutAction.TOGGLE_AI3D.code
                || fullscreenAction(action)  // The one-way ones too
                || WindowPositionRules.positionAction(action)
                || action == AppPreferences.ShortcutAction.NATIVE_AIR_MOUSE.code
                || action == AppPreferences.ShortcutAction.RUN_AUTOMATION.code
                || action == AppPreferences.ShortcutAction.SEND_IR.code
                || action == AppPreferences.ShortcutAction.VOICE_COMMANDS.code;
        if (!validEdge) return AppPreferences.ShortcutAction.NONE.code;
        return action;
    }
}
