package app.inairos.toolkit;

/**
 * How often {@link ShizukuManagerWake} may quietly start the Shizuku app: at most once per
 * {@link #MIN_INTERVAL_MS} and {@link #MAX_PER_WINDOW} times per {@link #WINDOW_MS}, so a
 * Shizuku app that keeps refusing can't turn into a launch loop. Times are elapsedRealtime;
 * main thread only.
 */
final class ShizukuWakeBudget {
    static final long MIN_INTERVAL_MS = 30_000L, WINDOW_MS = 10 * 60_000L;
    static final int MAX_PER_WINDOW = 3;
    private final long[] starts = new long[MAX_PER_WINDOW];
    private int count;

    boolean allowed(long now) {
        int recent = 0;
        long last = Long.MIN_VALUE;
        for (int i = 0; i < count; i++) {
            if (now - starts[i] < 0L) return false; // Clock went back: stay quiet.
            if (now - starts[i] < WINDOW_MS) recent++;
            last = Math.max(last, starts[i]);
        }
        return recent < MAX_PER_WINDOW && (count == 0 || now - last >= MIN_INTERVAL_MS);
    }

    void record(long now) {
        if (count < starts.length) starts[count++] = now;
        else {
            System.arraycopy(starts, 1, starts, 0, starts.length - 1);
            starts[starts.length - 1] = now;
        }
    }
}
