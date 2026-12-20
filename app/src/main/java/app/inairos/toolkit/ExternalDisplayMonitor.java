package app.inairos.toolkit;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;

import java.util.Locale;
import java.util.function.BooleanSupplier;

/** Watches only real wired and Miracast outputs, ignoring INAIR's virtual UI displays. */
final class ExternalDisplayMonitor implements DisplayManager.DisplayListener {
    interface Listener {
        void onExternalDisplayChanged(boolean connected);
    }

    private static final long CHANGE_SETTLE_MS = 300L;

    private final DisplayManager displays;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private final BooleanSupplier detector;
    private final Context handoffContext;
    private int candidate = -1, confirmed = -1, removed = -1;
    private record OutputMode(String name, int flags, int rotation, int id,
                              int width, int height, int refreshBits) {}
    private OutputMode mode;
    private boolean inactive;
    private long connectedAt;
    private int revision;
    private final Runnable classifyAction = this::classify;
    private boolean started;
    private boolean connected;
    private final Runnable evaluateAction = this::evaluate;

    ExternalDisplayMonitor(Context context, Listener listener) {
        this(context, listener, false);
    }

    ExternalDisplayMonitor(Context context, Listener listener, boolean widgetHandoff) {
        handoffContext = widgetHandoff ? context.getApplicationContext() : null;
        displays = context.getSystemService(DisplayManager.class);
        this.listener = listener;
        detector = this::detectExternalDisplay;
    }

    /** Event-order fixture, with no display creation or settings changes. */
    ExternalDisplayMonitor(BooleanSupplier detector, Listener listener) {
        handoffContext = null;
        displays = null;
        this.detector = java.util.Objects.requireNonNull(detector);
        this.listener = listener;
    }

    boolean start() {
        if (started) return connected;
        // Subscribe before sampling so a plug change during startup cannot fall
        // between the initial snapshot and registration.
        if (displays != null) displays.registerDisplayListener(this, main);
        try {
            connected = detector.getAsBoolean();
        } catch (RuntimeException failure) {
            if (displays != null) displays.unregisterDisplayListener(this);
            throw failure;
        }
        started = true;
        if (handoffContext != null && connected) trackOutput();
        return connected;
    }

    void stop() {
        main.removeCallbacks(evaluateAction);
        if (displays != null && started) displays.unregisterDisplayListener(this);
        started = false;
        forgetOutput();
        removed = -1;
    }

    boolean isConnected() {
        return connected;
    }

