package app.inairos.toolkit;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/**
 * Apply the active remote's orientation to its controls, options and review pages, regardless of
 * emitter. Only an on-screen Automatic page needs a sensor. The host turns picture and input together.
 */
final class IrPageFlip implements SensorEventListener {
    interface Sink { void flipped(boolean flipped); }

    /** Gravity along the screen's up axis (m/s²): below FLIP_AT the top edge points down; above UPRIGHT_AT, up. */
    static final float FLIP_AT = -2.5f, UPRIGHT_AT = 2.5f;

    private final Context context;
    private final Sink sink;
    private boolean listening, tilted, auto;

    IrPageFlip(Context context, Sink sink) {
        this.context = context.getApplicationContext();
        this.sink = sink;
    }

    /** Tilt with a dead band, so a Pod lying flat keeps its last way up (pure). */
    static boolean tilted(boolean was, float upAxis) {
        if (upAxis < FLIP_AT) return true;
        if (upAxis > UPRIGHT_AT) return false;
        return was;
    }

    /** Whether the page shows turned over (pure). */
    static boolean decide(int mode, boolean active, boolean tilted) {
        return active && (mode == IrRemotes.FLIP_ALWAYS || mode == IrRemotes.FLIP_AUTO && tilted);
    }

    /** Null means the remote's flow is no longer visible. Main thread only. */
    void update(IrRemotes.Remote remote) {
        int mode = remote == null ? IrRemotes.FLIP_NEVER : remote.flip;
        auto = mode == IrRemotes.FLIP_AUTO;
        listen(auto);
        // Re-send on a new picture in case the helper restarted.
        sink.flipped(decide(mode, remote != null, tilted));
    }

    private void listen(boolean on) {
        if (on == listening) return;
        SensorManager sensors = context.getSystemService(SensorManager.class);
        Sensor accel = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (on && accel != null) listening = sensors.registerListener(this, accel, SensorManager.SENSOR_DELAY_UI);
        else if (!on && sensors != null) {
            sensors.unregisterListener(this);
            listening = false;
        }
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (!auto || event.values.length < 2) return;
        boolean now = tilted(tilted, event.values[1]);
        if (now == tilted) return;
        tilted = now;
        sink.flipped(decide(IrRemotes.FLIP_AUTO, auto, tilted));
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
}
