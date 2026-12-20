package app.inairos.toolkit;

import java.util.List;
import java.util.ArrayList;

/** Staged destinations live only for this dialog. Cancel drops the entire draft. */
final class ShortcutDraft {
    final ShortcutActionMenu.ModeList[] rows = new ShortcutActionMenu.ModeList[4];
    final List<List<AppPreferences.ShortcutAction>> choices = new ArrayList<>();
    final int[] indices = {-1,-1,-1,-1};
    final boolean[] touched = new boolean[4], linked = new boolean[4];
    final String[] targets = {"","","",""}, assistants = {"","","",""};
    final boolean draw;
    final java.util.function.IntConsumer commit;
    int current;

    ShortcutDraft(int source, int initial, java.util.function.Consumer<ShortcutDraft> done) {
        draw = source == ShortcutActionChoices.DRAW;
        for (int slot : ShortcutSlots.ALL) choices.add(ShortcutActionChoices.slotChoices(slot,source));
        current = ShortcutSlots.valid(initial) ? initial : 1;
        commit = slot -> { current = slot; done.accept(this); };
    }

    int code(int slot) {
        int index = indices[slot];
        return index < 0 ? DrawActions.NOTHING : choices.get(slot).get(index).code;
    }

    boolean copyable(int slot, int other) {
        return indices[slot] >= 0 && choices.get(other).contains(choices.get(slot).get(indices[slot]));
    }

    void copy(int slot, int other) {
        int to = choices.get(other).indexOf(choices.get(slot).get(indices[slot]));
        if (to < 0) return;
        indices[other] = to;
        targets[other] = targets[slot];
        assistants[other] = assistants[slot];
        rows[other].labels[to] = rows[slot].labels[indices[slot]];
    }

    void sync() {
        for (int slot = 2; slot < 4; slot++) if (linked[slot]) {
            if (copyable(slot-2, slot)) copy(slot-2, slot);
            else {
                // Empty or 2D-only choices cannot supply a linked 3D action.
                indices[slot] = -1;
                targets[slot] = assistants[slot] = "";
            }
        }
        clearOtherNames();
    }

    /** One saved target per combination: the actions not chosen there go back to their own names. */
    private void clearOtherNames() {
        for (int slot : ShortcutSlots.ALL) {
            if (rows[slot] == null) continue;
            for (int i = 0; i < rows[slot].labels.length; i++) {
                AppPreferences.ShortcutAction action = choices.get(slot).get(i);
                if (i != indices[slot] && namesTarget(action)) rows[slot].labels[i] = action.label;
            }
        }
    }

    private boolean namesTarget(AppPreferences.ShortcutAction action) {
        return switch (action) {
            case LAUNCH_APP, RUN_AUTOMATION, SEND_IR -> true;
            case SYSTEM_ASSISTANT -> draw;  // Buttons keep their assistant apart from the target
            default -> false;
        };
    }

    // Compare the assignment, not its visible caption. Two different apps may share a label.
    private record Assignment(int code, String target) {}
    private final Assignment[] initial = new Assignment[4];

    private Assignment assignment(int slot) {
        if (linked[slot]) return new Assignment(ShortcutSlots.INHERIT, "");
        if (indices[slot] < 0) return new Assignment(-1, "");
        var action = choices.get(slot).get(indices[slot]);
        String target = switch (action) {
            case LAUNCH_APP, SEND_IR, RUN_AUTOMATION -> targets[slot];
            case SYSTEM_ASSISTANT -> draw ? targets[slot] : assistants[slot];
            default -> "";
        };
        return new Assignment(action.code, target);
    }

    void rememberAssignments() {
        for (int slot : ShortcutSlots.ALL) initial[slot] = assignment(slot);
    }

    void updateChanges() {
        for (int slot : ShortcutSlots.ALL) touched[slot] = !initial[slot].equals(assignment(slot));
    }

    String status(int slot) {
        if (touched[slot] || (linked[slot] && indices[slot] >= 0 && touched[slot - 2]))
            return "Not saved";
        return indices[slot] < 0 || code(slot) == DrawActions.NOTHING ? "Not set" : "Saved";
    }

    String pending() {
        int count = 0;
        for (boolean changed : touched) if (changed) count++;
        if (count == 0) return "";
        return count == 1 ? "1 combination changed" : count + " combinations changed";
    }
}
