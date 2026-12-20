package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.TextView;

import java.util.Map;

/**
 * Make app fullscreen and Go to desktop actions (buttons, touch zones, Draw; multi-window only), Go to
 * desktop first for the display triggers, why Shizuku stopped, the "With a wait" filter, and their backup, restore, reset and search entries.
 */
final class Fullscreen938Fixture {
    private static final int MAKE = 23, DESKTOP = 24;
    private final Instrumentation inst;
    private int checks;

    private Fullscreen938Fixture(Instrumentation inst) { this.inst = inst; }

    static int run(Instrumentation inst) throws Exception {
        Fullscreen938Fixture fixture = new Fullscreen938Fixture(inst);
        fixture.actions();
        fixture.backup();
        fixture.desktopFirstModel();
        fixture.shizukuReasons();
        fixture.filterAndSearch();
        fixture.connectEditor();
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private void actions() {
        check(AppPreferences.ShortcutAction.MAKE_APP_FULLSCREEN.code == MAKE
                && AppPreferences.ShortcutAction.GO_TO_DESKTOP.code == DESKTOP
                && AppPreferences.HomeAction.fromCode(MAKE) == AppPreferences.HomeAction.MAKE_APP_FULLSCREEN
                && AppPreferences.HomeAction.fromCode(DESKTOP) == AppPreferences.HomeAction.GO_TO_DESKTOP,
                "Codes 23 and 24 in both action lists");
        check("Make app fullscreen".equals(AppPreferences.ShortcutAction.MAKE_APP_FULLSCREEN.label)
                && "Go to desktop".equals(AppPreferences.ShortcutAction.GO_TO_DESKTOP.label), "Labels");
        int[] sources = {ShortcutActionChoices.SOURCE_LONG_HOME, ShortcutActionChoices.SOURCE_CENTER_HOME,
                ShortcutActionChoices.SOURCE_CENTER_VOLUME, ShortcutActionChoices.SOURCE_BOTTOM_HOLD, ShortcutActionChoices.DRAW};
        for (int source : sources) {
            check(ShortcutActionChoices.offered(true, ExternalShortcutPolicy.MULTI, source, MAKE)
                    && ShortcutActionChoices.offered(true, ExternalShortcutPolicy.MULTI, source, DESKTOP),
                    "Offered in multi-window for source " + source);
            check(!ShortcutActionChoices.offered(true, ExternalShortcutPolicy.SINGLE, source, MAKE)
                    && !ShortcutActionChoices.offered(true, ExternalShortcutPolicy.SINGLE, source, DESKTOP),
                    "Not offered in Single-window for source " + source);
        }
        check(ShortcutActionChoices.section(AppPreferences.ShortcutAction.GO_TO_DESKTOP) == ShortcutActionMenu.SECTION_MULTI
                && ShortcutActionChoices.section(AppPreferences.ShortcutAction.MAKE_APP_FULLSCREEN) == ShortcutActionMenu.SECTION_MULTI,
                "Grouped with the other multi-window actions");
        check(ShortcutActionChoices.detail(AppPreferences.ShortcutAction.GO_TO_DESKTOP, ShortcutActionChoices.SOURCE_CENTER_HOME) != null
                && ShortcutActionChoices.detail(AppPreferences.ShortcutAction.MAKE_APP_FULLSCREEN, ShortcutActionChoices.SOURCE_CENTER_HOME) != null,
                "Each has a short note");
        check(ExternalShortcutPolicy.safeAction(ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.CENTER_HOME, MAKE)
                == AppPreferences.ShortcutAction.NATIVE_DEFAULT.code
                && ExternalShortcutPolicy.safeAction(ExternalShortcutPolicy.MULTI, ExternalShortcutPolicy.BOTTOM_HOLD, DESKTOP) == DESKTOP
                && ExternalShortcutPolicy.safeAction(ExternalShortcutPolicy.MULTI, ExternalShortcutPolicy.LONG_HOME, MAKE) == MAKE,
                "Single-window refuses them; multi-window edges and Long Home keep them");
        check(ExternalShortcutPolicy.multiOnly(MAKE) && ExternalShortcutPolicy.multiOnly(DESKTOP)
                && ExternalShortcutPolicy.fullscreenAction(10) && ExternalShortcutPolicy.fullscreenAction(DESKTOP)
                && !ExternalShortcutPolicy.fullscreenAction(AppPreferences.ShortcutAction.RECENTER_VIEW.code), "Shared lists");
        check(DrawActions.valid(DrawActions.MULTI, MAKE) && DrawActions.valid(DrawActions.MULTI, DESKTOP)
                && !DrawActions.valid(DrawActions.SINGLE, DESKTOP) && DrawActions.runsInHelper(DESKTOP),
                "Drawn gestures can use them in multi-window (the helper runs them)");
        check(WindowSceneControl.FULLSCREEN_SENT != WindowSceneControl.FULLSCREEN_NONE
                && WindowSceneControl.exitAppFullscreen(inst.getTargetContext(), 0) == WindowSceneControl.FULLSCREEN_FAILED,
                "Off INAIR (and outside the helper) Go to desktop sends nothing");
    }

    private void backup() throws Exception {
        java.lang.reflect.Field specs = SettingsBackup.class.getDeclaredField("SPECS");
        specs.setAccessible(true);
        Map<?, ?> map = (Map<?, ?>) specs.get(null);
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values())
            check(map.containsKey(PerAppAutomationSettings.STORE + "/" + trigger.key(ConnectAutomation.K_DESKTOP)),
                    "Backups include Go to desktop first for " + trigger);
        java.lang.reflect.Field format = SettingsBackup.class.getDeclaredField("FORMAT");
        format.setAccessible(true);
        byte[] multi = backupFile(format.get(null), "inair_os_toolkit/center_home_external_action_multi", "GO_TO_DESKTOP");
        check(SettingsBackup.decode(multi) != null, "A multi-window Go to desktop button restores");
        byte[] single = backupFile(format.get(null), "inair_os_toolkit/center_home_external_action_single", "MAKE_APP_FULLSCREEN");
        boolean refused = false;
        try {
            SettingsBackup.decode(single);
        } catch (SettingsBackup.Invalid expected) {
            refused = true;
        }
        check(refused, "A Single-window Make app fullscreen button is refused (not offered there)");
    }

