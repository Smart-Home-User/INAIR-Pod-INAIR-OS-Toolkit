package app.inairos.toolkit;

/** Release-based confirmation: a shortcut can cancel before any action fires. */
final class CenterActionConfirmation {
    static final long CONFIRM_MS = 2500L;
    static final long HOLD_MS = 600L;
    enum Result { NONE, ARMED, HOLD_ARMED, TAP, HOLD }
    private long firstRelease = -1;
    private boolean firstWasHold;
    /** How long a hold is; the Pod's own gesture modes keep HOLD_MS, Bluetooth Input uses 500 ms. */
    private final long holdMs;
    CenterActionConfirmation() { this(HOLD_MS); }
    CenterActionConfirmation(long holdMs) { this.holdMs = holdMs; }
    boolean expectsHold(long down) { return acceptsSecond(down) && firstWasHold; }
    boolean acceptsSecond(long down) {
        return firstRelease >= 0 && down >= firstRelease && down - firstRelease <= CONFIRM_MS;
    }
    void cancel() { firstRelease = -1; firstWasHold = false; }
    Result release(long down, long up, boolean allowHold) {
        boolean second = acceptsSecond(down);
        boolean expectedHold = firstWasHold;
        cancel();
        long duration = up - down;
        if (duration < 0) return Result.NONE;
        if (second) {
            boolean held = duration >= holdMs;
            if (held != expectedHold) return Result.NONE;
            return held ? (allowHold ? Result.HOLD : Result.NONE) : Result.TAP;
        }
        if (duration < holdMs) { firstRelease = up; return Result.ARMED; }
        if (allowHold) { firstRelease = up; firstWasHold = true; return Result.HOLD_ARMED; }
        return Result.NONE;
    }
}
