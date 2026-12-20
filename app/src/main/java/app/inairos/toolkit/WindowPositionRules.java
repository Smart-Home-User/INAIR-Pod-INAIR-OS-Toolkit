package app.inairos.toolkit;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Per-app window position when a new app window opens in multi-window mode. Center sends INAIR's own centre (as a
 * dock-icon tap does; no pin): 971 (Nov 26 research): the window goes into the spot you're looking at (INAIR picks the
 * slot under your view) and the row turns so it sits in front of you; it is the middle only when you look at the
 * middle. INAIR leaves a pinned window pinned (954 log: it runs RefreshWindowToCenter for it), so the helper unpins it first when INAIR reports it pinned. Top center pins the window
 * (INAIR's Top button). Bottom center pins it, then unpins it: it drops into the middle of the bottom row and the group
 * is not recentered. User intent only; the helper applies it once.
 */
final class WindowPositionRules {
    static final int DEFAULT = -1, TOP_CENTER = 1, BOTTOM_CENTER = 2, CENTER = 3;
    // What each choice does, under it in the menu and, once picked, under the row.
    // Automations' full lines: the rule is set up ahead of time, so they name the app's window, not "this window".
    static final String HINT_CENTER = "Moves the app's window to the middle of the row and centers the view in front "
            + "of you. If it was pinned at the top, it gets unpinned first.";
    static final String HINT_TOP = "Pins the app's window at the top, centered above the other app windows. Look up "
            + "to see it, or drag down the mini bar under your app windows if your display doesn't support 3DoF.";
    static final String HINT_BOTTOM = "Moves the app's window to the middle of the bottom row, even if it was pinned "
            + "at the top. It doesn't recenter the view.";
    /** INAIR's whole-view recenter (Recenter view), next to these in Automations and the action list. */
    static final String HINT_RECENTER_VIEW = "Every window stays where it was. Only the view gets centered in front "
            + "of you.";
    // The same positions in the shared action list (buttons, touch zones, drawn gestures), as actions.
    static final String ACTION_CENTER = "Center window & recenter view";
    static final String ACTION_TOP = "Pin window at top center";
    static final String ACTION_BOTTOM = "Move window to bottom center";
    static final String ACTION_DETAIL_CENTER = "Moves the focused window to the middle of the row and centers the view "
            + "in front of you. If it was pinned at the top, it gets unpinned first.";
    static final String ACTION_DETAIL_TOP = "Pins the focused window at the top, centered above the other app "
            + "windows. Look up to see it, or drag down the mini bar under your app windows if your display doesn't "
            + "support 3DoF.";
    /** The amber line under Bottom center (menu and row): what the move does to a pinned window. */
    static final String WARNING_BOTTOM = "INAIR keeps one window pinned at a time, so Toolkit briefly pins the "
            + "app's window to move it. Another window that was pinned at the top gets pinned again.";
    static final String ACTION_DETAIL_BOTTOM = "Moves the focused window to the middle of the bottom row, even if it "
            + "was pinned at the top. It doesn't recenter the view."
            + ShortcutActionMenu.WARNING_LINE + "INAIR keeps one window pinned at a time, so Toolkit briefly pins the "
            + "focused window to move it. Another window that was pinned at the top gets pinned again.";
    /** Top center, Bottom center, then Center & recenter view, in every window position list. "&" for "and", shorter. */
    static final int[] ORDER = {TOP_CENTER, BOTTOM_CENTER, CENTER};

    // The window a short line names, for where the choice is made: the one in focus when a button, edge hold or drawing
    // runs, the one in that row of the App windows list, or the one that opens later (Window position page).
    static final String FOCUSED_WINDOW = "the focused window", THIS_WINDOW = "this window", APP_WINDOW = "the app's window";

    /**
     * One short line under each choice (the full descriptions are in Automations). It names the window, never "it".
     * No commas: the glasses popup's bitmap font draws them raised. {@code pinnedNow}: it is pinned at the top center now.
     */
    static String menuLine(String window, int rule, boolean pinnedNow) {
        return rule == TOP_CENTER ? "Pins " + window + " above the others"
                : rule == BOTTOM_CENTER ? "Moves " + window + " to the bottom row"
                : rule == CENTER ? (pinnedNow ? "Unpins then centers " : "Centers ") + window + " and the view" : null;
    }

    /** The amber line under Bottom center's short line (WARNING_BOTTOM in short). */
    static final String MENU_WARNING_BOTTOM = "Another pinned window stays at the top";

    /** The amber line under a choice in the menu (null: none). */
    static String warning(int rule) { return rule == BOTTOM_CENTER ? WARNING_BOTTOM : null; }
    static final int MAX_RULES = 512;
    // INAIR's own home, dock and launcher surfaces are not app windows to position.
    private static final Set<String> EXCLUDED = Set.of(
            "com.duoping.launcher", "com.android.inairlauncher3", "com.android.dplauncher3");

    static boolean excluded(String pkg) { return EXCLUDED.contains(pkg == null ? "" : pkg); }

    static boolean packageName(String pkg) { return Ai3dRules.packageName(pkg); }

    static boolean validRule(int rule) {
        return rule == TOP_CENTER || rule == BOTTOM_CENTER || rule == CENTER;
    }

    /** The names say what each does; "Leave unchanged" is Automations' do-nothing word. */
    static String label(int rule) {
        // "Top center" (its description says it pins the window).
        return rule == CENTER ? "Center & recenter view" : rule == TOP_CENTER ? "Top center"
                : rule == BOTTOM_CENTER ? "Bottom center" : "Leave unchanged";
    }

    /** The grey line under each choice in the menu; none for Leave unchanged (it explains itself). */
    static String hint(int rule) {
        return rule == CENTER ? HINT_CENTER : rule == TOP_CENTER ? HINT_TOP
                : rule == BOTTOM_CENTER ? HINT_BOTTOM : null;
    }

    /** The line under the row once a position is picked (the menu's line); null if none. */
    static String note(int rule) {
        return validRule(rule) ? hint(rule) : null;
    }

    /** The rule an action-list code runs (ShortcutAction 25-27), or DEFAULT if the code is not one. */
    static int ruleForAction(int code) {
        return code == AppPreferences.ShortcutAction.CENTER_WINDOW.code ? CENTER
                : code == AppPreferences.ShortcutAction.PIN_WINDOW_TOP.code ? TOP_CENTER
                : code == AppPreferences.ShortcutAction.WINDOW_BOTTOM_CENTER.code ? BOTTOM_CENTER : DEFAULT;
    }

    static boolean positionAction(int code) { return ruleForAction(code) != DEFAULT; }

    static Map<String,Integer> decode(Set<?> encoded) {
        if (encoded == null || encoded.size() > MAX_RULES) throw new IllegalArgumentException();
        Map<String,Integer> result = new LinkedHashMap<>();
        for (Object item : encoded) {
            if (!(item instanceof String value)) throw new IllegalArgumentException();
            String[] pair = value.split("\u001f", -1);
            if (pair.length != 2 || !packageName(pair[0]) || excluded(pair[0])
                    || result.containsKey(pair[0])
                    || !(pair[1].equals("1") || pair[1].equals("2") || pair[1].equals("3")))
                throw new IllegalArgumentException();
            result.put(pair[0], Integer.parseInt(pair[1]));
        }
        return Collections.unmodifiableMap(result);
    }

    static Set<String> encode(Map<String,Integer> rules) {
        Set<String> encoded = new LinkedHashSet<>();
        for (var rule : rules.entrySet()) encoded.add(rule.getKey() + "\u001f" + rule.getValue());
        decode(encoded);
        return encoded;
    }

    static boolean valid(Set<?> rules) {
        try { decode(rules); return true; } catch (RuntimeException invalid) { return false; }
    }

    private WindowPositionRules() {}
}
