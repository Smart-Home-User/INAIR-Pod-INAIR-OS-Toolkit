package app.inairos.toolkit;

import java.util.Arrays;
import java.util.Set;

/** Portable gesture choices as ordered, validated mode IDs and a visibility bit. */
final class GesturePickerVisibility {
    private static final int HIDDEN = 0x100;
    private static final int DISTANCE = GestureModeOrder.ordinalOf("WINDOW_DISTANCE");
    private final int[] entries;

    private GesturePickerVisibility(int[] entries) { this.entries = entries; }

    static GesturePickerVisibility of(int[] order, Set<String> hidden) {
        int[] entries = order.clone();
        for (int i = 0; i < entries.length; i++) {
            if (hidden.contains(GestureModeOrder.NAMES[entries[i]])) entries[i] |= HIDDEN;
        }
        return new GesturePickerVisibility(entries);
    }

    static GesturePickerVisibility decode(int[] entries) {
        if (entries == null || entries.length != GestureModeOrder.COUNT) return null;
        int[] modes = Arrays.stream(entries).map(entry -> entry & ~HIDDEN).toArray();
        if (!GestureModeOrder.valid(modes) || Arrays.stream(entries).noneMatch(e -> (e & HIDDEN) == 0))
            return null;
        return new GesturePickerVisibility(entries.clone());
    }

    int[] encode() { return entries.clone(); }
    int modeAt(int index) { return entries[index] & ~HIDDEN; }
    boolean matches(int[] expected) { return Arrays.equals(entries, expected); }
    static boolean available(int mode, boolean distanceAvailable) {
        return mode >= 0 && mode < GestureModeOrder.COUNT && (mode != DISTANCE || distanceAvailable);
    }

    boolean shown(int mode) {
        for (int entry : entries) if ((entry & ~HIDDEN) == mode) return (entry & HIDDEN) == 0;
        return false;
    }

    int hiddenCount(boolean distanceAvailable) {
        int count = 0;
        for (int entry : entries) {
            if ((entry & HIDDEN) != 0 && available(entry & ~HIDDEN, distanceAvailable)) count++;
        }
        return count;
    }

    GestureModeOrder shownOrder() {
        return GestureModeOrder.of(Arrays.stream(entries).filter(entry -> (entry & HIDDEN) == 0).toArray());
    }

    GestureModeOrder cycle(boolean distanceAvailable) {
        GestureModeOrder shown = shownOrder();
        return distanceAvailable ? shown : shown.without(DISTANCE);
    }
}
