package app.inairos.toolkit;

/** Invalidates already queued callbacks when physical readers are replaced. */
final class InputSessionEpoch {
    private volatile int value;

    synchronized int advance() { return ++value; }
    int current() { return value; }
    boolean matches(int expected) { return value == expected; }

    Runnable guard(int expected, Runnable callback) {
        return () -> { if (matches(expected)) callback.run(); };
    }
}
