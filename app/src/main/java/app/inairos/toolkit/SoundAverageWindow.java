package app.inairos.toolkit;

/**
 * A steadier reading for matching a reference meter: the energy average (not the plain dB average) of the
 * readings from the last {@link #WINDOW_MS} milliseconds. Pure; the service feeds it each live reading.
 * Fed each buffer's own level with its length, it is a true 3 s Leq of the weighted sound (it averaged the
 * Fast/Slow-smoothed readings, so it depended on Slow or Fast and carried earlier sound into the window).
 */
final class SoundAverageWindow {
    static final long WINDOW_MS = 3000L;
    private static final int CAPACITY = 128;
    private final long[] times = new long[CAPACITY];
    private final double[] energies = new double[CAPACITY];
    private final double[] weights = new double[CAPACITY];
    private int start, size;

    synchronized void reset() { start = 0; size = 0; }

    synchronized void add(long nowMs, float db) { add(nowMs, db, 1d); }

    /** A reading that covers {@code seconds} of sound (a buffer's own level); longer ones count more. */
    synchronized void add(long nowMs, float db, double seconds) {
        if (!Float.isFinite(db) || !(seconds > 0d)) return;
        if (size > 0 && nowMs < times[(start + size - 1) % CAPACITY]) reset(); // clock went backwards
        if (size == CAPACITY) { start = (start + 1) % CAPACITY; size--; }
        int at = (start + size) % CAPACITY;
        times[at] = nowMs;
        energies[at] = Math.pow(10d, db / 10d);
        weights[at] = seconds;
        size++;
        drop(nowMs);
    }

    /** Energy average over the window, or NaN when there is no reading in it. */
    synchronized float average(long nowMs) {
        drop(nowMs);
        if (size == 0) return Float.NaN;
        double sum = 0d, total = 0d;
        for (int i = 0; i < size; i++) {
            int at = (start + i) % CAPACITY;
            sum += energies[at] * weights[at];
            total += weights[at];
        }
        return (float) (10d * Math.log10(sum / total));
    }

    synchronized int count() { return size; }

    private void drop(long nowMs) {
        while (size > 0 && nowMs - times[start] > WINDOW_MS) { start = (start + 1) % CAPACITY; size--; }
    }
}
