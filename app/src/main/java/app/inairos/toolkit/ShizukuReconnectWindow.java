package app.inairos.toolkit;

/** Explicit reconnect is bounded, and does not request Toolkit's controller service. */
final class ShizukuReconnectWindow {
    private long explicitAt = -1L;
    private long foregroundRetryAt = -1L;

    void begin(long now) { explicitAt = now; }
    void cancel() { explicitAt = -1L; }
    long remainingMs(long now) { return ShizukuStartupGrace.remainingMs(explicitAt, now); }

    /** One live, authorized server-arrival event can reopen bounded standby recovery. */
    boolean serverAvailable(boolean selected, boolean authorized, boolean connected, long now) {
        if (!selected || !authorized || connected || now < 0L) return false;
        begin(now);
        return true;
    }

    boolean wanted(boolean selected, boolean controllerRequested, boolean lifecycleBusy, long now) {
        return selected && !lifecycleBusy && (controllerRequested || remainingMs(now) > 0L);
    }

    /** One catch-up per real foreground transition, rate limited even during rapid navigation. */
    boolean foregroundRetry(boolean needsRecovery, boolean selected, boolean requested, boolean busy, long now) {
        if (!needsRecovery || !selected || busy || (!requested && remainingMs(now) == 0L)) return false;
        if (foregroundRetryAt >= 0L && now >= foregroundRetryAt && now - foregroundRetryAt < 5_000L)
            return false;
        foregroundRetryAt = now;
        return true;
    }
}
