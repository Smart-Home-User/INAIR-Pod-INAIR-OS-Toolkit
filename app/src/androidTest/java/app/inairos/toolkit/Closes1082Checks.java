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
 * "When the app closes" with the display automations' actions: the model per window mode (Single-window one app, no
 * Go to desktop or Recenter view; Multi-window a list and closing companion apps; fan mode shared), the helper's rows
 * and the editor's draft rows, saved data and 1081's lists, backup and restore (also of 1081 and older backups), both
 * searches, the card summary, the Closes tab's rows on both window modes, the close watcher, and the red "Tap the Pod
 * screen once" card's closing. Synthetic packages only; no helper runs and no app is opened.
 */
final class Closes1082Checks {
    private static final String OWNER = "com.android.settings", A = "com.example.closes.first",
            B = "com.example.closes.second";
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

    /** Both window modes' close actions as the tests set them. */
    static AppCloseAutomations.Closes sample() {
        ConnectAutomation.Rule single = ConnectAutomation.DEFAULT.withApps(List.of(A)).withWait(5)
                .withOpen(ConnectAutomation.WINDOW_CONTROLS).withGesture(0).withWaitAfterApp(2)
                .withExistingApp(ConnectAutomation.ExistingApp.BRING_FORWARD);
        ConnectAutomation.Rule multi = ConnectAutomation.DEFAULT.withApps(List.of(A, B)).withDesktopFirst(true)
                .withRecenter(true).withWaitAfterDesktop(2).withWaitAfterRecenter(3).withFan(0);
        return AppCloseAutomations.Closes.NONE.with(S, single).with(M, multi).withCompanions(true);
    }

