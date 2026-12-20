package app.inairos.toolkit;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;

/**
 * Per-app editor adapter for the existing Toolkit policies.
 * Single-window and Multi-window each have their own window layout, AI 3D, gesture mode and gesture
 * wait. The keys Toolkit used before hold the Single-window values; the "_multi" keys hold the Multi-window ones.
 * Window position and the "when it opens" actions are Multi-window only; fan mode is the same in both modes.
 */
final class PerAppAutomationSettings {
    static final String STORE = "toolkit_per_app_automation";
    /** Before 945: the window modes an app's layout applied in (BOTH when absent). {@link #migrateWindowModes}. */
    static final String LAYOUT_SCOPE = "layout_scope";
    /** Each app's Multi-window layout (package, unit separator, WindowLayout ordinal: 1 INAIR default to 4). */
    static final String LAYOUT_MULTI = "layout_multi";
    /** Each app's Multi-window AI 3D rule (Ai3dRules.DISABLE or ENABLE); the Single-window one is Ai3dSettings'. */
    static final String AI3D_MULTI = "ai3d_multi";
    static final String FAN = "fan";
    static final String FAN_IDLE = "fan_idle_mode";
    /** Per-app gesture mode while the app is focused: 0 Native Air Mouse, else the mode's ordinal + 1. */
    static final String GESTURE = "gesture";
    /** The Multi-window gesture mode, which applies while the app is INAIR's fullscreen app. */
    static final String GESTURE_MULTI = "gesture_multi";
    /** Set once the saved rules use the per-mode keys (migrateWindowModes). Not backed up. */
    static final String MODES_MIGRATED = "window_modes_945";
    /** The run-order and "Fullscreen and recenter" conversion ran (SettingsBackup resets it after a restore). */
    static final String ORDER_MIGRATED = "run_order_947";
    /** Apps whose saved rules are switched off in the list. Portable (backed up). */
    static final String TURNED_OFF = "turned_off";
    /** When the helper last applied each app's rule (package, unit separator, millis). Device history, never backed up. */
    static final String LAST_TRIGGERED = "last_triggered";
    /** Actions when the app opens in Multi-window: OPEN_RECENTER and/or OPEN_FULLSCREEN (bits). */
    static final String OPEN_ACTIONS = "open_actions";
    static final int OPEN_RECENTER = 1, OPEN_FULLSCREEN = 2;
    /** Show a popup on the glasses when an automation runs (default off). Portable. */
    static final String RAN_POPUP = "ran_popup";
    static final int BOTH = 0, SINGLE = 1, MULTI = 2, UNCHANGED = -1;

    /**
     * Per-app waits, each delaying one action (layout, position, AI 3D and fan mode apply as INAIR places
     * the window, so they can't wait): gesture mode after the app gets focus, the "when it opens" actions after a new
     * window opens, and recenter after fullscreen when both are chosen. Seconds ("package, unit separator, 1 to 600";
     * no entry = Default, today's timing). Portable. WAIT_GESTURE is Single-window's, WAIT_GESTURE_MULTI
     * Multi-window's (from when the app went fullscreen).
     */
    static final String WAIT_GESTURE = "wait_gesture", WAIT_OPEN = "wait_open", WAIT_BETWEEN = "wait_open_gap",
            WAIT_GESTURE_MULTI = "wait_gesture_multi";
    /** The window position's wait (Multi-window) and AI 3D's in each window mode. Portable. */
    static final String WAIT_POSITION = "wait_position", WAIT_AI3D = "wait_ai3d", WAIT_AI3D_MULTI = "wait_ai3d_multi";
    static final String[] WAIT_KEYS = {WAIT_GESTURE, WAIT_OPEN, WAIT_BETWEEN, WAIT_GESTURE_MULTI, WAIT_POSITION,
            WAIT_AI3D, WAIT_AI3D_MULTI, AppCloseAutomations.WAIT, AppCloseAutomations.WAIT_MULTI};
    /** 936's one per-app wait (an AutomationWait.LEGACY_SECONDS index digit) for both gesture mode and the "when it
     *  opens" actions; AutomationWait.migrate copies it to WAIT_GESTURE and WAIT_OPEN. */
    static final String LEGACY_WAIT = "wait";

