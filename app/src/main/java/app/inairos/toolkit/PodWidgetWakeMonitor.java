package app.inairos.toolkit;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Build;
import android.util.Log;
import android.view.Display;

/** Event observer reconciled by existing controller health checks; no independent polling timer. */
final class PodWidgetWakeMonitor {
    static final int EVENT_SLEEP = 0, EVENT_WAKE = 1, EVENT_UNLOCK = 2;
    interface Host {
        boolean running();
        boolean allowed();
        boolean inputReady();
        boolean restore();
        default void onSleep() {}
    }
    interface State {
        int podState();
        boolean interactive();
        boolean unlocked();
    }
    private final Context context;
    private final Handler main;
    private final Host host;
    private final State state;
    private final WidgetWakePolicy policy = new WidgetWakePolicy();
    private boolean enabled = true, watching, displayRegistered, waitingForUnlock;
    private DisplayManager displays;
    private int attempt;
    private final Runnable retry = this::restoreIfReady;
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { changed(id); }
        @Override public void onDisplayChanged(int id) { changed(id); }
        @Override public void onDisplayRemoved(int id) {
            if (id == Display.DEFAULT_DISPLAY) { cancelPending(); policy.reset(); }
            else if (policy.pending() && !host.allowed()) cancelPending();
        }
        private void changed(int id) {
            if (!watching) return;
            if (id == Display.DEFAULT_DISPLAY) observePodState();
            else if (policy.pending() && !host.allowed()) cancelPending();
        }
    };

    PodWidgetWakeMonitor(Context context, Handler main, Host host) {
        this(context, main, host, new PodWidgetWakeState(context));
    }

    PodWidgetWakeMonitor(Context context, Handler main, Host host, State state) {
        this.context = context;
        this.main = main;
        this.host = host;
        this.state = state;
    }

    void setEnabled(boolean value) {
        enabled = value;
        if (!enabled) stop();
        else start();
    }

    void start() {
        if (watching || !enabled || !host.running()) return;
        watching = true;
        policy.reset();
        if (!state.interactive() || sleepingState(state.podState())) policy.sleep();
        try {
            displays = context.getSystemService(DisplayManager.class);
            if (displays == null) throw new IllegalStateException("Display service unavailable");
            // Display callbacks do not require an ActivityManager application thread.
            // A headless Shizuku/root helper cannot reliably register app receivers.
            registerDisplayEvents();
            displayRegistered = true;
            Log.i("INAIRWidgetWake", "Monitoring direct Pod display-state events");
        } catch (RuntimeException failure) {
            Log.w("INAIRWidgetWake", "Direct display watcher unavailable; Toolkit wake relay remains allowed");
        }
    }

    private void registerDisplayEvents() {
        if (Build.VERSION.SDK_INT >= 36) {
            try {
                // Public Android 16 API, invoked reflectively because compileSdk is 35.
                // Explicit STATE events also cover modern app-process registrations.
                long events = displayEvent("ADDED") | displayEvent("REMOVED")
                        | displayEvent("CHANGED") | displayEvent("STATE");
                java.util.concurrent.Executor executor = task -> { main.post(task); };
                DisplayManager.class.getMethod("registerDisplayListener",
                        java.util.concurrent.Executor.class, long.class, DisplayManager.DisplayListener.class)
                        .invoke(displays, executor, events, displayListener);
                return;
            } catch (ReflectiveOperationException | RuntimeException unavailable) {
                Log.i("INAIRWidgetWake", "Using legacy Pod display-state listener");
            }
        }
        displays.registerDisplayListener(displayListener, main);
    }

    private static long displayEvent(String event) throws ReflectiveOperationException {
        try { return DisplayManager.class.getField("EVENT_TYPE_DISPLAY_" + event).getLong(null); }
        catch (NoSuchFieldException previewName) {
            return DisplayManager.class.getField("EVENT_FLAG_DISPLAY_" + event).getLong(null);
        }
    }

    /** Protected broadcasts relayed by the real Toolkit foreground-service process. */
    void signal(int event) {
        if (!watching || !enabled || !host.running()) return;
        if (event == EVENT_SLEEP && !state.interactive()) sleepObserved();
        else if (event == EVENT_WAKE) {
            observePodState();
            if (!displayRegistered && state.interactive()) wakeObserved();
        } else if (event == EVENT_UNLOCK && policy.pending()) {
            main.removeCallbacks(retry);
            waitingForUnlock = false;
            attempt = 0;
            main.postDelayed(retry, 100L);
        }
    }

    private void observePodState() {
        int pod = state.podState();
        if (sleepingState(pod)) sleepObserved();
        else if ((pod == Display.STATE_ON || pod == Display.STATE_VR) && state.interactive()) wakeObserved();
    }

    /** Called only by the running controller's existing health check on its main thread. */
    void reconcile() {
        if (!watching || !enabled) return;
        if (!host.running()) { cancelPending(); return; }
        int pod = state.podState();
        if (!state.interactive() || sleepingState(pod)) sleepObserved();
        else if (pod == Display.STATE_ON || pod == Display.STATE_VR || pod == Display.STATE_UNKNOWN) {
            if (policy.sleeping()) {
                Log.i("INAIRWidgetWake", "Controller health check recovered Pod wake edge");
                wakeObserved();
            }
        }
        if (policy.pending() && !host.allowed()) cancelPending();
        else if (policy.pending() && waitingForUnlock && state.unlocked()) {
            // A missed USER_PRESENT broadcast must not strand a valid locked wake.
            waitingForUnlock = false;
            main.removeCallbacks(retry);
            main.postDelayed(retry, 100L);
        }
    }

    private void sleepObserved() {
        if (policy.sleeping()) return;
        main.removeCallbacks(retry);
        waitingForUnlock = false;
        host.onSleep();
        policy.sleep();
        attempt = 0;
        Log.i("INAIRWidgetWake", "Pod display sleep observed");
    }

    private void wakeObserved() {
        if (!policy.sleeping()) return; // Ignore density/brightness/duplicate ON changes.
        policy.wake(enabled && host.allowed());
        main.removeCallbacks(retry);
        waitingForUnlock = false;
        attempt = 0;
        Log.i("INAIRWidgetWake", policy.pending() ? "Pod display wake observed"
                : "Pod wake skipped: service/widgets/external-display policy");
        if (policy.pending()) main.postDelayed(retry, 250L);
    }

    private static boolean sleepingState(int state) {
        return state == Display.STATE_OFF || state == Display.STATE_DOZE
                || state == Display.STATE_DOZE_SUSPEND || state == Display.STATE_ON_SUSPEND;
    }

    void cancelPending() {
        // Consume even an observed sleep whose wake callback was missed. A user who
        // opens/dismisses widgets before the next health tick must not be overridden.
        policy.reset();
        waitingForUnlock = false;
        main.removeCallbacks(retry);
    }

    void stop() {
        cancelPending();
        policy.reset();
        watching = false;
        if (displayRegistered && displays != null) {
            try { displays.unregisterDisplayListener(displayListener); }
            catch (RuntimeException ignored) {}
        }
        displayRegistered = false;
        displays = null;
    }

    private void restoreIfReady() {
        if (!watching || !enabled) return;
        if (!host.running()) { cancelPending(); return; }
        if (!policy.pending()) return;
        boolean allowed = enabled && host.allowed();
        boolean unlocked = state.unlocked();
        int pod = state.podState();
        boolean screenReady = state.interactive() && (pod == Display.STATE_ON
                || pod == Display.STATE_VR || pod == Display.STATE_UNKNOWN);
        if (policy.ready(allowed, screenReady, unlocked, host.inputReady()) && host.restore()) {
            policy.complete();
            waitingForUnlock = false;
            Log.i("INAIRWidgetWake", "Widget Deck restored after Pod wake");
            return;
        }
        if (!policy.pending() || !allowed) return;
        if (!unlocked) {
            waitingForUnlock = true;
            Log.i("INAIRWidgetWake", "Wake restore waiting for unlock");
            return; // Protected relay or existing health check resumes; never bypass a lock screen.
        }
        if (attempt >= 4) {
            Log.i("INAIRWidgetWake", "Wake restore ended: input/frame not ready");
            policy.complete(); return;
        }
        main.postDelayed(retry, 250L << attempt++);
    }

}
