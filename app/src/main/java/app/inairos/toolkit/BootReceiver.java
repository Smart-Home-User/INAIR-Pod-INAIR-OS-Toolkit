package app.inairos.toolkit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public final class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "INAIRBoot";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_USER_UNLOCKED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) return;
        BootDiagnostics.captureLatestProcessExit(context);
        BootDiagnostics.record(context, "boot_broadcast", String.valueOf(action));
        boolean packageReplaced = Intent.ACTION_MY_PACKAGE_REPLACED.equals(action);
        if (!packageReplaced) {
            if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
                BootRecoveryCoordinator.onBootCompleted(context);
            } else {
                BootRecoveryCoordinator.onProcessAvailable(context, false);
            }
            return;
        }
        BootRecoveryCoordinator.skipDisplayStartup(context);
        WidgetPageResumeStore.prepare(context);
        BootRecoveryCoordinator.onProcessAvailable(context, false);
        boolean controllerWasRunning = AppPreferences.isControllerRequested(context);
        // A reboot or package replacement may leave a daemon helper from the previous
        // app process alive. Reattach safely in Native rather than adopting Custom mode.
        AppPreferences.requestNativeFallback(context);
        // Start-on-boot controls reboots only. Replacing an APK must reconnect a service
        // that was already running even when automatic startup is disabled.
        if (!controllerWasRunning) {
            Log.i(TAG, "Package update leaves explicitly stopped controls stopped");
            BootDiagnostics.record(context, "boot_restore_skipped", "controller not requested during package update");
            return;
        }
        AppPreferences.setControllerRequested(context, true);
        // Arm before requesting startup, including when firmware silently rejects it.
        BootRecoveryJob.schedule(context, 0, false);
        try {
            ControlOverlayService.restoreAfterBoot(context);
            Log.i(TAG, "Requested gesture-controller boot restore");
            BootDiagnostics.record(context, "boot_restore_requested", String.valueOf(action));
        } catch (RuntimeException exception) {
            Log.e(TAG, "Android did not allow gesture-controller boot restore", exception);
            BootDiagnostics.record(context, "boot_restore_rejected",
                    exception.getClass().getSimpleName());
        }
    }
}