    /**
     * One app's rules in both window modes. {@code layout}, {@code ai3d}, {@code gesture} and
     * {@code waitGesture} are Single-window's; the {@code ...Multi} values Multi-window's. {@code position},
     * {@code open} (932's OPEN_RECENTER / OPEN_FULLSCREEN bits) and its waits are Multi-window only; {@code fan} is
     * the same in both. Waits are in seconds.
     */
    record Rule(AppPreferences.WindowLayout layout, AppPreferences.WindowLayout layoutMulti, int position, int ai3d,
                int ai3dMulti, int fan, int gesture, int gestureMulti, int open, int waitGesture, int waitGestureMulti,
                int waitOpen, int waitBetween, int waitPosition, int waitAi3d, int waitAi3dMulti, List<String> companions,
                AppCloseAutomations.Closes closes) {
        Rule {
            companions = List.copyOf(companions);
            if (closes == null) closes = AppCloseAutomations.Closes.NONE;
        }

        Rule(AppPreferences.WindowLayout layout, AppPreferences.WindowLayout layoutMulti, int position, int ai3d,
                int ai3dMulti, int fan, int gesture, int gestureMulti, int open, int waitGesture, int waitGestureMulti,
                int waitOpen, int waitBetween, int waitPosition, int waitAi3d, int waitAi3dMulti) {
            this(layout, layoutMulti, position, ai3d, ai3dMulti, fan, gesture, gestureMulti, open, waitGesture,
                    waitGestureMulti, waitOpen, waitBetween, waitPosition, waitAi3d, waitAi3dMulti, List.of());
        }

        /** Before the close actions. */
        Rule(AppPreferences.WindowLayout layout, AppPreferences.WindowLayout layoutMulti, int position, int ai3d,
                int ai3dMulti, int fan, int gesture, int gestureMulti, int open, int waitGesture, int waitGestureMulti,
                int waitOpen, int waitBetween, int waitPosition, int waitAi3d, int waitAi3dMulti, List<String> companions) {
            this(layout, layoutMulti, position, ai3d, ai3dMulti, fan, gesture, gestureMulti, open, waitGesture,
                    waitGestureMulti, waitOpen, waitBetween, waitPosition, waitAi3d, waitAi3dMulti, companions,
                    AppCloseAutomations.Closes.NONE);
        }

        Rule withCompanions(List<String> apps) {
            return new Rule(layout, layoutMulti, position, ai3d, ai3dMulti, fan, gesture, gestureMulti, open,
                    waitGesture, waitGestureMulti, waitOpen, waitBetween, waitPosition, waitAi3d, waitAi3dMulti, apps,
                    closes);
        }

        /** The close actions (both window modes). */
        Rule withCloses(AppCloseAutomations.Closes value) {
            return new Rule(layout, layoutMulti, position, ai3d, ai3dMulti, fan, gesture, gestureMulti, open,
                    waitGesture, waitGestureMulti, waitOpen, waitBetween, waitPosition, waitAi3d, waitAi3dMulti,
                    companions, value);
        }

        /** The form before the window position and AI 3D waits (both Default). */
        Rule(AppPreferences.WindowLayout layout, AppPreferences.WindowLayout layoutMulti, int position, int ai3d,
                int ai3dMulti, int fan, int gesture, int gestureMulti, int open, int waitGesture, int waitGestureMulti,
                int waitOpen, int waitBetween) {
            this(layout, layoutMulti, position, ai3d, ai3dMulti, fan, gesture, gestureMulti, open, waitGesture,
                    waitGestureMulti, waitOpen, waitBetween, AutomationWait.NONE, AutomationWait.NONE, AutomationWait.NONE);
        }
        /**
         * An older Toolkit's form: a layout and AI 3D rule with the window modes they applied in (BOTH, SINGLE or
         * MULTI; AI 3D's 0 "Use default" counts as both), and one gesture rule and wait for both modes.
         */
        Rule(AppPreferences.WindowLayout layout, int layoutScope, int position, int ai3d,
                int fan, int ai3dScope, int gesture, int open, int waitGesture, int waitOpen, int waitBetween) {
            this(layoutScope == MULTI ? AppPreferences.WindowLayout.DEFAULT : layout,
                    layoutScope == SINGLE ? AppPreferences.WindowLayout.DEFAULT : layout, position,
                    ai3dScope == Ai3dWindowScope.MULTI ? Ai3dRules.UNCHANGED : ai3d,
                    ai3dScope == Ai3dWindowScope.SINGLE ? Ai3dRules.UNCHANGED : ai3d, fan, gesture, gesture, open,
                    waitGesture, waitGesture, waitOpen, waitBetween);
        }
        Rule(AppPreferences.WindowLayout layout, int layoutScope, int position, int ai3d,
                int fan, int ai3dScope, int gesture, int open) {
            this(layout, layoutScope, position, ai3d, fan, ai3dScope, gesture, open, AutomationWait.NONE,
                    AutomationWait.NONE, AutomationWait.NONE);
        }
        Rule(AppPreferences.WindowLayout layout, int layoutScope, int position, int ai3d, int fan) {
            this(layout, layoutScope, position, ai3d, fan, 0);
        }
        Rule(AppPreferences.WindowLayout layout, int layoutScope, int position, int ai3d, int fan, int ai3dScope) {
            this(layout, layoutScope, position, ai3d, fan, ai3dScope, UNCHANGED);
        }
        Rule(AppPreferences.WindowLayout layout, int layoutScope, int position, int ai3d, int fan, int ai3dScope,
                int gesture) {
            this(layout, layoutScope, position, ai3d, fan, ai3dScope, gesture, 0);
        }

        // ---- One window mode (SINGLE or MULTI) ----
        AppPreferences.WindowLayout layout(int mode) { return mode == MULTI ? layoutMulti : layout; }
        int ai3d(int mode) { return mode == MULTI ? ai3dMulti : ai3d; }
        int gesture(int mode) { return mode == MULTI ? gestureMulti : gesture; }
        int waitGesture(int mode) { return mode == MULTI ? waitGestureMulti : waitGesture; }
        /** AI 3D's wait in this window mode. */
        int waitAi3d(int mode) { return mode == MULTI ? waitAi3dMulti : waitAi3d; }

        Rule withLayout(int mode, AppPreferences.WindowLayout value) {
            return new Rule(mode == MULTI ? layout : value, mode == MULTI ? value : layoutMulti, position, ai3d,
                    ai3dMulti, fan, gesture, gestureMulti, open, waitGesture, waitGestureMulti, waitOpen, waitBetween,
                    waitPosition, waitAi3d, waitAi3dMulti, companions, closes);
        }
        Rule withAi3d(int mode, int value) {
            return new Rule(layout, layoutMulti, position, mode == MULTI ? ai3d : value, mode == MULTI ? value : ai3dMulti,
                    fan, gesture, gestureMulti, open, waitGesture, waitGestureMulti, waitOpen, waitBetween,
                    waitPosition, waitAi3d, waitAi3dMulti, companions, closes);
        }
        Rule withGesture(int mode, int value) {
            return new Rule(layout, layoutMulti, position, ai3d, ai3dMulti, fan, mode == MULTI ? gesture : value,
                    mode == MULTI ? value : gestureMulti, open, waitGesture, waitGestureMulti, waitOpen, waitBetween,
                    waitPosition, waitAi3d, waitAi3dMulti, companions, closes);
        }
        Rule withWaitGesture(int mode, int value) {
            return new Rule(layout, layoutMulti, position, ai3d, ai3dMulti, fan, gesture, gestureMulti, open,
                    mode == MULTI ? waitGesture : value, mode == MULTI ? value : waitGestureMulti, waitOpen, waitBetween,
                    waitPosition, waitAi3d, waitAi3dMulti, companions, closes);
        }
        Rule withPosition(int value) {
            return new Rule(layout, layoutMulti, value, ai3d, ai3dMulti, fan, gesture, gestureMulti, open, waitGesture,
                    waitGestureMulti, waitOpen, waitBetween, waitPosition, waitAi3d, waitAi3dMulti, companions, closes);
        }
        Rule withFan(int value) {
            return new Rule(layout, layoutMulti, position, ai3d, ai3dMulti, value, gesture, gestureMulti, open,
                    waitGesture, waitGestureMulti, waitOpen, waitBetween, waitPosition, waitAi3d, waitAi3dMulti, companions, closes);
        }
        /** Both window modes: an older Toolkit's single gesture rule. */
        Rule withGesture(int value) { return withGesture(SINGLE, value).withGesture(MULTI, value); }
        Rule withOpen(int value) {
            return new Rule(layout, layoutMulti, position, ai3d, ai3dMulti, fan, gesture, gestureMulti, value,
                    waitGesture, waitGestureMulti, waitOpen, waitBetween, waitPosition, waitAi3d, waitAi3dMulti, companions, closes);
        }
        /** Both window modes (937's one gesture wait). */
        Rule withWaitGesture(int value) { return withWaitGesture(SINGLE, value).withWaitGesture(MULTI, value); }
        Rule withWaitOpen(int value) {
            return new Rule(layout, layoutMulti, position, ai3d, ai3dMulti, fan, gesture, gestureMulti, open,
                    waitGesture, waitGestureMulti, value, waitBetween, waitPosition, waitAi3d, waitAi3dMulti, companions, closes);
        }
        Rule withWaitBetween(int value) {
            return new Rule(layout, layoutMulti, position, ai3d, ai3dMulti, fan, gesture, gestureMulti, open,
                    waitGesture, waitGestureMulti, waitOpen, value, waitPosition, waitAi3d, waitAi3dMulti, companions, closes);
        }
        /** The window position's wait (Multi-window). */
        Rule withWaitPosition(int value) {
            return new Rule(layout, layoutMulti, position, ai3d, ai3dMulti, fan, gesture, gestureMulti, open,
                    waitGesture, waitGestureMulti, waitOpen, waitBetween, value, waitAi3d, waitAi3dMulti, companions, closes);
        }
        /** AI 3D's wait in one window mode. */
        Rule withWaitAi3d(int mode, int value) {
            return new Rule(layout, layoutMulti, position, ai3d, ai3dMulti, fan, gesture, gestureMulti, open,
                    waitGesture, waitGestureMulti, waitOpen, waitBetween, waitPosition,
                    mode == MULTI ? waitAi3d : value, mode == MULTI ? value : waitAi3dMulti, companions, closes);
        }

        /** The layout's window modes as an older Toolkit stored them (BOTH also when the two differ). */
        int layoutScope() {
            boolean single = layout != AppPreferences.WindowLayout.DEFAULT;
            boolean multi = layoutMulti != AppPreferences.WindowLayout.DEFAULT;
            return single && !multi ? SINGLE : multi && !single ? MULTI : BOTH;
        }
        /** AI 3D's window modes as Ai3dWindowScope (0 when not set). */
        int ai3dScope() {
            boolean single = ai3d != Ai3dRules.UNCHANGED, multi = ai3dMulti != Ai3dRules.UNCHANGED;
            return single && multi ? Ai3dWindowScope.BOTH : single ? Ai3dWindowScope.SINGLE
                    : multi ? Ai3dWindowScope.MULTI : 0;
        }

        /** Copy from the other mode: its layout, AI 3D and gesture mode (with its wait). */
        Rule copyMode(int from, int to) {
            return withLayout(to, layout(from)).withAi3d(to, ai3d(from)).withGesture(to, gesture(from))
                    .withWaitGesture(to, waitGesture(from)).withWaitAi3d(to, waitAi3d(from));  // AI 3D's wait too
        }

        /** The waits that count (each only with its action; the one between fullscreen and recenter with both). */
        int effectiveWaitGesture(int mode) { return gesture(mode) != UNCHANGED ? waitGesture(mode) : AutomationWait.NONE; }
        int effectiveWaitGesture() { return effectiveWaitGesture(SINGLE); }
        int effectiveWaitOpen() { return open != 0 ? waitOpen : AutomationWait.NONE; }
        /** "Fullscreen and recenter" is gone, and with it the wait between the two. */
        int effectiveWaitBetween() { return AutomationWait.NONE; }
        /** The window position's wait counts only with a position; AI 3D's only with AI 3D in that mode. */
        int effectiveWaitPosition() { return position != WindowPositionRules.DEFAULT ? waitPosition : AutomationWait.NONE; }
        int effectiveWaitAi3d(int mode) { return ai3d(mode) != Ai3dRules.UNCHANGED ? waitAi3d(mode) : AutomationWait.NONE; }
        boolean hasWaits() {
            return effectiveWaitGesture(SINGLE) > 0 || effectiveWaitGesture(MULTI) > 0 || effectiveWaitOpen() > 0
                    || effectiveWaitBetween() > 0 || effectiveWaitPosition() > 0 || effectiveWaitAi3d(SINGLE) > 0
                    || effectiveWaitAi3d(MULTI) > 0 || closes.effectiveWait(SINGLE) > 0 || closes.effectiveWait(MULTI) > 0;
        }
        /** The rule as it is saved: waits for actions that aren't set are dropped. */
        Rule withoutUnusedWaits() {
            return new Rule(layout, layoutMulti, position, ai3d, ai3dMulti, fan, gesture, gestureMulti, open,
                    effectiveWaitGesture(SINGLE), effectiveWaitGesture(MULTI), effectiveWaitOpen(),
                    effectiveWaitBetween(), effectiveWaitPosition(), effectiveWaitAi3d(SINGLE), effectiveWaitAi3d(MULTI), companions,
                    closes.withoutUnusedWaits());
        }
        boolean configured() {
            return configuredIn(SINGLE) || configuredIn(MULTI);
        }
        /** Something is set for this window mode (fan mode counts in both). */
        boolean configuredIn(int mode) {
            return layout(mode) != AppPreferences.WindowLayout.DEFAULT || ai3d(mode) != Ai3dRules.UNCHANGED
                    || gesture(mode) != UNCHANGED || fan != UNCHANGED
                    || mode == MULTI && (position != WindowPositionRules.DEFAULT || open != 0 || !companions.isEmpty())
                    || closes.set(mode);
        }
        /** The two window modes' layout, AI 3D and gesture mode differ (for the list's All tab). */
        boolean modesDiffer() {
            return layout != layoutMulti || ai3d != ai3dMulti || gesture != gestureMulti
                    || effectiveWaitGesture(SINGLE) != effectiveWaitGesture(MULTI)
                    || effectiveWaitAi3d(SINGLE) != effectiveWaitAi3d(MULTI);
        }
    }

