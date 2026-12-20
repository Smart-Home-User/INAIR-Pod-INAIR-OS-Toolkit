package app.inairos.toolkit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.util.Log;

import androidx.core.content.ContextCompat;

import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Protected system events received by the real app, never a headless app_process. */
final class WidgetWakeRelay {
    private final Context context;
    private final BooleanSupplier enabled;
    private final IntConsumer output;
    private boolean registered;
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context unused, Intent intent) {
            if (intent == null || !registered || !enabled.getAsBoolean()) return;
            String action = intent.getAction();
            int event = Intent.ACTION_SCREEN_OFF.equals(action) ? PodWidgetWakeMonitor.EVENT_SLEEP
                    : Intent.ACTION_SCREEN_ON.equals(action) ? PodWidgetWakeMonitor.EVENT_WAKE
                    : Intent.ACTION_USER_PRESENT.equals(action) ? PodWidgetWakeMonitor.EVENT_UNLOCK : -1;
            if (event >= 0) output.accept(event);
        }
    };

    WidgetWakeRelay(Context context, BooleanSupplier enabled, IntConsumer output) {
        this.context = context;
        this.enabled = enabled;
        this.output = output;
    }

    void start() {
        if (registered) return;
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        try {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
            registered = true;
        } catch (RuntimeException failure) { Log.w("INAIRWidgetWake", "Could not register protected app wake relay"); }
    }

    void close() {
        if (!registered) return;
        try { context.unregisterReceiver(receiver); } catch (RuntimeException ignored) {}
        registered = false;
    }
}
