package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * A display card saved in one write (Save, the card's switch, Clear actions; nothing written when a tab changed
 * elsewhere or one tab can't be saved), a group's own data in one write, and the External display, 3D display mode and
 * group editors keeping their unsaved changes (and what they opened with) when the page is made again. Synthetic
 * packages only; no helper runs and no app is opened.
 */
final class Drafts1084Checks {
    private static final String APP = "com.example.drafts.app", OTHER = "com.example.drafts.other";
    private static final int S = PerAppAutomationSettings.SINGLE, M = PerAppAutomationSettings.MULTI;
    private static final ConnectAutomation.Trigger CONNECT = ConnectAutomation.Trigger.CONNECT,
            START = ConnectAutomation.Trigger.MODE3D_START, END = ConnectAutomation.Trigger.MODE3D_END;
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

    static String run(Instrumentation test) throws Exception {
        checks = 0;
        Context context = test.getTargetContext();
        SharedPreferences store = context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
        SharedPreferences groupStore = context.getSharedPreferences(AutomationGroups.STORE, Context.MODE_PRIVATE);
        Map<String, Object> kept = new HashMap<>(store.getAll()), keptGroups = new HashMap<>(groupStore.getAll());
        try {
            model();
            cardStorage(context);
            groupStorage(context);
            displayRecreated(test, context);
            mode3dRecreated(test, context);
            groupRecreated(test, context);
        } catch (AssertionError failure) {
            throw failure;
        } catch (Throwable failure) {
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
        return checks + " checks: display card Save, switch and Clear in one write (refused when changed elsewhere, "
                + "nothing written when a tab can't be saved), a group's data in one write, and the External display, 3D "
                + "and group editors keeping unsaved changes and their starting point across a recreated page";
    }

    /** Only the External display editor across a recreated page, with what earlier builds have (for comparison). */
    static String runRecreatedOnly(Instrumentation test) throws Exception {
        checks = 0;
        Context context = test.getTargetContext();
        SharedPreferences store = context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
        Map<String, Object> kept = new HashMap<>(store.getAll());
        try {
            displayRecreated(test, context);
        } finally {
            restore(store, kept);
        }
        return checks + " checks: the External display editor keeps its unsaved changes across a recreated page";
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

    // ---- Pure model: an editor's draft in its saved page state ----

    private static void model() {
        ConnectAutomation.Rule many = ConnectAutomation.DEFAULT.withApps(List.of(APP, OTHER)).withGesture(2).withFan(1)
                .withWait(7).withWaitAfterApp(3).withDesktopFirst(true).withRecenter(true).withWaitAfterDesktop(4)
                .withWaitAfterRecenter(5).withOpen(ConnectAutomation.APP_DRAWER).withWaitAfterShow(6)
                .withSkipDrawerWhenOpen(false).withOn(false);
        require(many.equals(ConnectAutomation.fromDraftFields(ConnectAutomation.draftFields(many))),
                "A rule with every field set comes back the same");
        ConnectAutomation.Rule single = ConnectAutomation.DEFAULT.withApp(APP)
                .withExistingApp(ConnectAutomation.ExistingApp.CLOSE_OTHERS);
        ConnectAutomation.Rule ai3d = ConnectAutomation.DEFAULT.withApp(APP).withAi3d(true);
        require(single.equals(ConnectAutomation.fromDraftFields(ConnectAutomation.draftFields(single)))
                && ai3d.enableAi3d() && ai3d.equals(ConnectAutomation.fromDraftFields(ConnectAutomation.draftFields(ai3d)))
                && ConnectAutomation.DEFAULT.equals(ConnectAutomation.fromDraftFields(
                        ConnectAutomation.draftFields(ConnectAutomation.DEFAULT))),
                "...also When already open, Enable AI 3D and an empty rule");
        ArrayList<String> fields = ConnectAutomation.draftFields(many);
        require(ConnectAutomation.fromDraftFields(null) == null
                && ConnectAutomation.fromDraftFields(fields.subList(0, 14)) == null
                && ConnectAutomation.fromDraftFields(replaced(fields, 2, "2")) == null
                && ConnectAutomation.fromDraftFields(replaced(fields, 1, "99")) == null
                && ConnectAutomation.fromDraftFields(replaced(fields, 5, "99999")) == null
                && ConnectAutomation.fromDraftFields(replaced(fields, 14, "NOPE")) == null
                && ConnectAutomation.fromDraftFields(replaced(fields, 15, "bad pkg")) == null
                && ConnectAutomation.fromDraftFields(replaced(fields, 0, "x")) == null,
                "A malformed draft is refused (the saved actions show instead)");
        Bundle state = new Bundle();
        ConnectAutomation.Modes modes = ConnectAutomation.DEFAULT_MODES.with(M, many).with(S, single);
        PerAppAutomationsActivity.putModes(state, "k", modes);
        require(modes.equals(PerAppAutomationsActivity.restoredModes(state, "k", ConnectAutomation.DEFAULT_MODES))
                && ConnectAutomation.DEFAULT_MODES.equals(PerAppAutomationsActivity.restoredModes(new Bundle(), "k",
                        ConnectAutomation.DEFAULT_MODES)), "Both window modes come back (missing: the fallback)");
        DisconnectAutomation.Rule unused = DisconnectAutomation.DEFAULT.withWait(15).withShow(AppPreferences.WidgetPage.CLOCK.id);
        require(unused.equals(PerAppAutomationsActivity.restoredDisconnect(
                        PerAppAutomationsActivity.disconnectFields(unused), DisconnectAutomation.DEFAULT))
                && DisconnectAutomation.DEFAULT.equals(PerAppAutomationsActivity.restoredDisconnect(
                        new int[]{1, 1, 5, 9999}, DisconnectAutomation.DEFAULT)),
                "The Disconnects draft comes back, also a wait left on a switched-off close");
        Bundle mismatched = new Bundle();
        PerAppAutomationsActivity.putModes(mismatched, "k", new ConnectAutomation.Modes(ConnectAutomation.DEFAULT.withFan(2),
                ConnectAutomation.DEFAULT));
        require(PerAppAutomationsActivity.restoredModes(mismatched, "k", null) == null,
                "Window modes that disagree on the shared fan mode aren't brought back");
        Bundle odd = new Bundle();
        ArrayList<Object> mixed = new ArrayList<>(List.of("a", 3));
        @SuppressWarnings("unchecked") ArrayList<String> unchecked = (ArrayList<String>) (ArrayList<?>) mixed;
        odd.putStringArrayList("k", unchecked);
        require(PerAppAutomationsActivity.strings(odd, "k") == null && PerAppAutomationsActivity.strings(odd, "x") == null
                && PerAppAutomationsActivity.restoredModes(odd, "k", ConnectAutomation.DEFAULT_MODES)
                        .equals(ConnectAutomation.DEFAULT_MODES), "A saved list holding anything but text is refused");
        ConnectAutomation.Modes none = ConnectAutomation.DEFAULT_MODES,
                some = none.with(S, ConnectAutomation.DEFAULT.withGesture(2));
        require("Kept".equals(PerAppAutomationsActivity.savedName(none, none, "Kept", "Kept"))
                && PerAppAutomationsActivity.savedName(none, none, "Kept", "Other").isEmpty()
                && "New".equals(PerAppAutomationsActivity.savedName(none, some, "", "New"))
                && PerAppAutomationsActivity.savedName(some, none, "Old", "Old").isEmpty(),
                "An untouched tab keeps its name; a tab saved without actions has none");
        require(PerAppAutomationsActivity.triggerNamed("MODE3D_END") == END
                && PerAppAutomationsActivity.triggerNamed("NOPE") == null
                && PerAppAutomationsActivity.triggerNamed(null) == null, "The open editor's trigger by name");
    }

    private static ArrayList<String> replaced(List<String> fields, int index, String value) {
        ArrayList<String> out = new ArrayList<>(fields);
        out.set(index, value);
        return out;
    }

    // ---- A display card in one write ----

    private static ConnectAutomation.TabSave tab(ConnectAutomation.Trigger trigger, ConnectAutomation.Modes before,
            ConnectAutomation.Modes after, String name, boolean finish, boolean boot) {
        return new ConnectAutomation.TabSave(trigger, before, after, "", name, false, finish, false, boot);
    }

    private static void cardStorage(Context context) {
        resetCards(context);
        ConnectAutomation.Modes empty = ConnectAutomation.modes(context, CONNECT);
        ConnectAutomation.Modes desk = empty.with(M, empty.in(M).withGesture(2).withRecenter(true));
        DisconnectAutomation.Rule before = DisconnectAutomation.load(context);
        DisconnectAutomation.Rule closing = before.withCloseApps(true).withWait(10);
        require(ConnectAutomation.saveCard(context, List.of(tab(CONNECT, empty, desk, "Desk", true, true)), before, closing)
                        == ConnectAutomation.SAVED
                && ConnectAutomation.modes(context, CONNECT).equals(desk)
                && "Desk".equals(AutomationNames.get(context, CONNECT.resultKey))
                && ConnectAutomation.letFinish(context, CONNECT) && ConnectAutomation.atBoot(context)
                && DisconnectAutomation.load(context).equals(closing.withoutUnusedWaits()),
                "Save writes the Connects tab (actions, name, both choices) and Disconnects together");
        ConnectAutomation.Modes saved = ConnectAutomation.modes(context, CONNECT);
        require(ConnectAutomation.saveCard(context, List.of(new ConnectAutomation.TabSave(CONNECT, saved, saved, "Desk",
                        "Desk", true, true, true, true)), closing, closing) == ConnectAutomation.SAVED
                && ConnectAutomation.modes(context, CONNECT).equals(saved), "Nothing changed: nothing written");
        // Changed elsewhere since the editor opened: nothing is written, Disconnects included.
        ConnectAutomation.Modes elsewhere = saved.with(S, saved.in(S).withGesture(3));
        ConnectAutomation.save(context, CONNECT, elsewhere);
        require(ConnectAutomation.saveCard(context, List.of(new ConnectAutomation.TabSave(CONNECT, saved,
                        saved.with(M, saved.in(M).withGesture(1)), "Desk", "Desk", true, true, true, true)),
                        closing.withoutUnusedWaits(), closing.withWait(30)) == ConnectAutomation.CHANGED_ELSEWHERE
                && ConnectAutomation.modes(context, CONNECT).equals(elsewhere)
                && DisconnectAutomation.load(context).delay() == 10,
                "A tab changed elsewhere refuses the whole save");
        AutomationNames.set(context, CONNECT.resultKey, "Couch");
        require(ConnectAutomation.saveCard(context, List.of(new ConnectAutomation.TabSave(CONNECT, elsewhere,
                        elsewhere.with(M, elsewhere.in(M).withGesture(1)), "Desk", "Desk", true, true, true, true)),
                        null, null) == ConnectAutomation.CHANGED_ELSEWHERE
                && "Couch".equals(AutomationNames.get(context, CONNECT.resultKey)),
                "...also when only its name changed elsewhere");
        ConnectAutomation.setLetFinish(context, CONNECT, false);
        require(ConnectAutomation.saveCard(context, List.of(new ConnectAutomation.TabSave(CONNECT, elsewhere,
                        elsewhere.with(M, elsewhere.in(M).withGesture(1)), "Couch", "Couch", true, true, true, true)),
                        null, null) == ConnectAutomation.CHANGED_ELSEWHERE,
                "...or its If it starts again choice");
        // One tab that can't be saved: the card's other tab isn't written either (one write).
        ConnectAutomation.Modes start = ConnectAutomation.modes(context, START), end = ConnectAutomation.modes(context, END);
        ConnectAutomation.Modes badEnd = end.with(M, ConnectAutomation.DEFAULT.withApps(List.of(APP, OTHER)));
        require(!badEnd.in(M).extraApps().isEmpty()
                && ConnectAutomation.saveCard(context, List.of(tab(START, start, start.with(S, start.in(S).withGesture(2)),
                        "Movies", true, false), tab(END, end, badEnd, "", false, false)), null, null)
                        == ConnectAutomation.NOT_SAVED
                && ConnectAutomation.modes(context, START).equals(start)
                && AutomationNames.get(context, START.resultKey).isEmpty() && !ConnectAutomation.letFinish(context, START),
                "A tab that can't be saved keeps the other tab from being written");
        require(ConnectAutomation.saveCard(context, List.of(tab(START, start, start.with(S, start.in(S).withGesture(2)),
                        "Movies", true, false), tab(END, end, end.with(M, end.in(M).withRecenter(true)), "", false, false)),
                        null, null) == ConnectAutomation.SAVED
                && ConnectAutomation.modes(context, START).in(S).gesture() == 2
                && ConnectAutomation.modes(context, END).in(M).recenter()
                && "Movies".equals(AutomationNames.get(context, START.resultKey)),
                "Both 3D tabs save together");
        // The card's switch: every tab, also one with nothing set, and Disconnects.
        require(ConnectAutomation.setCardOn(context, List.of(START, END), false, false)
                && !ConnectAutomation.modes(context, START).on() && !ConnectAutomation.modes(context, END).on()
                && DisconnectAutomation.load(context).on(), "The 3D card's switch turns both tabs off (not Disconnects)");
        require(ConnectAutomation.setCardOn(context, List.of(CONNECT), true, false)
                && !ConnectAutomation.modes(context, CONNECT).on() && !DisconnectAutomation.load(context).on()
                && ConnectAutomation.modes(context, CONNECT).in(S).gesture() == 3,
                "The External display card's switch turns Connects and Disconnects off, keeping their actions");
        // Clear actions: actions and names go, each tab's on/off stays.
        require(ConnectAutomation.clearCard(context, List.of(CONNECT), true)
                && !ConnectAutomation.modes(context, CONNECT).configured() && !ConnectAutomation.modes(context, CONNECT).on()
                && AutomationNames.get(context, CONNECT.resultKey).isEmpty()
                && !DisconnectAutomation.load(context).configured() && !DisconnectAutomation.load(context).on(),
                "Clear actions clears both tabs and the name, keeping them off");
        require(ConnectAutomation.setCardOn(context, List.of(CONNECT), true, true)
                && ConnectAutomation.setCardOn(context, List.of(START, END), false, true)
                && ConnectAutomation.modes(context, CONNECT).on() && DisconnectAutomation.load(context).on()
                && ConnectAutomation.modes(context, START).on(), "...and the switch turns them back on");
        resetCards(context);
    }

    private static void resetCards(Context context) {
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values()) {
            ConnectAutomation.save(context, trigger, ConnectAutomation.DEFAULT_MODES);
            AutomationNames.set(context, trigger.resultKey, "");
            ConnectAutomation.setLetFinish(context, trigger, false);
        }
        ConnectAutomation.setAtBoot(context, false);
        DisconnectAutomation.clear(context);
    }

    // ---- A group's own data in one write ----

    private static void groupStorage(Context context) {
        AutomationGroups.removeAll(context);
        int[] early = {GestureLeave.EARLIER, GestureLeave.EARLIER};
        AutomationGroups.Group group = new AutomationGroups.Group("g1", "Videos", true, "", List.of(APP),
                PerAppAutomationSettings.DEFAULT);
        require(AutomationGroups.saveEdited(context, group, null, true, false, early, early)
                && AutomationGroups.letFinishGroups(context).contains("g1")
                && AutomationGroups.find(AutomationGroups.load(context), "g1") != null,
                "A new group saves with its If it starts again choice");
        // A group that can't be stored (no name): nothing of it stays, its choices included.
        AutomationGroups.Group nameless = new AutomationGroups.Group("g2", "", true, "", List.of(OTHER),
                PerAppAutomationSettings.DEFAULT);
        int[] later = {GestureLeave.KEEP, GestureLeave.NATIVE};
        require(!AutomationGroups.saveEdited(context, nameless, null, true, false, later, early)
                && AutomationGroups.find(AutomationGroups.load(context), "g2") == null
                && !AutomationGroups.letFinishGroups(context).contains("g2")
                && GestureLeave.get(context, "g2")[0] == GestureLeave.EARLIER
                && AutomationGroups.letFinishGroups(context).contains("g1"),
                "A group that can't be saved leaves no choices behind (and the others as they were)");
        AutomationGroups.removeAll(context);
    }

    // ---- Editors across a recreated page ----

    private static Activity open(Instrumentation test, Context context) {
        Intent intent = new Intent(context, PerAppAutomationsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Activity page = test.startActivitySync(intent);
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

    private static void tap(Instrumentation test, Activity page, String tag) throws Exception {
        require(onMain(test, () -> {
            View view = page.getWindow().getDecorView().findViewWithTag(tag);
            return view != null && view.performClick();
        }), "Tap " + tag);
        test.waitForIdleSync();
    }

    private static String text(Instrumentation test, Activity page, String tag) throws Exception {
        return onMain(test, () -> {
            View view = page.getWindow().getDecorView().findViewWithTag(tag);
            return view instanceof TextView label ? label.getText().toString() : "";
        });
    }

    private static boolean unsaved(Instrumentation test, Activity page) throws Exception {
        return onMain(test, () -> (Boolean) call(page, "hasUnsavedChanges", new Class<?>[0]));
    }

    /** Until the group's save (on its own thread) is done. */
    private static void waitSaved(Instrumentation test, Activity page) throws Exception {
        for (int i = 0; i < 50; i++) {
            test.waitForIdleSync();
            if (!onMain(test, () -> (Boolean) get(page, "saving"))) return;
            SystemClock.sleep(100L);
        }
        require(false, "The group's save finishes");
    }

    private static void render(Instrumentation test, Activity page) throws Exception {
        onMain(test, () -> call(page, "renderEditor", new Class<?>[]{String.class}, (Object) null));
        test.waitForIdleSync();
    }

    private static void displayRecreated(Instrumentation test, Context context) throws Exception {
        resetCards(context);
        ConnectAutomation.Modes empty = ConnectAutomation.modes(context, CONNECT);
        Activity page = open(test, context);
        try {
            tap(test, page, "automation-connect-card");
            tap(test, page, "automation-edit-multi");  // The tab lines follow the selected window mode
            Activity first = page;
            onMain(test, () -> {
                ConnectAutomation.Modes draft = (ConnectAutomation.Modes) get(first, "connectDraft");
                set(first, "connectDraft", draft.with(M, draft.in(M).withGesture(2)));
                set(first, "nameDraft", "Desk");
                set(first, "letFinishDraft", true);
                set(first, "disconnectDraft", DisconnectAutomation.DEFAULT.withCloseApps(true).withWait(12));
                return null;
            });
            render(test, page);
            tap(test, page, "automation-edit-disconnects");
            page = recreate(test, page);
            Activity second = page;
            require(onMain(test, () -> (Boolean) get(second, "connectSelected")
                            && get(second, "editingTrigger") == CONNECT && (Boolean) get(second, "disconnectTab")),
                    "The External display editor is open again, on its Disconnects tab");
            require(onMain(test, () -> ((ConnectAutomation.Modes) get(second, "connectDraft")).in(M).gesture() == 2
                            && "Desk".equals(get(second, "nameDraft")) && (Boolean) get(second, "letFinishDraft")
                            && ((DisconnectAutomation.Rule) get(second, "disconnectDraft")).effectiveWait() == 12
                            && empty.equals(get(second, "connectRule"))),
                    "...with every unsaved change and what it opened with");
            require(unsaved(test, page) && text(test, page, "automation-edit-disconnects").endsWith("Not saved")
                    && text(test, page, "automation-edit-connects").endsWith("Not saved"), "...still not saved");
            // Changed elsewhere meanwhile: Save refuses and writes nothing.
            ConnectAutomation.Modes elsewhere = empty.with(S, empty.in(S).withGesture(3));
            ConnectAutomation.save(context, CONNECT, elsewhere);
            tap(test, page, "automation-header-save");
            require(ConnectAutomation.modes(context, CONNECT).equals(elsewhere) && !DisconnectAutomation.load(context).closeApps()
                    && unsaved(test, page), "A change made elsewhere since it opened isn't overwritten");
            ConnectAutomation.save(context, CONNECT, empty);
            tap(test, page, "automation-header-save");
            require(ConnectAutomation.modes(context, CONNECT).in(M).gesture() == 2
                    && "Desk".equals(AutomationNames.get(context, CONNECT.resultKey))
                    && ConnectAutomation.letFinish(context, CONNECT)
                    && DisconnectAutomation.load(context).closeApps() && DisconnectAutomation.load(context).delay() == 12
                    && !onMain(test, () -> (Boolean) get(second, "connectSelected")),
                    "Save after the page was made again keeps everything");
            // A draft without what the editor opened with isn't brought back (Save couldn't check it).
            Bundle partial = new Bundle();
            PerAppAutomationsActivity.putModes(partial, "automation_connect_draft",
                    empty.with(S, empty.in(S).withGesture(1)));
            partial.putString("automation_name", "Stray");
            Activity last = page;
            onMain(test, () -> call(last, "restoreDisplayEditor", new Class<?>[]{Bundle.class,
                    ConnectAutomation.Trigger.class}, partial, CONNECT));
            require(onMain(test, () -> get(last, "connectDraft").equals(ConnectAutomation.modes(context, CONNECT))
                    && "Desk".equals(get(last, "nameDraft")) && !(Boolean) call(last, "hasUnsavedChanges", new Class<?>[0])),
                    "A draft whose starting point is missing opens as saved");
        } finally {
            close(test, page);
            resetCards(context);
        }
    }

    private static void mode3dRecreated(Instrumentation test, Context context) throws Exception {
        resetCards(context);
        Activity page = open(test, context);
        try {
            tap(test, page, "automation-mode3d-card");
            tap(test, page, "automation-edit-single");  // The tab lines follow the selected window mode
            Activity first = page;
            onMain(test, () -> {
                ConnectAutomation.Modes draft = (ConnectAutomation.Modes) get(first, "connectDraft");
                set(first, "connectDraft", draft.with(S, draft.in(S).withGesture(2)));
                return null;
            });
            render(test, page);
            tap(test, page, "automation-edit-ends");
            onMain(test, () -> {
                ConnectAutomation.Modes draft = (ConnectAutomation.Modes) get(first, "connectDraft");
                set(first, "connectDraft", draft.with(S, draft.in(S).withGesture(3)));
                set(first, "nameDraft", "Back to 2D");
                return null;
            });
            render(test, page);
            page = recreate(test, page);
            Activity second = page;
            require(onMain(test, () -> get(second, "editingTrigger") == END
                            && ((ConnectAutomation.Modes) get(second, "connectDraft")).in(S).gesture() == 3
                            && "Back to 2D".equals(get(second, "nameDraft"))),
                    "The 3D editor is open again on Ends, with its draft");
            require(onMain(test, () -> {
                Object other = get(second, "otherTriggerTab");
                Method trigger = other.getClass().getDeclaredMethod("trigger"), draft = other.getClass().getDeclaredMethod("draft");
                trigger.setAccessible(true);
                draft.setAccessible(true);
                return trigger.invoke(other) == START && ((ConnectAutomation.Modes) draft.invoke(other)).in(S).gesture() == 2;
            }), "...and the Starts tab's unsaved change too");
            require(text(test, page, "automation-edit-starts").endsWith("Not saved")
                    && text(test, page, "automation-edit-ends").endsWith("Not saved"), "Both tabs say Not saved");
            tap(test, page, "automation-header-save");
            require(ConnectAutomation.modes(context, START).in(S).gesture() == 2
                    && ConnectAutomation.modes(context, END).in(S).gesture() == 3
                    && "Back to 2D".equals(AutomationNames.get(context, END.resultKey)), "Save keeps both tabs");
        } finally {
            close(test, page);
            resetCards(context);
        }
    }

    private static void groupRecreated(Instrumentation test, Context context) throws Exception {
        AutomationGroups.removeAll(context);
        AutomationGroups.Group videos = new AutomationGroups.Group("g1", "Videos", true, "", List.of(APP),
                PerAppAutomationSettings.DEFAULT);
        require(AutomationGroups.save(context, videos), "A group to edit");
        AutomationGroups.Group stored = AutomationGroups.find(AutomationGroups.load(context), "g1");
        Activity page = open(test, context);
        try {
            Activity first = page;
            onMain(test, () -> call(first, "openGroupEditor", new Class<?>[]{String.class}, "g1"));
            test.waitForIdleSync();
            AppCloseAutomations.Closes closes = AppCloseAutomations.Closes.NONE
                    .with(M, ConnectAutomation.DEFAULT.withRecenter(true));
            onMain(test, () -> {
                set(first, "nameDraft", "Clips");
                set(first, "groupAppsDraft", List.of(APP, OTHER));
                PerAppAutomationSettings.Rule draft = (PerAppAutomationSettings.Rule) get(first, "draft");
                set(first, "draft", draft.withCloses(closes));
                set(first, "letFinishDraft", true);
                return null;
            });
            render(test, page);
            tap(test, page, "automation-edit-closes");
            page = recreate(test, page);
            Activity second = page;
            require(onMain(test, () -> "g1".equals(get(second, "editingGroup")) && "Clips".equals(get(second, "nameDraft"))
                            && List.of(APP, OTHER).equals(get(second, "groupAppsDraft"))
                            && ((PerAppAutomationSettings.Rule) get(second, "draft")).closes().rule(M).recenter()
                            && (Boolean) get(second, "letFinishDraft") && (Boolean) get(second, "editClosing")
                            && stored.equals(get(second, "groupBaseline"))),
                    "The group editor is open again on Closes, with its draft and what it opened with");
            require(unsaved(test, page), "...still not saved");
            // Changed elsewhere meanwhile: Save refuses.
            AutomationGroups.save(context, stored.withName("Shows"));
            tap(test, page, "automation-header-save");
            waitSaved(test, page);
            require("Shows".equals(AutomationGroups.find(AutomationGroups.load(context), "g1").name())
                    && !AutomationGroups.letFinishGroups(context).contains("g1"),
                    "A group changed elsewhere since it opened isn't overwritten");
            AutomationGroups.save(context, stored);
            tap(test, page, "automation-header-save");
            boolean saved = false;
            for (int i = 0; i < 30 && !saved; i++) {
                AutomationGroups.Group now = AutomationGroups.find(AutomationGroups.load(context), "g1");
                saved = now != null && "Clips".equals(now.name());
                if (!saved) SystemClock.sleep(100L);
            }
            AutomationGroups.Group now = AutomationGroups.find(AutomationGroups.load(context), "g1");
            require(saved && now.apps().equals(List.of(APP, OTHER)) && now.rule().closes().rule(M).recenter()
                    && AutomationGroups.letFinishGroups(context).contains("g1"),
                    "Save after the page was made again keeps the group's changes");
            waitSaved(test, page);
            Activity saving = page;
            require(onMain(test, () -> get(saving, "editingGroup") == null), "Save closes the group editor");
            // A new group's editor comes back as new.
            Activity third = page;
            onMain(test, () -> call(third, "openGroupEditor", new Class<?>[]{String.class}, (Object) null));
            test.waitForIdleSync();
            String id = onMain(test, () -> (String) get(third, "editingGroup"));
            onMain(test, () -> { set(third, "nameDraft", "Fresh"); return null; });
            render(test, page);
            page = recreate(test, page);
            Activity fourth = page;
            require(onMain(test, () -> id.equals(get(fourth, "editingGroup")) && get(fourth, "groupBaseline") == null
                    && "Fresh".equals(get(fourth, "nameDraft"))), "A new group's editor comes back as a new group");
        } finally {
            close(test, page);
            AutomationGroups.removeAll(context);
        }
    }
}
