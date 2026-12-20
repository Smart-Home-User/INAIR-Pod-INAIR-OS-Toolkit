package app.inairos.toolkit;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.Arrays;

/** Activity-owned use of the existing Draw input stream. No gesture runs while this recorder owns it. */
final class SketchpadPracticeInput implements DrawModeController.Recorder {
    interface Listener {
        void practiceStateChanged();
        void practicePath(float[] points, boolean finished);
    }

    private static final long SWITCH_TIMEOUT_MS = 2500L, IDLE_TIMEOUT_MS = 60000L;
    private final Context context;
    private final PrivilegeBridge bridge;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private AppPreferences.ControllerState priorState;
    private String priorMode;
    private boolean active, ready, contactInProgress;
    private String status = "";
    private final Runnable switchTimeout = () -> finish(true, "Couldn’t start drawing. Try again.");
    private final Runnable idleTimeout = () -> finish(true, "Drawing paused. Tap Start drawing to resume.");

    private final PrivilegeBridge.GestureListener modes = new PrivilegeBridge.GestureListener() {
        @Override public void onModeChanged(String mode, String hint, int displayId) {
            if (!active) return;
            if ("DRAW".equals(mode)) confirmDraw();
            else if (ready) finish(false,"Drawing stopped after switching gesture modes.");
        }
        @Override public void onNativeTrackpad(int displayId) {
            if (active && ready) finish(false,"Drawing stopped after returning to Native Air Mouse.");
        }
        @Override public void onControllerStopped() {
            if (active) finish(false,"Start Toolkit controls to draw again.");
        }
        @Override public void onGestureActivationUnavailable() {
            if (active) finish(false,"Toolkit controls couldn’t acquire the Pod touchscreen.");
        }
    };

    SketchpadPracticeInput(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.bridge = PrivilegeBridge.get(context);
        this.listener = listener;
    }

    boolean active() { return active; }
    boolean ready() { return ready; }
    boolean contactInProgress() { return contactInProgress; }
    String status() { return status; }

    void toggle() {
        if (active) { finish(true, ""); return; }
        priorState = AppPreferences.getControllerState(context);
        if (!bridge.isConnected() || !ExternalDisplayMonitor.isExternalOrMiracastActive(context)
                || (priorState != AppPreferences.ControllerState.ACTIVE
                && priorState != AppPreferences.ControllerState.NATIVE)) {
            status = "Connect an external display and start Toolkit controls to draw.";
            listener.practiceStateChanged();
            return;
        }
        if (DrawModeController.recorder() != null) {
            status = "Finish the other Draw session first.";
            listener.practiceStateChanged();
            return;
        }
        priorMode = AppPreferences.getGestureMode(context);
        active = true;
        ready = false;
        status = "Connecting to Pod…";
        DrawModeController.setRecorder(this);
        bridge.addGestureListener(modes);
        int draw = GestureModeOrder.ordinalOf("DRAW");
        GestureModeOrder current = GestureModeSettings.cycle(context);
        if (!current.isShown(draw)) {
            int[] withDraw = Arrays.copyOf(current.shown(), current.shown().length + 1);
            withDraw[withDraw.length - 1] = draw;
            bridge.configureGestureModes(withDraw);
        }
        bridge.setDrawLivePreview(true);
        bridge.setGestureMode("DRAW");
        if (priorState == AppPreferences.ControllerState.NATIVE)
            bridge.setRawGestureState(RawPodInputController.STATE_ACTIVE);
        if (priorState == AppPreferences.ControllerState.ACTIVE && "DRAW".equals(priorMode)) confirmDraw();
        else main.postDelayed(switchTimeout, SWITCH_TIMEOUT_MS);
        listener.practiceStateChanged();
    }

    private void confirmDraw() {
        ready = true;
        main.removeCallbacks(switchTimeout);
        status = "";
        keepAlive();
        listener.practiceStateChanged();
    }

    void stop() { finish(true, ""); }

    private void finish(boolean restore, String message) {
        if (!active) return;
        active = ready = contactInProgress = false;
        main.removeCallbacks(switchTimeout);
        main.removeCallbacks(idleTimeout);
        bridge.removeGestureListener(modes);
        if (DrawModeController.recorder() == this) {
            // Disable the recorder stream and restore mode before releasing the local callback.
            GestureModeSettings.refresh(context);
            if (restore && bridge.isConnected()) {
                if (priorMode != null && !priorMode.isEmpty() && !"DRAW".equals(priorMode))
                    bridge.setGestureMode(priorMode);
                if (priorState == AppPreferences.ControllerState.NATIVE)
                    bridge.setRawGestureState(RawPodInputController.STATE_NATIVE);
            }
            bridge.setDrawLivePreview(false);
            DrawModeController.setRecorder(null);
        }
        status = message;
        listener.practicePath(null, false);
        listener.practiceStateChanged();
    }

    @Override public void sample(float[] points, float[][] fingerPaths, int fingers) {
        if (!ready) return;
        contactInProgress = false;
        keepAlive();
        listener.practicePath(fingers == 1 ? points : null, fingers == 1);
    }
    @Override public void tap(float[] points) {
        contactInProgress = false;
        if (ready && points != null && points.length >= 2) {
            keepAlive();
            listener.practicePath(new float[]{points[0], points[1]}, true);
        }
    }
    @Override public void retry() {}
    @Override public void discard() {
        if (!ready) return;
        contactInProgress = false;
        listener.practicePath(null, false);
    }
    @Override public void done() { if (ready) finish(true, ""); }
    @Override public void progress(float[] points, float[][] fingerPaths, int fingers) {
        if (!ready) return;
        contactInProgress = true;
        keepAlive();
        listener.practicePath(fingers == 1 ? points : null, false);
    }

    private void keepAlive() {
        main.removeCallbacks(idleTimeout);
        main.postDelayed(idleTimeout, IDLE_TIMEOUT_MS);
    }
}
