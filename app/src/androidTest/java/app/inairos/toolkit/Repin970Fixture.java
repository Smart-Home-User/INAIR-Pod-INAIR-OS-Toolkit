package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Bottom center pins and unpins (INAIR has no bottom center command) and INAIR keeps one pinned window,
 * so Toolkit pins again the window that lost its pin, read from INAIR's own log lines; an amber line under Bottom
 * center says so. And an app automation's gesture mode gets "When you leave the app": the earlier mode, Native Air
 * Mouse, or keep it.
 */
final class Repin970Fixture {
    private static final String POSITION_APP = "com.android.settings", GESTURE_APP = "com.android.chrome",
            GROUP_APP = "com.android.vending";
    private static final int MEDIA = CircularGestureView.Mode.MEDIA.ordinal() + 1;
    private static final int VOLUME = CircularGestureView.Mode.VOLUME.ordinal() + 1;
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Repin970Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Repin970Fixture f = new Repin970Fixture(inst);
        Context context = f.context;
        f.pinWatch();
        f.words();
        f.helperLeave();
        f.backupAndSearch();
        Map<String, PerAppAutomationSettings.Rule> before = new HashMap<>(PerAppAutomationSettings.load(context));
        // A run of this check that crashed (970's first try) left its own seeds behind: they aren't the emulator's.
        if (PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.BOTTOM_CENTER).equals(before.get(POSITION_APP)))
            before.remove(POSITION_APP);
        if (PerAppAutomationSettings.DEFAULT.withGesture(PerAppAutomationSettings.SINGLE, MEDIA).equals(before.get(GESTURE_APP)))
            before.remove(GESTURE_APP);
        SharedPreferences store = context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
        Map<String, Set<String>> kept = new HashMap<>();
        for (String key : List.of(GestureLeave.SINGLE_KEY, GestureLeave.MULTI_KEY, PerAppAutomationSettings.TURNED_OFF,
                PerAppAutomationSettings.LAST_TRIGGERED)) kept.put(key, store.getStringSet(key, null));
        try {
            for (String pkg : List.of(POSITION_APP, GESTURE_APP, GROUP_APP))
                PerAppAutomationSettings.save(context, pkg, before.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT),
                        PerAppAutomationSettings.DEFAULT);
            f.leaveStore();
            f.positionEditor();
            f.leaveEditor();
        } finally {
            Map<String, PerAppAutomationSettings.Rule> now = PerAppAutomationSettings.load(context);
            for (String pkg : List.of(POSITION_APP, GESTURE_APP, GROUP_APP))
                PerAppAutomationSettings.save(context, pkg, now.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT),
                        before.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT));
            SharedPreferences.Editor edit = store.edit();
            kept.forEach(edit::putStringSet);  // a null set removes the key
            edit.commit();
        }
        return f.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // ---- INAIR's pin lines (from the Pod's 2026-11-26 11:54:50 log, as the helper's stream prints them) ----

    private static String line(String time, String message) {
        return "         " + time + "  8033  8104 I Unity   : " + message;
    }

    private void pinWatch() {
        String unpinned = "ScreenManager :  取消置顶后：";  // "after unpinning:"
        List<String> run = List.of(
                line("1795722890.498", "onWindowSetup displayId = 69,isSetup = True"),
                line("1795722890.511", unpinned + "name=Fourth,euler=(0.00, 332.73, 0.00)"),
                line("1795722890.511", unpinned + "name=Main,euler=(332.17, 0.00, 0.00)"),
                line("1795722890.511", unpinned + "name=Third,euler=(0.00, 7.49, 0.00)"),
                line("1795722890.511", unpinned + "name=Second,euler=(0.00, 34.75, 0.00)"),
                line("1795722890.823", unpinned + "name=Main,euler=(0.00, 350.11, 0.00)"),
                line("1795722890.955", "onWindowSetup displayId = 69,isSetup = False"),
                line("1795722890.957", unpinned + "name=Fourth,euler=(340.72, 346.29, 0.00)"));
        for (String text : run) check(PinWatch.relevant(text), "970: the helper passes INAIR's pin lines on");
        check(!PinWatch.relevant(line("1795722890.823", "ScreenManagerSetupScreen:AngleYBefore=-44.64123")),
                "...and nothing else");
        PinWatch watch = new PinWatch();
        watch.begin(69, "fourth", 1795722890000L);
        for (String text : run) watch.accept(text);
        check(watch.pinSeen() && watch.candidates() == 1 && "main".equals(watch.unpinnedSlot()),
                "970: Toolkit's pin took the pin off the Main window (" + watch.candidates() + ", "
                        + watch.unpinnedSlot() + ")");
        // 701's first run: nothing was pinned, so INAIR logs no unpinning batch.
        watch.begin(660, "main", 1793495924000L);
        watch.accept(line("1793495924.138", "onWindowSetup displayId = 660,isSetup = True"));
        watch.accept(line("1793495925.086", "onWindowSetup displayId = 660,isSetup = False"));
        watch.accept(line("1793495925.129", unpinned + "name=Main,euler=(349.82, 0.00, 0.00)"));
        check(watch.pinSeen() && watch.candidates() == 0, "Nothing pinned: nothing to pin again (our unpin doesn't count)");
        watch.begin(69, "main", 1795722890000L);
        for (String text : run) watch.accept(text);
        check(watch.candidates() == 0, "The window being moved was the pinned one: it isn't pinned back");
        watch.begin(69, "fourth", 1795722891000L);
        for (String text : run) watch.accept(text);
        check(!watch.pinSeen() && watch.candidates() == 0, "Lines from before this move are ignored");
        watch.begin(70, "fourth", 1795722890000L);
        for (String text : run) watch.accept(text);
        check(!watch.pinSeen(), "Another window's pin doesn't count");
        watch.begin(69, "fourth", 1795722890000L);
        watch.accept(run.get(0));
        watch.accept(line("1795722890.511", unpinned + "name=Main,euler=(332.17, 0.00, 0.00)"));
        watch.accept(line("1795722890.511", unpinned + "name=Fifth,euler=(340.00, 0.00, 0.00)"));
        check(watch.candidates() == 2 && watch.unpinnedSlot() == null, "Two at the top: unclear, so no re-pin");
        watch.end();
        check(!watch.pinSeen() && watch.candidates() == 0, "end() forgets the watch");
        check("main".equals(PinWatch.slotOf("vitual_display_main")) && "fourth".equals(PinWatch.slotOf("virtual_display_fourth"))
                        && PinWatch.slotOf("vitual_display_launcher") == null && PinWatch.slotOf(null) == null,
                "INAIR's app window displays are named after the slots");
        check(PinWatch.tiltedAtTopCentre(332.17f, 0f) && !PinWatch.tiltedAtTopCentre(0f, 350.11f)
                        && !PinWatch.tiltedAtTopCentre(340.72f, 346.29f) && PinWatch.tiltedAtTopCentre(349.82f, 359.9f),
                "At the top centre = pitched and straight ahead");
    }

    private void words() {
        check(WindowPositionRules.warning(WindowPositionRules.BOTTOM_CENTER) != null
                        && WindowPositionRules.warning(WindowPositionRules.TOP_CENTER) == null
                        && WindowPositionRules.warning(WindowPositionRules.CENTER) == null,
                "970: only Bottom center has the amber line");
        check(WindowPositionRules.WARNING_BOTTOM.contains("pinned again")
                        && WindowPositionRules.WARNING_BOTTOM.contains("one window pinned at a time"),
                "It says INAIR keeps one pinned window and the other gets pinned again");
        check(WindowPositionRules.ACTION_DETAIL_BOTTOM.endsWith(ShortcutActionMenu.WARNING_LINE
                        + WindowPositionRules.WARNING_BOTTOM.replace("the app's window", "the focused window")),
                "The action list's Move window to bottom center ends with the same amber line");
        check(!AutomationResults.reason(AutomationResults.REPINNED).isEmpty()
                        && !AutomationResults.reason(AutomationResults.REPIN_UNKNOWN).isEmpty()
                        && !AutomationResults.reason(AutomationResults.REPIN_FAILED).isEmpty()
                        && AutomationResults.REPIN_FAILED < AutomationResults.REASONS,
                "Recent runs says whether the other window was pinned again");
        check(AutomationResults.line(new AutomationResults.Result(System.currentTimeMillis(), AutomationResults.APPLIED,
                        AutomationResults.REPINNED, WindowPositionRules.BOTTOM_CENTER), System.currentTimeMillis(),
                        java.util.Locale.US).endsWith(": pinned your other window again"),
                "\"Applied just now: pinned your other window again\"");
        check(GestureLeave.LABELS.length == 3 && "Go back to the earlier mode".equals(GestureLeave.LABELS[0])
                        && "Switch to Native Air Mouse".equals(GestureLeave.LABELS[1])
                        && "Keep this mode".equals(GestureLeave.LABELS[2]) && GestureLeave.HINTS.length == 3,
                "970: the three leave choices");
    }

    // ---- The helper: what leaving the app switches to ----

    private void helperLeave() throws Exception {
        PrivilegedUserService helper = new PrivilegedUserService(null);
        inst.waitForIdleSync();
        Method target = PrivilegedUserService.class.getDeclaredMethod("leaveTarget", String.class, int.class);
        target.setAccessible(true);
        Field single = PrivilegedUserService.class.getDeclaredField("gestureLeave");
        Field multi = PrivilegedUserService.class.getDeclaredField("gestureLeaveMulti");
        Field ownerMulti = PrivilegedUserService.class.getDeclaredField("gestureRuleOwnerMulti");
        Field keep = PrivilegedUserService.class.getDeclaredField("GESTURE_LEAVE_KEEP");
        for (Field field : new Field[]{single, multi, ownerMulti, keep}) field.setAccessible(true);
        int kept = keep.getInt(null);
        int media = CircularGestureView.Mode.MEDIA.ordinal();
        single.set(helper, Map.of("a.native", GestureLeave.NATIVE, "a.keep", GestureLeave.KEEP));
        multi.set(helper, Map.of("a.native", GestureLeave.KEEP));
        ownerMulti.setBoolean(helper, false);
        check((int) target.invoke(helper, "a.other", media) == media, "970: no choice: back to the earlier mode");
        check((int) target.invoke(helper, "a.native", media) == GestureModeOrder.NATIVE,
                "Switch to Native Air Mouse whatever was on before");
        check((int) target.invoke(helper, "a.keep", media) == kept, "Keep this mode: nothing switches");
        ownerMulti.setBoolean(helper, true);
        check((int) target.invoke(helper, "a.native", media) == kept && (int) target.invoke(helper, "a.keep", media) == media,
                "Each window mode has its own choice (the one the rule applied in)");
        check(kept != GestureModeOrder.NATIVE && kept < 0, "Keep is not a mode");
        Method configure = PrivilegedUserService.class.getDeclaredMethod("configureGestureLeave", String[].class,
                int[].class);
        check(!(boolean) configure.invoke(helper, new String[]{"a.b"}, new int[]{1}),
                "The helper refuses values that aren't two per app");
    }

    // ---- Storage, effective choices, cleanup ----

    private void leaveStore() {
        String id = AutomationGroups.newId(AutomationGroups.load(context));
        try {
            leaveStore(id);
        } finally {
            AutomationGroups.remove(context, id);
        }
    }

    private void leaveStore(String id) {
        check(GestureLeave.valid(Set.of("com.a.b\u001f1", "g3\u001f2")) && GestureLeave.valid(Set.of()),
                "970: stored per app or per group, 1 Native or 2 keep");
        check(!GestureLeave.valid(Set.of("com.a.b\u001f0")) && !GestureLeave.valid(Set.of("com.a.b\u001f1", "com.a.b\u001f2"))
                        && !GestureLeave.valid(Set.of("nodot\u001f1")) && !GestureLeave.valid(Set.of("com.a.b\u001f3")),
                "The default isn't stored; one entry per app; nothing invalid");
        PerAppAutomationSettings.Rule own = PerAppAutomationSettings.DEFAULT.withGesture(PerAppAutomationSettings.SINGLE,
                MEDIA);
        check(PerAppAutomationSettings.save(context, GESTURE_APP, PerAppAutomationSettings.DEFAULT, own)
                && GestureLeave.set(context, GESTURE_APP, GestureLeave.NATIVE, GestureLeave.KEEP), "Seed an app choice");
        int[] stored = GestureLeave.get(context, GESTURE_APP);
        check(stored[0] == GestureLeave.NATIVE && stored[1] == GestureLeave.KEEP, "Read back");
        int[] helperGets = GestureLeave.forHelper(context).get(GESTURE_APP);
        check(helperGets != null && helperGets[0] == GestureLeave.NATIVE && helperGets[1] == GestureLeave.EARLIER,
                "The helper only gets a choice for a window mode whose gesture mode is set");
        check(PerAppAutomationSettings.setTurnedOff(context, GESTURE_APP, true)
                && !GestureLeave.forHelper(context).containsKey(GESTURE_APP), "A turned-off automation sends none");
        PerAppAutomationSettings.setTurnedOff(context, GESTURE_APP, false);
        // A group's gesture mode with its own choice; the app's own wins where it sets one.
        PerAppAutomationSettings.Rule groupRule = PerAppAutomationSettings.DEFAULT
                .withGesture(PerAppAutomationSettings.MULTI, VOLUME);
        check(GestureLeave.set(context, id, GestureLeave.EARLIER, GestureLeave.KEEP) && AutomationGroups.save(context,
                        new AutomationGroups.Group(id, "Leave test", true, "", List.of(GROUP_APP, GESTURE_APP), groupRule)),
                "Seed a group with a Multi-window gesture mode");
        int[] member = GestureLeave.forHelper(context).get(GROUP_APP);
        check(member != null && member[0] == GestureLeave.EARLIER && member[1] == GestureLeave.KEEP,
                "A group member gets the group's choice");
        int[] mixed = GestureLeave.forHelper(context).get(GESTURE_APP);
        check(mixed != null && mixed[0] == GestureLeave.NATIVE && mixed[1] == GestureLeave.KEEP,
                "The app's own Single-window choice, the group's Multi-window one");
        check(GestureLeave.clearApps(context) && GestureLeave.get(context, GESTURE_APP)[0] == GestureLeave.EARLIER
                        && GestureLeave.get(context, id)[1] == GestureLeave.KEEP,
                "Clear gesture mode rules clears the apps' choices; groups keep theirs");
        GestureLeave.set(context, GESTURE_APP, GestureLeave.NATIVE, GestureLeave.EARLIER);
        check(PerAppAutomationSettings.save(context, GESTURE_APP, own, PerAppAutomationSettings.DEFAULT)
                        && GestureLeave.get(context, GESTURE_APP)[0] == GestureLeave.EARLIER,
                "Removing the gesture mode removes its leave choice");
        check(AutomationGroups.save(context, new AutomationGroups.Group(id, "Leave test", true, "", List.of(GROUP_APP),
                        PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER)))
                        && GestureLeave.get(context, id)[1] == GestureLeave.EARLIER,
                "A group without the gesture mode keeps no leave choice");
        GestureLeave.set(context, id, GestureLeave.NATIVE, GestureLeave.EARLIER);
        check(AutomationGroups.remove(context, id) && GestureLeave.get(context, id)[0] == GestureLeave.EARLIER,
                "Removing a group removes its choice");
    }

    // ---- The editor ----

    private void positionEditor() throws Exception {
        PerAppAutomationSettings.Rule rule = PerAppAutomationSettings.DEFAULT
                .withPosition(WindowPositionRules.BOTTOM_CENTER);
        check(PerAppAutomationSettings.save(context, POSITION_APP, PerAppAutomationSettings.DEFAULT, rule),
                "Seed a Bottom center automation");
        Activity page = open(POSITION_APP);
        try {
            View decor = page.getWindow().getDecorView();
            TextView warning = (TextView) find(decor, "automation-position-warning");
            // ReadingText keeps the last two words together with a no-break space.
            String shownText = warning == null ? "" : warning.getText().toString().replace(' ', ' ');
            check(warning != null && warning.isShown() && WindowPositionRules.WARNING_BOTTOM.equals(shownText)
                            && warning.getCurrentTextColor() == PodUi.WARNING,
                    "970: an amber line under Bottom center says the pinned window gets pinned again ("
                            + (warning == null ? "missing" : warning.isShown() + " " + shownText) + ")");
            View selector = find(decor, "automation-position-value");
            Field optionsField = PodUi.Selector.class.getDeclaredField("options");
            optionsField.setAccessible(true);
            List<?> options = (List<?>) optionsField.get(selector);
            boolean amber = false;
            for (Object option : options) {
                CharSequence text = ((TextView) option).getText();
                if (!(text instanceof Spanned spanned) || !text.toString().startsWith("Bottom center")) continue;
                for (ForegroundColorSpan span : spanned.getSpans(0, text.length(), ForegroundColorSpan.class))
                    amber |= span.getForegroundColor() == PodUi.WARNING
                            && text.subSequence(spanned.getSpanStart(span), spanned.getSpanEnd(span)).toString()
                            .replace(' ', ' ').trim().equals(WindowPositionRules.WARNING_BOTTOM);
            }
            check(amber, "...and the same amber line under Bottom center in its menu");
            save(page, "repin-970-position");
        } finally {
            close(page);
        }
    }

    private void leaveEditor() throws Exception {
        PerAppAutomationSettings.Rule rule = PerAppAutomationSettings.DEFAULT.withGesture(PerAppAutomationSettings.SINGLE,
                MEDIA);
        check(PerAppAutomationSettings.save(context, GESTURE_APP, PerAppAutomationSettings.DEFAULT, rule),
                "Seed a gesture mode automation");
        Activity page = open(GESTURE_APP);
        try {
            View decor = page.getWindow().getDecorView();
            View row = find(decor, "automation-gesture-leave-row");
            View leave = find(decor, "automation-gesture-leave");
            check(row != null && row.isShown() && leave != null, "970: When you leave the app sits under the gesture mode");
            check(((PodUi.Selector) leave).selectedIndex() == GestureLeave.EARLIER && !shown(decor, "automation-header-save"),
                    "It starts at Go back to the earlier mode, with nothing to save");
            View mode = find(decor, "automation-gesture-value");
            int[] a = new int[2], b = new int[2];
            inst.runOnMainSync(() -> { mode.getLocationOnScreen(a); row.getLocationOnScreen(b); });
            int gap = b[1] - (a[1] + mode.getHeight());
            check(gap > -mode.getHeight() && b[1] > a[1], "...right under it (" + gap + " px)");
            choose(leave, GestureLeave.NATIVE);
            check(shown(decor, "automation-header-save"), "Changing it is a change (Save shows)");
            save(page, "repin-970-leave");
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-header-save").performClick());
            awaitSaved(page);
            int[] stored = GestureLeave.get(context, GESTURE_APP);
            check(stored[0] == GestureLeave.NATIVE && stored[1] == GestureLeave.EARLIER, "Save stores it for Single-window");
        } finally {
            close(page);
        }
        page = open(GESTURE_APP);
        try {
            View decor = page.getWindow().getDecorView();
            View leave = find(decor, "automation-gesture-leave");
            check(((PodUi.Selector) leave).selectedIndex() == GestureLeave.NATIVE, "It opens with the saved choice");
            choose(leave, GestureLeave.KEEP);
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-header-discard").performClick());
            inst.waitForIdleSync();
            View again = find(decor, "automation-gesture-leave");
            check(((PodUi.Selector) again).selectedIndex() == GestureLeave.NATIVE
                            && GestureLeave.get(context, GESTURE_APP)[0] == GestureLeave.NATIVE,
                    "Discard goes back to the saved choice");
        } finally {
            close(page);
        }
    }

    private void backupAndSearch() throws Exception {
        Field specsField = SettingsBackup.class.getDeclaredField("SPECS");
        specsField.setAccessible(true);
        String all = ((Map<?, ?>) specsField.get(null)).keySet().toString();
        check(all.contains(GestureLeave.SINGLE_KEY) && all.contains(GestureLeave.MULTI_KEY),
                "970: backup and restore keep the leave choices");
        String title = "When you leave the app (gesture mode)";
        boolean found = false;
        for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) found |= title.equals(entry.title());
        check(found && !AllSettingsCatalog.DESCRIPTIONS.getOrDefault(title, "").isEmpty(),
                "Search and All settings list it");
    }

    // ---- helpers ----

    private Activity open(String pkg) {
        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        return page;
    }

    private void close(Activity page) {
        inst.runOnMainSync(page::finish);
        inst.waitForIdleSync();
    }

    private View find(View decor, String tag) {
        View[] out = new View[1];
        inst.runOnMainSync(() -> out[0] = decor.findViewWithTag(tag));
        return out[0];
    }

    private boolean shown(View decor, String tag) {
        boolean[] out = new boolean[1];
        inst.runOnMainSync(() -> {
            View view = decor.findViewWithTag(tag);
            out[0] = view != null && view.isShown();
        });
        return out[0];
    }

    private void choose(View selector, int index) {
        inst.runOnMainSync(() -> {
            try {
                Method method = PodUi.Selector.class.getDeclaredMethod("choose", int.class);
                method.setAccessible(true);
                method.invoke(selector, index);
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError(failure);
            }
        });
        inst.waitForIdleSync();
    }

    private void awaitSaved(Activity page) throws Exception {
        Field saving = PerAppAutomationsActivity.class.getDeclaredField("saving");
        saving.setAccessible(true);
        for (int i = 0; i < 50; i++) {
            Thread.sleep(100L);
            inst.waitForIdleSync();
            boolean[] busy = new boolean[1];
            inst.runOnMainSync(() -> {
                try { busy[0] = saving.getBoolean(page); } catch (IllegalAccessException e) { throw new AssertionError(e); }
            });
            if (!busy[0]) return;
        }
        throw new AssertionError("The save didn't finish");
    }

    private void save(Activity page, String name) {
        inst.runOnMainSync(() -> {
            View root = page.getWindow().getDecorView();
            if (root.getWidth() == 0) return;
            Bitmap shot = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
            root.draw(new Canvas(shot));
            int width = context.getResources().getDisplayMetrics().widthPixels;
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                    new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
                shot.compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (java.io.IOException ignored) {
                // the picture is only for review
            }
        });
    }
}
