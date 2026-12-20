package app.inairos.toolkit;

import java.util.Set;

/**
 * The connect automation waits for INAIR Home or an app window after a reconnect. When it had to wait and
 * the user opened or closed app windows meanwhile, it skips instead of popping up mid-task. Pure, so the fixture can
 * check it.
 */
final class TriggerWindowWatch {
    private TriggerWindowWatch() {}

    /**
     * True when the app windows (task ids) now differ from those when the trigger first had to wait. No baseline, a
     * baseline from an earlier connection, or an empty or unreadable list counts as unchanged (an unreadable list
     * reads as empty), so a normal reconnect still runs the automation.
     */
    static boolean changed(Set<Integer> baseline, boolean baselineForThisConnection, Set<Integer> now) {
        return baselineForThisConnection && baseline != null && now != null
                && !baseline.isEmpty() && !now.isEmpty() && !baseline.equals(now);
    }
}
