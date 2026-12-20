package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.List;

/**
 * The one action list behind Button Remapping, edge holds and drawn gestures: which actions each trigger
 * offers per window mode, how they are grouped (ShortcutActionMenu sections) and their notes. Pure, unit tested.
 * Sources are ButtonRemappingActivity's SOURCE_* (0 Long Home .. 6 right edge hold) plus {@link #DRAW}.
 */
final class ShortcutActionChoices {
    static final int SOURCE_LONG_HOME = 0, SOURCE_CENTER_HOME = 1, SOURCE_CENTER_VOLUME = 2, SOURCE_BOTTOM_HOLD = 3;
    /** A drawn gesture (Draw mode). */
    static final int DRAW = 100;
    static final String CYCLE_LABEL = "Cycle gesture modes";

    private ShortcutActionChoices() { }

    /** The choices in menu order for a trigger, with an external display ({@code presenting}) in that window mode. */
    static List<AppPreferences.ShortcutAction> choices(boolean presenting, int mode, int source) {
        List<AppPreferences.ShortcutAction> actions = new ArrayList<>();
        boolean draw = source == DRAW;
        boolean edge = source >= SOURCE_BOTTOM_HOLD && !draw;
        if (draw) presenting = true; // Draw mode needs an external display
        if (!edge && !draw) actions.add(AppPreferences.ShortcutAction.NATIVE_DEFAULT);
        if (presenting) {
            actions.add(AppPreferences.ShortcutAction.LAUNCH_APP);
            actions.add(AppPreferences.ShortcutAction.APP_DRAWER);
            actions.add(AppPreferences.ShortcutAction.SYSTEM_ASSISTANT);
            actions.add(AppPreferences.ShortcutAction.VOICE_COMMANDS);
            actions.add(AppPreferences.ShortcutAction.RUN_AUTOMATION);
            actions.add(AppPreferences.ShortcutAction.SEND_IR);
            actions.add(AppPreferences.ShortcutAction.WINDOW_CONTROLS);
            actions.add(AppPreferences.ShortcutAction.TOGGLE_AI3D);
            actions.add(AppPreferences.ShortcutAction.GESTURE_CONTROLS);
            actions.add(AppPreferences.ShortcutAction.RECENTER_CURSOR);
            if (!draw) actions.add(AppPreferences.ShortcutAction.TOGGLE_GESTURES);
            actions.add(AppPreferences.ShortcutAction.NATIVE_AIR_MOUSE);
            if (mode == ExternalShortcutPolicy.MULTI) {
                actions.add(AppPreferences.ShortcutAction.TOGGLE_APP_FULLSCREEN);
                actions.add(AppPreferences.ShortcutAction.MAKE_APP_FULLSCREEN);
                actions.add(AppPreferences.ShortcutAction.GO_TO_DESKTOP);
                actions.add(AppPreferences.ShortcutAction.RECENTER_VIEW);
                // 955; Top center, Bottom center, then Center & recenter view, in every list.
                actions.add(AppPreferences.ShortcutAction.PIN_WINDOW_TOP);
                actions.add(AppPreferences.ShortcutAction.WINDOW_BOTTOM_CENTER);
                actions.add(AppPreferences.ShortcutAction.CENTER_WINDOW);
            }
        } else {
            actions.add(AppPreferences.ShortcutAction.PREFERRED_WIDGET);
            if (!edge) actions.add(AppPreferences.ShortcutAction.VOICE_COMMANDS);  // Edge holds need a display
        }
        if (source != SOURCE_CENTER_HOME && source != SOURCE_CENTER_VOLUME)
            actions.add(AppPreferences.ShortcutAction.NONE);
        return actions;
    }

    static List<AppPreferences.ShortcutAction> slotChoices(int slot, int source) {
        var actions = choices(true, ShortcutSlots.window(slot), source);
        int at = actions.indexOf(AppPreferences.ShortcutAction.TOGGLE_AI3D);
        if (slot < 2) actions.remove(at);
        actions.add(at, slot >= 2 ? AppPreferences.ShortcutAction.DISPLAY_2D
                : AppPreferences.ShortcutAction.DISPLAY_3D);
        actions.add(at + 1, AppPreferences.ShortcutAction.DISPLAY_TOGGLE);
        // Stable order within each group. Both pickers resolve assignments by action code.
        actions.sort(java.util.Comparator.comparingInt(action -> switch (slotSection(action, slot)) {
            case ShortcutActionMenu.SECTION_DEFAULT -> -2;
            case ShortcutActionMenu.SECTION_BLOCK -> source == SOURCE_LONG_HOME ? -1 : 3;
            case ShortcutActionMenu.SECTION_3D -> action == AppPreferences.ShortcutAction.TOGGLE_AI3D ? 0 : 1;
            case ShortcutActionMenu.SECTION_MULTI -> 2;
            default -> 3;
        }));
        return actions;
    }

