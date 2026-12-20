package app.inairos.toolkit;

/**
 * A Pod touch that began while a Toolkit voice card showed. On INAIR's screens and the glasses the touch still goes
 * where it would (a click), and a tap (short, still, no button pressed meanwhile) closes the card. On the Pod widgets
 * the whole touch is the card's: the widgets don't get it, and it closes the card when it lifts, unless a button was
 * pressed during it (a center touch + button shortcut, such as pressing again to start listening over). Holds and swipes
 * elsewhere (a screen edge hold) don't close it. Main thread; no Android types, so it can be tested on its own.
 */
final class VoiceCardTap {
    static final long MAX_TAP_MS = 500L;
    static final float MAX_MOVE = 24f;

    private boolean armed, ownsWidgets, keyed, moved, still, widgetTap;
    private long downAt;
    private float startX, startY, lastX, lastY;

    /** The first finger landed; {@code cardShown}: a voice card is on a screen now. */
    void begin(boolean cardShown, long now, float x, float y, boolean onWidgets) {
        armed = cardShown;
        ownsWidgets = cardShown && onWidgets;
        keyed = moved = still = widgetTap = false;
        downAt = now;
        startX = lastX = x;
        startY = lastY = y;
    }

    /** A button went down. */
    void key() { if (armed) keyed = true; }

    /** The touch changed (fingers still down). */
    void move(int count, float x, float y) {
        if (!armed) return;
        if (count == 1) { lastX = x; lastY = y; }
        float dx = x - startX, dy = y - startY;
        if (count > 1 || dx * dx + dy * dy > MAX_MOVE * MAX_MOVE) moved = true;
    }

    /** The touch's timing can't be trusted (delayed or out-of-order events): it isn't a tap. */
    void untimed() { if (armed) moved = true; }

    /** Nothing else gets this touch (it began on the widgets), until it lifts. */
    boolean ownsWidgets() { return armed && ownsWidgets; }

    /** Every finger lifted: true when the card should close (or, on a question's card, a button may be answered). */
    boolean end(long now) {
        still = armed && !keyed && !moved && now - downAt <= MAX_TAP_MS;
        widgetTap = still && ownsWidgets;
        boolean close = armed && !keyed && (ownsWidgets || still);
        armed = ownsWidgets = keyed = moved = false;
        return close;
    }

    /** The touch that just ended was a real tap (short, still, no button meanwhile). */
    boolean wasTap() { return still; }

    /**
     * It was a real tap that the Pod widgets owned from the moment it began (it went to the card only, never to
     * INAIR): only such a tap can answer a question's buttons.
     */
    boolean wasWidgetTap() { return widgetTap; }

    /** Where that touch began. */
    float x() { return startX; }

    float y() { return startY; }

    /** Where it was last (with one finger) before it lifted. */
    float endX() { return lastX; }

    float endY() { return lastY; }

    void cancel() { armed = ownsWidgets = keyed = moved = still = widgetTap = false; }
}
