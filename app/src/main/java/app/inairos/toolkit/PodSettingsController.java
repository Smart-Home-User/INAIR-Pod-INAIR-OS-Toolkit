package app.inairos.toolkit;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Main-thread owner of Pod Settings, with a dedicated bounded brightness worker. */
final class PodSettingsController implements AutoCloseable {
    static final int DEBUGGING = 0;
    static final int UTILITIES = 1;
    static final int REMOTE_CONTROLS = 2;
    private static final long TIMEOUT_MS = 2500L;
    private static final long WRITE_INTERVAL_MS = 80L;

    private final Io io;
    private final Main main;
    private final ExecutorService worker;
    private final Runnable changed;
    private final Runnable connectionListener;
    private PodSettingsState state;
    private volatile boolean visible;
    private volatile boolean closed;
    private volatile long generation;
    private Object connection;
    private Operation active;
    private boolean pendingRefresh;
    private boolean unconfirmedWrite;
    private int pendingPercent = -1;
    private boolean standbyChanging;
    private long nextWriteAt;
    private boolean flushScheduled;
    private final Runnable flushPendingWrite = () -> {
        flushScheduled = false;
        drain();
    };

    PodSettingsController(Context context, Runnable changed) {
        this(new AndroidIo(context), new AndroidMain(), new ThreadPoolExecutor(1, 1,
                0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(1), runnable -> {
                    Thread thread = new Thread(runnable, "pod-settings-brightness");
                    thread.setDaemon(true);
                    return thread;
                }), changed);
    }

    PodSettingsController(Io io, Main main, ExecutorService worker, Runnable changed) {
        this.io = io;
        this.main = main;
        this.worker = worker;
        this.changed = changed;
        connectionListener = () -> main.post(this::connectionChanged);
        boolean[] awake = io.keepAwake();
        int[] setup = io.setupModes();
        state = new PodSettingsState(PodBrightnessPolicy.UNAVAILABLE, -1, false,
                awake[0], awake[1], awake[2], setup[0], setup[1], statusOf(setup), setup.length >= 4 ? setup[3] : CameraStyle.FULL,
                setup.length >= 5 ? setup[4] : WidgetCloseButton.TOUCH);
    }

    PodSettingsState snapshot() {
        return state;
    }

    void visible(boolean show) {
        if (closed || visible == show) return;
        visible = show;
        generation++;
        if (!show) {
            io.removeListener(connectionListener);
            pendingRefresh = false;
            cancelActive();
            return;
        }
        io.addListener(connectionListener);
        connection = currentConnection();
        boolean[] awake = io.keepAwake();
        int[] setup = io.setupModes();
        state = new PodSettingsState(state.brightnessStatus, state.brightnessPercent,
                active != null, awake[0], awake[1], awake[2], setup[0], setup[1], statusOf(setup), setup.length >= 4 ? setup[3] : CameraStyle.FULL,
                setup.length >= 5 ? setup[4] : WidgetCloseButton.TOUCH);
        refresh();
    }

    void refresh() {
        if (closed || !visible) return;
        readStandby();
        if (currentConnection() != connection) {
            connectionChanged();
            return;
        }
        if (active != null || pendingPercent >= 0) {
            pendingRefresh = true;
            drain();
            return;
        }
        if (connection == null) {
            update(PodBrightnessPolicy.UNAVAILABLE, -1, false);
            return;
        }
        start(-1);
    }

    void setPercent(int percent) {
        if (closed || !visible || !PodBrightnessPolicy.validPercent(percent)) return;
        connectionChanged();
        if (connection == null || !state.brightnessAvailable()) return;
        if (active != null && percent == active.percent) {
            clearPendingWrites();
            drain();
            return;
        }
        if (pendingPercent == percent) return;
        pendingPercent = percent;
        drain();
    }

