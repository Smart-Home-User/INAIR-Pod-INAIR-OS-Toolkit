package app.inairos.toolkit;
final class ShortcutReleaseHint {
    static boolean shortTap(long downAt, long now) { return now >= downAt && now - downAt <= 350; }
    static int mask(boolean touch, boolean volume) { return (touch ? 1 : 0) | (volume ? 2 : 0); }
    static String text(int mask) {
        return switch (mask) {
            case 1 -> "Lift your finger from the screen";
            case 2 -> "Release the Volume button";
            case 3 -> "Lift finger and release Volume";
            default -> "";
        };
    }
    static String key(String action, int mask) { return "release_" + action + "_" + mask; }
    static boolean ownsFeedback(String key) {
        return key != null && (key.startsWith("release_")
                || key.startsWith("hold_progress_") || key.startsWith("start_progress_")
                || EdgeHoldFeedbackPolicy.isProgress(key));
    }

    /** Feedback only: no deadline and no change to when the input action commits. */
    static final class State {
        private String action = "";
        private int mask;

        boolean update(String nextAction, int nextMask) {
            if (nextAction == null || nextAction.isEmpty() || nextMask < 1 || nextMask > 3) {
                nextAction = "";
                nextMask = 0;
            }
            boolean changed = !action.equals(nextAction) || mask != nextMask;
            action = nextAction;
            mask = nextMask;
            return changed;
        }

        boolean active() { return mask != 0; }
        String action() { return action; }
        int mask() { return mask; }
    }
}
