package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.UserManager;
import android.provider.Settings;

/** Only boot IDs/flags live here; credentials and widget contents stay in their own stores. */
final class BootRecoveryCoordinator {
    private static final String STORE = "boot_recovery_state";
    private static final int MAX_WIDGET_ATTEMPTS = 3;

    private BootRecoveryCoordinator() {}

    private static SharedPreferences state(Context context) {
        return context.createDeviceProtectedStorageContext()
                .getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    static int boot(Context context) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (RuntimeException unavailable) {
            return -1;
        }
    }

    static boolean unlocked(Context context) {
        UserManager manager = context.getSystemService(UserManager.class);
        return manager != null && manager.isUserUnlocked();
    }

    /**
     * A provider/activity/job can be our first allowed entry after a missed broadcast.
     * Never use a package replacement or first installation as evidence of a reboot.
     * Recording the decision before starting also makes Stop and duplicate unlocks safe.
     */
    static synchronized boolean onProcessAvailable(Context context, boolean bootBroadcast) {
        if (!unlocked(context)) return false;
        int boot = boot(context);
        if (boot < 0) return false;
        SharedPreferences values = state(context);
        boolean enabled = AppPreferences.isStartOnBootEnabled(context);
        boolean restore = BootRestorePolicy.shouldRestore(boot,
                values.getInt("seen_boot", -1), values.getInt("handled_boot", -1),
                enabled, bootBroadcast);
        SharedPreferences.Editor edit = values.edit().putInt("seen_boot", boot);
        if (!enabled) edit.putInt("handled_boot", boot).remove("widget_boot");
        if (restore) {
            edit.putInt("handled_boot", boot).putInt("restore_boot", boot)
                    .putInt("widget_boot", boot).putInt("widget_attempts", 0)
                    .remove("ready_boot");
            if (bootBroadcast) edit.putInt("broadcast_start_boot", boot);
        }
        if (!edit.commit() || !restore) return false;
        AppPreferences.setControllerRequested(context, true);
        AppPreferences.requestNativeFallback(context);
        ShizukuStartFallback.markBootRestore(context);
        BootDiagnostics.markBootRestoreRequested(context);
        BootDiagnostics.record(context, "boot_session_restored",
                bootBroadcast ? "boot broadcast" : "process available; boot restoration pending");
        BootRecoveryJob.schedule(context, 0, true);
        requestControllerStart(context);
        return true;
    }

    /** Receive BOOT_COMPLETED directly, while its startup exemption can still apply. */
    static synchronized void onBootCompleted(Context context) {
        if (!unlocked(context)) return;
        if (onProcessAvailable(context, true)) return;
        int boot = boot(context);
        SharedPreferences values = state(context);
        if (!BootRestorePolicy.shouldRetryBootBroadcast(boot,
                values.getInt("restore_boot", -1), values.getInt("broadcast_start_boot", -1),
                AppPreferences.isControllerRequested(context), AppPreferences.isStartOnBootEnabled(context),
                values.getInt("ready_boot", -1) == boot, ControlOverlayService.isRunning())) return;
        // Do not reinitialize widgets, Shizuku's one-start guard/grace, or scheduled retries.
        // Persist before requesting startup so duplicates cannot flood a rejected start.
        if (!values.edit().putInt("broadcast_start_boot", boot).commit()) return;
        BootDiagnostics.record(context, "boot_broadcast_start_retry",
                "boot_count=" + boot + " early restoration has no running controller");
        requestControllerStart(context);
    }

    /** The optional root script is a launch handoff, never a fabricated boot broadcast. */
    static synchronized void onRootBootKick(Context context) {
        int boot = boot(context);
        if (!RootBootHelperPolicy.eligible(boot,
                RootBootHelperSettings.state(context).getInt("installed_boot", -1),
                unlocked(context) && RootBootHelperSettings.armed(context), unlocked(context))) {
            BootDiagnostics.record(context, "root_boot_kick_ignored", "disabled, locked or installation boot");
            return;
        }
        // Application's passive catch-up may already have claimed this boot and been
        // denied an early FGS start. Do not renew widgets, jobs or Shizuku grace.
        onProcessAvailable(context, false);
        SharedPreferences values = state(context);
        if (!RootBootHelperPolicy.retry(boot, values.getInt("restore_boot", -1),
                values.getInt("root_kick_boot", -1), AppPreferences.isControllerRequested(context),
                values.getInt("ready_boot", -1) == boot, ControlOverlayService.isRunning())) return;
        if (!values.edit().putInt("root_kick_boot", boot).commit()) return;
        BootDiagnostics.record(context, "root_boot_kick_requested", "boot_count=" + boot);
        requestControllerStart(context);
    }

