package app.inairos.toolkit;

/** Observation lifetime only; never grants a drawing or input lease. */
final class FeedbackObserverPolicy {
    enum Mode { STOPPED, ACTIVE, STANDBY }

    static Mode mode(boolean contextAvailable, boolean destroying, boolean privilegeLost,
            boolean controllerEnabled, boolean standbyConfigured) {
        if (!contextAvailable || destroying || privilegeLost) return Mode.STOPPED;
        if (controllerEnabled) return Mode.ACTIVE;
        return standbyConfigured ? Mode.STANDBY : Mode.STOPPED;
    }
}
