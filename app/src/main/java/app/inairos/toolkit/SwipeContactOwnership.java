package app.inairos.toolkit;

/** A committed Swipe contact cannot become a center shortcut before all fingers lift. */
final class SwipeContactOwnership {
    private boolean committed;
    private boolean cancelled;

    boolean claim(float startX, float startY, float x, float y) {
        if (!Float.isFinite(startX) || !Float.isFinite(startY)
                || !Float.isFinite(x) || !Float.isFinite(y)) cancel();
        if (cancelled) return false;
        if (Math.hypot(x - startX, y - startY) > GestureCoordinates.SWIPE_SLOP)
            committed = true;
        return committed;
    }

    boolean committed() { return committed; }
    boolean cancelled() { return cancelled; }
    void cancel() { cancelled = true; }
    void reset() { committed = cancelled = false; }
}
