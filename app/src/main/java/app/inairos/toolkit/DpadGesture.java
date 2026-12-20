package app.inairos.toolkit;

/** Axis hysteresis plus one shared output-rate limit for changes and repeats. */
final class DpadGesture {
    static final int UP = 1, DOWN = 2, LEFT = 3, RIGHT = 4;
    static final long INITIAL_DELAY_MS = 300L, REPEAT_MS = 110L;
    private static final float AXIS_HYSTERESIS = 8f;
    private int direction;
    private long lastOutput = -1, nextOutput = -1;
    private boolean pendingInitial;

    int move(float dx, float dy, long now) {
        if (!Float.isFinite(dx) || !Float.isFinite(dy)
                || Math.hypot(dx, dy) < GestureCoordinates.DPAD_SLOP) {
            direction = 0; nextOutput = -1; pendingInitial = false;
            return 0;
        }
        boolean horizontal = direction == LEFT || direction == RIGHT;
        if (direction == 0) horizontal = Math.abs(dx) > Math.abs(dy);
        else if (horizontal && Math.abs(dy) > Math.abs(dx) + AXIS_HYSTERESIS) horizontal = false;
        else if (!horizontal && Math.abs(dx) > Math.abs(dy) + AXIS_HYSTERESIS) horizontal = true;
        int selected = horizontal ? (dx > 0 ? RIGHT : LEFT) : (dy > 0 ? DOWN : UP);
        if (selected == direction) return 0;
        direction = selected;
        pendingInitial = true;
        nextOutput = lastOutput < 0 ? now : Math.max(now, lastOutput + REPEAT_MS);
        return repeat(now);
    }

    int repeat(long now) {
        if (direction == 0 || nextOutput < 0 || now < nextOutput) return 0;
        lastOutput = now;
        nextOutput = now + (pendingInitial ? INITIAL_DELAY_MS : REPEAT_MS);
        pendingInitial = false;
        return direction;
    }

    long delay(long now) { return nextOutput < 0 ? -1 : Math.max(0L, nextOutput - now); }

    /**
     * The Window Controls popup's held swipe keeps repeating while the finger still points the locked way
     * by at least half the swipe distance ({@code dx}/{@code dy} from where it landed; directions as above, which are
     * also RawPodInputController's MENU_* values).
     */
    static boolean stillPushed(int direction, float dx, float dy, float swipeDistance) {
        float along = direction == UP ? -dy : direction == DOWN ? dy : direction == LEFT ? -dx : direction == RIGHT ? dx : 0f;
        return Float.isFinite(along) && along >= swipeDistance / 2f;
    }
    void cancel() { direction = 0; lastOutput = nextOutput = -1; pendingInitial = false; }
}
