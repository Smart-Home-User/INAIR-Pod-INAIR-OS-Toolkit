package app.inairos.toolkit;

/** Custom injected input only. Never selects or redirects INAIR's native cursor. */
final class CustomInputTargetPolicy {
    /**
     * liveFocused is the verified top/input-focused display, or -1 if unavailable.
     * Never pass ActivityTaskManager's focused root-task display: it can be stale
     * while another INAIR display owns the actual focused window.
     */
    static int rank(int id, String name, boolean on, boolean visibleTask, int liveFocused) {
        if (id <= 2 || name == null) return -1;
        if (InairDisplaySurface.isApp(name) && on) {
            // Live display focus is positive evidence even if task metadata lags.
            if (id == liveFocused) return 300;
            return visibleTask ? 200 : -1;
        }
        if (InairDisplaySurface.isLauncher(name)) {
            // Genuine live Home focus preserves INAIR's known OFF override.
            if (id == liveFocused) return 350;
            return on ? 100 : -1;
        }
        // A visible keyboard may host feedback, but not injected app gestures.
        // Physical outputs, the Pod, assistant and other auxiliary layers are out.
        return -1;
    }

    /** resolvedTargetId must come from a currently eligible ranked selection. */
    static boolean isCurrentTarget(int gestureTargetId, int resolvedTargetId, int liveFocused) {
        // Do not retarget a contact in flight; its owner must cancel on a change.
        // Known auxiliary focus also cancels; only unknown focus may use fallback.
        return gestureTargetId > 2 && gestureTargetId == resolvedTargetId
                && (liveFocused < 0 || liveFocused == gestureTargetId);
    }
}
