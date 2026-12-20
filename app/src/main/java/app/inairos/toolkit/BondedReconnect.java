package app.inairos.toolkit;

/** One direct LE request and at most one delayed retry after a definite pre-link failure. An inbound link always wins. */
final class BondedReconnect {
    static final long RETRY_DELAY_MS = 12_000L;
    private static final long ATTEMPT_BUDGET_MS = 32_000L;
    private boolean attempted, pending, linked, usedOutbound, retryable, scheduled, retried;

    /** A queued retry is never a reason to prolong advertising or to connect in the background. */
    synchronized boolean scheduleRetry() {
        if (!retryable || linked || pending || scheduled || retried) return false;
        scheduled = true;
        return true;
    }

    synchronized boolean retry(boolean eligible, long now, long until) {
        if (!scheduled) return false;
        scheduled = false;
        retried = true;
        if (!eligible || !retryable || pending || linked || now < 0 || until <= now || until - now < ATTEMPT_BUDGET_MS) return false;
        pending = true;
        return true;
    }

    synchronized boolean begin(boolean eligible) {
        if (!eligible || attempted || linked) return false;
        attempted = pending = true;
        return true;
    }
    synchronized void rejected() {
        if (!pending || linked) return;
        pending = false;
        retryable = true;
    }
    synchronized void connected() {
        if (!linked) usedOutbound = pending;
        linked = true;
        pending = false;
    }
    synchronized boolean failedBeforeLink() {
        if (!attempted || linked) return false;
        if (pending) retryable = true;
        pending = false;
        return true;
    }
    synchronized boolean usedOutbound() { return usedOutbound; }
    /** A pre-existing link or a Pod-initiated link can also carry unrelated Bluetooth profiles. */
    synchronized boolean needsFreshHidAccess(boolean linkBeforeAdvertising) {
        return linkBeforeAdvertising || usedOutbound;
    }
    synchronized boolean awaitingLink() { return pending; }
}
