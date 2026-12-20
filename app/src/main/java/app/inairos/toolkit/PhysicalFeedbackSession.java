package app.inairos.toolkit;

/**
 * Visual-only output lifetime, deliberately independent of foreground app/input focus.
 * The caller supplies active packing from renderer evidence or the explicit
 * Full Gesture Guide 2D override. Automatic never infers packing from geometry.
 * This class creates no surface, timer or input.
 */
final class PhysicalFeedbackSession {
    record Output(int id, String uniqueId, int type, int width, int height, int layerStack,
            boolean on) { }
    record Snapshot(Output output, PhysicalFeedbackPlacement.Layout layout,
            boolean awake, boolean unlocked, boolean permitted) { }
    enum StopReason { NONE, CLOSED, UNAVAILABLE, DISALLOWED, ASLEEP, LOCKED,
        INVALID_OUTPUT, UNKNOWN_LAYOUT, OUTPUT_CHANGED, LAYOUT_CHANGED }

    private final Output output;
    private final PhysicalFeedbackPlacement.Layout layout;
    private volatile boolean closed;

    PhysicalFeedbackSession(Snapshot first) {
        if (unavailableReason(first) != StopReason.NONE)
            throw new IllegalArgumentException("Permitted physical feedback snapshot required");
        output = first.output();
        layout = first.layout();
    }

    /** The sole missing piece may be packing. No surface may be created on this evidence. */
    static boolean canAwaitLayout(Snapshot snapshot) {
        return unavailableReason(snapshot) == StopReason.UNKNOWN_LAYOUT;
    }

    static boolean canOpen(Snapshot snapshot) { return unavailableReason(snapshot) == StopReason.NONE; }

    /** The Pod controller owns stack zero. A mirrored or unknown sibling stack also cannot isolate Draw trails. */
    static boolean isolatedDrawStack(int stack, int[] otherStacks) {
        if (stack <= 0 || otherStacks == null || otherStacks.length == 0) return false;
        for (int other : otherStacks) if (other < 0 || other == stack) return false;
        return true;
    }

    /** An explicitly permitted Full Guide fallback adds a provenance flag, not a different destination. */
    static boolean sameDrawTarget(int[] previous, int[] next, boolean fullGuide) {
        if (previous == null || next == null || previous.length < 7 || next.length < 7) return false;
        if (previous.length == 7 && next.length == 7) return java.util.Arrays.equals(previous, next);
        if (!fullGuide || previous[6] != 1 || next[6] != 1
                || previous.length > 8 || previous.length == 8 && previous[7] != 1
                || next.length > 8 || next.length == 8 && next[7] != 1) return false;
        for (int i = 0; i < 7; i++) if (previous[i] != next[i]) return false;
        return true;
    }

    StopReason stopReason(Snapshot next) {
        if (closed) return StopReason.CLOSED;
        StopReason unavailable = unavailableReason(next);
        if (unavailable != StopReason.NONE) return unavailable;
        if (!output.equals(next.output())) return StopReason.OUTPUT_CHANGED;
        if (layout != next.layout()) return StopReason.LAYOUT_CHANGED;
        return StopReason.NONE;
    }

    boolean current(Snapshot next) { return stopReason(next) == StopReason.NONE; }
    void close() { closed = true; }

    private static StopReason unavailableReason(Snapshot snapshot) {
        if (snapshot == null) return StopReason.UNAVAILABLE;
        if (!snapshot.permitted()) return StopReason.DISALLOWED;
        if (!snapshot.awake()) return StopReason.ASLEEP;
        if (!snapshot.unlocked()) return StopReason.LOCKED;
        Output value = snapshot.output();
        if (value == null || value.id() <= 0 || value.uniqueId() == null
                || value.uniqueId().isBlank() || value.uniqueId().length() > 256
                || value.type() != 2 && value.type() != 3 || !value.on()
                || value.width() < 320 || value.height() < 320
                || value.width() > 8192 || value.height() > 8192 || value.layerStack() < 0)
            return StopReason.INVALID_OUTPUT;
        if (snapshot.layout() == null) return StopReason.UNKNOWN_LAYOUT;
        return StopReason.NONE;
    }
}
