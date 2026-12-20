package app.inairos.toolkit;

/**
 * Window Controls closed while it was in use (seen on the Pod). The popup uses
 * the native air-mouse cursor; when the cursor drifted off the card INAIR gave focus to the app window behind it, and the
 * focus guard closed the popup about 0.65 s later although nothing was clicked. A focus shift that comes only from
 * pointing now keeps the popup open: it closes when the Pod screen is touched while another app has focus (a click
 * there), or when focus stays elsewhere longer than {@link #GRACE_MS}. Pure state; NativePopupHost owns the timing.
 */
final class PopupFocusGrace {
    /** Longest the popup stays open while another app window has focus and nothing was clicked. */
    static final long GRACE_MS = 8000L;

    private long since = -1L;
    private boolean touched;

    /** True while a grace is running (focus is on another app window, popup kept open). */
    boolean active() { return since >= 0L; }

    /** Starts the grace (first call) or continues it; returns whether the popup may stay open at {@code now}. */
    boolean keep(long now) {
        if (since < 0L) since = now;
        return !touched && now >= since && now - since <= GRACE_MS;
    }

    /** A Pod-screen touch while the grace runs: the user clicked the other window, so the popup should go. */
    void touch() { if (since >= 0L) touched = true; }

    boolean touched() { return touched; }

    /** Focus came back to the popup (or it closed): the next shift starts a new grace. */
    void reset() { since = -1L; touched = false; }
}
