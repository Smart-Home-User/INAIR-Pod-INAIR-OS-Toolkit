package app.inairos.toolkit;

/**
 * Whether the helper should keep running while Toolkit's callback is gone. When Toolkit was uninstalled, or its UID
 * changed (another install under the same name), the helper gives INAIR's native input back and ends instead of
 * waiting for an app that won't come back. Pure.
 */
final class ToolkitPresencePolicy {
    private ToolkitPresencePolicy() {}

    static final int KEEP = 0, RECHECK = 1, EXIT = 2;
    /** Checks while the package is missing, and how many in a row end the helper (an update replaces it briefly). */
    static final long RECHECK_MS = 4_000L, PERIOD_MS = 30_000L, FIRST_MS = 5_000L;
    static final int MISSES = 3;
    /** A lookup that failed for another reason (not "no such package"). */
    static final int UNKNOWN = 0;

    /**
     * @param installedUid Toolkit's UID now, -1 when it isn't installed, {@link #UNKNOWN} when that can't be told
     * @param knownUid     the UID this helper serves (0: never looked up)
     * @param misses       missing lookups in a row before this one
     */
    static int decide(int installedUid, int knownUid, int misses) {
        if (installedUid == UNKNOWN) return KEEP;
        if (installedUid < 0) return misses + 1 >= MISSES ? EXIT : RECHECK;
        return knownUid > 0 && installedUid != knownUid ? EXIT : KEEP;
    }
}
