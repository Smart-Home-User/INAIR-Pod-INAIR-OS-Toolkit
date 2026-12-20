package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * "If it starts again before it's done" (Start over, the default, or Let it finish) in every automation
 * editor's gear menu, with Recent runs, naming, an app's Copy and Leave group, and the external display automation's
 * "Also run at Pod startup". The helper keeps one run per automation (per window for apps), stops a run when what
 * started it ends, and a reconnect after 3 s or more counts as new.
 */
final class Collision959Fixture {
    private static final String CHROME = "com.android.chrome", QA = "qa.collision.nine";
    private static final int S = PerAppAutomationSettings.SINGLE, M = PerAppAutomationSettings.MULTI;
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Collision959Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Collision959Fixture fixture = new Collision959Fixture(inst);
        fixture.runs();
        fixture.results();
        Saved saved = fixture.saveStores();
        try {
            fixture.storage();
            fixture.backup();
            fixture.helper();
            fixture.search();
            fixture.appEditor();
            fixture.connectEditor();
            fixture.groupEditor();
            fixture.remappingCards();
            fixture.runPicker();
            fixture.actionPictures();
        } finally {
            saved.restore();
        }
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // ---- The helper's run tracker (pure) ----

    private void runs() {
        AutomationRuns runs = new AutomationRuns();
        String key = AutomationRuns.key(AutomationRuns.WINDOW, QA, 7);
        check(!runs.waiting(key) && runs.startAgain(key, true), "Nothing waiting: a start goes ahead either way");
        long first = runs.join(key);
        check(runs.waiting(key) && runs.current(key, first), "A waiting step joins the window's run");
        check(!runs.startAgain(key, true) && runs.current(key, first), "Let it finish: the new start is skipped");
        check(runs.startAgain(key, false) && !runs.current(key, first) && !runs.waiting(key),
                "Start over: what's left of the earlier run stops");
        long second = runs.join(key);
        runs.fired(key, second);
        check(!runs.waiting(key) && runs.current(key, second), "A fired step isn't waiting but its run stays current");
        String ai3d = AutomationRuns.key(AutomationRuns.AI3D, QA, 7), other = AutomationRuns.key(AutomationRuns.WINDOW, "qa.other", 1);
        long a = runs.join(ai3d), o = runs.join(other), w = runs.join(key);
        check(runs.stopApp(AutomationRuns.WINDOW, QA) == 1 && !runs.current(key, w) && runs.current(ai3d, a)
                        && runs.current(other, o),
                "A changed rule stops that app's runs of that kind only");
        runs.stopAll();
        check(!runs.current(ai3d, a) && !runs.current(other, o), "Stopping the controls stops every run");
        for (int i = 0; i < AutomationRuns.MAX + 10; i++) runs.join(AutomationRuns.key(AutomationRuns.WINDOW, QA, 100 + i));
        check(!runs.waiting(AutomationRuns.key(AutomationRuns.WINDOW, QA, 100))
                        && runs.waiting(AutomationRuns.key(AutomationRuns.WINDOW, QA, 100 + AutomationRuns.MAX + 9)),
                "Bounded: the oldest runs go first");
    }

    // ---- Recent runs lines ----

