package app.inairos.toolkit;

import java.util.Arrays;

/** Stable-ID moves. Hidden slots and preferred-widget IDs are never changed. */
final class WidgetShortcutOrder {
    static boolean valid(int[] order) {
        if (order == null || order.length == 0 || order.length > WidgetPages.COUNT) return false;
        boolean[] seen = new boolean[WidgetPages.COUNT];
        for (int id : order) {
            if (id < 0 || id >= seen.length || seen[id]) return false;
            seen[id] = true;
        }
        return true;
    }
    static boolean sameMembers(int[] before, int[] after) {
        if (!valid(before) || !valid(after) || before.length != after.length) return false;
        int[] a = before.clone(), b = after.clone(); Arrays.sort(a); Arrays.sort(b);
        return Arrays.equals(a, b);
    }
    static int[] move(int[] order, int source, int destination) {
        if (!valid(order)) return null;
        int from = indexOf(order, source), to = indexOf(order, destination);
        if (from < 0 || to < 0 || from == to) return null;
        int[] result = order.clone();
        if (from < to) System.arraycopy(result, from + 1, result, from, to - from);
        else System.arraycopy(result, to, result, to + 1, from - to);
        result[to] = source;
        return result;
    }
    static int[] merge(int[] full, int[] expected, int[] desired) {
        if (!valid(full) || !sameMembers(expected, desired)) return null;
        int[] result = full.clone(); int next = 0;
        for (int i = 0; i < full.length; i++) if (indexOf(expected, full[i]) >= 0) {
            if (next >= expected.length || full[i] != expected[next]) return null;
            result[i] = desired[next++];
        }
        return next == expected.length ? result : null;
    }
    static int indexOf(int[] order, int page) {
        for (int i = 0; i < order.length; i++) if (order[i] == page) return i;
        return -1;
    }
    private WidgetShortcutOrder() {}
}
