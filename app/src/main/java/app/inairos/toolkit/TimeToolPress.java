package app.inairos.toolkit;

/** Visual feedback for the Time page's tabs. Action dispatch belongs to the existing view. */
final class TimeToolPress {
    private int held;
    private float downX;
    private float downY;

    void pointer(int action, float x, float y, boolean visible) {
        if (!visible || action == 1 || action == 3 || action == 5 || action == 6) {
            cancel();
            return;
        }
        if (action == 0) {
            downX = x;
            downY = y;
            int hit = TimeToolLayout.actionAt(1, x, y);
            held = hit == 1 || hit == 2 ? hit : 0;
        } else if (action == 2 && TimeToolLayout.tapAction(1, downX, downY, x, y) != held) {
            cancel();
        }
    }

    int highlighted() {
        return held;
    }

    void cancel() {
        held = 0;
    }
}