    private void results() {
        long now = System.currentTimeMillis();
        AutomationResults.Result stopped = new AutomationResults.Result(now - 120_000L, AutomationResults.STOPPED,
                AutomationResults.UNPLUGGED, 0);
        AutomationResults.Result skipped = new AutomationResults.Result(now, AutomationResults.SKIPPED,
                AutomationResults.STILL_RUNNING, 0);
        AutomationResults.Result again = new AutomationResults.Result(now, AutomationResults.STOPPED,
                AutomationResults.STARTED_AGAIN, 0);
        check(AutomationResults.RUN == 8 && AutomationResults.ACTIONS == 19 /* 1119: IR, CLOSE_IR */ && AutomationResults.CLOSES == 10 && AutomationResults.COMPANIONS == 9
                        && AutomationResults.valid(ConnectAutomation.RESULT_KEY, AutomationResults.RUN, stopped),
                "A whole-run slot with a Stopped outcome");
        check("Stopped 2 min ago: the display was unplugged".equals(
                        AutomationResults.line(stopped, now, java.util.Locale.US)),
                "Stopped: " + AutomationResults.line(stopped, now, java.util.Locale.US));
        check("Skipped just now: the earlier run was still going".equals(
                        AutomationResults.line(skipped, now, java.util.Locale.US)),
                "Skipped: " + AutomationResults.line(skipped, now, java.util.Locale.US));
        AutomationResults.Result[] run = new AutomationResults.Result[AutomationResults.ACTIONS];
        run[AutomationResults.RUN] = stopped;
        check("Stopped 2 min ago: the display was unplugged".equals(AutomationResults.cardIssue(run, now, java.util.Locale.US)),
                "The card names no action for a whole run: " + AutomationResults.cardIssue(run, now, java.util.Locale.US));
        check(stopped.issue() && skipped.issue() && !again.issue(), "Starting over clears the issue");
        for (int reason : new int[]{AutomationResults.STILL_RUNNING, AutomationResults.STARTED_AGAIN,
                AutomationResults.UNPLUGGED, AutomationResults.SWITCHED_BACK, AutomationResults.WINDOW_CLOSED,
                AutomationResults.RULE_CHANGED})
            check(!AutomationResults.reason(reason).isEmpty() && reason < AutomationResults.REASONS, "Reason " + reason + " has words");
        check(AutomationResults.TEST_STILL_RUNNING == 4, "Run now can answer: still running");
        Map<String, AutomationResults.Result[]> all = new HashMap<>();
        all.put(QA, run);
        all.put("qa.other", run);
        check(PerAppAutomationsActivity.onlyKeys(all, Set.of(QA)).keySet().equals(Set.of(QA)),
                "The gear's Recent runs lists that automation only");
    }

    // ---- Storage ----

    private void storage() {
        check(PerAppAutomationSettings.validRunChoices(Set.of(QA + "\u001f1", CHROME + "\u001f0"))
                        && !PerAppAutomationSettings.validRunChoices(Set.of(QA + "\u001f2"))
                        && !PerAppAutomationSettings.validRunChoices(Set.of("bad\u001f1")),
                "An app's choice is 0 or 1 for a package");
        check(PerAppAutomationSettings.setRunChoice(context, QA, true)
                        && Boolean.TRUE.equals(PerAppAutomationSettings.runChoices(context).get(QA))
                        && PerAppAutomationSettings.setRunChoice(context, QA, null)
                        && !PerAppAutomationSettings.runChoices(context).containsKey(QA),
                "Set and remove an app's own choice");
        // A group's choice, and an app's own winning over it.
        List<AutomationGroups.Group> before = AutomationGroups.load(context);
        String id = AutomationGroups.newId(before);
        AutomationGroups.Group group = new AutomationGroups.Group(id, "Collision QA", true, "", List.of(QA),
                PerAppAutomationSettings.DEFAULT.withLayout(S, AppPreferences.WindowLayout.LANDSCAPE));
        check(AutomationGroups.save(context, group) && AutomationGroups.setLetFinish(context, id, true),
                "A group set to let it finish");
        check(AutomationGroups.groupLetFinish(context, QA) && AutomationGroups.letFinish(context, QA)
                        && AutomationGroups.letFinishApps(context).contains(QA),
                "Its app follows the group");
        check(PerAppAutomationSettings.setRunChoice(context, QA, false) && !AutomationGroups.letFinish(context, QA)
                        && !AutomationGroups.letFinishApps(context).contains(QA),
                "The app's own choice wins over its group's");
        check(AutomationGroups.remove(context, id) && !AutomationGroups.letFinishGroups(context).contains(id),
                "Removing the group removes its choice");
        check(AutomationGroups.validLetFinish(Set.of("g1", "g12")) && !AutomationGroups.validLetFinish(Set.of("x1")),
                "Group choices hold group ids");
        // The display automations, and "Also run at Pod startup" once per Pod start.
        check(ConnectAutomation.setLetFinish(context, ConnectAutomation.Trigger.MODE3D_START, true)
                        && ConnectAutomation.letFinish(context, ConnectAutomation.Trigger.MODE3D_START)
                        && !ConnectAutomation.letFinish(context, ConnectAutomation.Trigger.MODE3D_END),
                "Each display automation keeps its own choice");
        check(ConnectAutomation.setAtBoot(context, false) && !ConnectAutomation.takeBootRun(context),
                "Off: never a startup run");
        SharedPreferences prefs = context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
        prefs.edit().remove(ConnectAutomation.BOOT_RUN_COUNT).commit();
        check(ConnectAutomation.setAtBoot(context, true), "Turn it on");
        boolean early = android.os.SystemClock.elapsedRealtime() < ConnectAutomation.BOOT_RUN_WINDOW_MS;
        boolean first = ConnectAutomation.takeBootRun(context), second = ConnectAutomation.takeBootRun(context);
        check(early ? first && !second : !first && !second,
                "Once per Pod start, and only in its first minutes (early=" + early + ")");
    }

