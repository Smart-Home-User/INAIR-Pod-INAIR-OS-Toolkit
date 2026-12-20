package app.inairos.toolkit;

import java.util.ArrayDeque;

/**
 * Stops Toolkit reconnecting to its helper over and over when the helper keeps ending soon after it connects (Root
 * retries every 30 seconds, and Shizuku's retry count starts over on each connection). Three short-lived connections
 * in ten minutes pause automatic reconnects until the user reconnects, picks a mode or starts the service. Only
 * connections that ended by themselves count; a session that ran longer clears the count. Pure.
 */
final class HelperRestartGuard {
    static final int DEATHS = 3;
    static final long SHORT_LIFE_MS = 3 * 60_000L, WINDOW_MS = 10 * 60_000L;

    private final ArrayDeque<Long> deaths = new ArrayDeque<>();
    private long attachedAt = -1;
    private boolean tripped;

    synchronized void attached(long now) {
        attachedAt = now;
    }

    /** A connection ended by itself. True when this pauses automatic reconnects. */
    synchronized boolean died(long now) {
        long since = attachedAt;
        attachedAt = -1;
        if (since < 0) return false;
        if (now - since > SHORT_LIFE_MS) {
            deaths.clear();
            return false;
        }
        deaths.addLast(now);
        while (!deaths.isEmpty() && now - deaths.peekFirst() > WINDOW_MS) deaths.removeFirst();
        if (tripped || deaths.size() < DEATHS) return false;
        tripped = true;
        return true;
    }

    synchronized boolean tripped() {
        return tripped;
    }

    /** The user reconnected, picked a mode or started the service. */
    synchronized void reset() {
        tripped = false;
        deaths.clear();
        attachedAt = -1;
    }
}