    static String run(Instrumentation test) throws Exception {
        checks = 0;
        Context context = test.getTargetContext();
        model();
        watch();
        tapCard(test);
        SharedPreferences store = context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
        Map<String, Object> kept = new HashMap<>(store.getAll());
        try {
            storage(context, store);
            backup(context);
            editor(test, context);
        } finally {
            SharedPreferences.Editor edit = store.edit().clear();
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
        return checks + " checks: close actions as the display automation's rows per window mode, helper and draft "
                + "rows, 1081 lists, backup (also older), searches, card summary, Closes tab rows, close watcher, "
                + "red tap card closing";
    }

    private static void model() {
        require(AutomationResults.CLOSES == 10 && AutomationResults.CLOSE_COMPANIONS == 11
                && AutomationResults.CLOSE_FAN == 16 && AutomationResults.ACTIONS == 19 /* 1119: IR, CLOSE_IR */ && AutomationResults.closeAction(AutomationResults.CLOSE_IR) && !AutomationResults.closeAction(AutomationResults.IR)
                && AutomationResults.closeAction(AutomationResults.CLOSE_GESTURE)
                && !AutomationResults.closeAction(AutomationResults.GESTURE)
                && "When it closes".equals(AutomationResults.actionName(AutomationResults.CLOSES))
                && AutomationResults.actionName(AutomationResults.CLOSE_RECENTER).startsWith("When it closes"),
                "Each close action has its own result slot and name");
        require(AppCloseAutomations.valid(OWNER, List.of(A, B)) && !AppCloseAutomations.valid(OWNER, List.of(OWNER))
                && !AppCloseAutomations.valid(OWNER, List.of(A, A))
                && !AppCloseAutomations.valid(BuildConfig.APPLICATION_ID, List.of(A)),
                "An app never opens itself when it closes; Toolkit has no close actions");
        AppCloseAutomations.Closes closes = sample();
        require(AppCloseAutomations.valid(OWNER, closes) && closes.set(S) && closes.set(M), "Both modes are set");
        require(AppCloseAutomations.Closes.NONE.withApps(S, List.of(A, B)).apps(S).equals(List.of(A)),
                "Single-window opens one app or shortcut");
        require(!closes.with(S, closes.rule(S).withDesktopFirst(true).withRecenter(true)).rule(S).desktopFirst()
                && !closes.rule(S).recenter(), "Go to desktop and Recenter view are Multi-window's only");
        require(closes.rule(S).fan() == 0 && closes.rule(M).fan() == 0, "Fan mode is the same on both tabs");
        require(!closes.companions(S) && closes.companions(M), "Closing companion apps is Multi-window's");
        require(closes.rule(S).existingApp() == ConnectAutomation.ExistingApp.BRING_FORWARD
                && closes.rule(M).existingApp() == ConnectAutomation.ExistingApp.LEAVE,
                "When already open is Single-window's, as on the display automations");
        Map<String, AppCloseAutomations.Closes> sent =
                AppCloseAutomations.fromHelperRows(AppCloseAutomations.helperRows(Map.of(OWNER, closes)));
        require(closes.equals(sent.get(OWNER)), "The helper gets every action of both window modes");
        require(closes.equals(AppCloseAutomations.fromDraftRows(OWNER, AppCloseAutomations.draftRows(OWNER, closes))),
                "The editor's saved state keeps every action");
        AppCloseAutomations.Closes gestureOnly = AppCloseAutomations.Closes.NONE.with(S,
                ConnectAutomation.DEFAULT.withGesture(0).withWait(4));
        require(gestureOnly.equals(AppCloseAutomations.fromHelperRows(
                        AppCloseAutomations.helperRows(Map.of(OWNER, gestureOnly))).get(OWNER)),
                "Close actions without an app reach the helper too");
        String sep = "\u001f";
        String fields = String.join(sep, AppCloseAutomations.stepFields(closes, S));
        String fieldsMulti = String.join(sep, AppCloseAutomations.stepFields(closes, M));
        for (String bad : List.of(
                OWNER + sep + "1" + sep + "0" + sep + A,  // 1081's row
                OWNER + sep + "3" + sep + "0" + sep + fields + sep + A,
                OWNER + sep + "1" + sep + "601" + sep + fields + sep + A,
                OWNER + sep + "1" + sep + "0" + sep + fields + sep + OWNER,
                OWNER + sep + "1" + sep + "0" + sep + fields + sep + A + sep + B,  // Single-window: one app
                OWNER + sep + "1" + sep + "0" + sep + fieldsMulti + sep + A,  // Companions on Single-window
                OWNER + sep + "1" + sep + "0" + sep + fields.replaceFirst("^1", "7") + sep + A,
                OWNER + sep + "1" + sep + "0" + sep
                        + String.join(sep, AppCloseAutomations.stepFields(AppCloseAutomations.Closes.NONE, S)))) {
            boolean refused;
            try { AppCloseAutomations.fromHelperRows(new String[]{bad}); refused = false; }
            catch (IllegalArgumentException expected) { refused = true; }
            require(refused, "The helper refuses a malformed row: " + bad.replace(sep, "|"));
        }
        boolean twice;
        String row = AppCloseAutomations.helperRows(Map.of(OWNER, gestureOnly))[0];
        try { AppCloseAutomations.fromHelperRows(new String[]{row, row}); twice = false; }
        catch (IllegalArgumentException expected) { twice = true; }
        require(twice, "One row per app and window mode");
        AppCloseAutomations.Closes loose = AppCloseAutomations.Closes.NONE.withWait(S, 9)
                .with(M, ConnectAutomation.DEFAULT.withApps(List.of(A)).withWaitAfterApp(7).withWait(4));
        AppCloseAutomations.Closes tidy = loose.withoutUnusedWaits();
        require(tidy.wait(S) == AutomationWait.NONE && tidy.wait(M) == 4
                && tidy.rule(M).waitAfterApp() == AutomationWait.NONE,
                "Waits without anything to wait for aren't kept");
        AppCloseAutomations.Closes adapted = AppCloseAutomations.adapt(closes, A);
        require(adapted.apps(S).isEmpty() && adapted.apps(M).equals(List.of(B)) && adapted.wait(S) == 5,
                "Copied to another app, that app's own entry drops out");
        // 1081 saved one list per mode: Single-window keeps its first app, and apps already open are skipped.
        AppCloseAutomations.Closes old = AppCloseAutomations.load(OWNER, List.of(A, B), List.of(B), 5, 0, Map.of());
        require(old.apps(S).equals(List.of(A)) && old.apps(M).equals(List.of(B)) && old.wait(S) == 5
                && old.rule(S).skipAppWhenOpen() && !old.rule(M).desktopFirst() && !old.companions(M),
                "A 1081 rule keeps its first Single-window app and its Multi-window list");
        Map<String, List<String>> steps = AppCloseAutomations.decodeSteps(
                AppCloseAutomations.encodeSteps(Map.of(), OWNER, closes));
        require(closes.equals(AppCloseAutomations.load(OWNER, closes.apps(S), closes.apps(M), closes.wait(S),
                closes.wait(M), steps)), "Saved lists, waits and the other actions load back as one rule");
        PerAppAutomationSettings.Rule rule = PerAppAutomationSettings.DEFAULT.withCloses(closes);
        require(rule.configured() && rule.configuredIn(S) && rule.configuredIn(M) && rule.hasWaits(),
                "Close actions alone make a rule");
        String single = PerAppAutomationsActivity.summary(OWNER, rule, false, PerAppAutomationsActivity.TAB_SINGLE);
        String multi = PerAppAutomationsActivity.summary(OWNER, rule, false, PerAppAutomationsActivity.TAB_MULTI);
        require(single.contains("On close after 5 s: 4 actions") && multi.contains("On close: 6 actions"),
                "Each tab's card summary counts its close actions (" + single + " | " + multi + ")");
        String gestureSummary = PerAppAutomationsActivity.summary(OWNER,
                PerAppAutomationSettings.DEFAULT.withCloses(gestureOnly), false, PerAppAutomationsActivity.TAB_SINGLE);
        require(gestureSummary.contains("On close after 4 s: 1 action"), "A close rule without an app ("
                + gestureSummary + ")");
        PerAppAutomationSettings.Rule merged = AutomationGroups.merge(rule,
                PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER), Set.of(), OWNER,
                BuildConfig.APPLICATION_ID);
        require(merged.closes().equals(closes) && merged.position() == WindowPositionRules.CENTER,
                "A group keeps the app's own close actions");
        // Fan mode is one setting for both window modes.
        AppCloseAutomations.Closes twoFans = closes.put(S, closes.rule(S).withFan(1));
        require(!AppCloseAutomations.valid(OWNER, twoFans), "Different fan modes per window mode are refused");
        boolean fansRefused;
        try { AppCloseAutomations.fromHelperRows(AppCloseAutomations.helperRows(Map.of(OWNER, twoFans))); fansRefused = false; }
        catch (IllegalArgumentException expected) { fansRefused = true; }
        require(fansRefused, "The helper refuses rows with different fan modes");
        require(AppCloseAutomations.reducesFan(AppCloseAutomations.encodeSteps(Map.of(), OWNER,
                closes.with(M, closes.rule(M).withFan(2))))
                && !AppCloseAutomations.reducesFan(AppCloseAutomations.encodeSteps(Map.of(), OWNER, closes)),
                "Silent or Off when an app closes is noticed (Default isn't)");
        Map<String, AppCloseAutomations.Closes> tooMany = new HashMap<>();
        for (int i = 0; i < 600; i++) tooMany.put("com.example.fit" + i, closes);
        require(AppCloseAutomations.fitsHelper(Map.of(OWNER, closes)) && !AppCloseAutomations.fitsHelper(tooMany),
                "Close actions the helper couldn't take are noticed before saving");
        // Two editors: one changed Multi-window, the other Single-window; both changes stay.
        AppCloseAutomations.Closes multiEdit = closes.with(M, closes.rule(M).withRecenter(false));
        AppCloseAutomations.Closes singleEdit = closes.with(S, closes.rule(S).withOpen(ConnectAutomation.APP_DRAWER));
        AppCloseAutomations.Closes mergedEdits = AppCloseAutomations.merge(multiEdit, closes, singleEdit);
        require(!mergedEdits.rule(M).recenter() && mergedEdits.rule(S).open() == ConnectAutomation.APP_DRAWER,
                "Edits to different window modes are both kept");
        require(!AppCloseAutomations.validStepRows(AppCloseAutomations.encodeSteps(Map.of(), OWNER, twoFans))
                && AppCloseAutomations.validStepRows(AppCloseAutomations.encodeSteps(Map.of(), OWNER, closes)),
                "Saved rows with two fan modes for one app are refused");
        Set<String> rows = new java.util.HashSet<>(AppCloseAutomations.encodeSteps(Map.of(), OWNER, closes));
        rows.add(OWNER + "\u001f1\u001f9");
        rows.add("x".repeat(300_000));
        require(AppCloseAutomations.decodeStepsLeniently(rows).size() == 2,
                "A malformed saved row (even a huge one) is left out and the others stay");
    }

