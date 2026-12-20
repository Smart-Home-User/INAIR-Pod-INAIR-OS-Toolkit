package app.inairos.toolkit;

import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;

/** Helper-owned native mouse. Touch ownership stays in RawPodInputController. */
final class NativeTrackpad {
    private final Handler handler;
    private final java.util.function.BooleanSupplier pointerEligible;
    private final Runnable failure;
    private final TrackpadClickPulse clickPulse;
    private final TrackpadPointerPacing pointerPacing;
    private final TrackpadAccelerationCompensation compensation = new TrackpadAccelerationCompensation();
    private boolean compensationEnabled;
    private int fd = -1;
    private boolean ready;
    private boolean pointerHandoff=true;
    private long generation;
    private int buttons;
    private long started;
    private TrackpadReadyGate readyGate = new TrackpadReadyGate();
    private final java.util.Set<Integer> priorDevices = new java.util.HashSet<>();
    private int observedDevice = -1;
    private boolean firstTouch;
    // Last configured TrackpadPointerPacing level (the 754 recorder's field, kept as the unchanged-level guard).
    private int pacingLevel;
    // Temporary debug counters: event-driven, no coordinates and no extra polling.
    private long diagnosticUntil, diagnosticLast;
    private int diagnosticFrames, diagnosticDowns, diagnosticUps, diagnosticReports;
    private int diagnosticMoves;
    void noteFrame(int previous, int count, String mode) {
        if (!BuildConfig.DIAGNOSTICS) return;
        long now = SystemClock.uptimeMillis();
        if (diagnosticUntil == 0) diagnosticUntil = now + 600_000L;
        if (now > diagnosticUntil) return;
        diagnosticFrames++;
        if (previous == 0 && count > 0) diagnosticDowns++;
        if (previous > 0 && count == 0) diagnosticUps++;
        if (now - diagnosticLast < 1000L) return;
        Log.i("INAIRTrackpad", "Movement diagnostic mode=" + mode + " contacts=" + count
                + " ready=" + isReady() + " frames=" + diagnosticFrames
                + " downs=" + diagnosticDowns + " releases=" + diagnosticUps
                + " acceptedReports=" + diagnosticReports + " movementReports=" + diagnosticMoves
                + "; counts since previous summary; not IMU/cursor-render confirmation");
        diagnosticLast = now;
        diagnosticFrames = diagnosticDowns = diagnosticUps = diagnosticReports = diagnosticMoves = 0;
    }
    private final Runnable pump = new Runnable() {
        @Override public void run() {
            if (fd < 0) return;
            int state = pollNative(fd);
            if (state < 0 || !ready && SystemClock.uptimeMillis() - started > 5000) {
                Log.w("INAIRTrackpad", "Readiness failed state=" + state + " device=" + observedDevice);
                postFailure(); return;
            }
            if (!ready) {
                int device = findRegisteredMouse();
                if (device != observedDevice) {
                    observedDevice = device;
                    Log.i("INAIRTrackpad", "Android mouse registration id=" + device
                            + " elapsedMs=" + (SystemClock.uptimeMillis() - started));
                }
                if (state == 1) Log.i("INAIRTrackpad", "UHID opened; awaiting Android registration settle");
                if (readyGate.update(state == 1, device, SystemClock.uptimeMillis())) {
                ready = true;
                // Wheel-only Scroll must not nudge or prime the native cursor.
                if(pointerHandoff)send(0, 1, 0);
                Log.i("INAIRTrackpad", "Mouse registration ready; pointer handoff=" + pointerHandoff
                        + " elapsedMs=" + (SystemClock.uptimeMillis() - started)
                        + "; air-motion suppression not yet confirmed");
                }
            }
            if (fd >= 0) handler.postDelayed(this, ready ? 100 : 25);
        }
    };
    NativeTrackpad(Handler handler, Runnable failure) {
        this(handler, failure, () -> true);
    }
    NativeTrackpad(Handler handler, Runnable failure, java.util.function.BooleanSupplier pointerEligible) {
        this.handler = handler; this.failure = failure;
        this.pointerEligible = pointerEligible;
        pointerPacing = new TrackpadPointerPacing(new TrackpadPointerPacing.Scheduler() {
            @Override public long now() { return SystemClock.uptimeMillis(); }
            @Override public boolean post(Runnable task, long when) { return handler.postAtTime(task, when); }
            @Override public void remove(Runnable task) { handler.removeCallbacks(task); }
        }, (x, y) -> send(0, x, y, compensationEnabled),
                () -> isReady() && pointerHandoff && buttons == 0 && pointerEligible.getAsBoolean());
        clickPulse=new TrackpadClickPulse(handler,button -> {
            buttons=button;
            if(isReady()) send(button,0,0);
        });
    }
    boolean open() {
        return open(true);
    }
    boolean open(boolean handoff) {
        if(fd>=0&&pointerHandoff!=handoff)close();
        if (fd >= 0) return true;
        generation++;
        compensation.reset();
        pointerHandoff=handoff;
        priorDevices.clear();
        try { for (int id : InputDevice.getDeviceIds()) priorDevices.add(id); }
        catch (RuntimeException failure) { Log.w("INAIRTrackpad", "Could not snapshot input devices", failure); }
        readyGate = new TrackpadReadyGate(); observedDevice = -1; firstTouch = false;
        try { fd = openNative(); } catch (LinkageError error) { return false; }
        if (fd < 0) return false;
        ready = false; started = SystemClock.uptimeMillis(); handler.post(pump); return true;
    }
    boolean isReady() { return ready && fd >= 0; }
    void noteTouch() {
        if (firstTouch) return;
        firstTouch = true;
        Log.i("INAIRTrackpad", "First physical Trackpad touch ready=" + isReady()
                + " elapsedMs=" + (SystemClock.uptimeMillis() - started));
    }
    private int findRegisteredMouse() {
        try {
            for (int id : InputDevice.getDeviceIds()) {
                if (priorDevices.contains(id)) continue;
                InputDevice device = InputDevice.getDevice(id);
                if (device != null && "INAIR Toolkit Trackpad".equals(device.getName())
                        && device.supportsSource(InputDevice.SOURCE_MOUSE)) return id;
            }
        } catch (RuntimeException ignored) {}
        return -1;
    }
    void configureAccelerationCompensation(boolean enabled) {
        if (compensationEnabled == enabled) return;
        pointerPacing.cancel();
        compensation.clearResidual();
        compensationEnabled = enabled;
        Log.i("INAIRTrackpad", "Experimental acceleration compensation=" + enabled);
    }
    void configurePointerPacing(int level) {
        int normalized = TrackpadPointerPacing.normalize(level);
        if (pacingLevel == normalized) return;
        pointerPacing.configure(normalized);
        compensation.clearResidual();
        pacingLevel = normalized;
    }
    void movePointer(int x, int y) {
        // A new pointing stroke ends an outstanding synthetic tap. Otherwise the button
        // gate drops this displacement after TrackpadMotion has already consumed it.
        // Stationary/rejected input keeps the normal pulse; a real drag owns no pulse.
        if (buttons != 0 && (x != 0 || y != 0)
                && Math.abs((long) x) <= 512 && Math.abs((long) y) <= 512
                && isReady() && pointerHandoff && pointerEligible.getAsBoolean()) {
            long owner = generation;
            clickPulse.cancel();
            if (generation != owner) return;
        }
        pointerPacing.move(x, y);
    }
    void endPointer(boolean complete) {
        if (complete) pointerPacing.finish(); else pointerPacing.cancel();
        // A finger lift ends quantization carry, not Android's mouse velocity history.
        compensation.clearResidual();
    }
    // Held drags and other direct mouse motion retain their existing delivery path.
    void move(int x, int y) {
        pointerPacing.cancel();
        compensation.clearResidual();
        if (isReady() && (x != 0 || y != 0)) send(buttons, x, y);
    }
    /**
     * The readiness prime again after a Pod shake (INAIR turns its Pod-motion pointer back on when a shake
     * ends; any mouse move turns it off). A +1/-1 pair, so the cursor ends where it was. Idle pointer only.
     */
    boolean primePointer() {
        if (!isReady() || !pointerHandoff || buttons != 0 || !pointerEligible.getAsBoolean()) return false;
        return send(0, 1, 0) && send(0, -1, 0);
    }
    void setPressed(boolean pressed) {
        pointerPacing.cancel();
        compensation.clearResidual();
        clickPulse.cancel();
        buttons = pressed ? 1 : 0;
        if (isReady()) send(buttons, 0, 0);
    }
    boolean scroll(int horizontal, int vertical) {
        if (!isReady() || buttons != 0 || horizontal==0&&vertical==0) return false;
        if (scrollNative(fd, horizontal, vertical) != 0) { postFailure(); return false; }
        return true;
    }
    void click(int button) {
        pointerPacing.cancel();
        compensation.clearResidual();
        if (!isReady()) {
            if(BuildConfig.DIAGNOSTICS) Log.w("INAIRTrackpad","Tap delivery rejected: mouse not ready");
            return;
        }
        clickPulse.click(button);
        if(BuildConfig.DIAGNOSTICS) Log.i("INAIRTrackpad","Tap mouse reports queued="+(fd>=0)
                +" button="+button+" pressMs="+TrackpadClickPulse.PRESS_MS+"; app action not confirmed");
    }
    private boolean send(int buttons, int x, int y) { return send(buttons, x, y, false); }
    private boolean send(int buttons, int x, int y, boolean compensate) {
        final int sessionFd = fd;
        final long sessionGeneration = generation;
        if (sessionFd < 0) return false;
        TrackpadAccelerationCompensation.Prepared prepared = null;
        if (x != 0 || y != 0) {
            try {
                // Actual dispatch, after pacing. Observe successful uncompensated motion too.
                long nowNs = System.nanoTime();
                prepared = buttons == 1 ? compensation.prepareHeld(nowNs, x, y)
                        : compensation.prepare(nowNs, x, y, compensate && buttons == 0);
                x = prepared.dx; y = prepared.dy;
            } catch (RuntimeException invalid) {
                postFailure(); return false;
            }
        }
        int result;
        try { result = reportNative(sessionFd, buttons, x, y); }
        catch (RuntimeException | LinkageError failed) {
            if (prepared != null) compensation.abort(prepared);
            postFailure(); return false;
        }
        if (result != 0) {
            if (prepared != null) compensation.abort(prepared);
            postFailure(); return false;
        }
        if (fd != sessionFd || generation != sessionGeneration) return false;
        // No optimistic state update or blind retry after an uncertain native write.
        if (prepared != null && !compensation.commit(prepared)) {
            postFailure(); return false;
        }
        if (BuildConfig.DIAGNOSTICS && SystemClock.uptimeMillis() <= diagnosticUntil) {
            diagnosticReports++;
            if (x != 0 || y != 0) diagnosticMoves++;
        }
        return true;
    }
    private void postFailure() {
        close();
        long failedGeneration=generation;
        // Deliver outside a view/input callback, never into a replacement mouse session.
        handler.post(() -> { if(generation==failedGeneration)failure.run(); });
    }
    void close() {
        pointerPacing.cancel();
        compensation.reset();
        generation++;
        if (fd >= 0) Log.i("INAIRTrackpad", "Closing virtual mouse id=" + observedDevice
                + " ready=" + ready + "; native motion recovery requires observation");
        handler.removeCallbacks(pump); ready = false; buttons = 0;
        // closeNative releases buttons; cancelling a pulse must not write a failed fd again.
        clickPulse.cancel();
        if (fd >= 0) { closeNative(fd); fd = -1; }
    }
    private static native int openNative();
    private static native int pollNative(int fd);
    private static native int reportNative(int fd, int buttons, int x, int y);
    private static native int scrollNative(int fd, int horizontal, int vertical);
    private static native void closeNative(int fd);
}
