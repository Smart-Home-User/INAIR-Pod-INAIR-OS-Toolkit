package app.inairos.toolkit;

/** Short event-triggered settling only; never an idle display watchdog. */
final class PopupTargetRetry {
    static final long DELAY_MS = 240L;
    static final int MAX_RETRIES = 6;
    private PopupTargetRetry() {}

    static boolean mayRetry(int attempt, int requestedGeneration, int currentGeneration,
            boolean controllerRunning, boolean externalConnected) {
        return attempt >= 0 && attempt < MAX_RETRIES
                && requestedGeneration == currentGeneration
                && controllerRunning && externalConnected;
    }
}