    private static void watch() {
        AppCloseAutomations.Watch watch = new AppCloseAutomations.Watch();
        require(watch.observe(Set.of(A, B), true, S).closed().isEmpty(), "The first look only notes what is open");
        AppCloseAutomations.Watch.Change change = watch.observe(Set.of(B), true, 0);
        require(change.closed().equals(Map.of(A, S)) && change.opened().isEmpty(),
                "A closed app is reported with the window mode it was open in (kept while unknown)");
        change = watch.observe(Set.of(A, B), true, 0);
        require(change.opened().equals(Set.of(A)) && change.closed().isEmpty(), "Opening again is reported");
        change = watch.observe(Set.of(B), true, M);
        require(change.closed().isEmpty() && change.switched(), "A window-mode switch reports no closes");
        require(watch.observe(null, true, M).closed().isEmpty() && watch.observe(Set.of(), true, M).closed().isEmpty(),
                "After an unreadable look the next one only notes what is open");
    }

    /** The red "Tap the Pod screen once" card: 20 s at most, and a card left on its layer is hidden. */
    private static void tapCard(Instrumentation test) throws Exception {
        require(NativeTapReminder.SHOW_MS == 20_000L, "The card closes by itself after 20 s");
        PrivilegedUserService helper = new PrivilegedUserService(null);
        test.waitForIdleSync();
        Field reminderField = PrivilegedUserService.class.getDeclaredField("nativeTapReminder");
        reminderField.setAccessible(true);
        NativeTapReminder reminder = (NativeTapReminder) reminderField.get(helper);
        Method show = PrivilegedUserService.class.getDeclaredMethod("showHelperNativeTapFirst");
        show.setAccessible(true);
        Field expireField = PrivilegedUserService.class.getDeclaredField("expireNativeTapReminder");
        expireField.setAccessible(true);
        Runnable expire = (Runnable) expireField.get(helper);
        onMain(test, () -> { show.invoke(helper); return null; });
        require(onMain(test, reminder::waiting), "The card starts its wait");
        onMain(test, () -> { expire.run(); return null; });
        require(!onMain(test, reminder::waiting), "After 20 s it stops waiting, so it doesn't come back");
        // The 1081 case: the card is on its layer while another popup owns the notice (or nothing waits any more).
        Field key = PrivilegedUserService.class.getDeclaredField("modeChipFeedbackKey");
        key.setAccessible(true);
        Field layer = PrivilegedUserService.class.getDeclaredField("modeChipLayer");
        layer.setAccessible(true);
        Field layerRequest = PrivilegedUserService.class.getDeclaredField("modeChipFeedbackRequest");
        layerRequest.setAccessible(true);
        Field owner = PrivilegedUserService.class.getDeclaredField("helperFeedbackOwner");
        owner.setAccessible(true);
        Field request = PrivilegedUserService.class.getDeclaredField("feedbackRequest");
        request.setAccessible(true);
        java.util.concurrent.atomic.AtomicLong requests = (java.util.concurrent.atomic.AtomicLong) request.get(helper);
        Method dismiss = PrivilegedUserService.class.getDeclaredMethod("dismissNativeTapReminder", String.class);
        dismiss.setAccessible(true);
        Class<?> ownerType = Class.forName(PrivilegedUserService.class.getName() + "$HelperFeedbackOwner");
        java.lang.reflect.Constructor<?> newOwner = ownerType.getDeclaredConstructor(long.class, String.class);
        newOwner.setAccessible(true);
        // The card on its layer as the newest notice, nobody owning it: hidden (its request ends).
        long before = onMain(test, () -> {
            key.set(helper, GestureNoticePolicy.NATIVE_TAP_FIRST);
            layer.set(helper, new Object());
            layerRequest.set(helper, requests.get());
            owner.set(helper, null);
            return requests.get();
        });
        onMain(test, () -> { dismiss.invoke(helper, "test"); return null; });
        require(onMain(test, requests::get) > before && onMain(test, () -> layer.get(helper)) == null,
                "A card left on its layer is hidden, whoever owns the notice");
        // A newer notice is queued: only the card's drawing goes, the newer request stays.
        long queued = onMain(test, () -> {
            key.set(helper, GestureNoticePolicy.NATIVE_TAP_FIRST);
            layer.set(helper, new Object());
            layerRequest.set(helper, requests.get());
            owner.set(helper, newOwner.newInstance(requests.incrementAndGet(), "external"));
            return requests.get();
        });
        onMain(test, () -> { dismiss.invoke(helper, "test"); return null; });
        require(onMain(test, requests::get) == queued && onMain(test, () -> layer.get(helper)) == null
                && onMain(test, () -> owner.get(helper)) != null,
                "A newer notice waiting to show isn't cancelled with the card");
        // The card's layer already went (its key stays): nothing else is hidden.
        long gone = onMain(test, requests::get);
        onMain(test, () -> { dismiss.invoke(helper, "test"); return null; });
        require(onMain(test, requests::get) == gone, "A card whose layer went doesn't hide what came after it");
        // The reminder owns the newest request, its drawing still queued: the request ends, so it can't draw later.
        long own = onMain(test, () -> {
            long next = requests.incrementAndGet();
            owner.set(helper, newOwner.newInstance(next, GestureNoticePolicy.NATIVE_TAP_FIRST));
            return next;
        });
        onMain(test, () -> { dismiss.invoke(helper, "test"); return null; });
        require(onMain(test, requests::get) > own && onMain(test, () -> owner.get(helper)) == null,
                "A dismissed card's queued drawing can't show afterwards");
        long after = onMain(test, () -> {
            key.set(helper, "external");
            layer.set(helper, new Object());
            layerRequest.set(helper, requests.get());
            return requests.get();
        });
        onMain(test, () -> { dismiss.invoke(helper, "test"); return null; });
        require(onMain(test, requests::get) == after && onMain(test, () -> layer.get(helper)) != null,
                "Another popup on the layer is left alone");
        onMain(test, () -> { layer.set(helper, null); return null; });
    }

