package app.inairos.toolkit;

/** Bounded, single-target two-pointer stream. No Android or Binder authority is granted here. */
final class PinchSession {
    static final int DOWN = 0, UP = 1, MOVE = 2, CANCEL = 3;
    static final int SECOND_DOWN = 5 | (1 << 8), SECOND_UP = 6 | (1 << 8);
    static final long IDLE_MS = 10_000, MAX_MS = 60_000;
    /** Lift only after the fingers held still this long, so the app sees no fling. */
    static final long LIFT_STILL_MS = 50L;
    record Target(int display, int width, int height, int minSpan, int spanSlop) {
        boolean valid() { return display > 2 && width >= 64 && height >= 64 && width <= 16384 && height <= 16384
                && minSpan > 0 && minSpan <= 16384 && spanSlop >= 0 && spanSlop <= 16384; }
    }
    record Packet(Target target, int action, int count, float span, long down, long time) {}
    interface Output { boolean send(Packet packet); }
    private final Output output;
    private Target target;
    private long down, time, lastFrame, lastChange;
    private float base, span;
    private int contacts;
    private boolean everScaled;
    private boolean cleanupUnconfirmed;
    private Target uncertainTarget;

    PinchSession(Output output) { this.output = output; }
    boolean active() { return target != null; }
    Target target() { return target; }
    boolean cleanupUnconfirmed() { return cleanupUnconfirmed; }
    void displayRemoved(int display) {
        // A destroyed display has no remaining input receiver. Do not inject cleanup
        // into a vanished destination or carry an uncertainty latch into the next one.
        if (target != null && target.display == display) { target = null; contacts = 0; }
        if (uncertainTarget != null && uncertainTarget.display == display) {
            uncertainTarget = null; cleanupUnconfirmed = false;
        }
    }
    boolean begin(Target target, long now) {
        cancel(now);
        if (cleanupUnconfirmed || target == null || !target.valid() || now < 0) return false;
        float maxSpan = maxSpan(target);
        // Leave enough distance on either side to cross the detector's span slop.
        // If the window is too narrow, reject before sending the first DOWN.
        if (maxSpan - target.minSpan < 2f * (target.spanSlop + 2f)) return false;
        this.target = target; down = time = lastFrame = lastChange = now;
        everScaled = false;
        span = base = Math.min(2f * target.minSpan, (target.minSpan + maxSpan) / 2f);
        // A rejected submission can have an uncertain result. Always attempt CANCEL.
        contacts = 1;
        if (!emit(DOWN)) { cancel(now); return false; }
        contacts = 2;
        if (!emit(SECOND_DOWN)) { cancel(now); return false; }
        return true;
    }
    boolean move(float scale, long now) {
        if (!active()) return false;
        if (!Float.isFinite(scale) || scale < .25f || scale > 4f || !timely(now)) { cancel(now); return false; }
        time = lastFrame = now;
        // Dropping below the receiver's minimum ends ScaleGestureDetector mid-pinch.
        float next = Math.max(target.minSpan + 1f, Math.min(maxSpan(target), base * scale));
        if (Math.abs(next - span) < 2f) return true;
        span = next;
        lastChange = now;
        if (Math.abs(span - base) > target.spanSlop) everScaled = true;
        if (!emit(MOVE)) { cancel(now); return false; }
        return true;
    }
    /** Corner to corner: the window diagonal leaves more room than its width. */
    static float maxSpan(Target target) {
        return (float) Math.hypot(target.width - 16f, target.height - 16f);
    }
    /** The receiver started scaling at some point: the span once moved past its slop. */
    boolean scaled() {
        return active() && everScaled;
    }
    /** Milliseconds until a lift cannot read as a fling. */
    long liftDelay(long now) {
        return active() ? Math.max(0L, lastChange + LIFT_STILL_MS - now) : 0L;
    }
    void end(long now) {
        if (!active()) return;
        // A pinch that zoomed lifts like real fingers, so apps keep the zoom (Kindle drops
        // one that ends in CANCEL). One that never scaled still cancels, so a short pinch
        // over a control cannot become a click.
        if (!scaled() || now < time) { cancel(now); return; }
        time = now;
        contacts = 2;
        if (!emit(SECOND_UP)) { cancel(now); return; }
        contacts = 1;
        if (!emit(UP)) { cancel(now); return; }
        target = null; contacts = 0; everScaled = false;
    }
    void check(Target current, long now) {
        if (active() && (!target.equals(current) || !timely(now))) cancel(now);
    }
    private boolean timely(long now) {
        return now >= time && now - lastFrame <= IDLE_MS && now - down <= MAX_MS;
    }
    void cancel(long now) {
        if (!active()) return;
        time = Math.max(time, now);
        // Cleanup-only retry is bounded. If both attempts fail, do not start any
        // further pinch streams in this helper; their prior release is uncertain.
        if (!emit(CANCEL) && !emit(CANCEL)) { cleanupUnconfirmed = true; uncertainTarget = target; }
        target = null; contacts = 0; everScaled = false;
    }
    private boolean emit(int action) {
        try { return output.send(new Packet(target, action, contacts, span, down, time)); }
        catch (RuntimeException unavailable) { return false; }
    }
}
