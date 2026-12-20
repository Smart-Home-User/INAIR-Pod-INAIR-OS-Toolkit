package app.inairos.toolkit;

/** One outstanding settings read. A signal received during it needs a fresh result. */
final class ExternalModeReadSchedule {
    static final long FAST_MS = 1_200L;
    static final long WATCHDOG_MS = 30_000L;
    private long revision;
    private long lastAcceptedRevision = -1;
    private boolean watching;

    // Accessed under this object's lock when the helper also changes its pending Handler callback.
    void invalidate() { revision++; }

    void observer(boolean ready) {
        watching = ready;
        invalidate();
    }

    long revision() { return revision; }

    long nextDelay(long started, int previous, int observed, boolean settling) {
        if (started != revision) return 0L;
        if (lastAcceptedRevision == started && ExternalShortcutPolicy.validMode(previous)
                && ExternalShortcutPolicy.validMode(observed) && previous != observed) {
            // Firmware changed the setting without notifying the app. Poll until delivery resumes.
            watching = false;
        }
        lastAcceptedRevision = started;
        return watching && !settling && ExternalShortcutPolicy.validMode(observed) ? WATCHDOG_MS : FAST_MS;
    }
}
