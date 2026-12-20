package app.inairos.toolkit;

/** Fixed destination; never accepts a package, component, display, or shell string from a caller. */
final class ShizukuReturnLaunch {
    static final String TOOLKIT_PACKAGE = "app.inairos.toolkit";
    static final String MAIN_ACTIVITY = TOOLKIT_PACKAGE + ".MainActivity";
    static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";

    static boolean allowed(int requestedTask, int observedTask, String basePackage,
            String topActivity, String focusedPackage) {
        return requestedTask >= 0 && requestedTask == observedTask
                && TOOLKIT_PACKAGE.equals(basePackage) && MAIN_ACTIVITY.equals(topActivity)
                && SHIZUKU_PACKAGE.equals(focusedPackage);
    }

    /** The app drawer: fixed component, its own task (see the manifest's taskAffinity). */
    static String[] drawerCommand() {
        return new String[]{"/system/bin/am", "start", "-a", "android.intent.action.MAIN",
                "-c", "android.intent.category.LAUNCHER", "-n",
                TOOLKIT_PACKAGE + "/.AppDrawerActivity", "-f", "0x30000000"};
    }

    static String[] command() {
        // No -W, --display, clear-task, force-stop, scale or settings changes.
        return new String[]{"/system/bin/am", "start", "-a", "android.intent.action.MAIN",
                "-c", "android.intent.category.LAUNCHER", "-n",
                TOOLKIT_PACKAGE + "/.MainActivity", "-f", "0x30000000"};
    }
}
