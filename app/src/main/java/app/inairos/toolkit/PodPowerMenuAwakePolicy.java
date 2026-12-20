package app.inairos.toolkit;

/** A verified interruption may retain the opted-in page lease, never an unknown idle host. */
final class PodPowerMenuAwakePolicy {
    static final long FRESH_MS = 5000L;
    private long confirmedAt = -1L;
    void confirmed(long now) { confirmedAt = now; }
    void invalidate() { confirmedAt = -1L; }
    boolean hold(boolean pageEligible, boolean paused, boolean sameOwnerPage,
            boolean resumeLifecycleAllowed, long now) {
        if (!pageEligible) return false;
        if (!paused) return true; // Existing ordinary visible-page policy is unchanged.
        return sameOwnerPage && resumeLifecycleAllowed && confirmedAt >= 0L
                && now >= confirmedAt && now - confirmedAt <= FRESH_MS;
    }
}
