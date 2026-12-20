package app.inairos.toolkit;

/**
 * On INAIR's own Pod screen, holding a Volume button keeps changing the volume (INAIR does nothing on a
 * hold). The press itself is one normal step; after the Pod Media Volume widget's hold time, one more step follows at
 * its repeat interval until the button is released. Each step is sent as an ordinary volume press. Pure.
 */
final class PodVolumeHoldRepeat {
    static final long HOLD_MS = PodVolumeArc.HOLD_MS, REPEAT_MS = PodVolumeArc.REPEAT_MS;
    /** Enough for 0 to 100% on any Android volume scale; a stuck button cannot step forever. */
    static final int MAX_STEPS = 40;

    private int code = -1, steps;

    /** The press (already sent as one step) started at {@code pressedAt}; returns the delay to the first repeat. */
    long start(int keyCode, long pressedAt, long now) {
        code = keyCode;
        steps = 0;
        long due = pressedAt + HOLD_MS - now;
        return due < 0 ? 0 : Math.min(HOLD_MS, due);
    }

    boolean holding(int keyCode) { return code >= 0 && code == keyCode; }

    boolean active() { return code >= 0; }

    int code() { return code; }

    /** A repeat is due: true (and the next one comes after REPEAT_MS) until MAX_STEPS have been sent. */
    boolean step() {
        if (code < 0) return false;
        if (steps >= MAX_STEPS) { stop(); return false; }
        steps++;
        return true;
    }

    int steps() { return steps; }

    void stop() { code = -1; steps = 0; }
}
