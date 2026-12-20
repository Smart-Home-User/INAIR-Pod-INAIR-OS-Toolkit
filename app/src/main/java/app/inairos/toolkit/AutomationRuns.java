package app.inairos.toolkit;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The runs of app automations that are still waiting, for "If it starts again before it's done". One run
 * per key (an app's window, for its "when it opens" steps or its AI 3D change). Each waiting step joins its key's run
 * and checks before it acts that the run is still the current one, so stopping a run drops whatever it had left.
 * Thread-safe; bounded (the oldest entries go first).
 */
final class AutomationRuns {
    static final int MAX = 256;
    /** Key kinds: a window's position and "when it opens" steps, and its AI 3D change. */
    static final String WINDOW = "w", AI3D = "a";

    private long next;
    private final LinkedHashMap<String, long[]> runs = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, long[]> eldest) {
            return size() > MAX;
        }
    };

    static String key(String kind, String pkg, int taskId) {
        return kind + '\u001f' + pkg + '\u001f' + taskId;
    }

    /** A step that will wait joins the key's run (a new run when none); returns the run's id. */
    synchronized long join(String key) {
        long[] run = runs.get(key);
        if (run == null) {
            run = new long[]{++next, 0L};
            runs.put(key, run);
        }
        run[1]++;
        return run[0];
    }

    /** True while {@code id} is still the key's run (nothing stopped or replaced it). */
    synchronized boolean current(String key, long id) {
        long[] run = runs.get(key);
        return run != null && run[0] == id;
    }

    /** A step's wait ended: it acts now (when still current) or drops. */
    synchronized void fired(String key, long id) {
        long[] run = runs.get(key);
        if (run != null && run[0] == id && run[1] > 0) run[1]--;
    }

    /** True while the key's run has a step still waiting. */
    synchronized boolean waiting(String key) {
        long[] run = runs.get(key);
        return run != null && run[1] > 0;
    }

    /** Stops what's left of the key's run; true when a step was still waiting. */
    synchronized boolean stop(String key) {
        long[] run = runs.remove(key);
        return run != null && run[1] > 0;
    }

    /** Stops one app's runs of one kind (all its windows); returns how many had a step waiting. */
    synchronized int stopApp(String kind, String pkg) {
        String prefix = kind + '\u001f' + pkg + '\u001f';
        int stopped = 0;
        for (Iterator<Map.Entry<String, long[]>> it = runs.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, long[]> entry = it.next();
            if (!entry.getKey().startsWith(prefix)) continue;
            if (entry.getValue()[1] > 0) stopped++;
            it.remove();
        }
        return stopped;
    }

    /** Stops every run (the controls stopped). */
    synchronized void stopAll() {
        runs.clear();
    }

    /**
     * A new start of the key's run. With a step still waiting: {@code letFinish} skips the new start (returns false);
     * otherwise the earlier run stops and the new start goes ahead (returns true). Nothing waiting: goes ahead.
     */
    synchronized boolean startAgain(String key, boolean letFinish) {
        if (!waiting(key)) return true;
        if (letFinish) return false;
        runs.remove(key);
        return true;
    }
}
