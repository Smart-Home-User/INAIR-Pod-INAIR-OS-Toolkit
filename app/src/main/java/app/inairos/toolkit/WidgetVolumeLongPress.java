package app.inairos.toolkit;

/**
 * Holding one Volume button on the Pod widgets jumps to an end of the page list: Volume Up to the first page,
 * Volume Down to the last. Pure key bookkeeping (no Android): the caller posts {@link #poll} {@link #LONG_MS} after a
 * fresh single press, and drops the ordinary page step at release when {@link #fired()}. A second button, a repeat-free
 * clock going backwards, or any extra press cancels it, so the both-buttons screenshot hold is unaffected.
 */
final class WidgetVolumeLongPress {
    static final long LONG_MS = 600L;
    static final int NONE = 0, FIRST = 1, LAST = 2;
    private boolean up, down, candidate, candidateUp, fired;
    private long began;

    /** A Volume edge (value 1 down, 0 up; Linux repeats 2 are ignored). Returns true for a fresh single press. */
    boolean key(boolean volumeUp, int value, long now) {
        if (value != 0 && value != 1) return false;
        boolean hadKey = up || down;
        if (volumeUp) up = value == 1; else down = value == 1;
        if (value == 1) {
            if (!hadKey) {
                candidate = true;
                candidateUp = volumeUp;
                began = now;
                fired = false;
                return true;
            }
            candidate = false; // two buttons: the screenshot hold (or nothing), never a jump
            return false;
        }
        candidate = false; // a release ends the hold; fired stays readable until the next fresh press
        return false;
    }

    /** The jump to make now, once: FIRST (Volume Up held) or LAST (Volume Down held), else NONE. */
    int poll(long now) {
        if (!candidate || fired || now < began || now - began < LONG_MS) return NONE;
        boolean held = candidateUp ? up && !down : down && !up;
        if (!held) return NONE;
        fired = true;
        candidate = false;
        return candidateUp ? FIRST : LAST;
    }

    /** The current (or just released) press already jumped: its ordinary page step is dropped. */
    boolean fired() { return fired; }

    /** The page did not take the jump (Arrange, a menu, one page): the release keeps its ordinary step. */
    void declined() { fired = false; }

    /** Starts over with the buttons as they are now held (widgets opened or closed, input reset). */
    void reset(boolean upHeld, boolean downHeld) {
        up = upHeld;
        down = downHeld;
        candidate = fired = false;
    }
}
