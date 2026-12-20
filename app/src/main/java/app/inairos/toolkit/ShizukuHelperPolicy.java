package app.inairos.toolkit;

/** Connection timing and lifecycle protocol; never starts or stops a process. */
final class ShizukuHelperPolicy {
    static final long CALL_TIMEOUT_MS = 8_000L;
    // Shizuku gives its starter 30 seconds. A local timeout must not destroy that record.
    static final long BIND_TIMEOUT_MS = 35_000L;
    static final long ATTEMPT_TIMEOUT_MS = 60_000L;
    static final int DESTROY_TRANSACTION = 16_777_115;

    static boolean current(long began, long now) {
        return began >= 0 && now >= began && now - began < ATTEMPT_TIMEOUT_MS;
    }

    static long delay(long began, long now, boolean waitingForHelper) {
        if (!current(began, now)) return 0;
        return Math.min(ATTEMPT_TIMEOUT_MS - (now - began),
                waitingForHelper ? BIND_TIMEOUT_MS : CALL_TIMEOUT_MS);
    }

    static boolean versionMatches(int actual, int expected) {
        return expected > 0 && actual == expected;
    }

    static boolean mayDestroy(int callerUid, int helperUid) {
        return (helperUid == 0 || helperUid == 2000) && callerUid == helperUid;
    }
}
