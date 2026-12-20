package app.inairos.toolkit;

import java.util.Map;

/** Apply Toolkit's saved layout on launch or a preference change, not on return. */
final class OwnWindowLayoutPolicy {
    private static final long RECREATE_GUARD_MS = 10_000L;
    private int lastTask = -1;
    private int lastDesired = -1;
    private long lastArmedAt = Long.MIN_VALUE;

    /** {@link #ownWindowRule}: this window keeps whatever shape it has. */
    static final int SKIP = Integer.MIN_VALUE;

    /** The app drawer's window. */
    static boolean isDrawerWindow(String packageName, String componentName) {
        if (packageName == null || packageName.isBlank() || componentName == null) return false;
        return componentName.equals(packageName + "/.AppDrawerActivity")
                || componentName.equals(packageName + "/" + packageName + ".AppDrawerActivity");
    }

    /** The shape a new window of our own app should get: the main window follows Toolkit's row
     *  in App window layouts, the app drawer its own Window setting, and every other page
     *  (Settings subpages) keeps what it has. Below 0 means INAIR's default. */
    static int ownWindowRule(String packageName, String componentName, int mainRule, int drawerRule) {
        if (isMainWindow(packageName, componentName)) return mainRule;
        if (isDrawerWindow(packageName, componentName)) return drawerRule;
        return SKIP;
    }

    static boolean isMainWindow(String packageName, String componentName) {
        if (packageName == null || packageName.isBlank() || componentName == null) return false;
        return componentName.equals(packageName + "/.MainActivity")
                || componentName.equals(packageName + "/" + packageName + ".MainActivity");
    }

    static boolean changed(boolean initialized, int currentDefault,
            Map<String, Integer> currentRules, int nextDefault,
            Map<String, Integer> nextRules) {
        return !initialized || currentDefault != nextDefault
                || !currentRules.equals(nextRules);
    }

    static boolean armAfterPreferencePush(boolean initialized, int previous, int next) {
        return !initialized || previous != next;
    }

    boolean arm(int taskId, int desired, int current, long now) {
        return arm(taskId, desired, current, now, false);
    }

    boolean arm(int taskId, int desired, int current, long now, boolean verifiedReturn) {
        if (taskId < 0 || desired < DisplayModePanel.LAYOUT_PORTRAIT
                || desired > DisplayModePanel.LAYOUT_WIDE || current == desired) return false;
        if (!verifiedReturn && taskId == lastTask && desired == lastDesired
                && now >= lastArmedAt && now - lastArmedAt < RECREATE_GUARD_MS) return false;
        lastTask = taskId;
        lastDesired = desired;
        lastArmedAt = now;
        return true;
    }
}