    private static void storage(Context context, SharedPreferences store) {
        AppCloseAutomations.Closes closes = sample();
        PerAppAutomationSettings.Rule before = PerAppAutomationSettings.load(context)
                .getOrDefault(OWNER, PerAppAutomationSettings.DEFAULT);
        PerAppAutomationSettings.Rule rule = PerAppAutomationSettings.DEFAULT.withCloses(closes);
        require(PerAppAutomationSettings.save(context, OWNER, before, rule), "Save close actions");
        require(closes.equals(PerAppAutomationSettings.load(context).get(OWNER).closes()),
                "Every action loads back per window mode");
        require(!PerAppAutomationSettings.save(context, OWNER, rule, rule.withCloses(
                AppCloseAutomations.Closes.NONE.withApps(M, List.of(OWNER)))), "Saving an app that opens itself is refused");
        // 1081's data: lists and waits, no other actions; Single-window may hold several apps.
        store.edit().putStringSet(AppCloseAutomations.APPS, Set.of(OWNER + "\u001f" + A + "\u001f" + B))
                .remove(AppCloseAutomations.STEPS).commit();
        AppCloseAutomations.Closes old = PerAppAutomationSettings.load(context).get(OWNER).closes();
        require(old.apps(S).equals(List.of(A)) && old.apps(M).equals(List.of(A, B)) && !old.rule(M).desktopFirst(),
                "1081 data loads with its first Single-window app and no other actions");
        require(PerAppAutomationSettings.save(context, OWNER, before, rule), "Save again");
        // An editor opened before another saved Closes: its Opens-only save keeps the newer close actions.
        PerAppAutomationSettings.Rule stale = PerAppAutomationSettings.load(context).get(OWNER);
        AppCloseAutomations.Closes newer = closes.withWait(M, 9);
        require(PerAppAutomationSettings.save(context, OWNER, stale, stale.withCloses(newer)), "Newer close actions");
        require(PerAppAutomationSettings.save(context, OWNER, stale, stale.withPosition(WindowPositionRules.CENTER)),
                "Opens-only save");
        PerAppAutomationSettings.Rule both = PerAppAutomationSettings.load(context).get(OWNER);
        require(both.closes().equals(newer) && both.position() == WindowPositionRules.CENTER,
                "An Opens-only save keeps close actions saved since its editor opened");
        // A malformed saved row doesn't take the other apps' close actions with it.
        Set<String> steps = new java.util.HashSet<>(store.getStringSet(AppCloseAutomations.STEPS, Set.of()));
        steps.add("com.example.broken\u001f1\u001f9");
        store.edit().putStringSet(AppCloseAutomations.STEPS, steps).commit();
        require(PerAppAutomationSettings.load(context).get(OWNER).closes().equals(newer),
                "A malformed row doesn't hide the other close actions");
        PerAppAutomationSettings.Rule other = PerAppAutomationSettings.DEFAULT.withCloses(
                AppCloseAutomations.Closes.NONE.withApps(M, List.of(A)));
        require(PerAppAutomationSettings.save(context, B, PerAppAutomationSettings.DEFAULT, other), "Another app's save");
        require(PerAppAutomationSettings.load(context).get(OWNER).closes().equals(newer),
                "Saving another app keeps this app's close actions");
        require(PerAppAutomationSettings.save(context, B, other, PerAppAutomationSettings.DEFAULT), "Remove it again");
        require(PerAppAutomationSettings.save(context, OWNER, both, rule), "Back to the sample");
        // An editor read Single-window only; Multi-window was saved since. Clearing its last action keeps Multi-window.
        AppCloseAutomations.Closes singleOnly = closes.with(M, ConnectAutomation.DEFAULT).withWait(M, AutomationWait.NONE);
        require(PerAppAutomationSettings.save(context, OWNER, rule, PerAppAutomationSettings.DEFAULT.withCloses(singleOnly)),
                "Single-window close actions only");
        PerAppAutomationSettings.Rule staleSingle = PerAppAutomationSettings.load(context).get(OWNER);
        require(PerAppAutomationSettings.save(context, OWNER, staleSingle, staleSingle.withCloses(closes)),
                "Another editor adds Multi-window");
        require(PerAppAutomationSettings.save(context, OWNER, staleSingle, PerAppAutomationSettings.DEFAULT),
                "The first editor clears its last action");
        AppCloseAutomations.Closes kept = PerAppAutomationSettings.load(context)
                .getOrDefault(OWNER, PerAppAutomationSettings.DEFAULT).closes();
        // Fan mode is one setting for both window modes: the other editor's stays too.
        require(kept.apps(S).isEmpty() && kept.rule(S).open() == ConnectAutomation.NOTHING
                        && kept.rule(M).equals(closes.rule(M)) && kept.rule(S).fan() == closes.rule(M).fan(),
                "Clearing an older editor's last action keeps the newer Multi-window actions");
        // Remove automation from an editor that read no close actions still removes the ones saved since.
        PerAppAutomationSettings.Rule noCloses = PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER);
        require(PerAppAutomationSettings.remove(context, OWNER, noCloses), "Remove automation");
        require(!PerAppAutomationSettings.load(context).getOrDefault(OWNER, PerAppAutomationSettings.DEFAULT)
                .closes().set(), "Remove automation clears close actions saved since its editor opened");
        require(PerAppAutomationSettings.save(context, OWNER, PerAppAutomationSettings.load(context)
                .getOrDefault(OWNER, PerAppAutomationSettings.DEFAULT), rule), "The sample again");
    }

    private static void backup(Context context) throws Exception {
        SettingsBackup.Snapshot snapshot = SettingsBackup.decode(SettingsBackup.encode(SettingsBackup.capture(context)));
        String prefix = PerAppAutomationSettings.STORE + "/";
        Field valuesField = SettingsBackup.Snapshot.class.getDeclaredField("values");
        valuesField.setAccessible(true);
        @SuppressWarnings("unchecked") Map<String, Object> captured = (Map<String, Object>) valuesField.get(snapshot);
        require(captured.get(prefix + AppCloseAutomations.APPS) instanceof Set<?>
                && captured.get(prefix + AppCloseAutomations.APPS_MULTI) instanceof Set<?>
                && captured.get(prefix + AppCloseAutomations.STEPS) instanceof Set<?>
                && captured.get(prefix + AppCloseAutomations.WAIT) instanceof Set<?>,
                "Backups carry the lists, the waits and the other close actions");
        PerAppAutomationSettings.Rule saved = PerAppAutomationSettings.load(context).get(OWNER);
        SettingsBackup.restore(context, snapshot);
        require(saved.equals(PerAppAutomationSettings.load(context).get(OWNER)), "Restoring brings them back");
        // A 1081 backup has the lists and waits only: those come back, the other actions are cleared.
        Map<String, Object> from1081 = new HashMap<>(captured);
        from1081.remove(prefix + AppCloseAutomations.STEPS);
        SettingsBackup.restore(context, new SettingsBackup.Snapshot(from1081));
        AppCloseAutomations.Closes after1081 = PerAppAutomationSettings.load(context).get(OWNER).closes();
        require(after1081.apps(M).equals(saved.closes().apps(M)) && !after1081.rule(M).desktopFirst()
                && !after1081.companions(M), "A 1081 backup restores its lists and clears the other actions");
        // A backup from before the close actions clears them, as for the backup's other rules.
        Map<String, Object> older = new HashMap<>(captured);
        for (String key : List.of(AppCloseAutomations.APPS, AppCloseAutomations.APPS_MULTI, AppCloseAutomations.WAIT,
                AppCloseAutomations.WAIT_MULTI, AppCloseAutomations.STEPS)) older.remove(prefix + key);
        SettingsBackup.restore(context, new SettingsBackup.Snapshot(older));
        PerAppAutomationSettings.Rule cleared = PerAppAutomationSettings.load(context)
                .getOrDefault(OWNER, PerAppAutomationSettings.DEFAULT);
        require(!cleared.closes().set(), "An older backup clears the close actions");
        SettingsBackup.restore(context, snapshot);
        require(saved.equals(PerAppAutomationSettings.load(context).get(OWNER)), "...and the new backup restores them");
        Map<String, Object> bad = new HashMap<>(captured);
        bad.put(prefix + AppCloseAutomations.STEPS, Set.of(OWNER + "\u001f1\u001f9"));
        boolean refused;
        try { SettingsBackup.decode(SettingsBackup.encode(new SettingsBackup.Snapshot(bad))); refused = false; }
        catch (SettingsBackup.Invalid expected) { refused = true; }
        require(refused, "A backup with malformed close actions is refused");
        // Close actions have a row per app and window mode: more than 512 rows still restore.
        Map<String, Object> many = new HashMap<>(captured);
        Set<String> manyRows = new java.util.HashSet<>();
        String fields = String.join("\u001f", AppCloseAutomations.stepFields(sample(), M));
        String singleFields = String.join("\u001f", AppCloseAutomations.stepFields(sample(), S));
        for (int i = 0; i < 300; i++) {
            manyRows.add("com.example.many" + i + "\u001f2\u001f" + fields);
            manyRows.add("com.example.many" + i + "\u001f1\u001f" + singleFields);
        }
        many.put(prefix + AppCloseAutomations.STEPS, manyRows);
        SettingsBackup.Snapshot big = SettingsBackup.decode(SettingsBackup.encode(new SettingsBackup.Snapshot(many)));
        @SuppressWarnings("unchecked") Map<String, Object> bigValues = (Map<String, Object>) valuesField.get(big);
        require(((Set<?>) bigValues.get(prefix + AppCloseAutomations.STEPS)).size() == 600,
                "A backup with more than 512 close action rows restores");
        // 512 apps' lists in both window modes is the helper's limit; one more app's other actions is too many.
        Set<String> limit = new java.util.HashSet<>();
        for (int i = 0; i < WindowPositionRules.MAX_RULES; i++) limit.add("com.example.lim" + i + "\u001f" + A);
        Set<String> extra = AppCloseAutomations.encodeSteps(Map.of(), "com.example.extra",
                AppCloseAutomations.Closes.NONE.with(M, ConnectAutomation.DEFAULT.withRecenter(true)));
        require(PerAppAutomationSettings.closesFitHelper(limit, limit, null, null, Set.of())
                && !PerAppAutomationSettings.closesFitHelper(limit, limit, null, null, extra),
                "Restore counts the helper's rows across the lists and the other actions");
        Map<String, Object> tooBig = new HashMap<>(captured);
        tooBig.put(prefix + AppCloseAutomations.APPS, limit);
        tooBig.put(prefix + AppCloseAutomations.APPS_MULTI, limit);
        tooBig.put(prefix + AppCloseAutomations.STEPS, extra);
        boolean overLimit;
        try { SettingsBackup.restore(context, new SettingsBackup.Snapshot(tooBig)); overLimit = false; }
        catch (SettingsBackup.Invalid expected) { overLimit = true; }
        require(overLimit && saved.equals(PerAppAutomationSettings.load(context).get(OWNER)),
                "A backup whose close actions the helper couldn't take isn't restored");
        Map<String, Object> offFan = new HashMap<>(captured);
        offFan.put(prefix + AppCloseAutomations.STEPS, AppCloseAutomations.encodeSteps(Map.of(), OWNER,
                sample().with(M, sample().rule(M).withFan(2))));
        require(!new SettingsBackup.Snapshot(offFan).fanWarning().isEmpty(),
                "Restoring a fan Off when an app closes asks first");
        for (String query : List.of("closes", "when an app closes", "app closed open another", "close companion apps",
                "app closes recenter view")) {
            var matches = SettingsSearch.search(query);
            require(matches.stream().anyMatch(entry -> "When an app closes".equals(entry.title())),
                    "Main search finds When an app closes for " + query);
            require(AllSettingsCatalog.rows().stream().anyMatch(row -> "When an app closes".equals(row.name())
                    && row.foundIn(matches)), "All settings finds it for " + query);
        }
    }

    private static void editor(Instrumentation test, Context context) throws Exception {
        PerAppAutomationSettings.Rule start = PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER);
        PerAppAutomationSettings.save(context, OWNER, PerAppAutomationSettings.load(context)
                .getOrDefault(OWNER, PerAppAutomationSettings.DEFAULT), start);
        Activity page = test.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, OWNER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        test.waitForIdleSync();
        try {
            View decor = page.getWindow().getDecorView();
            onMain(test, () -> decor.findViewWithTag("automation-edit-single").performClick());
            test.waitForIdleSync();
            onMain(test, () -> decor.findViewWithTag("automation-edit-closes").performClick());
            test.waitForIdleSync();
            require(onMain(test, () -> decor.findViewWithTag("automation-close-condition") != null
                    && decor.findViewWithTag("automation-wait-close") != null
                    && decor.findViewWithTag(PerAppAutomationsActivity.connectAppTag(0)) != null
                    && decor.findViewWithTag("automation-connect-open") != null
                    && decor.findViewWithTag("automation-connect-gesture") != null
                    && decor.findViewWithTag("automation-close-note") != null),
                    "Single-window's Closes tab has the display automation's rows");
            require(onMain(test, () -> decor.findViewWithTag("automation-close-apps") == null
                    && decor.findViewWithTag("automation-connect-desktop") == null
                    && decor.findViewWithTag("automation-connect-recenter") == null
                    && decor.findViewWithTag("automation-close-companions") == null
                    && decor.findViewWithTag("automation-3d-start-enable-ai3d") == null),
                    "Single-window opens one app (no list), with no Multi-window-only rows");
            // One app picked: Skip if open and When already open appear, as on the display automation.
            onMain(test, () -> {
                PerAppAutomationSettings.Rule draft = (PerAppAutomationSettings.Rule) field("draft").get(page);
                field("draft").set(page, draft.withCloses(draft.closes().withApps(S, List.of(A))));
                call(page, "renderEditor", new Class<?>[]{String.class}, (Object) null);
                call(page, "draftChanged", new Class<?>[]{});
                return null;
            });
            test.waitForIdleSync();
            require(onMain(test, () -> decor.findViewWithTag("automation-connect-skip-app") != null
                    && decor.findViewWithTag("automation-existing-app") != null),
                    "A chosen app has Skip if open and When already open");
            String[] dirty = onMain(test, () -> new String[]{text(decor, "automation-edit-opens"),
                    text(decor, "automation-edit-closes"), text(decor, "automation-edit-single")});
            require(dirty[0].equals("Opens\nNot set") && dirty[1].equals("Closes\nNot saved")
                    && dirty[2].equals("Single-window\nNot saved"),
                    "Not saved on the changed tab and its window mode (" + String.join(" | ", dirty) + ")");
            picture(test, page, "closes-single");
            onMain(test, () -> decor.findViewWithTag("automation-edit-multi").performClick());
            test.waitForIdleSync();
            require(onMain(test, () -> decor.findViewWithTag("automation-close-apps") != null
                    && decor.findViewWithTag("automation-connect-desktop") != null
                    && decor.findViewWithTag("automation-connect-recenter") != null
                    && decor.findViewWithTag("automation-close-companions") != null
                    && decor.findViewWithTag("automation-connect-open") != null
                    && decor.findViewWithTag("automation-connect-gesture") != null),
                    "Multi-window's Closes tab has the list, Go to desktop, Recenter view and closing companion apps");
            // Ticking boxes changes this tab's draft only.
            onMain(test, () -> {
                ((CheckBox) decor.findViewWithTag("automation-connect-desktop")).setChecked(true);
                return null;
            });
            test.waitForIdleSync();
            onMain(test, () -> {
                ((CheckBox) decor.findViewWithTag("automation-close-companions")).setChecked(true);
                return null;
            });
            test.waitForIdleSync();
            require(onMain(test, () -> decor.findViewWithTag("automation-close-companions-note") != null),
                    "Without companion apps on Opens, it says there's nothing to close yet");
            picture(test, page, "closes-multi");
            onMain(test, () -> decor.findViewWithTag("automation-header-save").performClick());
            for (int i = 0; i < 50 && (boolean) onMain(test, () -> field("saving").get(page)); i++) {
                Thread.sleep(100L);
                test.waitForIdleSync();
            }
            AppCloseAutomations.Closes savedCloses = PerAppAutomationSettings.load(context).get(OWNER).closes();
            require(savedCloses.apps(S).equals(List.of(A)) && savedCloses.rule(M).desktopFirst()
                    && savedCloses.companions(M) && !savedCloses.rule(S).desktopFirst(),
                    "Save keeps both tabs' close actions");
        } finally {
            onMain(test, () -> { page.finish(); return null; });
            test.waitForIdleSync();
        }
        Activity list = test.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        test.waitForIdleSync();
        try {
            String[] options = onMain(test, () -> {
                Field menu = field("filterMenu");
                Object selector = menu.get(list);
                Field all = selector.getClass().getDeclaredField("labels");
                all.setAccessible(true);
                return (String[]) all.get(selector);
            });
            require(List.of(options).contains("When it closes"), "The list has a When it closes filter");
        } finally {
            onMain(test, () -> { list.finish(); return null; });
            test.waitForIdleSync();
        }
    }

    private static String text(View decor, String tag) {
        View view = decor.findViewWithTag(tag);
        return view instanceof TextView label ? label.getText().toString() : "";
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
        File folder = new File(test.getTargetContext().getExternalFilesDir(null), "audit/closes1082");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            require(image.compress(Bitmap.CompressFormat.PNG, 100, out), "Preview saved");
        } finally {
            image.recycle();
        }
    }

    private Closes1082Checks() {}
}
