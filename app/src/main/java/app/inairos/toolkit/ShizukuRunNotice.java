package app.inairos.toolkit;

/** Short-lived help for the current Manage Shizuku dialog. Never starts, stops or reconnects anything. */
final class ShizukuRunNotice {
    static final long RESULT_MS = 15_000L;
    private enum Phase { IDLE, STARTING_ROOT, ROOT_ERROR, MANUAL_STOP, STOPPING, WIRELESS }
    private Phase phase = Phase.IDLE;
    private int generation;
    private String error = "";
    private long expiresAt;

    void clear() {
        generation++;
        phase = Phase.IDLE;
        error = "";
        expiresAt = 0;
    }

    int startRoot() {
        clear();
        phase = Phase.STARTING_ROOT;
        return generation;
    }

    void finishRoot(int attempt, String problem, long now) {
        if (attempt != generation || phase != Phase.STARTING_ROOT) return;
        clear();
        // A successful starter says nothing about Toolkit's permission or helper. Show live status instead.
        if (problem != null) {
            phase = Phase.ROOT_ERROR;
            error = problem;
            expiresAt = now + RESULT_MS;
        }
    }

    void noRoot(boolean running, boolean canStop, long now) {
        clear();
        phase = !running ? Phase.WIRELESS : canStop ? Phase.STOPPING : Phase.MANUAL_STOP;
        expiresAt = now + RESULT_MS;
    }

    String text(ShizukuKind live, boolean running, boolean stopping, boolean failed, long now) {
        if (phase == Phase.IDLE) return "";
        if (live == ShizukuKind.SUI) clear();
        if (phase == Phase.STARTING_ROOT) return ShizukuRootStart.STARTING;
        if (phase == Phase.STOPPING) {
            if (stopping) return MainActivity.runsAsStopping();
            // A failed or unconfirmed stop must keep the failure shown by the main status card.
            if (failed || running) clear();
            else {
                phase = Phase.WIRELESS;
                expiresAt = now + RESULT_MS;
            }
        }
        if (now >= expiresAt) clear();
        if (phase == Phase.ROOT_ERROR) {
            if (live != ShizukuKind.ROOT) return error;
            clear();
        }
        if (phase == Phase.MANUAL_STOP && !running) phase = Phase.WIRELESS;
        if (phase == Phase.WIRELESS && running || phase == Phase.MANUAL_STOP && live == ShizukuKind.NO_ROOT) clear();
        return phase == Phase.WIRELESS ? MainActivity.runsAsStartWireless()
                : phase == Phase.MANUAL_STOP ? MainActivity.runsAsNeedsKey() : "";
    }
}
