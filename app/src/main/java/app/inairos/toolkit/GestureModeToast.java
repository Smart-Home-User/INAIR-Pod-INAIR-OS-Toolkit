package app.inairos.toolkit;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;
import java.util.function.LongSupplier;

/** App-owned OS text Toast: no overlay, activity, custom window or input ownership. */
final class GestureModeToast {
    interface Sink {
        void show(Context context, String text, boolean longer);
        void cancel();
    }
    private final Handler main;
    private final LongSupplier clock;
    private final Sink sink;
    private final GestureTextFeedbackPolicy.Lease lease = new GestureTextFeedbackPolicy.Lease();
    private final Runnable dismiss;

    GestureModeToast() {
        this(new Handler(Looper.getMainLooper()), SystemClock::elapsedRealtime, new Sink() {
            private Toast toast;
            public void show(Context context, String text, boolean longer) {
                toast = Toast.makeText(context, text, longer ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT);
                toast.show();
            }
            public void cancel() { if (toast != null) toast.cancel(); toast = null; }
        });
    }

    GestureModeToast(Handler handler, LongSupplier clock, Sink sink) {
        this.main = handler; this.clock = clock; this.sink = sink;
        dismiss = sink::cancel;
    }

    // All entry points are called on the app main thread.
    void update(Context context, Object owner, long request, String key, long deadline, long configured) {
        long now = clock.getAsLong();
        int action = lease.update(owner, request, key, deadline, now, configured);
        if (action == GestureTextFeedbackPolicy.IGNORE) return;
        main.removeCallbacks(dismiss);
        sink.cancel();
        if (action != GestureTextFeedbackPolicy.SHOW || context == null) return;
        long duration = Math.min(GestureTextFeedbackPolicy.duration(configured), deadline - now);
        try {
            sink.show(context, GestureTextFeedbackPolicy.message(key), duration > 2000L);
            main.postDelayed(dismiss, duration);
        } catch (RuntimeException unavailable) {
            // Android may reject/rate-limit a background Toast. Never acquire another host.
            sink.cancel();
        }
    }

    void cancel() {
        lease.cancel();
        main.removeCallbacks(dismiss);
        sink.cancel();
    }
}