    private static byte[] backupFile(Object format, String key, String value) throws Exception {
        return new org.json.JSONObject().put("format", format).put("schema", 1)
                .put("settings", new org.json.JSONObject().put(key, value)).toString()
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private void desktopFirstModel() {
        Context context = inst.getTargetContext();
        ConnectAutomation.Trigger end = ConnectAutomation.Trigger.MODE3D_END;
        ConnectAutomation.Modes original = ConnectAutomation.modes(context, end);
        try {
            ConnectAutomation.Rule desktop = ConnectAutomation.DEFAULT.withDesktopFirst(true);
            check(desktop.configured() && !ConnectAutomation.DEFAULT.configured(), "Go to desktop first alone is an automation");
            check(desktop.withOpen(ConnectAutomation.APP_DRAWER).desktopFirst() && desktop.withWait(5).desktopFirst(),
                    "Other edits keep it");
            check(ConnectAutomation.save(context, end, desktop.withWait(5).withGesture(4)), "Save");
            // Go to desktop first is on the Multi-window tab only.
            ConnectAutomation.Rule loaded = ConnectAutomation.load(context, end, PerAppAutomationSettings.MULTI);
            check(loaded.desktopFirst() && !ConnectAutomation.load(context, end).desktopFirst(),
                    "It loads back, on the Multi-window tab");
            String summary = ConnectAutomation.summary(loaded, pkg -> pkg);
            check(summary != null && summary.startsWith("Wait: 5 s · Switch to multi-window layout · Gesture:"),
                    "The card lists it first after the wait: " + summary);
            check(ConnectAutomation.save(context, end, ConnectAutomation.DEFAULT)
                    && !ConnectAutomation.load(context, end, PerAppAutomationSettings.MULTI).desktopFirst(),
                    "Clearing removes it");
        } finally {
            ConnectAutomation.save(context, end, original);
        }
    }

    private void shizukuReasons() {
        check(ShizukuServerStops.WIFI_ASLEEP.equals(ShizukuServerStops.reason(0, 0, 0))
                && ShizukuServerStops.WIFI_OFF.equals(ShizukuServerStops.reason(0, 0, 1))
                && ShizukuServerStops.WIRELESS_OFF.equals(ShizukuServerStops.reason(0, 1, 0))
                && ShizukuServerStops.reason(1, 0, 0).isEmpty() && ShizukuServerStops.reason(-1, 0, 0).isEmpty(),
                "Why Shizuku stopped, only when the saved states say so");
        ShizukuControlStatus.Status status = ShizukuControlStatus.withLastStop(
                new ShizukuControlStatus.Status("No Shizuku connection · Ready to start", ShizukuControlStatus.Tone.WARNING),
                "Stopped at 3:12 AM · " + ShizukuServerStops.WIFI_ASLEEP);
        check(("Stopped at 3:12 AM · " + ShizukuServerStops.WIFI_ASLEEP + " · Ready to start").equals(status.text),
                "The controls show the time, the reason and what to do: " + status.text);
    }

    private void filterAndSearch() throws Exception {
        java.lang.reflect.Field filters = PerAppAutomationsActivity.class.getDeclaredField("FILTERS");
        filters.setAccessible(true);
        String[] list = (String[]) filters.get(null);
        check("With a wait".equals(list[7]) && "Fan mode".equals(list[list.length - 1]),
                "A 'With a wait' filter; Fan mode stays last: " + java.util.Arrays.toString(list));
        for (String title : new String[]{"Make app fullscreen", "Go to desktop", "Switch to multi-window layout first if an app is fullscreen"}) {
            boolean found = false;
            for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) found |= title.equals(entry.title());
            check(found && !AllSettingsCatalog.DESCRIPTIONS.getOrDefault(title, "").isEmpty(),
                    "Search and All settings list '" + title + "'");
        }
    }