    private void backup() throws Exception {
        Field specsField = SettingsBackup.class.getDeclaredField("SPECS");
        specsField.setAccessible(true);
        Map<?, ?> specs = (Map<?, ?>) specsField.get(null);
        String all = specs.keySet().toString();
        for (String key : new String[]{PerAppAutomationSettings.RUN_CHOICES, AutomationGroups.LET_FINISH,
                "connect_" + ConnectAutomation.K_LET_FINISH, "mode3d_start_" + ConnectAutomation.K_LET_FINISH,
                "mode3d_end_" + ConnectAutomation.K_LET_FINISH, "connect_" + ConnectAutomation.K_AT_BOOT})
            check(all.contains(key), "Backed up and restored: " + key);
        check(!all.contains(ConnectAutomation.BOOT_RUN_COUNT), "Which Pod start ran it stays on this Pod");
    }

    // ---- The helper ----

    private void helper() throws Exception {
        Field drop = PrivilegedUserService.class.getDeclaredField("CONNECT_DROP_MS");
        drop.setAccessible(true);
        check(drop.getLong(null) == 3_000L, "A replug after 3 s or more is a new connection");
        PrivilegedUserService service = new PrivilegedUserService(null);
        Object connect = field(service, "connectTrigger"), start = field(service, "mode3dStartTrigger");
        Method begin = PrivilegedUserService.class.getDeclaredMethod("beginTriggerRun", connect.getClass(), long.class);
        Method stop = PrivilegedUserService.class.getDeclaredMethod("stopTriggerRun", connect.getClass(), int.class);
        begin.setAccessible(true);
        stop.setAccessible(true);
        long[] ids = new long[4];
        inst.runOnMainSync(() -> {
            try {
                ids[0] = (long) begin.invoke(service, connect, 100L);
                ids[1] = (long) begin.invoke(service, connect, 101L);  // Start over (the default)
                set(connect, "letFinish", true);
                ids[2] = (long) begin.invoke(service, connect, 102L);  // Let it finish: skipped
                stop.invoke(service, connect, AutomationResults.UNPLUGGED);
                ids[3] = (long) begin.invoke(service, connect, 103L);  // stopped: a fresh run goes ahead
            } catch (ReflectiveOperationException failure) {
                throw new RuntimeException(failure);
            }
        });
        check(ids[0] > 0 && ids[1] > ids[0], "Start over: a new start gets a new run");
        check(ids[2] == -1, "Let it finish: a start while the run is going is skipped");
        check(ids[3] > ids[1], "After a stop, the next start runs");
        Map<String, AutomationResults.Result[]> recorded = recorded(service);
        AutomationResults.Result[] connectRuns = recorded.get(ConnectAutomation.RESULT_KEY);
        check(connectRuns != null && connectRuns[AutomationResults.RUN] != null
                        && connectRuns[AutomationResults.RUN].outcome() == AutomationResults.STOPPED,
                "Recent runs records the stop");
        List<AutomationHistory.Run> history = AutomationHistory.decode(
                ((AutomationHistory) field(service, "automationHistory")).snapshot());
        check(history.size() == 3 && history.get(0).id() == 101L && history.get(1).id() == 102L
                && history.get(2).id() == 100L, "Replacement, refusal and unplug keep their own run identities");
        // 3D switching back stops the other trigger's run.
        Method stereo = PrivilegedUserService.class.getDeclaredMethod("onRendererStereo", boolean.class, boolean.class);
        stereo.setAccessible(true);
        inst.runOnMainSync(() -> {
            try {
                set(start, "running", true);
                Field last = PrivilegedUserService.class.getDeclaredField("lastStereo");
                last.setAccessible(true);
                last.set(service, Boolean.TRUE);
                stereo.invoke(service, false, true);
            } catch (ReflectiveOperationException failure) {
                throw new RuntimeException(failure);
            }
        });
        check(!(boolean) get(start, "running"), "3D ending stops what's left of a 3D-start run");
        // A changed rule stops only that app's waiting steps.
        AutomationRuns runs = (AutomationRuns) field(service, "appRuns");
        String chromeKey = AutomationRuns.key(AutomationRuns.WINDOW, CHROME, 3), qaKey = AutomationRuns.key(AutomationRuns.WINDOW, QA, 4);
        long chromeRun = runs.join(chromeKey), qaRun = runs.join(qaKey);
        Method changed = PrivilegedUserService.class.getDeclaredMethod("stopChangedApps", String.class, Map.class, Map.class);
        changed.setAccessible(true);
        inst.runOnMainSync(() -> {
            try {
                changed.invoke(service, AutomationRuns.WINDOW, Map.of(CHROME, 1, QA, 2), Map.of(CHROME, 3, QA, 2));
            } catch (ReflectiveOperationException failure) {
                throw new RuntimeException(failure);
            }
        });
        check(!runs.current(chromeKey, chromeRun) && runs.current(qaKey, qaRun),
                "Editing one app's rule leaves the other apps' waiting steps alone");
        check(java.lang.reflect.Modifier.isVolatile(PrivilegedUserService.class.getDeclaredField("letFinishApps")
                .getModifiers()), "The apps set to let it finish are shared with the worker");
        check(PrivilegedUserService.class.getDeclaredMethod("configureRunChoices", String[].class, boolean[].class,
                boolean.class) != null && PrivilegedUserService.class.getDeclaredField("gestureWaitKey") != null,
                "The helper takes the choices; a gesture picked during the wait is noticed");
    }

