package app.inairos.toolkit;

/** Read-only feedback for an explicit Start; never a worker-completion signal. */
final class ShizukuStartupConnection {
    private boolean active, interrupted;
    private int current = -1, lastKnown = -1;

    void begin(int wirelessEnabled) {
        cancel();
        active = true;
        observe(wirelessEnabled);
    }

    /** Unknown settings are not a disabled connection. Returns only a known on-to-off edge. */
    boolean observe(int wirelessEnabled) {
        if (!active) return false;
        current = wirelessEnabled == 0 || wirelessEnabled == 1 ? wirelessEnabled : -1;
        if (current < 0) return false;
        boolean lost = lastKnown == 1 && current == 0;
        interrupted |= lost;
        lastKnown = current;
        return lost;
    }

    boolean wirelessOff() { return active && current == 0; }
    boolean wasInterrupted() { return active && interrupted; }

    String pendingMessage(String normal) {
        if (!wirelessOff()) return normal;
        return interrupted ? ShizukuControlStatus.START_INTERRUPTED_WAIT
                : ShizukuControlStatus.START_WIRELESS_OFF_WAIT;
    }

    String timeoutMessage() {
        if (wasInterrupted()) return ShizukuControlStatus.START_INTERRUPTED_NOT_CONFIRMED;
        return wirelessOff() ? ShizukuControlStatus.START_WIRELESS_OFF_NOT_CONFIRMED
                : ShizukuControlStatus.START_NOT_CONFIRMED;
    }

    void cancel() {
        active = interrupted = false;
        current = lastKnown = -1;
    }
}
