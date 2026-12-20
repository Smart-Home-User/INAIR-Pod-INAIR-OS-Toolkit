package app.inairos.toolkit;

/**
 * When an automation shows Window Controls right after the glasses connect, INAIR is still rebuilding
 * its own displays (the one the centered popup opens on among them), so the first try can be refused. The
 * automation's request tries again a few times; a refusal because another Toolkit popup holds the spot doesn't.
 * Gesture mode, which waits for Window Controls, waits for those tries too. A Window Controls opened by hand isn't
 * retried.
 */
final class AutomationControlsRetry {
    static final int RETRIES = 3;
    static final long DELAY_MS = 1_200L, WINDOW_MS = 6_000L;
    private int left;
    private long until = -1, gaveUpAt = -1;

    /** An automation asks for Window Controls. */
    void begin(long now) {
        left = RETRIES;
        until = now + WINDOW_MS;
    }

    /** Window Controls didn't open: true to try again (an automation's request, not busy, tries left, in time). */
    boolean retryAfterFailure(long now, boolean busy) {
        if (!busy && left > 0 && now < until) {
            left--;
            return true;
        }
        gaveUp(now);
        return false;
    }

    /** No more tries for this request (also when it couldn't find a display at all). */
    void gaveUp(long now) {
        left = 0;
        until = -1;
        gaveUpAt = now;
    }

    /** It opened: the request is done. */
    void opened() {
        left = 0;
        until = -1;
    }

    /** When the latest request finally gave up (uptime ms), or -1. */
    long gaveUpAt() { return gaveUpAt; }

    /** How long gesture mode (and the result line) wait for Window Controls to show, with the tries. */
    static long showWaitMs(long baseMs) { return baseMs + RETRIES * DELAY_MS; }
}
