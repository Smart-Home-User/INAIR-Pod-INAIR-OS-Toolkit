package app.inairos.toolkit;

/** Read-only shortcut recognizer. Starting requires a fresh chord and full release. */
final class StandbyChord {
    // Starting uses the same 2-second hold as stopping.
    static final long HOLD_MS = CenterChordPolicy.STOP_HOLD_MS;
    private boolean center, up, down, ready;
    private long began = -1;
    int progressStep(long now) {
        return began >= 0 && !ready && center && (up || down)
                ? (int) Math.min(2, Math.max(0, now - began) * 3 / HOLD_MS) : -1;
    }
    int waitMillis() { return began >= 0 && !ready ? 50 : 1000; }
    int releaseMask(boolean touching) { return ready ? ShortcutReleaseHint.mask(touching, up || down) : 0; }
    void touch(boolean singleCenter) {
        center = singleCenter;
        if (!center && !ready) began = -1;
    }
    void key(boolean volumeUp, int value, long now) {
        if (value == 2) return; // Native repeat is never a fresh press.
        if (volumeUp) up = value == 1; else down = value == 1;
        if (value == 1 && center && began < 0 && !ready) began = now;
        if (!up && !down && !ready) began = -1;
    }
    boolean poll(long now, boolean anyContact) {
        if (began >= 0 && center && (up || down) && now - began >= HOLD_MS) ready = true;
        if (!ready || anyContact || up || down) return false;
        ready = false; began = -1;
        return true;
    }
}
