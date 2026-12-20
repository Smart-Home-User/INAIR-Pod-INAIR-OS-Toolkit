package app.inairos.toolkit;

/**
 * Notices a deliberate back-and-forth shake of the Pod from its gyroscope (rad/s) and reports once the Pod is
 * still again. INAIR's own launcher recenters on a shake and, when the shake ends, turns its Pod-motion pointer
 * back on (cached launcher decompile, shake-airmouse-20261114); Toolkit then primes its trackpad mouse again.
 * Pure: no Android types, so the host tests can feed recorded or synthetic samples.
 */
final class PodShakeDetector {
    /** A swing counts once the Pod turns faster than this, in the opposite direction from the last swing. */
    static final float SWING_RAD_S = 3.0f;
    /** Alternating swings on one axis within {@link #WINDOW_NS}: two back-and-forth cycles. */
    static final int MIN_SWINGS = 4;
    static final long WINDOW_NS = 1_000_000_000L;
    /** Still means every axis below this for {@link #CALM_NS}. */
    static final float CALM_RAD_S = 1.0f;
    static final long CALM_NS = 300_000_000L;
    /** Longer than this without settling is not a shake gesture (walking, a vehicle): forget it, report nothing. */
    static final long MAX_SHAKE_NS = 15_000_000_000L;
    /** A sensor gap this long (paused or re-registered) starts over. */
    static final long GAP_NS = 500_000_000L;

    enum Event { NONE, STARTED, ENDED }

    private final long[][] swings = new long[3][MIN_SWINGS];
    private final int[] swingCount = new int[3], swingNext = new int[3], lastSign = new int[3];
    private boolean shaking, ignoreUntilCalm;
    private long lastAt = Long.MIN_VALUE, shakeStartedAt, calmSince = Long.MIN_VALUE;
    private int totalSwings;
    private float peak;
    private long lastDurationNs;
    private int lastSwings;
    private float lastPeak;

    Event sample(long timestampNs, float x, float y, float z) {
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) return Event.NONE;
        if (lastAt != Long.MIN_VALUE && (timestampNs <= lastAt || timestampNs - lastAt > GAP_NS)) reset();
        lastAt = timestampNs;
        float magnitude = Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z)));
        if (ignoreUntilCalm) {
            // After a too-long shake, nothing counts until the Pod has been still once.
            if (magnitude >= CALM_RAD_S) calmSince = Long.MIN_VALUE;
            else if (calmSince == Long.MIN_VALUE) calmSince = timestampNs;
            else if (timestampNs - calmSince >= CALM_NS) reset();
            return Event.NONE;
        }
        float[] axes = {x, y, z};
        boolean started = false;
        for (int axis = 0; axis < 3; axis++) {
            float value = axes[axis];
            int sign = value > SWING_RAD_S ? 1 : value < -SWING_RAD_S ? -1 : 0;
            if (sign == 0 || sign == lastSign[axis]) continue;
            lastSign[axis] = sign;
            if (shaking) { totalSwings++; continue; }
            long[] times = swings[axis];
            times[swingNext[axis]] = timestampNs;
            swingNext[axis] = (swingNext[axis] + 1) % MIN_SWINGS;
            if (swingCount[axis] < MIN_SWINGS) swingCount[axis]++;
            // The oldest of the last MIN_SWINGS swings is at swingNext once the ring is full.
            if (swingCount[axis] == MIN_SWINGS && timestampNs - times[swingNext[axis]] <= WINDOW_NS) started = true;
        }
        if (started) {
            shaking = true;
            shakeStartedAt = timestampNs;
            totalSwings = MIN_SWINGS;
            peak = magnitude;
            calmSince = Long.MIN_VALUE;
            return Event.STARTED;
        }
        if (!shaking) return Event.NONE;
        peak = Math.max(peak, magnitude);
        if (timestampNs - shakeStartedAt > MAX_SHAKE_NS) {
            reset();
            ignoreUntilCalm = true;
            lastAt = timestampNs;
            return Event.NONE;
        }
        if (magnitude >= CALM_RAD_S) {
            calmSince = Long.MIN_VALUE;
            return Event.NONE;
        }
        if (calmSince == Long.MIN_VALUE) calmSince = timestampNs;
        if (timestampNs - calmSince < CALM_NS) return Event.NONE;
        lastDurationNs = calmSince - shakeStartedAt;
        lastSwings = totalSwings;
        lastPeak = peak;
        reset();
        return Event.ENDED;
    }

    /** Forget everything, e.g. when the sensor stops or the mode changes. */
    void reset() {
        shaking = ignoreUntilCalm = false;
        calmSince = lastAt = Long.MIN_VALUE;
        totalSwings = 0;
        peak = 0f;
        for (int axis = 0; axis < 3; axis++) { swingCount[axis] = swingNext[axis] = lastSign[axis] = 0; }
    }

    boolean shaking() { return shaking; }
    /** Facts about the last ENDED shake, for the DEBUG log only. */
    long lastDurationMs() { return lastDurationNs / 1_000_000L; }
    int lastSwings() { return lastSwings; }
    float lastPeak() { return lastPeak; }
}
