package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Automation names (editor line, card menu Rename, card, Recent runs, popup, picker, search, backup,
 * reset), why a display automation waited (Recent runs), the connect trigger running while INAIR's renderer has focus,
 * the action list never starting a line with "·", and the 3D triggers' "0 s" chip.
 */
final class Names941Fixture {
    private static final String SEP = String.valueOf((char) 0x1f);
    private static final char NBSP = (char) 0xa0, DOT = (char) 0xb7;
    private static final String APP = "com.android.settings";
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Names941Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    /** In portrait the display cards and the list tabs fill the first screen; bring the app's card into view. */
    private void scrollToApp(View decor) {
        inst.runOnMainSync(() -> {
            AutomationRuleList list = decor.findViewWithTag("automation-rule-list");
            try {
                java.lang.reflect.Field field = AutomationRuleList.class.getDeclaredField("items");
                field.setAccessible(true);
                java.util.List<?> items = (java.util.List<?>) field.get(list);
                for (int i = 0; i < items.size(); i++)
                    if (APP.equals(((AutomationRuleList.Item) items.get(i)).pkg())) list.scrollToRule(i, 0);
            } catch (ReflectiveOperationException missing) {
                throw new AssertionError(missing);
            }
        });
        inst.waitForIdleSync();
    }

    static int run(Instrumentation inst) throws Exception {
        // These read the cards' full action text (Show action details on cards, off by default).
        PerAppAutomationSettings.setCardDetails(inst.getTargetContext(), true);
        Names941Fixture fixture = new Names941Fixture(inst);
        fixture.model();
        fixture.waits();
        fixture.focus();
        fixture.wrap();
        fixture.backup();
        Saved saved = fixture.save();
        try {
            fixture.store();
            fixture.ui();
        } finally {
            fixture.restore(saved);
        }
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private void model() {
        check("Movie setup".equals(AutomationNames.clean("  Movie\n\t setup  ")), "Names are one tidy line");
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 60; i++) longName.append('a');
        check(AutomationNames.clean(longName.toString()).length() == AutomationNames.MAX_LENGTH, "At most 40 characters");
        check(AutomationNames.valid("Movie setup") && !AutomationNames.valid(" Movie") && !AutomationNames.valid("")
                && !AutomationNames.valid("Movie" + SEP + "setup") && !AutomationNames.valid("a\nb"),
                "Only tidy names are valid (no separator or line break)");
        check(AutomationNames.validAppNames(Set.of(APP + SEP + "Night reading"))
                && !AutomationNames.validAppNames(Set.of(APP + SEP + "A", APP + SEP + "B"))
                && !AutomationNames.validAppNames(Set.of("not a package" + SEP + "A"))
                && !AutomationNames.validAppNames(Set.of(APP + SEP + " padded")), "App names are checked");
        check("0 s".equals(PerAppAutomationsActivity.CHIP_MODE3D), "The 3D triggers' wait chip shows 0 s");
    }

