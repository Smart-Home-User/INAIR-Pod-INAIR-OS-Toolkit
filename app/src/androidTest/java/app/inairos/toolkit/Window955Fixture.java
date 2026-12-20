package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/**
 * The Window position menu says what each choice does (Center & recenter view, Top center (pinned), Bottom
 * center, Leave unchanged), under each choice and, once picked, under the row; Recenter view says what it does; and the
 * three window positions are button, touch zone and drawn gesture actions (XR multi-window, the focused window).
 */
final class Window955Fixture {
    private static final String CHROME = "com.android.chrome";
    private static final int CENTER = 25, TOP = 26, BOTTOM = 27;
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Window955Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Window955Fixture fixture = new Window955Fixture(inst);
        fixture.wording();
        fixture.actions();
        fixture.helper();
        fixture.backupAndSearch();
        fixture.feedback();
        fixture.selectorHints();
        fixture.actionMenu();
        fixture.editor();
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // Window control labels

    private void wording() {
        check("Center & recenter view".equals(WindowPositionRules.label(WindowPositionRules.CENTER))
                        && "Top center".equals(WindowPositionRules.label(WindowPositionRules.TOP_CENTER))
                        && "Bottom center".equals(WindowPositionRules.label(WindowPositionRules.BOTTOM_CENTER))
                        && "Leave unchanged".equals(WindowPositionRules.label(WindowPositionRules.DEFAULT)),
                "The menu names");
        // 990: Center unpins a window pinned at the top first (it used to say it stays at the top).
        check(("Moves the app's window to the middle of the row and centers the view in front of you. If it was "
                        + "pinned at the top, it gets unpinned first.").equals(WindowPositionRules.hint(WindowPositionRules.CENTER)),
                "Center & recenter view's line");
        String top = "Pins the app's window at the top, centered above the other app windows. Look up to see it, or drag down "
                + "the mini bar under your app windows if your display doesn't support 3DoF.";
        check(top.equals(WindowPositionRules.hint(WindowPositionRules.TOP_CENTER))
                        && top.equals(WindowPositionRules.note(WindowPositionRules.TOP_CENTER)),
                "Top center's line, the same in the menu and under the row (owner)");
        check(("Moves the app's window to the middle of the bottom row, even if it was pinned at the top. "
                        + "It doesn't recenter the view.")
                        .equals(WindowPositionRules.hint(WindowPositionRules.BOTTOM_CENTER)),
                "Bottom center's line");
        check(WindowPositionRules.hint(WindowPositionRules.DEFAULT) == null
                        && WindowPositionRules.note(WindowPositionRules.DEFAULT) == null,
                "Leave unchanged has no line in the menu (owner) and no note under the row");
        check("Every window stays where it was. Only the view gets centered in front of you."
                        .equals(WindowPositionRules.HINT_RECENTER_VIEW), "Recenter view's line");
        check(WindowPositionRules.hint(WindowPositionRules.CENTER).equals(WindowPositionRules.note(WindowPositionRules.CENTER))
                        && WindowPositionRules.hint(WindowPositionRules.BOTTOM_CENTER)
                        .equals(WindowPositionRules.note(WindowPositionRules.BOTTOM_CENTER)),
                "Center and Bottom center show the same line under the row");
    }

    // ---- The shared action list ----

