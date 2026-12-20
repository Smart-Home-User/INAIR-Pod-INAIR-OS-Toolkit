package app.inairos.toolkit;

/**
 * Keeps the Pod's touch handling (helper) on the same Utilities screen and Timer/Stopwatch tab that Toolkit draws.
 * Before, nothing sent Toolkit's screen to the helper: after the widgets came back from a Pod wake the helper started on
 * the Utilities main screen while Toolkit still drew the compass calibration guide, so its back arrow did nothing.
 * Pure.
 */
final class PodToolModeSync {
    private PodToolModeSync() { }

    /** Toolkit resends the screens this often while the widgets show (also right after changes and when shown). */
    static final long REFRESH_MS = 2_000L;
    /** The helper ignores a resend this soon after its own tap changed the screen (Toolkit may not have seen it yet). */
    static final long LOCAL_TAP_GRACE_MS = 400L;
    /** Highest Utilities screen (PodWidgetDeckWindowView.MODE_MAGNET_SETTINGS). */
    static final int MAX_SENSOR_MODE = 11;

    static boolean valid(int timeMode, int sensorMode) {
        return timeMode >= 0 && timeMode <= 2 && sensorMode >= 0 && sensorMode <= MAX_SENSOR_MODE;
    }

    static boolean accept(long now, long lastLocalTapAt) {
        return lastLocalTapAt <= 0L || now - lastLocalTapAt >= LOCAL_TAP_GRACE_MS || now < lastLocalTapAt;
    }

    /** Timer/Stopwatch: only a real tab (1 timer, 2 stopwatch) moves the helper; 0 (not chosen yet) never does. */
    static boolean adoptTimeMode(int pushed, int current) {
        return (pushed == 1 || pushed == 2) && pushed != current;
    }
}