    void setKeepAwake(int group, boolean enabled) {
        if (closed || !visible || group < DEBUGGING || group > REMOTE_CONTROLS) return;
        boolean[] awake = {state.debuggingAwake, state.utilitiesAwake, state.remoteControlsAwake};
        if (awake[group] == enabled) return;
        io.persistKeepAwake(group, enabled);
        awake[group] = enabled;
        state = state.withAwake(awake[0], awake[1], awake[2]);
        Object owner = currentConnection();
        if (owner != null && visible && !closed) io.configureKeepAwake(owner, group, enabled);
        io.refreshWidgetPolicy();
        notifyChanged();
    }

    /** Widget setup page: the page indicator (PageIndicator mode). */
    void setIndicator(int mode) {
        if (closed || !visible || mode != PageIndicator.sanitize(mode) || state.indicatorMode == mode) return;
        io.persistIndicator(mode);
        state = state.withSetup(mode, state.screenshotMode);
        Object owner = currentConnection();
        if (owner != null) io.configureIndicator(owner, mode);
        notifyChanged();
    }

    /** Widget setup page: screenshots Off / Round / On Pod (the same setting as the app's dropdown). */
    void setCameraStyle(int style) {
        if (closed || !visible || style != CameraStyle.valid(style) || state.cameraStyle == style) return;
        io.persistCameraStyle(style);
        state = state.withCamera(style);
        notifyChanged();
    }

    void setCloseMode(int mode){
        if(closed||!visible||!WidgetCloseButton.valid(mode)||state.closeMode==mode)return;
        io.persistCloseMode(mode);
        state=state.withClose(mode);
        notifyChanged();
    }

    void setScreenshots(int mode) {
        if (closed || !visible || mode < WidgetScreenshotSettings.MODE_OFF || mode > WidgetScreenshotSettings.MODE_POD
                || state.screenshotMode == mode) return;
        io.persistScreenshots(mode);
        state = state.withSetup(state.indicatorMode, mode);
        Object owner = currentConnection();
        if (owner != null) io.configureScreenshots(owner, mode != WidgetScreenshotSettings.MODE_OFF);
        notifyChanged();
    }

    /** Widget setup page: the status row (StatusRowMode). */
    void setStatusRow(int mode) {
        if (closed || !visible || mode != StatusRowMode.sanitize(mode) || state.statusMode == mode) return;
        io.persistStatusRow(mode);
        state = state.withStatusRow(mode);
        Object owner = currentConnection();
        if (owner != null) io.configureStatusRow(owner, mode);
        notifyChanged();
    }

    /**
     * Hub: turns Android's Low Power Standby the other way, then reads it back. Ignored while it can't be read or
     * changed, or while a change is still going (then false).
     */
    boolean toggleLowPowerStandby() {
        if (closed || !visible || standbyChanging || !state.standbyChangeable || state.lowPowerStandby < 0) return false;
        standbyChanging = true;
        io.setLowPowerStandby(state.lowPowerStandby == 0, () -> {
            standbyChanging = false;
            // Read even when the page was reopened meanwhile, so it never keeps showing the value from before.
            if (closed || !visible) return;
            readStandby();
            notifyChanged();  // Also when it didn't change, so a flipped switch shows the real value again
        });
        return true;
    }

    /** Reads Low Power Standby and whether it can be changed now. */
    private void readStandby() {
        int standby = io.lowPowerStandby();
        boolean changeable = io.standbyChangeable();
        if (standby == state.lowPowerStandby && changeable == state.standbyChangeable) return;
        state = state.withStandby(standby, changeable);
        notifyChanged();
    }

    /** The third setup value (an older Io returns two: status row always shown). */
    private static int statusOf(int[] setup) {
        return setup != null && setup.length > 2 ? StatusRowMode.sanitize(setup[2]) : StatusRowMode.ALWAYS;
    }

    private Object currentConnection() {
        return io.connected() ? io.identity() : null;
    }

    private void connectionChanged() {
        if (closed || !visible) return;
        readStandby();  // Also a change that finished late; redraws only when it differs
        Object owner = currentConnection();
        if (owner == connection) return;
        connection = owner;
        generation++;
        boolean uncertainWrite = active != null && active.write() && active.started;
        cancelActive();
        update(uncertainWrite ? PodBrightnessPolicy.UNCONFIRMED : PodBrightnessPolicy.UNAVAILABLE,
                -1, active != null);
        pendingRefresh = owner != null;
        if (active == null && pendingRefresh) {
            pendingRefresh = false;
            start(-1);
        }
    }

