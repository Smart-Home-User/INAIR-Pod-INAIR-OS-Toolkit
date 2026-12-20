package app.inairos.toolkit;

import android.os.Handler;
import android.os.SystemClock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/** Only the Custom fan dialog reads here. Never controls fan speed or the thermal monitor. */
final class FanPanelRefresh implements AutoCloseable {
    private final Handler main;
    private final Supplier<Runnable> read;
    private ExecutorService worker;
    private static ExecutorService newWorker() {
        return Executors.newSingleThreadExecutor(job -> {
            Thread thread = new Thread(job, "ToolkitFanLive");
            thread.setDaemon(true);
            return thread;
        });
    }
    private final Runnable poll = this::poll;
    private boolean visible, closed, busy;
    private volatile int generation;

    FanPanelRefresh(Handler main, Supplier<Runnable> read) {
        this.main = main;
        this.read = read;
    }

    // State and scheduling belong to the UI thread. Let one in-flight read finish without publishing stale data.
    void visible(boolean show) {
        if (closed || show == visible) return;
        visible = show;
        generation++;
        main.removeCallbacks(poll);
        if (!show && worker != null) {
            worker.shutdown();
            worker = null;
        }
        if (show && !busy) poll();
    }

    private void poll() {
        if (!visible || busy || closed) return;
        busy = true;
        int ticket = generation;
        long start = SystemClock.elapsedRealtime();
        if (worker == null) worker = newWorker();
        worker.execute(() -> {
            Runnable result = null;
            try {
                if (generation == ticket) result = read.get();
            } catch (RuntimeException unavailable) {
                // A transient failure should not stop future readings.
            }
            Runnable update = result;
            main.post(() -> {
                busy = false;
                if (!visible || closed) return;
                if (generation != ticket) { poll(); return; }
                if (update != null) update.run();
                if (visible && !closed && generation == ticket) {
                    long elapsed = SystemClock.elapsedRealtime() - start;
                    main.postDelayed(poll, Math.max(500L, FanLive.POLL_MS - elapsed));
                }
            });
        });
    }

    @Override public void close() {
        visible(false);
        closed = true;
    }
}
