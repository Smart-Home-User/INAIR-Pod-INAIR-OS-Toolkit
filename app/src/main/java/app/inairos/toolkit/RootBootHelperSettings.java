package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;

/** Separate, non-secret boot gate. The script never opens the main preference file. */
final class RootBootHelperSettings {
    static final String STORE = "root_boot_helper";

    private RootBootHelperSettings() {}

    static SharedPreferences state(Context context) {
        return context.createDeviceProtectedStorageContext()
                .getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context context) {
        return state(context).getBoolean("enabled", false);
    }

    /**
     * Set by Remove root access when Pod widget startup was on: the Pod's Shizuku & Root page then offers to turn it
     * back on once Root is granted again. Cleared when startup is turned on or its controls are opened. Device-only.
     */
    static boolean startupHint(Context context) {
        return state(context).getBoolean("startup_hint", false);
    }

    static void setStartupHint(Context context, boolean show) {
        state(context).edit().putBoolean("startup_hint", show).apply();  // A hint only: no need to wait for the disk
    }

    static boolean hasChoice(Context context) {
        return state(context).contains("enabled");
    }

    static boolean shouldMaintain(Context context) {
        return BootRecoveryCoordinator.unlocked(context)
                && RootBootHelperPolicy.shouldMaintain(hasChoice(context), enabled(context),
                    AppPreferences.getPrivilegeMode(context) == AppPreferences.PrivilegeMode.ROOT,
                    AppPreferences.wasRootPreviouslyGranted(context),
                    AppPreferences.isStartOnBootEnabled(context));
    }

    static synchronized boolean rememberChoice(Context context) {
        // Record an explicit Enable attempt without arming before installation succeeds.
        return hasChoice(context) || state(context).edit().putBoolean("enabled", false).commit();
    }

    static boolean armed(Context context) {
        return RootBootHelperPolicy.armed(enabled(context),
                AppPreferences.getPrivilegeMode(context) == AppPreferences.PrivilegeMode.ROOT,
                AppPreferences.wasRootPreviouslyGranted(context),
                AppPreferences.isStartOnBootEnabled(context));
    }

    static synchronized void sync(Context context) {
        if (!BootRecoveryCoordinator.unlocked(context)) return;
        SharedPreferences values = state(context);
        boolean armed = armed(context);
        if (values.getBoolean("armed", false) != armed) {
            values.edit().putBoolean("armed", armed).commit();
        }
    }

    static synchronized boolean setEnabled(Context context, boolean enabled) {
        int boot = BootRecoveryCoordinator.boot(context);
        if (enabled && boot < 0) return false;
        boolean armed = RootBootHelperPolicy.armed(enabled,
                AppPreferences.getPrivilegeMode(context) == AppPreferences.PrivilegeMode.ROOT,
                AppPreferences.wasRootPreviouslyGranted(context),
                AppPreferences.isStartOnBootEnabled(context));
        SharedPreferences.Editor edit = state(context).edit()
                .putBoolean("enabled", enabled).putBoolean("armed", armed);
        // Re-enabling intentionally takes effect on the next boot, never immediately.
        if (enabled && !enabled(context)) edit.putInt("installed_boot", boot);
        return edit.commit();
    }
}
