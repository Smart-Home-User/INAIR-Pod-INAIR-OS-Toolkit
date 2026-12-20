package app.inairos.toolkit;

import java.util.Collection;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The latest result of each Automations action per app. The helper records what happened when a rule
 * ran (applied, already set, skipped and why, or not confirmed); Toolkit shows it under each action in the editor
 * and, when part of the latest run was skipped, on the app's card. Device history only: kept in memory, never
 * backed up.
 */
final class AutomationResults {
    /** RECENTER and FULLSCREEN are the "when it opens" actions. */
    static final int LAYOUT = 0, POSITION = 1, AI3D = 2, FAN = 3, GESTURE = 4, RECENTER = 5, FULLSCREEN = 6;
    /** A display trigger waited a while before it ran; reason = what held it longest, value = seconds. */
    static final int WAITED = 7;
    /** The run as a whole: stopped early (what started it ended, or it started again) or skipped (set to
     *  let the earlier run finish). */
    static final int RUN = 8, COMPANIONS = 9;
    /** "When the app closes": the apps and shortcuts that open after its last window closed. */
    static final int CLOSES = 10;
    /** Its other actions, in run order: close the companion apps, Go to desktop, Recenter view, Show, gesture
     *  mode, fan mode. */
    static final int CLOSE_COMPANIONS = 11, CLOSE_DESKTOP = 12, CLOSE_RECENTER = 13, CLOSE_SHOW = 14,
            CLOSE_GESTURE = 15, CLOSE_FAN = 16;
    /** "Send an IR button": when it opens (or a display automation's), and when it closes. */
    static final int IR = 17, CLOSE_IR = 18, ACTIONS = 19;

    /** One of "When the app closes"' actions. */
    static boolean closeAction(int action) {
        return action == CLOSES || action >= CLOSE_COMPANIONS && action <= CLOSE_FAN || action == CLOSE_IR;
    }
    /** Shorter waits aren't worth a Recent runs line. */
    static final long WAIT_MIN_MS = 5_000L;
    static final int APPLIED = 1, UNCHANGED = 2, SKIPPED = 3, FAILED = 4;
    /** What was left of a run didn't run. */
    static final int STOPPED = 5;
    static final int NONE = 0, NEEDS_MULTI = 1, NEEDS_SINGLE = 2, NEEDS_3D = 3, WINDOW_MODE = 4,
            UNSUPPORTED = 5, NOT_CONFIRMED = 6, NO_DISPLAY = 7, MODE_HIDDEN = 8, MANUAL = 9, CHOOSER = 10, APP_OPEN = 11,
            NOTHING_PLAYING = 12, NOT_READY = 13, NEEDS_FRONT = 14, OTHER_FULLSCREEN = 15, WINDOWS_CHANGED = 16,
            POPUP_BUSY = 17,  // POPUP_BUSY, another Toolkit popup had the centered slot
            WAIT_FOCUS = 18, WAIT_INPUT = 19, WAIT_CONTROLS = 20,  // What a waiting trigger waited for
            NO_FAN = 21,  // A display trigger's fan mode on a Pod without a fan
            // "If it starts again before it's done", and runs that stop when what started them ends.
            STILL_RUNNING = 22, STARTED_AGAIN = 23, UNPLUGGED = 24, SWITCHED_BACK = 25, WINDOW_CLOSED = 26,
            RULE_CHANGED = 27,
            GUIDE = 28,  // INAIR's XREAL One 3DoF guide (with its Done button) was open
            // Bottom center took the pin off another window; whether it was pinned again.
            REPINNED = 29, REPIN_UNKNOWN = 30, REPIN_FAILED = 31,
            WINDOW_CAPACITY = 32, CLOSE_SENT = 33, HOME_NATIVE = 34, EXTRA_APPS_2D = 35, APP_UNAVAILABLE = 36, SHORTCUT_UNAVAILABLE = 37, SHORTCUT_BACKGROUND = 38,
            OTHER_WINDOWS_CLOSED = 39, CLEANUP_STOPPED = 40, WIDGET_SETUP = 41,
            REOPENED = 42,  // A close action's wait ended early: the app opened again
            RECONNECTED = 43,  // Closing the glasses' apps stopped: the display came back
            IR_NOT_SENT = 44,  // The IR button wasn't sent: no blaster or hub ready, or the remote or button is gone
            IR_WRITTEN = 45,
            REASONS = 46;
    /** testAutomation answers. */
    static final int TEST_UNAVAILABLE = -1, TEST_NOT_OPEN = 0, TEST_RAN = 1, TEST_NOTHING = 2;
    /** Run now found only the other window mode's actions (they run in that mode; nothing ran). */
    static final int TEST_OTHER_MODE = 3;
    /** Set to let the earlier run finish, and it's still going (nothing ran). */
    static final int TEST_STILL_RUNNING = 4;

