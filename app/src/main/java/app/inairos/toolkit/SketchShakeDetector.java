package app.inairos.toolkit;

/** Shared accelerometer thresholds for the two Sketchpad clear prompts. */
final class SketchShakeDetector {
    private int peaks;
    private long lastPeak;
    private long cooldownUntil;
    private boolean aboveThreshold;

    boolean sample(float gravity, long now, boolean allowed) {
        if (gravity < 1.5f) aboveThreshold = false;
        if (!allowed || now < cooldownUntil || !(gravity >= 2.4f) || aboveThreshold) return false;
        aboveThreshold = true;
        peaks = now - lastPeak > 1100L ? 1 : peaks + 1;
        lastPeak = now;
        if (peaks < 3) return false;
        peaks = 0;
        startCooldown(now);
        return true;
    }

    void startCooldown(long now) { cooldownUntil = now + 2500L; }

    void resetPeaks() {
        peaks = 0;
        aboveThreshold = false;
    }
}
