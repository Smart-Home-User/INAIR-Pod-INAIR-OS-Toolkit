package app.inairos.toolkit;

import java.util.function.IntConsumer;

/** One real +/- contact, bound to its selected Timer field until every finger is up. */
final class TimeToolRepeat {
    static final long INITIAL_DELAY_MS = PodVolumeArc.HOLD_MS;
    static final long REPEAT_DELAY_MS = PodVolumeArc.REPEAT_MS;
    static final long ACK_TIMEOUT_MS = PodVolumeArc.ACK_TIMEOUT_MS;
    static final long MAX_VALUE_MS = (99L * 3600L + 59L * 60L + 59L) * 1000L;
    private final IntConsumer step;
    private boolean owned;
    private boolean cancelled;
    private int mode;
    private int field;
    private int action;
    private float downX;
    private float downY;
    private long downAt;
    private long nextAt = -1;
    private long lastAt = -1;
    private long waitingValue = -1;
    private long waitingAt;
    private boolean repeated;

    TimeToolRepeat(IntConsumer step) {
        this.step = step;
    }

    int highlighted() {
        return owned && !cancelled ? action : 0;
    }

    void cancel() {
        cancelled = true;
        nextAt = -1;
        waitingValue = -1;
    }

    boolean event(int event, int page, int currentMode, int selectedField, long value,
            boolean running, float x, float y, long now) {
        if (event == 0) {
            owned = false;
            cancelled = false;
            nextAt = -1;
            waitingValue = -1;
            repeated = false;
            int hit = page == 7 ? TimeToolLayout.actionAt(currentMode, x, y) : 0;
            if (hit != 6 && hit != 7) return false;
            owned = true;
            mode = currentMode;
            field = selectedField;
            action = hit;
            downX = x;
            downY = y;
            downAt = now;
            lastAt = now;
            if (!eligible(page, currentMode, selectedField, value, running) || !validTime(now)) {
                cancel();
            } else {
                nextAt = now + INITIAL_DELAY_MS;
            }
            return true;
        }
        if (!owned) return false;
        if (event == 3 || event == 5 || event == 6 || !Float.isFinite(x) || !Float.isFinite(y)
                || Math.hypot(x - downX, y - downY) > 12f
                || TimeToolLayout.actionAt(mode, x, y) != action) {
            cancel();
        }
        sync(page, currentMode, selectedField, value, running, now);
        if (event == 1) {
            boolean tap = !cancelled && !repeated && now >= downAt && now - downAt <= 600L;
            int selectedAction = action;
            owned = false;
            cancel();
            if (tap) step.accept(selectedAction);
        }
        return true;
    }

    void sync(int page, int currentMode, int selectedField, long value, boolean running, long now) {
        if (!owned || cancelled) return;
        if (!validTime(now) || now < lastAt || !eligible(page, currentMode, selectedField, value, running)) {
            cancel();
        } else {
            lastAt = now;
            if (waitingValue >= 0) {
                if (value != waitingValue) waitingValue = -1;
                else if (now - waitingAt >= ACK_TIMEOUT_MS) cancel();
            }
        }
    }

    void tick(int page, int currentMode, int selectedField, long value, boolean running, long now) {
        sync(page, currentMode, selectedField, value, running, now);
        if (!owned || cancelled || waitingValue >= 0 || now < nextAt) return;
        repeated = true;
        waitingValue = value;
        waitingAt = now;
        nextAt = now + REPEAT_DELAY_MS;
        step.accept(action);
    }

    long delay(long now) {
        if (!owned || cancelled || !validTime(now) || now < lastAt) return -1;
        if (waitingValue >= 0) {
            long elapsed = now - waitingAt;
            if (elapsed >= ACK_TIMEOUT_MS) {
                cancel();
                return -1;
            }
            return Math.max(1L, Math.min(REPEAT_DELAY_MS, ACK_TIMEOUT_MS - elapsed));
        }
        return Math.max(0L, nextAt - now);
    }

    private boolean eligible(int page, int currentMode, int selectedField, long value, boolean running) {
        return page == 7 && currentMode == mode && selectedField == field && field >= 0 && field <= 2
                && value >= 0 && value <= MAX_VALUE_MS && enabled(action, currentMode, value, running);
    }

    static boolean enabled(int action, int mode, long value, boolean running) {
        if (action == 6 || action == 7) {
            return mode == 1 && value >= 0 && value <= MAX_VALUE_MS
                    && (action != 7 || value < MAX_VALUE_MS)
                    && TimeToolLayout.enabled(action, mode, value, running);
        }
        return TimeToolLayout.enabled(action, mode, value, running);
    }

    private static boolean validTime(long now) {
        return now >= 0 && now <= Long.MAX_VALUE - INITIAL_DELAY_MS;
    }
}
