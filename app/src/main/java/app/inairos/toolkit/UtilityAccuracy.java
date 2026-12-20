package app.inairos.toolkit;

/** Local, transient help. Never becomes a sensor mode or sends a widget action. */
final class UtilityAccuracy {
    static final int PASS = 0, OWNED = 1, CHANGE = 2, NEXT = 3, PREVIOUS = 4;
    private boolean open, contact, armed, multiple;
    private float startX, startY;

    boolean open() { return open; }
    boolean pressed() { return !open && contact && armed; }
    void cancel() { contact = armed = multiple = false; }
    void leave() { cancel(); open = false; }

    private boolean hit(float x, float y) {
        return open ? Math.hypot(x - 96f, y - 54f) < 30f
                : Math.abs(x - 208f) <= 64f && Math.abs(y - 240f) <= 25f;
    }

    int pointer(int action, float x, float y) {
        if (action == 0) {
            cancel();
            armed = hit(x, y);
            if (!open && !armed) return PASS;
            contact = true;
            startX = x;
            startY = y;
        }
        if (!contact) return PASS;
        if (action == 3) {
            cancel();
            return OWNED;
        }
        if (action == 5 || action == 6 || !Float.isFinite(x) || !Float.isFinite(y)) multiple = true;
        float dx = x - startX, dy = y - startY;
        if (multiple || Math.hypot(dx, dy) > 22f || !hit(x, y)) armed = false;
        if (action != 1) return OWNED;
        boolean select = armed;
        boolean swipe = !multiple && Math.abs(dx) > 52f && Math.abs(dx) > Math.abs(dy);
        cancel();
        if (select) {
            open = !open;
            return CHANGE;
        }
        return swipe ? (dx < 0 ? NEXT : PREVIOUS) : OWNED;
    }
}
