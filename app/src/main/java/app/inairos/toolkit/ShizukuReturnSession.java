package app.inairos.toolkit;

/** In-memory ownership only: public intents cannot authorize a return or service action. */
final class ShizukuReturnSession {
    static final long RETURN_CONFIRM_MS = 3_000L;

    static boolean windowInForeground(boolean resumed, boolean focused, boolean displayOn) {
        // Multi-resume and a focused task on an OFF virtual display are not proof
        // that INAIR actually brought the Toolkit window forward.
        return resumed && focused && displayOn;
    }

    static long helperWaitRemainingMs(long startedAt, long now) {
        return ShizukuStartupGrace.remainingMs(startedAt, now);
    }

    private int taskId = -1;
    private boolean opened;
    void begin(int originalTask) { taskId = originalTask; opened = false; }
    void openedForAction() { if (taskId >= 0) opened = true; }
    int complete(boolean confirmed) {
        int target = confirmed && opened ? taskId : -1;
        cancel();
        return target;
    }
    /**
     * Shizuku is running, so go back to Toolkit now instead of after its helper connects. Returns the
     * task once (when this action opened Shizuku); a later {@link #complete} then returns -1.
     */
    int takeEarlyReturn() {
        return complete(true);
    }
    void cancel() { taskId = -1; opened = false; }
}
