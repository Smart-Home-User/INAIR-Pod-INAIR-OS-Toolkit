package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * "When glasses connect" (also an external display or Pod Miracast). Once per connection, after INAIR
 * Home is showing and the 2D/3D choice is done, Toolkit can open Window Controls or the App Drawer, open an app and
 * set the gesture mode. Portable settings in the Automations store; results go to the helper's Automations results
 * under {@link #RESULT_KEY}.
 * "When 3D display mode starts" and "... ends" use the same actions, each with its own settings and a
 * window-mode condition ({@link Trigger}).
 * Waits are saved in seconds (AutomationWait), and Pause media on disconnect is gone: INAIR already pauses
 * when the glasses' audio goes away.
 * Each trigger has its own actions in Single-window and in Multi-window (its window-mode condition is
 * gone): the keys before 945 hold Single-window's, prefix + {@link #MULTI_PREFIX} + suffix Multi-window's. The on/off
 * switch and the name are shared, and Go to desktop first ({@link #K_DESKTOP}) is Multi-window only.
 * The actions run, and show, in this order: Go to desktop first, an app,
 * Recenter view (Multi-window only, like INAIR's recenter), Window Controls or the App Drawer, gesture mode, then
 * fan mode (shared by both modes; Pods with a fan). A "then wait" sits between each action and the next one.
 */
final class ConnectAutomation {
    static final int MAX_APPS = WindowCapacity.LIMIT;
    static final String OPEN = "connect_open", GESTURE = "connect_gesture", APP = "connect_app", ON = "connect_on";
    /** Skip opening the App Drawer or an app when an app window is already open (default on). */
    static final String SKIP_OPEN = "connect_skip_open";
    static final int NOTHING = 0, WINDOW_CONTROLS = 1, APP_DRAWER = 2;
    static final String[] OPEN_LABELS = {"Leave unchanged", "Window Controls", "App Drawer"};
    /** The results entry for this trigger; its action slots reuse AutomationResults' numbering. */
    static final String RESULT_KEY = "toolkit.glasses.connect";
    static final int RESULT_OPEN = AutomationResults.LAYOUT, RESULT_APP = AutomationResults.POSITION,
            RESULT_GESTURE = AutomationResults.GESTURE;
    /** Recenter view and fan mode use the app rules' slots. */
    static final int RESULT_RECENTER = AutomationResults.RECENTER, RESULT_FAN = AutomationResults.FAN;
    /** 931/936's Pause media on disconnect and its wait; retired in 937 (AutomationWait.migrate removes them). */
    static final String RETIRED_PAUSE = "disconnect_pause_media", RETIRED_PAUSE_WAIT = "disconnect_pause_wait";
    /** 931's Pause media result key; 937's helper refuses Run now for it (no longer recorded). */
    static final String DISCONNECT_RESULT_KEY = "toolkit.glasses.disconnect";

    /** The display triggers sharing these actions. Each stores its own keys: prefix + open, gesture, ... */
    enum Trigger {
        CONNECT("connect_", RESULT_KEY, "When an external display connects"),
        MODE3D_START("mode3d_start_", "toolkit.mode3d.start", "When 3D display mode starts"),
        MODE3D_END("mode3d_end_", "toolkit.mode3d.end", "When 3D display mode ends");

        final String prefix, resultKey, title;

        Trigger(String prefix, String resultKey, String title) {
            this.prefix = prefix;
            this.resultKey = resultKey;
            this.title = title;
        }

        String key(String suffix) { return prefix + suffix; }

        /** The 3D display mode triggers (their built-in timing differs from the connect trigger's). */
        boolean scoped() { return this != CONNECT; }

        /** A window mode's key (PerAppAutomationSettings.SINGLE or MULTI); on and desktop are not per mode. */
        String key(String suffix, int mode) {
            return mode == PerAppAutomationSettings.MULTI ? prefix + MULTI_PREFIX + suffix : prefix + suffix;
        }

        static Trigger forResultKey(String key) {
            for (Trigger trigger : values()) if (trigger.resultKey.equals(key)) return trigger;
            return null;
        }
    }

    /** Key suffixes; with {@link Trigger#key}. Before 945 the 3D triggers had a window-mode condition ("scope":
     *  PerAppAutomationSettings BOTH, SINGLE or MULTI); migrateWindowModes reads it once and removes it. */
    static final String K_OPEN = "open", K_GESTURE = "gesture", K_APP = "app", K_ON = "on", K_SKIP = "skip_open",
            K_SKIP_APP = "skip_selected_app", K_SKIP_DRAWER = "skip_drawer", K_SCOPE = "scope";
    /** Multi-window's keys are prefix + this + suffix. */
    static final String MULTI_PREFIX = "m_";
    /** The suffixes that have a key per window mode. */
    static final String[] MODE_SUFFIXES = {K_OPEN, K_GESTURE, K_APP, K_SKIP, K_SKIP_APP, K_SKIP_DRAWER, "wait_s", "wait_after_gesture_s",
            "wait_after_app_s"};
    /** "Go to desktop first": take a fullscreen app back to the desktop before the other actions. */
    enum ExistingApp {
        LEAVE, BRING_FORWARD, CLOSE_OTHERS
    }
    static final String K_CLOSE_OTHERS = "close_other_windows";
    static final String K_BRING_FORWARD = "bring_existing_forward";
    static final String K_AI3D = "enable_ai3d";
    static final String K_DESKTOP = "desktop";
    /** The result slot for Go to desktop first (AutomationResults' fullscreen slot). */
    static final int RESULT_DESKTOP = AutomationResults.FULLSCREEN;
    /** The waits in seconds (0 = None, up to AutomationWait.MAX_SECONDS). */
    static final String K_WAIT = "wait_s", K_WAIT_APP = "wait_after_app_s";
    /** 937-946's wait between gesture mode (then first) and the app; 947 folds it into {@link #K_WAIT} (gesture mode
     *  now comes last, so the app still opens at the same time) and removes it. */
    static final String K_WAIT_GESTURE = "wait_after_gesture_s";
    /** The wait after Window Controls or the App Drawer (per mode). */
    static final String K_WAIT_SHOW = "wait_after_show_s";
    /** Recenter view and the waits after Go to desktop first and Recenter view: Multi-window only, one key. */
    static final String K_RECENTER = "recenter", K_WAIT_DESKTOP = "wait_after_desktop_s",
            K_WAIT_RECENTER = "wait_after_recenter_s";
    /** Fan mode (PerAppAutomationSettings.UNCHANGED or an InairSettings fan mode); the same in both modes. */
    static final String K_FAN = "fan";
    /** 936's waits (AutomationWait.LEGACY_SECONDS indexes), converted by AutomationWait.migrate. */
    static final String LEGACY_K_WAIT = "wait", LEGACY_K_WAIT_GESTURE = "wait_after_gesture",
            LEGACY_K_WAIT_APP = "wait_after_app";

    /**
     * One window mode's actions. {@code gesture}: PerAppAutomationSettings' stored code (UNCHANGED, 0 Native,
     * ordinal + 1). Waits in seconds: {@code waitBefore} before running (after the trigger's own readiness wait),
     * then one after each action that has a set action after it (a set wait replaces the built-in shortest).
     * {@code on} and {@code fan} are shared by both modes; {@code desktopFirst}, {@code recenter} and their waits are
     * Multi-window only. Run order desktop, app, recenter, Window Controls / App Drawer, gesture mode, fan mode.
     */
    record Rule(int open, int gesture, String app, boolean on, boolean skipAppWhenOpen, boolean skipDrawerWhenOpen, int waitBefore, int waitAfterApp,
                boolean desktopFirst, boolean recenter, int fan, int waitAfterDesktop, int waitAfterRecenter,
                int waitAfterShow, List<String> extraApps, boolean enableAi3d, ExistingApp existingApp) {
        Rule { extraApps = List.copyOf(extraApps); }
        Rule(int open, int gesture, String app, boolean on, boolean skipAppWhenOpen, boolean skipDrawerWhenOpen, int waitBefore, int waitAfterApp,
                boolean desktopFirst, boolean recenter, int fan, int waitAfterDesktop, int waitAfterRecenter,
                int waitAfterShow, List<String> extraApps, boolean enableAi3d) {
            this(open, gesture, app, on, skipAppWhenOpen, skipDrawerWhenOpen, waitBefore, waitAfterApp,
                    desktopFirst, recenter, fan, waitAfterDesktop, waitAfterRecenter, waitAfterShow, extraApps, enableAi3d, ExistingApp.LEAVE);
        }
        Rule(int open, int gesture, String app, boolean on, boolean skipAppWhenOpen, boolean skipDrawerWhenOpen, int waitBefore, int waitAfterApp,
                boolean desktopFirst, boolean recenter, int fan, int waitAfterDesktop, int waitAfterRecenter,
                int waitAfterShow, List<String> extraApps) {
            this(open, gesture, app, on, skipAppWhenOpen, skipDrawerWhenOpen, waitBefore, waitAfterApp, desktopFirst,
                    recenter, fan, waitAfterDesktop, waitAfterRecenter, waitAfterShow, extraApps, false);
        }
        Rule(int open, int gesture, String app, boolean on, boolean skipAppWhenOpen, boolean skipDrawerWhenOpen, int waitBefore, int waitAfterApp,
                boolean desktopFirst, boolean recenter, int fan, int waitAfterDesktop, int waitAfterRecenter,
                int waitAfterShow) {
            this(open, gesture, app, on, skipAppWhenOpen, skipDrawerWhenOpen, waitBefore, waitAfterApp, desktopFirst,
                    recenter, fan, waitAfterDesktop, waitAfterRecenter, waitAfterShow, List.of());
        }

        List<String> apps() {
            if (app.isEmpty()) return List.of();
            ArrayList<String> all = new ArrayList<>();
            all.add(app);
            all.addAll(extraApps);
            return List.copyOf(all);
        }

        Rule withApps(List<String> apps) {
            if (!validLaunchList(apps)) return this;
            return new Rule(open, gesture, apps.isEmpty() ? "" : apps.get(0), on, skipAppWhenOpen, skipDrawerWhenOpen,
                    waitBefore, waitAfterApp, desktopFirst, recenter, fan, waitAfterDesktop, waitAfterRecenter,
                    waitAfterShow, apps.isEmpty() ? List.of() : apps.subList(1, apps.size()), enableAi3d && apps.size() == 1 && !shortcut(app) && app.equals(apps.get(0)), apps.size() == 1 && app.equals(apps.get(0)) ? existingApp : ExistingApp.LEAVE);
        }
        Rule(int open, int gesture, String app, boolean on) { this(open, gesture, app, on, true); }
        Rule(int open, int gesture, String app, boolean on, boolean skipWhenOpen) {
            this(open, gesture, app, on, skipWhenOpen, skipWhenOpen, AutomationWait.NONE, AutomationWait.NONE, false, false,
                    PerAppAutomationSettings.UNCHANGED, AutomationWait.NONE, AutomationWait.NONE, AutomationWait.NONE);
        }
        boolean gestureSet() { return gesture != PerAppAutomationSettings.UNCHANGED; }
        boolean fanSet() { return fan != PerAppAutomationSettings.UNCHANGED; }
        boolean configured() {
            return open != NOTHING || gestureSet() || !app.isEmpty() || desktopFirst || recenter || fanSet();
        }
        /** The wait after an action only shows (and only counts) with a set action after it. */
        boolean gapAfterDesktop() { return desktopFirst && (!app.isEmpty() || gapAfterAppTarget()); }
        boolean gapAfterApp() { return !app.isEmpty() && gapAfterAppTarget(); }
        boolean gapAfterRecenter() { return recenter && (open != NOTHING || gestureSet() || fanSet()); }
        boolean gapAfterShow() { return open != NOTHING && (gestureSet() || fanSet()); }
        private boolean gapAfterAppTarget() { return recenter || open != NOTHING || gestureSet() || fanSet(); }
        Rule withOpen(int value) { return copy(value, gesture, app, on, skipAppWhenOpen, skipDrawerWhenOpen); }
        Rule withGesture(int value) { return copy(open, value, app, on, skipAppWhenOpen, skipDrawerWhenOpen); }
        Rule withApp(String value) {
            ArrayList<String> ordered = new ArrayList<>(extraApps);
            if (value != null && !value.isEmpty()) {
                ordered.remove(value);
                ordered.add(0, value);
            }
            return withApps(ordered);
        }
        Rule withAi3d(boolean enabled) {
            return new Rule(open, gesture, app, on, skipAppWhenOpen, skipDrawerWhenOpen, waitBefore, waitAfterApp,
                    desktopFirst, recenter, fan, waitAfterDesktop, waitAfterRecenter, waitAfterShow,
                    extraApps, enabled && !app.isEmpty() && !shortcut(app) && !Ai3dRules.excluded(app) && extraApps.isEmpty(), existingApp);
        }
        boolean bringForward() { return existingApp == ExistingApp.BRING_FORWARD; }
        Rule withBringForward(boolean value) {
            return withExistingApp(value ? ExistingApp.BRING_FORWARD : ExistingApp.LEAVE);
        }
        Rule withExistingApp(ExistingApp choice) {
            ExistingApp action = skipAppWhenOpen && !app.isEmpty() && !shortcut(app) && extraApps.isEmpty()
                    ? choice : ExistingApp.LEAVE;
            return new Rule(open, gesture, app, on, skipAppWhenOpen, skipDrawerWhenOpen, waitBefore, waitAfterApp,
                    desktopFirst, recenter, fan, waitAfterDesktop, waitAfterRecenter, waitAfterShow, extraApps, enableAi3d, action);
        }
        Rule withOn(boolean value) { return copy(open, gesture, app, value, skipAppWhenOpen, skipDrawerWhenOpen); }
        Rule withSkipAppWhenOpen(boolean value) { return copy(open, gesture, app, on, value, skipDrawerWhenOpen); }
        Rule withSkipDrawerWhenOpen(boolean value) { return copy(open, gesture, app, on, skipAppWhenOpen, value); }
        /** A helper with only one switch keeps any requested skip for the actions it can run. */
        boolean legacySkip() {
            if (app.isEmpty() && open != APP_DRAWER) return skipAppWhenOpen || skipDrawerWhenOpen;
            return !app.isEmpty() && skipAppWhenOpen || open == APP_DRAWER && skipDrawerWhenOpen;
        }
        Rule withWait(int value) {
            return new Rule(open, gesture, app, on, skipAppWhenOpen, skipDrawerWhenOpen, value, waitAfterApp, desktopFirst, recenter, fan,
                    waitAfterDesktop, waitAfterRecenter, waitAfterShow, extraApps, enableAi3d, existingApp);
        }
        Rule withWaitAfterApp(int value) {
            return new Rule(open, gesture, app, on, skipAppWhenOpen, skipDrawerWhenOpen, waitBefore, value, desktopFirst, recenter, fan,
                    waitAfterDesktop, waitAfterRecenter, waitAfterShow, extraApps, enableAi3d, existingApp);
        }
        Rule withDesktopFirst(boolean value) {
            return new Rule(open, gesture, app, on, skipAppWhenOpen, skipDrawerWhenOpen, waitBefore, waitAfterApp, value, recenter, fan,
                    waitAfterDesktop, waitAfterRecenter, waitAfterShow, extraApps, enableAi3d, existingApp);
        }
        Rule withRecenter(boolean value) {
            return new Rule(open, gesture, app, on, skipAppWhenOpen, skipDrawerWhenOpen, waitBefore, waitAfterApp, desktopFirst, value, fan,
                    waitAfterDesktop, waitAfterRecenter, waitAfterShow, extraApps, enableAi3d, existingApp);
        }
        Rule withFan(int value) {
            return new Rule(open, gesture, app, on, skipAppWhenOpen, skipDrawerWhenOpen, waitBefore, waitAfterApp, desktopFirst, recenter,
                    value, waitAfterDesktop, waitAfterRecenter, waitAfterShow, extraApps, enableAi3d, existingApp);
        }
        Rule withWaitAfterDesktop(int value) {
            return new Rule(open, gesture, app, on, skipAppWhenOpen, skipDrawerWhenOpen, waitBefore, waitAfterApp, desktopFirst, recenter, fan,
                    value, waitAfterRecenter, waitAfterShow, extraApps, enableAi3d, existingApp);
        }
        Rule withWaitAfterRecenter(int value) {
            return new Rule(open, gesture, app, on, skipAppWhenOpen, skipDrawerWhenOpen, waitBefore, waitAfterApp, desktopFirst, recenter, fan,
                    waitAfterDesktop, value, waitAfterShow, extraApps, enableAi3d, existingApp);
        }
        Rule withWaitAfterShow(int value) {
            return new Rule(open, gesture, app, on, skipAppWhenOpen, skipDrawerWhenOpen, waitBefore, waitAfterApp, desktopFirst, recenter, fan,
                    waitAfterDesktop, waitAfterRecenter, value, extraApps, enableAi3d, existingApp);
        }
        /** These actions without the Multi-window-only ones (Go to desktop first, Recenter view). */
        Rule forMode(int mode) {
            return mode == PerAppAutomationSettings.MULTI ? withBringForward(false) : withApps(app.isEmpty() ? List.of() : List.of(app)).withDesktopFirst(false).withRecenter(false)
                    .withWaitAfterDesktop(AutomationWait.NONE).withWaitAfterRecenter(AutomationWait.NONE);
        }
        /** This rule without the Multi-window-only actions, for comparing the two modes. */
        Rule withoutMultiOnly() { return forMode(PerAppAutomationSettings.SINGLE); }
        private Rule copy(int open, int gesture, String app, boolean on, boolean skipApp, boolean skipDrawer) {
            return new Rule(open, gesture, app, on, skipApp, skipDrawer, waitBefore, waitAfterApp, desktopFirst, recenter, fan,
                    waitAfterDesktop, waitAfterRecenter, waitAfterShow, extraApps, enableAi3d, skipApp && app.equals(this.app) ? existingApp : ExistingApp.LEAVE);
        }
    }

    /** A trigger's actions in Single-window and in Multi-window. */
    record Modes(Rule single, Rule multi) {
        Rule in(int mode) { return mode == PerAppAutomationSettings.MULTI ? multi : single; }
        Modes with(int mode, Rule rule) {
            Rule shared = rule.forMode(mode);
            // The on/off switch and fan mode are the trigger's own, so both modes keep the same ones.
            return mode == PerAppAutomationSettings.MULTI
                    ? new Modes(single.withOn(shared.on()).withFan(shared.fan()), shared)
                    : new Modes(shared, multi.withOn(shared.on()).withFan(shared.fan()));
        }
        boolean on() { return single.on(); }
        Modes withOn(boolean on) { return new Modes(single.withOn(on), multi.withOn(on)); }
        boolean configured() { return single.configured() || multi.configured(); }
        /** The two modes' actions differ (for the list's All tab). */
        boolean differ() {
            return !single.equals(multi.withoutMultiOnly()) || !multi.extraApps().isEmpty() || multi.desktopFirst() || multi.recenter();
        }
    }

    static final Rule DEFAULT = new Rule(NOTHING, PerAppAutomationSettings.UNCHANGED, "", true);
    static final Modes DEFAULT_MODES = new Modes(DEFAULT, DEFAULT);

    static boolean validOpen(int value) { return value >= NOTHING && value <= APP_DRAWER; }

    static boolean validGesture(int stored) {
        return stored == PerAppAutomationSettings.UNCHANGED
                || PerAppAutomationSettings.validGestureIndex(PerAppAutomationSettings.gestureIndex(stored));
    }

    static boolean validApp(String pkg) { return pkg != null && (pkg.isEmpty() || Ai3dRules.packageName(pkg)); }

    /** Display automations accept launcher apps and published shortcuts. */
    static boolean validTarget(String value) {
        if (value == null) return false;
        if (value.isEmpty()) return true;
        LaunchTarget target = LaunchTarget.parse(value);
        return target != null && target.kind != LaunchTarget.Kind.ACTIVITY
                && !BuildConfig.APPLICATION_ID.equals(target.packageName)
                && target.packageName.length() <= 255 && target.encode().equals(value);
    }

    static boolean shortcut(String value) {
        return value != null && value.startsWith(LaunchTarget.SHORTCUT_PREFIX);
    }

    static boolean validSelection(List<String> packages) {
        return validLaunchList(packages) && packages.stream().noneMatch(ConnectAutomation::shortcut);
    }

    static boolean validLaunchList(List<String> targets) {
        if (targets == null || targets.size() > MAX_APPS) return false;
        HashSet<String> seen = new HashSet<>();
        for (String value : targets) {
            if (!validTarget(value) || value.isEmpty()) return false;
            LaunchTarget target = LaunchTarget.parse(value);
            String identity = target.kind == LaunchTarget.Kind.APP ? value : target.packageName + ":" + target.name;
            if (!seen.add(identity)) return false;
        }
        return true;
    }

    static String extraAppKey(int index) {
        return Trigger.CONNECT.key("app_" + (index + 1), PerAppAutomationSettings.MULTI);
    }

    static boolean validWaits(Rule rule) {
        return AutomationWait.valid(rule.waitBefore()) && AutomationWait.valid(rule.waitAfterApp())
                && AutomationWait.valid(rule.waitAfterDesktop()) && AutomationWait.valid(rule.waitAfterRecenter())
                && AutomationWait.valid(rule.waitAfterShow());
    }

    /** Unchanged, or one of INAIR's fan modes (Default, Silent, Off). */
    static boolean validFan(int value) {
        return value == PerAppAutomationSettings.UNCHANGED || value >= 0 && value < InairSettings.FAN_LABELS.size();
    }

    /** "If it starts again before it's done": Let it finish (true) or Start over (false, the default). */
    static final String K_LET_FINISH = "let_finish";
    /** The connect automation's "Also run at Pod startup" (off by default). */
    static final String K_AT_BOOT = "at_boot";
    /** The Pod start (Settings.Global.BOOT_COUNT) Toolkit last let it run for; device-only, never backed up. */
    static final String BOOT_RUN_COUNT = "connect_boot_run_count";
    /** Toolkit only lets it run this soon after the Pod started (the helper checks the same). */
    static final long BOOT_RUN_WINDOW_MS = 600_000L;

    static boolean letFinish(Context context, Trigger trigger) {
        try {
            return preferences(context).getBoolean(trigger.key(K_LET_FINISH), false);
        } catch (RuntimeException damaged) {
            return false;
        }
    }

    /** Saved by the editor's Save, which then tells the helper. */
    static boolean setLetFinish(Context context, Trigger trigger, boolean letFinish) {
        return preferences(context).edit().putBoolean(trigger.key(K_LET_FINISH), letFinish).commit();
    }

    static boolean atBoot(Context context) {
        try {
            return preferences(context).getBoolean(Trigger.CONNECT.key(K_AT_BOOT), false);
        } catch (RuntimeException damaged) {
            return false;
        }
    }

    static boolean setAtBoot(Context context, boolean atBoot) {
        return preferences(context).edit().putBoolean(Trigger.CONNECT.key(K_AT_BOOT), atBoot).commit();
    }

    /**
     * "Also run at Pod startup": true once per Pod start, the first time Toolkit tells the helper after
     * the Pod started (so a helper restart or a Toolkit update later never runs it again). Off: always false.
     */
    static synchronized boolean takeBootRun(Context context) {
        if (!atBoot(context) || android.os.SystemClock.elapsedRealtime() >= BOOT_RUN_WINDOW_MS) return false;
        int boot = android.provider.Settings.Global.getInt(context.getContentResolver(),
                android.provider.Settings.Global.BOOT_COUNT, -1);
        if (boot < 0) return false;
        SharedPreferences p = preferences(context);
        if (p.getInt(BOOT_RUN_COUNT, -1) == boot) return false;
        return p.edit().putInt(BOOT_RUN_COUNT, boot).commit();
    }

    static final String DESKTOP_LABEL = "Switch to multi-window layout";
    static final String RECENTER_LABEL = "Recenter view";

    /**
     * Whether INAIR's focused display lets a display trigger run: INAIR Home, an app window, or the
     * physical external display itself (INAIR's renderer keeps focus there after a reconnect until a window is
     * clicked). Pure; the helper also waits for the 2D/3D choice and for no touch or popup.
     */
    static boolean focusReady(int id, String name, boolean presentation, boolean on, boolean off) {
        if (WidgetSetupPolicy.xrReady(id, name, on, off)) return true;
        String lower = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
        return id > 0 && presentation && on && !lower.isEmpty()
                && !lower.contains("vitual_display") && !lower.contains("virtual_display");
    }

    /** The connect trigger's Single-window actions (see {@link #modes}). */
    static Rule load(Context context) { return load(context, Trigger.CONNECT); }

    /** Single-window's actions; {@link #modes} has both. */
    static Rule load(Context context, Trigger trigger) {
        return load(context, trigger, PerAppAutomationSettings.SINGLE);
    }

    static Modes modes(Context context, Trigger trigger) {
        return new Modes(load(context, trigger, PerAppAutomationSettings.SINGLE),
                load(context, trigger, PerAppAutomationSettings.MULTI));
    }

    static Rule load(Context context, Trigger trigger, int mode) {
        SharedPreferences p = preferences(context);
        try {
            int open = p.getInt(trigger.key(K_OPEN, mode), NOTHING);
            int gesture = p.getInt(trigger.key(K_GESTURE, mode), PerAppAutomationSettings.UNCHANGED);
            String app = p.getString(trigger.key(K_APP, mode), "");
            int wait = p.getInt(trigger.key(K_WAIT, mode), AutomationWait.NONE);
            int afterApp = p.getInt(trigger.key(K_WAIT_APP, mode), AutomationWait.NONE);
            int afterShow = p.getInt(trigger.key(K_WAIT_SHOW, mode), AutomationWait.NONE);
            int fan = p.getInt(trigger.key(K_FAN), PerAppAutomationSettings.UNCHANGED);
            boolean multi = mode == PerAppAutomationSettings.MULTI;
            int afterDesktop = multi ? p.getInt(trigger.key(K_WAIT_DESKTOP), AutomationWait.NONE) : AutomationWait.NONE;
            int afterRecenter = multi ? p.getInt(trigger.key(K_WAIT_RECENTER), AutomationWait.NONE) : AutomationWait.NONE;
            boolean previousSkip = p.getBoolean(trigger.key(K_SKIP, mode), true);
            Rule loaded = new Rule(validOpen(open) ? open : NOTHING, validGesture(gesture) ? gesture
                    : PerAppAutomationSettings.UNCHANGED, validTarget(app) ? app : "", p.getBoolean(trigger.key(K_ON), true),
                    p.getBoolean(trigger.key(K_SKIP_APP, mode), previousSkip),
                    p.getBoolean(trigger.key(K_SKIP_DRAWER, mode), previousSkip),
                    AutomationWait.valid(wait) ? wait : AutomationWait.NONE,
                    AutomationWait.valid(afterApp) ? afterApp : AutomationWait.NONE,
                    multi && p.getBoolean(trigger.key(K_DESKTOP), false),
                    multi && p.getBoolean(trigger.key(K_RECENTER), false),
                    validFan(fan) ? fan : PerAppAutomationSettings.UNCHANGED,
                    AutomationWait.valid(afterDesktop) ? afterDesktop : AutomationWait.NONE,
                    AutomationWait.valid(afterRecenter) ? afterRecenter : AutomationWait.NONE,
                    AutomationWait.valid(afterShow) ? afterShow : AutomationWait.NONE);
            if (trigger == Trigger.MODE3D_START)
                loaded = loaded.withAi3d(p.getBoolean(trigger.key(K_AI3D, mode), false));
            if (!multi) {
                if (p.getBoolean(trigger.key(K_BRING_FORWARD, mode), false)) return loaded.withBringForward(true);
                return loaded.withExistingApp(!loaded.app().isEmpty() && loaded.app().equals(p.getString(trigger.key(K_CLOSE_OTHERS, mode), ""))
                        ? ExistingApp.CLOSE_OTHERS : ExistingApp.LEAVE);
            }
            if (trigger != Trigger.CONNECT || loaded.app().isEmpty()) return loaded;
            ArrayList<String> ordered = new ArrayList<>(List.of(loaded.app()));
            for (int i = 1; i < MAX_APPS; i++) {
                String pkg = p.getString(extraAppKey(i), "");
                if (!pkg.isEmpty() && validTarget(pkg) && !BuildConfig.APPLICATION_ID.equals(pkg)
                        && !ordered.contains(pkg)) ordered.add(pkg);
            }
            return loaded.withApps(ordered);
        } catch (RuntimeException damaged) {
            return DEFAULT;
        }
    }

    /** The same actions in both window modes (as before 945); Go to desktop first stays Multi-window's. */
    static boolean save(Context context, Rule rule) { return save(context, Trigger.CONNECT, rule); }

    static boolean save(Context context, Trigger trigger, Rule rule) {
        return save(context, trigger, new Modes(rule.forMode(PerAppAutomationSettings.SINGLE), rule));
    }

    /** Saves both modes and tells the helper; false (nothing changed) for an invalid rule or a failed write. */
    static boolean save(Context context, Trigger trigger, Modes modes) {
        if (!valid(trigger, modes)) return false;  // Before any storage is touched
        PerAppAutomationSettings.migrateWindowModes(context);
        SharedPreferences.Editor edit = preferences(context).edit();
        if (!put(edit, trigger, modes)) return false;
        boolean ok = edit.commit();
        if (ok) ControlOverlayService.pushWindowLayoutPolicy(context);
        return ok;
    }

    /** Whether both modes can be saved for {@code trigger}. */
    static boolean valid(Trigger trigger, Modes modes) {
        Rule[] rules = {modes.single().forMode(PerAppAutomationSettings.SINGLE), modes.multi()};
        if (!rules[1].extraApps().isEmpty() && (trigger != Trigger.CONNECT || rules[1].app().isEmpty()
                || !validLaunchList(rules[1].apps()))) return false;
        for (Rule rule : rules) {
            if (rule.enableAi3d() && (trigger != Trigger.MODE3D_START || rule.app().isEmpty()
                    || shortcut(rule.app()) || Ai3dRules.excluded(rule.app()) || !rule.extraApps().isEmpty())) return false;
            if (!validOpen(rule.open()) || !validGesture(rule.gesture()) || !validTarget(rule.app())
                    || !validWaits(rule) || !validFan(rule.fan())) return false;
        }
        return true;
    }

    /** Both modes into {@code edit}; false (nothing put) for an invalid rule. */
    static boolean put(SharedPreferences.Editor edit, Trigger trigger, Modes modes) {
        if (!valid(trigger, modes)) return false;
        Rule[] rules = {modes.single().forMode(PerAppAutomationSettings.SINGLE), modes.multi()};
        edit.putBoolean(trigger.key(K_ON), modes.on())
                .putBoolean(trigger.key(K_DESKTOP), rules[1].desktopFirst())
                .putBoolean(trigger.key(K_RECENTER), rules[1].recenter())
                .putInt(trigger.key(K_WAIT_DESKTOP), rules[1].waitAfterDesktop())
                .putInt(trigger.key(K_WAIT_RECENTER), rules[1].waitAfterRecenter())
                .putInt(trigger.key(K_FAN), rules[1].fan());
        int[] modeIds = {PerAppAutomationSettings.SINGLE, PerAppAutomationSettings.MULTI};
        for (int i = 0; i < 2; i++) {
            Rule rule = rules[i];
            int mode = modeIds[i];
            if (mode == PerAppAutomationSettings.SINGLE) {
                if (rule.existingApp() == ExistingApp.CLOSE_OTHERS) edit.putString(trigger.key(K_CLOSE_OTHERS, mode), rule.app());
                else edit.remove(trigger.key(K_CLOSE_OTHERS, mode));
                if (rule.bringForward()) edit.putBoolean(trigger.key(K_BRING_FORWARD, mode), true);
                else edit.remove(trigger.key(K_BRING_FORWARD, mode));
            }
            if (trigger == Trigger.MODE3D_START) {
                if (rule.enableAi3d()) edit.putBoolean(trigger.key(K_AI3D, mode), true);
                else edit.remove(trigger.key(K_AI3D, mode));
            }
            edit.putInt(trigger.key(K_OPEN, mode), rule.open()).putInt(trigger.key(K_GESTURE, mode), rule.gesture())
                    .putString(trigger.key(K_APP, mode), rule.app())
                    .putBoolean(trigger.key(K_SKIP, mode), rule.legacySkip())
                    .putBoolean(trigger.key(K_SKIP_APP, mode), rule.skipAppWhenOpen())
                    .putBoolean(trigger.key(K_SKIP_DRAWER, mode), rule.skipDrawerWhenOpen())
                    .putInt(trigger.key(K_WAIT, mode), rule.waitBefore())
                    .putInt(trigger.key(K_WAIT_APP, mode), rule.waitAfterApp())
                    .putInt(trigger.key(K_WAIT_SHOW, mode), rule.waitAfterShow())
                    .remove(trigger.key(K_WAIT_GESTURE, mode));
        }
        if (trigger == Trigger.CONNECT) {
            List<String> apps = rules[1].apps();
            for (int i = 1; i < MAX_APPS; i++) {
                if (i < apps.size()) edit.putString(extraAppKey(i), apps.get(i));
                else edit.remove(extraAppKey(i));
            }
        }
        return true;
    }

    // ---- A display card in one write ----

    /**
     * One tab of a display card as the editor found it ({@code before}) and as it saves it ({@code after}): its
     * actions, name, "If it starts again" choice, and (the Connects tab only) "Also run at Pod startup".
     */
    record TabSave(Trigger trigger, Modes before, Modes after, String nameBefore, String nameAfter,
                   boolean finishBefore, boolean finishAfter, boolean bootBefore, boolean bootAfter) {
        boolean dirty() {
            return !after.equals(before) || !nameAfter.equals(nameBefore) || finishAfter != finishBefore
                    || trigger == Trigger.CONNECT && bootAfter != bootBefore;
        }
    }

    static final int SAVED = 0, CHANGED_ELSEWHERE = 1, NOT_SAVED = 2;

    /**
     * Saves a card's changed tabs (and the External display card's Disconnects tab when {@code disconnectAfter} differs)
     * in one write, then tells the helper once. Nothing is written when one of them changed in storage since the editor
     * opened; a failed write puts everything back (in one write too).
     */
    static synchronized int saveCard(Context context, List<TabSave> tabs, DisconnectAutomation.Rule disconnectBefore,
            DisconnectAutomation.Rule disconnectAfter) {
        boolean disconnect = disconnectBefore != null && disconnectAfter != null
                && !disconnectAfter.withoutUnusedWaits().equals(disconnectBefore.withoutUnusedWaits());
        List<TabSave> dirty = new ArrayList<>();
        for (TabSave tab : tabs) if (tab.dirty()) dirty.add(tab);
        if (dirty.isEmpty() && !disconnect) return SAVED;
        for (TabSave tab : dirty)
            if (!modes(context, tab.trigger()).equals(tab.before())
                    || !AutomationNames.get(context, tab.trigger().resultKey).equals(tab.nameBefore())
                    || letFinish(context, tab.trigger()) != tab.finishBefore()
                    || tab.trigger() == Trigger.CONNECT && atBoot(context) != tab.bootBefore()) return CHANGED_ELSEWHERE;
        if (disconnect && !DisconnectAutomation.load(context).withoutUnusedWaits()
                .equals(disconnectBefore.withoutUnusedWaits())) return CHANGED_ELSEWHERE;
        SharedPreferences.Editor edit = preferences(context).edit(), undo = preferences(context).edit();
        for (TabSave tab : dirty)
            if (!putTab(edit, tab.trigger(), tab.after(), tab.nameAfter(), tab.finishAfter(), tab.bootAfter())
                    || !putTab(undo, tab.trigger(), tab.before(), tab.nameBefore(), tab.finishBefore(), tab.bootBefore()))
                return NOT_SAVED;
        if (disconnect && (!DisconnectAutomation.put(edit, disconnectAfter)
                || !DisconnectAutomation.put(undo, disconnectBefore))) return NOT_SAVED;
        return commitOrUndo(context, edit, undo) ? SAVED : NOT_SAVED;
    }

    /** Every tab of a card on or off (the card's switch, also tabs with nothing set), in one write. */
    static synchronized boolean setCardOn(Context context, List<Trigger> triggers, boolean disconnectToo, boolean on) {
        SharedPreferences.Editor edit = preferences(context).edit(), undo = preferences(context).edit();
        for (Trigger trigger : triggers) {
            Modes now = modes(context, trigger);
            if (!put(edit, trigger, now.withOn(on)) || !put(undo, trigger, now)) return false;
        }
        if (disconnectToo) {
            DisconnectAutomation.Rule now = DisconnectAutomation.load(context);
            if (!DisconnectAutomation.put(edit, now.withOn(on)) || !DisconnectAutomation.put(undo, now)) return false;
        }
        return commitOrUndo(context, edit, undo);
    }

    /** Clear actions on a card: every tab's actions and names go (each tab's on/off stays), in one write. */
    static synchronized boolean clearCard(Context context, List<Trigger> triggers, boolean disconnectToo) {
        SharedPreferences.Editor edit = preferences(context).edit(), undo = preferences(context).edit();
        for (Trigger trigger : triggers) {
            Modes now = modes(context, trigger);
            if (!put(edit, trigger, DEFAULT_MODES.withOn(now.on())) || !put(undo, trigger, now)) return false;
            AutomationNames.put(edit, trigger, "");
            AutomationNames.put(undo, trigger, AutomationNames.get(context, trigger.resultKey));
        }
        if (disconnectToo) {
            DisconnectAutomation.Rule now = DisconnectAutomation.load(context);
            if (!DisconnectAutomation.put(edit, DisconnectAutomation.DEFAULT.withOn(now.on()))
                    || !DisconnectAutomation.put(undo, now)) return false;
        }
        return commitOrUndo(context, edit, undo);
    }

    private static boolean putTab(SharedPreferences.Editor edit, Trigger trigger, Modes modes, String name,
            boolean letFinish, boolean atBoot) {
        if (!put(edit, trigger, modes)) return false;
        edit.putBoolean(trigger.key(K_LET_FINISH), letFinish);
        if (trigger == Trigger.CONNECT) edit.putBoolean(Trigger.CONNECT.key(K_AT_BOOT), atBoot);
        AutomationNames.put(edit, trigger, name);
        return true;
    }

    /**
     * Commits {@code edit} and tells the helper. A failed commit can leave the new values in memory, so {@code undo}
     * (the same keys as they were) is committed then; the helper hears what is held after a failed undo.
     */
    private static boolean commitOrUndo(Context context, SharedPreferences.Editor edit, SharedPreferences.Editor undo) {
        if (edit.commit()) {
            ControlOverlayService.pushWindowLayoutPolicy(context);
            return true;
        }
        if (!undo.commit()) ControlOverlayService.pushWindowLayoutPolicy(context);
        return false;
    }

    // ---- An editor's draft in its saved page state ----

    private static final int DRAFT_FIELDS = 15;

    /** A rule for an editor's saved page state: its numbers and switches, then its apps. */
    static ArrayList<String> draftFields(Rule rule) {
        ArrayList<String> out = new ArrayList<>(List.of(String.valueOf(rule.open()), String.valueOf(rule.gesture()),
                flag(rule.on()), flag(rule.skipAppWhenOpen()), flag(rule.skipDrawerWhenOpen()),
                String.valueOf(rule.waitBefore()), String.valueOf(rule.waitAfterApp()), flag(rule.desktopFirst()),
                flag(rule.recenter()), String.valueOf(rule.fan()), String.valueOf(rule.waitAfterDesktop()),
                String.valueOf(rule.waitAfterRecenter()), String.valueOf(rule.waitAfterShow()), flag(rule.enableAi3d()),
                rule.existingApp().name()));
        out.addAll(rule.apps());
        return out;
    }

    /** {@link #draftFields} back, or null when they aren't a valid rule. */
    static Rule fromDraftFields(List<String> fields) {
        try {
            if (fields == null || fields.size() < DRAFT_FIELDS || fields.size() > DRAFT_FIELDS + MAX_APPS) return null;
            for (int i : new int[]{2, 3, 4, 7, 8, 13})
                if (!"0".equals(fields.get(i)) && !"1".equals(fields.get(i))) return null;
            List<String> apps = List.copyOf(fields.subList(DRAFT_FIELDS, fields.size()));
            if (!apps.isEmpty() && !validLaunchList(apps)) return null;
            Rule rule = new Rule(Integer.parseInt(fields.get(0)), Integer.parseInt(fields.get(1)),
                    apps.isEmpty() ? "" : apps.get(0), "1".equals(fields.get(2)), "1".equals(fields.get(3)),
                    "1".equals(fields.get(4)), Integer.parseInt(fields.get(5)), Integer.parseInt(fields.get(6)),
                    "1".equals(fields.get(7)), "1".equals(fields.get(8)), Integer.parseInt(fields.get(9)),
                    Integer.parseInt(fields.get(10)), Integer.parseInt(fields.get(11)), Integer.parseInt(fields.get(12)),
                    apps.isEmpty() ? List.of() : apps.subList(1, apps.size()), "1".equals(fields.get(13)),
                    ExistingApp.valueOf(fields.get(14)));
            return validOpen(rule.open()) && validGesture(rule.gesture()) && validTarget(rule.app())
                    && validWaits(rule) && validFan(rule.fan()) ? rule : null;
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    private static String flag(boolean value) { return value ? "1" : "0"; }

    /** A trigger with actions in either window mode. */
    static boolean configured(Context context, Trigger trigger) {
        return modes(context, trigger).configured();
    }

    /**
     * Once (PerAppAutomationSettings.migrateWindowModes), each trigger's actions move to the window modes its
     * condition named: the connect trigger (no condition) and a 3D trigger set for both modes to both, one set for
     * one mode to that mode only. The condition itself is removed.
     */
    static void migrateWindowModes(SharedPreferences p, SharedPreferences.Editor edit) {
        for (Trigger trigger : Trigger.values()) {
            int scope = trigger.scoped() ? p.getInt(trigger.key(K_SCOPE), PerAppAutomationSettings.BOTH)
                    : PerAppAutomationSettings.BOTH;
            for (String suffix : MODE_SUFFIXES) {
                // Typed reads of these keys only: settings code never reads a whole store (SettingsBackup's rule).
                String single = trigger.key(suffix), multi = trigger.key(suffix, PerAppAutomationSettings.MULTI);
                if (!p.contains(single) || scope == PerAppAutomationSettings.SINGLE) edit.remove(multi);
                else if (K_APP.equals(suffix)) edit.putString(multi, p.getString(single, ""));
                else if (K_SKIP.equals(suffix) || K_SKIP_APP.equals(suffix) || K_SKIP_DRAWER.equals(suffix)) edit.putBoolean(multi, p.getBoolean(single, true));
                else edit.putInt(multi, p.getInt(single, 0));
                if (scope == PerAppAutomationSettings.MULTI) edit.remove(single);
            }
            // Go to desktop first only acts in Multi-window: a trigger that ran in Single-window only never used it.
            if (scope == PerAppAutomationSettings.SINGLE) edit.remove(trigger.key(K_DESKTOP));
            edit.remove(trigger.key(K_SCOPE));
        }
    }

    /**
     * Once (PerAppAutomationSettings.migrateWindowModes), the wait between gesture mode and the next action folds
     * into "wait before running": gesture mode now runs last, and this way the app still opens when it did.
     */
    static void migrateRunOrder(SharedPreferences p, SharedPreferences.Editor edit) {
        int[] modes = {PerAppAutomationSettings.SINGLE, PerAppAutomationSettings.MULTI};
        for (Trigger trigger : Trigger.values()) {
            for (int mode : modes) {
                String old = trigger.key(K_WAIT_GESTURE, mode);
                if (!p.contains(old)) continue;
                int gap = p.getInt(old, AutomationWait.NONE), before = p.getInt(trigger.key(K_WAIT, mode), 0);
                if (AutomationWait.valid(gap) && gap > 0 && AutomationWait.valid(before))
                    edit.putInt(trigger.key(K_WAIT, mode), Math.min(AutomationWait.MAX_SECONDS, before + gap));
                edit.remove(old);
            }
        }
    }

    /**
     * In run order: "Wait: 5 s · App: Notes · Show: Window Controls · Gesture: Trackpad · Fan: Default", or null when
     * nothing is set. The order the actions run in (gesture mode, then fan mode, last).
     * The Window Controls / App Drawer row is "Show" (it was "Open", which read like "Open an app").
     */
    static String summary(Rule rule, java.util.function.Function<String, String> appName) {
        java.util.List<String> parts = new java.util.ArrayList<>();
        if (rule.configured() && rule.waitBefore() != AutomationWait.NONE)
            parts.add("Wait: " + AutomationWait.shortLabel(rule.waitBefore()));
        if (rule.desktopFirst()) parts.add(DESKTOP_LABEL);
        if (rule.gapAfterDesktop() && rule.waitAfterDesktop() != AutomationWait.NONE)
            parts.add("Wait: " + AutomationWait.shortLabel(rule.waitAfterDesktop()));
        for (String pkg : rule.apps()) parts.add("App: " + appName.apply(pkg));
        if (rule.enableAi3d()) parts.add("Enable AI 3D after the app opens");
        if (rule.gapAfterApp() && rule.waitAfterApp() != AutomationWait.NONE)
            parts.add("Wait: " + AutomationWait.shortLabel(rule.waitAfterApp()));
        if (rule.recenter()) parts.add(RECENTER_LABEL);
        if (rule.gapAfterRecenter() && rule.waitAfterRecenter() != AutomationWait.NONE)
            parts.add("Wait: " + AutomationWait.shortLabel(rule.waitAfterRecenter()));
        if (rule.open() != NOTHING) parts.add("Show: " + OPEN_LABELS[rule.open()]);
        if (rule.gapAfterShow() && rule.waitAfterShow() != AutomationWait.NONE)
            parts.add("Wait: " + AutomationWait.shortLabel(rule.waitAfterShow()));
        if (rule.gestureSet()) parts.add("Gesture: " + PerAppAutomationsActivity.gestureLabel(rule.gesture()));
        if (rule.fanSet()) parts.add("Fan: " + InairSettings.FAN_LABELS.get(rule.fan()));
        return parts.isEmpty() ? null : String.join(" · ", parts);
    }

    private static SharedPreferences preferences(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
        AutomationWait.migrate(prefs);  // 936's waits to seconds, once
        PerAppAutomationSettings.migrateWindowModes(context);  // The per-mode keys, once
        return prefs;
    }

    private ConnectAutomation() {}
}