    // ---- Search ----

    private void search() {
        for (String title : new String[]{PerAppAutomationsActivity.AGAIN_TITLE, PerAppAutomationsActivity.AT_BOOT,
                "Recent runs for one automation", "Preview automation", "Recent runs"}) {
            boolean found = false;
            for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) found |= title.equals(entry.title());
            check(found && !AllSettingsCatalog.DESCRIPTIONS.getOrDefault(title, "").isEmpty(),
                    "Search and All settings list '" + title + "'");
        }
    }

    // ---- The editors ----

    private void appEditor() throws Exception {
        PerAppAutomationSettings.Rule original = current(CHROME);
        check(PerAppAutomationSettings.save(context, CHROME, original,
                PerAppAutomationSettings.DEFAULT.withLayout(M, AppPreferences.WindowLayout.LANDSCAPE)), "A Chrome rule");
        PerAppAutomationSettings.setRunChoice(context, CHROME, null);
        AutomationNames.set(context, CHROME, "");
        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, CHROME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        try {
            View decor = page.getWindow().getDecorView();
            openGear(decor);
            previewEditor(decor);
            boolean[] menu = new boolean[6];
            String[] name = new String[1];
            inst.runOnMainSync(() -> {
                menu[0] = global("automation-gear-recent") != null;
                View naming = global("automation-gear-name");
                name[0] = naming instanceof TextView label ? label.getText().toString() : null;
                menu[1] = global("automation-gear-copy") != null;
                menu[2] = global("automation-gear-at-boot") == null;
                menu[3] = global("automation-gear-again") != null;
                menu[4] = checked(global("automation-gear-start-over")) && !checked(global("automation-gear-let-finish"));
                View menuView = global("automation-gear-menu");
                menu[5] = menuView != null && ((android.view.ViewGroup) menuView).getChildAt(0) == global("automation-gear-recent");
            });
            check(menu[0] && menu[5], "Recent runs is the gear menu's first item");
            check("Name this automation".equals(name[0]), "Unnamed: Name this automation: " + name[0]);
            check(menu[1] && menu[2] && menu[3], "An app's gear: Copy to another app, no startup option, the choice");
            check(menu[4], "Start over (default) is chosen");
            capture("collision-959-app-gear");
            inst.runOnMainSync(() -> global("automation-gear-let-finish").performClick());
            inst.waitForIdleSync();
            boolean[] dirty = new boolean[1];
            inst.runOnMainSync(() -> dirty[0] = decor.findViewWithTag("automation-header-save").isShown());
            check(dirty[0], "Choosing Let it finish is an unsaved change");
            check(PerAppAutomationSettings.runChoices(context).get(CHROME) == null, "Not stored before Save");
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-header-save").performClick());
            long until = android.os.SystemClock.uptimeMillis() + 4000;
            while (PerAppAutomationSettings.runChoices(context).get(CHROME) == null
                    && android.os.SystemClock.uptimeMillis() < until) android.os.SystemClock.sleep(100);
            check(Boolean.TRUE.equals(PerAppAutomationSettings.runChoices(context).get(CHROME))
                            && AutomationGroups.letFinish(context, CHROME),
                    "Save stores Let it finish for the app");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
            PerAppAutomationSettings.setRunChoice(context, CHROME, null);
            PerAppAutomationSettings.save(context, CHROME, current(CHROME), original);
        }
    }

    private void connectEditor() throws Exception {
        ConnectAutomation.Modes before = ConnectAutomation.modes(context, ConnectAutomation.Trigger.CONNECT);
        check(ConnectAutomation.save(context, ConnectAutomation.Trigger.CONNECT,
                ConnectAutomation.DEFAULT.withOpen(ConnectAutomation.WINDOW_CONTROLS)), "A connect automation");
        ConnectAutomation.setAtBoot(context, false);
        ConnectAutomation.setLetFinish(context, ConnectAutomation.Trigger.CONNECT, false);
        AutomationNames.set(context, ConnectAutomation.RESULT_KEY, "Desk");
        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        try {
            View decor = page.getWindow().getDecorView();
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-connect-card").performClick());
            inst.waitForIdleSync();
            String[] line = new String[1];
            inst.runOnMainSync(() -> {
                View name = decor.findViewWithTag("automation-editor-name");
                line[0] = name instanceof TextView label ? label.getText().toString().replace(' ', ' ') : null;
            });
            check("Name: Desk".equals(line[0]), "A set name shows under the title: " + line[0]);
            openGear(decor);
            previewEditor(decor);
            String[] naming = new String[1];
            boolean[] boot = new boolean[2];
            inst.runOnMainSync(() -> {
                View row = global("automation-gear-name");
                naming[0] = row instanceof TextView label ? label.getText().toString() : null;
                boot[0] = global("automation-gear-at-boot") != null && !checked(global("automation-gear-at-boot"));
                boot[1] = global("automation-gear-copy") == null;
            });
            check(naming[0] != null && naming[0].startsWith("Rename automation") && naming[0].contains("Desk"),
                    "Named: Rename automation, with the name: " + naming[0]);
            check(boot[0] && boot[1], "The external display automation has Also run at Pod startup (off), no Copy");
            capture("collision-959-connect-gear");
            inst.runOnMainSync(() -> global("automation-gear-at-boot").performClick());
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-header-save").performClick());
            inst.waitForIdleSync();
            check(ConnectAutomation.atBoot(context), "Save stores Also run at Pod startup");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
            ConnectAutomation.save(context, ConnectAutomation.Trigger.CONNECT, before);
            ConnectAutomation.setAtBoot(context, false);
            AutomationNames.set(context, ConnectAutomation.RESULT_KEY, "");
        }
    }

    private void groupEditor() throws Exception {
        List<AutomationGroups.Group> before = AutomationGroups.load(context);
        String id = AutomationGroups.newId(before);
        check(AutomationGroups.save(context, new AutomationGroups.Group(id, "Gear QA", true, "", List.of(QA),
                PerAppAutomationSettings.DEFAULT.withLayout(S, AppPreferences.WindowLayout.LANDSCAPE))), "A group");
        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_GROUPS, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        try {
            View decor = page.getWindow().getDecorView();
            long until = android.os.SystemClock.uptimeMillis() + 3000;
            View[] card = new View[1];
            while (android.os.SystemClock.uptimeMillis() < until) {
                inst.runOnMainSync(() -> card[0] = decor.findViewWithTag("automation-group-card-" + id));
                if (card[0] != null) break;
                android.os.SystemClock.sleep(100);
            }
            check(card[0] != null, "The group's card");
            inst.runOnMainSync(() -> card[0].performClick());
            inst.waitForIdleSync();
            boolean[] header = new boolean[1];
            inst.runOnMainSync(() -> header[0] = decor.findViewWithTag("automation-gear") != null
                    && decor.findViewWithTag("automation-title-row") == null);
            check(header[0], "The group editor has the gear (Rename moved into it)");
            openGear(decor);
            previewEditor(decor);
            String[] naming = new String[2];
            inst.runOnMainSync(() -> {
                View row = global("automation-gear-name");
                naming[0] = row instanceof TextView label ? label.getText().toString() : null;
                View hint = global("automation-gear-again-hint");
                naming[1] = hint instanceof TextView label ? label.getText().toString().replace(' ', ' ') : null;
            });
            check(naming[0] != null && naming[0].startsWith("Rename group"), "Rename group: " + naming[0]);
            check(PerAppAutomationsActivity.GROUP_AGAIN_HINT.equals(naming[1]), "Its apps follow it: " + naming[1]);
            capture("collision-959-group-gear");
            inst.runOnMainSync(() -> global("automation-gear-let-finish").performClick());
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-header-save").performClick());
            long wait = android.os.SystemClock.uptimeMillis() + 4000;
            while (!AutomationGroups.letFinishGroups(context).contains(id) && android.os.SystemClock.uptimeMillis() < wait)
                android.os.SystemClock.sleep(100);
            check(AutomationGroups.letFinishGroups(context).contains(id), "Save stores the group's choice");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
            AutomationGroups.remove(context, id);
        }
    }

    // ---- Button & touch remapping: the active context is marked by its green line only ----

    private void remappingCards() {
        Activity page = inst.startActivitySync(new Intent(context, ButtonRemappingActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        try {
            int[] fills = new int[2];
            String[] states = new String[2];
            int[] stateColors = new int[2];
            inst.runOnMainSync(() -> {
                View root = page.findViewById(android.R.id.content);
                String[] tags = {"remapping-external", "remapping-pod"};
                for (int i = 0; i < 2; i++) {
                    android.graphics.drawable.GradientDrawable card =
                            (android.graphics.drawable.GradientDrawable) root.findViewWithTag(tags[i]).getBackground();
                    fills[i] = card.getColor().getDefaultColor();
                    TextView state = root.findViewWithTag(tags[i] + "-status");
                    states[i] = state.getText().toString();
                    stateColors[i] = state.getCurrentTextColor();
                }
            });
            int active = states[0].contains("● Active") ? 0 : 1;
            check(states[active].contains("● Active") && stateColors[active] == PodUi.SUCCESS
                    && states[1 - active].contains("○ Inactive"), "One context reads a green ● Active");
            int plain = ((android.graphics.drawable.GradientDrawable) GlassSurface.panel(context, 16))
                    .getColor().getDefaultColor();
            check(fills[0] == plain && fills[1] == plain && fills[active] != GlassSurface.ACTIVE_FILL,
                    "The active context's card isn't tinted blue, like the other cards");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    // Run automation picker layout

    private static final String[] SAMPLE = {"One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine",
            "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen"};

    private void runPicker() throws Exception {
        String[] keys = new String[SAMPLE.length];
        for (int i = 0; i < SAMPLE.length; i++) {
            keys[i] = "qa.runpicker.app" + i;
            check(PerAppAutomationSettings.save(context, keys[i], PerAppAutomationSettings.DEFAULT,
                    PerAppAutomationSettings.DEFAULT.withLayout(M, AppPreferences.WindowLayout.LANDSCAPE)), "Sample rule");
            AutomationNames.set(context, keys[i], "When App " + SAMPLE[i] + " opens");
        }
        Activity page = inst.startActivitySync(new Intent(context, ButtonRemappingActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        try {
            inst.runOnMainSync(() -> AutomationRunner.pick(page, "Run automation", keys[2], key -> {}));
            capture("run-picker-now");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
            for (String key : keys) {
                PerAppAutomationSettings.save(context, key, current(key), PerAppAutomationSettings.DEFAULT);
                AutomationNames.set(context, key, "");
            }
        }
    }

    // Action list and follow-up picker layouts

    private interface PageAction { void run(Activity page) throws Exception; }

    private void pickerPicture(String name, PageAction open) throws Exception {
        Activity page = inst.startActivitySync(new Intent(context, ButtonRemappingActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        try {
            Exception[] failure = new Exception[1];
            inst.runOnMainSync(() -> {
                try { open.run(page); } catch (Exception e) { failure[0] = e; }
            });
            if (failure[0] != null) throw failure[0];
            capture(name);
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    private void actionPictures() throws Exception {
        Method actions = ButtonRemappingActivity.class.getDeclaredMethod("showActionChoices", boolean.class, int.class);
        actions.setAccessible(true);
        pickerPicture("picker-actions-external", page -> actions.invoke(page, true, 1));
        pickerPicture("picker-actions-pod", page -> actions.invoke(page, false, 4));
        pickerPicture("picker-assistant", page -> AssistantPicker.showShortcutChoice(page, false, null, pkg -> {}));
        pickerPicture("picker-launch", page -> LaunchTargetPicker.show(page, "Choose what opens in Multi-window",
                null, target -> {}));
    }

    // ---- Helpers ----

    /** Read the actual app, display and group drafts. Dismissal must leave the same editor intact. */
    private void previewEditor(View decor) {
        boolean[] visible = new boolean[1];
        inst.runOnMainSync(() -> {
            View link = global("automation-gear-preview");
            visible[0] = link != null && link.isClickable() && link.isFocusable()
                    && link.getHeight() >= PodUi.dp(context,48) && link.getPaddingStart() >= PodUi.dp(context,12)
                    && link.getPaddingEnd() >= PodUi.dp(context,12);
            if (visible[0]) link.performClick();
        });
        check(visible[0], "Preview has a keyboard and pointer target");
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> visible[0] = global("automation-preview") != null);
        check(visible[0], "Editor preview opens");
        inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        inst.waitForIdleSync();
        openGear(decor);
    }

    private void openGear(View decor) {
        inst.runOnMainSync(() -> decor.findViewWithTag("automation-gear").performClick());
        inst.waitForIdleSync();
        long until = android.os.SystemClock.uptimeMillis() + 2000;
        View[] menu = new View[1];
        while (android.os.SystemClock.uptimeMillis() < until) {
            inst.runOnMainSync(() -> menu[0] = global("automation-gear-menu"));
            if (menu[0] != null) return;
            android.os.SystemClock.sleep(100);
        }
        check(false, "The gear opens its menu");
    }

    private static boolean checked(View row) {
        if (row == null) return false;
        android.view.accessibility.AccessibilityNodeInfo info = row.createAccessibilityNodeInfo();
        return info.isChecked();
    }

    private static View global(String tag) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            if (!window.isShown()) continue;
            View found = window.findViewWithTag(tag);
            if (found != null && found.isShown()) return found;
        }
        return null;
    }

    private PerAppAutomationSettings.Rule current(String pkg) {
        return PerAppAutomationSettings.load(context).getOrDefault(pkg, PerAppAutomationSettings.DEFAULT);
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static Object get(Object owner, String name) {
        try {
            return field(owner, name);
        } catch (ReflectiveOperationException failure) {
            throw new RuntimeException(failure);
        }
    }

    private static void set(Object owner, String name, Object value) throws ReflectiveOperationException {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, AutomationResults.Result[]> recorded(PrivilegedUserService service) throws Exception {
        Map<String, String> raw = (Map<String, String>) field(service, "automationResults");
        return AutomationResults.decode(raw.values());
    }

    /** The stores this fixture touches, put back afterwards. */
    private Saved saveStores() {
        return new Saved(context);
    }

    private static final class Saved {
        private final Context context;
        private final Map<String, Map<String, ?>> stores = new HashMap<>();

        Saved(Context context) {
            this.context = context;
            for (String store : new String[]{PerAppAutomationSettings.STORE, AutomationGroups.STORE}) {
                SharedPreferences prefs = context.getSharedPreferences(store, Context.MODE_PRIVATE);
                Map<String, Object> keep = new HashMap<>();
                for (String key : keys(store)) if (prefs.contains(key)) keep.put(key, read(prefs, key));
                stores.put(store, keep);
            }
        }

        private static String[] keys(String store) {
            if (AutomationGroups.STORE.equals(store))
                return new String[]{AutomationGroups.GROUPS, AutomationGroups.LET_FINISH, AutomationGroups.SKIPS};
            return new String[]{PerAppAutomationSettings.RUN_CHOICES, ConnectAutomation.BOOT_RUN_COUNT,
                    "connect_" + ConnectAutomation.K_LET_FINISH, "mode3d_start_" + ConnectAutomation.K_LET_FINISH,
                    "mode3d_end_" + ConnectAutomation.K_LET_FINISH, "connect_" + ConnectAutomation.K_AT_BOOT};
        }

        private static Object read(SharedPreferences prefs, String key) {
            if (key.equals(ConnectAutomation.BOOT_RUN_COUNT)) return prefs.getInt(key, -1);
            if (key.endsWith(ConnectAutomation.K_LET_FINISH) || key.endsWith(ConnectAutomation.K_AT_BOOT))
                return prefs.getBoolean(key, false);
            return new java.util.HashSet<>(prefs.getStringSet(key, Set.of()));
        }

        @SuppressWarnings("unchecked")
        void restore() {
            for (Map.Entry<String, Map<String, ?>> entry : stores.entrySet()) {
                SharedPreferences.Editor edit = context.getSharedPreferences(entry.getKey(), Context.MODE_PRIVATE).edit();
                for (String key : keys(entry.getKey())) {
                    Object value = entry.getValue().get(key);
                    if (value == null) edit.remove(key);
                    else if (value instanceof Integer number) edit.putInt(key, number);
                    else if (value instanceof Boolean flag) edit.putBoolean(key, flag);
                    else edit.putStringSet(key, (Set<String>) value);
                }
                edit.commit();
            }
            ControlOverlayService.pushWindowLayoutPolicy(context);
        }
    }

    private void capture(String name) throws java.io.IOException {
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(360L);
        android.graphics.Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) return;
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }
}