    private void start(int percent) {
        Operation operation = new Operation(generation, connection, percent);
        active = operation;
        update(state.brightnessStatus, state.brightnessPercent, percent < 0);
        try {
            operation.future = worker.submit(() -> execute(operation));
            main.postDelayed(operation.timeout, TIMEOUT_MS);
        } catch (RejectedExecutionException unavailable) {
            active = null;
            clearPendingWrites();
            update(PodBrightnessPolicy.UNAVAILABLE, -1, false);
        }
    }

    private void drain() {
        if (closed || !visible || active != null) return;
        if (currentConnection() != connection) {
            connectionChanged();
            return;
        }
        if (connection == null) return;
        if (pendingPercent >= 0) {
            long delay = nextWriteAt - main.now();
            if (delay > 0L) {
                if (!flushScheduled) {
                    flushScheduled = true;
                    main.postDelayed(flushPendingWrite, Math.min(delay, WRITE_INTERVAL_MS));
                }
                return;
            }
            main.remove(flushPendingWrite);
            flushScheduled = false;
            int percent = pendingPercent;
            pendingPercent = -1;
            start(percent);
            return;
        }
        main.remove(flushPendingWrite);
        flushScheduled = false;
        if (pendingRefresh) {
            pendingRefresh = false;
            start(-1);
        }
    }

    private void clearPendingWrites() {
        pendingPercent = -1;
        main.remove(flushPendingWrite);
        flushScheduled = false;
    }

    private void execute(Operation operation) {
        synchronized (operation) {
            if (operation.cancelled) return;
            operation.started = true;
        }
        int[] result = null;
        if (current(operation)) {
            try {
                BooleanSupplier allowed = () -> current(operation);
                result = operation.write() ? io.write(operation.owner, operation.percent, allowed)
                        : io.read(operation.owner, allowed);
            } catch (RuntimeException unavailable) {
                result = new int[] {operation.write() ? PodBrightnessPolicy.UNCONFIRMED
                        : PodBrightnessPolicy.UNAVAILABLE, -1};
            }
        }
        int[] observed = result;
        main.post(() -> finish(operation, observed));
    }

    private boolean current(Operation operation) {
        return !operation.timedOut && sameLifetime(operation);
    }

    private boolean sameLifetime(Operation operation) {
        return !closed && visible && !operation.cancelled && operation.generation == generation
                && operation.owner != null && operation.owner == currentConnection();
    }

    private void timeout(Operation operation) {
        if (active != operation || !current(operation)) return;
        operation.timedOut = true;
        if (operation.write() && operation.started) unconfirmedWrite = true;
        clearPendingWrites();
        if (!operation.started) cancelActive();
        update(operation.write() ? PodBrightnessPolicy.UNCONFIRMED : PodBrightnessPolicy.UNAVAILABLE,
                -1, active != null);
    }

    private void finish(Operation operation, int[] result) {
        if (active != operation) return;
        main.remove(operation.timeout);
        // Waiting from completion also bounds spacing when helper preflight was slow.
        if (operation.write()) nextWriteAt = main.now() + WRITE_INTERVAL_MS;
        connectionChanged();
        active = null;
        // Observe the actual state once after the uncertain write has really returned.
        if (operation.write() && operation.timedOut && sameLifetime(operation)) pendingRefresh = true;
        if (current(operation)) {
            boolean valid = result != null && result.length == 2
                    && result[0] >= PodBrightnessPolicy.OK && result[0] <= PodBrightnessPolicy.INVALID
                    && result[1] >= -1 && result[1] <= 100
                    && (result[0] != PodBrightnessPolicy.OK || result[1] >= 0);
            int status = valid ? result[0] : operation.write()
                    ? PodBrightnessPolicy.UNCONFIRMED : PodBrightnessPolicy.UNAVAILABLE;
            if (operation.write()) {
                if (status != PodBrightnessPolicy.OK) clearPendingWrites();
                if (status == PodBrightnessPolicy.UNCONFIRMED) {
                    unconfirmedWrite = true;
                    pendingRefresh = true;
                }
            }
            if (status == PodBrightnessPolicy.OK) unconfirmedWrite = false;
            update(status, valid ? result[1] : -1, false);
        } else {
            clearPendingWrites();
            update(state.brightnessStatus, state.brightnessPercent, false);
        }
        drain();
    }

