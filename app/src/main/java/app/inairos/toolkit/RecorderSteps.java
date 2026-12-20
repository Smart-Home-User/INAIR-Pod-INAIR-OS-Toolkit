package app.inairos.toolkit;

/**
 * The Draw gestures recorder's progress as four drawn steps (1, 2, 3, Check) instead of a line of text
 * symbols: done = green filled circle with a white check, current = cyan ring, not reached yet = grey ring. Pure.
 */
final class RecorderSteps {
    private RecorderSteps() {}

    static final int TODO = 0, CURRENT = 1, DONE = 2;
    static final String[] LABELS = {"1", "2", "3", "Check"};

    /**
     * {@code drawings}: accepted drawings so far (0..3); {@code checking}: all three are in and the check drawing is
     * next; {@code checked}: the check passed.
     */
    static int[] states(int drawings, boolean checking, boolean checked) {
        int done = Math.max(0, Math.min(3, drawings));
        int[] out = new int[4];
        for (int i = 0; i < 3; i++) out[i] = i < done ? DONE : (i == done && !checking && !checked ? CURRENT : TODO);
        out[3] = checked ? DONE : (checking || done == 3) ? CURRENT : TODO;
        if (checked) for (int i = 0; i < 3; i++) out[i] = DONE;
        return out;
    }

    /** Read aloud by screen readers ("Drawing 1 done, drawing 2 next, …"). */
    static String description(int[] states) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < states.length && i < LABELS.length; i++) {
            if (text.length() > 0) text.append(", ");
            text.append(i < 3 ? "Drawing " + LABELS[i] : "Check")
                    .append(states[i] == DONE ? " done" : states[i] == CURRENT ? " next" : " to do");
        }
        return text.toString();
    }
}
