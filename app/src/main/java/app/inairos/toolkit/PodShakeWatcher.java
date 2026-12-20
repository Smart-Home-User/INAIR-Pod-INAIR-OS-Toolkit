package app.inairos.toolkit;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * Listens to the Pod's gyroscope only while Pod Trackpad mode is the active custom mode, and reports each
 * finished shake once. Main thread only. Nothing is stored; the sensor is released whenever the mode ends.
 */
final class PodShakeWatcher {
    interface Listener { void onShakeEnded(); }

    private static final String TAG = "INAIRShake";
    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final PodShakeDetector detector = new PodShakeDetector();
    private SensorManager manager;
    private Sensor gyroscope;
    private boolean registered;

    private final SensorEventListener sensorListener = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent event) {
            if (!registered || event.values == null || event.values.length < 3) return;
            PodShakeDetector.Event result = detector.sample(event.timestamp,
                    event.values[0], event.values[1], event.values[2]);
            if (result == PodShakeDetector.Event.STARTED) {
                if (BuildConfig.DIAGNOSTICS) Log.d(TAG, "shake started");
            } else if (result == PodShakeDetector.Event.ENDED) {
                Log.i(TAG, "shake ended swings=" + detector.lastSwings() + " peakRadS="
                        + Math.round(detector.lastPeak() * 10f) / 10f + " durationMs=" + detector.lastDurationMs());
                listener.onShakeEnded();
            }
        }
        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
    };

    PodShakeWatcher(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    /** Idempotent. Register while Trackpad mode is active; release otherwise. */
    void setActive(boolean active) {
        if (active == registered) return;
        if (!active) {
            registered = false;
            detector.reset();
            if (manager != null) manager.unregisterListener(sensorListener);
            if (BuildConfig.DIAGNOSTICS) Log.d(TAG, "watch stopped");
            return;
        }
        if (manager == null) {
            manager = context.getSystemService(SensorManager.class);
            gyroscope = manager == null ? null : manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        }
        if (gyroscope == null) {
            Log.w(TAG, "No gyroscope; shake switch-back unavailable");
            return;
        }
        detector.reset();
        registered = manager.registerListener(sensorListener, gyroscope, SensorManager.SENSOR_DELAY_GAME, main);
        if (BuildConfig.DIAGNOSTICS) Log.d(TAG, "watch " + (registered ? "started" : "unavailable"));
    }

    boolean isActive() { return registered; }
}