    private void actions() {
        check(AppPreferences.ShortcutAction.CENTER_WINDOW.code == CENTER
                        && AppPreferences.ShortcutAction.PIN_WINDOW_TOP.code == TOP
                        && AppPreferences.ShortcutAction.WINDOW_BOTTOM_CENTER.code == BOTTOM
                        && AppPreferences.HomeAction.fromCode(CENTER) == AppPreferences.HomeAction.CENTER_WINDOW
                        && AppPreferences.HomeAction.fromCode(TOP) == AppPreferences.HomeAction.PIN_WINDOW_TOP
                        && AppPreferences.HomeAction.fromCode(BOTTOM) == AppPreferences.HomeAction.WINDOW_BOTTOM_CENTER,
                "Codes 25-27 in both action lists");
        check("Center window & recenter view".equals(AppPreferences.ShortcutAction.CENTER_WINDOW.label)
                        && "Pin window at top center".equals(AppPreferences.ShortcutAction.PIN_WINDOW_TOP.label)
                        && "Move window to bottom center".equals(AppPreferences.ShortcutAction.WINDOW_BOTTOM_CENTER.label)
                        && AppPreferences.HomeAction.CENTER_WINDOW.label.equals(AppPreferences.ShortcutAction.CENTER_WINDOW.label),
                "Action names say what they do (not the bare 'Bottom center', which is also a touch zone)");
        check(WindowPositionRules.ruleForAction(CENTER) == WindowPositionRules.CENTER
                        && WindowPositionRules.ruleForAction(TOP) == WindowPositionRules.TOP_CENTER
                        && WindowPositionRules.ruleForAction(BOTTOM) == WindowPositionRules.BOTTOM_CENTER
                        && WindowPositionRules.ruleForAction(AppPreferences.ShortcutAction.RECENTER_VIEW.code)
                        == WindowPositionRules.DEFAULT,
                "Each action runs the same rule as the Automations choice");
        int[] sources = {ShortcutActionChoices.SOURCE_LONG_HOME, ShortcutActionChoices.SOURCE_CENTER_HOME,
                ShortcutActionChoices.SOURCE_CENTER_VOLUME, ShortcutActionChoices.SOURCE_BOTTOM_HOLD, ShortcutActionChoices.DRAW};
        for (int source : sources) {
            List<AppPreferences.ShortcutAction> multi = ShortcutActionChoices.choices(true, ExternalShortcutPolicy.MULTI, source);
            int recenter = multi.indexOf(AppPreferences.ShortcutAction.RECENTER_VIEW);
            // Top center, Bottom center, then Center & recenter view.
            check(recenter >= 0 && multi.indexOf(AppPreferences.ShortcutAction.PIN_WINDOW_TOP) == recenter + 1
                            && multi.indexOf(AppPreferences.ShortcutAction.WINDOW_BOTTOM_CENTER) == recenter + 2
                            && multi.indexOf(AppPreferences.ShortcutAction.CENTER_WINDOW) == recenter + 3,
                    "Offered in Multi-window right after Recenter view, source " + source);
            for (int code : new int[]{CENTER, TOP, BOTTOM})
                check(!ShortcutActionChoices.offered(true, ExternalShortcutPolicy.SINGLE, source, code)
                                // Draw mode always has an external display, so only buttons and edges are asked.
                                && (source == ShortcutActionChoices.DRAW
                                || !ShortcutActionChoices.offered(false, ExternalShortcutPolicy.MULTI, source, code)),
                        "Not offered in Single-window or without an external display, source " + source);
        }
        for (AppPreferences.ShortcutAction action : new AppPreferences.ShortcutAction[]{
                AppPreferences.ShortcutAction.CENTER_WINDOW, AppPreferences.ShortcutAction.PIN_WINDOW_TOP,
                AppPreferences.ShortcutAction.WINDOW_BOTTOM_CENTER})
            check(ShortcutActionChoices.section(action) == ShortcutActionMenu.SECTION_MULTI
                            && ShortcutActionChoices.detail(action, ShortcutActionChoices.SOURCE_CENTER_HOME) != null,
                    action + " sits with the Multi-window actions and has its grey line");
        check(WindowPositionRules.HINT_RECENTER_VIEW.equals(ShortcutActionChoices.detail(
                        AppPreferences.ShortcutAction.RECENTER_VIEW, ShortcutActionChoices.SOURCE_BOTTOM_HOLD)),
                "Recenter view shows its line in the action list too");
        check(ExternalShortcutPolicy.safeAction(ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.CENTER_HOME, CENTER)
                        == AppPreferences.ShortcutAction.NATIVE_DEFAULT.code
                        && ExternalShortcutPolicy.safeAction(ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.BOTTOM_HOLD, TOP)
                        == AppPreferences.ShortcutAction.NONE.code
                        && ExternalShortcutPolicy.safeAction(ExternalShortcutPolicy.MULTI, ExternalShortcutPolicy.BOTTOM_HOLD, BOTTOM) == BOTTOM
                        && ExternalShortcutPolicy.safeAction(ExternalShortcutPolicy.MULTI, ExternalShortcutPolicy.LONG_HOME, CENTER) == CENTER
                        && ExternalShortcutPolicy.safeAction(ExternalShortcutPolicy.MULTI, ExternalShortcutPolicy.RIGHT_HOLD, TOP) == TOP,
                "Single-window refuses them; Multi-window buttons, edges and Long Home keep them");
        check(ExternalShortcutPolicy.multiOnly(CENTER) && ExternalShortcutPolicy.multiOnly(TOP)
                        && ExternalShortcutPolicy.multiOnly(BOTTOM) && !ExternalShortcutPolicy.fullscreenAction(CENTER),
                "Multi-window only, and not fullscreen actions");
        check(DrawActions.valid(DrawActions.MULTI, CENTER) && DrawActions.valid(DrawActions.MULTI, BOTTOM)
                        && !DrawActions.valid(DrawActions.SINGLE, TOP) && DrawActions.runsInHelper(TOP)
                        && !DrawActions.runsInApp(CENTER),
                "Drawn gestures can use them in Multi-window; the helper runs them");
    }

