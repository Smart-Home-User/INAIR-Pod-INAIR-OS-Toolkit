package app.inairos.toolkit;

/** Bounded haptic quiet window followed by consumption of already queued audio. */
final class SoundFeedbackSuppression {
    static final long MAX_DURATION_MS = 5_000L;
    private long quietUntilMs = Long.MIN_VALUE;
    private long drainFrames;
    private boolean drainStarted;

    synchronized boolean suppress(long nowMs, long durationMs, int recorderBufferFrames) {
        if (durationMs <= 0L) return false;
        long bounded = Math.min(MAX_DURATION_MS, durationMs);
        long until = nowMs > Long.MAX_VALUE - bounded ? Long.MAX_VALUE : nowMs + bounded;
        quietUntilMs = Math.max(quietUntilMs, until);
        reserveDrain(recorderBufferFrames);
        return true;
    }

    synchronized void reserveDrain(int recorderBufferFrames) {
        if (!isPending()) return;
        drainFrames = Math.max(drainFrames, Math.max(1, recorderBufferFrames));
        drainStarted = false;
    }

    synchronized boolean isPending() { return quietUntilMs != Long.MIN_VALUE; }

    /** Call only after a successful read, before any measurement or alert update. */
    synchronized boolean discard(long nowMs, int readFrames) {
        if (!isPending()) return false;
        if (readFrames <= 0) return true;
        if (nowMs < quietUntilMs) return true;
        // Do not assume a read completed after the timer contains fresh audio:
        // a delayed worker may hold one in-flight read AND a full queued buffer.
        // Discard that boundary read before spending the queue-drain budget.
        if (!drainStarted) {
            drainStarted = true;
            return true;
        }
        if (drainFrames > 0L) {
            drainFrames = Math.max(0L, drainFrames - readFrames);
            return true;
        }
        quietUntilMs = Long.MIN_VALUE;
        return false;
    }
}