    static int slotSection(AppPreferences.ShortcutAction action, int slot) {
        if (slot >= 2 && (action == AppPreferences.ShortcutAction.TOGGLE_AI3D
                || action == AppPreferences.ShortcutAction.DISPLAY_2D)) return ShortcutActionMenu.SECTION_3D;
        return section(action);
    }

    static boolean offered(boolean presenting, int mode, int source, int code) {
        for (AppPreferences.ShortcutAction action : choices(presenting, mode, source)) if (action.code == code) return true;
        return false;
    }

    /** ShortcutActionMenu section for the grouped menu. */
    static int section(AppPreferences.ShortcutAction action) {
        return switch (action) {
            case NATIVE_DEFAULT -> ShortcutActionMenu.SECTION_DEFAULT;
            case LAUNCH_APP, APP_DRAWER, SYSTEM_ASSISTANT, VOICE_COMMANDS, RUN_AUTOMATION, SEND_IR -> ShortcutActionMenu.SECTION_LAUNCH;
            case NONE -> ShortcutActionMenu.SECTION_BLOCK;
            case RECENTER_VIEW, TOGGLE_APP_FULLSCREEN, MAKE_APP_FULLSCREEN, GO_TO_DESKTOP,
                    CENTER_WINDOW, PIN_WINDOW_TOP, WINDOW_BOTTOM_CENTER -> ShortcutActionMenu.SECTION_MULTI;
            default -> ShortcutActionMenu.SECTION_CONTROLS;
        };
    }

    /** A short note under the row, or null. */
    static String detail(AppPreferences.ShortcutAction action, int source) {
        return switch (action) {
            case TOGGLE_AI3D -> Ai3dRules.DEPTH_SHORT + ShortcutActionMenu.WARNING_LINE + ShortcutActionMenu.REQUIRES + "3D display mode";
            case NATIVE_AIR_MOUSE -> "Leaves custom gestures";
            case GESTURE_CONTROLS -> source == SOURCE_CENTER_VOLUME
                    ? "Volume Up selects the previous mode. Volume Down selects the next mode."
                    : "Browse with Volume Up and Down, then tap center to select";
            case SYSTEM_ASSISTANT -> source == DRAW ? "Choose which assistant opens" : null;
            case RUN_AUTOMATION -> "Runs one of your saved automations";
            case SEND_IR -> "Choose a saved TV, streaming device or IR button";
            case VOICE_COMMANDS -> "Say a command, like \u201copen Settings\u201d or \u201cvolume 40\u201d";
            case MAKE_APP_FULLSCREEN -> "Only enters fullscreen, for the app in focus";
            case GO_TO_DESKTOP -> "Takes the fullscreen app back to the desktop, like INAIR's top bar";
            case RECENTER_VIEW -> WindowPositionRules.HINT_RECENTER_VIEW;
            case CENTER_WINDOW -> WindowPositionRules.ACTION_DETAIL_CENTER;
            case PIN_WINDOW_TOP -> WindowPositionRules.ACTION_DETAIL_TOP;
            case WINDOW_BOTTOM_CENTER -> WindowPositionRules.ACTION_DETAIL_BOTTOM;
            case NONE -> source == DRAW ? "This gesture does nothing in this combination" : null;
            default -> null;
        };
    }

    /** The row label. */
    static String label(AppPreferences.ShortcutAction action, int source) {
        if (action == AppPreferences.ShortcutAction.GESTURE_CONTROLS && source == SOURCE_CENTER_VOLUME)
            return CYCLE_LABEL;
        if (action == AppPreferences.ShortcutAction.TOGGLE_AI3D) return "Toggle AI 3D";
        if (action == AppPreferences.ShortcutAction.NONE)
            return source == DRAW ? "Nothing" : source >= SOURCE_BOTTOM_HOLD ? action.edgeHoldLabel() : action.label;
        if (source == SOURCE_LONG_HOME) return AppPreferences.HomeAction.fromCode(action.code).label;
        return action.label;
    }
}
