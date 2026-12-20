package app.inairos.toolkit;

/** Shared rendering/ownership policy for optional top and remapped bottom holds. */
final class EdgeHoldFeedbackPolicy {
    static final String BOTTOM_LIFT = "edge_bottom_lift";
    static final String TOP_LIFT = "edge_top_lift";
    static final String LEFT_LIFT = "edge_left_lift";
    static final String RIGHT_LIFT = "edge_right_lift";

    private EdgeHoldFeedbackPolicy() { }

    static String progressKey(boolean top, int step) {
        return (top ? "edge_top_progress_" : "edge_bottom_progress_") + step;
    }

    static String sideProgressKey(boolean right, int step) {
        return (right ? "edge_right_progress_" : "edge_left_progress_") + step;
    }

    static boolean isTop(String key) {
        return TOP_LIFT.equals(key) || isEdgeProgress(key, true);
    }

    static boolean isBottom(String key) {
        return BOTTOM_LIFT.equals(key) || isEdgeProgress(key, false)
                || BottomRecenterFeedbackPolicy.isHeld(key);
    }

    static boolean isSide(String key, boolean right) {
        return (right ? RIGHT_LIFT : LEFT_LIFT).equals(key)
                || isEdgeProgress(key, right ? "edge_right_progress_" : "edge_left_progress_");
    }

    static boolean isHeld(String key) {
        return isTop(key) || isBottom(key) || isSide(key, false) || isSide(key, true);
    }

    static boolean isProgress(String key) {
        return BottomRecenterFeedbackPolicy.isProgress(key)
                || isEdgeProgress(key, true) || isEdgeProgress(key, false)
                || isEdgeProgress(key, "edge_left_progress_")
                || isEdgeProgress(key, "edge_right_progress_");
    }

    private static boolean isEdgeProgress(String key, boolean top) {
        return isEdgeProgress(key, top ? "edge_top_progress_" : "edge_bottom_progress_");
    }

    private static boolean isEdgeProgress(String key, String prefix) {
        return key != null && key.length() == prefix.length() + 1
                && key.startsWith(prefix) && key.charAt(prefix.length()) >= '0'
                && key.charAt(prefix.length()) <= '3';
    }

    static boolean current(String key, boolean holding, boolean armed) {
        return TOP_LIFT.equals(key) || BOTTOM_LIFT.equals(key)
                || LEFT_LIFT.equals(key) || RIGHT_LIFT.equals(key)
                || ControllerFeedbackAssets.RECENTER_LIFT.equals(key) ? armed
                : isProgress(key) && holding;
    }

    static boolean retrySnapshotGap(String key, String stage, boolean physicallyHeld) {
        return isHeld(key) && physicallyHeld && "SNAPSHOT_STALE".equals(stage);
    }
}
