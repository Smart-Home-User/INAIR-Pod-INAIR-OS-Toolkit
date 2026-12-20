package app.inairos.toolkit;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

/** Short-lived microphone sampler used only while the Sound Meter is visible. */
final class SoundMeter {
    static final int UNAVAILABLE_CAPTURE = 1;
    static final int UNAVAILABLE_BUILT_IN_MIC = 2;
    static final int UNAVAILABLE_EXTERNAL_SESSION = 3;
    static final int UNAVAILABLE_WRONG_ROUTE = 4;
    static final int STATUS_IDLE = 0;
    static final int STATUS_VALIDATING = 1;
    static final int STATUS_READY = SoundMeasurement.READY;
    static final int STATUS_NO_SIGNAL = SoundMeasurement.NO_SIGNAL;
    static final int STATUS_OVERLOAD = SoundMeasurement.OVERLOAD;
    static final int STATUS_FEEDBACK_SUPPRESSED = 5;

    interface Listener {
        void onLevel(float estimatedDb, float minimumDb, float maximumDb);
        /** With the buffer's own level (offset included, no time weighting) and length, for a true Leq. */
        default void onLevel(float estimatedDb, float minimumDb, float maximumDb, float bufferDb, double seconds) {
            onLevel(estimatedDb, minimumDb, maximumDb);
        }
        void onUnavailable(int reason);
        default void onStatus(int status) {}
        /** The recording path that actually opened, as a {@link SoundInputChoice} code. */
        default void onInput(int input, int sampleRate) {}
    }

    private static final String TAG = "INAIRSoundMeter";
    // One measurement input: Raw (unprocessed, 48 kHz) first; the others are only recovery fallbacks when the
    // device does not offer Raw or it fails. Order matches SoundInputChoice codes.
    // A successfully opened recorder does not establish signal or calibration.
    private static final int[][] INPUT_CONFIGS = {
            {MediaRecorder.AudioSource.VOICE_RECOGNITION, 16_000},
            {MediaRecorder.AudioSource.MIC, 48_000},
            {MediaRecorder.AudioSource.UNPROCESSED, 48_000},
            {MediaRecorder.AudioSource.CAMCORDER, 48_000}
    };
    private static final long DISPLAY_CHECK_INTERVAL_MS = 500L;
    private static final long ROUTE_GRACE_MS = 4_000L;
    private static final double DEAD_STREAM_SECONDS = 3d;
    private static final int READ_BUFFER_FRAMES = 2048;
    private final Context context;
    private final Listener listener;
    private final java.util.function.BooleanSupplier foregroundPreview;
    // The same monitor protects ownership transitions AND callback dispatch, so
    // stop/restart cannot slip between checking a generation and delivering it.
    private final SoundSession sessions = new SoundSession();
    private Capture activeCapture;
    private volatile int status = STATUS_IDLE;

    private static final class Capture {
        final long generation;
        final AudioDeviceInfo preferredDevice;
        final int[] inputOrder;
        volatile AudioRecord recorder;
        int inputConfigIndex;
        int source;
        int sampleRate;
        int recorderBufferFrames;
        final SoundFeedbackSuppression feedback = new SoundFeedbackSuppression();
        String profile = "";
        String profileLabel = "";
        boolean profileRemembered;
        float offsetDb;
        int weighting = SoundWeighting.A;
        int response = SoundResponse.SLOW;
        /** The high-pitch correction for the Pod's microphone (Auto by default, Off in Utilities or Meter Settings). */
        boolean trebleBoost = true;
        boolean overloaded; // For the start / end log lines
        long overloadSince;
        SoundMeasurement measurement = new SoundMeasurement();

        Capture(long generation, AudioDeviceInfo preferredDevice, int[] inputOrder) {
            this.generation = generation;
            this.preferredDevice = preferredDevice;
            this.inputOrder = inputOrder;
        }
    }