    // ---- The helper accepts and runs them ----

    private void helper() throws Exception {
        Method edge = PrivilegedUserService.class.getDeclaredMethod("validEdgeHoldAction", int.class);
        edge.setAccessible(true);
        for (int code : new int[]{CENTER, TOP, BOTTOM})
            check((boolean) edge.invoke(null, code), "Touch zones accept action " + code);
        Method modes = PrivilegedUserService.class.getDeclaredMethod("validExternalModeActions", int.class, int[].class);
        modes.setAccessible(true);
        int[] multi = {TOP, CENTER, BOTTOM, CENTER, TOP, BOTTOM, AppPreferences.ShortcutAction.NONE.code};
        check((boolean) modes.invoke(null, ExternalShortcutPolicy.MULTI, multi),
                "Multi-window assignments with all three are accepted");
        int[] single = {AppPreferences.HomeAction.INAIR_DEFAULT.code, CENTER, AppPreferences.ShortcutAction.NATIVE_DEFAULT.code,
                AppPreferences.ShortcutAction.NONE.code, AppPreferences.ShortcutAction.NONE.code,
                AppPreferences.ShortcutAction.NONE.code, AppPreferences.ShortcutAction.NONE.code};
        check(!(boolean) modes.invoke(null, ExternalShortcutPolicy.SINGLE, single),
                "Single-window assignments with one are refused");
        PrivilegedUserService service = new PrivilegedUserService(null);
        Method suppress = PrivilegedUserService.class.getDeclaredMethod("shouldSuppressInairAssistantForHome", int.class);
        suppress.setAccessible(true);
        check((boolean) suppress.invoke(service, CENTER) && (boolean) suppress.invoke(service, BOTTOM),
                "Long Home runs them in the helper (INAIR's assistant stays quiet)");
        Method run = PrivilegedUserService.class.getDeclaredMethod("runWindowPositionAction", int.class, String.class,
                java.util.function.BooleanSupplier.class, java.util.function.BooleanSupplier.class, boolean.class);
        check(run != null, "The helper has the window position action");
        Field busy = PrivilegedUserService.class.getDeclaredField("windowPositionBusy");
        busy.setAccessible(true);
        check(!((java.util.concurrent.atomic.AtomicBoolean) busy.get(service)).get(),
                "Shares the Window position rule's busy flag (free at rest)");
    }

    // ---- Backup, restore and search ----

