package app.inairos.toolkit;
final class ScrollGesturePolicy {
    static int axis(float dx, float dy) {
        if (Math.hypot(dx, dy) < 14) return 0;
        return Math.abs(dx) > Math.abs(dy) ? 1 : 2;
    }
    static int edge(int axis, float x, float y) {
        float value = axis == 1 ? x : y;
        return axis == 0 ? 0 : value < 78 ? -1 : value > 338 ? 1 : 0;
    }
}