    /**
     * A Single-window action runs only in Single-window and a Multi-window one only in Multi-window; the
     * other mode's actions are left alone without a "skipped" line (it read like something went wrong).
     */
    static boolean otherWindowMode(int reason) {
        return reason == NEEDS_MULTI || reason == NEEDS_SINGLE || reason == WINDOW_MODE;
    }
    /** At most this many entries (app and action pairs) are kept or accepted. */
    static final int MAX = 4 * WindowPositionRules.MAX_RULES;
    /** Results this close to an app's newest one belong to the same run. */
    static final long RUN_WINDOW_MS = 15_000L;

    record Result(long time, int outcome, int reason, int value) {
        /** Skipped or not confirmed; a manual change taking priority is expected, not an issue. */
        /** Starting over is what the user chose, not an issue. */
        boolean issue() {
            return (outcome == SKIPPED || outcome == FAILED || outcome == STOPPED) && reason != MANUAL
                    && reason != STARTED_AGAIN;
        }
    }

    static boolean valid(String pkg, int action, Result result) {
        return Ai3dRules.packageName(pkg) && action >= 0 && action < ACTIONS && result != null
                && result.time() > 0 && result.outcome() >= APPLIED && result.outcome() <= STOPPED
                && result.reason() >= NONE && result.reason() < REASONS;
    }

    static String key(String pkg, int action) {
        return pkg + '\u001f' + action;
    }

    static String encode(String pkg, int action, Result result) {
        return pkg + '\u001f' + action + '\u001f' + result.time() + '\u001f' + result.outcome()
                + '\u001f' + result.reason() + '\u001f' + result.value();
    }

    /** Package to one result per action (null where none); damaged or duplicate entries keep the newest valid one. */
    static Map<String, Result[]> decode(Collection<?> encoded) {
        Map<String, Result[]> out = new HashMap<>();
        if (encoded == null || encoded.size() > MAX) return out;
        for (Object item : encoded) {
            if (!(item instanceof String entry)) continue;
            String[] part = entry.split("\u001f", -1);
            if (part.length != 6) continue;
            try {
                int action = Integer.parseInt(part[1]);
                Result result = new Result(Long.parseLong(part[2]), Integer.parseInt(part[3]),
                        Integer.parseInt(part[4]), Integer.parseInt(part[5]));
                if (!valid(part[0], action, result)) continue;
                Result[] actions = out.computeIfAbsent(part[0], key -> new Result[ACTIONS]);
                if (actions[action] == null || actions[action].time() < result.time()) actions[action] = result;
            } catch (NumberFormatException damaged) { /* skip it */ }
        }
        return out;
    }

    static String actionName(int action) {
        return switch (action) {
            case LAYOUT -> "Window layout";
            case POSITION -> "Window position";
            case AI3D -> "AI 3D";
            case FAN -> "Fan mode";
            case RECENTER -> "Recenter view";
            case FULLSCREEN -> "App fullscreen";
            case COMPANIONS -> "Companion apps";
            case CLOSES -> "When it closes";
            case CLOSE_COMPANIONS -> "When it closes: close companion apps";
            case CLOSE_DESKTOP -> "When it closes: " + ConnectAutomation.DESKTOP_LABEL.toLowerCase(Locale.ROOT);
            case CLOSE_RECENTER -> "When it closes: recenter view";
            case CLOSE_SHOW -> "When it closes: show";
            case CLOSE_GESTURE -> "When it closes: gesture mode";
            case CLOSE_FAN -> "When it closes: fan mode";
            case IR -> "Send an IR button";
            case CLOSE_IR -> "When it closes: send an IR button";
            case WAITED -> "Waited";
            case RUN -> "Run";
            default -> "Gesture mode";
        };
    }

