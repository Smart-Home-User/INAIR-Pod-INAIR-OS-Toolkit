package app.inairos.toolkit;

/**
 * Where things are on the voice question's Pod screen card (drawn by Toolkit, shown and tapped in the helper), and
 * what can happen to a question. The card is 316 px wide and sits in the middle of the Pod's 416 px screen. No Android
 * types, so it can be tested on its own.
 */
final class VoiceQuestionLayout {
    /**
     * Question events (onVoiceQuestion): on a screen, couldn't be shown, Yes, No, went away by itself (it may be asked
     * again with the voice card), nobody answered in time (the press ends).
     */
    static final int OPENED = 1, FAILED = 2, YES = 3, NO = 4, CLOSED = 5, TIMED_OUT = 6;
    /** A question stays this long at most (the helper ends it then, also if Toolkit doesn't). */
    static final long MAX_MS = 60_000L;

    static final int POD_SIZE = 416, CARD_WIDTH = 316;
    /** The card with No and Yes buttons (the Pod widgets are open), and the one without (INAIR's own screen). */
    static final int BUTTONS_HEIGHT = 228, PLAIN_HEIGHT = 188;
    /** Card coordinates: the title area, the microphone line's baseline, the listening bar, the hint's baseline. */
    static final float TITLE_TOP = 16f, TITLE_BOTTOM = 72f, MIC_BASELINE = 98f;
    static final float BAR_LEFT = 48f, BAR_TOP = 112f, BAR_RIGHT = 268f, BAR_BOTTOM = 116f, HINT_BASELINE = 142f;
    static final float BUTTON_TOP = 156f, BUTTON_BOTTOM = 208f;
    static final float NO_LEFT = 20f, NO_RIGHT = 152f, YES_LEFT = 164f, YES_RIGHT = 296f;

    private VoiceQuestionLayout() {}

    /** The card's top on the Pod screen for a card {@code height} px tall. */
    static float podTop(int height) { return (POD_SIZE - height) / 2f; }

    static float podLeft() { return (POD_SIZE - CARD_WIDTH) / 2f; }

    /** The listening bar on the Pod screen: left, top, right, bottom. */
    static float[] podBar(int height) {
        float left = podLeft(), top = podTop(height);
        return new float[]{left + BAR_LEFT, top + BAR_TOP, left + BAR_RIGHT, top + BAR_BOTTOM};
    }

    /**
     * A tap at (x, y) on the Pod screen, on the card with buttons: YES, NO, or 0 for anywhere else (the question
     * stays). A few pixels around each button count too, as on the Pod widgets.
     */
    static int podHit(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return 0;
        float left = podLeft(), top = podTop(BUTTONS_HEIGHT), slop = 6f;
        float cy = y - top;
        if (cy < BUTTON_TOP - slop || cy > BUTTON_BOTTOM + slop) return 0;
        float cx = x - left;
        if (cx >= NO_LEFT - slop && cx <= NO_RIGHT + 5f) return NO;  // The gap between them is split
        if (cx >= YES_LEFT - 5f && cx <= YES_RIGHT + slop) return YES;
        return 0;
    }

    /**
     * A tap that began at (startX, startY) and lifted at (endX, endY): the button it began and ended on, or 0 when
     * it slid from one to the other or off them.
     */
    static int podButton(float startX, float startY, float endX, float endY) {
        int start = podHit(startX, startY);
        return start != 0 && podHit(endX, endY) == start ? start : 0;
    }

    /** How much of the listening bar is left: 1 when it starts, 0 when the microphone stops. */
    static float barLeft(long now, long from, long until) {
        if (until <= from) return 0f;
        return Math.max(0f, Math.min(1f, (until - now) / (float) (until - from)));
    }
}
