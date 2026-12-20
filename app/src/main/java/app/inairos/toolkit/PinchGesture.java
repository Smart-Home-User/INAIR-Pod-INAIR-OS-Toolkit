package app.inairos.toolkit;

/** Two-finger intent only. Coordinates are normalized Pod units, not output pixels. */
final class PinchGesture {
    interface Output {
        boolean begin(float scale, long time);
        boolean move(float scale, long time);
        void end(long time);
        void cancel();
    }
    private enum State { IDLE, PENDING, PAN, ACTIVE, TAIL }
    private final Output output;
    private final boolean distanceTravel;
    private State state = State.IDLE;
    private int first, second;
    private float initialSpan, centerX, centerY;
    private long lastTime;

    PinchGesture(Output output) { this(output, false); }
    PinchGesture(Output output, boolean distanceTravel) {
        this.output = output;
        this.distanceTravel = distanceTravel;
    }
    boolean active() { return state == State.ACTIVE; }
    void cancel() {
        if (state == State.ACTIVE) output.cancel();
        if (state != State.IDLE) state = State.TAIL;
    }
    void resetAfterLift() { cancel(); state = State.IDLE; lastTime = 0; }

    /** True consumes a pinch and its remaining contact, never a pending two-finger tap/pan. */
    boolean frame(int[] ids, float[] xs, float[] ys, long time, boolean eligible) {
        if (ids == null || xs == null || ys == null || ids.length != xs.length || ids.length != ys.length) {
            cancel(); return state == State.TAIL;
        }
        int count = ids.length;
        if (!eligible || time < 0 || time < lastTime) {
            boolean consumed = state == State.ACTIVE || state == State.TAIL;
            cancel(); state = count == 0 ? State.IDLE : (consumed ? State.TAIL : State.PAN);
            if (count == 0) lastTime = 0;
            return consumed;
        }
        lastTime = time;
        if (count == 0) {
            boolean consumed = state == State.ACTIVE || state == State.TAIL;
            if (state == State.ACTIVE) output.end(time);
            state = State.IDLE; lastTime = 0;
            return consumed;
        }
        if (state == State.TAIL) return true;
        if (count != 2) {
            if (state == State.ACTIVE) {
                if (count == 1 && (ids[0] == first || ids[0] == second)) output.end(time);
                else output.cancel();
                state = State.TAIL; return true;
            }
            if (state == State.PENDING || count > 2) state = State.PAN;
            return false;
        }
        for (int i = 0; i < count; i++) {
            if (ids[i] < 0 || !Float.isFinite(xs[i]) || !Float.isFinite(ys[i])
                    || xs[i] < 0 || xs[i] > GestureCoordinates.SIZE || ys[i] < 0 || ys[i] > GestureCoordinates.SIZE) {
                cancel(); state = State.TAIL; return true;
            }
        }
        if (ids[0] == ids[1]) { cancel(); state = State.TAIL; return true; }
        if (state == State.PAN) return false;
        float span = (float) Math.hypot(xs[1] - xs[0], ys[1] - ys[0]);
        float cx = (xs[0] + xs[1]) / 2f, cy = (ys[0] + ys[1]) / 2f;
        if (state == State.IDLE) {
            // Nearly coincident fingers have an unstable scale ratio. Require a fresh contact.
            if (span < 24f) { state = State.PAN; return false; }
            first = ids[0]; second = ids[1]; initialSpan = span; centerX = cx; centerY = cy;
            state = State.PENDING; return false;
        }
        if (!((ids[0] == first && ids[1] == second) || (ids[0] == second && ids[1] == first)) || span < 1f) {
            cancel(); state = State.TAIL; return true;
        }
        float travel = span - initialSpan;
        float value = distanceTravel ? travel : Math.max(.25f, Math.min(4f, span / initialSpan));
        if (state == State.ACTIVE) {
            if (!output.move(value, time)) { output.cancel(); state = State.TAIL; }
            return true;
        }
        float spanTravel = Math.abs(travel);
        float panTravel = (float) Math.hypot(cx - centerX, cy - centerY);
        float activationTravel = distanceTravel ? 6f : Math.max(8f, initialSpan * .15f);
        if (spanTravel >= activationTravel && spanTravel > panTravel * 1.5f) {
            state = output.begin(value, time) ? State.ACTIVE : State.TAIL;
            return true;
        }
        // Once scrolling wins, never convert its already-delivered stroke into zoom.
        if (panTravel >= GestureCoordinates.SWIPE_SLOP) state = State.PAN;
        return false;
    }
}
