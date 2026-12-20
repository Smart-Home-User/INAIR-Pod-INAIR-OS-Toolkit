package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Single-window and Multi-window each have their own automation actions. Saved rules from before 945
 * move to the window modes they applied in; the list has All / Single-window / Multi-window tabs and the editors have
 * Single-window / Multi-window tabs with "Copy from"; the helper picks each mode's rules.
 */
final class Tabs945Fixture {
    private static final char NBSP = (char) 0xa0;
    private static final String SEP = "\u001f";
    private static final String SINGLE_APP = "com.android.settings", MULTI_APP = "com.android.chrome";
    private static final int S = PerAppAutomationSettings.SINGLE, M = PerAppAutomationSettings.MULTI;
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Tabs945Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Tabs945Fixture fixture = new Tabs945Fixture(inst);
        fixture.migration();
        fixture.model();
        fixture.helper();
        Saved saved = fixture.save();
        try {
            fixture.listTabs();
            fixture.editorTabs();
            fixture.triggerTabs();
        } finally {
            fixture.restore(saved);
        }
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // ---- The one-time conversion of rules saved before 945 (in stores of their own) ----

    private void migration() {
        Context isolated = new ContextWrapper(context) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences("qa945_" + name, mode);
            }
            @Override public Context getApplicationContext() { return this; }
        };
        String[] stores = {PerAppAutomationSettings.STORE, Ai3dSettings.STORE, "inair_os_toolkit"};
        for (String store : stores) isolated.getSharedPreferences(store, Context.MODE_PRIVATE).edit().clear().commit();
        String both = "qa.both.app", single = "qa.single.app", multi = "qa.multi.app";
        check(AppPreferences.saveWindowLayoutConfiguration(isolated, AppPreferences.WindowLayout.FOLLOW, Map.of(
                both, AppPreferences.WindowLayout.LANDSCAPE, single, AppPreferences.WindowLayout.PORTRAIT,
                multi, AppPreferences.WindowLayout.WIDE, context.getPackageName(), AppPreferences.WindowLayout.LANDSCAPE)),
                "Seed 944 layouts");
        SharedPreferences rules = isolated.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
        SharedPreferences ai = isolated.getSharedPreferences(Ai3dSettings.STORE, Context.MODE_PRIVATE);
        ConnectAutomation.Trigger connect = ConnectAutomation.Trigger.CONNECT, start = ConnectAutomation.Trigger.MODE3D_START,
                end = ConnectAutomation.Trigger.MODE3D_END;
        check(rules.edit()
                .putStringSet(PerAppAutomationSettings.LAYOUT_SCOPE, Set.of(single + SEP + S, multi + SEP + M))
                .putStringSet(PerAppAutomationSettings.GESTURE, Set.of(both + SEP + "3"))
                .putStringSet(PerAppAutomationSettings.WAIT_GESTURE, Set.of(both + SEP + "4"))
                .putInt(connect.key(ConnectAutomation.K_OPEN), ConnectAutomation.APP_DRAWER)
                .putBoolean(connect.key(ConnectAutomation.K_DESKTOP), true)
                .putInt(start.key(ConnectAutomation.K_OPEN), ConnectAutomation.WINDOW_CONTROLS)
                .putInt(start.key(ConnectAutomation.K_SCOPE), M)
                .putInt(end.key(ConnectAutomation.K_GESTURE), 2)
                .putInt(end.key(ConnectAutomation.K_SCOPE), S).commit(), "Seed 944 rules and display automations");
        check(ai.edit().putStringSet(Ai3dSettings.KEY, Ai3dRules.encode(Map.of(both, Ai3dRules.ENABLE, single, Ai3dRules.DISABLE,
                        multi, Ai3dRules.ENABLE)))
                .putStringSet(Ai3dSettings.KEY_APP_SCOPES, Set.of(both + SEP + Ai3dWindowScope.BOTH,
                        multi + SEP + Ai3dWindowScope.MULTI))
                .putInt(Ai3dSettings.KEY_WINDOW_SCOPE, Ai3dWindowScope.SINGLE).commit(),
                "Seed 944 AI 3D rules (one using the Single-window default)");
        Map<String, PerAppAutomationSettings.Rule> loaded = PerAppAutomationSettings.load(isolated);
        PerAppAutomationSettings.Rule a = loaded.get(both), b = loaded.get(single), c = loaded.get(multi),
                own = loaded.get(context.getPackageName());
        check(a.layout() == AppPreferences.WindowLayout.LANDSCAPE && a.layoutMulti() == AppPreferences.WindowLayout.LANDSCAPE,
                "A layout for both window modes is on both tabs");
        check(b.layout() == AppPreferences.WindowLayout.PORTRAIT && b.layoutMulti() == AppPreferences.WindowLayout.DEFAULT,
                "A Single-window layout stays on the Single-window tab");
        check(c.layout() == AppPreferences.WindowLayout.DEFAULT && c.layoutMulti() == AppPreferences.WindowLayout.WIDE,
                "A Multi-window layout moves to the Multi-window tab");
        check(own.layout() == AppPreferences.WindowLayout.LANDSCAPE && own.layoutMulti() == AppPreferences.WindowLayout.LANDSCAPE,
                "Toolkit's own layout is one for both modes");
        check(a.ai3d() == Ai3dRules.ENABLE && a.ai3dMulti() == Ai3dRules.ENABLE, "AI 3D for both modes is on both tabs");
        check(b.ai3d() == Ai3dRules.DISABLE && b.ai3dMulti() == Ai3dRules.UNCHANGED,
                "AI 3D using the default (Single-window) is on the Single-window tab");
        check(c.ai3d() == Ai3dRules.UNCHANGED && c.ai3dMulti() == Ai3dRules.ENABLE, "Multi-window AI 3D moves");
        check(a.gesture() == 3 && a.gestureMulti() == 3 && a.waitGesture() == 4 && a.waitGestureMulti() == 4,
                "A gesture rule (and its wait) is on both tabs");
        ConnectAutomation.Modes connectModes = ConnectAutomation.modes(isolated, connect);
        ConnectAutomation.Modes startModes = ConnectAutomation.modes(isolated, start);
        ConnectAutomation.Modes endModes = ConnectAutomation.modes(isolated, end);
        check(connectModes.single().open() == ConnectAutomation.APP_DRAWER && connectModes.multi().open() == ConnectAutomation.APP_DRAWER
                        && !connectModes.single().desktopFirst() && connectModes.multi().desktopFirst(),
                "The connect automation is on both tabs; Go to desktop first on Multi-window");
        check(!startModes.single().configured() && startModes.multi().open() == ConnectAutomation.WINDOW_CONTROLS,
                "A 3D automation for Multi-window moves to that tab");
        check(endModes.single().gesture() == 2 && !endModes.multi().configured(),
                "A 3D automation for Single-window stays on that tab");
        check(!rules.contains(PerAppAutomationSettings.LAYOUT_SCOPE) && !ai.contains(Ai3dSettings.KEY_APP_SCOPES)
                        && !ai.contains(Ai3dSettings.KEY_WINDOW_SCOPE) && !rules.contains(start.key(ConnectAutomation.K_SCOPE))
                        && rules.getBoolean(PerAppAutomationSettings.MODES_MIGRATED, false),
                "The old window-mode settings are gone afterwards");
        Map<String, ?> before = new HashMap<>(rules.getAll());
        PerAppAutomationSettings.migrateWindowModes(isolated);
        check(before.equals(rules.getAll()) && PerAppAutomationSettings.load(isolated).equals(loaded),
                "Converting runs once");
        for (String store : stores) isolated.getSharedPreferences(store, Context.MODE_PRIVATE).edit().clear().commit();
    }

    // ---- The rule model ----

    private void model() {
        PerAppAutomationSettings.Rule rule = PerAppAutomationSettings.DEFAULT
                .withLayout(S, AppPreferences.WindowLayout.PORTRAIT).withAi3d(M, Ai3dRules.ENABLE).withGesture(M, 3)
                .withPosition(WindowPositionRules.CENTER).withOpen(PerAppAutomationSettings.OPEN_FULLSCREEN);
        check(rule.configuredIn(S) && rule.configuredIn(M) && rule.modesDiffer(), "Each mode keeps its own actions");
        check(!PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER).configuredIn(S)
                        && PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER).configuredIn(M),
                "Window position is a Multi-window action");
        check(PerAppAutomationSettings.DEFAULT.withFan(1).configuredIn(S) && PerAppAutomationSettings.DEFAULT.withFan(1).configuredIn(M),
                "Fan mode is the same in both modes");
        PerAppAutomationSettings.Rule copied = rule.copyMode(S, M);
        check(copied.layoutMulti() == AppPreferences.WindowLayout.PORTRAIT && copied.ai3dMulti() == Ai3dRules.UNCHANGED
                        && copied.gestureMulti() == PerAppAutomationSettings.UNCHANGED
                        && copied.position() == WindowPositionRules.CENTER
                        && copied.open() == PerAppAutomationSettings.OPEN_FULLSCREEN,
                "Copy from Single-window replaces layout, AI 3D and gesture mode only");
        String singleTab = PerAppAutomationsActivity.summary(SINGLE_APP, rule, false, PerAppAutomationsActivity.TAB_SINGLE);
        String multiTab = PerAppAutomationsActivity.summary(SINGLE_APP, rule, false, PerAppAutomationsActivity.TAB_MULTI);
        String all = PerAppAutomationsActivity.summary(SINGLE_APP, rule, false, PerAppAutomationsActivity.TAB_ALL);
        check("Portrait".equals(singleTab), "The Single-window card shows that mode's actions: " + singleTab);
        check(multiTab.startsWith("Center & recenter view · On open: Fullscreen · AI 3D: On · Gesture:"),
                "The Multi-window card shows that mode's actions: " + multiTab);
        check(all.startsWith("Single-window: Portrait · Multi-window: Center & recenter view, fullscreen on open, AI 3D on, Gesture:"),
                "All shows each mode's own actions briefly: " + all);
        PerAppAutomationSettings.Rule same = PerAppAutomationSettings.DEFAULT.withLayout(S, AppPreferences.WindowLayout.WIDE)
                .withLayout(M, AppPreferences.WindowLayout.WIDE).withPosition(WindowPositionRules.TOP_CENTER);
        String sameAll = PerAppAutomationsActivity.summary(SINGLE_APP, same, false, PerAppAutomationsActivity.TAB_ALL);
        check(sameAll.startsWith(AppPreferences.WindowLayout.WIDE.label) && sameAll.contains("Multi-window: "),
                "All leads with what both modes do: " + sameAll);
        ConnectAutomation.Modes modes = ConnectAutomation.DEFAULT_MODES.with(M,
                ConnectAutomation.DEFAULT.withOpen(ConnectAutomation.WINDOW_CONTROLS).withDesktopFirst(true));
        check(!modes.single().configured() && modes.multi().desktopFirst() && modes.differ(), "A trigger's tabs differ");
        check(!ConnectAutomation.DEFAULT_MODES.with(S, ConnectAutomation.DEFAULT.withDesktopFirst(true)).single().desktopFirst(),
                "Go to desktop first never goes on the Single-window tab");
        check(!modes.withOn(false).single().on() && !modes.withOn(false).multi().on(), "The switch is shared");
    }

    // ---- The helper picks each mode's layout ----

    private void helper() throws Exception {
        Map<String, Integer> single = Map.of("qa.a", 1, "qa.b", 0, "qa.c", 2), multi = Map.of("qa.a", 1, "qa.c", 0, "qa.d", 2);
        Map<String, Integer> scopes = PrivilegedUserService.layoutScopes(single, multi);
        check(!scopes.containsKey("qa.a") && scopes.get("qa.b") == PerAppAutomationSettings.SINGLE
                        && scopes.get("qa.c") == PrivilegedUserService.PER_MODE && scopes.get("qa.d") == PerAppAutomationSettings.MULTI,
                "The helper knows which apps need the window mode: " + scopes);
        PrivilegedUserService helper = new PrivilegedUserService(null);
        @SuppressWarnings("unchecked") Map<String, Integer> singleMap = (Map<String, Integer>) field(helper, "appWindowLayouts");
        @SuppressWarnings("unchecked") Map<String, Integer> multiMap = (Map<String, Integer>) field(helper, "appWindowLayoutsMulti");
        singleMap.putAll(single);
        multiMap.putAll(multi);
        java.lang.reflect.Method rule = PrivilegedUserService.class.getDeclaredMethod("layoutRule", String.class, int.class);
        rule.setAccessible(true);
        check(Integer.valueOf(2).equals(rule.invoke(helper, "qa.c", ExternalShortcutPolicy.SINGLE))
                        && Integer.valueOf(0).equals(rule.invoke(helper, "qa.c", ExternalShortcutPolicy.MULTI))
                        && rule.invoke(helper, "qa.c", ExternalShortcutPolicy.UNKNOWN) == null,
                "Each window mode gets its own layout; an unknown mode none that differs");
        check(Integer.valueOf(1).equals(rule.invoke(helper, "qa.a", ExternalShortcutPolicy.UNKNOWN))
                        && rule.invoke(helper, "qa.b", ExternalShortcutPolicy.MULTI) == null
                        && rule.invoke(helper, "qa.d", ExternalShortcutPolicy.SINGLE) == null,
                "A layout for both modes applies anyway; one for the other mode doesn't");
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    // ---- The list's tabs ----

    private void listTabs() throws Exception {
        clearTriggers();
        PerAppAutomationSettings.Rule singleRule = PerAppAutomationSettings.DEFAULT
                .withLayout(S, AppPreferences.WindowLayout.PORTRAIT);
        PerAppAutomationSettings.Rule multiRule = PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER);
        check(PerAppAutomationSettings.save(context, SINGLE_APP, current(SINGLE_APP), singleRule)
                && PerAppAutomationSettings.save(context, MULTI_APP, current(MULTI_APP), multiRule), "Seed one rule per mode");
        check(ConnectAutomation.save(context, ConnectAutomation.Trigger.MODE3D_START, ConnectAutomation.DEFAULT_MODES
                .with(M, ConnectAutomation.DEFAULT.withOpen(ConnectAutomation.APP_DRAWER))), "Seed a Multi-window 3D automation");
        Activity page = open(new Intent(context, PerAppAutomationsActivity.class));
        try {
            View decor = page.getWindow().getDecorView();
            String[] state = new String[6];
            inst.runOnMainSync(() -> {
                View tabs = decor.findViewWithTag("automation-list-tabs");
                View add = decor.findViewWithTag("automation-manage-defaults");
                state[0] = tabs != null && tabs.isShown() ? "shown" : "missing";
                state[1] = tabs != null && add != null && screenY(add) < screenY(tabs) ? "below" : "above";
                state[2] = visibleCards(decor);
            });
            check("shown".equals(state[0]), "The list has its window-mode tabs");
            check("below".equals(state[1]), "The tabs sit under the count / Add automation / Manage defaults row");
            check(state[2].contains(SINGLE_APP) && state[2].contains(MULTI_APP), "All lists both rules: " + state[2]);
            capture("tabs-945-list");
            tap(decor, "automation-tab-single");
            inst.runOnMainSync(() -> {
                state[3] = visibleCards(decor);
                View card = decor.findViewWithTag("automation-mode3d-start-card");
                state[4] = card != null && card.getAlpha() < 0.9f && hasText(card, "Set for Multi-window only") ? "dim" : "plain";
                state[5] = text(decor.findViewWithTag("automation-tab-single"));
            });
            check(state[3].contains(SINGLE_APP) && !state[3].contains(MULTI_APP),
                    "The Single-window tab lists only rules with Single-window actions: " + state[3]);
            String[] dim = new String[1];
            inst.runOnMainSync(() -> dim[0] = dimCards(decor));
            check(dim[0].contains(MULTI_APP) && !dim[0].contains(SINGLE_APP),
                    "947: a rule set only for Multi-window shows dimmed on the Single-window tab: " + dim[0]);
            check("dim".equals(state[4]), "A display automation set only for the other mode is dimmed and says so");
            capture("tabs-945-single");
            tap(decor, "automation-tab-multi");
            inst.runOnMainSync(() -> state[3] = visibleCards(decor));
            check(state[3].contains(MULTI_APP) && !state[3].contains(SINGLE_APP),
                    "The Multi-window tab lists only rules with Multi-window actions: " + state[3]);
            // The editor opens on the tab you came from.
            inst.runOnMainSync(() -> invokeSwitch(page, MULTI_APP));
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                View multiTab = decor.findViewWithTag("automation-edit-multi");
                state[0] = multiTab != null && multiTab.isSelected() ? "multi" : "other";
                state[1] = decor.findViewWithTag("automation-position-value") != null
                        && decor.findViewWithTag("automation-position-value").isShown() ? "position" : "none";
            });
            check("multi".equals(state[0]), "From the Multi-window tab the editor opens on Multi-window");
            check("position".equals(state[1]), "Window position is on the Multi-window tab");
            // From All, a rule with actions in one window mode only opens on that mode's tab.
            inst.runOnMainSync(page::onBackPressed);
            inst.waitForIdleSync();
            tap(decor, "automation-tab-all");
            inst.runOnMainSync(() -> invokeSwitch(page, MULTI_APP));
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                View multiTab = decor.findViewWithTag("automation-edit-multi");
                state[0] = multiTab != null && multiTab.isSelected() ? "multi" : "other";
            });
            check("multi".equals(state[0]), "From All, a Multi-window-only rule opens on the Multi-window tab");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- The app editor's tabs ----

    private void editorTabs() throws Exception {
        Activity page = open(PerAppAutomationsActivity.forApp(context, SINGLE_APP, null));
        try {
            View decor = page.getWindow().getDecorView();
            String[] state = new String[6];
            tap(decor, "automation-edit-single");
            inst.runOnMainSync(() -> {
                state[0] = decor.findViewWithTag("automation-position-value") == null ? "no-position" : "position";
                state[1] = decor.findViewWithTag("automation-open-value") == null ? "no-open" : "open";
                state[2] = String.valueOf(text(decor.findViewWithTag("automation-gesture-condition")));
                state[3] = decor.findViewWithTag("automation-copy-mode") == null ? "no-copy" : "copy";
                state[4] = decor.findViewWithTag("automation-layout-scope") == null
                        && decor.findViewWithTag("automation-ai3d-scope") == null ? "no-scope" : "scope";
            });
            check("no-position".equals(state[0]) && "no-open".equals(state[1]),
                    "The Single-window tab has no window position or when-it-opens actions");
            check("While focused".equals(state[2]), "Single-window gesture mode applies while focused: " + state[2]);
            check("no-copy".equals(state[3]), "Nothing to copy while Multi-window has no layout, AI 3D or gesture mode");
            check("no-scope".equals(state[4]), "The window-mode dropdowns are gone");
            float[] plain = new float[1];
            inst.runOnMainSync(() -> plain[0] = textTop(firstActionText(decor)) - bottom(decor.findViewWithTag("automation-editor-tabs")));
            capture("tabs-945-editor-single");
            tap(decor, "automation-edit-multi");
            inst.runOnMainSync(() -> {
                state[0] = decor.findViewWithTag("automation-position-value") == null ? "no-position" : "position";
                state[1] = decor.findViewWithTag("automation-open-value") == null ? "no-open" : "open";
                state[2] = String.valueOf(text(decor.findViewWithTag("automation-gesture-condition")));
                View copy = decor.findViewWithTag("automation-copy-mode");
                state[3] = copy != null && copy.isShown() ? text(copy) : "none";
            });
            check("position".equals(state[0]) && "open".equals(state[1]),
                    "The Multi-window tab has window position and when-it-opens actions");
            check("While fullscreen".equals(state[2]), "Multi-window gesture mode applies while fullscreen: " + state[2]);
            check(state[3].startsWith("Copy from Single-window"), "Copy from Single-window is offered: " + state[3]);
            // Centred under the tabs, with the gap under it no bigger than the tabs' own gap.
            float density = context.getResources().getDisplayMetrics().density;
            float[] g = new float[6];
            inst.runOnMainSync(() -> {
                View tabs = decor.findViewWithTag("automation-editor-tabs");
                TextView link = (TextView) decor.findViewWithTag("automation-copy-mode");
                int[] t = new int[2], l = new int[2];
                tabs.getLocationOnScreen(t);
                link.getLocationOnScreen(l);
                g[0] = (l[0] + link.getWidth() / 2f) - (t[0] + tabs.getWidth() / 2f);
                g[1] = textTop(link) - bottom(tabs);
                g[2] = textTop(firstActionText(decor)) - textBottom(link);
                g[3] = l[0] + link.getWidth() / 2f;
                g[4] = l[1] + link.getHeight() - 4f * density;  // inside the part that overlaps the first action row
                g[5] = link.getHeight();
            });
            check(Math.abs(g[0]) <= 3f, "966: Copy from is centred under the tabs: off by " + g[0]);
            check(g[2] <= plain[0] + 6f * density, "966: the gap under Copy from is no bigger than the tabs' own gap: "
                    + g[2] + " vs " + plain[0]);
            check(g[2] >= g[1] - 2f * density, "966: ...and not smaller than the gap above it: " + g[2] + " vs " + g[1]);
            check(g[5] >= 40f * density - 1f, "966: its touch area stays 40 dp: " + g[5]);
            capture("tabs-945-editor-multi");
            // A real tap in the overlap reaches the link (its dialog opens), not the first action row.
            long down = android.os.SystemClock.uptimeMillis();
            inst.sendPointerSync(android.view.MotionEvent.obtain(down, down, android.view.MotionEvent.ACTION_DOWN, g[3], g[4], 0));
            inst.sendPointerSync(android.view.MotionEvent.obtain(down, down + 60, android.view.MotionEvent.ACTION_UP, g[3], g[4], 0));
            inst.waitForIdleSync();
            boolean[] opened = new boolean[1];
            inst.runOnMainSync(() -> opened[0] = findButton(page, "Copy") != null);
            check(opened[0], "966: a tap where Copy from overlaps the first row opens its dialog");
            inst.runOnMainSync(() -> {
                TextView copy = findText(decor.getRootView(), "Copy");
                View button = findButton(page, "Copy");
                if (button != null) button.performClick();
            });
            inst.waitForIdleSync();
            check(((PerAppAutomationsActivity) page).hasUnsavedChanges(), "Copy changes the draft");
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-header-save").performClick());
            waitFor(() -> current(SINGLE_APP).layoutMulti() == AppPreferences.WindowLayout.PORTRAIT, 4000);
            PerAppAutomationSettings.Rule savedRule = current(SINGLE_APP);
            check(savedRule.layout() == AppPreferences.WindowLayout.PORTRAIT
                            && savedRule.layoutMulti() == AppPreferences.WindowLayout.PORTRAIT,
                    "Saving after Copy keeps both tabs' layouts");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- The display automations' editor tabs ----

    private void triggerTabs() throws Exception {
        Activity page = open(new Intent(context, PerAppAutomationsActivity.class));
        try {
            View decor = page.getWindow().getDecorView();
            String[] state = new String[4];
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-connect-card").performClick());
            inst.waitForIdleSync();
            tap(decor, "automation-edit-single");
            inst.runOnMainSync(() -> {
                View desktop = decor.findViewWithTag("automation-connect-desktop");
                state[0] = desktop != null && desktop.isShown() ? "desktop" : "no-desktop";
                state[1] = decor.findViewWithTag("automation-connect-scope") == null ? "no-scope" : "scope";
            });
            check("no-desktop".equals(state[0]), "Go to desktop first isn't on the Single-window tab");
            check("no-scope".equals(state[1]), "The trigger has no window-mode dropdown");
            tap(decor, "automation-edit-multi");
            inst.runOnMainSync(() -> {
                View desktop = decor.findViewWithTag("automation-connect-desktop");
                state[0] = desktop != null && desktop.isShown() ? "desktop" : "no-desktop";
            });
            check("desktop".equals(state[0]), "Go to desktop first is on the Multi-window tab");
            capture("tabs-945-trigger");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- Helpers ----

    private record Saved(Map<String, PerAppAutomationSettings.Rule> apps, Map<ConnectAutomation.Trigger, ConnectAutomation.Modes> triggers) {}

    private Saved save() {
        Map<String, PerAppAutomationSettings.Rule> apps = new HashMap<>();
        for (String pkg : new String[]{SINGLE_APP, MULTI_APP}) apps.put(pkg, current(pkg));
        Map<ConnectAutomation.Trigger, ConnectAutomation.Modes> triggers = new HashMap<>();
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values())
            triggers.put(trigger, ConnectAutomation.modes(context, trigger));
        return new Saved(apps, triggers);
    }

    private void restore(Saved saved) {
        saved.apps().forEach((pkg, rule) -> PerAppAutomationSettings.save(context, pkg, current(pkg), rule));
        saved.triggers().forEach((trigger, modes) -> ConnectAutomation.save(context, trigger, modes));
    }

    private void clearTriggers() {
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values())
            check(ConnectAutomation.save(context, trigger, ConnectAutomation.DEFAULT_MODES), "Clear " + trigger);
    }

    private PerAppAutomationSettings.Rule current(String pkg) {
        return PerAppAutomationSettings.load(context).getOrDefault(pkg, PerAppAutomationSettings.DEFAULT);
    }

    private Activity open(Intent intent) {
        Activity page = inst.startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        return page;
    }

    private void invokeSwitch(Activity page, String pkg) {
        try {
            java.lang.reflect.Method method = PerAppAutomationsActivity.class.getDeclaredMethod("switchApp", String.class);
            method.setAccessible(true);
            method.invoke(page, pkg);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private void tap(View decor, String tag) {
        inst.runOnMainSync(() -> {
            View view = decor.findViewWithTag(tag);
            if (view == null) throw new AssertionError("Missing " + tag);
            view.performClick();
        });
        inst.waitForIdleSync();
    }

    private void waitFor(java.util.function.BooleanSupplier ready, long timeoutMs) {
        long end = android.os.SystemClock.uptimeMillis() + timeoutMs;
        while (!ready.getAsBoolean() && android.os.SystemClock.uptimeMillis() < end) android.os.SystemClock.sleep(100);
    }

    /** The packages of the app cards the list shows now. */
    /** The tab's own rules ({@code dim} false), or the ones listed dimmed for the other window mode. */
    private static String cards(View decor, boolean dim) {
        AutomationRuleList list = decor.findViewWithTag("automation-rule-list");
        StringBuilder out = new StringBuilder();
        if (list == null || !list.isShown()) return "";
        try {
            java.lang.reflect.Field items = AutomationRuleList.class.getDeclaredField("items");
            items.setAccessible(true);
            for (Object item : (java.util.List<?>) items.get(list))
                if (((AutomationRuleList.Item) item).dim() == dim)
                    out.append(((AutomationRuleList.Item) item).pkg()).append(' ');
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
        return out.toString();
    }

    private static String visibleCards(View decor) { return cards(decor, false); }

    private static String dimCards(View decor) { return cards(decor, true); }

    private static int screenY(View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return at[1];
    }

    private static String text(View view) {
        return view instanceof TextView label ? label.getText().toString().replace(NBSP, ' ') : null;
    }

    /** Screen y of a view's bottom edge, and of a TextView's first line top / last line bottom. */
    private static float bottom(View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return at[1] + view.getHeight();
    }

    private static float textTop(TextView view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        android.text.Layout layout = view.getLayout();
        return at[1] + view.getTotalPaddingTop() + (layout == null ? 0 : layout.getLineTop(0));
    }

    private static float textBottom(TextView view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        android.text.Layout layout = view.getLayout();
        return at[1] + view.getTotalPaddingTop() + (layout == null ? view.getHeight() : layout.getLineBottom(layout.getLineCount() - 1));
    }

    /** The first shown, non-empty text of the editor's actions (the first action row's label). */
    private static TextView firstActionText(View decor) {
        TextView found = firstShownText(decor.findViewWithTag("automation-actions"));
        if (found == null) throw new AssertionError("No action text");
        return found;
    }

    private static TextView firstShownText(View node) {
        if (node == null || !node.isShown()) return null;
        if (node instanceof TextView view && view.getText().length() > 0) return view;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = firstShownText(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean hasText(View node, String text) {
        return findText(node, text) != null;
    }

    private static TextView findText(View node, String text) {
        if (node instanceof TextView view && view.getText().toString().replace(NBSP, ' ').equals(text)) return view;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findText(group.getChildAt(i), text);
                if (found != null) return found;
            }
        }
        return null;
    }

    /** The dialog button with this label (the copy confirmation is a ToolkitDialog). */
    private View findButton(Activity page, String label) {
        for (View root : rootViews()) {
            TextView found = findText(root, label);
            if (found != null && found.isShown()) return found;
        }
        return null;
    }

    private static java.util.List<View> rootViews() {
        java.util.List<View> roots = new java.util.ArrayList<>();
        try {
            Class<?> global = Class.forName("android.view.WindowManagerGlobal");
            Object instance = global.getMethod("getInstance").invoke(null);
            java.lang.reflect.Field views = global.getDeclaredField("mViews");
            views.setAccessible(true);
            for (Object view : (java.util.List<?>) views.get(instance)) roots.add((View) view);
        } catch (ReflectiveOperationException unavailable) {
            // Fall back to nothing; the check then fails with its own message.
        }
        return roots;
    }

    private void capture(String name) throws java.io.IOException {
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(360L);
        Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) return;
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }
}
