package app.inairos.toolkit;

/** Automatic awake eligibility for the currently visible, running Time Tools tab. */
final class TimeToolAwakePolicy {
    private TimeToolAwakePolicy() {}

    static boolean hold(int page, int mode, boolean timerRunning, long timerRemainingMs,
            boolean stopwatchRunning, boolean visible, boolean external,
            boolean controllerReady, boolean destroyed) {
        if (page != 7 || mode < 0 || mode > 2 || !visible || external
                || !controllerReady || destroyed) return false;
        if (mode == 2) return stopwatchRunning;
        return timerRunning && timerRemainingMs > 0L;
    }
}
