package app.inairos.toolkit;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/**
 * Which Button & touch remapping shortcuts switch gesture modes in one window mode, in words for the
 * automation editors ("Center touch + Volume cycles modes · Long Home opens the mode list"). Read-only: the mappings
 * apply to every app, so they are changed on that page, never from an automation.
 */
final class SwitchShortcuts {
    static final String NONE_PREFIX = "No shortcut switches modes in ";

    /** The external shortcut sources, their phrase, and the remapping row that sets them (for the link's outline). */
    private static final int[] SOURCES = {ExternalShortcutPolicy.CENTER_VOLUME, ExternalShortcutPolicy.LONG_HOME,
            ExternalShortcutPolicy.CENTER_HOME, ExternalShortcutPolicy.BOTTOM_HOLD, ExternalShortcutPolicy.TOP_HOLD,
            ExternalShortcutPolicy.LEFT_HOLD, ExternalShortcutPolicy.RIGHT_HOLD};
    private static final String[] PHRASES = {"Center touch + Volume cycles modes", "Long Home opens the mode list",
            "Center touch + Home opens the mode list", "Hold the bottom edge for the mode list",
            "Hold the top edge for the mode list", "Hold the left edge for the mode list",
            "Hold the right edge for the mode list"};
    private static final String[] ROWS = {"Center touch + Volume press", "Long-press Home", "Center touch + Home tap",
            "Bottom-center edge hold", "Top-center edge hold", "Left-center edge hold", "Right-center edge hold"};

    private SwitchShortcuts() {}

    /** An automation's window mode (PerAppAutomationSettings) as Button & touch remapping's (ExternalShortcutPolicy). */
    static int policyMode(int automationMode) {
        return automationMode == PerAppAutomationSettings.MULTI ? ExternalShortcutPolicy.MULTI : ExternalShortcutPolicy.SINGLE;
    }

    /** The sources (indexes into the tables) that switch modes; {@code codes[source]} is each source's action code. */
    static List<Integer> switching(int[] codes) {
        List<Integer> found = new ArrayList<>();
        int controls = AppPreferences.ShortcutAction.GESTURE_CONTROLS.code;
        for (int i = 0; i < SOURCES.length; i++) if (codes[SOURCES[i]] == controls) found.add(i);
        return found;
    }

    /** "To switch modes: …", or the amber "No shortcut switches modes in Multi-window." line. */
    static String line(int[] codes, String modeName) {
        List<Integer> found = switching(codes);
        if (found.isEmpty()) return NONE_PREFIX + modeName + ".";
        List<String> words = new ArrayList<>();
        for (int index : found) words.add(PHRASES[index]);
        return "To switch modes: " + String.join(" · ", words);
    }

    static String summary(int[] flat, int[] stereo, String modeName) {
        String a = line(flat, modeName), b = line(stereo, modeName);
        if (a.equals(b)) return a;
        return "2D · " + a + "\n3D · " + b;
    }

    /** The remapping row to outline: the first shortcut that switches modes, else the cycle row. */
    static String row(int[] codes) {
        List<Integer> found = switching(codes);
        return ROWS[found.isEmpty() ? 0 : found.get(0)];
    }

    /** Each external source's saved action code in {@code policyMode}, indexed by source. */
    static int[] codes(Context context, int policyMode) {
        int[] codes = new int[ExternalShortcutPolicy.RIGHT_HOLD + 1];
        for (int source = 0; source < codes.length; source++)
            codes[source] = AppPreferences.getExternalActionCode(context, policyMode, source);
        return codes;
    }
}