    static boolean validOpen(int value) { return value >= 0 && value <= (OPEN_RECENTER | OPEN_FULLSCREEN); }

    /**
     * Every action written out under each card's name. Off (the default): a cyan count per tab, which opens the
     * card's actions when pointed at or tapped.
     */
    static final String CARD_DETAILS = "card_details";

    static boolean cardDetails(Context context) {
        try {
            return preferences(context).getBoolean(CARD_DETAILS, false);
        } catch (RuntimeException damaged) {
            return false;
        }
    }

    static boolean setCardDetails(Context context, boolean on) {
        return preferences(context).edit().putBoolean(CARD_DETAILS, on).commit();
    }

    static boolean ranPopup(Context context) {
        try {
            return preferences(context).getBoolean(RAN_POPUP, false);
        } catch (RuntimeException damaged) {
            return false;
        }
    }

    static boolean setRanPopup(Context context, boolean on) {
        return preferences(context).edit().putBoolean(RAN_POPUP, on).commit();
    }

    /** A gesture rule's mode as the helper takes it (GestureModeOrder index; NATIVE for Native Air Mouse). */
    static boolean validGestureIndex(int index) {
        return index == GestureModeOrder.NATIVE
                || index >= 0 && index < CircularGestureView.Mode.WINDOW_DISTANCE.ordinal();
    }

    /** The stored gesture value (0 Native, ordinal + 1) as a GestureModeOrder index. */
    static int gestureIndex(int stored) {
        return stored - 1;
    }

    static final Rule DEFAULT = new Rule(AppPreferences.WindowLayout.DEFAULT, AppPreferences.WindowLayout.DEFAULT,
            WindowPositionRules.DEFAULT, Ai3dRules.UNCHANGED, Ai3dRules.UNCHANGED, UNCHANGED, UNCHANGED, UNCHANGED, 0,
            AutomationWait.NONE, AutomationWait.NONE, AutomationWait.NONE, AutomationWait.NONE);

    static int fanIdleMode(Context context) {
        int value = preferences(context).getInt(FAN_IDLE, UNCHANGED);
        return InairSettings.valid(InairSettings.FAN_MODE, value) ? value : UNCHANGED;
    }

    static boolean saveFanIdleMode(Context context, int mode) {
        if (mode != UNCHANGED && !InairSettings.valid(InairSettings.FAN_MODE, mode)) return false;
        return preferences(context).edit().putInt(FAN_IDLE, mode).commit();
    }

    /** Toolkit's own window and INAIR Space's PC stream have one layout for both window modes (shared). */
    static boolean supportsLayoutScope(String pkg, String toolkitPackage) {
        return !pkg.equals(toolkitPackage) && !InairSpaceLayout.isSpace(pkg);
    }

    /**
     * A rule copied to another app keeps only what that app's editor offers.
     * Ultrawide stays with INAIR Space, Space never takes Portrait/Landscape, AI 3D, fan and
     * window position skip the apps they exclude, Toolkit itself takes no gesture mode. An app with one layout
     * for both modes (Toolkit, INAIR Space) takes the Multi-window layout, else the Single-window one.
     */
    static Rule adaptForApp(Rule rule, String target, String toolkitPackage) {
        AppPreferences.WindowLayout single = rule.layout(), multi = rule.layoutMulti();
        boolean space = InairSpaceLayout.isSpace(target);
        if (!supportsLayoutScope(target, toolkitPackage)) {
            single = multi = multi != AppPreferences.WindowLayout.DEFAULT ? multi : single;
        }
        single = adaptLayout(single, space);
        multi = adaptLayout(multi, space);
        int ai3d = rule.ai3d(), ai3dMulti = rule.ai3dMulti();
        if (Ai3dRules.excluded(target)) ai3d = ai3dMulti = Ai3dRules.UNCHANGED;
        int position = rule.position(), fan = rule.fan();
        if (WindowPositionRules.excluded(target)) {
            position = WindowPositionRules.DEFAULT;
            fan = UNCHANGED;
        }
        boolean own = target.equals(toolkitPackage);
        int open = WindowPositionRules.excluded(target) ? 0 : rule.open();
        return new Rule(single, multi, position, ai3d, ai3dMulti, fan, own ? UNCHANGED : rule.gesture(),
                own ? UNCHANGED : rule.gestureMulti(), open, rule.waitGesture(), rule.waitGestureMulti(),
                rule.waitOpen(), rule.waitBetween(), rule.waitPosition(), rule.waitAi3d(), rule.waitAi3dMulti(),
                CompanionApps.subject(target) ? rule.companions().stream().filter(pkg -> !target.equals(pkg)).collect(java.util.stream.Collectors.toList()) : List.of(),
                AppCloseAutomations.adapt(rule.closes(), target))
                .withoutUnusedWaits();
    }

    private static AppPreferences.WindowLayout adaptLayout(AppPreferences.WindowLayout layout, boolean space) {
        return layout == AppPreferences.WindowLayout.ULTRAWIDE && !space
                || space && (layout == AppPreferences.WindowLayout.PORTRAIT
                        || layout == AppPreferences.WindowLayout.LANDSCAPE)
                ? AppPreferences.WindowLayout.DEFAULT : layout;
    }

