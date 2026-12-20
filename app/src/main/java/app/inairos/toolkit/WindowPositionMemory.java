package app.inairos.toolkit;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The App windows list shows each window's last known position: the one Toolkit itself last set for it
 * (the list, a button or touch zone action, an automation). INAIR doesn't report where windows are: it keeps one
 * pinned window (Top center) but Bottom center and Center & recenter view are one-off moves, and windows can be
 * dragged afterwards, so this is "last known", never "now". By task ID (one per app window); in memory only, lost when
 * the helper restarts. Thread-safe.
 */
final class WindowPositionMemory {
    static final int MAX_WINDOWS = 32;

    private final LinkedHashMap<Integer, Integer> positions = new LinkedHashMap<>(16, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Integer, Integer> eldest) {
            return size() > MAX_WINDOWS;
        }
    };

    /** Toolkit pinned this window at the top center: INAIR keeps one pinned window, so no other one is any more. */
    synchronized void pinned(int taskId) {
        if (taskId < 0) return;
        dropTopExcept(taskId);
        positions.put(taskId, WindowPositionRules.TOP_CENTER);
    }

    /**
     * Toolkit moved this window to the bottom center (pin, then unpin). {@code repinnedTask}: the window that lost its
     * pin and got it back (-1 if none or unknown); {@code noneWasPinned}: INAIR reported no other pinned window.
     */
    synchronized void bottom(int taskId, int repinnedTask, boolean noneWasPinned) {
        if (taskId < 0) return;
        if (noneWasPinned) dropTopExcept(-1);
        positions.put(taskId, WindowPositionRules.BOTTOM_CENTER);
        if (repinnedTask >= 0 && repinnedTask != taskId) {
            dropTopExcept(repinnedTask);
            positions.put(repinnedTask, WindowPositionRules.TOP_CENTER);
        }
    }

    /** Toolkit centered this window (a window pinned at the top stays at the top). */
    synchronized void centered(int taskId) {
        if (taskId < 0) return;
        positions.put(taskId, WindowPositionRules.CENTER);
    }

    /** The last known position of that window, or WindowPositionRules.DEFAULT when Toolkit hasn't moved it. */
    synchronized int get(int taskId) {
        Integer rule = positions.get(taskId);
        return rule == null ? WindowPositionRules.DEFAULT : rule;
    }

    synchronized void forget(int taskId) { positions.remove(taskId); }

    private void dropTopExcept(int keep) {
        for (Iterator<Map.Entry<Integer, Integer>> it = positions.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Integer, Integer> entry = it.next();
            if (entry.getKey() != keep && entry.getValue() == WindowPositionRules.TOP_CENTER) it.remove();
        }
    }
}