    SoundMeter(Context context, Listener listener) {
        this(context,listener,null);
    }
    private SoundMeter(Context context,Listener listener,java.util.function.BooleanSupplier visible) {
        this.context=context.getApplicationContext();this.listener=listener;foregroundPreview=visible;
    }
    static SoundMeter forForegroundPreview(Context context,Listener listener,java.util.function.BooleanSupplier visible) {
        if(visible==null)throw new IllegalArgumentException("Foreground gate required");
        return new SoundMeter(context,listener,visible);
    }
    boolean captureAllowed() {
        if(foregroundPreview==null)return !ExternalDisplayMonitor.isExternalOrMiracastActive(context);
        try{return foregroundPreview.getAsBoolean();}catch(RuntimeException unavailable){return false;}
    }
    String verifiedCalibrationProfile() {
        synchronized(sessions){return activeCapture!=null&&sessions.isCurrent(activeCapture.generation)
                &&activeCapture.profileRemembered&&(status==STATUS_READY||status==STATUS_OVERLOAD)?activeCapture.profile:"";} // Still the same input while over range
    }

    boolean start() {
        synchronized (sessions) {
            if (activeCapture != null && sessions.isCurrent(activeCapture.generation)) return true;
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                listener.onUnavailable(UNAVAILABLE_CAPTURE);
                return false;
            }
            if (!captureAllowed()) {
                listener.onUnavailable(UNAVAILABLE_EXTERNAL_SESSION);
                return false;
            }
            AudioDeviceInfo builtIn = findBuiltInMicrophone();
            if (builtIn == null) {
                listener.onUnavailable(UNAVAILABLE_BUILT_IN_MIC);
                return false;
            }
            Capture capture = new Capture(sessions.start(), builtIn,
                    SoundInputChoice.order(SoundInputChoice.RAW));
            capture.weighting = AppPreferences.getSoundMeterWeighting(context);
            capture.response = AppPreferences.getSoundMeterResponse(context);
            capture.trebleBoost = AppPreferences.isSoundMeterTrebleBoost(context);
            capture.measurement = measurementFor(capture);
            activeCapture = capture;
            setStatusLocked(STATUS_VALIDATING);
            if (!sessions.isCurrent(capture.generation)) return false;
            if (!openNextRecorder(capture)) {
                finishCapture(capture, UNAVAILABLE_CAPTURE);
                return false;
            }
            Thread worker = new Thread(() -> sampleLoop(capture), "inair-sound-meter");
            worker.setDaemon(true);
            worker.start();
            return true;
        }
    }

    void stop() {
        synchronized (sessions) {
            Capture capture = activeCapture;
            sessions.stop();
            activeCapture = null;
            closeRecorder(capture);
            setStatusLocked(STATUS_IDLE);
        }
    }

    void resetRange() {
        synchronized (sessions) {
            if (activeCapture != null) activeCapture.measurement.resetRange();
        }
    }

    /** A / C / Z weighting for the live reading (starts its average and min/max over). */
    void setWeighting(int weighting) {
        synchronized (sessions) {
            if (activeCapture == null) return;
            activeCapture.weighting = SoundWeighting.sanitize(weighting);
            activeCapture.measurement.setWeighting(activeCapture.weighting);
        }
    }

    /** The high-pitch correction Auto or Off for the live reading (its average and min/max start over). */
    void setTrebleBoost(boolean on) {
        synchronized (sessions) {
            if (activeCapture == null) return;
            activeCapture.trebleBoost = on;
            activeCapture.measurement.setTrebleBoost(on);
        }
    }

    private static SoundMeasurement measurementFor(Capture capture) {
        SoundMeasurement measurement = new SoundMeasurement(capture.weighting, capture.response);
        measurement.setTrebleBoost(capture.trebleBoost);
        return measurement;
    }

    /** Slow / Fast time weighting for the live reading (its min/max start over). */
    void setResponse(int response) {
        synchronized (sessions) {
            if (activeCapture == null) return;
            activeCapture.response = SoundResponse.sanitize(response);
            activeCapture.measurement.setResponse(activeCapture.response);
        }
    }

    /**
     * The Pod's Meter Settings page changed the offset for this verified live input: it applies to the next
     * buffer (the min/max start over). Refused for any other input than the one being measured.
     */
    boolean setCalibrationOffset(String profile, float offsetDb) {
        synchronized (sessions) {
            Capture capture = activeCapture;
            if (capture == null || !sessions.isCurrent(capture.generation) || !capture.profileRemembered
                    || profile == null || profile.isEmpty() || !profile.equals(capture.profile)) return false;
            capture.offsetDb = SoundCalibrationProfile.clampOffset(offsetDb);
            capture.measurement.resetRange();
            return true;
        }
    }

    boolean isRunning() {
        synchronized (sessions) {
            return activeCapture != null && sessions.isCurrent(activeCapture.generation);
        }
    }

    int getStatus() { return status; }

    /**
     * Call immediately before haptic feedback. Discards the requested interval
     * (at most five seconds), then drains queued audio. No levels/extrema are
     * published while suppressed; the UI should retain its last valid reading.
     */
    void suppressFeedbackSamples(long durationMs) {
        synchronized (sessions) {
            Capture capture = activeCapture;
            if (capture == null || !sessions.isCurrent(capture.generation)) return;
            if (!capture.feedback.suppress(SystemClock.elapsedRealtime(), durationMs,
                    Math.max(READ_BUFFER_FRAMES, capture.recorderBufferFrames))) return;
            capture.measurement.resetAveraging();
            setStatusLocked(STATUS_FEEDBACK_SUPPRESSED);
        }
    }

    private void sampleLoop(Capture capture) {
        short[] buffer = new short[READ_BUFFER_FRAMES];
        long routeDeadline = SystemClock.elapsedRealtime() + ROUTE_GRACE_MS;
        long nextDisplayCheck = SystemClock.elapsedRealtime() + DISPLAY_CHECK_INTERVAL_MS;
        double silentSeconds = 0d;
        int readErrors = 0;
        int unavailableReason = UNAVAILABLE_CAPTURE;
        try {
            while (sessions.isCurrent(capture.generation)) {
                if(foregroundPreview!=null&&!captureAllowed()){unavailableReason=UNAVAILABLE_CAPTURE;break;}
                AudioRecord current = capture.recorder;
                if (current == null) break;
                long now = SystemClock.elapsedRealtime();
                if (now >= nextDisplayCheck) {
                    nextDisplayCheck = now + DISPLAY_CHECK_INTERVAL_MS;
                    if (!captureAllowed()) {
                        unavailableReason = UNAVAILABLE_EXTERNAL_SESSION;
                        break;
                    }
                }
                int count;
                try { count = current.read(buffer, 0, buffer.length); }
                catch (RuntimeException error) { count = AudioRecord.ERROR_INVALID_OPERATION; }
                if (!sessions.isCurrent(capture.generation)) break;
                if (count <= 0) {
                    publishStatus(capture, STATUS_VALIDATING);
                    if (++readErrors < 6) continue;
                    if (!switchToNextRecorder(capture, current)) break;
                    routeDeadline = SystemClock.elapsedRealtime() + ROUTE_GRACE_MS;
                    readErrors = 0;
                    silentSeconds = 0d;
                    continue;
                }
                readErrors = 0;
                AudioDeviceInfo routed = current.getRoutedDevice();
                if (routed == null && SystemClock.elapsedRealtime() < routeDeadline) {
                    publishStatus(capture, STATUS_VALIDATING);
                    continue;
                }
                if (routed == null || !routed.isSource()
                        || routed.getType() != AudioDeviceInfo.TYPE_BUILTIN_MIC) {
                    if (!switchToNextRecorder(capture, current)) {
                        unavailableReason = UNAVAILABLE_WRONG_ROUTE;
                        break;
                    }
                    routeDeadline = SystemClock.elapsedRealtime() + ROUTE_GRACE_MS;
                    silentSeconds = 0d;
                    continue;
                }
                SoundMeasurement.Reading reading;
                synchronized (sessions) {
                    if (!sessions.isCurrent(capture.generation)) break;
                    if (capture.feedback.discard(SystemClock.elapsedRealtime(), count)) {
                        // Keep draining normally, but never feed actuator noise
                        // into energy, extrema, signal classification or alerts.
                        silentSeconds = 0d;
                        setStatusLocked(STATUS_FEEDBACK_SUPPRESSED);
                        continue;
                    }
                    String profile = SoundCalibrationProfile.key(capture.source,
                            capture.sampleRate, routed.getType(), routed.getId(),
                            String.valueOf(routed.getProductName()), routed.getAddress(),
                            Build.FINGERPRINT);
                    if (!profile.equals(capture.profile)) {
                        if (!capture.profile.isEmpty()) {
                            // A built-in route can change without replacing the
                            // recorder. Never carry alert continuity across it.
                            setStatusLocked(STATUS_VALIDATING);
                            if (!sessions.isCurrent(capture.generation)) break;
                        }
                        capture.profile = profile;
                        capture.profileLabel = sourceLabel(capture.source) + " / "
                                + capture.sampleRate + " Hz / built-in mic";
                        capture.profileRemembered = false;
                        capture.offsetDb = AppPreferences.getSoundMeterCalibrationOffset(context, profile);
                        capture.measurement = measurementFor(capture);
                        silentSeconds = 0d;
                    }
                    reading = capture.measurement.update(buffer, count,
                            capture.sampleRate, capture.offsetDb);
                    if (reading.status == STATUS_READY && !capture.profileRemembered) {
                        AppPreferences.rememberSoundMeterCalibrationProfile(
                                context, capture.profile, capture.profileLabel);
                        capture.profileRemembered = true;
                    }
                    // Log only when overload starts and ends (with how long it lasted), never per buffer.
                    boolean overloadNow = reading.status == STATUS_OVERLOAD;
                    if (overloadNow != capture.overloaded) {
                        long changedAt = SystemClock.elapsedRealtime();
                        if (overloadNow) Log.i(TAG, "Microphone overload started");
                        else Log.i(TAG, "Microphone overload ended after " + (changedAt - capture.overloadSince) + " ms");
                        capture.overloaded = overloadNow;
                        capture.overloadSince = changedAt;
                    }
                    setStatusLocked(reading.status);
                    // A listener may synchronously stop/restart from onStatus.
                    // An overloaded buffer still delivers its (possibly low) reading.
                    if ((reading.status == STATUS_READY || overloadNow) && sessions.isCurrent(capture.generation)
                            && !capture.feedback.isPending()) {
                        listener.onLevel(reading.db, reading.minimumDb, reading.maximumDb, reading.bufferDb,
                                reading.seconds);
                    }
                }
                silentSeconds = reading.status == STATUS_NO_SIGNAL
                        ? silentSeconds + count / (double) capture.sampleRate : 0d;
                if (silentSeconds >= DEAD_STREAM_SECONDS) {
                    if (!switchToNextRecorder(capture, current)) break;
                    routeDeadline = SystemClock.elapsedRealtime() + ROUTE_GRACE_MS;
                    silentSeconds = 0d;
                }
            }
        } catch (RuntimeException error) {
            if (sessions.isCurrent(capture.generation)) {
                Log.w(TAG, "Microphone sampling became unavailable", error);
            }
        } finally {
            finishCapture(capture, unavailableReason);
        }
    }

    /** Called under the ownership monitor; never borrows another session's recorder. */
    private boolean openNextRecorder(Capture capture) {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) return false;
        AudioManager audio = context.getSystemService(AudioManager.class);
        while (capture.inputConfigIndex < capture.inputOrder.length) {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) return false;
            int config = capture.inputOrder[capture.inputConfigIndex++];
            int source = INPUT_CONFIGS[config][0];
            int rate = INPUT_CONFIGS[config][1];
            if (source == MediaRecorder.AudioSource.UNPROCESSED && (audio == null
                    || !"true".equalsIgnoreCase(audio.getProperty(
                            AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)))) continue;
            AudioRecord candidate = null;
            try {
                int minimumBuffer = AudioRecord.getMinBufferSize(rate,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (minimumBuffer <= 0) continue;
                candidate = new AudioRecord.Builder()
                        .setAudioSource(source)
                        .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate)
                                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                        .setBufferSizeInBytes(Math.max(minimumBuffer * 2, 8192)).build();
                if (candidate.getState() != AudioRecord.STATE_INITIALIZED) {
                    candidate.release();
                    continue;
                }
                // Some firmware rejects this preference but still routes to the
                // built-in microphone. Validate the actual route after reading.
                candidate.setPreferredDevice(capture.preferredDevice);
                candidate.startRecording();
                if (candidate.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING
                        || candidate.getSampleRate() <= 0) {
                    candidate.release();
                    continue;
                }
                capture.source = candidate.getAudioSource();
                capture.sampleRate = candidate.getSampleRate();
                capture.recorderBufferFrames = Math.max(READ_BUFFER_FRAMES,
                        candidate.getBufferSizeInFrames());
                capture.feedback.reserveDrain(capture.recorderBufferFrames);
                capture.profile = "";
                capture.profileRemembered = false;
                capture.offsetDb = 0f;
                capture.measurement = measurementFor(capture); // Keeps Slow / Fast
                capture.recorder = candidate;
                Log.i(TAG, "Started microphone source=" + capture.source
                        + " rate=" + capture.sampleRate);
                if (sessions.isCurrent(capture.generation)) {
                    listener.onInput(inputCode(capture.source), capture.sampleRate);
                }
                return true;
            } catch (SecurityException denied) {
                // Authorization can change after checking; another input path cannot restore it.
                if (candidate != null) {
                    try { candidate.release(); }
                    catch (RuntimeException ignored) {}
                }
                Log.w(TAG, "Microphone permission unavailable");
                return false;
            } catch (RuntimeException error) {
                Log.w(TAG, "Microphone input path unavailable source=" + source + " rate=" + rate, error);
                if (candidate != null) {
                    try { candidate.release(); }
                    catch (RuntimeException ignored) {}
                }
            }
        }
        return false;
    }

    private boolean switchToNextRecorder(Capture capture, AudioRecord failed) {
        synchronized (sessions) {
            if (!sessions.isCurrent(capture.generation) || capture.recorder != failed) return false;
            closeRecorder(capture);
            setStatusLocked(STATUS_VALIDATING);
            return sessions.isCurrent(capture.generation) && openNextRecorder(capture);
        }
    }

    private void publishStatus(Capture capture, int next) {
        synchronized (sessions) {
            if (sessions.isCurrent(capture.generation)) setStatusLocked(next);
        }
    }

    private void setStatusLocked(int next) {
        if (status == next) return;
        status = next;
        listener.onStatus(next);
    }

    private void finishCapture(Capture capture, int reason) {
        synchronized (sessions) {
            // Only this capture's handle is released, even after stop + new start.
            closeRecorder(capture);
            if (!sessions.finish(capture.generation)) return;
            activeCapture = null;
            status = STATUS_IDLE;
            listener.onUnavailable(reason);
        }
    }

    private static void closeRecorder(Capture capture) {
        if (capture == null) return;
        AudioRecord current = capture.recorder;
        capture.recorder = null;
        if (current == null) return;
        try { current.stop(); }
        catch (RuntimeException ignored) {}
        try { current.release(); }
        catch (RuntimeException ignored) {}
    }

    static int inputCode(int source) {
        if (source == MediaRecorder.AudioSource.VOICE_RECOGNITION) return SoundInputChoice.VOICE;
        if (source == MediaRecorder.AudioSource.MIC) return SoundInputChoice.MIC;
        if (source == MediaRecorder.AudioSource.UNPROCESSED) return SoundInputChoice.RAW;
        if (source == MediaRecorder.AudioSource.CAMCORDER) return SoundInputChoice.CAMERA;
        return SoundInputChoice.UNKNOWN;
    }

    /** Whether the device reports support for the unprocessed recording path. */
    static boolean unprocessedSupported(Context context) {
        AudioManager audio = context.getSystemService(AudioManager.class);
        try {
            return audio != null && "true".equalsIgnoreCase(audio.getProperty(
                    AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private AudioDeviceInfo findBuiltInMicrophone() {
        AudioManager audio = context.getSystemService(AudioManager.class);
        if (audio == null) return null;
        for (AudioDeviceInfo device : audio.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
            if (device != null && device.isSource()
                    && device.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC) return device;
        }
        return null;
    }

    private static String sourceLabel(int source) {
        // Matches the input names on the Pod and Utilities page; the rate follows in the label.
        if (source == MediaRecorder.AudioSource.VOICE_RECOGNITION) return "Voice processing";
        if (source == MediaRecorder.AudioSource.UNPROCESSED) return "Raw, no processing";
        if (source == MediaRecorder.AudioSource.CAMCORDER) return "Camera input";
        return "Standard";
    }
}
