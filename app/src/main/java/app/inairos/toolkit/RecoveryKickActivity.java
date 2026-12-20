package app.inairos.toolkit;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;

/**
 * Shell/root-only, non-visual recovery trampoline. An explicit activity launch clears
 * ActivityManager's "bad process" latch; a background service launch does not.
 */
public final class RecoveryKickActivity extends Activity {
    private static final String TAG = "INAIRRecovery";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        BootDiagnostics.captureLatestProcessExit(this);
        if (!AppPreferences.isControllerRequested(this)) {
            BootDiagnostics.record(this, "watchdog_ignored", "service was explicitly stopped");
            finish();
            return;
        }
        try {
            ControlOverlayService.recoverController(this);
            BootDiagnostics.record(this, "watchdog_recovery_requested",
                    "persistent helper cleared bad-process state");
        } catch (RuntimeException exception) {
            Log.e(TAG, "Could not hand off to the controller service", exception);
            BootDiagnostics.record(this, "watchdog_recovery_failed",
                    exception.getClass().getSimpleName());
        }
        finish();
    }
}
