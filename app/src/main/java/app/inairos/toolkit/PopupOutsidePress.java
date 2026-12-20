package app.inairos.toolkit;

/** Owned modal contact only. Never forwards/replays an event to a background app. */
final class PopupOutsidePress {
    enum Action { PRESS, RELEASE, MOVE, HOVER, CANCEL, OTHER }
    record Decision(boolean consume, boolean dismiss) {}
    private boolean held, outsideStart, cancelled, moved;
    private int origin;
    private float x, y;
    private long lastRelease = Long.MIN_VALUE;
    /** The last release was kept from the popup (the paired UP or BUTTON_RELEASE right after it is kept too). */
    private boolean lastReleaseConsumed;

    Decision event(Action action, boolean outside, int surface, float nextX, float nextY,
            int pointers, float slop, long now) {
        if (action == Action.HOVER) return new Decision(outside, false);
        if (action == Action.CANCEL) {
            cancel();
            return new Decision(outside, false);
        }
        if (pointers != 1 || !Float.isFinite(nextX) || !Float.isFinite(nextY)) {
            cancel();
            return new Decision(true, false);
        }
        if (action == Action.PRESS) {
            held = true; outsideStart = outside; cancelled = false; moved = false;
            origin = surface; x = nextX; y = nextY;
            return new Decision(outside, false);
        }
        if (action == Action.MOVE) {
            if (held && (surface != origin || Math.abs(nextX-x) > slop
                    || Math.abs(nextY-y) > slop)) moved = true;
            return new Decision(outside || held && outsideStart, false);
        }
        if (action != Action.RELEASE) return new Decision(outside, false);
        boolean duplicate = lastRelease != Long.MIN_VALUE && now-lastRelease < 160;
        // A press that began outside ends with two releases (UP and BUTTON_RELEASE): the second one must not reach
        // the popup as a release-only click on whatever it ended over.
        boolean consume = outside || held && outsideStart || duplicate && lastReleaseConsumed;
        boolean request = outside && !cancelled && !duplicate
                && (!held || outsideStart && !moved && origin == surface
                        && Math.abs(nextX-x) <= slop && Math.abs(nextY-y) <= slop);
        held = false; outsideStart = false;
        // INAIR can deliver release-only clicks. Reject duplicates, not that native path.
        lastRelease = now;
        lastReleaseConsumed = consume;
        return new Decision(consume, request);
    }

    void cancel() { held = false; outsideStart = false; cancelled = true; moved = false; }
}
