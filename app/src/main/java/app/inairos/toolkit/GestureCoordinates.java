package app.inairos.toolkit;

/** Recognition uses Pod surface units, never display density or drawing scale. */
final class GestureCoordinates {
    static final float SIZE = 416f;
    static final float MOVE_SLOP = 14f;
    static final float DPAD_SLOP = 24f;
    static final float MEDIA_SLOP = 28f;
    static final float VOLUME_SLOP = 28f;
    static final float SWIPE_SLOP = 16f;
    static final float SCROLL_QUANTUM = 11f;
    static final float SCROLL_STEP = 24f;
    private GestureCoordinates() {}
    static float logical(float coordinate, float extent) {
        return coordinate * SIZE / Math.max(1f, extent);
    }
    static int repeatEdge(int edge, int direction) {
        return edge != 0 && edge == direction ? edge : 0;
    }
}
