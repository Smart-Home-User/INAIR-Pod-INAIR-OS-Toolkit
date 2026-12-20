package app.inairos.toolkit;

/** Suppresses cross-axis finger drift only after a held drag starts clearly straight. */
final class TrackpadDragAxis {
    private static final float STRAIGHT_START = 8f;
    private static final float DIAGONAL_START = 12f;
    private static final float DOMINANCE = 2f;
    private int axis; // 0 undecided, 1 horizontal, 2 vertical, 3 free diagonal
    private float startX, startY;
    private float x, y;

    void reset() {
        axis = 0;
        startX = startY = x = y = 0f;
    }

    void move(float dx, float dy) {
        if (!Float.isFinite(dx) || !Float.isFinite(dy)) {
            x = y = 0f;
            return;
        }
        if (axis == 0) {
            startX += dx;
            startY += dy;
            float ax = Math.abs(startX), ay = Math.abs(startY);
            if (Math.max(ax, ay) >= STRAIGHT_START
                    && Math.max(ax, ay) >= DOMINANCE * Math.min(ax, ay))
                axis = ax > ay ? 1 : 2;
            else if (Math.hypot(startX, startY) >= DIAGONAL_START)
                axis = 3;
        }
        // Pass the undecided motion through: a short drag still reaches its
        // target, and no buffered movement can be emitted after button-up.
        x = axis == 2 ? 0f : dx;
        y = axis == 1 ? 0f : dy;
    }

    float x() { return x; }
    float y() { return y; }
    boolean straight() { return axis == 1 || axis == 2; }
}
