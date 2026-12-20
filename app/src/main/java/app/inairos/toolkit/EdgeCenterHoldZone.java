package app.inairos.toolkit;

/** Mirrored center strips on the Pod's normalized 416 by 416 touch surface. */
final class EdgeCenterHoldZone {
    private static final float SIZE = 416f;
    private static final float LEFT = 128f;
    private static final float RIGHT = 288f;
    static final int DEFAULT_DEPTH = 72;
    static final int MIN_DEPTH = 48;
    static final int MAX_DEPTH = 112;
    // Replace the whole value so an input frame never sees a partially updated set.
    private static volatile Depths depths = new Depths(DEFAULT_DEPTH, DEFAULT_DEPTH,
            DEFAULT_DEPTH, DEFAULT_DEPTH);

    record Depths(int top, int bottom, int left, int right) {}

    private EdgeCenterHoldZone() {}

    static boolean validDepth(int value) {
        return value >= MIN_DEPTH && value <= MAX_DEPTH;
    }

    static boolean configure(int top, int bottom, int left, int right) {
        if (!validDepth(top) || !validDepth(bottom)
                || !validDepth(left) || !validDepth(right)) return false;
        depths = new Depths(top, bottom, left, right);
        return true;
    }

    static Depths current() { return depths; }

    static boolean containsTop(float x, float y) {
        return x >= LEFT && x <= RIGHT && y >= 0f && y <= depths.top();
    }

    static boolean containsBottom(float x, float y) {
        return x >= LEFT && x <= RIGHT && y >= SIZE - depths.bottom() && y <= SIZE;
    }

    static boolean containsLeft(float x, float y) {
        return x >= 0f && x <= depths.left() && y >= LEFT && y <= RIGHT;
    }

    static boolean containsRight(float x, float y) {
        return x >= SIZE - depths.right() && x <= SIZE && y >= LEFT && y <= RIGHT;
    }
}
