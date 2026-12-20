package app.inairos.toolkit;

/** Bounded, read-only readiness checks; a timed-out reply cannot complete another check. */
final class StartupReadinessProbe {
    static final int MAX_ATTEMPTS = 12;
    private int generation;
    private int attempts;
    private boolean pending;

    int begin() {
        if (pending || attempts >= MAX_ATTEMPTS) return -1;
        attempts++;
        pending = true;
        return ++generation;
    }

    boolean finish(int ticket) {
        if (!pending || ticket != generation) return false;
        pending = false;
        return true;
    }

    boolean canRetry(int ticket) {
        return ticket == generation && !pending && attempts < MAX_ATTEMPTS;
    }

    boolean exhausted(int ticket) {
        return ticket == generation && !pending && attempts >= MAX_ATTEMPTS;
    }
    boolean isExhausted() { return !pending && attempts >= MAX_ATTEMPTS; }

    void reset() { generation++; attempts = 0; pending = false; }
    void retryOnRequest() { if (!pending && attempts >= MAX_ATTEMPTS) reset(); }
}
