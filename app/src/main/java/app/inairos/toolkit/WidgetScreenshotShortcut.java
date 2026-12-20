package app.inairos.toolkit;

/** Widget-only key arbitration. Never injects input or changes a mapping. */
final class WidgetScreenshotShortcut {
    static final int NONE = 0, NEXT = 1, PREVIOUS = -1, SCREENSHOT = 2;
    static final long JOIN_MS = 350L;
    static final long HOLD_MS = 2000L;
    private boolean up, down, blocked, overlap, eligible, released, heldLongEnough;
    private int first;
    private long began, togetherAt, lastAt;

    void reset(boolean upHeld, boolean downHeld) {
        up = upHeld;
        down = downHeld;
        blocked = up || down;
        overlap = eligible = false;
        released = heldLongEnough = false;
        first = NONE;
    }

    void touch(boolean touching) {
        if (touching && (up || down)) eligible = false;
    }

    /** Visual progress only; reaching 100 never captures before both releases. */
    int progress(long now) {
        if (!overlap || !eligible || blocked || (!up && !down)) return -1;
        if (now < lastAt || now < togetherAt) {
            eligible = false;
            return -1;
        }
        lastAt = now;
        if (released) return heldLongEnough ? 100 : -1;
        return (int) (Math.min(HOLD_MS, now - togetherAt) * 100L / HOLD_MS);
    }

    int key(boolean volumeUp, int value, long now, boolean noTouch) {
        if (value != 0 && value != 1) return NONE; // Ignore repeats.
        boolean wasHeld = volumeUp ? up : down;
        if ((value == 1) == wasHeld) return NONE;
        boolean hadKey = up || down;
        boolean hadBoth = up && down;
        if(hadKey&&now<lastAt)eligible=false;
        lastAt=now;
        if (volumeUp) up = value == 1; else down = value == 1;
        if (blocked) {
            if (!up && !down) reset(false, false);
            return NONE;
        }
        if (value == 1) {
            if (!hadKey) {
                first = volumeUp ? NEXT : PREVIOUS;
                began = now;
                eligible = noTouch;
                overlap = false;
                released = heldLongEnough = false;
            } else {
                overlap = true;
                eligible &= !released && noTouch && now >= began && now - began <= JOIN_MS;
                togetherAt=now; // Both buttons must overlap for the whole hold.
            }
            return NONE;
        }
        eligible &= noTouch;
        if(hadBoth){
            heldLongEnough=eligible&&now>=togetherAt&&now-togetherAt>=HOLD_MS;
            released=true;
        }
        if (up || down) return NONE;
        int result = overlap ? (eligible&&heldLongEnough ? SCREENSHOT : NONE) : first;
        reset(false, false);
        return result;
    }
}
