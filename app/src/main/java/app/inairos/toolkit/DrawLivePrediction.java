package app.inairos.toolkit;

/**
 * While a drawing is in progress, the preview line is drawn one short
 * step ahead of the last touch point, along the finger's current direction and speed, so it keeps up with the finger
 * instead of trailing by the time a touch takes to reach the glasses. The step is capped, a still finger gets none,
 * and the finished drawing is always drawn exactly as touched. Pure (no Android).
 */
final class DrawLivePrediction {
    /** How many touch frames ahead the line runs, and the most it may run ahead (Pod coordinates, 0..416). */
    static final float FRAMES_AHEAD = 1.5f, MAX_AHEAD = 16f;
    /** Slower than this per touch frame counts as still (no step ahead). */
    static final float MIN_SPEED = 1.5f;

    private DrawLivePrediction() { }

    /** Append only to the preview's private copy, returning its used float count. */
    static int append(float[] path, int length) {
        if (length < 6) return length;
        int n = length / 2;
        float lx = path[(n - 1) * 2], ly = path[(n - 1) * 2 + 1];
        float px = path[(n - 3) * 2], py = path[(n - 3) * 2 + 1];
        // Speed per touch frame over the last two frames (smoother than one).
        float vx = (lx - px) / 2f, vy = (ly - py) / 2f;
        double speed = Math.hypot(vx, vy);
        if (!(speed >= MIN_SPEED)) return length;
        float dx = vx * FRAMES_AHEAD, dy = vy * FRAMES_AHEAD;
        double step = Math.hypot(dx, dy);
        if (step > MAX_AHEAD) { float k = (float) (MAX_AHEAD / step); dx *= k; dy *= k; }
        path[length] = lx + dx;
        path[length + 1] = ly + dy;
        return length + 2;
    }
}
