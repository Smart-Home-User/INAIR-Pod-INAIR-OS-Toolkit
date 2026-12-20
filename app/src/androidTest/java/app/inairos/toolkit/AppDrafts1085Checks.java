package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * An app's automation editor across a recreated page: its unsaved changes (also the group actions it skips) come back
 * with what it opened with, so Save keeps a change made elsewhere meanwhile; a page made again during a save opens on
 * the list; a draft without its starting point opens as saved. Synthetic package only; no helper runs.
 */
final class AppDrafts1085Checks {
    private static final String APP = "com.example.drafts1085.app";
    private static final int S = PerAppAutomationSettings.SINGLE, M = PerAppAutomationSettings.MULTI;
    private static int checks;

    private static void require(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        checks++;
    }

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }

    private static Object get(Activity page, String name) throws Exception {
        Field f = PerAppAutomationsActivity.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(page);
    }

    private static void set(Activity page, String name, Object value) throws Exception {
        Field f = PerAppAutomationsActivity.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(page, value);
    }

    private static Object call(Activity page, String name, Class<?>[] types, Object... args) throws Exception {
        Method m = PerAppAutomationsActivity.class.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(page, args);
    }

    /** Everything, for 1085. */
    static String run(Instrumentation test) throws Exception {
        checks = 0;
        Context context = test.getTargetContext();
        try {
            recreated(test, context);
            duringSave(test, context);
            startingPoint();
            turnedOffElsewhere(context);
        } catch (AssertionError failure) {
            throw failure;
        } catch (Throwable failure) {
            Throwable cause = failure;
            while ((cause instanceof java.lang.reflect.InvocationTargetException
                    || cause instanceof java.util.concurrent.ExecutionException) && cause.getCause() != null) {
                cause = cause.getCause();
            }
            if (cause instanceof AssertionError assertion) throw assertion;
            throw new AssertionError(cause.toString(), failure);
        } finally {
            clear(context);
        }
        return checks + " checks: an app's editor keeps its unsaved changes, skipped group actions and starting point across "
                + "a recreated page, so Save keeps a change made elsewhere; a page made again during a save opens on the list; "
                + "a draft without its starting point opens as saved";
    }

    /** Only the recreated app editor, which earlier builds can run too (for comparison). */
    static String runRecreatedOnly(Instrumentation test) throws Exception {
        checks = 0;
        Context context = test.getTargetContext();
        try {
            recreated(test, context);
        } finally {
            clear(context);
        }
        return checks + " checks: an app's editor across a recreated page";
    }

    private static void clear(Context context) {
        PerAppAutomationSettings.Rule stored = PerAppAutomationSettings.load(context)
                .getOrDefault(APP, PerAppAutomationSettings.DEFAULT);
        PerAppAutomationSettings.remove(context, APP, stored);
        AutomationGroups.saveSkips(context, APP, Set.of());
        AutomationNames.set(context, APP, "");
    }

    private static PerAppAutomationSettings.Rule stored(Context context) {
        return PerAppAutomationSettings.load(context).getOrDefault(APP, PerAppAutomationSettings.DEFAULT);
    }

    private static Activity open(Instrumentation test, Context context) {
        Activity page = test.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, APP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        test.waitForIdleSync();
        return page;
    }

    private static Activity recreate(Instrumentation test, Activity page) throws Exception {
        Instrumentation.ActivityMonitor monitor = test.addMonitor(PerAppAutomationsActivity.class.getName(), null, false);
        try {
            onMain(test, () -> { page.recreate(); return null; });
            Activity fresh = test.waitForMonitorWithTimeout(monitor, 10_000L);
            require(fresh != null && fresh != page, "The page is made again");
            test.waitForIdleSync();
            return fresh;
        } finally {
            test.removeMonitor(monitor);
        }
    }

    private static void close(Instrumentation test, Activity page) throws Exception {
        onMain(test, () -> { page.finish(); return null; });
        test.waitForIdleSync();
    }

    private static void waitSaved(Instrumentation test, Activity page) throws Exception {
        for (int i = 0; i < 50; i++) {
            test.waitForIdleSync();
            if (!onMain(test, () -> (Boolean) get(page, "saving"))) return;
            SystemClock.sleep(100L);
        }
        require(false, "The app's save finishes");
    }

    private static void recreated(Instrumentation test, Context context) throws Exception {
        clear(context);
        PerAppAutomationSettings.Rule start = PerAppAutomationSettings.DEFAULT
                .withPosition(WindowPositionRules.CENTER).withGesture(2);
        require(PerAppAutomationSettings.save(context, APP, PerAppAutomationSettings.DEFAULT, start), "Starting rule saved");
        String skipped = AutomationGroups.FIELDS.get(0), elsewhereSkip = AutomationGroups.FIELDS.get(1);
        Activity page = open(test, context);
        try {
            Activity first = page;
            onMain(test, () -> {
                PerAppAutomationSettings.Rule draft = (PerAppAutomationSettings.Rule) get(first, "draft");
                set(first, "draft", draft.withGesture(M, 3));
                set(first, "nameDraft", "Reading");
                set(first, "skipDraft", Set.of(skipped));
                call(first, "draftChanged", new Class<?>[0]);
                return null;
            });
            // Changed elsewhere meanwhile, in a field this editor didn't touch.
            PerAppAutomationSettings.Rule now = stored(context);
            require(PerAppAutomationSettings.save(context, APP, now, now.withGesture(S, 4)), "A change made elsewhere");
            require(AutomationGroups.saveSkips(context, APP, Set.of(elsewhereSkip)), "...and a group action skipped elsewhere");
            page = recreate(test, page);
            Activity second = page;
            require(onMain(test, () -> APP.equals(get(second, "selectedPackage"))), "The app's editor is open again");
            require(onMain(test, () -> ((PerAppAutomationSettings.Rule) get(second, "draft")).gestureMulti() == 3
                            && "Reading".equals(get(second, "nameDraft"))),
                    "...with its unsaved changes");
            require(onMain(test, () -> ((Set<?>) get(second, "skipDraft")).contains(skipped)),
                    "...including the group actions it skips");
            require(onMain(test, () -> ((PerAppAutomationSettings.Rule) get(second, "saved")).gesture() == 2
                            && ((Set<?>) get(second, "skipSaved")).isEmpty()),
                    "...and what it opened with");
            require(onMain(test, () -> (Boolean) call(second, "hasUnsavedChanges", new Class<?>[0])), "...still not saved");
            onMain(test, () -> second.getWindow().getDecorView().findViewWithTag("automation-header-save").performClick());
            waitSaved(test, page);
            PerAppAutomationSettings.Rule after = stored(context);
            require(after.gesture() == 4, "Save keeps the change made elsewhere (Single-window gesture " + after.gesture() + ")");
            require(after.gestureMulti() == 3 && "Reading".equals(AutomationNames.get(context, APP))
                    && AutomationGroups.skips(context, APP).contains(skipped), "...and saves every unsaved change");
            require(AutomationGroups.skips(context, APP).contains(elsewhereSkip),
                    "...and keeps the group action skipped elsewhere (only its own switches are applied)");
        } finally {
            close(test, page);
        }
    }

    private static void duringSave(Instrumentation test, Context context) throws Exception {
        clear(context);
        Activity page = open(test, context);
        try {
            Activity first = page;
            onMain(test, () -> {
                PerAppAutomationSettings.Rule draft = (PerAppAutomationSettings.Rule) get(first, "draft");
                set(first, "draft", draft.withGesture(M, 3));
                call(first, "draftChanged", new Class<?>[0]);
                set(first, "saving", true);  // As if a save were still going
                return null;
            });
            page = recreate(test, page);
            Activity second = page;
            require(onMain(test, () -> get(second, "selectedPackage") == null && get(second, "editingGroup") == null
                            && !(Boolean) get(second, "connectSelected")),
                    "A page made again during a save opens on the list, which shows the result");
        } finally {
            close(test, page);
        }
    }

    /** A save without actions, from an editor that opened before the rule existed, leaves a rule saved elsewhere as it is. */
    private static void turnedOffElsewhere(Context context) {
        clear(context);
        PerAppAutomationSettings.Rule elsewhere = PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER);
        require(PerAppAutomationSettings.save(context, APP, PerAppAutomationSettings.DEFAULT, elsewhere)
                && PerAppAutomationSettings.setTurnedOff(context, APP, true), "A rule saved and turned off elsewhere");
        require(PerAppAutomationSettings.save(context, APP, PerAppAutomationSettings.DEFAULT, PerAppAutomationSettings.DEFAULT),
                "A save from an editor that opened before it (skipped group actions only)");
        require(PerAppAutomationSettings.turnedOff(context).contains(APP) && stored(context).position() == WindowPositionRules.CENTER,
                "...leaves that rule and its switch as they were");
        PerAppAutomationSettings.Rule now = stored(context);
        require(PerAppAutomationSettings.remove(context, APP, PerAppAutomationSettings.DEFAULT) && !stored(context).configured()
                && !PerAppAutomationSettings.turnedOff(context).contains(APP), "Remove automation clears what is stored now");
        require(now.configured(), "(it was configured)");
    }

    /** The starting point that comes back with a draft is checked; without it the editor opens as saved. */
    private static void startingPoint() throws Exception {
        Method opened = PerAppAutomationsActivity.class.getDeclaredMethod("appOpened", Bundle.class, String.class);
        opened.setAccessible(true);
        Method putRule = PerAppAutomationsActivity.class.getDeclaredMethod("putRule", Bundle.class,
                PerAppAutomationSettings.Rule.class);
        putRule.setAccessible(true);
        PerAppAutomationSettings.Rule rule = PerAppAutomationSettings.DEFAULT.withGesture(2);
        Bundle good = new Bundle();
        good.putString("package", APP);
        putRule.invoke(null, good, rule);
        good.putStringArrayList("companions", new ArrayList<>());
        good.putStringArrayList("closes", AppCloseAutomations.draftRows(APP, rule.closes()));
        good.putString("name", "Reading");
        good.putIntArray("leave", new int[]{GestureLeave.EARLIER, GestureLeave.EARLIER});
        good.putBoolean("let_finish", true);
        good.putStringArrayList("skips", new ArrayList<>(List.of(AutomationGroups.FIELDS.get(0))));
        Bundle state = new Bundle();
        state.putBundle("automation_app_opened", good);
        Object back = opened.invoke(null, state, APP);
        require(back != null, "A complete starting point comes back");
        require(opened.invoke(null, state, "com.example.drafts1085.other") == null, "...only for its own app");
        require(opened.invoke(null, new Bundle(), APP) == null, "A missing starting point doesn't");
        Bundle badLeave = new Bundle(good);
        badLeave.putIntArray("leave", new int[]{99});
        state.putBundle("automation_app_opened", badLeave);
        require(opened.invoke(null, state, APP) == null, "...nor one with a malformed choice");
        Bundle badSkips = new Bundle(good);
        badSkips.putStringArrayList("skips", new ArrayList<>(List.of("not-a-field")));
        state.putBundle("automation_app_opened", badSkips);
        require(opened.invoke(null, state, APP) == null, "...nor one with an unknown group action");
        Bundle missing = new Bundle(good);
        missing.remove("automation_fan");
        state.putBundle("automation_app_opened", missing);
        require(opened.invoke(null, state, APP) == null, "...nor one with a rule field missing");
    }
}