    static Map<String, Rule> load(Context context) {
        migrateWindowModes(context);
        String own = context.getPackageName();
        Map<String, AppPreferences.WindowLayout> layouts = AppPreferences.getAppWindowLayouts(context);
        Map<String, Integer> layoutsMulti = loadModes(context, LAYOUT_MULTI);
        Map<String, Integer> positions = WindowPositionSettings.load(context);
        Map<String, Integer> ai3d = Ai3dSettings.load(context);
        Map<String, Integer> ai3dMulti = loadModes(context, AI3D_MULTI);
        Map<String, Integer> fans = loadModes(context, FAN);
        Map<String, Integer> gestures = loadModes(context, GESTURE);
        Map<String, Integer> gesturesMulti = loadModes(context, GESTURE_MULTI);
        Map<String, Integer> opens = loadModes(context, OPEN_ACTIONS);
        Map<String, Integer> gestureWaits = loadWaits(context, WAIT_GESTURE);
        Map<String, Integer> gestureWaitsMulti = loadWaits(context, WAIT_GESTURE_MULTI);
        Map<String, Integer> openWaits = loadWaits(context, WAIT_OPEN);
        Map<String, Integer> betweenWaits = loadWaits(context, WAIT_BETWEEN);
        Map<String, Integer> positionWaits = loadWaits(context, WAIT_POSITION);
        Map<String, Integer> ai3dWaits = loadWaits(context, WAIT_AI3D);
        Map<String, Integer> ai3dWaitsMulti = loadWaits(context, WAIT_AI3D_MULTI);
        Map<String,List<String>> companions = companionRules(context);
        Map<String,List<String>> closeApps = closeRules(context, AppCloseAutomations.APPS);
        Map<String,List<String>> closeAppsMulti = closeRules(context, AppCloseAutomations.APPS_MULTI);
        Map<String, Integer> closeWaits = loadWaits(context, AppCloseAutomations.WAIT);
        Map<String, Integer> closeWaitsMulti = loadWaits(context, AppCloseAutomations.WAIT_MULTI);
        Map<String, List<String>> closeSteps = closeSteps(context);
        Set<String> packages = new HashSet<>(layouts.keySet());
        packages.addAll(AppCloseAutomations.stepPackages(closeSteps));
        packages.addAll(companions.keySet());
        packages.addAll(closeApps.keySet());
        packages.addAll(closeAppsMulti.keySet());
        packages.addAll(layoutsMulti.keySet());
        packages.addAll(positions.keySet());
        packages.addAll(ai3d.keySet());
        packages.addAll(ai3dMulti.keySet());
        packages.addAll(fans.keySet());
        packages.addAll(gestures.keySet());
        packages.addAll(gesturesMulti.keySet());
        packages.addAll(opens.keySet());
        Map<String, Rule> result = new LinkedHashMap<>();
        for (String pkg : packages) {
            AppPreferences.WindowLayout single = layouts.getOrDefault(pkg, AppPreferences.WindowLayout.DEFAULT);
            // Toolkit's window and INAIR Space's PC stream have one layout for both modes.
            AppPreferences.WindowLayout multi = !supportsLayoutScope(pkg, own) ? single
                    : layoutsMulti.containsKey(pkg) ? AppPreferences.WindowLayout.values()[layoutsMulti.get(pkg)]
                    : AppPreferences.WindowLayout.DEFAULT;
            result.put(pkg, new Rule(single, multi, positions.getOrDefault(pkg, DEFAULT.position()),
                    ai3d.getOrDefault(pkg, Ai3dRules.UNCHANGED), ai3dMulti.getOrDefault(pkg, Ai3dRules.UNCHANGED),
                    fans.getOrDefault(pkg, UNCHANGED), gestures.getOrDefault(pkg, UNCHANGED),
                    gesturesMulti.getOrDefault(pkg, UNCHANGED), openAction(opens.getOrDefault(pkg, 0)),
                    gestureWaits.getOrDefault(pkg, AutomationWait.NONE),
                    gestureWaitsMulti.getOrDefault(pkg, AutomationWait.NONE),
                    openWaits.getOrDefault(pkg, AutomationWait.NONE),
                    betweenWaits.getOrDefault(pkg, AutomationWait.NONE),
                    positionWaits.getOrDefault(pkg, AutomationWait.NONE),
                    ai3dWaits.getOrDefault(pkg, AutomationWait.NONE),
                    ai3dWaitsMulti.getOrDefault(pkg, AutomationWait.NONE), companions.getOrDefault(pkg, List.of()),
                    closes(pkg, closeApps, closeAppsMulti, closeWaits, closeWaitsMulti, closeSteps)).withoutUnusedWaits());
        }
        return result;
    }

