package app.inairos.toolkit;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Portable ordered selections. The same validation is used for saved data and helper IPC. */
final class CompanionApps {
    static final String KEY = "companion_apps_multi";
    static final int MAX = WindowCapacity.LIMIT - 1;
    private static final String SEP = "\u001f";

    static boolean subject(String pkg) {
        return Ai3dRules.packageName(pkg) && !BuildConfig.APPLICATION_ID.equals(pkg)
                && !WindowPositionRules.excluded(pkg);
    }

    static boolean valid(String owner, List<String> apps) {
        return apps != null && apps.size() <= MAX && ConnectAutomation.validSelection(apps)
                && (apps.isEmpty() || subject(owner) && !apps.contains(owner)
                && apps.stream().noneMatch(WindowPositionRules::excluded));
    }

    static Map<String,List<String>> decode(Collection<?> rows) {
        if (rows == null || rows.size() > WindowPositionRules.MAX_RULES) throw new IllegalArgumentException();
        int chars = 0;
        Map<String,List<String>> rules = new HashMap<>();
        for (Object row : rows) {
            if (!(row instanceof String text) || text.length() > (MAX + 1) * 256
                    || (chars += text.length()) > 96_000) throw new IllegalArgumentException();
            String[] parts = text.split(SEP, -1);
            if (parts.length < 2 || parts.length > MAX + 1) throw new IllegalArgumentException();
            List<String> apps = List.copyOf(Arrays.asList(parts).subList(1, parts.length));
            if (!valid(parts[0], apps) || rules.put(parts[0], apps) != null) throw new IllegalArgumentException();
        }
        return Map.copyOf(rules);
    }

    static Set<String> encode(Map<String,List<String>> rules) {
        Set<String> rows = new HashSet<>();
        rules.forEach((owner, apps) -> {
            if (!apps.isEmpty()) rows.add(owner + SEP + String.join(SEP, apps));
        });
        decode(rows);
        return rows;
    }

    static boolean validRows(Set<?> rows) {
        try { decode(rows); return true; }
        catch (IllegalArgumentException invalid) { return false; }
    }

    /** A submitted launch is consumed at its first observed window, even if the reply was uncertain. */
    static final class Origins {
        private record Task(int id, String pkg) {}
        private final Map<String,Long> pending = new HashMap<>();
        private final java.util.LinkedHashSet<Task> generated = new java.util.LinkedHashSet<>();
        private static final long ACK_WINDOW_MS = 15_000L;

        synchronized boolean reserve(String pkg, long now) {
            pending.values().removeIf(until -> until <= now);
            if (pending.size() >= WindowPositionRules.MAX_RULES || pending.containsKey(pkg)) return false;
            pending.put(pkg, now + ACK_WINDOW_MS);
            return true;
        }

        private boolean remember(WindowCapacity.Slot slot, long now) {
            if (slot.task() < 0) return false;
            Task task = new Task(slot.task(), slot.pkg());
            Long until = pending.remove(slot.pkg());
            if (until != null && now < until) {
                generated.add(task);
                if (generated.size() > WindowPositionRules.MAX_RULES) generated.remove(generated.iterator().next());
            }
            return generated.contains(task);
        }

        synchronized void observe(List<WindowCapacity.Slot> slots, long now) {
            if (slots != null) for (var slot : slots) remember(slot, now);
        }

        synchronized boolean generated(WindowCapacity.Slot slot, long now) {
            return remember(slot, now);
        }

        synchronized void clear() { pending.clear(); generated.clear(); }
    }

    private CompanionApps() {}
}
