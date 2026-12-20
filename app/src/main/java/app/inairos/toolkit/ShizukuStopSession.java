package app.inairos.toolkit;

/** Background-first Stop; restart cannot advance without sent/observed Stop confirmation. */
final class ShizukuStopSession {
    enum Decision { WAIT, SEND_STOP, OPEN_MANAGER, STOPPED, MISSING_KEY, TIMED_OUT, STALE }

    private int generation;
    private boolean active;
    private boolean observedRunning;
    private final ShizukuAutomationAttempt attempt = new ShizukuAutomationAttempt();

    synchronized int begin(long nowMs, boolean serverRunning) {
        attempt.begin(nowMs);
        generation++;
        observedRunning = serverRunning;
        active = true;
        return generation;
    }

    synchronized Decision next(int ticket, long nowMs, boolean serverRunning, boolean hasKey) {
        if (!active || ticket != generation) return Decision.STALE;
        if (serverRunning) observedRunning = true;
        if (attempt.sent() && observedRunning && !serverRunning) return finish(Decision.STOPPED);
        return switch (attempt.next(nowMs, hasKey)) {
            case SEND -> Decision.SEND_STOP;
            case OPEN -> Decision.OPEN_MANAGER;
            case MISSING_KEY -> finish(Decision.MISSING_KEY);
            case TIMED_OUT -> finish(Decision.TIMED_OUT);
            case WAIT -> Decision.WAIT;
        };
    }

    synchronized void cancel() {
        generation++;
        active = false;
    }

    private Decision finish(Decision result) {
        active = false;
        return result;
    }
}
