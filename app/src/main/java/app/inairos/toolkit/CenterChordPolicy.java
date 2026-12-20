package app.inairos.toolkit;

final class CenterChordPolicy {
    static final long STOP_HOLD_MS = 2000L;
    static boolean stopReleased(boolean armed, int contacts, boolean down, boolean up) {
        return armed && contacts == 0 && !down && !up;
    }
    static boolean retain(float x, float y, float startX, float startY) {
        return inside(x, y, 126f) && Float.isFinite(startX) && Float.isFinite(startY)
                && Math.hypot(x - startX, y - startY) <= 64f;
    }
    static boolean canStop(int contacts, float x, float y, boolean keyHeld) {
        return contacts == 1 && keyHeld && inside(x, y, 126f);
    }
    static boolean inside(float x, float y, float radius) {
        return Float.isFinite(x) && Float.isFinite(y)
                && Math.hypot(x - 208f, y - 208f) <= radius;
    }
    static boolean ownedKey(boolean owned, boolean homeOnly, int code) {
        return owned && !(homeOnly && (code == 114 || code == 116));
    }
}
