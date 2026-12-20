package app.inairos.toolkit;

/** Contact ownership for the optional top-center shortcut; no action before release. */
final class TopCenterHold {
    enum Result { NONE, CONSUMED, COMMIT }
    private static final float MOVE_SLOP = 24f;
    private static final int IDLE = 0, HOLDING = 1, ARMED = 2, CANCELLED = 3;
    private int state;
    private float startX, startY;

    boolean begin(float x, float y) {
        if (state != IDLE || !EdgeCenterHoldZone.containsTop(x, y)) return false;
        startX = x;
        startY = y;
        state = HOLDING;
        return true;
    }

    Result frame(int contacts, float x, float y) {
        if (state == IDLE) return Result.NONE;
        if (contacts == 0) {
            boolean commit = state == ARMED;
            state = IDLE;
            return commit ? Result.COMMIT : Result.CONSUMED;
        }
        if (contacts != 1 || Math.hypot(x - startX, y - startY) > MOVE_SLOP)
            state = CANCELLED;
        return Result.CONSUMED;
    }

    boolean arm() {
        if (state != HOLDING) return false;
        state = ARMED;
        return true;
    }

    void cancel() { if (state != IDLE) state = CANCELLED; }
    void clear() { state = IDLE; }
    boolean active() { return state != IDLE; }
    boolean holding() { return state == HOLDING; }
    boolean armed() { return state == ARMED; }
}