    private static void requestControllerStart(Context context) {
        try {
            ControlOverlayService.restoreAfterBoot(context);
            BootDiagnostics.record(context, "boot_restore_requested", "Awaiting service and input readiness");
        } catch (RuntimeException rejected) {
            BootDiagnostics.record(context, "boot_restore_rejected", rejected.getClass().getSimpleName());
        }
    }

    static synchronized void startupSettingChanged(Context context, boolean enabled) {
        int boot = boot(context);
        if (boot >= 0) state(context).edit().putInt("seen_boot", boot)
                .putInt("handled_boot", boot).remove("widget_boot")
                .remove("restore_boot").remove("ready_boot").commit();
        if (!enabled) BootRecoveryJob.cancel(context);
    }

    static synchronized void stopped(Context context) {
        int boot = boot(context);
        if (boot >= 0) state(context).edit().putInt("seen_boot", boot)
                .putInt("handled_boot", boot).remove("widget_boot")
                .remove("restore_boot").remove("ready_boot").commit();
    }

    // Mark only this boot. Do not cancel controller recovery, widget startup or future hot-plug events.
    static synchronized void skipDisplayStartup(Context context) {
        if (android.os.SystemClock.elapsedRealtime() >= ConnectAutomation.BOOT_RUN_WINDOW_MS) return;
        int current = boot(context);
        if (current < 0) return;
        SharedPreferences values = state(context);
        if (values.getInt("skip_display_boot", -1) != current)
            values.edit().putInt("skip_display_boot", current).apply();
    }

    static synchronized boolean automaticDisplayStart(Context context, int current) {
        SharedPreferences values = state(context);
        return BootRestorePolicy.automaticDisplayStart(current, values.getInt("restore_boot", -1),
                values.getInt("skip_display_boot", -1), AppPreferences.isControllerRequested(context),
                AppPreferences.isStartOnBootEnabled(context));
    }

    static boolean awaitingReadiness(Context context) {
        int boot = boot(context);
        SharedPreferences values = state(context);
        return boot >= 0 && values.getInt("restore_boot", -1) == boot
                && values.getInt("ready_boot", -1) != boot;
    }

    static void ready(Context context) {
        SharedPreferences values = state(context);
        if (values.getInt("restore_boot", -1) < 0) return;
        int boot = boot(context);
        if (boot >= 0 && values.getInt("restore_boot", -1) == boot
                && values.getInt("ready_boot", -1) != boot) {
            values.edit().putInt("ready_boot", boot).apply();
        }
    }

    static boolean hasPendingWidgets(Context context) {
        if(!WidgetStartupPolicy.privilegedWidgets(WidgetStartup.method(context)))return false;
        int pendingBoot = state(context).getInt("widget_boot", -1);
        return pendingBoot >= 0 && pendingBoot == boot(context);
    }

    static BootRestorePolicy.WidgetAction widgetAction(Context context, boolean external,
            boolean inputReady) {
        if (!hasPendingWidgets(context)) return BootRestorePolicy.WidgetAction.NONE;
        return BootRestorePolicy.widgetAction(boot(context), state(context).getInt("widget_boot", -1),
                AppPreferences.isControllerRequested(context), AppPreferences.isStartOnBootEnabled(context),
                AppPreferences.isWidgetDeckEnabled(context), AppPreferences.getEnabledWidgetPageIds(context).length > 0,
                external, inputReady);
    }

    static synchronized boolean claimWidgetAttempt(Context context) {
        SharedPreferences values = state(context);
        int boot = boot(context);
        int attempts = values.getInt("widget_attempts", 0);
        if (boot < 0 || values.getInt("widget_boot", -1) != boot || attempts >= MAX_WIDGET_ATTEMPTS) return false;
        return values.edit().putInt("widget_attempts", attempts + 1).commit();
    }

    static synchronized void finishWidgetRestore(Context context, String reason) {
        SharedPreferences values = state(context);
        int boot = boot(context);
        if (boot < 0 || values.getInt("widget_boot", -1) != boot) return;
        if (values.edit().remove("widget_boot").commit()) {
            BootDiagnostics.record(context, "boot_widgets_finished", reason);
        }
    }
}
