package app.inairos.toolkit;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Pure migration of deck IDs. Unknown hidden keys belong to other settings and are preserved. */
final class WidgetPageGroups {
    static final String MIGRATED = "remote_controls_group_v1";
    static final String POD_SETTINGS_MIGRATED = "pod_settings_group_v1";
    // Only the parsed IDs depend solely on the stored string. Never cache visibility or migration decisions.
    private record Parsed(String order, int[] ids) {}
    private static volatile Parsed recent = new Parsed(null, new int[0]);
    private static int[] parsedIds(String value) {
        Parsed last = recent;
        if (java.util.Objects.equals(last.order(), value)) return last.ids();
        String[] tokens = value == null ? new String[0] : value.split(",");
        int[] ids = new int[tokens.length];
        int length = 0;
        for (String token : tokens) {
            try {
                int id = Integer.parseInt(token.trim());
                ids[length++] = id;
            } catch (NumberFormatException ignored) { }
        }
        if (length != ids.length) ids = Arrays.copyOf(ids, length);
        if (value == null || value.length() <= 64) recent = new Parsed(value, ids);
        return ids;
    }
    static int[] order(String value) {
        // deckOrder always returns an independent array, including for a normalized order.
        return WidgetPages.deckOrder(parsedIds(value));
    }
    static String encode(int[] ids) {
        StringBuilder out = new StringBuilder();
        for (int id : WidgetPages.deckOrder(ids)) { if (out.length() > 0) out.append(','); out.append(id); }
        return out.toString();
    }
    static boolean explicit(String order, Set<String> hidden, int preferred) {
        return explicit(order, hidden, preferred, WidgetPages.REMOTE_CONTROLS);
    }
    static boolean explicitPodSettings(String order, Set<String> hidden, int preferred) {
        return explicit(order, hidden, preferred, WidgetPages.POD_SETTINGS);
    }
    private static boolean explicit(String order, Set<String> hidden, int preferred, int group) {
        if (preferred == group || hidden.contains(Integer.toString(group))) return true;
        for (int id : parsedIds(order)) if (id == group) return true;
        return false;
    }
    static Set<String> hidden(Set<String> previous, boolean explicit) {
        return hidden(previous, explicit, 1, WidgetPages.BLUETOOTH_MOUSE, WidgetPages.REMOTE_CONTROLS);
    }
    static Set<String> hiddenPodSettings(Set<String> previous, boolean explicit) {
        return hidden(previous, explicit, WidgetPages.DEBUGGING, WidgetPages.CONTROLS, WidgetPages.POD_SETTINGS);
    }
    private static Set<String> hidden(Set<String> previous, boolean explicit, int first, int second, int group) {
        Set<String> next = new HashSet<>(previous);
        String groupKey = Integer.toString(group);
        boolean hide = previous.contains(groupKey) || (!explicit
                && previous.contains(Integer.toString(first)) && previous.contains(Integer.toString(second)));
        next.remove(Integer.toString(first)); next.remove(Integer.toString(second));
        if (hide) next.add(groupKey); else next.remove(groupKey);
        return next;
    }
    /** Portable imports omit migration markers, so legacy values must still be recognized later. */
    static boolean hasLegacyChildren(String order, Set<String> hidden, int preferred) {
        if (legacyChild(preferred)) return true;
        for (String value : hidden) {
            try { if (legacyChild(Integer.parseInt(value))) return true; }
            catch (NumberFormatException ignored) { }
        }
        for (int id : parsedIds(order)) if (legacyChild(id)) return true;
        return false;
    }
    private static boolean legacyChild(int id) {
        return id == 1 || id == WidgetPages.BLUETOOTH_MOUSE
                || id == WidgetPages.DEBUGGING || id == WidgetPages.CONTROLS;
    }
    private WidgetPageGroups() { }
}
