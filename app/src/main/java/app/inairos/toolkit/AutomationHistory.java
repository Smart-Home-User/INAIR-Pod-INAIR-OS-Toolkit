package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** A helper-lifetime journal. Only actions explicitly carrying the same invocation id belong together. */
final class AutomationHistory {
    static final int MAX_RUNS = 40;
    static final int MAX_STEPS = 128;
    private static final int MAX_KEY = 256;
    private final java.util.concurrent.atomic.AtomicLong next = new java.util.concurrent.atomic.AtomicLong();
    private final LinkedHashMap<Long, ArrayList<Step>> groups = new LinkedHashMap<>(16, .75f, true);
    private int count;

    record Step(long id, String key, int action, AutomationResults.Result result) {}
    record Run(long id, String key, List<Step> steps) {}

    long begin() { return next.incrementAndGet(); }

    synchronized void add(long id, String key, int action, AutomationResults.Result result) {
        if (key == null || key.length() > MAX_KEY || !AutomationResults.valid(key, action, result)) return;
        if (id <= 0) id = begin();  // Independent events such as a change of focus.
        ArrayList<Step> steps = groups.get(id);
        if (steps != null && !steps.get(0).key().equals(key)) return;
        if (steps == null) {
            steps = new ArrayList<>(4);
            groups.put(id, steps);
        }
        steps.add(new Step(id, key, action, result));
        count++;
        while (groups.size() > MAX_RUNS || count > MAX_STEPS) {
            var oldest = groups.values().iterator();
            count -= oldest.next().size();
            oldest.remove();
        }
    }

    String[] snapshot() {
        List<Step> copy;
        synchronized (this) {
            copy = new ArrayList<>(count);
            for (var run : groups.values()) copy.addAll(run);
        }
        String[] encoded = new String[copy.size()];
        int i = 0;
        for (Step step : copy)
            encoded[i++] = step.id() + "|" + AutomationResults.encode(step.key(), step.action(), step.result());
        return encoded;
    }

    /** Null means unavailable. An empty response is a fresh helper with no results. */
    static List<Run> decode(String[] encoded) {
        if (encoded == null || encoded.length > MAX_STEPS) return null;
        var groups = new LinkedHashMap<Long, ArrayList<Step>>();
        for (String row : encoded) {
            if (row == null || row.length() > MAX_KEY + 100) return null;
            int sep = row.indexOf('|');
            if (sep < 1) return null;
            try {
                long id = Long.parseLong(row.substring(0, sep));
                String[] parts = row.substring(sep + 1).split("\u001f", -1);
                if (id <= 0 || parts.length != 6 || parts[0].length() > MAX_KEY) return null;
                int action = Integer.parseInt(parts[1]);
                var result = new AutomationResults.Result(Long.parseLong(parts[2]), Integer.parseInt(parts[3]),
                        Integer.parseInt(parts[4]), Integer.parseInt(parts[5]));
                if (!AutomationResults.valid(parts[0], action, result)) return null;
                var steps = groups.computeIfAbsent(id, ignored -> new ArrayList<>(4));
                if (groups.size() > MAX_RUNS || !steps.isEmpty() && !steps.get(0).key().equals(parts[0])) return null;
                steps.add(new Step(id, parts[0], action, result));
            } catch (NumberFormatException malformed) {
                return null;
            }
        }
        var runs = new ArrayList<Run>(groups.size());
        groups.forEach((id, steps) -> runs.add(new Run(id, steps.get(0).key(), List.copyOf(steps))));
        java.util.Collections.reverse(runs);
        return List.copyOf(runs);
    }
}
