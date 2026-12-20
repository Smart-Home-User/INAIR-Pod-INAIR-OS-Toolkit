package app.inairos.toolkit;

/** A tap waiting behind earlier work should not arrive seconds later, including after sleep. */
final class RemoteTap {
    private RemoteTap() {}

    static boolean fresh(long queued, long now) {
        return queued >= 0 && now >= queued && now - queued <= 2_500L;
    }

    static boolean fresh(long queued) {
        return fresh(queued, android.os.SystemClock.elapsedRealtime());
    }
}
