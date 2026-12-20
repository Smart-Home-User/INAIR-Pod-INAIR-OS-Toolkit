package app.inairos.toolkit;

import android.content.Context;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Options for the tile that was held, in the order displayed on the Pod. */
final class BluetoothModeTileMenu {
    private enum Choice {
        EARLIER("Move earlier"), LATER("Move later"), HIDE("Hide mode"), HIDE_ACTIVE("Hide after switching"),
        SHOW("Show mode"), SHOW_ALL("Show all modes");
        final String label;
        Choice(String label) { this.label = label; }
    }
    final int mode;
    private final int active;
    private final int[] order, shown;
    private final boolean[] hidden;
    private final List<Choice> choices = new ArrayList<>();

    BluetoothModeTileMenu(int mode, int active, int[] order, boolean[] hidden) {
        this.mode = mode;
        this.active = active;
        this.order = order.clone();
        this.hidden = hidden.clone();
        shown = BluetoothInputMode.shown(order, hidden, active);
        int index = indexOf(shown, mode);
        if (index < 0) throw new IllegalArgumentException("Tile is not shown");
        if (index > 0) choices.add(Choice.EARLIER);
        if (index + 1 < shown.length) choices.add(Choice.LATER);
        int visible = 0;
        for (boolean hide : hidden) if (!hide) visible++;
        if (hidden[mode]) choices.add(Choice.SHOW);
        else if (visible > 1) choices.add(mode == active ? Choice.HIDE_ACTIVE : Choice.HIDE);
        if (visible < order.length) choices.add(Choice.SHOW_ALL);
    }

    int size() { return choices.size(); }
    String[] labels() {
        String[] labels = new String[size()];
        for (int i = 0; i < labels.length; i++) labels[i] = choices.get(i).label;
        return labels;
    }

    private static int indexOf(int[] modes, int target) {
        for (int i = 0; i < modes.length; i++) if (modes[i] == target) return i;
        return -1;
    }

    void apply(Context context, int row, int currentMode) {
        if (row < 0 || row >= size() || currentMode != active
                || !Arrays.equals(order, BluetoothMouseSettings.order(context))
                || !Arrays.equals(hidden, BluetoothMouseSettings.hidden(context))) return;
        Choice choice = choices.get(row);
        switch (choice) {
            case EARLIER, LATER -> {
                int other = shown[indexOf(shown, mode) + (choice == Choice.EARLIER ? -1 : 1)];
                int[] reordered = order.clone();
                reordered[indexOf(order, mode)] = other;
                reordered[indexOf(order, other)] = mode;
                BluetoothMouseSettings.setOrder(context, reordered);
            }
            case SHOW -> BluetoothMouseSettings.setShown(context, mode, true);
            case HIDE, HIDE_ACTIVE -> BluetoothMouseSettings.setShown(context, mode, false);
            case SHOW_ALL -> BluetoothMouseSettings.showAll(context);
        }
    }
}
