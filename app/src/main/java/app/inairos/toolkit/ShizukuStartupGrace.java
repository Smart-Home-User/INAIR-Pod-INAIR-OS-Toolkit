package app.inairos.toolkit;

/** Pure timing policy for a bounded Shizuku startup window; never starts a service. */
final class ShizukuStartupGrace {
    static final long DURATION_MS = 90_000L;
    private static final int FAST_ATTEMPTS = 6;
    private static final long MAX_DELAY_MS = 8_000L;

    private ShizukuStartupGrace() {}

    static long remainingMs(long startedAt, long now) {
        if (startedAt < 0L || now < startedAt) return 0L;
        long elapsed = now - startedAt;
        return elapsed >= DURATION_MS ? 0L : DURATION_MS - elapsed;
    }

    static long latestStart(int currentBoot, int restoreBoot, long restoreAt,
            int requestBoot, long requestAt) {
        return Math.max(currentBoot == restoreBoot ? restoreAt : -1L,
                currentBoot == requestBoot ? requestAt : -1L);
    }

    /** Negative means pause active retries; a future Binder event can still reconnect. */
    static long retryDelayMs(int attempt, long graceRemainingMs) {
        if (attempt <= FAST_ATTEMPTS) {
            return Math.min(MAX_DELAY_MS, 500L << Math.min(4, Math.max(0, attempt - 1)));
        }
        return graceRemainingMs > 0L ? Math.min(MAX_DELAY_MS, graceRemainingMs) : -1L;
    }
}
