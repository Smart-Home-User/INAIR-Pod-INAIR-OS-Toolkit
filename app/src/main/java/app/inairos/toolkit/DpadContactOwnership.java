package app.inairos.toolkit;

/** Movement cannot restore center actions; an explicit settled-center shortcut may take over. */
final class DpadContactOwnership {
    private boolean committed, cancelled;

    boolean claim(float startX, float startY, float x, float y) {
        if (!Float.isFinite(startX) || !Float.isFinite(startY)
                || !Float.isFinite(x) || !Float.isFinite(y)) cancel();
        if (cancelled) return false;
        if (Math.hypot(x - startX, y - startY) >= GestureCoordinates.DPAD_SLOP)
            committed = true;
        return committed;
    }

    boolean committed() { return committed; }
    boolean cancelled() { return cancelled; }
    boolean canRecoverShortcut(boolean stableCenter, float startX, float startY, float x, float y) {
        return committed && !cancelled && stableCenter
                && CenterChordPolicy.inside(startX, startY, 96f)
                && CenterChordPolicy.retain(x, y, startX, startY);
    }
    void cancel() { cancelled = true; }
    void reset() { committed = cancelled = false; }
}
