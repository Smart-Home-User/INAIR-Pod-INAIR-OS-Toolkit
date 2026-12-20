package app.inairos.toolkit;

/** Feedback on the displayed estimate, not a calibrated sound-exposure alarm. */
final class SoundAlertPolicy {
    static final int NONE = 0;
    static final int HIGH = 1;
    static final int VERY_HIGH = 2;
    private static final long SUSTAIN_MS = 1200L;
    private static final long REMINDER_MS = 8000L;
    private int band;
    private int emittedBand;
    private long since;
    private long sampleAt = -1L;
    private long alertAt = -1L;

    synchronized int update(float estimate, long now) {
        if (!Float.isFinite(estimate) || now < 0L
                || (sampleAt >= 0L && now < sampleAt)) {
            breakContinuity();
            return NONE;
        }
        if (sampleAt >= 0L && now - sampleAt > 2000L) breakContinuity();
        sampleAt = now;
        int next = estimate >= 90f ? VERY_HIGH : estimate >= 85f ? HIGH : NONE;
        if (band == VERY_HIGH && estimate >= 87f) next = VERY_HIGH;
        else if (band == HIGH && estimate >= 82f && estimate < 90f) next = HIGH;
        if (next != band) {
            band = next;
            since = now;
            if (next == NONE) emittedBand = NONE;
        }
        if (band == NONE || now - since < SUSTAIN_MS) return NONE;
        boolean entering = band > emittedBand;
        boolean reminder = band == VERY_HIGH && emittedBand == VERY_HIGH;
        if (!entering && !reminder) return NONE;
        long cooldown = entering ? 2000L : REMINDER_MS;
        if (alertAt >= 0L && now - alertAt < cooldown) return NONE;
        emittedBand = band;
        alertAt = now;
        return band;
    }

    // Preserve rate limiting across invalid audio or pause/reopen; no queued timers.
    synchronized void breakContinuity() {
        band = NONE;
        emittedBand = NONE;
        sampleAt = -1L;
        since = 0L;
    }

    synchronized void reset() {
        breakContinuity();
        alertAt = -1L;
    }
}
