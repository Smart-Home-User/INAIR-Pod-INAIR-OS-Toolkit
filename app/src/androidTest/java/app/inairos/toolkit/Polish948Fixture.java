package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * "Show action details on cards" (Manage defaults, on by default), "Open gesture list", the gesture mode list in Custom gestures order with hidden modes greyed, the line naming the shortcuts that
 * switch modes (with its link to Button & touch remapping), and the Sound Meter's wider calibration.
 */
final class Polish948Fixture {
    private static final char NBSP = (char) 0xa0;
    private static final String APP = "com.android.chrome";
    private static final int S = PerAppAutomationSettings.SINGLE, M = PerAppAutomationSettings.MULTI;
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Polish948Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Polish948Fixture fixture = new Polish948Fixture(inst);
        fixture.model();
        Context context = fixture.context;
        SharedPreferences store = context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
        SharedPreferences modes = context.getSharedPreferences(GestureModeSettings.STORE, Context.MODE_PRIVATE);
        boolean details = store.contains(PerAppAutomationSettings.CARD_DETAILS)
                ? store.getBoolean(PerAppAutomationSettings.CARD_DETAILS, true) : true;
        boolean hadDetails = store.contains(PerAppAutomationSettings.CARD_DETAILS);
        String order = modes.getString(GestureModeSettings.KEY_ORDER, null);
        Set<String> hidden = modes.getStringSet(GestureModeSettings.KEY_HIDDEN, null);
        Set<String> opted = modes.getStringSet(GestureModeSettings.KEY_OPTED_IN, null);
        Map<String, PerAppAutomationSettings.Rule> before = PerAppAutomationSettings.load(context);
        ConnectAutomation.Modes connect = ConnectAutomation.modes(context, ConnectAutomation.Trigger.CONNECT);
        boolean distanceApply = AppPreferences.getStartupApplyWindowDistance(context);
        int distanceTiming = AppPreferences.getWindowDistanceTiming(context);
        float distanceSaved = AppPreferences.getPreferredWindowDistance(context);
        try {
            fixture.gestureList(modes);
            fixture.cardDetails(store);
            fixture.distanceChoices();
        } finally {
            AppPreferences.saveWindowDistanceRule(context, distanceSaved, distanceApply, distanceTiming);
            Map<String, PerAppAutomationSettings.Rule> now = PerAppAutomationSettings.load(context);
            Set<String> packages = new HashSet<>(now.keySet());
            packages.addAll(before.keySet());
            for (String pkg : packages)
                PerAppAutomationSettings.save(context, pkg, now.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT),
                        before.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT));
            ConnectAutomation.save(context, ConnectAutomation.Trigger.CONNECT, connect);
            SharedPreferences.Editor edit = store.edit();
            if (hadDetails) edit.putBoolean(PerAppAutomationSettings.CARD_DETAILS, details);
            else edit.remove(PerAppAutomationSettings.CARD_DETAILS);
            edit.commit();
            SharedPreferences.Editor modeEdit = modes.edit();
            if (order == null) modeEdit.remove(GestureModeSettings.KEY_ORDER);
            else modeEdit.putString(GestureModeSettings.KEY_ORDER, order);
            if (hidden == null) modeEdit.remove(GestureModeSettings.KEY_HIDDEN);
            else modeEdit.putStringSet(GestureModeSettings.KEY_HIDDEN, hidden);
            if (opted == null) modeEdit.remove(GestureModeSettings.KEY_OPTED_IN);
            else modeEdit.putStringSet(GestureModeSettings.KEY_OPTED_IN, opted);
            modeEdit.commit();
        }
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // ---- Pure parts ----

    private void model() throws Exception {
        check("Open gesture list".equals(AppPreferences.ShortcutAction.GESTURE_CONTROLS.label)
                && "Open gesture list".equals(AppPreferences.HomeAction.GESTURE_CONTROLS.label),
                "The list shortcut is called Open gesture list");
        boolean list = false, details = false;
        for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) {
            if ("Open gesture list".equals(entry.title()) && SettingsSearch.wordStarts(
                    entry.title() + " " + entry.keywords(), SettingsSearch.words("picker")))
                list = true;
            details |= "Show action details on cards".equals(entry.title());
        }
        check(list, "Searching picker finds Open gesture list");
        check(details && java.util.Arrays.asList(PerAppAutomationsActivity.MANAGE_FINDS)
                        .contains("Show action details on cards")
                        && !AllSettingsCatalog.DESCRIPTIONS.getOrDefault("Show action details on cards", "").isEmpty(),
                "Search finds Show action details on cards in Manage defaults");
        java.lang.reflect.Field specs = SettingsBackup.class.getDeclaredField("SPECS");
        specs.setAccessible(true);
        Map<?, ?> map = (Map<?, ?>) specs.get(null);
        check(map.containsKey(PerAppAutomationSettings.STORE + "/" + PerAppAutomationSettings.CARD_DETAILS),
                "Backups include the card details choice");
        // The switch line, from the saved mappings (source-indexed action codes).
        int controls = AppPreferences.ShortcutAction.GESTURE_CONTROLS.code;
        int[] none = new int[ExternalShortcutPolicy.RIGHT_HOLD + 1];
        java.util.Arrays.fill(none, AppPreferences.ShortcutAction.NATIVE_DEFAULT.code);
        int[] both = none.clone();
        both[ExternalShortcutPolicy.CENTER_VOLUME] = controls;
        both[ExternalShortcutPolicy.LONG_HOME] = controls;
        int[] edge = none.clone();
        edge[ExternalShortcutPolicy.BOTTOM_HOLD] = controls;
        check("To switch modes: Center touch + Volume cycles modes · Long Home opens the mode list"
                        .equals(SwitchShortcuts.line(both, "Multi-window"))
                        && "Center touch + Volume press".equals(SwitchShortcuts.row(both)),
                "Cycle and list shortcuts are both named: " + SwitchShortcuts.line(both, "Multi-window"));
        check("To switch modes: Hold the bottom edge for the mode list".equals(SwitchShortcuts.line(edge, "Single-window"))
                        && "Bottom-center edge hold".equals(SwitchShortcuts.row(edge)),
                "An edge hold that opens the list is named");
        check("No shortcut switches modes in Multi-window.".equals(SwitchShortcuts.line(none, "Multi-window")),
                "None says so");
        check(SwitchShortcuts.policyMode(M) == ExternalShortcutPolicy.MULTI
                && SwitchShortcuts.policyMode(S) == ExternalShortcutPolicy.SINGLE, "Window modes map to remapping's");
        check(SoundCalibrationProfile.LIMIT_DB == 40 && SoundMeterLayout.OFFSET_MAX == 40
                && SoundMeterLayout.OFFSET_MIN == -40, "Sound Meter calibration goes to +-40 dB");
        check(Math.abs(new SoundWeighting(SoundWeighting.A, 48000).gainDb(16000)
                - SoundWeighting.analogDb(SoundWeighting.A, 16000)) < 0.4, "A weighting follows IEC at 16 kHz");
    }

    // ---- The gesture mode list and the switch line ----

    private void gestureList(SharedPreferences modes) throws Exception {
        // Media first, Scroll hidden (Draw stays hidden: it's opt-in).
        int[] order = {4, 0, 1, 2, 3, 8, 5, 6, 7};
        check(modes.edit().putString(GestureModeSettings.KEY_ORDER, GestureModeOrder.encodeOrder(order))
                .putStringSet(GestureModeSettings.KEY_HIDDEN, Set.of("SCROLL"))
                .putStringSet(GestureModeSettings.KEY_OPTED_IN, Set.of()).commit(), "Seed an order with Scroll hidden");
        // A rule that already uses the hidden mode (Scroll is stored as ordinal 1 + 1).
        check(PerAppAutomationSettings.save(context, APP, PerAppAutomationSettings.load(context)
                        .getOrDefault(APP, PerAppAutomationSettings.DEFAULT),
                PerAppAutomationSettings.DEFAULT.withGesture(S, 2).withGesture(M, 5)), "A rule with Scroll and Media");
        int[] expected = {PerAppAutomationSettings.UNCHANGED, 0, 5, 1, 3, 4, 6, 7, 2, 8};
        Activity page = open(new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, APP));
        try {
            View decor = page.getWindow().getDecorView();
            tap(decor, "automation-edit-single");
            Object[] state = new Object[4];
            inst.runOnMainSync(() -> {
                PodUi.Selector selector = decor.findViewWithTag("automation-gesture-value");
                state[0] = options(selector);
                state[1] = text(selector.getChildAt(0));
                TextView line = decor.findViewWithTag("automation-switch-shortcuts");
                state[2] = line == null || !line.isShown() ? null : text(line) + "|" + line.getCurrentTextColor();
                View link = decor.findViewWithTag("automation-switch-link");
                state[3] = link != null && link.isShown() && link.getHeight() >= PodUi.dp(context, 48) - 1;
            });
            @SuppressWarnings("unchecked") List<String[]> options = (List<String[]>) state[0];
            check(options.size() == expected.length, "Every mode but Window distance is offered: " + options.size());
            for (int i = 0; i < expected.length; i++) {
                String label = PerAppAutomationsActivity.gestureLabel(expected[i]);
                boolean hiddenMode = expected[i] == 2 || expected[i] == 8;
                check(options.get(i)[0].startsWith(label), "Option " + i + " is " + label + ": " + options.get(i)[0]);
                check(options.get(i)[0].contains(PerAppAutomationsActivity.HIDDEN_MODE) == hiddenMode,
                        label + (hiddenMode ? " says" : " doesn't say") + " Hidden in Custom gestures");
                boolean enabled = "true".equals(options.get(i)[1]);
                check(enabled == (!hiddenMode || expected[i] == 2),
                        label + (enabled ? " can" : " can't") + " be chosen (the rule's own hidden mode can)");
            }
            check("Scroll".equals(state[1]) || String.valueOf(state[1]).startsWith(PerAppAutomationsActivity.gestureLabel(2))
                            && !String.valueOf(state[1]).contains("\n"),
                    "The value shows the plain mode name: " + state[1]);
            String expectedLine = SwitchShortcuts.line(SwitchShortcuts.codes(context, ExternalShortcutPolicy.SINGLE),
                    "Single-window");
            check(state[2] != null && ((String) state[2]).startsWith(expectedLine + "|"),
                    "The switch line names this mode's shortcuts: " + state[2]);
            int color = Integer.parseInt(((String) state[2]).substring(((String) state[2]).indexOf('|') + 1));
            check(color == (expectedLine.startsWith(SwitchShortcuts.NONE_PREFIX) ? PodUi.WARNING : PodUi.SECONDARY),
                    "Grey, or amber when nothing switches modes");
            check((boolean) state[3], "Change in Button & touch remapping has a 48 dp target");
            capture("polish-948-gesture-list");
            tap(decor, "automation-edit-multi");
            String[] multi = new String[1];
            inst.runOnMainSync(() -> multi[0] = text(decor.findViewWithTag("automation-switch-shortcuts")));
            check(SwitchShortcuts.line(SwitchShortcuts.codes(context, ExternalShortcutPolicy.MULTI), "Multi-window")
                    .equals(multi[0]), "The Multi-window tab names Multi-window's shortcuts: " + multi[0]);
            // The link opens Button & touch remapping on the row.
            Instrumentation.ActivityMonitor monitor = inst.addMonitor(ButtonRemappingActivity.class.getName(), null, true);
            try {
                tap(decor, "automation-switch-link");
                check(inst.checkMonitorHit(monitor, 1), "The link opens Button & touch remapping");
            } finally {
                inst.removeMonitor(monitor);
            }
            tap(decor, "automation-header-discard");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
        // The display automation editor shows the same line under gesture mode.
        check(ConnectAutomation.save(context, ConnectAutomation.Trigger.CONNECT, ConnectAutomation.DEFAULT_MODES
                .with(S, ConnectAutomation.DEFAULT.withGesture(5))), "A display automation with a gesture mode");
        Activity list = open(new Intent(context, PerAppAutomationsActivity.class));
        try {
            View decor = list.getWindow().getDecorView();
            tap(decor, "automation-connect-card");
            tap(decor, "automation-edit-single");
            String[] line = new String[1];
            inst.runOnMainSync(() -> line[0] = text(decor.findViewWithTag("automation-switch-shortcuts")));
            check(line[0] != null && line[0].equals(SwitchShortcuts.line(
                            SwitchShortcuts.codes(context, ExternalShortcutPolicy.SINGLE), "Single-window")),
                    "The display automation shows the switch line too: " + line[0]);
            capture("polish-948-connect-switch");
        } finally {
            inst.runOnMainSync(list::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- Show action details on cards ----

    private void cardDetails(SharedPreferences store) throws Exception {
        // Off by default since the cyan counts; this fixture turns it on to check the switch.
        store.edit().remove(PerAppAutomationSettings.CARD_DETAILS).commit();
        check(!PerAppAutomationSettings.cardDetails(context), "Card details are off by default");
        check(PerAppAutomationSettings.setCardDetails(context, true), "Card details turned on");
        check(PerAppAutomationSettings.save(context, APP, PerAppAutomationSettings.load(context)
                        .getOrDefault(APP, PerAppAutomationSettings.DEFAULT),
                PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER)), "A Multi-window app automation");
        Activity page = open(new Intent(context, PerAppAutomationsActivity.class));
        try {
            View decor = page.getWindow().getDecorView();
            tap(decor, "automation-tab-all");
            scrollTo(decor, APP);
            String[] on = new String[2];
            inst.runOnMainSync(() -> {
                View row = savedRow(decor, APP);
                TextView summary = row == null ? null : summaryOf(row);
                on[0] = summary != null && summary.isShown() ? text(summary) : "";
                TextView trigger = decor.findViewWithTag("automation-connect-card")
                        .findViewWithTag("automation-display-summary");
                on[1] = trigger.isShown() ? text(trigger) : "";
            });
            check(!on[0].isEmpty() && !on[1].isEmpty(), "With details on, cards list their actions: " + on[0] + " / " + on[1]);
            // Manage defaults: the switch.
            tap(decor, "automation-manage-defaults");
            boolean[] toggled = new boolean[1];
            inst.runOnMainSync(() -> {
                android.widget.CheckBox box = (android.widget.CheckBox) globalTagged("automation-card-details");
                toggled[0] = box != null && box.isChecked() && box.getHeight() >= PodUi.dp(context, 48) - 1;
                if (box != null) box.setChecked(false);
            });
            check(toggled[0], "Manage defaults has Show action details on cards, checked, with a 48 dp target");
            capture("polish-948-manage");
            inst.runOnMainSync(() -> inst.getUiAutomation().performGlobalAction(
                    android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK));
            inst.waitForIdleSync();
            check(!PerAppAutomationSettings.cardDetails(context), "Unchecking saves it");
            scrollTo(decor, APP);
            String[] off = new String[3];
            inst.runOnMainSync(() -> {
                View row = savedRow(decor, APP);
                TextView summary = row == null ? null : summaryOf(row);
                off[0] = summary == null ? "missing" : summary.getVisibility() == View.GONE ? "gone" : text(summary);
                off[1] = row == null ? "" : allText(row);
                TextView trigger = decor.findViewWithTag("automation-connect-card")
                        .findViewWithTag("automation-display-summary");
                off[2] = trigger.getVisibility() == View.GONE ? "gone" : text(trigger);
            });
            // Details off: a count per tab instead of the actions.
            check(off[0].contains("action") && !off[0].equals(on[0]),
                    "With details off, the app card shows a count: " + off[0]);
            check(off[1].contains("Chrome"), "It keeps its name and status: " + off[1]);
            check("gone".equals(off[2]) || off[2].contains("Not set") || off[2].contains("action"),
                    "The display card shows counts too: " + off[2]);
            capture("polish-948-cards-compact");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- Multi-window distance card (948) ----

    /** Disabled, Use temporary distance, Use preferred distance; Temporary saves nothing. */
    private void distanceChoices() throws Exception {
        check(java.util.Arrays.equals(SettingsHubActivity.DISTANCE_CHOICES, new String[]{"Disabled",
                "Use temporary distance", "Use preferred distance"}), "Settings lists the distance choices in order");
        check(AppPreferences.saveWindowDistanceRule(context, 5.5f, true, WindowSceneControl.TIMING_FIRST_WINDOW),
                "Fixture distance rule saved");
        Activity page = open(new Intent(context, SettingsHubActivity.class));
        try {
            View decor = page.getWindow().getDecorView();
            PodUi.Selector[] rule = new PodUi.Selector[1];
            inst.runOnMainSync(() -> rule[0] = decor.findViewWithTag("settings-distance-rule"));
            check(rule[0] != null && rule[0].selectedIndex() == SettingsHubActivity.DISTANCE_PREFERRED,
                    "A saved preferred distance shows Use preferred distance (the third choice)");
            List<String[]> labels = options(rule[0]);
            check(labels.size() == 3 && labels.get(0)[0].equals("Disabled")
                    && labels.get(1)[0].equals("Use temporary distance")
                    && labels.get(2)[0].equals("Use preferred distance"),
                    "The dropdown shows Use temporary distance between Disabled and Use preferred distance");
            choose(rule[0], SettingsHubActivity.DISTANCE_TEMPORARY);
            Object[] state = new Object[5];
            long deadline = android.os.SystemClock.uptimeMillis() + 3000L;
            do {
                android.os.SystemClock.sleep(120L);
                inst.runOnMainSync(() -> {
                    View card = decor.findViewWithTag("settings-multiwindow-distance");
                    PodUi.Selector now = decor.findViewWithTag("settings-distance-rule");
                    View slider = decor.findViewWithTag("settings-distance-slider");
                    View reset = decor.findViewWithTag("settings-reset-window-distance");
                    View timing = decor.findViewWithTag("settings-distance-timing");
                    state[0] = now == null ? -1 : now.selectedIndex();
                    state[1] = card == null ? "" : allText(card);
                    state[2] = slider != null && !slider.isEnabled();
                    state[3] = reset != null && !reset.isShown();
                    state[4] = timing == null || !timing.isShown();
                });
            } while (!String.valueOf(state[1]).contains("Needs Multi-window")
                    && android.os.SystemClock.uptimeMillis() < deadline);
            check((int) state[0] == SettingsHubActivity.DISTANCE_TEMPORARY, "Use temporary distance stays chosen");
            // The emulator has no helper: Toolkit says what it needs instead of moving anything.
            check(String.valueOf(state[1]).contains("Needs Multi-window with Toolkit's controls running.")
                    && String.valueOf(state[1]).contains("Open windows' distance"),
                    "Without Multi-window the card says what Use temporary distance needs: " + state[1]);
            check((boolean) state[2] && (boolean) state[3] && (boolean) state[4],
                    "No slider, Reset or When to apply while the open windows can't be read");
            check(AppPreferences.getStartupApplyWindowDistance(context)
                    && AppPreferences.getWindowDistanceTiming(context) == WindowSceneControl.TIMING_FIRST_WINDOW
                    && Math.abs(AppPreferences.getPreferredWindowDistance(context) - 5.5f) < .001f,
                    "Use temporary distance saves nothing");
            capture("polish-948-distance");
            choose(rule[0] = (PodUi.Selector) find(decor, "settings-distance-rule"), SettingsHubActivity.DISTANCE_DISABLED);
            check(!AppPreferences.getStartupApplyWindowDistance(context)
                    && Math.abs(AppPreferences.getPreferredWindowDistance(context) - 5.5f) < .001f,
                    "Disabled still saves the rule off and keeps the preferred distance");
            choose((PodUi.Selector) find(decor, "settings-distance-rule"), SettingsHubActivity.DISTANCE_PREFERRED);
            check(AppPreferences.getStartupApplyWindowDistance(context), "Use preferred distance saves the rule on");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    private View find(View decor, String tag) {
        View[] found = new View[1];
        inst.runOnMainSync(() -> found[0] = decor.findViewWithTag(tag));
        if (found[0] == null) throw new AssertionError("Missing " + tag);
        return found[0];
    }

    /** Picks a dropdown choice the way a tap on it does. */
    private void choose(PodUi.Selector selector, int index) {
        inst.runOnMainSync(() -> {
            try {
                java.lang.reflect.Field field = PodUi.Selector.class.getDeclaredField("options");
                field.setAccessible(true);
                ((View) ((List<?>) field.get(selector)).get(index)).performClick();
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError(failure);
            }
        });
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(300L);
        inst.waitForIdleSync();
    }

    // ---- Helpers ----

    /** Each option's text and whether it can be chosen, without opening the menu. */
    private static List<String[]> options(PodUi.Selector selector) {
        try {
            java.lang.reflect.Field field = PodUi.Selector.class.getDeclaredField("options");
            field.setAccessible(true);
            List<?> views = (List<?>) field.get(selector);
            List<String[]> out = new java.util.ArrayList<>();
            for (Object view : views)
                out.add(new String[]{text((View) view).replace('\n', ' '), String.valueOf(((View) view).isEnabled())});
            return out;
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static View globalTagged(String tag) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            if (!window.isShown()) continue;
            View found = window.findViewWithTag(tag);
            if (found != null && found.isShown()) return found;
        }
        return null;
    }

    private static TextView summaryOf(View row) {
        // The SavedRuleRow's summary is the TextView after the name column in its labels.
        try {
            java.lang.reflect.Field field = PerAppAutomationsView.SavedRuleRow.class.getDeclaredField("summary");
            field.setAccessible(true);
            return (TextView) field.get(row);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private Activity open(Intent intent) {
        Activity page = inst.startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        return page;
    }

    private void tap(View decor, String tag) {
        inst.runOnMainSync(() -> {
            View view = decor.findViewWithTag(tag);
            if (view == null) throw new AssertionError("Missing " + tag);
            view.performClick();
        });
        inst.waitForIdleSync();
    }

    private void scrollTo(View decor, String pkg) {
        inst.runOnMainSync(() -> {
            AutomationRuleList list = decor.findViewWithTag("automation-rule-list");
            if (list == null) return;
            try {
                java.lang.reflect.Field items = AutomationRuleList.class.getDeclaredField("items");
                items.setAccessible(true);
                List<?> all = (List<?>) items.get(list);
                for (int i = 0; i < all.size(); i++)
                    if (((AutomationRuleList.Item) all.get(i)).pkg().equals(pkg)) list.setSelection(i + list.getNumColumns());
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError(failure);
            }
        });
        inst.waitForIdleSync();
    }

    private static View savedRow(View node, String pkg) {
        if (node instanceof PerAppAutomationsView.SavedRuleRow row && pkg.equals(row.boundPackage) && row.isShown())
            return row;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = savedRow(group.getChildAt(i), pkg);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String allText(View node) {
        StringBuilder out = new StringBuilder();
        collect(node, out);
        return out.toString().replace(NBSP, ' ');
    }

    private static void collect(View node, StringBuilder out) {
        if (node instanceof TextView text && text.isShown()) out.append(text.getText()).append(' ');
        if (node instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), out);
    }

    private static String text(View view) {
        return view instanceof TextView label ? label.getText().toString().replace(NBSP, ' ') : null;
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
        }
    }
}
