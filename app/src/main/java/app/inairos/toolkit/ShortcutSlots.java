package app.inairos.toolkit;

/** A shortcut slot combines a window mode (low bit) and the verified display format. */
final class ShortcutSlots {
    static final int INHERIT = -2;
    static final int DRAW = ExternalShortcutPolicy.COUNT;
    static boolean drawRelay(int source, int action) {
        return source == DRAW && action == AppPreferences.ShortcutAction.VOICE_COMMANDS.code;
    }
    static final int TO_2D = 30, TO_3D = 31, TOGGLE = 32;
    static final int[] ALL = {0, 1, 2, 3};
    private ShortcutSlots() {}
    static boolean fresh(long sent, long now) {
        return sent >= 0 && now >= sent && now - sent <= 1200L;
    }
    static boolean current(int expected, long revision, int active, long live) {
        return valid(expected) && expected == active && revision >= 0 && revision == live;
    }
    static boolean valid(int slot) { return slot >= 0 && slot < 4; }
    static int window(int slot) { return valid(slot) ? slot & 1 : ExternalShortcutPolicy.UNKNOWN; }
    static int resolve(int window, Boolean stereo) {
        return ExternalShortcutPolicy.validMode(window) && stereo != null
                ? window + (stereo ? 2 : 0) : ExternalShortcutPolicy.UNKNOWN;
    }
    static String title(int slot) {
        return (window(slot)==1 ? "Single-window" : "Multi-window") + (slot >= 2 ? " · 3D" : " · 2D");
    }
    static final String ALL_LABEL = "Both window modes · 2D & 3D";
    static String applies(int slot, boolean shared) {
        if (!shared) return title(slot);
        return (window(slot) == 1 ? "Single-window" : "Multi-window") + " · 2D & 3D";
    }
    static boolean displayAction(int action) { return action >= TO_2D && action <= TOGGLE; }
    static boolean allowed(int slot, int action) {
        return valid(slot) && (window(slot) == 0 || !ExternalShortcutPolicy.multiOnly(action))
                && (slot >= 2 ? action != TO_3D : action != TO_2D && action != DrawActions.TOGGLE_AI3D);
    }
    static boolean shareable(int action) {
        return action != TO_3D && action != TO_2D && action != DrawActions.TOGGLE_AI3D;
    }
    static int fallback(int source) {
        if (source == ExternalShortcutPolicy.LONG_HOME) return AppPreferences.HomeAction.INAIR_DEFAULT.code;
        return source == ExternalShortcutPolicy.CENTER_HOME || source == ExternalShortcutPolicy.CENTER_VOLUME
                ? AppPreferences.ShortcutAction.NATIVE_DEFAULT.code : AppPreferences.ShortcutAction.NONE.code;
    }
}