    private void waits() {
        check(AutomationResults.WAITED == 7 && AutomationResults.RUN == 8 && AutomationResults.ACTIONS == 19 /* 1119: IR, CLOSE_IR */ && AutomationResults.CLOSES == 10 && AutomationResults.COMPANIONS == 9
                && "Waited".equals(AutomationResults.actionName(AutomationResults.WAITED)), "A Waited result slot");
        check(PrivilegedUserService.waitCode(PrivilegedUserService.FOCUS_WAIT) == AutomationResults.WAIT_FOCUS
                && PrivilegedUserService.waitCode(PrivilegedUserService.CHOOSER_WAIT) == AutomationResults.CHOOSER
                && PrivilegedUserService.waitCode("a touch, button or popup is in use") == AutomationResults.WAIT_INPUT
                && PrivilegedUserService.waitCode("Window Controls is open") == AutomationResults.WAIT_CONTROLS
                && PrivilegedUserService.waitCode("settling after the connection") == -1
                && PrivilegedUserService.waitCode("your wait of 5 s") == -1, "Only real blockers count as waiting");
        check("45 s".equals(AutomationResults.duration(45)) && "2 min 13 s".equals(AutomationResults.duration(133))
                && "2 min".equals(AutomationResults.duration(120)) && "1 h 5 min".equals(AutomationResults.duration(3900)),
                "Durations read naturally");
        long now = System.currentTimeMillis();
        AutomationResults.Result waited = new AutomationResults.Result(now - 60_000L, AutomationResults.APPLIED,
                AutomationResults.WAIT_FOCUS, 133);
        check(AutomationResults.valid(ConnectAutomation.RESULT_KEY, AutomationResults.WAITED, waited) && !waited.issue(),
                "A wait is a valid result and not an issue");
        String line = AutomationResults.waitedLine(waited, now, java.util.Locale.US);
        check(line.startsWith("Waited 2 min 13 s for INAIR or an app window to have focus · "), "Recent runs line: " + line);
        Map<String, AutomationResults.Result[]> results = AutomationResults.decode(List.of(
                AutomationResults.encode(ConnectAutomation.RESULT_KEY, AutomationResults.WAITED, waited)));
        List<PerAppAutomationsActivity.RecentRun> runs = PerAppAutomationsActivity.recentRuns(results, 10);
        check(runs.size() == 1 && runs.get(0).action() == AutomationResults.WAITED, "Recent runs lists the wait");
        check(!AutomationResults.reason(AutomationResults.WAIT_FOCUS).isEmpty()
                && !AutomationResults.reason(AutomationResults.WAIT_CONTROLS).isEmpty()
                && AutomationResults.REASONS > AutomationResults.WAIT_CONTROLS, "Wait reasons have words");  // NO_FAN after
    }

    private void focus() {
        check(ConnectAutomation.focusReady(5, "vitual_display_launcher", false, false, true), "INAIR Home counts");
        check(ConnectAutomation.focusReady(32, "vitual_display_second", false, true, false), "An app window counts");
        check(ConnectAutomation.focusReady(34, "HDMI Screen", true, true, false),
                "INAIR's renderer on the external display counts (it keeps focus after a reconnect)");
        check(!ConnectAutomation.focusReady(34, "HDMI Screen", true, false, true), "Not while that display is off");
        check(!ConnectAutomation.focusReady(8, "vitual_display_keyboard", false, true, false)
                && !ConnectAutomation.focusReady(6, "vitual_display_system_window", false, true, false)
                && !ConnectAutomation.focusReady(0, "Built-in Screen", false, true, false)
                && !ConnectAutomation.focusReady(40, "Some display", false, true, false),
                "The keyboard, system windows, the Pod screen and non-presentation displays don't");
    }

    private void wrap() {
        String summary = "Go to desktop " + DOT + " Gesture: Trackpad " + DOT + " App: Gallery " + DOT + " Show: Window Controls";
        String kept = PerAppAutomationsView.keepItemsTogether(summary);
        check(kept.length() == summary.length() && kept.replace(NBSP, ' ').equals(summary), "Same text, same length");
        TextPaint paint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
        paint.setTextSize(26f);
        for (int width : new int[]{260, 320, 420, 560, 700}) {
            Layout layout = StaticLayout.Builder.obtain(kept, 0, kept.length(), paint, width).build();
            for (int lineIndex = 1; lineIndex < layout.getLineCount(); lineIndex++) {
                char first = kept.charAt(layout.getLineStart(lineIndex));
                check(first != DOT, "No line starts with the dot at " + width + " px");
            }
            for (String item : new String[]{"Gesture:" + NBSP + "Trackpad", "Show:" + NBSP + "Window" + NBSP + "Controls"}) {
                int start = kept.indexOf(item);
                if (paint.measureText(item) > width) continue;  // longer than a line: it has to break somewhere
                check(layout.getLineForOffset(start) == layout.getLineForOffset(start + item.length() - 1),
                        "An item stays on one line at " + width + " px: " + item.replace(NBSP, ' '));
            }
        }
    }

