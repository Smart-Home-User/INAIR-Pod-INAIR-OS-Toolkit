package app.inairos.toolkit;

/** Ownership gate for microphone workers. Hold this monitor through guarded callbacks. */
final class SoundSession {
    private long generation;
    private boolean active;

    synchronized long start() {
        active = true;
        return ++generation;
    }

    synchronized void stop() {
        active = false;
        generation++;
    }

    synchronized boolean isCurrent(long expected) {
        return active && generation == expected;
    }

    synchronized boolean finish(long expected) {
        if (!isCurrent(expected)) return false;
        active = false;
        return true;
    }
}
