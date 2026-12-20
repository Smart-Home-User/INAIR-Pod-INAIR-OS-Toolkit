package app.inairos.toolkit;

/**
 * Where a voice card goes when the screen it was on stops showing it before its time is up: the glasses card lost its
 * place, or the banner on INAIR's notification surface closed by itself. The same order as a new card: the banner,
 * then the Pod card. A card the user closed, a newer card, the end of the press or Toolkit going away ends it instead.
 */
final class VoiceCardRecovery {
    static final int NONE = 0, BANNER = 1, POD = 2;
    /** Less time than this left: not worth putting the card up again. */
    static final long MIN_REMAINING_MS = 350L;
    /** A banner that closes by itself after attaching is tried again once per card; a second loss uses the Pod card. */
    static final int BANNER_LOSS_RETRIES = 1;
    /** After INAIR's own pop-up held the spot: the banner is tried again this many times, this far apart. */
    static final int BUSY_RETRIES = 3;
    static final long BUSY_RETRY_MS = 1_500L;

    private VoiceCardRecovery() { }

    /** The card may still show: the press is open, it's the newest feedback, Toolkit is alive, the user didn't close it. */
    static boolean current(boolean windowOpen, boolean newest, boolean ownerLive, boolean closedByUser, long remainingMs) {
        return windowOpen && newest && ownerLive && !closedByUser && remainingMs >= MIN_REMAINING_MS;
    }

    /** The glasses card lost its place. */
    static int afterGlassesLoss(boolean current, boolean external, boolean banner, boolean bannerFailedThisPress, boolean pod) {
        if (!current) return NONE;
        if (external && banner && !bannerFailedThisPress) return BANNER;
        return pod ? POD : NONE;
    }

    /**
     * The banner closed after it was on screen. Only a loss of its place counts: its own timer, a replacement, Toolkit
     * cancelling it or the voice window ending don't.
     */
    static int afterBannerLoss(NativeGestureNoticeHost.CloseReason reason, boolean current, boolean external,
            int retriesUsed, boolean pod) {
        return afterBannerLoss(reason, false, current, external, retriesUsed, pod);
    }

    /**
     * {@code displayGone}: a display went since the card was put up (the glasses unplugged, an app window closed) and
     * nothing else cancelled it. The banner's permission then ends with that session, which isn't the card's end.
     */
    static int afterBannerLoss(NativeGestureNoticeHost.CloseReason reason, boolean displayGone, boolean current,
            boolean external, int retriesUsed, boolean pod) {
        boolean lost = lostPlace(reason) || displayGone && reason == NativeGestureNoticeHost.CloseReason.AUTHORITY_LOST;
        if (!current || !lost) return NONE;
        if (external && retriesUsed < BANNER_LOSS_RETRIES) return BANNER;
        return pod ? POD : NONE;
    }

    static boolean lostPlace(NativeGestureNoticeHost.CloseReason reason) {
        return reason == NativeGestureNoticeHost.CloseReason.METADATA_UNAVAILABLE_OR_UNSTABLE
                || reason == NativeGestureNoticeHost.CloseReason.METADATA_STALE
                || reason == NativeGestureNoticeHost.CloseReason.HOST_OR_OWNERSHIP_CHANGED
                || reason == NativeGestureNoticeHost.CloseReason.HEALTH_TIMEOUT
                || reason == NativeGestureNoticeHost.CloseReason.READER_UNAVAILABLE;
    }

    /** INAIR's pop-up held the spot: when to try the banner again (-1: stop). */
    static long busyRetryDelay(int attemptsUsed, boolean current, boolean external) {
        return current && external && attemptsUsed < BUSY_RETRIES ? BUSY_RETRY_MS : -1L;
    }
}