    private void backup() throws Exception {
        java.lang.reflect.Field specs = SettingsBackup.class.getDeclaredField("SPECS");
        specs.setAccessible(true);
        Map<?, ?> map = (Map<?, ?>) specs.get(null);
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values())
            check(map.containsKey(PerAppAutomationSettings.STORE + "/" + trigger.key(AutomationNames.K_NAME)),
                    "Backups (and reset) include the name of " + trigger);
        check(map.containsKey(PerAppAutomationSettings.STORE + "/" + AutomationNames.APP_NAMES), "And app rules' names");
        java.lang.reflect.Field format = SettingsBackup.class.getDeclaredField("FORMAT");
        format.setAccessible(true);
        String key = PerAppAutomationSettings.STORE + "/" + ConnectAutomation.Trigger.CONNECT.key(AutomationNames.K_NAME);
        check(SettingsBackup.decode(file(format.get(null), key, "Movie setup")) != null, "A trigger name restores");
        check(refused(file(format.get(null), key, "Movie\nsetup")), "A name with a line break is refused");
        String apps = PerAppAutomationSettings.STORE + "/" + AutomationNames.APP_NAMES;
        check(SettingsBackup.decode(file(format.get(null), apps,
                new org.json.JSONArray(List.of(APP + SEP + "Night reading")))) != null, "App names restore");
        check(refused(file(format.get(null), apps, new org.json.JSONArray(List.of("bad" + SEP + "x")))),
                "A damaged app name entry is refused");
    }

    private static byte[] file(Object format, String key, Object value) throws Exception {
        return new org.json.JSONObject().put("format", format).put("schema", 1)
                .put("settings", new org.json.JSONObject().put(key, value)).toString()
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static boolean refused(byte[] file) {
        try {
            SettingsBackup.decode(file);
            return false;
        } catch (SettingsBackup.Invalid expected) {
            return true;
        }
    }

    private record Saved(ConnectAutomation.Rule connect, String connectName, PerAppAutomationSettings.Rule app,
                         Map<String, String> names) {}

    private Saved save() {
        return new Saved(ConnectAutomation.load(context, ConnectAutomation.Trigger.CONNECT),
                AutomationNames.get(context, ConnectAutomation.RESULT_KEY),
                PerAppAutomationSettings.load(context).getOrDefault(APP, PerAppAutomationSettings.DEFAULT),
                AutomationNames.apps(context));
    }

    private void restore(Saved saved) {
        ConnectAutomation.save(context, ConnectAutomation.Trigger.CONNECT, saved.connect());
        AutomationNames.set(context, ConnectAutomation.RESULT_KEY, saved.connectName());
        PerAppAutomationSettings.Rule now = PerAppAutomationSettings.load(context)
                .getOrDefault(APP, PerAppAutomationSettings.DEFAULT);
        PerAppAutomationSettings.save(context, APP, now, saved.app());
        context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE).edit()
                .putStringSet(AutomationNames.APP_NAMES, AutomationNames.encode(saved.names())).commit();
    }

    private void store() {
        String connect = ConnectAutomation.RESULT_KEY;
        check(AutomationNames.set(context, connect, "  Movie   setup ") && "Movie setup".equals(AutomationNames.get(context, connect)),
                "A trigger name saves tidied");
        check("Movie setup".equals(AutomationRunner.name(context, connect))
                && "Movie setup".equals(AutomationRunner.title(context, connect)),
                "The run popup and the Run automation choices use it");
        check(AutomationNames.set(context, connect, "") && AutomationNames.get(context, connect).isEmpty()
                && ConnectAutomation.Trigger.CONNECT.title.equals(AutomationRunner.name(context, connect)),
                "Clearing it brings the title back");
        PerAppAutomationSettings.Rule before = PerAppAutomationSettings.load(context)
                .getOrDefault(APP, PerAppAutomationSettings.DEFAULT);
        PerAppAutomationSettings.Rule rule = PerAppAutomationSettings.DEFAULT.withGesture(4);
        check(PerAppAutomationSettings.save(context, APP, before, rule) && AutomationNames.set(context, APP, "Night reading"),
                "An app rule and its name save");
        check("Night reading".equals(AutomationNames.get(context, APP)) && "Night reading".equals(AutomationRunner.title(context, APP)),
                "The app rule's name is used");
        check(PerAppAutomationSettings.save(context, APP, rule, PerAppAutomationSettings.DEFAULT)
                && AutomationNames.get(context, APP).isEmpty(), "Removing the rule removes its name");
        check(AutomationNames.set(context, APP, "Night reading") && AutomationNames.set(context, connect, "Movie setup")
                && AutomationNames.removeAll(context) && AutomationNames.apps(context).isEmpty()
                && AutomationNames.get(context, connect).isEmpty(), "Remove all removes every name");
    }

    private void ui() throws Exception {
        PerAppAutomationSettings.setCardDetails(context, true);  // These checks read the cards' full action text
        ConnectAutomation.Trigger connect = ConnectAutomation.Trigger.CONNECT;
        String gesture = "Gesture: " + PerAppAutomationsActivity.gestureLabel(4);
        check(ConnectAutomation.save(context, connect, ConnectAutomation.DEFAULT.withDesktopFirst(true).withGesture(4)
                .withApp(APP).withOpen(ConnectAutomation.WINDOW_CONTROLS)), "Set up a long rule");
        AutomationNames.set(context, ConnectAutomation.RESULT_KEY, "");
        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            View decor = page.getWindow().getDecorView();
            String[] text = new String[1];
            boolean[] noDotStart = new boolean[1];
            inst.runOnMainSync(() -> {
                TextView summary = decor.findViewWithTag("automation-connect-card").findViewWithTag("automation-display-summary");
                text[0] = summary.getText().toString();
                Layout layout = summary.getLayout();
                boolean ok = layout != null;
                for (int i = 1; ok && i < layout.getLineCount(); i++) ok = text[0].charAt(layout.getLineStart(i)) != DOT;
                noDotStart[0] = ok;
            });
            // On the All tab, Go to desktop first (Multi-window only) follows the actions both modes share.
            // 1083: a line per tab; the Connects line has the actions, the Disconnects line Widget Deck's default.
            String first = text[0].replace(NBSP, ' ').split("\n")[0];
            check(first.startsWith("Connects " + DOT + " ") && first.contains(gesture)
                            && first.endsWith("Multi-window: Switch to multi-window layout")
                            && text[0].replace(NBSP, ' ').contains("\nDisconnects " + DOT + " Show: Preferred widget"),
                    "The card lists the actions: " + text[0]);
            check(noDotStart[0], "The card's actions never start a line with the dot");

            // The card menu's Rename saves straight away.
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-connect-card").findViewWithTag("automation-connect-more").performClick());
            inst.waitForIdleSync();
            boolean[] menu = new boolean[1];
            inst.runOnMainSync(() -> {
                View rename = globalTagged("automation-menu-rename");
                menu[0] = rename != null && rename.isEnabled() && rename.getHeight() >= PodUi.dp(context, 48);
            });
            check(menu[0], "The card menu offers Rename");
            capture("names-941-menu");
            inst.runOnMainSync(() -> globalTagged("automation-menu-rename").performClick());
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> ((EditText) globalTagged("automation-name-field")).setText("  Movie   night  "));
            capture("names-941-dialog");
            inst.runOnMainSync(() -> findOption(globalTagged("automation-name-field").getRootView(), "Save").performClick());
            inst.waitForIdleSync();
            check("Movie night".equals(AutomationNames.get(context, ConnectAutomation.RESULT_KEY)), "Rename saves the tidy name");
            String[] card = new String[3];
            int[] lines = new int[1];
            inst.runOnMainSync(() -> {
                View connectCard = decor.findViewWithTag("automation-connect-card");
                TextView title = connectCard.findViewWithTag("automation-display-title");
                TextView summary = connectCard.findViewWithTag("automation-display-summary");
                card[0] = title.getText().toString();
                card[1] = String.valueOf(connectCard.getContentDescription());
                card[2] = summary.getText().toString().replace(NBSP, ' ');
                lines[0] = title.getLineCount();
            });
            // 1083: the card keeps its title; the Connects line shows the name, a dot and the actions.
            check("External display".equals(card[0]) && lines[0] == 1, "The card keeps its title: " + card[0]);
            // On the All tab, Go to desktop first (Multi-window only) follows the actions both modes share.
            String named = card[2].split("\n")[0];
            check(named.startsWith("Connects " + DOT + " Movie night " + DOT + " ") && named.contains(gesture)
                            && named.endsWith("Multi-window: Switch to multi-window layout"),
                    "The Connects line: its name, a dot and the actions: " + card[2]);
            check(card[1].contains("Movie night") && card[1].contains(gesture), "It still announces the actions");
            capture("names-941-card");

            // In the editor the name is part of the draft: Discard drops it, Save stores it.
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-connect-card").performClick());
            inst.waitForIdleSync();
            String[] row = new String[1];
            inst.runOnMainSync(() -> row[0] = ((TextView) decor.findViewWithTag("automation-editor-name")).getText().toString());
            // A grey "Name: …" line under the title; renaming is in the gear menu.
            check(row[0].replace('\u00a0', ' ').equals("Name: Movie night"), "The editor shows the name: " + row[0]);
            renameInEditor(decor, "Trip");
            boolean[] dirty = new boolean[2];
            inst.runOnMainSync(() -> {
                dirty[0] = decor.findViewWithTag("automation-header-save").getVisibility() == View.VISIBLE;
                dirty[1] = ((TextView) decor.findViewWithTag("automation-editor-name")).getText().toString()
                        .replace('\u00a0', ' ').startsWith("Name: Trip");
            });
            check(dirty[0] && dirty[1], "A new name is an unsaved change");
            check("Movie night".equals(AutomationNames.get(context, ConnectAutomation.RESULT_KEY)), "Not stored before Save");
            capture("names-941-editor");
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-header-discard").performClick());
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> row[0] = ((TextView) decor.findViewWithTag("automation-editor-name")).getText().toString());
            check(row[0].replace('\u00a0', ' ').startsWith("Name: Movie night"), "Discard brings the saved name back");
            renameInEditor(decor, "Trip");
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-header-save").performClick());
            inst.waitForIdleSync();
            check("Trip".equals(AutomationNames.get(context, ConnectAutomation.RESULT_KEY)), "Save stores the name");

            // An app rule's card shows its name in place of its actions; the search finds it by name.
            PerAppAutomationSettings.Rule before = PerAppAutomationSettings.load(context)
                    .getOrDefault(APP, PerAppAutomationSettings.DEFAULT);
            check(PerAppAutomationSettings.save(context, APP, before, PerAppAutomationSettings.DEFAULT.withGesture(4))
                    && AutomationNames.set(context, APP, "Night reading"), "Name an app rule");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
        Activity again = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            View decor = again.getWindow().getDecorView();
            boolean[] named = new boolean[2];
            scrollToApp(decor);
            inst.runOnMainSync(() -> {
                named[0] = findText(decor, "Night reading") != null;
                named[1] = findText(decor, "Settings " + DOT + " " + gesture) != null;
            });
            check(named[0], "The app card shows its name");
            check(named[1], "Below it: the app, a dot and the actions (943)");
            capture("names-941-list");
        } finally {
            inst.runOnMainSync(again::finish);
            inst.waitForIdleSync();
        }
    }

    private void renameInEditor(View decor, String name) {
        // The gear menu's Rename automation.
        inst.runOnMainSync(() -> decor.findViewWithTag("automation-gear").performClick());
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> globalTagged("automation-gear-name").performClick());
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> ((EditText) globalTagged("automation-name-field")).setText(name));
        inst.runOnMainSync(() -> findOption(globalTagged("automation-name-field").getRootView(), "Save").performClick());
        inst.waitForIdleSync();
    }

    private static View globalTagged(String tag) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            if (!window.isShown()) continue;
            View found = window.findViewWithTag(tag);
            if (found != null && found.isShown()) return found;
        }
        return null;
    }

    private static View findOption(View node, String label) {
        if (!node.isShown()) return null;
        if (node instanceof TextView text && node.isClickable()
                && text.getText().toString().replace(NBSP, ' ').equals(label)) return node;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View option = findOption(group.getChildAt(i), label);
                if (option != null) return option;
            }
        }
        return null;
    }

    private static TextView findText(View node, String text) {
        if (!node.isShown()) return null;
        if (node instanceof TextView view && view.getText().toString().replace(NBSP, ' ').equals(text)) return view;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findText(group.getChildAt(i), text);
                if (found != null) return found;
            }
        }
        return null;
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
