package app.inairos.toolkit;

/**
 * After a switch from a custom gesture mode to Native Air Mouse, INAIR's air mouse stays off until a real
 * Pod touch reaches INAIR (RayManager.ActiveRaySensor runs for touchscreen events; any mouse move, which Toolkit's
 * custom modes make, turns it off; a touch sent through Android doesn't reach INAIR, 738). So the "Tap the Pod screen
 * once" card stays until the Pod screen is touched, instead of disappearing after a few seconds, and comes back if
 * another popup replaced it before the tap.
 *
 * <p>It also comes back
 * when its own notice closed before the tap. The Pod log showed why it closed: 2 to 3 s after the switch the display
 * changed while INAIR's air mouse cursor was being restored, the popup's destination couldn't be verified for a
 * moment, and the notice closed itself ("no live destination after display change"). A few times per reminder only,
 * so a destination that keeps failing can't make it flicker for ever.
 *
 * <p>Any Pod touch closes a card still on screen (also when its waiting state was lost), the check below hides a card left on screen once nothing waits, and the card closes by itself after
 * {@link #SHOW_MS} without coming back for that wait.
 *
 * <p>Pure state; the helper owns it on its main thread.
 */
final class NativeTapReminder {
    /** How often the helper checks whether a replaced reminder should come back (only while waiting). */
    static final long CHECK_MS = 1500L;
    /** The longest the reminder stays: then it closes and doesn't come back for that wait. */
    static final long SHOW_MS = 20_000L;
    /** How often one reminder may come back after its own notice closed before the tap. */
    static final int MAX_OWN_RETURNS = 5;

    private boolean waiting;
    private int ownReturns;

    /** The switch to Native Air Mouse showed the reminder. */
    void start() {
        waiting = true;
        ownReturns = 0;
    }

    boolean waiting() { return waiting; }

    /** A Pod touch began in Native Air Mouse; true when the reminder was waiting for it (it should close now). */
    boolean touched() {
        boolean was = waiting;
        waiting = false;
        return was;
    }

    /** A custom mode came back, the controls stopped or the helper is closing: nothing to remind. */
    void clear() { waiting = false; }

    /**
     * Whether to show the reminder again. Pure. Only while waiting, in Native Air Mouse with a display to show it on,
     * after another popup took its place ({@code ownerKey} is that popup's) and nothing is on screen now. The reminder's
     * own notice ending by itself is {@link #returnAfterOwnClose}'s case.
     */
    static boolean reshow(boolean waiting, boolean nativeMode, boolean displayReady, String ownerKey,
            boolean noticeShowing) {
        return waiting && nativeMode && displayReady && !noticeShowing && ownerKey != null
                && !GestureNoticePolicy.NATIVE_TAP_FIRST.equals(ownerKey);
    }

    /**
     * Whether to show the reminder again after its own notice closed before the tap (it is still the latest popup,
     * {@code ownerKey}, but nothing is on screen). Counts the return; at most {@link #MAX_OWN_RETURNS} per reminder.
     */
    boolean returnAfterOwnClose(boolean nativeMode, boolean displayReady, String ownerKey, boolean noticeShowing) {
        if (!waiting || !nativeMode || !displayReady || noticeShowing
                || !GestureNoticePolicy.NATIVE_TAP_FIRST.equals(ownerKey) || ownReturns >= MAX_OWN_RETURNS) return false;
        ownReturns++;
        return true;
    }

    /** How often this reminder came back after its own notice closed (tests, log). */
    int ownReturns() { return ownReturns; }
}
