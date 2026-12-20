package app.inairos.toolkit;

import android.os.Handler;
import android.os.SystemClock;
import java.util.function.IntConsumer;

/** One mouse-button pulse; owned and cancelled on the Trackpad handler thread. */
final class TrackpadClickPulse {
    static final long PRESS_MS=64;
    private final Handler handler;
    private final IntConsumer report;
    private boolean pending;
    private final Runnable release=this::cancel;
    TrackpadClickPulse(Handler handler,IntConsumer report) {
        this.handler=handler; this.report=report;
    }
    void click(int button) {
        cancel();
        pending=true;
        report.accept(button);
        // A failed report may synchronously close the mouse and cancel this pulse.
        if(pending) handler.postAtTime(release,SystemClock.uptimeMillis()+PRESS_MS);
    }
    void cancel() {
        handler.removeCallbacks(release);
        if(!pending)return;
        pending=false;
        report.accept(0);
    }
}
