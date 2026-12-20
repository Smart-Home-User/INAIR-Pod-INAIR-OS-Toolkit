package app.inairos.toolkit;

/**
 * A short Home tap in a custom gesture mode borrows Native Air Mouse for INAIR Home.
 * INAIR opens Home only while its own cursor shows, so the custom mode is left first, the
 * Home key follows, and the saved mode comes back once INAIR reports that Home closed.
 * Pure state and timing: the caller owns input, keys, displays and feedback.
 */
final class HomeNativeReturn<M> {
    /** Lets INAIR apply the cursor show sent by the Native handoff before Home arrives. */
    static final long FORWARD_DELAY_MS = 250L;
    /** INAIR showed Home about 0.35 s after the key; a missing Home gets one more key. */
    static final long RETRY_AFTER_MS = 1200L;
    /** Home never opened: give the user their gesture mode back. */
    static final long GIVE_UP_MS = 3000L;
    /** A hide shorter than this is INAIR redrawing Home, not the user leaving it. */
    static final long CLOSE_SETTLE_MS = 300L;
    /** After Home hid, wait this long for an app window to take focus before giving up. */
    static final long FOCUS_WAIT_MS = 3000L;
    /**
     * The launcher display reports OFF without a reliable display-changed callback on this
     * firmware, so the visit checks it itself: quickly while Home opens, then twice a
     * second while Home shows. Only during a visit the user started; it ends with the visit.
     */
    static final long OPEN_POLL_MS = 250L, SHOWING_POLL_MS = 500L;

    enum Step { NONE, FORWARD, RETRY, RESTORE }

    private M mode;
    private int keyCode = -1;
    private long startedAt, forwardedAt = -1L, hiddenAt = -1L;
    private boolean seen, retried, openedUnannounced;

    void begin(M mode, int keyCode, long now) {
        this.mode = mode;
        this.keyCode = keyCode;
        startedAt = now;
        forwardedAt = -1L;
        hiddenAt = -1L;
        seen = false;
        retried = false;
        openedUnannounced = false;
    }

    boolean pending() { return mode != null; }
    M mode() { return mode; }
    int keyCode() { return keyCode; }
    boolean homeSeen() { return pending() && seen; }

    void clear() {
        mode = null;
        keyCode = -1;
        forwardedAt = -1L;
        hiddenAt = -1L;
        seen = false;
        retried = false;
        openedUnannounced = false;
    }

    void forwarded(long now) {
        if (!pending()) return;
        if (forwardedAt >= 0L) retried = true;
        forwardedAt = now;
    }

    /** The user pressed Home themselves: it replaces our pending key and any retry. */
    void userHome(long now) {
        if (!pending()) return;
        if (forwardedAt < 0L) forwardedAt = now;
        retried = true;
    }

    /** How long Home has been hidden after it opened, or -1. */
    long hiddenFor(long now) {
        return pending() && seen && hiddenAt >= 0L ? Math.max(0L, now - hiddenAt) : -1L;
    }

    /** INAIR's launcher display changed; only an observed open can later count as a close. */
    void launcher(boolean showing, long now) {
        if (!pending()) return;
        if (showing) {
            if (!seen) openedUnannounced = true;
            seen = true;
            hiddenAt = -1L;
        } else if (seen && hiddenAt < 0L) hiddenAt = now;
    }

    /** True once, when INAIR Home was first seen open: time to explain the switch. */
    boolean takeOpened() {
        boolean opened = openedUnannounced;
        openedUnannounced = false;
        return opened && pending();
    }

    Step next(long now, boolean launcherShowing) {
        if (!pending()) return Step.NONE;
        launcher(launcherShowing, now);
        if (forwardedAt < 0L) return now - startedAt >= FORWARD_DELAY_MS ? Step.FORWARD : Step.NONE;
        if (!seen) {
            if (!retried && now - forwardedAt >= RETRY_AFTER_MS) return Step.RETRY;
            return retried && now - startedAt >= GIVE_UP_MS ? Step.RESTORE : Step.NONE;
        }
        return hiddenAt >= 0L && now - hiddenAt >= CLOSE_SETTLE_MS ? Step.RESTORE : Step.NONE;
    }

    /** Milliseconds until the next check, or -1 when no visit is pending. */
    long nextCheckIn(long now) {
        if (!pending()) return -1L;
        if (forwardedAt < 0L) return Math.max(0L, startedAt + FORWARD_DELAY_MS - now);
        if (!seen) return Math.min(OPEN_POLL_MS,
                Math.max(0L, (retried ? startedAt + GIVE_UP_MS : forwardedAt + RETRY_AFTER_MS) - now));
        return hiddenAt >= 0L ? Math.max(0L, hiddenAt + CLOSE_SETTLE_MS - now) : SHOWING_POLL_MS;
    }
}