    private void cancelActive() {
        clearPendingWrites();
        Operation operation = active;
        if (operation == null) return;
        main.remove(operation.timeout);
        synchronized (operation) {
            operation.cancelled = true;
            if (!operation.started) {
                if (operation.future != null) operation.future.cancel(false);
                if (worker instanceof ThreadPoolExecutor) ((ThreadPoolExecutor) worker).purge();
                active = null;
            }
        }
        if (operation.write() && operation.started) {
            unconfirmedWrite = true;
            update(PodBrightnessPolicy.UNCONFIRMED, -1, active != null);
        }
        else update(state.brightnessStatus, state.brightnessPercent, active != null);
    }

    private void update(int status, int percent, boolean busy) {
        if (unconfirmedWrite) status = PodBrightnessPolicy.UNCONFIRMED;
        state = state.withBrightness(status, percent, busy);
        notifyChanged();
    }

    private void notifyChanged() {
        if (visible && !closed && changed != null) changed.run();
    }

    @Override
    public void close() {
        if (closed) return;
        visible(false);
        closed = true;
        generation++;
        pendingRefresh = false;
        clearPendingWrites();
        worker.shutdownNow();
    }

    private final class Operation {
        final long generation;
        final Object owner;
        final int percent;
        final Runnable timeout;
        volatile boolean cancelled;
        volatile boolean started;
        volatile boolean timedOut;
        Future<?> future;

        Operation(long generation, Object owner, int percent) {
            this.generation = generation;
            this.owner = owner;
            this.percent = percent;
            timeout = () -> timeout(this);
        }

        boolean write() { return percent >= 0; }
    }

    interface Main {
        default long now() { return android.os.SystemClock.uptimeMillis(); }
        void post(Runnable action);
        void postDelayed(Runnable action, long delay);
        void remove(Runnable action);
    }

    interface Io {
        boolean connected();
        Object identity();
        int[] read(Object owner, BooleanSupplier allowed);
        int[] write(Object owner, int percent, BooleanSupplier allowed);
        boolean[] keepAwake();
        void persistKeepAwake(int group, boolean enabled);
        void configureKeepAwake(Object owner, int group, boolean enabled);
        void refreshWidgetPolicy();
        /** {page indicator mode, screenshot mode}; + status row mode. */
        default int[] setupModes() { return new int[]{PageIndicator.ALWAYS, WidgetScreenshotSettings.MODE_ROUND, StatusRowMode.ALWAYS}; }
        default void persistIndicator(int mode) { }
        default void persistCloseMode(int mode) { }
        default void persistStatusRow(int mode) { }
        default void configureStatusRow(Object owner, int mode) { }
        default void persistCameraStyle(int style) { }
        default void persistScreenshots(int mode) { }
        default void configureIndicator(Object owner, int mode) { }
        default void configureScreenshots(Object owner, boolean enabled) { }
        /** Android's Low Power Standby: 1 on, 0 off, -1 unknown. */
        default int lowPowerStandby() { return -1; }
        default boolean standbyChangeable() { return false; }
        /** Turns it on or off; {@code done} runs on the main thread once the helper answered. */
        default void setLowPowerStandby(boolean enabled, Runnable done) { done.run(); }
        void addListener(Runnable listener);
        void removeListener(Runnable listener);
    }

    private static final class AndroidMain implements Main {
        private final Handler handler = new Handler(Looper.getMainLooper());
        public void post(Runnable action) { handler.post(action); }
        public void postDelayed(Runnable action, long delay) { handler.postDelayed(action, delay); }
        public void remove(Runnable action) { handler.removeCallbacks(action); }
    }

