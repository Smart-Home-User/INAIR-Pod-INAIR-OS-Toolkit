package app.inairos.toolkit;

/** Service-only fallback routing; short gesture mappings keep their existing owner. */
final class ServiceShortcutPolicy {
    static boolean serviceOnly(boolean widget, boolean modal, boolean pointerModal,
            boolean custom, boolean customAllowed, boolean nativeMapping, boolean gestureMapping, boolean volumeUp) {
        if (widget || modal || pointerModal) return true;
        if (custom) return false;
        return nativeMapping || gestureMapping && !customAllowed || !volumeUp && !gestureMapping;
    }
    static boolean singleKey(boolean down, boolean up) { return down != up; }
    static boolean hold(int contacts, float x, float y, boolean down, boolean up, boolean valid) {
        return valid && singleKey(down, up) && CenterChordPolicy.canStop(contacts, x, y, true);
    }
}
