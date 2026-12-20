package app.inairos.toolkit;

/** Bounded success-only feedback timing. Never owns or modifies the captured frame. */
final class WidgetScreenshotFlash {
    static final long DURATION_MS = 300L;
    static final int MAX_ALPHA = 153; // 60% white, not an opaque full-screen flash.
    private long started = -1L;
    private boolean preparing;

    void prepare() { clear(); preparing = true; }

    /** Arm exactly once, only after the first frame has been submitted. */
    boolean firstFrameSubmitted(long now) {
        if (!preparing) return false;
        preparing = false;
        started = now >= 0 ? now : -1L;
        return started >= 0;
    }

    boolean active() { return preparing || started >= 0; }

    int alpha(long now) {
        if (preparing) return MAX_ALPHA;
        if (started < 0) return 0;
        if (now < started || now - started >= DURATION_MS) {
            clear();
            return 0;
        }
        long remaining = DURATION_MS - (now - started);
        return (int) ((MAX_ALPHA * remaining + DURATION_MS - 1L) / DURATION_MS);
    }

    void clear() { started = -1L; preparing = false; }
}
