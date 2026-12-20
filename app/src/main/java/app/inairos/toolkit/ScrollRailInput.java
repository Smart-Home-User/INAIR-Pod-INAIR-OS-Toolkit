package app.inairos.toolkit;

import java.util.function.DoubleConsumer;
import java.util.function.IntConsumer;

/** Owned input for dedicated app rails. Track taps page, while thumb/rail drags map absolute progress. */
final class ScrollRailInput {
    record Geometry(float width, float height, float trackTop, float trackBottom,
            float thumbTop, float thumbHeight, boolean enabled) {
        boolean valid() {
            return enabled && Float.isFinite(width) && Float.isFinite(height) && Float.isFinite(trackTop)
                    && Float.isFinite(trackBottom) && Float.isFinite(thumbTop) && Float.isFinite(thumbHeight)
                    && width > 0 && height > 0 && trackTop >= 0 && trackBottom <= height
                    && trackBottom > trackTop && thumbHeight > 0 && thumbHeight <= trackBottom - trackTop;
        }

        int direction(float y) {
            return y < thumbTop ? -1 : y > thumbTop + thumbHeight ? 1 : 0;
        }
    }
    private final DoubleConsumer scroll;
    private final IntConsumer page;
    private boolean owned;
    private boolean cancelled;
    private boolean moved;
    private float downX;
    private float downY;
    private float grab;
    private int direction;

    ScrollRailInput(DoubleConsumer scroll, IntConsumer page) {
        this.scroll = scroll;
        this.page = page;
    }

    boolean active() {
        return owned && !cancelled;
    }

    void cancel() {
        cancelled = true;
    }

    boolean event(int action, int pointers, float x, float y, Geometry geometry, float slop) {
        if (action == 0) {
            owned = false;
            cancelled = false;
            moved = false;
            if (geometry == null || !geometry.valid() || pointers != 1 || !Float.isFinite(x)
                    || !Float.isFinite(y) || x < 0 || x > geometry.width || y < 0 || y > geometry.height) {
                return false;
            }
            owned = true;
            downX = x;
            downY = y;
            direction = geometry.direction(y);
            grab = direction == 0 ? y - geometry.thumbTop : geometry.thumbHeight * .5f;
        }
        if (!owned) return false;
        if (geometry == null || !geometry.valid() || pointers != 1 || !Float.isFinite(x)
                || !Float.isFinite(y) || !Float.isFinite(slop) || slop < 0
                || action != 0 && action != 1 && action != 2) {
            cancel();
        }
        if (!cancelled) {
            if (Math.hypot(x - downX, y - downY) > slop) moved = true;
            if (action == 2 && (direction == 0 || moved) || action == 1 && moved) {
                double progress = (y - geometry.trackTop - grab)
                        / Math.max(1f, geometry.trackBottom - geometry.trackTop - geometry.thumbHeight);
                scroll.accept(Math.max(0d, Math.min(1d, progress)));
            } else if (action == 1 && direction != 0 && geometry.direction(y) == direction
                    && x >= 0 && x <= geometry.width && y >= 0 && y <= geometry.height) {
                page.accept(direction);
            }
        }
        if (action == 1) {
            owned = false;
            cancelled = true;
        }
        return true;
    }
}
