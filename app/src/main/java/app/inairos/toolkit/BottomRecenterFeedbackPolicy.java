package app.inairos.toolkit;

/** Feedback ownership only; never arms or commits the scene shortcut. */
final class BottomRecenterFeedbackPolicy {
    private BottomRecenterFeedbackPolicy() { }

    static String progressKey(int step) { return "recenter_progress_" + step; }

    static boolean isProgress(String key) {
        return key != null && key.length() == "recenter_progress_0".length()
                && key.startsWith("recenter_progress_")
                && key.charAt(key.length() - 1) >= '0'
                && key.charAt(key.length() - 1) <= '3';
    }

    static boolean isHeld(String key) {
        return ControllerFeedbackAssets.RECENTER_LIFT.equals(key) || isProgress(key);
    }

    static boolean current(String key, boolean holding, boolean armed) {
        return ControllerFeedbackAssets.RECENTER_LIFT.equals(key) ? armed
                : isProgress(key) && holding;
    }

    static boolean retrySnapshotGap(String key, String stage, boolean physicallyHeld) {
        return isHeld(key) && physicallyHeld && "SNAPSHOT_STALE".equals(stage);
    }
}
