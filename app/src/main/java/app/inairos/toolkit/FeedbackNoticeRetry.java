package app.inairos.toolkit;

/** One short-lived, latest-only request. No timer, rendering, input or persisted state. */
final class FeedbackNoticeRetry<T> {
    static final long WINDOW_MS = 2_500L;
    static final long RETRY_DELAY_MS = 250L;
    private static final int MAX_ATTEMPTS = 11;
    private T value;
    private long createdAt, session, request;
    private int attempts;

    void begin(T next, long now, long ownerSession, long ownerRequest) {
        clear();
        if (next == null || now < 0) return;
        value = next; createdAt = now; session = ownerSession; request = ownerRequest;
    }

    T current(long now, long ownerSession, long ownerRequest) {
        if (value != null && (now < createdAt || now - createdAt >= WINDOW_MS
                || ownerSession != session || ownerRequest != request)) clear();
        return value;
    }

    T attempt(long now, long ownerSession, long ownerRequest) {
        T next = current(now, ownerSession, ownerRequest);
        if (next == null) return null;
        if (attempts >= MAX_ATTEMPTS) { clear(); return null; }
        ++attempts;
        return next;
    }

    long remaining(long now, long ownerSession, long ownerRequest) {
        return current(now, ownerSession, ownerRequest) == null ? 0L : WINDOW_MS - (now - createdAt);
    }

    void clear() { value = null; attempts = 0; createdAt = session = request = 0L; }
}
