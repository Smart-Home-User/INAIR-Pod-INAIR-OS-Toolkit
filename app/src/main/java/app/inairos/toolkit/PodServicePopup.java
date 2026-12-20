package app.inairos.toolkit;

import android.view.Display;

/**
 * The Start and Stop popups. They show on the external display, also while Toolkit itself is off. The center + Volume
 * hold works without one too, so they show on the Pod's own round screen then. Every other popup belongs to the
 * external display only. Pure.
 */
final class PodServicePopup {
    private PodServicePopup() {}

    /** The Pod's screen as a popup destination: its display, size, layer stack and reference size. */
    static final int[] TARGET = {Display.DEFAULT_DISPLAY, 416, 416, 0, 416, 416};
    /** A hold or release hint normally stays until the buttons say otherwise; on the Pod's screen it's never left behind. */
    static final long HELD_LIMIT_MS = 8_000L;

    /** Countdown, release hint and result of starting or stopping Toolkit with the buttons. */
    static boolean service(String key) {
        if (key == null) return false;
        return key.equals(ControllerFeedbackAssets.STARTING) || key.equals(ControllerFeedbackAssets.STARTED)
                || key.equals(ControllerFeedbackAssets.START_FAILED) || key.equals(ControllerFeedbackAssets.SERVICE_STOPPED)
                || key.startsWith("start_progress_") || key.startsWith("hold_progress_")
                || key.startsWith("release_START_") || key.startsWith("release_STOP_");
    }

    /** The popups of a start in progress, before Toolkit runs. */
    static boolean starting(String key) {
        return key != null && (key.equals(ControllerFeedbackAssets.STARTING) || key.startsWith("start_progress_") || key.startsWith("release_START_"));
    }

    static boolean onPod(String key, boolean externalDisplay, boolean screenOn) {
        return service(key) && !externalDisplay && screenOn;
    }

    static long duration(long asked) {
        return asked < 0L ? HELD_LIMIT_MS : Math.min(asked, 13_000L);
    }

    /** From the Pod's screen to an external one or back. */
    static boolean changesScreen(int from, int to) {
        return (from == Display.DEFAULT_DISPLAY) != (to == Display.DEFAULT_DISPLAY);
    }
}
