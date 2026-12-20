package app.inairos.toolkit;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Main-thread app-open deduplication. Reconnect/configuration changes preserve open windows. */
final class Ai3dLaunchState {
    record Attempt(long deadline, boolean returning) {}
    /** Read-only, identity-free state for bounded Root diagnostics. */
    record Diagnostic(boolean initialized, int lastFocusedTask, int returningTask,
                      boolean tracked, boolean departed, boolean hasLaunchDeadline) {}
    private static final long NEW_TASK_WINDOW_MS = 6000L;
    private static final long RETURN_WINDOW_MS = 18000L;
    private static final long MIN_AWAY_MS = 700L;
    private final Set<Integer> consumed = new HashSet<>();
    private final Set<Integer> firstFocusEligible = new HashSet<>();
    private final Map<Integer,Long> deadlines = new HashMap<>();
    private final Map<Integer,Long> departedAt = new HashMap<>();
    private boolean initialized;
    private int lastFocusedTask = -1;
    private int returningTask = -1;
    private long returnDeadline;
    private boolean seedOnFirstKnownFocus;
    void baseline(Set<Integer> tasks, int focusedTask) {
        baseline(tasks, focusedTask, false);
    }
    void baseline(Set<Integer> tasks, int focusedTask, boolean allowFirstFocus) {
        consumed.clear();
        firstFocusEligible.clear();
        deadlines.clear();
        departedAt.clear();
        initialized = tasks != null;
        if (tasks != null) consumed.addAll(tasks);
        lastFocusedTask = focusedTask;
        returningTask = -1;
        returnDeadline = 0L;
        seedOnFirstKnownFocus = tasks != null && allowFirstFocus && focusedTask < 0;
        if (tasks != null && allowFirstFocus) {
            firstFocusEligible.addAll(tasks);
            if (focusedTask >= 0) firstFocusEligible.remove(focusedTask);
        }
    }
    void observe(Set<Integer> tasks, long now) {
        if (tasks == null) return;
        if (!initialized) baseline(tasks, -1);
        else {
            consumed.retainAll(tasks);
            firstFocusEligible.retainAll(tasks);
            deadlines.keySet().retainAll(tasks);
            departedAt.keySet().retainAll(tasks);
            if (!tasks.contains(returningTask)) {
                returningTask = -1;
                returnDeadline = 0L;
            }
            for (int task : tasks) if (!consumed.contains(task))
                deadlines.putIfAbsent(task, now + NEW_TASK_WINDOW_MS);
        }
    }
    void focus(int task, long now) {
        if (!initialized || task < 0 || task == lastFocusedTask) return;
        if (seedOnFirstKnownFocus) {
            firstFocusEligible.remove(task);
            seedOnFirstKnownFocus = false;
            lastFocusedTask = task;
            return;
        }
        int previous = lastFocusedTask;
        if (consumed.contains(lastFocusedTask)) departedAt.put(lastFocusedTask, now);
        lastFocusedTask = task;
        returningTask = -1;
        returnDeadline = 0L;
        Long leftAt = departedAt.remove(task);
        boolean firstFocus = firstFocusEligible.remove(task);
        // Ordinary returns ignore brief vendor focus bounces. The first focus
        // of a baselined background task is a one-shot foreground activation.
        if (consumed.contains(task) && ((leftAt != null && now - leftAt >= MIN_AWAY_MS)
                || (firstFocus && previous >= 0))) {
            returningTask = task;
            returnDeadline = now + RETURN_WINDOW_MS;
        }
    }
    /** A new task seen but not yet claimed, still inside its launch window. */
    boolean awaitingNewTask(long now) {
        if (!initialized) return false;
        for (Map.Entry<Integer,Long> entry : deadlines.entrySet())
            if (!consumed.contains(entry.getKey()) && now < entry.getValue()) return true;
        return false;
    }

    Attempt claim(int task, long now, int focusedTask) {
        if (!initialized || task < 0) return null;
        if (consumed.add(task)) {
            long deadline = deadlines.getOrDefault(task, 0L);
            return now < deadline ? new Attempt(deadline, false) : null;
        }
        if (task != returningTask || task != focusedTask) return null;
        long deadline = returnDeadline;
        returningTask = -1;
        returnDeadline = 0L;
        return now < deadline ? new Attempt(deadline, true) : null;
    }

    Diagnostic diagnostic(int task) {
        return new Diagnostic(initialized, lastFocusedTask, returningTask,
                consumed.contains(task), departedAt.containsKey(task), deadlines.containsKey(task));
    }
}
