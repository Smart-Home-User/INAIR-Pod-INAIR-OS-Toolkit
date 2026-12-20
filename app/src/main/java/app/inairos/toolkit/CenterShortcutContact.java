package app.inairos.toolkit;

/** Small stationary center dwell can recover a cleared latch; moving swipes cannot. */
final class CenterShortcutContact {
    private int contacts;
    private float x, y, anchorX, anchorY;
    private long stableSince = -1;
    private boolean multiTouch, signalled;
    void frame(int count, float px, float py, long now) {
        contacts = count; x = px; y = py;
        if (count == 0) { multiTouch = false; signalled = false; stableSince = -1; return; }
        if (count > 1) multiTouch = true;
        if (count != 1 || multiTouch || !CenterChordPolicy.inside(x, y, 96f)) {
            stableSince = -1; return;
        }
        if (stableSince < 0 || Math.hypot(x - anchorX, y - anchorY) > 12f) {
            stableSince = now; anchorX = x; anchorY = y;
        }
    }
    boolean ready(long now) {
        return contacts == 1 && !multiTouch && stableSince >= 0 && now - stableSince >= 120
                && CenterChordPolicy.inside(x, y, 96f);
    }
    boolean recognize(boolean latched, long now) {
        return contacts == 1 && !multiTouch && CenterChordPolicy.inside(x, y, 126f)
                && (latched || ready(now));
    }
    boolean signalOnce(boolean latched, long now) {
        if (signalled || !recognize(latched, now)) return false;
        signalled = true; return true;
    }
}