    private void backupAndSearch() throws Exception {
        Field format = SettingsBackup.class.getDeclaredField("FORMAT");
        format.setAccessible(true);
        Object version = format.get(null);
        String[][] restores = {
                {"inair_os_toolkit/center_home_external_action_multi", "CENTER_WINDOW"},
                {"inair_os_toolkit/home_external_action_multi", "PIN_WINDOW_TOP"},
                {"inair_os_toolkit/bottom_hold_action_multi", "WINDOW_BOTTOM_CENTER"},
                {"inair_os_toolkit/center_volume_external_action_multi", "WINDOW_BOTTOM_CENTER"}};
        for (String[] pair : restores)
            check(SettingsBackup.decode(backupFile(version, pair[0], pair[1])) != null, "Restores " + pair[0] + "=" + pair[1]);
        boolean refused = false;
        try {
            SettingsBackup.decode(backupFile(version, "inair_os_toolkit/center_home_external_action_single", "CENTER_WINDOW"));
        } catch (SettingsBackup.Invalid expected) {
            refused = true;
        }
        check(refused, "A Single-window window position button is refused (not offered there)");
        for (String title : new String[]{WindowPositionRules.ACTION_CENTER, WindowPositionRules.ACTION_TOP,
                WindowPositionRules.ACTION_BOTTOM}) {
            boolean found = false;
            for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) found |= title.equals(entry.title());
            check(found && !AllSettingsCatalog.DESCRIPTIONS.getOrDefault(title, "").isEmpty(),
                    "Search and All settings list '" + title + "'");
        }
        boolean position = false;
        for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES)
            position |= "Window position".equals(entry.title()) && String.valueOf(entry.keywords()).contains("recenter view");
        check(position, "Searching the new names finds Window position");
    }

    private static byte[] backupFile(Object format, String key, String value) throws Exception {
        return new org.json.JSONObject().put("format", format).put("schema", 1)
                .put("settings", new org.json.JSONObject().put(key, value)).toString()
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    // ---- Warning cards ----

    private void feedback() {
        Map<String, byte[]>[] assets = new Map[1];
        inst.runOnMainSync(() -> assets[0] = ControllerFeedbackAssets.render(context));
        for (String key : new String[]{ControllerFeedbackAssets.WINDOW_NEEDS_MULTI, ControllerFeedbackAssets.WINDOW_NEEDS_APP,
                ControllerFeedbackAssets.WINDOW_FULLSCREEN})
            check(assets[0].get(key) != null && assets[0].get(key).length > 100, "Warning card " + key);
    }

    // ---- The dropdown's grey lines ----

    private void selectorHints() {
        boolean[] ok = new boolean[5];
        inst.runOnMainSync(() -> {
            PodUi.Selector selector = new PodUi.Selector(context, "Window position", null);
            selector.useInlineValue(0);
            selector.setOptions("A", "B", "C");
            selector.setOptionHints("First line", null, "Third line");
            List<TextView> options = options(selector);
            ok[0] = options.size() == 3 && "A\nFirst line".contentEquals(options.get(0).getText())
                    && "B".contentEquals(options.get(1).getText()) && "C\nThird line".contentEquals(options.get(2).getText());
            CharSequence first = options.get(0).getText();
            ok[1] = first instanceof android.text.Spanned spanned
                    && spanned.getSpans(2, first.length(), android.text.style.ForegroundColorSpan.class).length == 1
                    && spanned.getSpans(2, first.length(), android.text.style.ForegroundColorSpan.class)[0]
                    .getForegroundColor() == PodUi.SECONDARY;
            ok[2] = String.valueOf(options.get(0).getContentDescription()).contains("First line")
                    && String.valueOf(options.get(0).getContentDescription()).startsWith("A");
            ok[3] = selector.selectedIndex() == 0 && "A".contentEquals(trigger(selector).getText());
            selector.setOptions("A", "B");
            ok[4] = "A".contentEquals(options(selector).get(0).getText());
        });
        check(ok[0], "Each choice shows its grey line under its name (none when null)");
        check(ok[1], "The line is grey");
        check(ok[2], "It's spoken after the name");
        check(ok[3], "The closed value shows the name only");
        check(ok[4], "New choices clear the lines");
    }

    /** ReadingText keeps the last two words together with a no-break space. */
    private static String plain(CharSequence text) {
        return text == null ? null : text.toString().replace(' ', ' ');
    }

    /** Runs {@code test} on the main thread and checks its answer here (a failure there would crash the app). */
    private void checkOnMain(java.util.function.BooleanSupplier test, String label) {
        boolean[] ok = new boolean[1];
        inst.runOnMainSync(() -> ok[0] = test.getAsBoolean());
        check(ok[0], label);
    }

    @SuppressWarnings("unchecked")
    private static List<TextView> options(PodUi.Selector selector) {
        try {
            Field field = PodUi.Selector.class.getDeclaredField("options");
            field.setAccessible(true);
            return (List<TextView>) field.get(selector);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static TextView trigger(PodUi.Selector selector) {
        return (TextView) selector.getChildAt(0);
    }

    // ---- Button & touch remapping's action menu ----

    private void actionMenu() {
        List<AppPreferences.ShortcutAction> actions = ShortcutActionChoices.choices(true, ExternalShortcutPolicy.MULTI,
                ShortcutActionChoices.SOURCE_CENTER_HOME);
        String[] labels = new String[actions.size()];
        int[] sections = new int[actions.size()];
        String[] details = new String[actions.size()];
        for (int i = 0; i < actions.size(); i++) {
            labels[i] = ShortcutActionChoices.label(actions.get(i), ShortcutActionChoices.SOURCE_CENTER_HOME);
            sections[i] = ShortcutActionChoices.section(actions.get(i));
            details[i] = ShortcutActionChoices.detail(actions.get(i), ShortcutActionChoices.SOURCE_CENTER_HOME);
        }
        int index = actions.indexOf(AppPreferences.ShortcutAction.WINDOW_BOTTOM_CENTER);
        View[] menu = new View[1];
        inst.runOnMainSync(() -> menu[0] = ShortcutActionMenu.content(context, "Center touch + Home", true,
                new ShortcutActionMenu.ModeList(labels, index, sections, details, ExternalShortcutPolicy.MULTI), null, null));
        String[] seen = new String[2];
        inst.runOnMainSync(() -> {
            TextView detail = menu[0].findViewWithTag("shortcut-menu-choice-detail-" + index);
            View row = menu[0].findViewWithTag("shortcut-menu-choice-" + index);
            seen[0] = detail == null ? null : plain(detail.getText());
            seen[1] = row == null ? null : String.valueOf(row.getContentDescription());
        });
        check(WindowPositionRules.ACTION_DETAIL_BOTTOM.equals(seen[0]),
                "The action menu shows Move window to bottom center's line: " + seen[0]);
        check(seen[1] != null && seen[1].contains("Move window to bottom center"), "Its row is named: " + seen[1]);
    }

    // ---- The Automations editor ----

    private void editor() throws Exception {
        Map<String, PerAppAutomationSettings.Rule> before = PerAppAutomationSettings.load(context);
        PerAppAutomationSettings.Rule original = before.getOrDefault(CHROME, PerAppAutomationSettings.DEFAULT);
        Activity[] page = new Activity[1];
        try {
            check(PerAppAutomationSettings.save(context, CHROME, original,
                    PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.DEFAULT)), "Start Chrome with no position");
            page[0] = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, CHROME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            inst.waitForIdleSync();
            View decor = page[0].getWindow().getDecorView();
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-edit-multi").performClick());
            inst.waitForIdleSync();
            checkOnMain(() -> !visible(decor.findViewWithTag("automation-position-note")),
                    "No note while the position is left unchanged");
            // The menu: each choice with its line.
            open(decor, "automation-position-value");
            int[] rules = {WindowPositionRules.DEFAULT, WindowPositionRules.TOP_CENTER, WindowPositionRules.BOTTOM_CENTER,
                    WindowPositionRules.CENTER};  // This order
            String[] texts = new String[rules.length];
            boolean[] whole = new boolean[rules.length];
            inst.runOnMainSync(() -> {
                List<TextView> options = options(decor.findViewWithTag("automation-position-value"));
                for (int i = 0; i < rules.length && i < options.size(); i++) {
                    TextView option = options.get(i);
                    texts[i] = option.getText().toString();
                    android.text.Layout layout = option.getLayout();
                    whole[i] = option.isShown() && layout != null && layout.getLineCount() >= (i == 0 ? 1 : 2)
                            && layout.getEllipsisCount(layout.getLineCount() - 1) == 0;
                }
            });
            for (int i = 0; i < rules.length; i++) {
                String hint = WindowPositionRules.hint(rules[i]);
                String warning = WindowPositionRules.warning(rules[i]);  // Bottom center's amber line after it
                check((WindowPositionRules.label(rules[i]) + (hint == null ? "" : "\n" + hint)
                                + (warning == null ? "" : "\n" + warning)).equals(texts[i]),
                        "Choice " + i + " reads its name, then its line (none for Leave unchanged): " + texts[i]);
                check(whole[i], "Choice " + i + " shows in full");
            }
            capture("window-955-menu");
            choose(decor, "automation-position-value", 1);  // Top center (first)
            checkNote(decor, "automation-position-note", WindowPositionRules.HINT_TOP,
                    "Top center's note, with the drag tip, under the row");
            checkOnMain(() -> "Top center".contentEquals(
                            trigger(decor.findViewWithTag("automation-position-value")).getText()),
                    "The value shows the name only");
            capture("window-955-note");
            choose(decor, "automation-position-value", 3);  // Center & recenter view (last)
            checkNote(decor, "automation-position-note", WindowPositionRules.HINT_CENTER, "Center & recenter view's note");
            choose(decor, "automation-position-value", 2);  // Bottom center
            checkNote(decor, "automation-position-note", WindowPositionRules.HINT_BOTTOM, "Bottom center's note");
            choose(decor, "automation-position-value", 0);  // Leave unchanged
            checkOnMain(() -> !visible(decor.findViewWithTag("automation-position-note")), "Leave unchanged hides the note");
            // When it opens: Recenter view's line.
            open(decor, "automation-open-value");
            String[] open = new String[3];
            inst.runOnMainSync(() -> {
                List<TextView> options = options(decor.findViewWithTag("automation-open-value"));
                for (int i = 0; i < 3 && i < options.size(); i++) open[i] = options.get(i).getText().toString();
            });
            check("Leave unchanged".equals(open[0]) && ("Recenter view\n" + WindowPositionRules.HINT_RECENTER_VIEW).equals(open[1])
                            && "Make it fullscreen".equals(open[2]),
                    "When it opens: Recenter view has its line: " + java.util.Arrays.toString(open));
            capture("window-955-open-menu");
            choose(decor, "automation-open-value", 1);
            checkNote(decor, "automation-open-recenter-note", WindowPositionRules.HINT_RECENTER_VIEW,
                    "Recenter view's line shows under the row");
            checkOnMain(() -> visible(decor.findViewWithTag("automation-open-note"))
                            && top(decor.findViewWithTag("automation-open-recenter-note"))
                            < top(decor.findViewWithTag("automation-open-note")),
                    "Above the existing When it opens note");
            choose(decor, "automation-open-value", 2);
            checkOnMain(() -> !visible(decor.findViewWithTag("automation-open-recenter-note")),
                    "Make it fullscreen hides Recenter view's line");
            inst.runOnMainSync(() -> {
                View discard = decor.findViewWithTag("automation-header-discard");
                if (discard != null) discard.performClick();
            });
            inst.waitForIdleSync();
        } finally {
            if (page[0] != null) {
                Activity open = page[0];
                inst.runOnMainSync(open::finish);
                inst.waitForIdleSync();
            }
            PerAppAutomationSettings.save(context, CHROME, PerAppAutomationSettings.load(context)
                    .getOrDefault(CHROME, PerAppAutomationSettings.DEFAULT), original);
        }
    }

    private void checkNote(View decor, String tag, String expected, String label) {
        String[] seen = new String[1];
        boolean[] shown = new boolean[1];
        inst.runOnMainSync(() -> {
            TextView note = decor.findViewWithTag(tag);
            shown[0] = visible(note);
            seen[0] = note == null ? null : plain(note.getText());
        });
        check(shown[0] && expected.equals(seen[0]), label + ": " + seen[0]);
    }

    private void open(View decor, String tag) {
        checkOnMain(() -> {
            ViewGroup selector = decor.findViewWithTag(tag);
            return selector != null && selector.getChildAt(0).performClick();
        }, "Open " + tag);
        inst.waitForIdleSync();
    }

    private void choose(View decor, String tag, int index) {
        boolean[] isOpen = new boolean[1];
        inst.runOnMainSync(() -> isOpen[0] = ((PodUi.Selector) decor.findViewWithTag(tag)).isOpen());
        if (!isOpen[0]) open(decor, tag);
        checkOnMain(() -> options(decor.findViewWithTag(tag)).get(index).performClick(), "Choose " + index + " in " + tag);
        inst.waitForIdleSync();
    }

    private static boolean visible(View view) {
        return view != null && view.isShown() && view.getVisibility() == View.VISIBLE;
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
