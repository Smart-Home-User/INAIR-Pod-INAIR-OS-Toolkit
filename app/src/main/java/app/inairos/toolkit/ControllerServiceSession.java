package app.inairos.toolkit;

/** Main-thread service request lifetime; callbacks from an older Stop cannot end a new Start. */
final class ControllerServiceSession {
    private int generation;
    private boolean started;
    private boolean bridgeKicked;
    private boolean stopRequested;
    private boolean stopFinalized;

    void beginStart() {
        generation++;
        started = true;
        bridgeKicked = false;
        stopRequested = false;
        stopFinalized = false;
    }

    boolean connectOnce(boolean controllerRequested, Runnable connectSelected) {
        if (!started || !controllerRequested || bridgeKicked || stopRequested) return false;
        // Claim before calling: a sticky Binder callback may synchronously notify listeners.
        bridgeKicked = true;
        connectSelected.run();
        return true;
    }

    int beginStop() {
        if (stopRequested) return -1;
        started = false;
        stopRequested = true;
        stopFinalized = false;
        return ++generation;
    }

    boolean isPendingStop(int ticket) {
        return ticket == generation && stopRequested && !stopFinalized;
    }

    boolean finishStop(int ticket) {
        if (!isPendingStop(ticket)) return false;
        stopFinalized = true;
        return true;
    }

    boolean isStopRequested() { return stopRequested; }
    boolean isStopFinalized() { return stopFinalized; }
}