    /** The display editor: Go to desktop first. (the wait editor moved to WaitEntry939Fixture.) */
    private void connectEditor() throws Exception {
        Context context = inst.getTargetContext();
        ConnectAutomation.Trigger connect = ConnectAutomation.Trigger.CONNECT;
        ConnectAutomation.Rule original = ConnectAutomation.load(context, connect);
        Activity[] page = new Activity[1];
        try {
            check(ConnectAutomation.save(context, connect, ConnectAutomation.DEFAULT.withGesture(4)
                    .withOpen(ConnectAutomation.WINDOW_CONTROLS)), "Set up a rule");
            page[0] = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            inst.waitForIdleSync();
            View decor = page[0].getWindow().getDecorView();
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-connect-card").performClick());
            inst.waitForIdleSync();
            // Go to desktop first is on the Multi-window tab only.
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-edit-multi").performClick());
            inst.waitForIdleSync();
            boolean[] first = new boolean[3];
            inst.runOnMainSync(() -> {
                CheckBox box = decor.findViewWithTag("automation-connect-desktop");
                first[0] = box != null && box.isShown() && !box.isChecked()
                        && PerAppAutomationsActivity.DESKTOP_FIRST.contentEquals(box.getText());
                View wait = decor.findViewWithTag("automation-connect-wait"), gesture = decor.findViewWithTag("automation-connect-gesture");
                int[] a = new int[2], b = new int[2], c = new int[2];
                wait.getLocationOnScreen(a);
                box.getLocationOnScreen(b);
                gesture.getLocationOnScreen(c);
                first[1] = a[1] < b[1] && b[1] < c[1];
                box.performClick();
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                CheckBox box = decor.findViewWithTag("automation-connect-desktop");
                first[2] = box.isChecked();
            });
            check(first[0], "'Go to desktop first' shows, off by default");
            check(first[1], "It sits after the wait and before gesture mode (run order)");
            check(first[2], "Ticking it changes the draft");
            capture(context, "fullscreen-938-connect");

        } finally {
            if (page[0] != null) {
                Activity open = page[0];
                inst.runOnMainSync(open::finish);
                inst.waitForIdleSync();
            }
            ConnectAutomation.save(context, connect, original);
        }
    }

    private static String text(View decor, String tag) {
        View view = decor.findViewWithTag(tag);
        return view instanceof TextView text ? text.getText().toString() : null;
    }

    private void capture(Context context, String name) throws java.io.IOException {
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
