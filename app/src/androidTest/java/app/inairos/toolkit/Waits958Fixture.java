package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Window position ("When it opens · wait", Multi-window tab) and AI 3D ("In 3D display mode · wait",
 * both tabs) get their own waits, for app rules and app groups. Layout and fan mode don't wait.
 */
final class Waits958Fixture {
    private static final String CHROME = "com.android.chrome", QA = "qa.waits.nine";
    private static final int S = PerAppAutomationSettings.SINGLE, M = PerAppAutomationSettings.MULTI;
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Waits958Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Waits958Fixture fixture = new Waits958Fixture(inst);
        fixture.model();
        fixture.storage();
        fixture.groups();
        fixture.helper();
        fixture.search();
        fixture.editor();
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // ---- The rule ----

    private void model() {
        PerAppAutomationSettings.Rule rule = PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.TOP_CENTER)
                .withWaitPosition(5).withAi3d(S, Ai3dRules.ENABLE).withWaitAi3d(S, 7).withWaitAi3d(M, 9);
        check(rule.effectiveWaitPosition() == 5 && rule.effectiveWaitAi3d(S) == 7, "Each wait counts with its action");
        check(rule.effectiveWaitAi3d(M) == AutomationWait.NONE, "AI 3D's Multi-window wait needs Multi-window's AI 3D");
        check(rule.hasWaits() && rule.withoutUnusedWaits().waitAi3dMulti() == AutomationWait.NONE
                        && rule.withoutUnusedWaits().waitAi3d() == 7,
                "An unused wait isn't kept; a used one is");
        check(!PerAppAutomationSettings.DEFAULT.withWaitPosition(5).hasWaits()
                        && PerAppAutomationSettings.DEFAULT.withWaitPosition(5).effectiveWaitPosition() == 0,
                "A position wait without a position doesn't count");
        check(rule.copyMode(S, M).ai3d(M) == Ai3dRules.ENABLE && rule.copyMode(S, M).waitAi3d(M) == 7,
                "Copy from the other tab copies AI 3D's wait");
        PerAppAutomationSettings.Rule adapted = PerAppAutomationSettings.adaptForApp(rule, "com.example.other",
                context.getPackageName());
        check(adapted.waitPosition() == 5 && adapted.waitAi3d() == 7, "Copy to another app keeps the waits");
        PerAppAutomationSettings.Rule old = new PerAppAutomationSettings.Rule(AppPreferences.WindowLayout.DEFAULT,
                AppPreferences.WindowLayout.DEFAULT, WindowPositionRules.DEFAULT, Ai3dRules.UNCHANGED, Ai3dRules.UNCHANGED,
                PerAppAutomationSettings.UNCHANGED, PerAppAutomationSettings.UNCHANGED, PerAppAutomationSettings.UNCHANGED,
                0, AutomationWait.NONE, AutomationWait.NONE, AutomationWait.NONE, AutomationWait.NONE);
        check(old.waitPosition() == AutomationWait.NONE && old.waitAi3d() == AutomationWait.NONE
                        && old.waitAi3dMulti() == AutomationWait.NONE, "The earlier form has no new waits");
    }

    // ---- Saving, clearing and backups ----

    private void storage() {
        PerAppAutomationSettings.Rule current = current(QA);
        PerAppAutomationSettings.Rule rule = PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER)
                .withWaitPosition(4).withAi3d(M, Ai3dRules.ENABLE).withWaitAi3d(M, 6);
        SharedPreferences prefs = context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
        Map<String, Integer> positions = new java.util.HashMap<>(WindowPositionSettings.load(context));
        Map<String, Integer> ai3d = new java.util.HashMap<>(Ai3dSettings.load(context));
        String[] keys = {PerAppAutomationSettings.AI3D_MULTI, PerAppAutomationSettings.WAIT_POSITION,
                PerAppAutomationSettings.WAIT_AI3D, PerAppAutomationSettings.WAIT_AI3D_MULTI};
        Map<String, Set<String>> raw = new java.util.HashMap<>();
        for (String key : keys) raw.put(key, new HashSet<>(prefs.getStringSet(key, Set.of())));
        try {
            check(PerAppAutomationSettings.save(context, QA, current, rule), "Save a rule with both waits");
            PerAppAutomationSettings.Rule loaded = current(QA);
            check(loaded.waitPosition() == 4 && loaded.waitAi3dMulti() == 6, "They load back: " + loaded);
            check(PerAppAutomationSettings.loadWaits(context, PerAppAutomationSettings.WAIT_POSITION).get(QA) == 4
                            && PerAppAutomationSettings.loadWaits(context, PerAppAutomationSettings.WAIT_AI3D_MULTI).get(QA) == 6,
                    "Stored per app, in seconds");
            check(PerAppAutomationSettings.clearPositionRules(context)
                            && !PerAppAutomationSettings.loadWaits(context, PerAppAutomationSettings.WAIT_POSITION).containsKey(QA)
                            && current(QA).position() == WindowPositionRules.DEFAULT,
                    "Clear window position rules clears their waits");
            check(PerAppAutomationSettings.clearAi3dRules(context)
                            && !PerAppAutomationSettings.loadWaits(context, PerAppAutomationSettings.WAIT_AI3D_MULTI).containsKey(QA),
                    "Clear AI 3D app rules clears their waits");
            for (String key : new String[]{PerAppAutomationSettings.WAIT_POSITION, PerAppAutomationSettings.WAIT_AI3D,
                    PerAppAutomationSettings.WAIT_AI3D_MULTI}) {
                check(PerAppAutomationSettings.isWaitKey(key), key + " is backed up, restored and reset with the waits");
                check(PerAppAutomationSettings.validModes(Set.of(QA + "\u001f30"), key)
                                && !PerAppAutomationSettings.validModes(Set.of(QA + "\u001f9999"), key),
                        key + " accepts a wait up to 10 minutes only");
            }
        } finally {
            PerAppAutomationSettings.save(context, QA, current(QA), current);
            WindowPositionSettings.save(context, positions);
            Ai3dSettings.save(context, ai3d);
            SharedPreferences.Editor edit = prefs.edit();
            raw.forEach(edit::putStringSet);
            edit.commit();
        }
    }

    private PerAppAutomationSettings.Rule current(String pkg) {
        return PerAppAutomationSettings.load(context).getOrDefault(pkg, PerAppAutomationSettings.DEFAULT);
    }

    // ---- App groups ----

    private void groups() {
        PerAppAutomationSettings.Rule withWaits = PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER)
                .withWaitPosition(4).withAi3d(M, Ai3dRules.ENABLE).withWaitAi3d(M, 3);
        AutomationGroups.Group group = new AutomationGroups.Group("g1", "Video", true, "", List.of(QA), withWaits);
        String encoded = AutomationGroups.encode(group);
        check(encoded.substring(encoded.lastIndexOf('\u001f') + 1).split(",", -1).length == 16,
                "A group with the new waits stores 16 values");
        AutomationGroups.Group back = AutomationGroups.decode(encoded);
        check(back != null && back.rule().waitPosition() == 4 && back.rule().waitAi3dMulti() == 3,
                "They read back");
        AutomationGroups.Group plain = group.withRule(PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER));
        String plainEncoded = AutomationGroups.encode(plain);
        check(plainEncoded.substring(plainEncoded.lastIndexOf('\u001f') + 1).split(",", -1).length == 13,
                "Without them a group keeps 951's 13 values (still readable by an older Toolkit)");
        check(AutomationGroups.decode(plainEncoded) != null
                        && AutomationGroups.decode(plainEncoded).rule().waitPosition() == AutomationWait.NONE,
                "13 values read with no new waits");
        String toolkit = context.getPackageName();
        PerAppAutomationSettings.Rule merged = AutomationGroups.merge(PerAppAutomationSettings.DEFAULT, withWaits, Set.of(),
                QA, toolkit);
        check(merged.position() == WindowPositionRules.CENTER && merged.waitPosition() == 4
                        && merged.waitAi3dMulti() == 3, "An app takes the group's waits with its actions");
        PerAppAutomationSettings.Rule own = PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.TOP_CENTER)
                .withWaitPosition(2);
        PerAppAutomationSettings.Rule mergedOwn = AutomationGroups.merge(own, withWaits, Set.of(), QA, toolkit);
        check(mergedOwn.position() == WindowPositionRules.TOP_CENTER && mergedOwn.waitPosition() == 2
                        && mergedOwn.waitAi3dMulti() == 3,
                "The app's own position keeps its own wait; AI 3D still comes from the group");
        PerAppAutomationSettings.Rule skipped = AutomationGroups.merge(PerAppAutomationSettings.DEFAULT, withWaits,
                Set.of(AutomationGroups.POSITION), QA, toolkit);
        check(skipped.position() == WindowPositionRules.DEFAULT && skipped.effectiveWaitPosition() == 0,
                "A skipped position leaves no wait behind");
    }

    // ---- The helper ----

    private void helper() throws Exception {
        List<Map<String, Long>> six = PrivilegedUserService.appWaitMaps(new String[]{"qa.a", "qa.b"},
                new int[]{1, 2, 0, 5, 6, 7, 0, 0, 0, 0, 0, 8});
        check(six != null && six.size() == 6 && six.get(0).equals(Map.of("qa.a", 1000L))
                        && six.get(1).equals(Map.of("qa.a", 2000L)) && six.get(2).isEmpty()
                        && six.get(3).equals(Map.of("qa.a", 5000L)) && six.get(4).equals(Map.of("qa.a", 6000L))
                        && six.get(5).equals(Map.of("qa.a", 7000L, "qa.b", 8000L)),
                "Six per app: gesture, open, between, position, AI 3D Single, AI 3D Multi: " + six);
        List<Map<String, Long>> three = PrivilegedUserService.appWaitMaps(new String[]{"qa.a"}, new int[]{1, 2, 3});
        check(three != null && three.get(0).equals(Map.of("qa.a", 1000L)) && three.get(3).isEmpty()
                        && three.get(4).isEmpty() && three.get(5).isEmpty(),
                "An older Toolkit's three per app leaves position and AI 3D without waits");
        check(PrivilegedUserService.appWaitMaps(new String[]{"qa.a"}, new int[]{1, 2, 3, 4}) == null
                        && PrivilegedUserService.appWaitMaps(new String[]{"qa.a"}, new int[]{1, 2, 3, 4, 5, 9999}) == null
                        && PrivilegedUserService.appWaitMaps(new String[]{"qa.a", "qa.a"}, new int[6]) == null,
                "Wrong lengths, waits over 10 minutes and repeated apps are refused");
        for (String name : new String[]{"appPositionWaitMs", "appAi3dWaitMs", "appAi3dWaitMsMulti"}) {
            Field field = PrivilegedUserService.class.getDeclaredField(name);
            check(java.lang.reflect.Modifier.isVolatile(field.getModifiers()), name + " is shared with the worker");
        }
        Method delayed = PrivilegedUserService.class.getDeclaredMethod("runDelayedPosition", long.class, String.class, int.class,
                int.class, int.class, java.util.function.BooleanSupplier.class, long.class);
        delayed.setAccessible(true);
        check(PrivilegedUserService.class.getDeclaredMethod("applyDelayedAi3d", DisplayModePanel.WindowTarget.class,
                int.class, int.class, Ai3dLaunchState.Attempt.class, String.class, long.class, long.class,
                long.class) != null,  // Its run key and id instead of the AI 3D revision
                "AI 3D has its delayed step");
        PrivilegedUserService service = new PrivilegedUserService(null);
        Field busyField = PrivilegedUserService.class.getDeclaredField("windowPositionBusy");
        busyField.setAccessible(true);
        java.util.concurrent.atomic.AtomicBoolean busy = (java.util.concurrent.atomic.AtomicBoolean) busyField.get(service);
        long future = android.os.SystemClock.elapsedRealtime() + 60_000L;
        inst.runOnMainSync(() -> {
            try {
                delayed.invoke(service, 123L, QA, 1, 2, WindowPositionRules.CENTER,
                        (java.util.function.BooleanSupplier) () -> false, future);
                delayed.invoke(service, 123L, QA, 1, 2, WindowPositionRules.TOP_CENTER,
                        (java.util.function.BooleanSupplier) () -> true, android.os.SystemClock.elapsedRealtime() - 1L);
            } catch (ReflectiveOperationException failure) {
                throw new RuntimeException(failure);
            }
        });
        check(!busy.get(), "After its wait, a position whose rule changed or whose time ran out is dropped");
    }

    // ---- Search ----

    private void search() {
        // Smart folder label in the group editor.
        check("Also include apps from App Drawer's Smart folder:".equals(PerAppAutomationsActivity.SMART_LABEL)
                        && "None".equals(PerAppAutomationsActivity.SMART_NONE),
                "The Smart folder line says it's the App Drawer's and that it includes apps");
        for (String title : new String[]{"Wait before window position", "Wait before AI 3D"}) {
            boolean found = false;
            for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) found |= title.equals(entry.title());
            check(found && !AllSettingsCatalog.DESCRIPTIONS.getOrDefault(title, "").isEmpty(),
                    "Search and All settings list '" + title + "'");
        }
    }

    // ---- The editor ----

    private void editor() throws Exception {
        PerAppAutomationSettings.Rule original = current(CHROME);
        Activity[] page = new Activity[1];
        try {
            check(PerAppAutomationSettings.save(context, CHROME, original, PerAppAutomationSettings.DEFAULT
                            .withLayout(M, AppPreferences.WindowLayout.LANDSCAPE).withPosition(WindowPositionRules.TOP_CENTER)
                            .withAi3d(M, Ai3dRules.ENABLE)),
                    "Chrome with a layout, a position and AI 3D on the Multi-window tab");
            page[0] = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, CHROME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            inst.waitForIdleSync();
            Activity editor = page[0];
            View decor = editor.getWindow().getDecorView();
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-edit-multi").performClick());
            inst.waitForIdleSync();
            String[] seen = new String[4];
            boolean[] layout = new boolean[4];
            inst.runOnMainSync(() -> {
                View condition = decor.findViewWithTag("automation-position-condition");
                Button chip = decor.findViewWithTag("automation-wait-position");
                View block = decor.findViewWithTag("automation-rule-Window layout");
                View ai = decor.findViewWithTag("automation-ai3d-condition");
                Button aiChip = decor.findViewWithTag("automation-wait-ai3d");
                layout[0] = visible(condition) && visible(chip);
                seen[0] = text(condition);
                seen[1] = chip == null ? null : chip.getText().toString();
                seen[2] = text(block);
                layout[1] = visible(ai) && visible(aiChip);
                seen[3] = text(ai);
                View layoutValue = decor.findViewWithTag("automation-layout-value");
                View positionValue = decor.findViewWithTag("automation-position-value");
                layout[2] = layoutValue != null && positionValue != null && condition != null
                        && top(layoutValue) < top(condition) && top(condition) < top(positionValue);
                layout[3] = aiChip != null && PerAppAutomationsActivity.CHIP_AI3D.contentEquals(aiChip.getText());
            });
            check(layout[0], "A set position shows its condition line with a wait chip");
            check(seen[0] != null && seen[0].contains("When it opens") && seen[0].contains("wait"),
                    "It reads When it opens · wait: " + seen[0]);
            check(PerAppAutomationsActivity.CHIP_POSITION.equals(seen[1]), "Muted built-in time on the chip: " + seen[1]);
            check(seen[2] != null && seen[2].contains("Set window layout to") && seen[2].contains("Set window position to")
                            && !seen[2].contains("and window position to"),
                    "The position is on its own row (the wait delays only the position): " + seen[2]);
            check(layout[2], "Layout row, then the position's condition, then the position row");
            check(layout[1] && seen[3] != null && seen[3].contains("In 3D display mode") && layout[3],
                    "AI 3D: In 3D display mode · wait, with its chip: " + seen[3]);
            int[] gaps = new int[4];
            inst.runOnMainSync(() -> {
                View divider = decor.findViewWithTag("automation-position-divider");
                View layoutValue = decor.findViewWithTag("automation-layout-value");
                View condition = decor.findViewWithTag("automation-position-condition");
                View positionValue = decor.findViewWithTag("automation-position-value");
                // The condition row reaches up past the rule (its text sits low in it), as in every action.
                gaps[0] = visible(divider) && top(layoutValue) < top(divider) && top(divider) < top(positionValue) ? 1 : 0;
                gaps[1] = top(decor.findViewWithTag("automation-position-note")) - top(positionValue);
                gaps[2] = top(decor.findViewWithTag("automation-ai3d-requirement"))
                        - top(decor.findViewWithTag("automation-ai3d-action"));
                // From the faint rule to the condition, as in the next action down (AI 3D, after its own rule).
                View aiBlock = decor.findViewWithTag("automation-rule-AI 3D");
                android.view.ViewGroup list = (android.view.ViewGroup) aiBlock.getParent();
                View aiRule = list.getChildAt(list.indexOfChild(aiBlock) - 1);
                View aiCondition = decor.findViewWithTag("automation-ai3d-condition");
                gaps[3] = Math.abs((top(condition) - top(divider)) - (top(aiCondition) - top(aiRule)));
            });
            check(gaps[0] == 1, "A faint rule between the layout and the position, like between other actions");
            check(Math.abs(gaps[1] - gaps[2]) <= 2, "The position's note sits as close under it as AI 3D's: "
                    + gaps[1] + " vs " + gaps[2]);
            check(gaps[3] <= PodUi.dp(context, 4), "The rule-to-condition gap matches the other actions: off by " + gaps[3]);
            setWait(decor, "automation-wait-position", "05", PerAppAutomationsActivity.BUILT_IN_POSITION);
            setWait(decor, "automation-wait-ai3d", "08", PerAppAutomationsActivity.BUILT_IN_AI3D);
            PerAppAutomationSettings.Rule draft = draft(editor);
            check(draft.waitPosition() == 5 && draft.waitAi3d(M) == 8 && draft.waitAi3d(S) == AutomationWait.NONE,
                    "The chips set the waits (AI 3D on this tab only): " + draft);
            capture("waits-958-editor");
            // Naming moved into the gear menu; the card ends with its last action (no name row).
            boolean[] gone = new boolean[1];
            inst.runOnMainSync(() -> gone[0] = decor.findViewWithTag("automation-name-divider") == null
                    && decor.findViewWithTag("automation-editor-name") == null
                    && decor.findViewWithTag("automation-gear") != null);
            check(gone[0], "No name row at the bottom of the card; the gear holds naming (959)");
            capture("waits-958-name");
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-header-save").performClick());
            inst.waitForIdleSync();
            PerAppAutomationSettings.Rule saved = current(CHROME);
            check(saved.waitPosition() == 5 && saved.waitAi3dMulti() == 8, "Save keeps them: " + saved);
            Method parts = PerAppAutomationsActivity.class.getDeclaredMethod("modeParts", String.class,
                    PerAppAutomationSettings.Rule.class, int.class, boolean.class, java.util.function.Function.class);
            parts.setAccessible(true);
            @SuppressWarnings("unchecked") List<String> card = (List<String>) parts.invoke(null, CHROME, saved, M, false, java.util.function.Function.identity());
            check(card.contains("Landscape, Top center after 5 s") && card.contains("AI 3D: On after 8 s"),
                    "The card says each wait: " + card);
        } finally {
            if (page[0] != null) {
                Activity open = page[0];
                inst.runOnMainSync(open::finish);
                inst.waitForIdleSync();
            }
            PerAppAutomationSettings.save(context, CHROME, current(CHROME), original);
        }
    }

    /** Opens a wait chip, checks its line, types {@code seconds} and closes it with the pad's Done. */
    private void setWait(View decor, String tag, String seconds, String builtIn) {
        String[] seen = new String[2];
        inst.runOnMainSync(() -> {
            decor.findViewWithTag(tag).performClick();
            TextView line = decor.findViewWithTag(tag + "-builtin");
            seen[0] = line == null ? null : line.getText().toString().replace(' ', ' ');
        });
        inst.waitForIdleSync();
        check(builtIn.equals(seen[0]), tag + " says what it counts from: " + seen[0]);
        inst.runOnMainSync(() -> {
            EditText box = decor.findViewWithTag(tag + "-sec");
            box.setText(seconds);
            box.onEditorAction(EditorInfo.IME_ACTION_DONE);
        });
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> seen[1] = ((Button) decor.findViewWithTag(tag)).getText().toString());
        check(("0:" + seconds).equals(seen[1]), tag + " shows the time: " + seen[1]);
    }

    private PerAppAutomationSettings.Rule draft(Activity editor) throws ReflectiveOperationException {
        Field field = PerAppAutomationsActivity.class.getDeclaredField("draft");
        field.setAccessible(true);
        PerAppAutomationSettings.Rule[] out = new PerAppAutomationSettings.Rule[1];
        inst.runOnMainSync(() -> {
            try {
                out[0] = (PerAppAutomationSettings.Rule) field.get(editor);
            } catch (IllegalAccessException failure) {
                throw new RuntimeException(failure);
            }
        });
        return out[0];
    }

    private static String text(View view) {
        if (view == null) return null;
        StringBuilder out = new StringBuilder();
        collect(view, out);
        return out.toString().replace(' ', ' ');
    }

    private static void collect(View view, StringBuilder out) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (view instanceof TextView label) out.append(label.getText()).append(' ');
        if (view instanceof android.view.ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), out);
    }

    private static boolean visible(View view) {
        return view != null && view.isShown();
    }

    private static int top(View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return at[1];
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
