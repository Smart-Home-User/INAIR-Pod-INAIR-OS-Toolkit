package app.inairos.toolkit;

/** Pure gates: installing is not a boot, and a late boot kick must never undo Stop. */
final class RootBootHelperPolicy {
    private RootBootHelperPolicy() {}

    static boolean shouldMaintain(boolean hasChoice, boolean enabled, boolean rootSelected,
            boolean rootGranted, boolean startOnBoot) {
        // Missing choice defaults on only after confirmed root; saved Off is never reset.
        return armed(!hasChoice || enabled, rootSelected, rootGranted, startOnBoot);
    }

    static boolean armed(boolean enabled, boolean rootSelected, boolean rootGranted,
            boolean startOnBoot) {
        return enabled && rootSelected && rootGranted && startOnBoot;
    }

    static boolean eligible(int boot, int installedBoot, boolean armed, boolean unlocked) {
        return armed && unlocked && boot >= 0 && installedBoot >= 0 && boot != installedBoot;
    }

    static boolean retry(int boot, int restoreBoot, int kickBoot, boolean requested,
            boolean ready, boolean running) {
        return boot >= 0 && restoreBoot == boot && kickBoot != boot
                && requested && !ready && !running;
    }
}