    static boolean isExternalOrMiracastActive(Context context) {
        DisplayManager manager = context == null ? null
                : context.getSystemService(DisplayManager.class);
        if (manager == null) return false;
        for (Display display : manager.getDisplays(
                DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            if (isUsableExternalDisplay(display)) return true;
        }
        return false;
    }

    // Controller only. Sample the current output once after it settles. No polling,
    // persistent settings listener, wake lock or widget rendering while connected.
    private void forgetOutput() {
        revision++;
        main.removeCallbacks(classifyAction);
        candidate = confirmed = -1;
        mode = null;
        inactive = false;
    }

    private static OutputMode modeOf(Display display) {
        try {
            if (!isUsableExternalDisplay(display)) return null;
            Display.Mode m = display.getMode();
            if (m == null) return null;
            return new OutputMode(display.getName(), display.getFlags(), display.getRotation(),
                    m.getModeId(), m.getPhysicalWidth(), m.getPhysicalHeight(),
                    Float.floatToIntBits(m.getRefreshRate()));
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private int singleOutput() {
        int id = -1;
        for (Display d : displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            if (!isUsableExternalDisplay(d)) continue;
            if (id != -1) return -1;
            id = d.getDisplayId();
        }
        return id;
    }

    private void trackOutput() {
        int id = singleOutput();
        if (candidate == id) return;
        forgetOutput();
        if (id <= 0) return;
        candidate = id;
        mode = modeOf(displays.getDisplay(id));
        connectedAt = android.os.SystemClock.elapsedRealtime();
        main.postDelayed(classifyAction, MonoDisplayEvidence.SETTLE_MS);
    }

    private int setting(String key) {
        try {
            return MonoDisplayEvidence.exact(android.provider.Settings.Global.getString(
                    handoffContext.getContentResolver(), key));
        } catch (RuntimeException unreadable) { return -1; }
    }

    private void classify() {
        int id = candidate, ticket = revision;
        long since = connectedAt;
        if (!started || id <= 0 || singleOutput() != id) return;
        Display display = displays.getDisplay(id);
        if (!isUsableExternalDisplay(display)) return;
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            long sample = android.os.SystemClock.elapsedRealtime();
            int type = PrivilegedUserService.readDisplayType(display);
            // A public sink connection is an alternative when Android hides the type.
            if (type < 0 && android.os.Build.VERSION.SDK_INT >= 31) {
                android.hardware.display.DeviceProductInfo info = display.getDeviceProductInfo();
                if (info != null && (info.getConnectionToSinkType() == android.hardware.display.DeviceProductInfo.CONNECTION_TO_SINK_DIRECT
                        || info.getConnectionToSinkType() == android.hardware.display.DeviceProductInfo.CONNECTION_TO_SINK_TRANSITIVE))
                    type = MonoDisplayEvidence.WIRED;
            }
            if (!MonoDisplayEvidence.twoD(false, true, type, setting("display_identify"),
                    setting("dp_support_xr_device"), setting("support_display_3d_mode"),
                    setting("dp_preferred_3d_mode"), setting("dp_preferred_3d_guidance_phase"),
                    sample, android.os.SystemClock.elapsedRealtime(), since, false)) return;
            main.post(() -> {
                if (started && revision == ticket && candidate == id && singleOutput() == id
                        && !inactive && mode != null && mode.equals(modeOf(displays.getDisplay(id))))
                    confirmed = id;
            });
        });
    }

    boolean removedMonitor() {
        if (handoffContext == null || removed <= 0 || connected) return false;
        int identify = setting("display_identify");
        return displays.getDisplay(removed) == null
                && !detectExternalDisplay() && setting("dp_preferred_3d_mode") == 0
                && setting("dp_support_xr_device") == 0 && setting("support_display_3d_mode") == 0
                && (identify == 0 || identify == MonoDisplayEvidence.OTHER_DISPLAY);
    }

    @Override public void onDisplayAdded(int displayId) {
        // Android may reuse the last display ID during a rapid replacement.
        // A new attachment cannot inherit the old monitor's fast return.
        if (started && handoffContext != null && displayId > 0) {
            if (displayId == removed) removed = -1;
            if (displayId == candidate) forgetOutput();
        }
        scheduleEvaluation();
    }
    @Override public void onDisplayRemoved(int displayId) {
        if (started && handoffContext != null && displayId == candidate) {
            removed = WidgetDisconnectPolicy.fastRemoval(confirmed, displayId, displays.getDisplay(displayId) == null,
                    !detectExternalDisplay(), setting("dp_preferred_3d_mode") == 0) ? displayId : -1;
            forgetOutput();
        }
        scheduleEvaluation();
    }
    @Override public void onDisplayChanged(int displayId) {
        // An OFF event can immediately precede physical removal. OFF alone
        // never qualifies. Keep the last classification only until evaluation.
        if (started && displayId == candidate && handoffContext != null) {
            Display display = displays.getDisplay(displayId);
            // Brightness and similar notifications do not restart the settle
            // timer. A resumed or reconfigured output needs fresh evidence.
            if (!isUsableExternalDisplay(display)) inactive = true;
            else if (inactive || mode == null || !mode.equals(modeOf(display))
                    || (confirmed != displayId && !main.hasCallbacks(classifyAction))) forgetOutput();
        }
        scheduleEvaluation();
    }

    private void scheduleEvaluation() {
        if (!started) return;
        // An active output must release Pod input immediately. Repeated topology /
        // brightness events must not keep postponing connection detection forever.
        if (detector.getAsBoolean()) {
            main.removeCallbacks(evaluateAction);
            removed = -1;
            if (handoffContext != null) trackOutput();
            publish(true);
        } else {
            if (handoffContext == null) main.removeCallbacks(evaluateAction);
            else if (main.hasCallbacks(evaluateAction)) return;
            main.postDelayed(evaluateAction, CHANGE_SETTLE_MS);
        }
    }

    private void evaluate() {
        if (!started) return;
        boolean present = detector.getAsBoolean();
        if (handoffContext != null) {
            if (present) { removed = -1; trackOutput(); }
            else forgetOutput();
        }
        publish(present);
        removed = -1;
    }

    private void publish(boolean next) {
        if (next == connected) return;
        connected = next;
        listener.onExternalDisplayChanged(next);
    }

    private boolean detectExternalDisplay() {
        if (displays == null) return false;
        for (Display display : displays.getDisplays(
                DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            if (isUsableExternalDisplay(display)) return true;
        }
        return false;
    }

    static boolean isUsableExternalDisplay(Display display) {
        if (display == null) return false;
        String name = display.getName() == null ? ""
                : display.getName().toLowerCase(Locale.ROOT);
        boolean inairCompositorSurface = name.contains("vitual_display")
                || name.contains("virtual_display");
        return !inairCompositorSurface
                && display.getDisplayId() != Display.DEFAULT_DISPLAY
                && display.getState() == Display.STATE_ON
                && (display.getFlags() & Display.FLAG_PRESENTATION) != 0;
    }
}
