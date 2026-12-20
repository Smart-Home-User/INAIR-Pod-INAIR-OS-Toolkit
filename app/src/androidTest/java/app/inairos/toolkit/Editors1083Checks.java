package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.view.View;
import android.widget.CheckBox;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * The merged automation editors: every old row and every new one shows in each editor and tab (an app's Opens |
 * Closes, an app group's Opens | Closes, the External display's Connects | Disconnects, 3D display mode's Starts | Ends);
 * the Closes title; the Disconnects model, storage, helper values and windows-to-close history; group close actions'
 * storage and helper rows; the two merged list cards with one switch, their menus, filters and Recent runs titles;
 * backup (also older backups), reset and both searches. Synthetic packages only; no helper runs and no app is opened.
 */
final class Editors1083Checks {
    private static final String APP = "com.example.editors.app", OTHER = "com.example.editors.other",
            OWNER = "com.android.settings";
    private static final int S = PerAppAutomationSettings.SINGLE, M = PerAppAutomationSettings.MULTI;
    private static final char NBSP = ' ';
    private static int checks;
    /** The tags the last has() missed or lacks() found, for a failure's message. */
    private static volatile String lastTags = "";

    private static void require(boolean ok, String why) {
        if (!ok) throw new AssertionError(lastTags.isEmpty() ? why : why + " [" + lastTags + "]");
        lastTags = "";
        checks++;
    }

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }

    private static Field field(String name) throws Exception {
        Field f = PerAppAutomationsActivity.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static Object call(Object page, String name, Class<?>[] types, Object... args) throws Exception {
        Method m = PerAppAutomationsActivity.class.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(page, args);
    }

    static String run(Instrumentation test) throws Exception {
        checks = 0;
        // These read the cards' full action text (Show action details on cards, off by default).
        PerAppAutomationSettings.setCardDetails(test.getTargetContext(), true);
        Context context = test.getTargetContext();
        SharedPreferences store = context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
        SharedPreferences groupStore = context.getSharedPreferences(AutomationGroups.STORE, Context.MODE_PRIVATE);
        Map<String, Object> kept = new HashMap<>(store.getAll()), keptGroups = new HashMap<>(groupStore.getAll());
        try {
            model();
            storage(context);
            backup(context);
            searches();
            appEditor(test, context);
            groupEditor(test, context);
            displayEditor(test, context);
            mode3dEditor(test, context);
            cards(test, context);
        } catch (AssertionError failure) {
            throw failure;
        } catch (Throwable failure) {
            // Name where it went wrong: the runner reports only the exception's own text.
            StringBuilder where = new StringBuilder(failure.toString());
            Throwable cause = failure;
            while ((cause instanceof java.lang.reflect.InvocationTargetException
                    || cause instanceof java.util.concurrent.ExecutionException) && cause.getCause() != null) {
                cause = cause.getCause();
            }
            if (cause instanceof AssertionError assertion) throw assertion;
            if (cause != failure) where.append(" caused by ").append(cause);
            StackTraceElement[] trace = cause.getStackTrace();
            for (int i = 0; i < Math.min(6, trace.length); i++) where.append(" at ").append(trace[i]);
            throw new AssertionError(where.toString(), failure);
        } finally {
            restore(store, kept);
            restore(groupStore, keptGroups);
        }
        return checks + " checks: every old and new row in the app, group, External display and 3D editors and their "
                + "tabs, the Closes title, Disconnects model/storage/helper values/history, group close storage and "
                + "helper rows, merged cards (lines, switch, menus, filters), Recent runs titles, backup (also older), "
                + "reset, both searches";
    }

    private static void restore(SharedPreferences prefs, Map<String, Object> kept) {
        SharedPreferences.Editor edit = prefs.edit().clear();
        kept.forEach((key, value) -> {
            if (value instanceof Set<?> set) {
                @SuppressWarnings("unchecked") Set<String> strings = (Set<String>) set;
                edit.putStringSet(key, strings);
            } else if (value instanceof Boolean b) edit.putBoolean(key, b);
            else if (value instanceof Integer i) edit.putInt(key, i);
            else if (value instanceof Long l) edit.putLong(key, l);
            else if (value instanceof Float f) edit.putFloat(key, f);
            else if (value instanceof String s) edit.putString(key, s);
        });
        edit.commit();
    }

    // ---- Pure model ----

    private static void model() {
        DisconnectAutomation.Rule rule = DisconnectAutomation.DEFAULT;
        require(rule.on() && !rule.configured() && rule.effectiveShow() == DisconnectAutomation.SHOW_PREFERRED
                && !rule.effectiveClose(), "By default the display disconnecting shows Widget Deck's preferred widget");
        DisconnectAutomation.Rule closing = rule.withCloseApps(true).withWait(20)
                .withShow(AppPreferences.WidgetPage.CLOCK.id);
        require(closing.configured() && closing.effectiveClose() && closing.effectiveWait() == 20
                && closing.withCloseApps(false).effectiveWait() == AutomationWait.NONE
                && !closing.withOn(false).effectiveClose()
                && closing.withOn(false).effectiveShow() == DisconnectAutomation.SHOW_PREFERRED,
                "Closing has its own wait; turned off it does nothing of its own");
        int[] values = DisconnectAutomation.helperValues(closing);
        require(closing.equals(DisconnectAutomation.fromHelperValues(values)), "The helper gets the same rule back");
        require(DisconnectAutomation.helperValues(rule.withCloseApps(true))[2] == 0
                && DisconnectAutomation.helperValues(rule.withCloseApps(true).withWait(1))[2]
                        != DisconnectAutomation.helperValues(rule.withCloseApps(true).withWait(4))[2]
                && DisconnectAutomation.fromHelperValues(new int[]{1, 1, 2, -1}).effectiveWait() == 2
                && DisconnectAutomation.fromHelperValues(new int[]{1, 1, AutomationWait.MAX_SECONDS + 1, -1}) == null
                && DisconnectAutomation.fromHelperValues(new int[]{1, 1, 5, 9999}) == null
                && DisconnectAutomation.fromHelperValues(new int[]{1, 1, 5}) == null,
                "The helper gets the wait as saved (it waits at least 5 s itself); malformed values are refused");
        require(DisconnectAutomation.validShow(DisconnectAutomation.SHOW_NOTHING)
                && DisconnectAutomation.validShow(AppPreferences.WidgetPage.CLOCK.id)
                && !DisconnectAutomation.validShow(-3) && !DisconnectAutomation.validShow(WidgetPages.COUNT),
                "Show: the preferred widget, nothing or a Widget Deck page");
        String toolkit = BuildConfig.APPLICATION_ID;
        require(DisconnectAutomation.keeps(toolkit, toolkit, "") && DisconnectAutomation.keeps("com.kb", toolkit, "com.kb")
                && DisconnectAutomation.keeps("moe.shizuku.privileged.api", toolkit, "")
                && DisconnectAutomation.keeps("com.duoping.anything", toolkit, "")
                && DisconnectAutomation.keeps("com.android.inairlauncher3", toolkit, "")
                && !DisconnectAutomation.keeps(APP, toolkit, "com.kb"),
                "Toolkit, Shizuku, the keyboard and INAIR's apps stay; other apps close");
        require("com.kb".equals(DisconnectAutomation.keyboardPackage("com.kb/.Ime"))
                && "com.kb".equals(DisconnectAutomation.keyboardPackage("com.kb/com.kb.Ime"))
                && DisconnectAutomation.keyboardPackage(null).isEmpty()
                && DisconnectAutomation.keyboardPackage("bad pkg/.Ime").isEmpty()
                && DisconnectAutomation.keyboardPackage("com.kb").isEmpty()
                && DisconnectAutomation.keyboardPackage("com.kb/").isEmpty()
                && DisconnectAutomation.keyboardPackage("com.kb/a..B").isEmpty()
                && "com.kb".equals(DisconnectAutomation.keyboardPackage("com.kb/.Cl\u00e1vier")),
                "The keyboard's package (a malformed setting gives none, so nothing closes)");
        DisconnectAutomation.TaskHistory history = new DisconnectAutomation.TaskHistory();
        history.observe(1_000, Map.of(1, APP, 2, OTHER), null);
        history.observe(3_000, Map.of(1, APP), null);
        history.observe(9_000, Map.of(1, APP, 3, "com.example.editors.third"), null);
        history.observe(10_500, Map.of(), null);
        Map<Integer, String> before = history.before(11_000);
        require(before.equals(Map.of(1, APP, 3, "com.example.editors.third")),
                "The windows on the glasses as the display went (not one closed long before): " + before);
        history.reset();
        history.observe(1_000, Map.of(3, OTHER), null);
        require(history.before(20_000).equals(Map.of(3, OTHER)), "...or the last look when nothing changed since");
        // A window moved off the glasses (still open elsewhere) while they stayed connected doesn't count; one that
        // left just before the display went (INAIR taking it away) does.
        history.reset();
        history.observe(1_000, Map.of(1, APP, 2, OTHER, 4, "com.example.editors.fourth"), Set.of(1, 2, 4));
        history.observe(2_000, Map.of(1, APP, 4, "com.example.editors.fourth"), Set.of(1, 2, 4));
        history.observe(4_600, Map.of(1, APP), Set.of(1, 2, 4));
        before = history.before(5_000);
        require(before.equals(Map.of(1, APP, 4, "com.example.editors.fourth")),
                "A window moved off the glasses well before they went stays: " + before);
        history.observe(4_800, Map.of(1, APP, 2, OTHER), Set.of(1, 2, 4));
        require(history.before(5_000).containsKey(2), "...unless it came back to the glasses");
        // Filters: the Disconnects tab counts for All rules, Turned off, With a wait and When it closes.
        require(PerAppAutomationsActivity.disconnectMatches(rule, 0)
                && !PerAppAutomationsActivity.disconnectMatches(rule, 9)
                && PerAppAutomationsActivity.disconnectMatches(closing, 9)
                && PerAppAutomationsActivity.disconnectMatches(closing, 7)
                && !PerAppAutomationsActivity.disconnectMatches(closing.withWait(AutomationWait.NONE), 7)
                && PerAppAutomationsActivity.disconnectMatches(closing.withOn(false), 1)
                && !PerAppAutomationsActivity.disconnectMatches(closing, 5),
                "The Disconnects tab matches its filters");
        require(PerAppAutomationsActivity.disconnectCount(closing) == 2 && PerAppAutomationsActivity.disconnectCount(rule) == 0
                && PerAppAutomationsActivity.connectCount(ConnectAutomation.DEFAULT.withApps(List.of(APP, OTHER))
                .withGesture(2).withFan(1), false) == 3, "Tab lines count each action");
        require("Connects".equals(PerAppAutomationsActivity.tabName(ConnectAutomation.Trigger.CONNECT))
                && "Starts".equals(PerAppAutomationsActivity.tabName(ConnectAutomation.Trigger.MODE3D_START))
                && "Ends".equals(PerAppAutomationsActivity.tabName(ConnectAutomation.Trigger.MODE3D_END)),
                "The cards' lines are named by their tabs");
        // Group close actions: their own owner key, rows and members for the helper.
        String key = AutomationGroups.closeKey("g3");
        require("g3".equals(AutomationGroups.closeId(key)) && AutomationGroups.closeId(APP) == null
                && AutomationGroups.closeId("toolkit.group.x") == null, "A group's close actions have their own key");
        AppCloseAutomations.Closes closes = AppCloseAutomations.Closes.NONE
                .with(M, ConnectAutomation.DEFAULT.withApps(List.of(OTHER)).withRecenter(true));
        String[] rows = AppCloseAutomations.helperRows(Map.of(key, closes));
        Map<String, AppCloseAutomations.Closes> parsed = AppCloseAutomations.fromGroupRows(rows);
        require(parsed != null && closes.equals(parsed.get(key)), "The helper takes a group's close rows");
        boolean refused;
        try { AppCloseAutomations.fromGroupRows(AppCloseAutomations.helperRows(Map.of(APP, closes))); refused = false; }
        catch (IllegalArgumentException expected) { refused = true; }
        require(refused, "...but not an app's as a group's");
        Map<String, Set<String>> members = AppCloseAutomations.groupMembers(
                new String[]{key + "\u001f" + APP + "\u001f" + OTHER}, Set.of(key));
        require(members != null && members.get(key).equals(Set.of(APP, OTHER)), "...and each group's apps");
        String key2 = AutomationGroups.closeKey("g4");
        try {
            AppCloseAutomations.groupMembers(new String[]{key + "\u001f" + APP, key2 + "\u001f" + APP}, Set.of(key, key2));
            refused = false;
        } catch (IllegalArgumentException expected) { refused = true; }
        require(refused, "An app is in one group's members only");
        require(AppCloseAutomations.groupMembers(new String[]{key + "\u001f" + BuildConfig.APPLICATION_ID},
                Set.of(key)).get(key).contains(BuildConfig.APPLICATION_ID), "Toolkit counts as a member (it can be open)");
        require(!AppCloseAutomations.subject("toolkit.group.g1") && AppCloseAutomations.owner("toolkit.group.g1")
                && AppCloseAutomations.subject(APP) && AppCloseAutomations.owner(APP),
                "A package named like a group's key has no close actions of its own");
        Set<String> withCompanions = Set.of(AppCloseAutomations.helperRows(
                Map.of(key, closes.withCompanions(true))));
        require(!AutomationGroups.validCloses(withCompanions) && AutomationGroups.validCloses(Set.of(rows)),
                "Stored group close rows refuse companion apps, as the helper does");
        require(AutomationGroups.closesReduceFan(Set.of(AppCloseAutomations.helperRows(Map.of(key,
                closes.with(M, closes.rule(M).withFan(1)).with(S, closes.rule(S).withFan(1))))))
                && !AutomationGroups.closesReduceFan(Set.of(rows)), "A restore warns about a group's Silent close fan");
        require(AutomationGroups.opensReduceFan(Set.of(AutomationGroups.encode(new AutomationGroups.Group("g5", "Fans",
                        true, "", List.of(APP), PerAppAutomationSettings.DEFAULT.withFan(2)))))
                && !AutomationGroups.opensReduceFan(Set.of(AutomationGroups.encode(new AutomationGroups.Group("g5", "Fans",
                        true, "", List.of(APP), PerAppAutomationSettings.DEFAULT))))
                && !AutomationGroups.opensReduceFan(Set.of("not a group")),
                "...and about a group's own Off fan mode");
    }

    // ---- Storage ----

    private static void storage(Context context) {
        require(DisconnectAutomation.clear(context) && DisconnectAutomation.load(context).equals(DisconnectAutomation.DEFAULT),
                "Cleared, it's back to the default");
        DisconnectAutomation.Rule rule = DisconnectAutomation.DEFAULT.withCloseApps(true).withWait(30)
                .withShow(DisconnectAutomation.SHOW_NOTHING);
        require(DisconnectAutomation.save(context, rule) && DisconnectAutomation.load(context).equals(rule),
                "Disconnects saves and loads");
        require(DisconnectAutomation.save(context, rule.withCloseApps(false))
                && DisconnectAutomation.load(context).delay() == AutomationWait.NONE, "An unused wait isn't kept");
        require(!DisconnectAutomation.save(context, rule.withShow(-9)), "An invalid choice isn't saved");
        DisconnectAutomation.clear(context);
        // A group with close actions; removing the group removes them.
        AutomationGroups.removeAll(context);
        AppCloseAutomations.Closes closes = AppCloseAutomations.Closes.NONE
                .with(S, ConnectAutomation.DEFAULT.withApps(List.of(OTHER)).withWait(10))
                .with(M, ConnectAutomation.DEFAULT.withRecenter(true)).withCompanions(true);
        AutomationGroups.Group group = new AutomationGroups.Group("g1", "Videos", true, "", List.of(APP),
                PerAppAutomationSettings.DEFAULT.withCloses(closes));
        require(AutomationGroups.save(context, group), "A group with close actions saves");
        AutomationGroups.Group loaded = AutomationGroups.find(AutomationGroups.load(context), "g1");
        require(loaded != null && loaded.rule().closes().equals(AutomationGroups.cleanCloses(closes))
                && !loaded.rule().closes().companions(M), "It loads its close actions (a group has no companion apps)");
        require(!PerAppAutomationSettings.load(context).getOrDefault(APP, PerAppAutomationSettings.DEFAULT).closes().set()
                && !AutomationGroups.effective(context).getOrDefault(APP, PerAppAutomationSettings.DEFAULT).closes().set(),
                "A group's close actions don't become its apps' own");
        String[][] helper = PrivilegeBridge.groupCloseRows(context);
        require(helper[0].length == 2 && helper[1].length == 1
                && helper[1][0].equals(AutomationGroups.closeKey("g1") + "\u001f" + APP),
                "The helper gets the group's rows and its apps");
        require(AutomationGroups.save(context, loaded.withOn(false)) && PrivilegeBridge.groupCloseRows(context)[0].length == 0,
                "A turned-off group's close actions aren't sent");
        // An editor's save: a group removed or changed since refuses (before writing anything), a new one can't take
        // a used id, the current on/off stays.
        int[] early = {GestureLeave.EARLIER, GestureLeave.EARLIER};
        AutomationGroups.Group off = AutomationGroups.find(AutomationGroups.load(context), "g1");
        require(!AutomationGroups.saveEdited(context, loaded, null, true, false, early, early)
                && !AutomationGroups.letFinishGroups(context).contains("g1"),
                "A new group can't take a used id, and doesn't change that group's choices");
        require(AutomationGroups.saveEdited(context, loaded.withName("Clips").withOn(true), loaded, false, false, early, early)
                && !AutomationGroups.find(AutomationGroups.load(context), "g1").on()
                && "Clips".equals(AutomationGroups.find(AutomationGroups.load(context), "g1").name()),
                "Saving an editor's draft keeps the group's current on/off");
        require(!AutomationGroups.saveEdited(context, off.withName("Older"), off, true, false, early, early)
                && "Clips".equals(AutomationGroups.find(AutomationGroups.load(context), "g1").name())
                && !AutomationGroups.letFinishGroups(context).contains("g1"),
                "A group changed elsewhere since the editor opened isn't overwritten");
        AutomationGroups.Group clips = AutomationGroups.find(AutomationGroups.load(context), "g1");
        require(AutomationGroups.setLetFinish(context, "g1", true)
                && !AutomationGroups.saveEdited(context, clips.withName("Again"), clips, false, false, early, early)
                && AutomationGroups.letFinishGroups(context).contains("g1"),
                "...nor one whose If it starts again choice changed");
        AutomationGroups.setLetFinish(context, "g1", false);
        require(AutomationGroups.remove(context, "g1") && AutomationGroups.closes(context).isEmpty(),
                "Removing the group removes its close actions");
        require(!AutomationGroups.saveEdited(context, clips, clips, false, false, early, early)
                && AutomationGroups.find(AutomationGroups.load(context), "g1") == null,
                "A group removed since the editor opened isn't made again");
        require(AutomationGroups.setLetFinish(context, "g7", true)
                && AutomationGroups.saveEdited(context, new AutomationGroups.Group("g7", "Left over", true, "",
                        List.of(OTHER), PerAppAutomationSettings.DEFAULT), null, false, false, early, early)
                && !AutomationGroups.letFinishGroups(context).contains("g7") && AutomationGroups.remove(context, "g7"),
                "A new group replaces choices a removed group left under its id");
    }

    // ---- Backup, restore, reset ----

    private static void backup(Context context) throws Exception {
        DisconnectAutomation.Rule rule = DisconnectAutomation.DEFAULT.withCloseApps(true).withWait(15)
                .withShow(AppPreferences.WidgetPage.CLOCK.id);
        DisconnectAutomation.save(context, rule);
        AppCloseAutomations.Closes closes = AppCloseAutomations.Closes.NONE
                .with(M, ConnectAutomation.DEFAULT.withApps(List.of(OTHER)));
        AutomationGroups.save(context, new AutomationGroups.Group("g2", "Reading", true, "", List.of(APP),
                PerAppAutomationSettings.DEFAULT.withCloses(closes)));
        SettingsBackup.Snapshot snapshot = SettingsBackup.decode(SettingsBackup.encode(SettingsBackup.capture(context)));
        Field valuesField = SettingsBackup.Snapshot.class.getDeclaredField("values");
        valuesField.setAccessible(true);
        @SuppressWarnings("unchecked") Map<String, Object> captured = (Map<String, Object>) valuesField.get(snapshot);
        String prefix = PerAppAutomationSettings.STORE + "/", groupKey = AutomationGroups.STORE + "/" + AutomationGroups.CLOSES;
        require(Boolean.TRUE.equals(captured.get(prefix + DisconnectAutomation.K_CLOSE))
                && Integer.valueOf(15).equals(captured.get(prefix + DisconnectAutomation.K_WAIT))
                && Integer.valueOf(AppPreferences.WidgetPage.CLOCK.id).equals(captured.get(prefix + DisconnectAutomation.K_SHOW))
                && captured.get(groupKey) instanceof Set<?>, "Backups carry the Disconnects tab and group close actions");
        DisconnectAutomation.clear(context);
        AutomationGroups.removeAll(context);
        require(SettingsBackup.canRestore(context), "Restoring needs Toolkit's controls stopped: requested="
                + AppPreferences.isControllerRequested(context) + " state=" + AppPreferences.getControllerState(context)
                + " running=" + ControlOverlayService.isRunning());
        SettingsBackup.restore(context, snapshot);
        require(rule.equals(DisconnectAutomation.load(context))
                && closes.equals(AutomationGroups.find(AutomationGroups.load(context), "g2").rule().closes()),
                "Restoring brings them back");
        // A backup from before them (it has automations but not these) clears them, as for its other rules.
        Map<String, Object> older = new HashMap<>(captured);
        for (String key : List.of(DisconnectAutomation.K_ON, DisconnectAutomation.K_CLOSE, DisconnectAutomation.K_WAIT,
                DisconnectAutomation.K_SHOW)) older.remove(prefix + key);
        older.remove(groupKey);
        require(older.containsKey(prefix + PerAppAutomationSettings.OPEN_ACTIONS)
                && older.containsKey(AutomationGroups.STORE + "/" + AutomationGroups.GROUPS), "The older backup is a full one");
        SettingsBackup.restore(context, new SettingsBackup.Snapshot(older));
        require(DisconnectAutomation.load(context).equals(DisconnectAutomation.DEFAULT)
                && AutomationGroups.closes(context).isEmpty(), "An older backup clears them");
        SettingsBackup.restore(context, snapshot);
        require(rule.equals(DisconnectAutomation.load(context)), "...and the new backup restores them");
        Map<String, Object> bad = new HashMap<>(captured);
        bad.put(prefix + DisconnectAutomation.K_SHOW, 77);
        boolean refused;
        try { SettingsBackup.decode(SettingsBackup.encode(new SettingsBackup.Snapshot(bad))); refused = false; }
        catch (SettingsBackup.Invalid expected) { refused = true; }
        require(refused, "A backup with an invalid Show on the Pod is refused");
        Map<String, Object> badGroup = new HashMap<>(captured);
        badGroup.put(groupKey, Set.of(APP + "\u001f2\u001f0"));
        try { SettingsBackup.decode(SettingsBackup.encode(new SettingsBackup.Snapshot(badGroup))); refused = false; }
        catch (SettingsBackup.Invalid expected) { refused = true; }
        require(refused, "A backup with group close rows for an app is refused");
        SettingsBackup.resetPortable(context);
        require(DisconnectAutomation.load(context).equals(DisconnectAutomation.DEFAULT)
                && AutomationGroups.closes(context).isEmpty(), "Reset clears them");
    }

    // ---- Both searches ----

    private static void searches() {
        String[][] cases = {
                {"disconnects close apps", "Close apps on the external display"},
                {"unplug close glasses apps", "Close apps on the external display"},
                {"show on the pod disconnect", "Show on the Pod when the display disconnects"},
                {"disconnects", "When an external display disconnects"},
                {"group last app closes", "When a group's last app closes"},
                {"connects disconnects", "External display: Connects | Disconnects"},
                {"starts ends", "3D display mode: Starts | Ends"}};
        for (String[] entry : cases) {
            var matches = SettingsSearch.search(entry[0]);
            require(matches.stream().anyMatch(match -> entry[1].equals(match.title())),
                    "Main search finds " + entry[1] + " for " + entry[0]);
            require(AllSettingsCatalog.rows().stream().anyMatch(row -> entry[1].equals(row.name()) && row.foundIn(matches)),
                    "All settings finds " + entry[1] + " for " + entry[0]);
        }
    }

    // ---- Editors ----

    private static Activity open(Instrumentation test, Context context, String pkg) {
        Intent intent = new Intent(context, PerAppAutomationsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (pkg != null) intent.putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, pkg);
        Activity page = test.startActivitySync(intent);
        test.waitForIdleSync();
        return page;
    }

    private static void close(Instrumentation test, Activity page) throws Exception {
        onMain(test, () -> { page.finish(); return null; });
        test.waitForIdleSync();
    }

    private static void tap(Instrumentation test, View decor, String tag) throws Exception {
        require(onMain(test, () -> {
            View view = decor.findViewWithTag(tag);
            return view != null && view.performClick();
        }), "Tap " + tag);
        test.waitForIdleSync();
    }

    private static boolean has(Instrumentation test, View decor, String... tags) throws Exception {
        String missing = onMain(test, () -> {
            List<String> absent = new java.util.ArrayList<>();
            for (String tag : tags) {
                View view = decor.findViewWithTag(tag);
                if (view == null || !view.isShown()) absent.add("missing " + tag);
            }
            return String.join(", ", absent);
        });
        lastTags = missing;
        return missing.isEmpty();
    }

    private static boolean lacks(Instrumentation test, View decor, String... tags) throws Exception {
        String present = onMain(test, () -> {
            List<String> shown = new java.util.ArrayList<>();
            for (String tag : tags) {
                View view = decor.findViewWithTag(tag);
                if (view != null && view.isShown()) shown.add("shown " + tag);
            }
            return String.join(", ", shown);
        });
        if (!present.isEmpty()) lastTags = lastTags.isEmpty() ? present : lastTags + ", " + present;
        return present.isEmpty();
    }

    private static String text(Instrumentation test, View decor, String tag) throws Exception {
        return onMain(test, () -> allText(decor.findViewWithTag(tag)));
    }

    /** A view's text, or its labels' text in order (a row whose value sits in a child). */
    private static String allText(View view) {
        if (view instanceof TextView label) return label.getText().toString().replace(NBSP, ' ');
        if (!(view instanceof android.view.ViewGroup group)) return "";
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < group.getChildCount(); i++) {
            String part = allText(group.getChildAt(i));
            if (part.isEmpty()) continue;
            if (all.length() > 0) all.append(' ');
            all.append(part);
        }
        return all.toString();
    }

    private static String title(Instrumentation test, View decor) throws Exception {
        // The app editor's title is a button in the title row.
        return onMain(test, () -> {
            View row = decor.findViewWithTag("automation-title-gear-row");
            if (!(row instanceof android.view.ViewGroup group) || group.getChildCount() == 0) return "";
            View slot = group.getChildAt(0);
            View label = slot instanceof android.view.ViewGroup frame && frame.getChildCount() > 0 ? frame.getChildAt(0) : slot;
            return label instanceof TextView text ? text.getText().toString().replace(NBSP, ' ').replace(' ', ' ') : "";
        });
    }

    // AI 3D shows only for apps that support it (Settings doesn't).
    private static final String[] APP_OPENS_SINGLE = {"automation-layout-value", "automation-gesture-value"};
    private static final String[] APP_OPENS_MULTI = {"automation-layout-value", "automation-position-value",
            "automation-open-value", PerAppAutomationsActivity.COMPANION_TAG, "automation-gesture-value"};
    private static final String[] CLOSES_SINGLE = {"automation-close-condition", "automation-wait-close",
            "automation-connect-app", "automation-connect-open", "automation-connect-gesture", "automation-close-note"};
    private static final String[] CLOSES_MULTI = {"automation-close-condition", "automation-close-apps",
            "automation-connect-desktop", "automation-connect-recenter", "automation-connect-open",
            "automation-connect-gesture", "automation-close-note"};

    private static void appEditor(Instrumentation test, Context context) throws Exception {
        Activity page = open(test, context, OWNER);
        View decor = page.getWindow().getDecorView();
        try {
            tap(test, decor, "automation-edit-single");
            require(has(test, decor, APP_OPENS_SINGLE), "An app's Single-window Opens tab keeps its rows");
            require(title(test, decor).contains(" is open"), "Opens: When the app is open (" + title(test, decor) + ")");
            tap(test, decor, "automation-edit-multi");
            require(has(test, decor, APP_OPENS_MULTI), "An app's Multi-window Opens tab keeps its rows");
            tap(test, decor, "automation-edit-closes");
            String closesTitle = title(test, decor);
            require(closesTitle.contains(" closes") && !closesTitle.contains(" is open"),
                    "Closes: the title says when it runs (" + closesTitle + ")");
            require(has(test, decor, CLOSES_MULTI) && has(test, decor, "automation-close-companions"),
                    "Multi-window Closes has the list, Go to desktop, Recenter view, Show, gesture mode and companions");
            String wait = text(test, decor, "automation-close-condition");
            require(!onMain(test, () -> containsText(decor, "When its window closes")),
                    "The Closes tab's first line is just the wait, not \"When its window closes\" (" + wait + ")");
            tap(test, decor, "automation-edit-single");
            require(has(test, decor, CLOSES_SINGLE) && lacks(test, decor, "automation-close-apps",
                    "automation-connect-desktop", "automation-connect-recenter", "automation-close-companions"),
                    "Single-window Closes: one app, no Multi-window rows");
            require("When the app".equals(text(test, decor, "automation-tabs-label-trigger").trim())
                    || text(test, decor, "automation-tabs-label-trigger").toUpperCase().contains("WHEN THE APP"),
                    "The tabs are labelled When the app");
            picture(test, page, "app-closes");
        } finally {
            close(test, page);
        }
    }

    private static boolean containsText(View node, String needle) {
        if (node instanceof TextView text && node.isShown()
                && text.getText().toString().replace(NBSP, ' ').contains(needle)) return true;
        if (node instanceof android.view.ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) if (containsText(group.getChildAt(i), needle)) return true;
        return false;
    }

    private static void groupEditor(Instrumentation test, Context context) throws Exception {
        AutomationGroups.removeAll(context);
        require(AutomationGroups.save(context, new AutomationGroups.Group("g1", "Videos", true, "", List.of(APP),
                PerAppAutomationSettings.DEFAULT)), "A group to edit");
        Activity page = open(test, context, null);
        View decor = page.getWindow().getDecorView();
        try {
            onMain(test, () -> call(page, "openGroupEditor", new Class<?>[]{String.class}, "g1"));
            test.waitForIdleSync();
            require("Videos".equals(text(test, decor, "automation-group-title")), "The group's editor is open");
            tap(test, decor, "automation-edit-multi");
            require(has(test, decor, "automation-layout-value", "automation-open-value", "automation-ai3d-action",
                    "automation-gesture-value") && lacks(test, decor, PerAppAutomationsActivity.COMPANION_TAG),
                    "A group's Multi-window Opens tab keeps its rows (no companion apps)");
            require(has(test, decor, "automation-edit-opens", "automation-edit-closes"), "A group has Opens | Closes");
            tap(test, decor, "automation-edit-closes");
            require(has(test, decor, CLOSES_MULTI) && lacks(test, decor, "automation-close-companions"),
                    "A group's Multi-window Closes tab has the display automation's rows (no companions)");
            require(text(test, decor, "automation-close-note").startsWith("Runs once the last open app of this group closes"),
                    "It says when a group's close actions run");
            tap(test, decor, "automation-edit-single");
            require(has(test, decor, CLOSES_SINGLE), "...and its Single-window Closes tab too");
            // A change goes into the group's draft; Save keeps it. (The tab lines follow the selected window mode.)
            tap(test, decor, "automation-edit-multi");
            onMain(test, () -> {
                PerAppAutomationSettings.Rule draft = (PerAppAutomationSettings.Rule) field("draft").get(page);
                field("draft").set(page, draft.withCloses(draft.closes().with(M,
                        ConnectAutomation.DEFAULT.withApps(List.of(OTHER)).withRecenter(true))));
                call(page, "renderEditor", new Class<?>[]{String.class}, (Object) null);
                return null;
            });
            test.waitForIdleSync();
            require(text(test, decor, "automation-edit-closes").endsWith("Not saved"),
                    "Its Closes tab says Not saved (" + text(test, decor, "automation-edit-closes") + ")");
            picture(test, page, "group-closes");
            tap(test, decor, "automation-header-save");
            for (int i = 0; i < 50 && (boolean) onMain(test, () -> field("saving").get(page)); i++) {
                Thread.sleep(100L);
                test.waitForIdleSync();
            }
            AutomationGroups.Group saved = AutomationGroups.find(AutomationGroups.load(context), "g1");
            require(saved != null && saved.rule().closes().apps(M).equals(List.of(OTHER))
                    && saved.rule().closes().rule(M).recenter(), "Save keeps the group's close actions");
            @SuppressWarnings("unchecked") java.util.Set<String> keys = (java.util.Set<String>) onMain(test, () -> {
                call(page, "openGroupEditor", new Class<?>[]{String.class}, "g1");
                return call(page, "automationKeys", new Class<?>[]{});
            });
            require(keys.contains(AutomationGroups.closeKey("g1")), "Its Recent runs include its close actions");
            onMain(test, () -> { call(page, "closeGroupEditor", new Class<?>[]{}); return null; });
        } finally {
            close(test, page);
            AutomationGroups.removeAll(context);
        }
    }

    private static final String[] CONNECT_SINGLE = {"automation-connect-condition", "automation-connect-wait",
            "automation-connect-app", "automation-connect-open", "automation-connect-gesture", "automation-connect-note"};
    private static final String[] CONNECT_MULTI = {"automation-connect-condition", "automation-connect-wait",
            "automation-connect-desktop", "automation-connect-app", "automation-connect-recenter", "automation-connect-open",
            "automation-connect-gesture", "automation-connect-note"};

    private static void displayEditor(Instrumentation test, Context context) throws Exception {
        ConnectAutomation.save(context, ConnectAutomation.Trigger.CONNECT, ConnectAutomation.DEFAULT_MODES);
        DisconnectAutomation.clear(context);
        Activity page = open(test, context, null);
        View decor = page.getWindow().getDecorView();
        try {
            tap(test, decor, "automation-connect-card");
            require("When an external display connects".equals(text(test, decor, "automation-connect-trigger")),
                    "The External display card opens on Connects");
            tap(test, decor, "automation-edit-single");
            require(has(test, decor, CONNECT_SINGLE) && lacks(test, decor, "automation-connect-desktop",
                    "automation-connect-recenter"), "Connects keeps its Single-window rows");
            tap(test, decor, "automation-edit-multi");
            require(has(test, decor, CONNECT_MULTI), "Connects keeps its Multi-window rows");
            require(has(test, decor, "automation-edit-connects", "automation-edit-disconnects", "automation-gear"),
                    "Connects | Disconnects beside the window mode, and the gear");
            tap(test, decor, "automation-edit-disconnects");
            require("When an external display disconnects".equals(text(test, decor, "automation-connect-trigger")),
                    "Disconnects: its own title");
            require(has(test, decor, "automation-disconnect-show", "automation-disconnect-close",
                    "automation-disconnect-gesture-note", "automation-disconnect-note", "automation-disconnect-clear")
                    && lacks(test, decor, "automation-edit-single", "automation-edit-multi", "automation-connect-run",
                    "automation-disconnect-wait", "automation-disconnect-close-note"),
                    "Disconnects: Show on the Pod, Close apps on the external display, the gesture note; no window "
                            + "mode, Run now or wait yet");
            require(onMain(test, () -> decor.findViewWithTag("automation-gear").getVisibility() == View.INVISIBLE),
                    "Disconnects has no gear (its space stays)");
            require(text(test, decor, "automation-disconnect-show").contains("Preferred widget"),
                    "Show on the Pod starts at the preferred widget");
            onMain(test, () -> { ((CheckBox) decor.findViewWithTag("automation-disconnect-close")).setChecked(true); return null; });
            test.waitForIdleSync();
            require(has(test, decor, "automation-disconnect-wait", "automation-disconnect-close-note"),
                    "Closing has its wait and its note");
            require(text(test, decor, "automation-edit-disconnects").endsWith("Not saved")
                    && text(test, decor, "automation-edit-connects").endsWith("Not set"),
                    "Only the changed tab says Not saved");
            picture(test, page, "disconnects");
            // Back on Connects the Disconnects draft stays; a Connects change too; Save keeps both.
            tap(test, decor, "automation-edit-connects");
            onMain(test, () -> {
                ConnectAutomation.Modes draft = (ConnectAutomation.Modes) field("connectDraft").get(page);
                field("connectDraft").set(page, draft.with(M, draft.in(M).withGesture(2)));
                call(page, "renderEditor", new Class<?>[]{String.class}, (Object) null);
                return null;
            });
            test.waitForIdleSync();
            require(text(test, decor, "automation-edit-disconnects").endsWith("Not saved")
                    && text(test, decor, "automation-edit-connects").endsWith("Not saved"), "Both tabs keep their drafts");
            tap(test, decor, "automation-header-save");
            require(DisconnectAutomation.load(context).closeApps()
                    && ConnectAutomation.modes(context, ConnectAutomation.Trigger.CONNECT).in(M).gestureSet(),
                    "Save keeps both tabs");
        } finally {
            close(test, page);
        }
    }

    private static void mode3dEditor(Instrumentation test, Context context) throws Exception {
        ConnectAutomation.save(context, ConnectAutomation.Trigger.MODE3D_START, ConnectAutomation.DEFAULT_MODES);
        ConnectAutomation.save(context, ConnectAutomation.Trigger.MODE3D_END, ConnectAutomation.DEFAULT_MODES);
        Activity page = open(test, context, null);
        View decor = page.getWindow().getDecorView();
        try {
            tap(test, decor, "automation-mode3d-card");
            require("When 3D display mode starts".equals(text(test, decor, "automation-connect-trigger")),
                    "The 3D card opens on Starts");
            tap(test, decor, "automation-edit-single");
            setApp(test, page);
            require(has(test, decor, CONNECT_SINGLE) && has(test, decor, "automation-3d-start-enable-ai3d"),
                    "Starts keeps its rows, with Enable AI 3D after the app opens");
            require(has(test, decor, "automation-edit-starts", "automation-edit-ends"), "Starts | Ends");
            tap(test, decor, "automation-edit-ends");
            require("When 3D display mode ends".equals(text(test, decor, "automation-connect-trigger")),
                    "Ends: its own title");
            setApp(test, page);
            require(has(test, decor, CONNECT_SINGLE) && lacks(test, decor, "automation-3d-start-enable-ai3d"),
                    "Ends has the same rows without Enable AI 3D");
            tap(test, decor, "automation-edit-multi");
            require(has(test, decor, CONNECT_MULTI), "...and its Multi-window rows");
            tap(test, decor, "automation-edit-starts");
            tap(test, decor, "automation-edit-single");  // The tab lines follow the selected window mode
            require(text(test, decor, "automation-edit-starts").endsWith("Not saved")
                    && text(test, decor, "automation-edit-ends").endsWith("Not saved"), "Each tab keeps its draft");
            picture(test, page, "mode3d");
            tap(test, decor, "automation-header-save");
            require(!ConnectAutomation.modes(context, ConnectAutomation.Trigger.MODE3D_START).in(S).app().isEmpty()
                    && !ConnectAutomation.modes(context, ConnectAutomation.Trigger.MODE3D_END).in(S).app().isEmpty(),
                    "Save keeps both tabs");
        } finally {
            close(test, page);
        }
    }

    /** An app in the open tab's Single-window draft. */
    private static void setApp(Instrumentation test, Activity page) throws Exception {
        onMain(test, () -> {
            ConnectAutomation.Modes draft = (ConnectAutomation.Modes) field("connectDraft").get(page);
            field("connectDraft").set(page, draft.with(S, draft.in(S).withApps(List.of(APP))));
            call(page, "renderEditor", new Class<?>[]{String.class}, (Object) null);
            return null;
        });
        test.waitForIdleSync();
    }

    // ---- The list's two cards ----

    private static void cards(Instrumentation test, Context context) throws Exception {
        PerAppAutomationSettings.setCardDetails(context, true);  // Earlier resets restore the default (off)
        DisconnectAutomation.save(context, DisconnectAutomation.DEFAULT.withCloseApps(true));
        Activity page = open(test, context, null);
        View decor = page.getWindow().getDecorView();
        try {
            require(has(test, decor, "automation-connect-card", "automation-mode3d-card")
                    && lacks(test, decor, "automation-disconnect-card", "automation-mode3d-start-card",
                    "automation-mode3d-end-card"), "One External display card and one 3D display mode card");
            String display = text(test, decor, "automation-connect-card", "automation-display-summary");
            require(display.startsWith("Connects · ") && display.contains("\nDisconnects · Close display apps"),
                    "The External display card has a line per tab: " + display);
            String mode3d = text(test, decor, "automation-mode3d-card", "automation-display-summary");
            require(mode3d.startsWith("Starts · ") && mode3d.contains("\nEnds · "), "The 3D card too: " + mode3d);
            require("External display".equals(text(test, decor, "automation-connect-card", "automation-display-title"))
                    && "3D display mode".equals(text(test, decor, "automation-mode3d-card", "automation-display-title")),
                    "Their titles");
            picture(test, page, "cards");
            // One switch for all its tabs.
            onMain(test, () -> {
                ((android.widget.Switch) decor.findViewWithTag("automation-connect-card")
                        .findViewWithTag("automation-connect-switch")).setChecked(false);
                return null;
            });
            test.waitForIdleSync();
            require(!DisconnectAutomation.load(context).on()
                    && !ConnectAutomation.modes(context, ConnectAutomation.Trigger.CONNECT).on(),
                    "Turning the card off turns off both tabs");
            onMain(test, () -> {
                ((android.widget.Switch) decor.findViewWithTag("automation-connect-card")
                        .findViewWithTag("automation-connect-switch")).setChecked(true);
                return null;
            });
            test.waitForIdleSync();
            require(DisconnectAutomation.load(context).on()
                    && ConnectAutomation.modes(context, ConnectAutomation.Trigger.CONNECT).on(), "...and back on");
            // The 3D card's menu runs either tab.
            onMain(test, () -> decor.findViewWithTag("automation-mode3d-card").findViewWithTag("automation-connect-more")
                    .performClick());
            test.waitForIdleSync();
            require(onMain(test, () -> globalTagged("automation-menu-run-start") != null
                    && globalTagged("automation-menu-run-end") != null && globalTagged("automation-menu-clear") != null),
                    "The 3D card's menu offers Run now for Starts and for Ends, and Clear actions");
            onMain(test, () -> {
                android.widget.PopupWindow menu = (android.widget.PopupWindow) field("cardMenu").get(page);
                if (menu != null) menu.dismiss();
                return null;
            });
            test.waitForIdleSync();
            // The filters: When it closes keeps the External display card (it closes the glasses' apps).
            onMain(test, () -> {
                field("filterMask").setInt(page, PerAppAutomationsActivity.filterBit(9));
                call(page, "updateFilters", new Class<?>[]{});
                call(page, "renderList", new Class<?>[]{boolean.class}, true);
                return null;
            });
            test.waitForIdleSync();
            require(has(test, decor, "automation-connect-card") && lacks(test, decor, "automation-mode3d-card"),
                    "When it closes shows the External display card");
            onMain(test, () -> {
                field("filterMask").setInt(page, 0);
                call(page, "updateFilters", new Class<?>[]{});
                call(page, "renderList", new Class<?>[]{boolean.class}, true);
                return null;
            });
            test.waitForIdleSync();
            // Recent runs names the new automations.
            AutomationResults.Result result = new AutomationResults.Result(System.currentTimeMillis(),
                    AutomationResults.APPLIED, AutomationResults.NONE, 2);
            String disconnect = (String) onMain(test, () -> call(page, "recentTitle",
                    new Class<?>[]{PerAppAutomationsActivity.RecentRun.class}, new PerAppAutomationsActivity.RecentRun(
                            DisconnectAutomation.RESULT_KEY, DisconnectAutomation.RESULT_CLOSE, result)));
            require(disconnect.equals("When an external display disconnects · Close apps on the external display"),
                    "Recent runs: " + disconnect);
            String groupRun = (String) onMain(test, () -> call(page, "recentTitle",
                    new Class<?>[]{PerAppAutomationsActivity.RecentRun.class}, new PerAppAutomationsActivity.RecentRun(
                            AutomationGroups.closeKey("g7"), AutomationResults.CLOSES, result)));
            require(groupRun.startsWith("App group · When it closes"), "Recent runs: " + groupRun);
            require(AutomationRunner.name(context, DisconnectAutomation.RESULT_KEY).equals("When an external display disconnects")
                    && AutomationRunner.name(context, AutomationGroups.closeKey("g7")).equals("App group"),
                    "The run popup names them");
        } finally {
            close(test, page);
            DisconnectAutomation.clear(context);
        }
    }

    private static String text(Instrumentation test, View decor, String card, String tag) throws Exception {
        return onMain(test, () -> {
            View view = decor.findViewWithTag(card).findViewWithTag(tag);
            return view instanceof TextView label ? label.getText().toString().replace(NBSP, ' ') : "";
        });
    }

    private static View globalTagged(String tag) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            if (!window.isShown()) continue;
            View found = window.findViewWithTag(tag);
            if (found != null && found.isShown()) return found;
        }
        return null;
    }

    private static void picture(Instrumentation test, Activity activity, String name) throws Exception {
        View decor = activity.getWindow().getDecorView();
        java.util.concurrent.CountDownLatch drawn = new java.util.concurrent.CountDownLatch(1);
        onMain(test, () -> { decor.getViewTreeObserver().registerFrameCommitCallback(drawn::countDown); decor.invalidate(); return null; });
        require(drawn.await(4, java.util.concurrent.TimeUnit.SECONDS), "Preview frame was not drawn");
        Bitmap image = Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888);
        java.util.concurrent.CompletableFuture<Integer> copied = new java.util.concurrent.CompletableFuture<>();
        android.view.PixelCopy.request(activity.getWindow(), image, copied::complete,
                new android.os.Handler(android.os.Looper.getMainLooper()));
        require(copied.get(4, java.util.concurrent.TimeUnit.SECONDS) == android.view.PixelCopy.SUCCESS, "Preview copy");
        File folder = new File(test.getTargetContext().getExternalFilesDir(null), "audit/editors1083");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            require(image.compress(Bitmap.CompressFormat.PNG, 100, out), "Preview saved");
        } finally {
            image.recycle();
        }
    }

    private Editors1083Checks() {}
}
