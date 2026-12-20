package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Map;
import java.util.Set;

/**
 * Waits as time chips (Default = today's timing) with a minutes:seconds field and slider, saved in
 * seconds; 936's index waits converted (on the Pod and in older backups); app rules wait per action (gesture mode,
 * the "when it opens" actions, recenter after fullscreen); the display editors' waits on their actions' lines; Pause
 * media on disconnect removed; backup, reset and search kept up to date.
 */
final class AutomationWait937Fixture {
    private static final String APP = "com.android.settings";
    private final Instrumentation inst;
    private int checks;

    private AutomationWait937Fixture(Instrumentation inst) { this.inst = inst; }

    static int run(Instrumentation inst) throws Exception {
        AutomationWait937Fixture fixture = new AutomationWait937Fixture(inst);
        fixture.timeModel();
        fixture.migration();
        fixture.appRuleModel();
        fixture.triggerModel();
        fixture.backupResetAndSearch();
        fixture.connectEditor();
        fixture.appEditor();
        fixture.disconnectCard();
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private void timeModel() {
        check("Default".equals(AutomationWait.chip(0)) && "0:05".equals(AutomationWait.chip(5))
                && "1:30".equals(AutomationWait.chip(90)) && "10:00".equals(AutomationWait.chip(600)), "Chip text");
        check(AutomationWait.parse("1:30") == 90 && AutomationWait.parse("01:30") == 90 && AutomationWait.parse("90") == 90
                && AutomationWait.parse("") == 0 && AutomationWait.parse("0:00") == 0 && AutomationWait.parse(":45") == 45
                && AutomationWait.parse(" 2:05 ") == 125, "Minutes:seconds and plain seconds read");
        check(AutomationWait.parse("10:01") == AutomationWait.TOO_LONG && AutomationWait.parse("601") == AutomationWait.TOO_LONG
                && AutomationWait.parse("1:60") == AutomationWait.UNREADABLE && AutomationWait.parse("a") == AutomationWait.UNREADABLE
                && AutomationWait.parse("1:2:3") == AutomationWait.UNREADABLE, "Too long and unreadable times are refused");
        check("5 s".equals(AutomationWait.shortLabel(5)) && "1 min".equals(AutomationWait.shortLabel(60))
                && "1 min 30 s".equals(AutomationWait.shortLabel(90)) && AutomationWait.shortLabel(0).isEmpty(), "Card labels");
        check("Default timing".equals(AutomationWait.spoken(0)) && "1 minute 30 seconds".equals(AutomationWait.spoken(90))
                && "1 second".equals(AutomationWait.spoken(1)), "Spoken labels");
        check(AutomationWait.SLIDER_STEPS == 96 && AutomationWait.sliderSeconds(0) == 0 && AutomationWait.sliderSeconds(60) == 60
                && AutomationWait.sliderSeconds(61) == 75 && AutomationWait.sliderSeconds(96) == 600, "Slider steps");
        for (int position = 0; position <= AutomationWait.SLIDER_STEPS; position++)
            check(AutomationWait.sliderPosition(AutomationWait.sliderSeconds(position)) == position, "Slider round trip " + position);
        check(Math.abs(AutomationWait.sliderFraction(60) - 0.5f) < 1e-4 && AutomationWait.sliderFraction(600) == 1f
                && AutomationWait.sliderFraction(0) == 0f, "The first minute fills the slider's left half");
        check(AutomationWait.valid(600) && !AutomationWait.valid(601) && !AutomationWait.valid(-1), "Up to 10 minutes");
    }

    /** 936's saved waits become seconds; Pause media's settings go. Uses the real store and puts it back. */
    private void migration() {
        Context context = inst.getTargetContext();
        SharedPreferences prefs = context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
        Map<String, ?> before = new java.util.HashMap<>(prefs.getAll());
        String connectOld = ConnectAutomation.Trigger.CONNECT.key(ConnectAutomation.LEGACY_K_WAIT);
        String connectNew = ConnectAutomation.Trigger.CONNECT.key(ConnectAutomation.K_WAIT);
        String startGapOld = ConnectAutomation.Trigger.MODE3D_START.key(ConnectAutomation.LEGACY_K_WAIT_APP);
        String startGapNew = ConnectAutomation.Trigger.MODE3D_START.key(ConnectAutomation.K_WAIT_APP);
        try {
            SharedPreferences.Editor edit = prefs.edit().remove(connectNew).remove(startGapNew)
                    .remove(PerAppAutomationSettings.WAIT_GESTURE).remove(PerAppAutomationSettings.WAIT_OPEN)
                    .putInt(connectOld, 4).putInt(startGapOld, 9)
                    .putStringSet(PerAppAutomationSettings.LEGACY_WAIT, Set.of(APP + "\u001f8", "com.example.x\u001f0"))
                    .putBoolean(ConnectAutomation.RETIRED_PAUSE, true).putInt(ConnectAutomation.RETIRED_PAUSE_WAIT, 3);
            check(edit.commit(), "Write 936-style settings");
            check(AutomationWait.migrate(prefs), "Migrate");
            check(prefs.getInt(connectNew, -1) == 5 && prefs.getInt(startGapNew, -1) == 120,
                    "Display waits become seconds (index 4 = 5 s, 9 = 2 min)");
            check(Set.of(APP + "\u001f60").equals(prefs.getStringSet(PerAppAutomationSettings.WAIT_GESTURE, null))
                    && Set.of(APP + "\u001f60").equals(prefs.getStringSet(PerAppAutomationSettings.WAIT_OPEN, null)),
                    "936's one app wait (index 8 = 1 min) goes to gesture mode and the open actions; None is dropped");
            check(!prefs.contains(connectOld) && !prefs.contains(startGapOld) && !prefs.contains(PerAppAutomationSettings.LEGACY_WAIT)
                    && !prefs.contains(ConnectAutomation.RETIRED_PAUSE) && !prefs.contains(ConnectAutomation.RETIRED_PAUSE_WAIT),
                    "Old waits and Pause media's settings are removed");
            check(prefs.edit().putInt(connectOld, 2).putInt(connectNew, 45).commit() && AutomationWait.migrate(prefs)
                    && prefs.getInt(connectNew, -1) == 45 && !prefs.contains(connectOld), "A value already in seconds wins");
        } finally {
            SharedPreferences.Editor restore = prefs.edit().clear();
            for (Map.Entry<String, ?> entry : before.entrySet()) put(restore, entry.getKey(), entry.getValue());
            restore.commit();
        }
    }

    @SuppressWarnings("unchecked")
    private static void put(SharedPreferences.Editor edit, String key, Object value) {
        if (value instanceof Boolean b) edit.putBoolean(key, b);
        else if (value instanceof Integer i) edit.putInt(key, i);
        else if (value instanceof Long l) edit.putLong(key, l);
        else if (value instanceof Float f) edit.putFloat(key, f);
        else if (value instanceof String s) edit.putString(key, s);
        else if (value instanceof Set<?> set) edit.putStringSet(key, (Set<String>) set);
    }

    private void appRuleModel() {
        Context context = inst.getTargetContext();
        PerAppAutomationSettings.Rule original = PerAppAutomationSettings.load(context)
                .getOrDefault(APP, PerAppAutomationSettings.DEFAULT);
        int full = PerAppAutomationSettings.OPEN_FULLSCREEN;
        try {
            // "Fullscreen and recenter" is gone, so the wait between the two never counts.
            PerAppAutomationSettings.Rule rule = PerAppAutomationSettings.DEFAULT.withGesture(4).withOpen(full)
                    .withWaitGesture(3).withWaitOpen(7).withWaitBetween(2);
            check(rule.effectiveWaitGesture() == 3 && rule.effectiveWaitOpen() == 7 && rule.effectiveWaitBetween() == 0
                    && rule.hasWaits(), "Each action has its own wait (and no wait between)");
            check(rule.withGesture(PerAppAutomationSettings.UNCHANGED).effectiveWaitGesture() == 0
                    && rule.withOpen(0).effectiveWaitOpen() == 0, "A wait counts only with its action");
            check(!PerAppAutomationSettings.DEFAULT.withWaitGesture(5).configured()
                    && !PerAppAutomationSettings.DEFAULT.withWaitGesture(5).hasWaits(), "A wait alone is no rule");
            PerAppAutomationSettings.Rule rebuilt = rule.withLayout(PerAppAutomationSettings.MULTI,
                    AppPreferences.WindowLayout.LANDSCAPE);
            check(rebuilt.waitGesture() == 3 && rebuilt.waitOpen() == 7, "Edited rules keep their waits");
            check(PerAppAutomationSettings.adaptForApp(rule, context.getPackageName(), context.getPackageName())
                    .waitGesture() == 0, "Toolkit itself takes no gesture mode, so no gesture wait");
            check(PerAppAutomationSettings.save(context, APP, original, rule), "Save");
            PerAppAutomationSettings.Rule loaded = PerAppAutomationSettings.load(context).get(APP);
            check(loaded != null && loaded.waitGesture() == 3 && loaded.waitOpen() == 7 && loaded.waitBetween() == 0
                    && !PerAppAutomationSettings.loadWaits(context, PerAppAutomationSettings.WAIT_BETWEEN).containsKey(APP),
                    "The waits load back; no wait between is kept");
            String summary = PerAppAutomationsActivity.summary(APP, loaded, false, PerAppAutomationsActivity.TAB_MULTI);
            check(summary.contains("On open after 7 s: Fullscreen") && !summary.contains("recenter")
                    && summary.contains("Gesture: " + PerAppAutomationsActivity.gestureLabel(4) + " after 3 s"),
                    "The card shows each wait with its action: " + summary);
            check(PerAppAutomationSettings.save(context, APP, loaded, loaded.withOpen(PerAppAutomationSettings.OPEN_RECENTER)),
                    "Change to recenter only");
            check(PerAppAutomationSettings.loadWaits(context, PerAppAutomationSettings.WAIT_OPEN).get(APP) == 7,
                    "The open wait stays");
            // Manage defaults' clear rows take their waits with them.
            check(PerAppAutomationSettings.save(context, APP, PerAppAutomationSettings.load(context).get(APP),
                    PerAppAutomationSettings.load(context).get(APP).withGesture(4).withOpen(full).withWaitGesture(3)),
                    "Set gesture mode and fullscreen again");
            check(PerAppAutomationSettings.clearGestureRules(context)
                    && !PerAppAutomationSettings.loadWaits(context, PerAppAutomationSettings.WAIT_GESTURE).containsKey(APP),
                    "Clear gesture mode rules clears their waits");
            check(PerAppAutomationSettings.clearOpenActions(context)
                    && !PerAppAutomationSettings.loadWaits(context, PerAppAutomationSettings.WAIT_OPEN).containsKey(APP)
                    && !PerAppAutomationSettings.loadWaits(context, PerAppAutomationSettings.WAIT_BETWEEN).containsKey(APP),
                    "Clear recenter and fullscreen rules clears their waits");
            check(PerAppAutomationSettings.validModes(Set.of(APP + "\u001f600"), PerAppAutomationSettings.WAIT_OPEN)
                    && !PerAppAutomationSettings.validModes(Set.of(APP + "\u001f601"), PerAppAutomationSettings.WAIT_OPEN)
                    && !PerAppAutomationSettings.validModes(Set.of(APP + "\u001f0"), PerAppAutomationSettings.WAIT_GESTURE)
                    && !PerAppAutomationSettings.validModes(Set.of(APP + "\u001f05"), PerAppAutomationSettings.WAIT_GESTURE),
                    "Stored waits are 1 to 600 seconds");
            check(PerAppAutomationSettings.save(context, APP, PerAppAutomationSettings.load(context)
                    .getOrDefault(APP, PerAppAutomationSettings.DEFAULT), PerAppAutomationSettings.DEFAULT)
                    && !PerAppAutomationSettings.loadWaits(context, PerAppAutomationSettings.WAIT_GESTURE).containsKey(APP)
                    && !PerAppAutomationSettings.loadWaits(context, PerAppAutomationSettings.WAIT_OPEN).containsKey(APP),
                    "Removing the rule leaves no waits behind");
        } finally {
            PerAppAutomationSettings.Rule now = PerAppAutomationSettings.load(context)
                    .getOrDefault(APP, PerAppAutomationSettings.DEFAULT);
            PerAppAutomationSettings.save(context, APP, now, original);
        }
    }

    private void triggerModel() {
        Context context = inst.getTargetContext();
        ConnectAutomation.Trigger connect = ConnectAutomation.Trigger.CONNECT;
        ConnectAutomation.Rule original = ConnectAutomation.load(context, connect);
        try {
            ConnectAutomation.Rule all = ConnectAutomation.DEFAULT.withGesture(4).withApp(APP)
                    .withOpen(ConnectAutomation.WINDOW_CONTROLS).withWait(7).withWaitAfterShow(2).withWaitAfterApp(135);
            check(ConnectAutomation.save(context, connect, all), "Save waits in seconds");
            ConnectAutomation.Rule loaded = ConnectAutomation.load(context, connect);
            check(loaded.waitBefore() == 7 && loaded.waitAfterShow() == 2 && loaded.waitAfterApp() == 135, "They load back");
            String summary = ConnectAutomation.summary(loaded, pkg -> "Settings");
            check(("Wait: 7 s · App: Settings · Wait: 2 min 15 s · Show: Window Controls · Wait: 2 s · Gesture: "
                    + PerAppAutomationsActivity.gestureLabel(4)).equals(summary),
                    "947: the card lists the steps in run order: " + summary);
            check(!ConnectAutomation.save(context, connect, all.withWait(601)), "Over 10 minutes isn't saved");
        } finally {
            ConnectAutomation.save(context, connect, original);
        }
    }

    private void backupResetAndSearch() throws Exception {
        java.lang.reflect.Field specs = SettingsBackup.class.getDeclaredField("SPECS");
        specs.setAccessible(true);
        Map<?, ?> map = (Map<?, ?>) specs.get(null);
        String store = PerAppAutomationSettings.STORE + "/";
        for (String key : PerAppAutomationSettings.WAIT_KEYS) check(map.containsKey(store + key), "Backups include " + key);
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values())
            for (String suffix : new String[]{ConnectAutomation.K_WAIT, ConnectAutomation.K_WAIT_GESTURE,
                    ConnectAutomation.K_WAIT_APP, ConnectAutomation.K_WAIT_SHOW})
                check(map.containsKey(store + trigger.key(suffix)), "Backups include " + trigger.key(suffix));
        check(!map.containsKey(store + ConnectAutomation.RETIRED_PAUSE) && !map.containsKey(store + ConnectAutomation.RETIRED_PAUSE_WAIT)
                && !map.containsKey(store + PerAppAutomationSettings.LEGACY_WAIT)
                && !map.containsKey(store + ConnectAutomation.Trigger.CONNECT.key(ConnectAutomation.LEGACY_K_WAIT)),
                "Backups leave out Pause media and 936's wait settings");

        // A 936 backup: index waits convert, Pause media is skipped, and nothing else is refused.
        java.lang.reflect.Field format = SettingsBackup.class.getDeclaredField("FORMAT");
        format.setAccessible(true);
        org.json.JSONObject settings = new org.json.JSONObject()
                .put(store + ConnectAutomation.Trigger.CONNECT.key(ConnectAutomation.LEGACY_K_WAIT), 4)
                .put(store + ConnectAutomation.Trigger.MODE3D_END.key(ConnectAutomation.LEGACY_K_WAIT_GESTURE), 11)
                .put(store + PerAppAutomationSettings.LEGACY_WAIT, new org.json.JSONArray().put(APP + "\u001f5"))
                .put(store + ConnectAutomation.RETIRED_PAUSE, true)
                .put(store + ConnectAutomation.RETIRED_PAUSE_WAIT, 2);
        byte[] file = new org.json.JSONObject().put("format", format.get(null)).put("schema", 1).put("settings", settings)
                .toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Object snapshot = SettingsBackup.decode(file);
        java.lang.reflect.Field values = snapshot.getClass().getDeclaredField("values");
        values.setAccessible(true);
        Map<?, ?> restored = (Map<?, ?>) values.get(snapshot);
        check(Integer.valueOf(5).equals(restored.get(store + ConnectAutomation.Trigger.CONNECT.key(ConnectAutomation.K_WAIT)))
                && Integer.valueOf(600).equals(restored.get(store + ConnectAutomation.Trigger.MODE3D_END.key(ConnectAutomation.K_WAIT_GESTURE))),
                "936 backups' display waits restore in seconds: " + restored);
        check(Set.of(APP + "\u001f10").equals(restored.get(store + PerAppAutomationSettings.WAIT_GESTURE))
                && Set.of(APP + "\u001f10").equals(restored.get(store + PerAppAutomationSettings.WAIT_OPEN)),
                "936 backups' app wait restores to gesture mode and the open actions");
        check(!restored.containsKey(store + ConnectAutomation.RETIRED_PAUSE) && restored.size() == 4,
                "Pause media in an older backup is skipped");

        for (String title : new String[]{"Wait before running", "Wait between actions", "When an external display disconnects",
                "Wait before an app's gesture mode", "Wait before recenter or fullscreen",
                "Recenter view in a display automation"}) {
            boolean found = false;
            for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) found |= title.equals(entry.title());
            check(found && !AllSettingsCatalog.DESCRIPTIONS.getOrDefault(title, "").isEmpty(),
                    "Search and All settings list '" + title + "'");
        }
        for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) {
            check(!entry.title().toLowerCase(java.util.Locale.ROOT).contains("pause media"), "No Pause media search entry");
            check(!entry.title().equals("Wait between fullscreen and recenter"), "947: no wait between search entry");
        }
        check(!AllSettingsCatalog.DESCRIPTIONS.containsKey("Pause media on disconnect")
                && !AllSettingsCatalog.DESCRIPTIONS.containsKey("Pause media wait"), "No Pause media in All settings");
    }

    /** The display editor: waits on their lines, the editor under its chip, typing, the slider and Default. */
    private void connectEditor() throws Exception {
        Context context = inst.getTargetContext();
        ConnectAutomation.Trigger connect = ConnectAutomation.Trigger.CONNECT;
        ConnectAutomation.Rule original = ConnectAutomation.load(context, connect);
        Activity[] page = new Activity[1];
        try {
            check(ConnectAutomation.save(context, connect, ConnectAutomation.DEFAULT.withGesture(4).withApp(APP)
                    .withOpen(ConnectAutomation.WINDOW_CONTROLS).withWaitAfterShow(2)), "Set up a three-step rule");
            page[0] = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            inst.waitForIdleSync();
            View decor = page[0].getWindow().getDecorView();
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-connect-card").performClick());
            inst.waitForIdleSync();
            String[] tags = {"automation-connect-wait", "automation-connect-app", "automation-connect-wait-app",
                    "automation-connect-open", "automation-connect-wait-show", "automation-connect-gesture", "automation-connect-skip-app"};
            int[][] at = new int[tags.length][];
            String[] texts = new String[tags.length];
            inst.runOnMainSync(() -> {
                for (int i = 0; i < tags.length; i++) {
                    View view = decor.findViewWithTag(tags[i]);
                    if (view == null || !view.isShown()) continue;
                    int[] xy = new int[2];
                    view.getLocationOnScreen(xy);
                    at[i] = new int[]{xy[0], xy[1] + view.getHeight() / 2, view.getHeight()};
                    if (view instanceof TextView text) texts[i] = text.getText().toString();
                }
            });
            for (int i = 0; i < tags.length; i++) check(at[i] != null, tags[i] + " shows");
            check(Math.abs(at[1][1] - at[2][1]) <= 2 && at[2][0] > at[1][0], "'then wait' sits on the app's line");
            check(Math.abs(at[3][1] - at[4][1]) <= 2 && at[4][0] > at[3][0], "'then wait' sits on Show's line");
            check(at[0][1] < at[1][1] && at[1][1] < at[3][1] && at[3][1] < at[5][1], "947: rows in run order");
            check(PerAppAutomationsActivity.CHIP_CONNECT.equals(texts[0])
                    && PerAppAutomationsActivity.CHIP_AFTER_APP.equals(texts[2]) && "0:02".equals(texts[4]),
                    "Chips show the built-in time, or the added wait: " + java.util.Arrays.toString(texts));
            for (int i : new int[]{0, 2, 4}) check(at[i][2] >= PodUi.dp(context, 48) - 1, "Chip " + tags[i] + " has a 48 dp target");
            int appToSkip = at[6][1] - at[1][1];
            int skipToShow = at[3][1] - at[6][1];
            int maxGap = PodUi.dp(context, 54);
            check(appToSkip > 0 && appToSkip <= maxGap && skipToShow > 0 && skipToShow <= maxGap,
                    "Compact adjacent rows: app to skip " + appToSkip + " px, skip to Show " + skipToShow + " px");
            capture(context, "automation-wait-937-connect.png");

            // Open the wait before running: its editor shows under the condition line, with the built-in timing.
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-connect-wait").performClick());
            inst.waitForIdleSync();
            boolean[] state = new boolean[4];
            String[] builtIn = new String[1];
            inst.runOnMainSync(() -> {
                View editor = decor.findViewWithTag("automation-connect-wait-editor");
                state[0] = editor != null && editor.isShown();
                View chip = decor.findViewWithTag("automation-connect-wait");
                int[] chipAt = new int[2], editorAt = new int[2];
                chip.getLocationOnScreen(chipAt);
                if (editor != null) editor.getLocationOnScreen(editorAt);
                state[1] = editorAt[1] >= chipAt[1] + chip.getHeight() - 2;
                View other = decor.findViewWithTag("automation-connect-wait-app-editor");
                state[2] = other == null || !other.isShown();
                builtIn[0] = builtInText(decor, "automation-connect-wait");
            });
            check(state[0] && state[1], "The editor opens under its chip's row");
            check(state[2], "Only one wait editor is open");
            check(PerAppAutomationsActivity.BUILT_IN_CONNECT.equals(builtIn[0]), "The editor says what the built-in timing is");
            capture(context, "automation-wait-937-editor.png");

            // Slider: 75 s (position 61); the draft changes and Save shows.
            inst.runOnMainSync(() -> {
                SeekBar slider = decor.findViewWithTag("automation-connect-wait-slider");
                slider.setProgress(61, false);
                // setProgress from code doesn't count as the user's; send what the user's drag sends.
                slider.onKeyDown(android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
                        new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_RIGHT));
            });
            inst.waitForIdleSync();
            String[] after = new String[3];
            inst.runOnMainSync(() -> {
                after[0] = ((Button) decor.findViewWithTag("automation-connect-wait")).getText().toString();
                after[1] = ((TextView) decor.findViewWithTag("automation-connect-wait-min")).getText().toString();
                after[2] = ((TextView) decor.findViewWithTag("automation-connect-wait-sec")).getText().toString();
            });
            check("1:30".equals(after[0]) && "01".equals(after[1]) && "30".equals(after[2]),
                    "The slider sets 1:30 (one step past 1:15): " + java.util.Arrays.toString(after));

            // Typing: over 10:00 is refused with a message; 2:05 is taken; Done closes.
            String[] result = new String[3];
            inst.runOnMainSync(() -> {
                // The minutes and seconds boxes (Android's number pad).
                TextView minutes = decor.findViewWithTag("automation-connect-wait-min");
                TextView seconds = decor.findViewWithTag("automation-connect-wait-sec");
                minutes.setText("11");
                decor.findViewWithTag("automation-connect-wait-done").performClick();
                TextView error = decor.findViewWithTag("automation-connect-wait-error");
                result[0] = error.isShown() ? error.getText().toString().replace('\u00a0', ' ') : null;
                minutes.setText("02");
                seconds.setText("05");
                decor.findViewWithTag("automation-connect-wait-done").performClick();
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                View editor = decor.findViewWithTag("automation-connect-wait-editor");
                result[1] = editor != null && editor.isShown() ? "open" : "closed";
                result[2] = ((Button) decor.findViewWithTag("automation-connect-wait")).getText().toString();
            });
            check(WaitControl.TOO_LONG.equals(result[0]), "Over 10:00 shows 'Up to 10:00'");
            check("closed".equals(result[1]) && "2:05".equals(result[2]), "Done takes 2:05 and closes: " + result[2]);

            // Default clears it.
            inst.runOnMainSync(() -> {
                decor.findViewWithTag("automation-connect-wait").performClick();
                decor.findViewWithTag("automation-connect-wait-none").performClick();
            });
            inst.waitForIdleSync();
            String[] cleared = new String[1];
            inst.runOnMainSync(() -> cleared[0] = ((Button) decor.findViewWithTag("automation-connect-wait")).getText().toString());
            check(PerAppAutomationsActivity.CHIP_CONNECT.equals(cleared[0]), "Default goes back to the built-in time");
        } finally {
            if (page[0] != null) {
                Activity open = page[0];
                inst.runOnMainSync(open::finish);
                inst.waitForIdleSync();
            }
            ConnectAutomation.save(context, connect, original);
        }
    }

    /** The editor's line about the built-in timing (tag + "-builtin"), or null when it isn't showing. */
    private static String builtInText(View decor, String tag) {
        View view = decor.findViewWithTag(tag + "-builtin");
        // Reading text keeps its last two words together with a no-break space.
        return view instanceof TextView text && text.isShown() ? text.getText().toString().replace('\u00a0', ' ') : null;
    }

    /** The app editor: gesture mode and the "when it opens" actions each carry their wait; between only with both. */
    private void appEditor() throws Exception {
        Context context = inst.getTargetContext();
        PerAppAutomationSettings.Rule original = PerAppAutomationSettings.load(context)
                .getOrDefault(APP, PerAppAutomationSettings.DEFAULT);
        try {
            check(PerAppAutomationSettings.save(context, APP, original, PerAppAutomationSettings.DEFAULT.withGesture(4)
                    .withOpen(PerAppAutomationSettings.OPEN_FULLSCREEN).withWaitGesture(3).withWaitOpen(5)),
                    "Set up gesture mode and fullscreen");
            Map<String, Boolean> shown = appEditorShows(context, true);
            check(shown.get("automation-wait-gesture") && shown.get("automation-wait-open")
                    && !shown.get("automation-wait-between"), "947: gesture and open waits show, no wait between: " + shown);
            check(!shown.get("automation-wait-value"), "The single 936 wait row is gone");
            check(shown.get("gesture-wait-on-condition") && shown.get("open-wait-on-condition"),
                    "Each wait sits on its action's condition line");
            check(PerAppAutomationSettings.save(context, APP, PerAppAutomationSettings.load(context).get(APP),
                    PerAppAutomationSettings.DEFAULT.withOpen(PerAppAutomationSettings.OPEN_RECENTER)), "Recenter only");
            shown = appEditorShows(context, false);
            check(!shown.get("automation-wait-gesture") && shown.get("automation-wait-open")
                    && !shown.get("automation-wait-between"), "Recenter only: just the open wait: " + shown);
            check(PerAppAutomationSettings.save(context, APP, PerAppAutomationSettings.load(context).get(APP),
                    new PerAppAutomationSettings.Rule(AppPreferences.WindowLayout.LANDSCAPE, PerAppAutomationSettings.BOTH,
                            PerAppAutomationSettings.DEFAULT.position(), PerAppAutomationSettings.DEFAULT.ai3d(),
                            PerAppAutomationSettings.UNCHANGED)), "Layout only");
            shown = appEditorShows(context, false);
            check(!shown.get("automation-wait-gesture") && !shown.get("automation-wait-open")
                    && !shown.get("automation-wait-between"), "A layout-only rule has no waits (nothing to delay)");
        } finally {
            PerAppAutomationSettings.Rule now = PerAppAutomationSettings.load(context)
                    .getOrDefault(APP, PerAppAutomationSettings.DEFAULT);
            PerAppAutomationSettings.save(context, APP, now, original);
        }
    }

    private Map<String, Boolean> appEditorShows(Context context, boolean capture) throws Exception {
        Activity editor = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, APP));
        try {
            inst.waitForIdleSync();
            // The "when it opens" actions and their waits are on the Multi-window tab.
            inst.runOnMainSync(() -> editor.getWindow().getDecorView().findViewWithTag("automation-edit-multi").performClick());
            inst.waitForIdleSync();
            Map<String, Boolean> shown = new java.util.HashMap<>();
            inst.runOnMainSync(() -> {
                View decor = editor.getWindow().getDecorView();
                for (String tag : new String[]{"automation-wait-gesture", "automation-wait-open", "automation-wait-between",
                        "automation-wait-value"}) {
                    View view = decor.findViewWithTag(tag);
                    shown.put(tag, view != null && view.isShown());
                }
                shown.put("gesture-wait-on-condition", sameLine(decor, "automation-gesture-condition", "automation-wait-gesture"));
                shown.put("open-wait-on-condition", sameLine(decor, "automation-open-condition", "automation-wait-open"));
            });
            if (capture) capture(context, "automation-wait-937-app.png");
            return shown;
        } finally {
            inst.runOnMainSync(editor::finish);
            inst.waitForIdleSync();
        }
    }

    private static boolean sameLine(View decor, String conditionTag, String chipTag) {
        View condition = decor.findViewWithTag(conditionTag), chip = decor.findViewWithTag(chipTag);
        if (condition == null || chip == null || !condition.isShown() || !chip.isShown()) return false;
        int[] a = new int[2], b = new int[2];
        condition.getLocationOnScreen(a);
        chip.getLocationOnScreen(b);
        return Math.abs((a[1] + condition.getHeight() / 2) - (b[1] + chip.getHeight() / 2)) <= 2 && b[0] > a[0];
    }

    private void disconnectCard() {
        Context context = inst.getTargetContext();
        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            boolean[] ok = new boolean[2];
            inst.runOnMainSync(() -> {
                View decor = page.getWindow().getDecorView();
                ok[0] = decor.findViewWithTag("automation-disconnect-pause") == null
                        && decor.findViewWithTag("automation-disconnect-wait") == null;
                View card = decor.findViewWithTag("automation-disconnect-card");
                ok[1] = card != null && card.isShown();
            });
            check(ok[0], "The disconnect card has no Pause media");
            check(ok[1], "The disconnect card stays");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    private void capture(Context context, String name) throws java.io.IOException {
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(360L);
        android.graphics.Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) return;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name))) {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }
}
