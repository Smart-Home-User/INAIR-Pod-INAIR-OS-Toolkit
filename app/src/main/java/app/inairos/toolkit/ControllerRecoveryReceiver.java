package app.inairos.toolkit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** Shell/root-only recovery when INAIR refuses activities without an external display. */
public final class ControllerRecoveryReceiver extends BroadcastReceiver {
    static final String START_FROM_SHORTCUT = "app.inairos.toolkit.START_FROM_HARDWARE_SHORTCUT";
    @Override public void onReceive(Context context, Intent intent) {
        if (intent != null && START_FROM_SHORTCUT.equals(intent.getAction())) {
            if (!StandbyShortcutSettings.enabled(context) || AppPreferences.isControllerRequested(context)) return;
            try {
                ControlOverlayService.startControllerNative(context);
                android.widget.Toast.makeText(context, "Starting Toolkit service…", android.widget.Toast.LENGTH_SHORT).show();
                Log.i("INAIRRecovery", "Explicit hardware shortcut requested start");
            } catch (RuntimeException failure) {
                AppPreferences.setControllerRequested(context, false);
                Log.e("INAIRRecovery", "Hardware shortcut start failed", failure);
                android.widget.Toast.makeText(context,
                        "Android blocked Toolkit from starting. Open Toolkit and press Start service.",
                        android.widget.Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (!AppPreferences.isControllerRequested(context)) {
            Log.i("INAIRRecovery", "Background recovery ignored: explicitly stopped");
            return;
        }
        try {
            ControlOverlayService.recoverController(context);
            Log.i("INAIRRecovery", "Background controller recovery requested");
        } catch (RuntimeException failure) {
            Log.e("INAIRRecovery", "Background controller recovery failed", failure);
        }
    }
}
