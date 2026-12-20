package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * An app's draft moved to another app: Save compares the group actions it skips with what that app skipped when the
 * draft moved there (also across a recreated page), so one skipped there meanwhile stays. Synthetic packages only.
 */
final class MovedDraft1086Checks {
    private static final String FROM = "com.example.moves1086.from", TO = "com.example.moves1086.to";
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

    /** Both, for 1086. */
    static String run(Instrumentation test) throws Exception {
        checks = 0;
        Context context = test.getTargetContext();
        try {
            moved(test, context, false);
            moved(test, context, true);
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
        return checks + " checks: a draft moved to another app keeps the group action skipped there meanwhile, "
                + "also after a recreated page";
    }

    /** Without a recreated page, which earlier builds can run too (for comparison). */
    static String runMoveOnly(Instrumentation test) throws Exception {
        checks = 0;
        Context context = test.getTargetContext();
        try {
            moved(test, context, false);
        } finally {
            clear(context);
        }
        return checks + " checks: a draft moved to another app";
    }

    private static void clear(Context context) {
        for (String pkg : new String[]{FROM, TO}) {
            PerAppAutomationSettings.Rule stored = stored(context, pkg);
            PerAppAutomationSettings.remove(context, pkg, stored);
            AutomationGroups.saveSkips(context, pkg, Set.of());
            AutomationNames.set(context, pkg, "");
            PerAppAutomationSettings.setTurnedOff(context, pkg, false);
        }
    }

    private static PerAppAutomationSettings.Rule stored(Context context, String pkg) {
        return PerAppAutomationSettings.load(context).getOrDefault(pkg, PerAppAutomationSettings.DEFAULT);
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

    private static void waitSaved(Instrumentation test, Activity page) throws Exception {
        for (int i = 0; i < 50; i++) {
            test.waitForIdleSync();
            if (!onMain(test, () -> (Boolean) get(page, "saving"))) return;
            SystemClock.sleep(100L);
        }
        require(false, "The save finishes");
    }

    private static void moved(Instrumentation test, Context context, boolean recreate) throws Exception {
        clear(context);
        PerAppAutomationSettings.Rule start = PerAppAutomationSettings.DEFAULT
                .withPosition(WindowPositionRules.CENTER).withGesture(2);
        require(PerAppAutomationSettings.save(context, FROM, PerAppAutomationSettings.DEFAULT, start), "Starting rule saved");
        String mine = AutomationGroups.FIELDS.get(0), elsewhere = AutomationGroups.FIELDS.get(1);
        Activity page = test.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, FROM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        test.waitForIdleSync();
        try {
            Activity first = page;
            onMain(test, () -> {
                call(first, "moveDraftTo", new Class<?>[]{String.class}, TO);
                set(first, "skipDraft", Set.of(mine));
                call(first, "draftChanged", new Class<?>[0]);
                return null;
            });
            require(onMain(test, () -> TO.equals(get(first, "selectedPackage")) && FROM.equals(get(first, "savedPackage"))),
                    "The draft moved to the other app");
            // Skipped there elsewhere after the move (before the page is made again, when it is).
            require(AutomationGroups.saveSkips(context, TO, Set.of(elsewhere)), "A group action skipped there elsewhere");
            if (recreate) {
                page = recreate(test, page);
                Activity second = page;
                require(onMain(test, () -> TO.equals(get(second, "selectedPackage")) && FROM.equals(get(second, "savedPackage"))
                                && ((Set<?>) get(second, "skipDraft")).equals(Set.of(mine))),
                        "The moved draft is open again, with the group actions it skips");
            }
            Activity shown = page;
            onMain(test, () -> shown.getWindow().getDecorView().findViewWithTag("automation-header-save").performClick());
            waitSaved(test, page);
            require(stored(context, TO).gesture() == 2 && !stored(context, FROM).configured(), "Save moves the rule");
            require(AutomationGroups.skips(context, TO).contains(mine), "...with the group action this draft skips");
            require(AutomationGroups.skips(context, TO).contains(elsewhere),
                    "...and keeps the one skipped there meanwhile" + (recreate ? " (after a recreated page)" : ""));
        } finally {
            Activity last = page;
            onMain(test, () -> { last.finish(); return null; });
            test.waitForIdleSync();
        }
    }
}