    static String reason(int reason) {
        return switch (reason) {
            case NEEDS_MULTI -> "needs Multi-window";
            case NEEDS_SINGLE -> "needs Single-window";
            case NEEDS_3D -> "needs 3D display mode";
            case WINDOW_MODE -> "set for the other window mode";
            case UNSUPPORTED -> "this window doesn't support it";
            case NOT_CONFIRMED -> "INAIR didn't confirm the change";
            case NO_DISPLAY -> "needs an external display";
            case MODE_HIDDEN -> "that mode is hidden in Custom gestures";
            case MANUAL -> "you changed it yourself";
            case CHOOSER -> "INAIR's 2D/3D choice didn't finish in time";
            case SHORTCUT_UNAVAILABLE -> "the selected shortcut is unavailable";
            case SHORTCUT_BACKGROUND -> "open the shortcut’s app before running this automation";
            case APP_UNAVAILABLE -> "a selected app is unavailable";
            case EXTRA_APPS_2D -> "additional apps need 2D Multi-window";
            case HOME_NATIVE -> "INAIR Home uses Native Air Mouse";
            case OTHER_WINDOWS_CLOSED -> "selected window kept";
            case CLEANUP_STOPPED -> "remaining window stack could not be confirmed";
            case APP_OPEN -> "an app was already open";
            case WINDOW_CAPACITY -> "kept the current windows open";
            case CLOSE_SENT -> "a close was requested; the new window was not confirmed";
            case NOTHING_PLAYING -> "nothing was playing";
            case NOT_READY -> "INAIR Home or an app window wasn't ready in time";
            case NEEDS_FRONT -> "needs the app in front";
            case OTHER_FULLSCREEN -> "another window is fullscreen";
            case WIDGET_SETUP -> "you connected the display for Pod widget setup";
            case WINDOWS_CHANGED -> "you started using apps while it waited";
            case POPUP_BUSY -> "another Toolkit popup was open";
            case WAIT_FOCUS -> "INAIR or an app window didn't have focus";
            case WAIT_INPUT -> "a touch, button or popup was in use";
            case WAIT_CONTROLS -> "Window Controls was open";
            case NO_FAN -> "this Pod has no fan";
            case STILL_RUNNING -> "the earlier run was still going";
            case STARTED_AGAIN -> "it started again";
            case UNPLUGGED -> "the display was unplugged";
            case SWITCHED_BACK -> "3D display mode switched back";
            case WINDOW_CLOSED -> "the window closed first";
            case REOPENED -> "the app opened again";
            case RECONNECTED -> "the display came back";
            case IR_NOT_SENT -> "IR delivery unconfirmed";
            case IR_WRITTEN -> "response unknown";
            case RULE_CHANGED -> "you changed the automation";
            case GUIDE -> "INAIR's glasses guide stayed open";
            case REPINNED -> "pinned your other window again";
            case REPIN_UNKNOWN -> "couldn't tell which window lost its pin, so it stays unpinned";
            case REPIN_FAILED -> "couldn't pin your other window again";
            default -> "";
        };
    }

    /** What a trigger waited for, after "Waited 2 min ". */
    static String waitedFor(int reason) {
        return switch (reason) {
            case WAIT_FOCUS -> "for INAIR or an app window to have focus";
            case WAIT_INPUT -> "while a touch, button or popup was in use";
            case WAIT_CONTROLS -> "while Window Controls was open";
            case CHOOSER -> "for INAIR's 2D/3D choice";
            case GUIDE -> "for INAIR's glasses guide (Done)";
            default -> "";
        };
    }

    /** "45 s", "2 min 13 s", "1 h 5 min". */
    static String duration(int seconds) {
        int s = Math.max(0, seconds);
        if (s < 60) return s + " s";
        if (s < 3600) return s / 60 + " min" + (s % 60 == 0 ? "" : " " + s % 60 + " s");
        return s / 3600 + " h" + (s % 3600 / 60 == 0 ? "" : " " + s % 3600 / 60 + " min");
    }

    /** "Waited 2 min 13 s for INAIR or an app window to have focus · 5 min ago". */
    static String waitedLine(Result result, long now, Locale locale) {
        String why = waitedFor(result.reason());
        return "Waited " + duration(result.value()) + (why.isEmpty() ? "" : " " + why) + " · "
                + PerAppAutomationSettings.ago(result.time(), now, locale);
    }

    /** "Applied 5 min ago", "Already set 5 min ago", "Skipped 5 min ago: needs Multi-window". */
    static String line(Result result, long now, Locale locale) {
        String when = PerAppAutomationSettings.ago(result.time(), now, locale);
        String head = switch (result.outcome()) {
            case APPLIED -> result.reason() == IR_WRITTEN
                    ? "Sent to IR device " : "Applied ";
            case UNCHANGED -> "Already set ";
            case SKIPPED -> "Skipped ";
            case STOPPED -> "Stopped ";
            default -> "Didn't apply ";
        };
        String why = reason(result.reason());
        if (result.reason() == OTHER_WINDOWS_CLOSED || result.reason() == CLEANUP_STOPPED) {
            int n = result.value();
            why += " (" + n + (n == 1 ? " window closed)" : " windows closed)");
        }
        return head + when + (why.isEmpty() ? "" : ": " + why);
    }

    /**
     * The card's line when part of the app's latest run was skipped or not confirmed, naming the action
     * ("Skipped 2 min ago · AI 3D: needs 3D display mode"); null when the latest run had no issue.
     */
    static String cardIssue(Result[] results, long now, Locale locale) {
        if (results == null) return null;
        long newest = 0;
        for (Result result : results) if (result != null) newest = Math.max(newest, result.time());
        for (int action = 0; action < results.length; action++) {
            Result result = results[action];
            if (result == null || !result.issue() || newest - result.time() > RUN_WINDOW_MS) continue;
            String when = PerAppAutomationSettings.ago(result.time(), now, locale);
            String why = reason(result.reason());
            String head = result.outcome() == SKIPPED ? "Skipped " : result.outcome() == STOPPED ? "Stopped "
                    : "Didn't apply ";
            // A whole run's line names no action ("Stopped 2 min ago: the display was unplugged").
            if (action == RUN) return head + when + (why.isEmpty() ? "" : ": " + why);
            return head + when + " · " + actionName(action) + (why.isEmpty() ? "" : ": " + why);
        }
        return null;
    }

    private AutomationResults() {}
}
