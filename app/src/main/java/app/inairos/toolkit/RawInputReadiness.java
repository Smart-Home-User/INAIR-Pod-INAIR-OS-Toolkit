package app.inairos.toolkit;

/** Health checks must not steal input from a popup or a physical release handoff. */
final class RawInputReadiness {
    static final int READY = 0;
    static final int WAITING = 1;
    static final int RETRY = 2;

    static int evaluate(boolean running, boolean pending, boolean modal,
            boolean active, boolean touchExclusive, boolean wantsCustom) {
        if (!running) return RETRY;
        if (pending) return WAITING;
        if (modal) return READY;
        return active == wantsCustom && touchExclusive == wantsCustom ? READY : RETRY;
    }

    static long retryDelay(int attempt, long baseMs, long maxMs) {
        return Math.min(maxMs, baseMs << Math.min(4, Math.max(0, attempt - 1)));
    }
}
