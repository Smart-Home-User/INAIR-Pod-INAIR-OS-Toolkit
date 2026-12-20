package app.inairos.toolkit;

/** Boot-scoped deduplication and monotonic timing; origin denotes correlation, not causality. */
final class BootReadinessPolicy {
    private BootReadinessPolicy() {}

    static boolean shouldRecordReady(int boot, int recordedBoot) {
        // An unknown boot ID cannot support a durable once-per-boot claim.
        return boot >= 0 && boot != recordedBoot;
    }

    static boolean hasRestoreMarker(int boot, int restoreBoot, long restoreAt, long now) {
        return boot >= 0 && boot == restoreBoot && restoreAt >= 0L && now >= restoreAt;
    }

    static boolean shouldMarkRestore(int boot, int restoreBoot, long restoreAt, long now) {
        return boot >= 0 && now >= 0L && !hasRestoreMarker(boot, restoreBoot, restoreAt, now);
    }

    static String origin(int boot, int restoreBoot, long restoreAt, long now) {
        return hasRestoreMarker(boot, restoreBoot, restoreAt, now)
                ? "after_boot_restore" : "service_start";
    }

    static long elapsedAfterRestore(int boot, int restoreBoot, long restoreAt, long now) {
        return hasRestoreMarker(boot, restoreBoot, restoreAt, now) ? now - restoreAt : -1L;
    }
}
