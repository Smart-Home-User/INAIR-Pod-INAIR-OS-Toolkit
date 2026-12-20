package app.inairos.toolkit;

/** Pure gates shared by boot broadcasts and process-availability recovery. */
final class BootRestorePolicy {
    private BootRestorePolicy() {}

    static boolean shouldRestore(int boot, int seenBoot, int handledBoot,
            boolean enabled, boolean bootBroadcast) {
        // Installing/updating/opening the app is not itself a new boot.
        return boot >= 0 && enabled && boot != handledBoot
                && (bootBroadcast || (seenBoot >= 0 && boot != seenBoot));
    }

    static boolean shouldRetryBootBroadcast(int boot, int restoreBoot, int broadcastStartBoot,
            boolean requested, boolean enabled, boolean ready, boolean serviceRunning) {
        // Claiming a restore is not proof Android accepted a foreground-service start.
        // The real boot receiver gets one attempt after an early process-entry failure.
        // Stop clears restoreBoot; duplicate broadcasts must not renew the retry budget.
        return boot >= 0 && boot == restoreBoot && boot != broadcastStartBoot
                && requested && enabled && !ready && !serviceRunning;
    }

    // A successful connection alone says nothing about why the controller was started.
    static boolean automaticDisplayStart(int boot, int restored, int manual, boolean requested, boolean enabled) {
        return boot >= 0 && boot == restored && boot != manual && requested && enabled;
    }

    enum WidgetAction { NONE, CANCEL, WAIT, OPEN }

    static WidgetAction widgetAction(int boot, int pendingBoot, boolean requested,
            boolean bootEnabled, boolean widgetsEnabled, boolean hasPages,
            boolean externalDisplay, boolean inputReady) {
        if (boot < 0 || boot != pendingBoot) return WidgetAction.NONE;
        if (!requested || !bootEnabled || !widgetsEnabled || !hasPages || externalDisplay) {
            return WidgetAction.CANCEL;
        }
        return inputReady ? WidgetAction.OPEN : WidgetAction.WAIT;
    }
}