    private static final class AndroidIo implements Io {
        private final Context context;
        private final PrivilegeBridge bridge;

        AndroidIo(Context context) {
            this.context = context;
            bridge = PrivilegeBridge.get(context);
        }

        public boolean connected() { return bridge.isConnected(); }
        public Object identity() { return bridge.getConnectionIdentity(); }
        public int[] read(Object owner, BooleanSupplier allowed) {
            return bridge.readPodBrightness(owner, allowed);
        }
        public int[] write(Object owner, int percent, BooleanSupplier allowed) {
            return bridge.setPodBrightnessPercent(owner, percent, allowed);
        }
        public boolean[] keepAwake() {
            return new boolean[] {WidgetScreenAwakeSettings.enabled(context),
                    WidgetScreenAwakeSettings.utilitiesEnabled(context),
                    WidgetScreenAwakeSettings.remoteControlsEnabled(context)};
        }
        public void persistKeepAwake(int group, boolean enabled) {
            switch (group) {
                case DEBUGGING -> WidgetScreenAwakeSettings.set(context, enabled);
                case UTILITIES -> WidgetScreenAwakeSettings.setUtilities(context, enabled);
                case REMOTE_CONTROLS -> WidgetScreenAwakeSettings.setRemoteControls(context, enabled);
                default -> throw new IllegalArgumentException("Unknown keep-awake group");
            }
        }
        public void configureKeepAwake(Object owner, int group, boolean enabled) {
            if (!bridge.isConnected() || bridge.getConnectionIdentity() != owner) return;
            switch (group) {
                case DEBUGGING -> bridge.configureWidgetKeepAwake(enabled);
                case UTILITIES -> bridge.configureUtilitiesKeepAwake(enabled);
                case REMOTE_CONTROLS -> bridge.configureRemoteControlsKeepAwake(enabled);
                default -> throw new IllegalArgumentException("Unknown keep-awake group");
            }
        }
        public void refreshWidgetPolicy() { ControlOverlayService.refreshWidgetDeckPolicy(context); }
        @Override public int[] setupModes() {
            return new int[]{PageIndicator.get(context), WidgetScreenshotSettings.mode(context), StatusRowMode.get(context), CameraStyle.get(context), WidgetCloseButton.get(context)};
        }
        @Override public void persistCloseMode(int mode){
            WidgetCloseButton.set(context,mode);
            bridge.configurePodCloseButton(mode);
        }
        @Override public void persistStatusRow(int mode) { StatusRowMode.set(context, mode); }
        @Override public void configureStatusRow(Object owner, int mode) {
            if (bridge.isConnected() && bridge.getConnectionIdentity() == owner) bridge.configurePodStatusRow(mode);
        }
        @Override public void persistIndicator(int mode) { PageIndicator.set(context, mode); }
        @Override public void persistCameraStyle(int style) { CameraStyle.set(context, style); }
        @Override public void persistScreenshots(int mode) { WidgetScreenshotSettings.saveMode(context, mode); }
        @Override public void configureIndicator(Object owner, int mode) {
            if (bridge.isConnected() && bridge.getConnectionIdentity() == owner) bridge.configurePodPageIndicator(mode);
        }
        @Override public void configureScreenshots(Object owner, boolean enabled) {
            if (bridge.isConnected() && bridge.getConnectionIdentity() == owner) bridge.configureWidgetScreenshot(enabled);
        }
        @Override public int lowPowerStandby() { return LowPowerStandby.state(context); }
        @Override public boolean standbyChangeable() { return LowPowerStandby.canChange(context); }
        @Override public void setLowPowerStandby(boolean enabled, Runnable done) {
            LowPowerStandby.set(context, enabled, problem -> done.run());
        }
        public void addListener(Runnable listener) { bridge.addStateListener(listener); }
        public void removeListener(Runnable listener) { bridge.removeStateListener(listener); }
    }
}