    /**
     * Once, the rules saved before 945 move to the per-mode keys: a layout or AI 3D rule set for both
     * window modes (or AI 3D's "Use default", resolved with "Apply automatic AI 3D rules in") goes to both, one set for
     * one mode to that mode only. Gesture rules (which applied in both) go to both, and the display triggers' actions
     * to the modes their condition named. Then the old window-mode settings are removed. A restored older backup runs
     * it again (SettingsBackup). Written with commit(): the moved rules are on disk before the flag says it ran and
     * before the helper is sent the per-mode rules.
     */
    static synchronized void migrateWindowModes(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(MODES_MIGRATED, false)) migrate945(context, prefs);
        if (!prefs.getBoolean(ORDER_MIGRATED, false)) migrate947(prefs);
    }

    /**
     * The display automations run gesture mode last (ConnectAutomation.migrateRunOrder), and an app's
     * "Fullscreen and recenter" becomes fullscreen, without the wait between the two.
     */
    @SuppressLint("ApplySharedPref")
    private static void migrate947(SharedPreferences prefs) {
        SharedPreferences.Editor edit = prefs.edit();
        ConnectAutomation.migrateRunOrder(prefs, edit);
        Set<String> opens = prefs.getStringSet(OPEN_ACTIONS, null);
        if (opens != null) {
            Set<String> fixed = new HashSet<>();
            for (String entry : opens) {
                int split = entry == null ? -1 : entry.lastIndexOf('\u001f');
                fixed.add(split > 0 && entry.substring(split + 1).equals(String.valueOf(OPEN_RECENTER | OPEN_FULLSCREEN))
                        ? entry.substring(0, split + 1) + OPEN_FULLSCREEN : entry);
            }
            edit.putStringSet(OPEN_ACTIONS, fixed);
        }
        edit.remove(WAIT_BETWEEN).putBoolean(ORDER_MIGRATED, true).commit();
    }

    @SuppressLint("ApplySharedPref")
    private static void migrate945(Context context, SharedPreferences prefs) {
        AutomationWait.migrate(prefs);
        String own = context.getPackageName();
        SharedPreferences.Editor edit = prefs.edit();
        // Layouts: AppPreferences keeps Single-window's; Multi-window's go to LAYOUT_MULTI.
        Map<String, AppPreferences.WindowLayout> layouts = AppPreferences.getAppWindowLayouts(context);
        Map<String, Integer> scopes = rawModes(prefs.getStringSet(LAYOUT_SCOPE, Collections.emptySet()));
        Map<String, AppPreferences.WindowLayout> single = new HashMap<>(layouts);
        Map<String, Integer> multi = new HashMap<>();
        layouts.forEach((pkg, layout) -> {
            if (!supportsLayoutScope(pkg, own) || layout == AppPreferences.WindowLayout.ULTRAWIDE) return;
            int scope = scopes.getOrDefault(pkg, BOTH);
            if (scope != SINGLE) multi.put(pkg, layout.ordinal());
            if (scope == MULTI) single.remove(pkg);
        });
        if (!single.equals(layouts)) AppPreferences.saveWindowLayoutConfiguration(context,
                AppPreferences.getDefaultWindowLayout(context), single);
        edit.putStringSet(LAYOUT_MULTI, encodeRaw(multi)).remove(LAYOUT_SCOPE);
        // AI 3D: Ai3dSettings keeps Single-window's; Multi-window's go to AI3D_MULTI.
        SharedPreferences ai = context.getSharedPreferences(Ai3dSettings.STORE, Context.MODE_PRIVATE);
        Map<String, Integer> aiRules = Ai3dSettings.load(context);
        int windowScope = Ai3dSettings.loadWindowScope(context);
        Map<String, Integer> aiScopes = rawModes(ai.getStringSet(Ai3dSettings.KEY_APP_SCOPES, Collections.emptySet()));
        Map<String, Integer> aiSingle = new HashMap<>(), aiMulti = new HashMap<>();
        aiRules.forEach((pkg, rule) -> {
            int scope = aiScopes.getOrDefault(pkg, 0);
            if (!Ai3dWindowScope.valid(scope)) scope = windowScope;
            if ((scope & Ai3dWindowScope.SINGLE) != 0) aiSingle.put(pkg, rule);
            if ((scope & Ai3dWindowScope.MULTI) != 0) aiMulti.put(pkg, rule);
        });
        ai.edit().putStringSet(Ai3dSettings.KEY, Ai3dRules.encode(aiSingle)).remove(Ai3dSettings.KEY_APP_SCOPES)
                .remove(Ai3dSettings.KEY_WINDOW_SCOPE).commit();
        edit.putStringSet(AI3D_MULTI, encodeRaw(aiMulti));
        // Gesture rules applied while focused in both modes.
        edit.putStringSet(GESTURE_MULTI, new HashSet<>(prefs.getStringSet(GESTURE, Collections.emptySet())));
        edit.putStringSet(WAIT_GESTURE_MULTI, new HashSet<>(prefs.getStringSet(WAIT_GESTURE, Collections.emptySet())));
        ConnectAutomation.migrateWindowModes(prefs, edit);
        edit.putBoolean(MODES_MIGRATED, true).commit();
    }

    /** Package to digit entries, skipping damaged ones (for the one-time migration). */
    /** "Fullscreen and recenter" is fullscreen. */
    static int openAction(int value) {
        return value == (OPEN_RECENTER | OPEN_FULLSCREEN) ? OPEN_FULLSCREEN : value;
    }

    private static Map<String, Integer> rawModes(Set<String> encoded) {
        Map<String, Integer> result = new HashMap<>();
        if (encoded == null) return result;
        for (String entry : encoded) {
            String[] pair = entry == null ? new String[0] : entry.split("\u001f", -1);
            if (pair.length == 2 && Ai3dRules.packageName(pair[0]) && pair[1].length() == 1
                    && Character.isDigit(pair[1].charAt(0))) result.putIfAbsent(pair[0], pair[1].charAt(0) - '0');
        }
        return result;
    }

    private static Set<String> encodeRaw(Map<String, Integer> values) {
        Set<String> encoded = new HashSet<>();
        values.forEach((pkg, value) -> encoded.add(pkg + '\u001f' + value));
        return encoded;
    }

    /** Before 945: the layout scopes, for an older backup's restore only. */
    static Map<String, Integer> loadScopes(Context context, Set<String> layoutPackages) {
        Map<String, Integer> result = new HashMap<>(loadModes(context, LAYOUT_SCOPE));
        result.keySet().removeIf(pkg -> !layoutPackages.contains(pkg)
                || !supportsLayoutScope(pkg, context.getPackageName()));
        return result;
    }

    static Map<String, Integer> loadModes(Context context, String key) {
        try {
            return decodeModes(preferences(context).getStringSet(key, Collections.emptySet()), key);
        } catch (RuntimeException invalid) {
            return Collections.emptyMap();
        }
    }

    static Map<String, Integer> decodeModes(Set<?> encoded, String key) {
        if (encoded == null || encoded.size() > WindowPositionRules.MAX_RULES) {
            throw new IllegalArgumentException("Too many rules");
        }
        Map<String, Integer> result = new HashMap<>();
        for (Object item : encoded) {
            if (!(item instanceof String entry)) throw new IllegalArgumentException("Invalid rule");
            String[] pair = entry.split("\u001f", -1);
            if (pair.length != 2 || !Ai3dRules.packageName(pair[0]) || pair[1].length() != 1) {
                throw new IllegalArgumentException("Invalid rule");
            }
            int value = pair[1].charAt(0) - '0';
            boolean valid = switch (key) {
                case LAYOUT_SCOPE -> value == SINGLE || value == MULTI;
                // INAIR default to Widescreen (WindowLayout ordinals 1 to 4); not Toolkit's or Space's own.
                case LAYOUT_MULTI -> value >= AppPreferences.WindowLayout.FOLLOW.ordinal()
                        && value <= AppPreferences.WindowLayout.WIDE.ordinal()
                        && supportsLayoutScope(pair[0], BuildConfig.APPLICATION_ID);
                case AI3D_MULTI -> !Ai3dRules.excluded(pair[0])
                        && (value == Ai3dRules.DISABLE || value == Ai3dRules.ENABLE);
                case Ai3dSettings.KEY_APP_SCOPES -> !Ai3dRules.excluded(pair[0]) && Ai3dWindowScope.valid(value);
                case GESTURE, GESTURE_MULTI -> validGestureIndex(gestureIndex(value));
                case OPEN_ACTIONS -> !WindowPositionRules.excluded(pair[0]) && value >= 1 && validOpen(value);
                default -> !WindowPositionRules.excluded(pair[0]) && InairSettings.valid(InairSettings.FAN_MODE, value);
            };
            if (!valid || result.putIfAbsent(pair[0], value) != null) {
                throw new IllegalArgumentException("Invalid rule option");
            }
        }
        return result;
    }

    /** The per-app waits in seconds; throws on a malformed set. */
    static Map<String, Integer> decodeWaits(Set<?> encoded) {
        if (encoded == null || encoded.size() > WindowPositionRules.MAX_RULES) {
            throw new IllegalArgumentException("Too many rules");
        }
        Map<String, Integer> result = new HashMap<>();
        for (Object item : encoded) {
            if (!(item instanceof String entry)) throw new IllegalArgumentException("Invalid rule");
            String[] pair = entry.split("\u001f", -1);
            if (pair.length != 2 || !Ai3dRules.packageName(pair[0]) || pair[1].isEmpty() || pair[1].length() > 3
                    || pair[1].charAt(0) == '0' || !pair[1].chars().allMatch(Character::isDigit)) {
                throw new IllegalArgumentException("Invalid rule");
            }
            int seconds = Integer.parseInt(pair[1]);
            if (seconds < 1 || !AutomationWait.valid(seconds) || result.putIfAbsent(pair[0], seconds) != null) {
                throw new IllegalArgumentException("Invalid rule option");
            }
        }
        return result;
    }

    static Map<String, Integer> loadWaits(Context context, String key) {
        try {
            return decodeWaits(preferences(context).getStringSet(key, Collections.emptySet()));
        } catch (RuntimeException invalid) {
            return Collections.emptyMap();
        }
    }

    static Set<String> encodeWaits(Map<String, Integer> waits) {
        Set<String> values = new HashSet<>();
        waits.forEach((pkg, seconds) -> values.add(pkg + '\u001f' + seconds));
        decodeWaits(values);
        return values;
    }

    static boolean isWaitKey(String key) {
        for (String wait : WAIT_KEYS) if (wait.equals(key)) return true;
        return false;
    }

    static boolean validModes(Set<?> encoded, String key) {
        if (isWaitKey(key)) {
            try {
                decodeWaits(encoded);
                return true;
            } catch (RuntimeException invalid) {
                return false;
            }
        }
        try {
            decodeModes(encoded, key);
            return true;
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    /** One window mode's close actions (empty if the stored value is malformed). */
    private static Map<String,List<String>> closeRules(Context context, String key) {
        try { return AppCloseAutomations.decode(preferences(context).getStringSet(key, Set.of())); }
        catch (IllegalArgumentException | ClassCastException invalid) { return Map.of(); }
    }

    /** The close actions' other steps (a malformed row is left out, the others stay). */
    private static Map<String, List<String>> closeSteps(Context context) {
        try { return AppCloseAutomations.decodeStepsLeniently(preferences(context).getStringSet(AppCloseAutomations.STEPS, Set.of())); }
        catch (ClassCastException invalid) { return Map.of(); }
    }

    /** One app's close actions (a rule that no longer validates is dropped). */
    private static AppCloseAutomations.Closes closes(String pkg, Map<String, List<String>> apps,
            Map<String, List<String>> appsMulti, Map<String, Integer> waits, Map<String, Integer> waitsMulti,
            Map<String, List<String>> steps) {
        try {
            AppCloseAutomations.Closes closes = AppCloseAutomations.load(pkg, apps.getOrDefault(pkg, List.of()),
                    appsMulti.getOrDefault(pkg, List.of()), waits.getOrDefault(pkg, AutomationWait.NONE),
                    waitsMulti.getOrDefault(pkg, AutomationWait.NONE), steps);
            return AppCloseAutomations.valid(pkg, closes) ? closes : AppCloseAutomations.Closes.NONE;
        } catch (IllegalArgumentException invalid) {
            return AppCloseAutomations.Closes.NONE;
        }
    }

    /**
     * Restore: whether these stored close values (null for none) make rules the helper can take all at once. Counts
     * every app's (also turned-off ones), as a save does.
     */
    static boolean closesFitHelper(Object apps, Object appsMulti, Object waits, Object waitsMulti, Object steps) {
        try {
            Map<String, List<String>> single = AppCloseAutomations.decode(asSet(apps));
            Map<String, List<String>> multi = AppCloseAutomations.decode(asSet(appsMulti));
            Map<String, Integer> singleWaits = decodeWaits(asSet(waits)), multiWaits = decodeWaits(asSet(waitsMulti));
            Map<String, List<String>> rows = AppCloseAutomations.decodeStepsLeniently(asSet(steps));
            Set<String> owners = new HashSet<>(single.keySet());
            owners.addAll(multi.keySet());
            owners.addAll(AppCloseAutomations.stepPackages(rows));
            Map<String, AppCloseAutomations.Closes> all = new HashMap<>();
            for (String owner : owners) {
                AppCloseAutomations.Closes one = closes(owner, single, multi, singleWaits, multiWaits, rows);
                if (one.set()) all.put(owner, one);
            }
            return AppCloseAutomations.fitsHelper(all);
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    private static Set<?> asSet(Object value) {
        return value instanceof Set<?> set ? set : Set.of();
    }

    /** A saved set as it is (a save that didn't change it writes it back untouched). */
    private static Set<String> stored(Context context, String key) {
        try { return new HashSet<>(preferences(context).getStringSet(key, Set.of())); }
        catch (ClassCastException invalid) { return Set.of(); }
    }

    /** Change only the selected app, even if another page edited a different app. */
    private static Map<String,List<String>> companionRules(Context context) {
        try { return CompanionApps.decode(preferences(context).getStringSet(CompanionApps.KEY, Set.of())); }
        catch (IllegalArgumentException | ClassCastException invalid) { return Map.of(); }
    }

    static boolean save(Context context, String pkg, Rule from, Rule to) {
        return save(context, pkg, from, to, false);
    }

    /** Remove automation: the app's rule goes, its close actions too (also any saved since {@code from} was read). */
    static boolean remove(Context context, String pkg, Rule from) {
        return save(context, pkg, from, DEFAULT, true);
    }

    private static synchronized boolean save(Context context, String pkg, Rule from, Rule to, boolean remove) {
        if (!Ai3dRules.packageName(pkg) || !CompanionApps.valid(pkg, to.companions())
                || !AppCloseAutomations.valid(pkg, to.closes())) return false;
        migrateWindowModes(context);
        // What is stored now: Remove automation clears all of it (also what was saved since {@code from} was read), and
        // a rule saved meanwhile isn't treated as new.
        Rule stored = load(context).getOrDefault(pkg, DEFAULT);
        if (remove) from = stored;
        // Toolkit's window and INAIR Space's PC stream keep one layout for both modes (the Single-window key).
        boolean shared = !supportsLayoutScope(pkg, context.getPackageName());
        AppPreferences.WindowLayout defaultLayout = AppPreferences.getDefaultWindowLayout(context);
        Map<String, AppPreferences.WindowLayout> oldLayouts = AppPreferences.getAppWindowLayouts(context);
        Map<String, AppPreferences.WindowLayout> layouts = new HashMap<>(oldLayouts);
        replace(layouts, pkg, to.layout(), DEFAULT.layout());
        Map<String, Integer> layoutsMulti = new HashMap<>(loadModes(context, LAYOUT_MULTI));
        replace(layoutsMulti, pkg, shared ? 0 : to.layoutMulti().ordinal(), 0);
        Map<String, Integer> oldPositions = WindowPositionSettings.load(context);
        Map<String, Integer> positions = new HashMap<>(oldPositions);
        replace(positions, pkg, to.position(), DEFAULT.position());
        Map<String, Integer> oldAi3d = Ai3dSettings.load(context);
        Map<String, Integer> ai3d = new HashMap<>(oldAi3d);
        replace(ai3d, pkg, to.ai3d(), Ai3dRules.UNCHANGED);
        Map<String, Integer> ai3dMulti = new HashMap<>(loadModes(context, AI3D_MULTI));
        replace(ai3dMulti, pkg, to.ai3dMulti(), Ai3dRules.UNCHANGED);
        Map<String, Integer> fans = new HashMap<>(loadModes(context, FAN));
        if (from.fan() != to.fan()) replace(fans, pkg, to.fan(), UNCHANGED);
        Map<String, Integer> gestures = new HashMap<>(loadModes(context, GESTURE));
        if (from.gesture() != to.gesture()) replace(gestures, pkg, to.gesture(), UNCHANGED);
        Map<String, Integer> gesturesMulti = new HashMap<>(loadModes(context, GESTURE_MULTI));
        if (from.gestureMulti() != to.gestureMulti()) replace(gesturesMulti, pkg, to.gestureMulti(), UNCHANGED);
        Map<String, Integer> opens = new HashMap<>(loadModes(context, OPEN_ACTIONS));
        if (from.open() != to.open()) replace(opens, pkg, to.open(), 0);
        // A removed rule leaves no wait behind it; Nor does an action that is no longer set.
        Rule kept = to.configured() ? to.withoutUnusedWaits() : DEFAULT;
        Map<String, Integer> gestureWaits = new HashMap<>(loadWaits(context, WAIT_GESTURE));
        replace(gestureWaits, pkg, kept.waitGesture(), AutomationWait.NONE);
        Map<String, Integer> gestureWaitsMulti = new HashMap<>(loadWaits(context, WAIT_GESTURE_MULTI));
        replace(gestureWaitsMulti, pkg, kept.waitGestureMulti(), AutomationWait.NONE);
        Map<String, Integer> openWaits = new HashMap<>(loadWaits(context, WAIT_OPEN));
        replace(openWaits, pkg, kept.waitOpen(), AutomationWait.NONE);
        Map<String, Integer> positionWaits = new HashMap<>(loadWaits(context, WAIT_POSITION));
        replace(positionWaits, pkg, kept.waitPosition(), AutomationWait.NONE);
        Map<String, Integer> ai3dWaits = new HashMap<>(loadWaits(context, WAIT_AI3D));
        replace(ai3dWaits, pkg, kept.waitAi3d(), AutomationWait.NONE);
        Map<String, Integer> ai3dWaitsMulti = new HashMap<>(loadWaits(context, WAIT_AI3D_MULTI));
        replace(ai3dWaitsMulti, pkg, kept.waitAi3dMulti(), AutomationWait.NONE);
        // Close actions are written only where this save changed them (a newer edit made elsewhere stays);
        // Remove automation clears them all.
        boolean closesChanged = remove || !from.closes().equals(to.closes());
        Map<String, List<String>> closeApps = new HashMap<>(closeRules(context, AppCloseAutomations.APPS));
        Map<String, List<String>> closeAppsMulti = new HashMap<>(closeRules(context, AppCloseAutomations.APPS_MULTI));
        Map<String, Integer> closeWaits = new HashMap<>(loadWaits(context, AppCloseAutomations.WAIT));
        Map<String, Integer> closeWaitsMulti = new HashMap<>(loadWaits(context, AppCloseAutomations.WAIT_MULTI));
        Map<String, List<String>> storedSteps = closeSteps(context);
        AppCloseAutomations.Closes storedCloses = closes(pkg, closeApps, closeAppsMulti, closeWaits, closeWaitsMulti,
                storedSteps);
        AppCloseAutomations.Closes savedCloses = remove ? AppCloseAutomations.Closes.NONE
                : !closesChanged ? storedCloses
                : AppCloseAutomations.merge(storedCloses, from.closes(), to.closes()).withoutUnusedWaits();
        if (!AppCloseAutomations.valid(pkg, savedCloses)) return false;
        if (closesChanged) {
            replace(closeWaits, pkg, savedCloses.effectiveWait(SINGLE), AutomationWait.NONE);
            replace(closeWaitsMulti, pkg, savedCloses.effectiveWait(MULTI), AutomationWait.NONE);
            replace(closeApps, pkg, savedCloses.apps(SINGLE), List.of());
            replace(closeAppsMulti, pkg, savedCloses.apps(MULTI), List.of());
        }

        boolean layoutChanged = from.layout() != to.layout();
        boolean positionChanged = from.position() != to.position();
        boolean ai3dChanged = from.ai3d() != to.ai3d();
        try {
            if (positionChanged) WindowPositionRules.encode(positions);
            if (ai3dChanged) Ai3dRules.encode(ai3d);
            Set<String> layoutMultiValues = encodeModes(layoutsMulti, LAYOUT_MULTI);
            Set<String> ai3dMultiValues = encodeModes(ai3dMulti, AI3D_MULTI);
            Set<String> fanValues = encodeModes(fans, FAN);
            Set<String> gestureValues = encodeModes(gestures, GESTURE);
            Set<String> gestureMultiValues = encodeModes(gesturesMulti, GESTURE_MULTI);
            Map<String,List<String>> companions = new HashMap<>(companionRules(context));
            if (!from.companions().equals(to.companions())) {
                if (to.companions().isEmpty()) companions.remove(pkg);
                else companions.put(pkg, to.companions());
            }
            Set<String> companionValues = CompanionApps.encode(companions);
            Set<String> closeValues = AppCloseAutomations.encode(closeApps);
            Set<String> closeMultiValues = AppCloseAutomations.encode(closeAppsMulti);
            Set<String> closeStepValues = AppCloseAutomations.encodeSteps(storedSteps, pkg, savedCloses);
            if (closesChanged) {
                // The helper takes all apps' close actions at once; a save it couldn't take isn't made.
                Map<String, AppCloseAutomations.Closes> all = new HashMap<>();
                Map<String, List<String>> steps = AppCloseAutomations.decodeSteps(closeStepValues);
                Set<String> owners = new java.util.HashSet<>(closeApps.keySet());
                owners.addAll(closeAppsMulti.keySet());
                owners.addAll(AppCloseAutomations.stepPackages(steps));
                for (String owner : owners) {
                    AppCloseAutomations.Closes one = closes(owner, closeApps, closeAppsMulti, closeWaits,
                            closeWaitsMulti, steps);
                    if (one.set()) all.put(owner, one);
                }
                if (!AppCloseAutomations.fitsHelper(all)) return false;
            }
            Set<String> closeWaitValues = encodeWaits(closeWaits);
            Set<String> closeWaitMultiValues = encodeWaits(closeWaitsMulti);
            Set<String> openValues = encodeModes(opens, OPEN_ACTIONS);
            Set<String> gestureWaitValues = encodeWaits(gestureWaits);
            Set<String> gestureWaitMultiValues = encodeWaits(gestureWaitsMulti);
            Set<String> openWaitValues = encodeWaits(openWaits);
            Set<String> positionWaitValues = encodeWaits(positionWaits);
            Set<String> ai3dWaitValues = encodeWaits(ai3dWaits);
            Set<String> ai3dWaitMultiValues = encodeWaits(ai3dWaitsMulti);
            if (layoutChanged && !AppPreferences.saveWindowLayoutConfiguration(context, defaultLayout, layouts)
                    || positionChanged && !WindowPositionSettings.save(context, positions)
                    || ai3dChanged && !Ai3dSettings.save(context, ai3d)
                    || !preferences(context).edit().putStringSet(LAYOUT_MULTI, layoutMultiValues)
                            .putStringSet(AI3D_MULTI, ai3dMultiValues)
                            .putStringSet(FAN, fanValues).putStringSet(GESTURE, gestureValues)
                            .putStringSet(GESTURE_MULTI, gestureMultiValues)
                            .putStringSet(CompanionApps.KEY, companionValues).putStringSet(OPEN_ACTIONS, openValues).putStringSet(WAIT_GESTURE, gestureWaitValues)
                            .putStringSet(WAIT_GESTURE_MULTI, gestureWaitMultiValues)
                            .putStringSet(WAIT_OPEN, openWaitValues).remove(WAIT_BETWEEN)
                            .putStringSet(WAIT_POSITION, positionWaitValues).putStringSet(WAIT_AI3D, ai3dWaitValues)
                            .putStringSet(WAIT_AI3D_MULTI, ai3dWaitMultiValues)
                            .putStringSet(AppCloseAutomations.APPS, closesChanged ? closeValues
                                    : stored(context, AppCloseAutomations.APPS))
                            .putStringSet(AppCloseAutomations.APPS_MULTI, closesChanged ? closeMultiValues
                                    : stored(context, AppCloseAutomations.APPS_MULTI))
                            .putStringSet(AppCloseAutomations.WAIT, closesChanged ? closeWaitValues
                                    : stored(context, AppCloseAutomations.WAIT))
                            .putStringSet(AppCloseAutomations.WAIT_MULTI, closesChanged ? closeWaitMultiValues
                                    : stored(context, AppCloseAutomations.WAIT_MULTI))
                            .putStringSet(AppCloseAutomations.STEPS, closesChanged ? closeStepValues
                                    : stored(context, AppCloseAutomations.STEPS))
                            .commit()) {
                if (layoutChanged) AppPreferences.saveWindowLayoutConfiguration(context, defaultLayout, oldLayouts);
                if (positionChanged) WindowPositionSettings.save(context, oldPositions);
                if (ai3dChanged) Ai3dSettings.save(context, oldAi3d);
                return false;
            }
        } catch (IllegalArgumentException invalid) {
            return false;
        }
        // A rule is gone when nothing is left stored for it after this save (actions or close actions saved
        // elsewhere meanwhile keep it, with its switch and history); Remove automation always removes it. A new rule
        // starts switched on, and a removed rule leaves nothing switched off behind it.
        boolean gone = remove || !load(context).getOrDefault(pkg, DEFAULT).configured() && !savedCloses.set();
        boolean clearOff = !stored.configured() || gone;
        if (clearOff) {
            setTurnedOff(context, pkg, false, false);
            // A new (or removed) rule starts at "Not triggered yet", not an older rule's time for the same app
            // (for example after Reset, which keeps this device-only history but removes the rules).
            forgetTrigger(context, pkg);
        }
        if (gone) {
            AutomationNames.set(context, pkg, "");  // A removed rule's name goes with it
            setRunChoice(context, pkg, null);  // And its "If it starts again" choice
        }
        // A gesture mode that is no longer set leaves no "When you leave the app" choice behind.
        int[] leave = GestureLeave.get(context, pkg);
        int[] leaveKept = GestureLeave.effective(to, leave);
        if (leaveKept[0] != leave[0] || leaveKept[1] != leave[1])
            GestureLeave.set(context, pkg, leaveKept[0], leaveKept[1]);
        ControlOverlayService.pushWindowLayoutPolicy(context);
        return true;
    }

    /** The apps whose saved rules are switched off (validated; empty if the stored value is malformed). */
    static Set<String> turnedOff(Context context) {
        try {
            Set<String> stored = preferences(context).getStringSet(TURNED_OFF, Collections.emptySet());
            return validTurnedOff(stored) ? new HashSet<>(stored) : new HashSet<>();
        } catch (RuntimeException invalid) {
            return new HashSet<>();
        }
    }

    static boolean validTurnedOff(Set<?> values) {
        if (values == null || values.size() > WindowPositionRules.MAX_RULES) return false;
        for (Object value : values) {
            if (!(value instanceof String pkg) || !Ai3dRules.packageName(pkg)) return false;
        }
        return true;
    }

    /** Switch one app's saved rules off or back on, then tell the helper. */
    static synchronized boolean setTurnedOff(Context context, String pkg, boolean off) {
        return setTurnedOff(context, pkg, off, true);
    }

    private static synchronized boolean setTurnedOff(Context context, String pkg, boolean off, boolean push) {
        if (!Ai3dRules.packageName(pkg)) return false;
        Set<String> values = turnedOff(context);
        if (!(off ? values.add(pkg) : values.remove(pkg))) return true;
        if (!validTurnedOff(values)) return false;
        boolean ok = preferences(context).edit().putStringSet(TURNED_OFF, values).commit();
        if (ok && push) ControlOverlayService.pushWindowLayoutPolicy(context);
        return ok;
    }

    /** Drops switched-off entries whose app has no saved rule any more (after a reset or a removal elsewhere). */
    static Set<String> pruneTurnedOff(Context context, Set<String> configured) {
        Set<String> values = turnedOff(context);
        if (values.retainAll(configured)) preferences(context).edit().putStringSet(TURNED_OFF, values).apply();
        return values;
    }

    /**
     * "If it starts again before it's done" for apps that chose it themselves: true = Let it finish,
     * false = Start over. An app without its own entry follows its group's choice, else Start over (the default);
     * the editor stores an entry only when it differs from that.
     */
    static final String RUN_CHOICES = "run_choice";

    static Map<String, Boolean> runChoices(Context context) {
        try {
            return decodeRunChoices(preferences(context).getStringSet(RUN_CHOICES, Collections.emptySet()));
        } catch (RuntimeException invalid) {
            return new HashMap<>();
        }
    }

    static Map<String, Boolean> decodeRunChoices(Set<?> encoded) {
        Map<String, Boolean> result = new HashMap<>();
        if (!validRunChoices(encoded)) return result;
        for (Object item : encoded) {
            String[] pair = ((String) item).split("\u001f", -1);
            result.put(pair[0], "1".equals(pair[1]));
        }
        return result;
    }

    static boolean validRunChoices(Set<?> values) {
        if (values == null || values.size() > WindowPositionRules.MAX_RULES) return false;
        Set<String> seen = new HashSet<>();
        for (Object value : values) {
            if (!(value instanceof String entry)) return false;
            String[] pair = entry.split("\u001f", -1);
            if (pair.length != 2 || !Ai3dRules.packageName(pair[0]) || !("0".equals(pair[1]) || "1".equals(pair[1]))
                    || !seen.add(pair[0])) return false;
        }
        return true;
    }

    /** Sets (or with null removes) one app's own choice. Toolkit tells the helper when the editor saves. */
    static synchronized boolean setRunChoice(Context context, String pkg, Boolean letFinish) {
        if (!Ai3dRules.packageName(pkg)) return false;
        Map<String, Boolean> choices = runChoices(context);
        if (java.util.Objects.equals(choices.get(pkg), letFinish)) return true;
        if (letFinish == null) choices.remove(pkg);
        else choices.put(pkg, letFinish);
        Set<String> values = new HashSet<>();
        choices.forEach((name, finish) -> values.add(name + '\u001f' + (finish ? "1" : "0")));
        return validRunChoices(values) && preferences(context).edit().putStringSet(RUN_CHOICES, values).commit();
    }

    /** The rules the helper receives; a switched-off app's rules are left out, so none of them run. */
    static <T> Map<String, T> withoutTurnedOff(Context context, Map<String, T> rules) {
        Set<String> off = context == null ? Collections.emptySet() : turnedOff(context);
        if (off.isEmpty()) return rules;
        Map<String, T> result = new LinkedHashMap<>(rules);
        result.keySet().removeAll(off);
        return result;
    }

    /** When each app's rule last ran, newest kept; entries for apps without a rule are dropped. */
    static Map<String, Long> lastTriggered(Context context) {
        return decodeTriggers(preferences(context).getStringSet(LAST_TRIGGERED, Collections.emptySet()));
    }

    static Map<String, Long> decodeTriggers(Set<?> encoded) {
        Map<String, Long> result = new HashMap<>();
        if (encoded == null) return result;
        for (Object item : encoded) {
            if (!(item instanceof String entry)) continue;
            String[] pair = entry.split("\u001f", -1);
            if (pair.length != 2 || !Ai3dRules.packageName(pair[0])) continue;
            try {
                long time = Long.parseLong(pair[1]);
                if (time > 0) result.merge(pair[0], time, Math::max);
            } catch (NumberFormatException ignored) { /* skip a damaged entry */ }
        }
        return result;
    }

    /** A display trigger's kept time, when its actions are cleared. */
    static void forgetLastTriggered(Context context, String key) {
        forgetTrigger(context, key);
    }

    private static synchronized void forgetTrigger(Context context, String pkg) {
        Map<String, Long> times = lastTriggered(context);
        if (times.remove(pkg) == null) return;
        Set<String> values = new HashSet<>();
        times.forEach((name, time) -> values.add(name + '\u001f' + time));
        preferences(context).edit().putStringSet(LAST_TRIGGERED, values).apply();
    }

    /** Keeps the newest time per app from the helper's report; times in the future are ignored. */
    static synchronized Map<String, Long> mergeTriggers(Context context, Map<String, Long> reported,
            Set<String> configured, long now) {
        Map<String, Long> merged = lastTriggered(context);
        boolean changed = merged.keySet().retainAll(configured);
        for (Map.Entry<String, Long> entry : reported.entrySet()) {
            String pkg = entry.getKey();
            long time = entry.getValue() == null ? 0 : entry.getValue();
            if (!configured.contains(pkg) || time <= 0 || time > now + 60_000L) continue;
            Long old = merged.get(pkg);
            if (old == null || time > old) { merged.put(pkg, time); changed = true; }
        }
        if (changed && merged.size() <= 4 * WindowPositionRules.MAX_RULES) {
            Set<String> values = new HashSet<>();
            merged.forEach((pkg, time) -> values.add(pkg + '\u001f' + time));
            preferences(context).edit().putStringSet(LAST_TRIGGERED, values).apply();
        }
        return merged;
    }

    /** "just now", "5 min ago", "2 hr ago", "yesterday", "3 days ago", "last week", "3 weeks ago", or a date. */
    static String ago(long time, long now, java.util.Locale locale) {
        long minutes = Math.max(0, now - time) / 60_000L;
        if (minutes < 1) return "just now";
        if (minutes < 60) return minutes + " min ago";
        long hours = minutes / 60;
        if (hours < 24) return hours + " hr ago";
        long days = hours / 24;
        if (days < 2) return "yesterday";
        if (days < 7) return days + " days ago";
        if (days < 14) return "last week";
        if (days < 60) return (days / 7) + " weeks ago";
        return "on " + new java.text.SimpleDateFormat("MMM d", locale).format(new java.util.Date(time));
    }

    /** Keeps the Multi-window layouts of these apps only (Manage defaults' Reset window layouts keeps Toolkit's). */
    static void retainMultiLayouts(Context context, Set<String> retainedPackages) {
        Map<String, Integer> layouts = new HashMap<>(loadModes(context, LAYOUT_MULTI));
        layouts.keySet().retainAll(retainedPackages);
        preferences(context).edit().putStringSet(LAYOUT_MULTI, encodeModes(layouts, LAYOUT_MULTI)).apply();
    }

    static boolean clearFanRules(Context context) {
        return preferences(context).edit().remove(FAN).commit();
    }

    /**
     * Remove all automations. Clears every app's layout, position, AI 3D, fan and gesture rules (in
     * both window modes), the on/off switches and the Last triggered history; Toolkit's own window keeps its default
     * layout and the Manage defaults settings stay. Then tells the helper.
     */
    static synchronized boolean removeAll(Context context) {
        boolean ok = AppPreferences.saveWindowLayoutConfiguration(context, AppPreferences.getDefaultWindowLayout(context),
                Map.of(context.getPackageName(), AppPreferences.TOOLKIT_DEFAULT_LAYOUT));
        ok &= WindowPositionSettings.save(context, Map.of());
        ok &= Ai3dSettings.save(context, Map.of());
        ok &= preferences(context).edit().remove(LAYOUT_MULTI).remove(AI3D_MULTI).remove(FAN).remove(GESTURE)
                .remove(GESTURE_MULTI).remove(CompanionApps.KEY).remove(OPEN_ACTIONS).remove(WAIT_GESTURE).remove(WAIT_GESTURE_MULTI)
                .remove(WAIT_OPEN).remove(WAIT_BETWEEN).remove(TURNED_OFF).remove(LAST_TRIGGERED)
                .remove(WAIT_POSITION).remove(WAIT_AI3D).remove(WAIT_AI3D_MULTI)
                .remove(RUN_CHOICES)
                .remove(AppCloseAutomations.APPS).remove(AppCloseAutomations.APPS_MULTI)  // And the close actions
                .remove(AppCloseAutomations.WAIT).remove(AppCloseAutomations.WAIT_MULTI).remove(AppCloseAutomations.STEPS)
                .remove(AutomationNames.APP_NAMES).commit();  // And the apps' automation names
        ok &= GestureLeave.clearApps(context);  // And their "When you leave the app" choices
        ControlOverlayService.pushWindowLayoutPolicy(context);
        return ok;
    }

    static boolean clearGestureRules(Context context) {
        // And their waits; In both window modes; And their "When you leave the app" choices.
        boolean ok = preferences(context).edit().remove(GESTURE).remove(WAIT_GESTURE).remove(GESTURE_MULTI)
                .remove(WAIT_GESTURE_MULTI).commit() && GestureLeave.clearApps(context);
        ControlOverlayService.pushWindowLayoutPolicy(context);
        return ok;
    }

    /** Manage defaults' Clear AI 3D app rules, in both window modes. */
    static boolean clearAi3dRules(Context context) {
        boolean ok = Ai3dSettings.save(context, Map.of()) && preferences(context).edit().remove(AI3D_MULTI)
                .remove(WAIT_AI3D).remove(WAIT_AI3D_MULTI).commit();  // And their waits
        ControlOverlayService.pushWindowLayoutPolicy(context);
        return ok;
    }

    /** Manage defaults' Clear window position rules, and their waits. */
    static boolean clearPositionRules(Context context) {
        boolean ok = WindowPositionSettings.save(context, Map.of())
                && preferences(context).edit().remove(WAIT_POSITION).commit();
        ControlOverlayService.pushWindowLayoutPolicy(context);
        return ok;
    }

    /** Manage defaults' Clear recenter and fullscreen rules. */
    static boolean clearOpenActions(Context context) {
        boolean ok = preferences(context).edit().remove(OPEN_ACTIONS).remove(WAIT_OPEN).remove(WAIT_BETWEEN).commit();
        ControlOverlayService.pushWindowLayoutPolicy(context);
        return ok;
    }

    private static <T> void replace(Map<String, T> rules, String pkg, T value, T fallback) {
        if (value.equals(fallback)) rules.remove(pkg);
        else rules.put(pkg, value);
    }

    static Set<String> encodeModes(Map<String, Integer> modes, String key) {
        Set<String> values = new HashSet<>();
        modes.forEach((pkg, value) -> values.add(pkg + '\u001f' + value));
        decodeModes(values, key);
        return values;
    }

    private static SharedPreferences preferences(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        AutomationWait.migrate(prefs);  // 936's waits to seconds, once
        return prefs;
    }

    private PerAppAutomationSettings() {}
}
