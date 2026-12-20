package app.inairos.toolkit;

/**
 * Sound level meter time weighting ("response"): Slow (1 s) or Fast (125 ms), as on standard sound level
 * meters. Slow is the default (calmer reading; the usual default of reference meter apps).
 */
final class SoundResponse {
    private SoundResponse() {}

    static final int SLOW = 0, FAST = 1;
    static final double SLOW_SECONDS = 1.0d, FAST_SECONDS = 0.125d;
    private static final String[] LABELS = {"Slow", "Fast"};

    static int sanitize(int response) { return response == FAST ? FAST : SLOW; }
    static int next(int response) { return sanitize(response) == SLOW ? FAST : SLOW; }
    static String label(int response) { return LABELS[sanitize(response)]; }
    static double seconds(int response) { return sanitize(response) == FAST ? FAST_SECONDS : SLOW_SECONDS; }
}
