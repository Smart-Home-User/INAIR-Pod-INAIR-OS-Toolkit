package app.inairos.toolkit;

/** Bounded background request, one foreground opening, and live-state confirmation. */
final class ShizukuAutomationAttempt {
    static final long BACKGROUND_GRACE_MS = 30_000L;
    static final long TIMEOUT_MS = 45_000L;
    enum Step { WAIT, SEND, OPEN, MISSING_KEY, TIMED_OUT }
    private long beganAt, backgroundAt = -1L;
    private boolean opened;

    void begin(long now) {
        if (now < 0L) throw new IllegalArgumentException("Negative start time");
        beganAt = now;
        backgroundAt = -1L;
        opened = false;
    }

    boolean sent() { return backgroundAt >= 0L; }

    Step next(long now, boolean hasKey) {
        if (now < beganAt || now - beganAt >= TIMEOUT_MS) return Step.TIMED_OUT;
        if (!hasKey) return Step.MISSING_KEY;
        if (backgroundAt < 0L) {
            backgroundAt = now;
            return Step.SEND;
        }
        if (!opened && now - backgroundAt >= BACKGROUND_GRACE_MS) {
            opened = true;
            return Step.OPEN;
        }
        return Step.WAIT;
    }
}
