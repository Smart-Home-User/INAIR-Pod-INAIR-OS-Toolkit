package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.SeekBar;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1115: Custom fan speed (the plan, the helper's reads and writes against a simulated INAIR fan service, the live
 * reading, the dialog), the heat rule's full speed (storage, backup, search, All settings, its row), Android's Dark
 * theme row, and the root line's plain words in Manage Shizuku. The real fan needs a Pod with one; the fan Pod test
 * on Dec 10 (45% table, restore, 5% minimum) is recorded with the build.
 */
final class Checks1115 {
    private Checks1115() {}

    static String run(Instrumentation test) throws Exception {
        // First, so exact 1114 fails here: it has no custom fan speed.
        try {
            Class.forName("app.inairos.toolkit.FanSpeed");
        } catch (ClassNotFoundException older) {
            throw new AssertionError("No custom fan speed");
        }
        Context app = test.getTargetContext();
        File folder = new File(app.getExternalFilesDir(null), "audit/checks1115");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        boolean beforeFull = FanHeatRule.full(app);
        int beforeOn = FanHeatRule.on(app), beforeCool = FanHeatRule.cool(app);
        try {
            int plan = plan();
            int command = command();
            int stored = storage(app);
            int words = words();
            int page = pages(test, app, folder);
            String sketch = SketchChecks1115.run(test, folder);
            return plan + " speed plan checks, " + command + " fan service checks, " + stored + " setting checks, "
                    + words + " wording checks, " + page + " page checks; " + sketch;
        } finally {
            FanHeatRule.saveFull(app, beforeFull);
            FanHeatRule.save(app, beforeOn, beforeCool);
        }
    }

    // ----- What to write, and when -----

    private static int plan() {
        int n = 0;
        require(Arrays.equals(FanSpeed.parse("0,30,50,75"), new int[]{0, 30, 50, 75}), "Reads INAIR's table");
        require(FanSpeed.parse("null") == null && FanSpeed.parse("0,30,50") == null && FanSpeed.parse("0,30,50,175") == null
                && FanSpeed.parse("a,b,c,d") == null && FanSpeed.parse(null) == null, "Refuses anything else");
        require("45,45,45,45".equals(FanSpeed.encode(FanSpeed.uniform(45))), "Writes four equal steps");
        require(FanSpeed.valid(5) && FanSpeed.valid(65) && !FanSpeed.valid(4) && !FanSpeed.valid(66) && !FanSpeed.valid(0),
                "5 to 65");
        require(FanSpeed.toolkitTable(FanSpeed.uniform(20)) && !FanSpeed.toolkitTable(new int[]{0, 30, 50, 75})
                && !FanSpeed.toolkitTable(FanSpeed.uniform(75)), "Knows its own tables");
        n += 5;
        // Nothing held, nothing wanted: nothing to do.
        FanSpeed.Plan p = FanSpeed.plan("0,30,50,75", "null", 0, false, false);
        require(p.action() == FanSpeed.NONE && p.write() == null, "Nothing to do");
        // A custom speed: remember the Pod's own table, then write.
        p = FanSpeed.plan("0,30,50,75", "null", 40, false, true);
        require(p.action() == FanSpeed.WRITE && "0,30,50,75".equals(p.stock())
                && Arrays.equals(p.write(), FanSpeed.uniform(40)), "Custom: remember then write");
        // Hot and full speed over a custom one; the memory stays as it is.
        p = FanSpeed.plan("40,40,40,40", "0,30,50,75", 40, true, false);
        require(p.action() == FanSpeed.WRITE && p.stock() == null && Arrays.equals(p.write(), FanSpeed.uniform(65)),
                "Full speed while hot");
        // Cool again: back to the custom speed.
        p = FanSpeed.plan("65,65,65,65", "0,30,50,75", 40, false, false);
        require(Arrays.equals(p.write(), FanSpeed.uniform(40)) && !p.clearStock(), "Back to the custom speed");
        // INAIR's speeds again: the Pod's own table, memory cleared.
        p = FanSpeed.plan("40,40,40,40", "0,30,50,75", 0, false, true);
        require(Arrays.equals(p.write(), new int[]{0, 30, 50, 75}) && p.clearStock(), "Back to the Pod's own");
        // Already back: only forget.
        p = FanSpeed.plan("0,30,50,75", "0,30,50,75", 0, false, false);
        require(p.action() == FanSpeed.WRITE && p.write() == null && p.clearStock(), "Only forgets");
        // Changed elsewhere: the heat rule leaves it; the user's own choice still applies.
        p = FanSpeed.plan("0,40,60,80", "0,30,50,75", 40, true, false);
        require(p.action() == FanSpeed.NOT_OURS, "Not ours: left alone");
        p = FanSpeed.plan("0,40,60,80", "0,30,50,75", 0, false, true);
        require(p.action() == FanSpeed.WRITE && Arrays.equals(p.write(), new int[]{0, 30, 50, 75}), "The user's choice applies");
        // The Pod had no saved table: remembered as unset, put back as INAIR's built-in one and the setting removed.
        p = FanSpeed.plan("null", "null", 30, false, true);
        require(FanSpeed.UNSET.equals(p.stock()) && Arrays.equals(p.write(), FanSpeed.uniform(30)), "Unset remembered");
        p = FanSpeed.plan("30,30,30,30", FanSpeed.UNSET, 0, false, true);
        require(Arrays.equals(p.write(), FanSpeed.BUILT_IN) && p.deleteTable() && p.clearStock(), "Unset put back");
        // Unreadable: nothing.
        require(FanSpeed.plan(null, "null", 30, false, true).action() == FanSpeed.BAD_READ
                && FanSpeed.plan("0,30,50,75", null, 30, false, true).action() == FanSpeed.BAD_READ
                && FanSpeed.plan("junk", "null", 30, false, true).action() == FanSpeed.BAD_READ, "Unreadable: nothing");
        n += 11;
        // The estimate from the fan Pod's measurements, and the texts.
        require(FanSpeed.estimateRpm(5) == 10400 && FanSpeed.estimateRpm(30) == 21000 && FanSpeed.estimateRpm(65) == 32000
                && FanSpeed.estimateRpm(45) == 26200 && FanSpeed.estimateRpm(4) == -1 && FanSpeed.estimateRpm(66) == -1,
                "Estimates: " + FanSpeed.estimateRpm(45));
        require("30% · about 21,000 rpm".equals(FanSpeed.choice(30, true)) && "30%".equals(FanSpeed.choice(30, false)),
                "Slider label: " + FanSpeed.choice(30, true));
        require("Fan 65% · 32,820 rpm".equals(FanSpeed.live(65, 32820)) && "Fan stopped".equals(FanSpeed.live(0, 0))
                && FanSpeed.live(-1, 20000).isEmpty() && FanSpeed.live(30, -1).isEmpty(), "Live line");
        require("Custom 40%".equals(FanSpeed.label(40)) && FanSpeed.INAIR_SPEEDS.equals(FanSpeed.label(0)), "Row value");
        n += 4;
        return n;
    }

    // ----- The helper's commands against a simulated INAIR fan service -----

    /** Global settings, INAIR's fan broadcast (which saves the table, as INAIR does) and its fan service getters. */
    private static final class FakePod implements InairSettingsCommand.Runner {
        final Map<String, String> global = new HashMap<>();
        final List<String> broadcasts = new ArrayList<>();
        boolean broadcastFails, inairIgnores;
        int duty = 65, rpm = 32820;

        FakePod(boolean fan, String table) {
            global.put(InairSettings.FAN_AVAILABLE, fan ? "1" : "0");
            global.put(FanSpeed.FAN_TYPE_KEY, "1");
            if (table != null) global.put(FanSpeed.TABLE_KEY, table);
        }

        @Override public String run(String... c) {
            if (c[0].endsWith("/settings") && c.length >= 6 && "global".equals(c[4])) {
                switch (c[3]) {
                    case "get": return global.getOrDefault(c[5], "null") + "\n";
                    case "put": global.put(c[5], c[6]); return "";
                    case "delete": global.remove(c[5]); return "Deleted 1 rows\n";
                    default: return null;
                }
            }
            if (c[0].endsWith("/am")) {
                List<String> args = Arrays.asList(c);
                require(args.contains("com.duoping.system.fans.ACTION_SET_FANS_PARAMS") && args.contains("speed")
                        && args.contains("-p") && args.contains("android"), "INAIR's own fan broadcast, type speed");
                String table = c[c.length - 1];
                broadcasts.add(table);
                if (broadcastFails) return null;
                if (!inairIgnores) global.put(FanSpeed.TABLE_KEY, table);
                return "Broadcasting: Intent { act=... }\nBroadcast completed: result=0\n";
            }
            if (c[0].endsWith("/service") && c.length == 4 && "android.duoping.fan.IFan/default".equals(c[2])) {
                int value = "3".equals(c[3]) ? rpm : "6".equals(c[3]) ? duty : -1;
                return value < 0 ? null : "Result: Parcel(00000000 " + String.format("%08x", value) + "   '....')\n";
            }
            return null;
        }
    }

    private static int command() {
        int n = 0;
        FakePod none = new FakePod(false, null);
        require(FanSpeedCommand.reconcile(none, false, 30) == FanSpeedCommand.UNAVAILABLE && none.broadcasts.isEmpty(),
                "No fan: nothing");
        FakePod pod = new FakePod(true, "0,30,50,75");
        require(FanSpeedCommand.reconcile(pod, false, -1) == FanSpeedCommand.UNCHANGED && pod.broadcasts.isEmpty(),
                "Nothing chosen: unchanged");
        require(FanSpeedCommand.reconcile(pod, false, 45) == FanSpeedCommand.APPLIED
                && "45".equals(pod.global.get(FanSpeed.CUSTOM_KEY)) && "0,30,50,75".equals(pod.global.get(FanSpeed.STOCK_KEY))
                && "45,45,45,45".equals(pod.global.get(FanSpeed.TABLE_KEY)), "Custom 45%: chosen, Pod's own kept, written");
        require(FanSpeedCommand.reconcile(pod, true, -1) == FanSpeedCommand.APPLIED
                && "65,65,65,65".equals(pod.global.get(FanSpeed.TABLE_KEY))
                && "0,30,50,75".equals(pod.global.get(FanSpeed.STOCK_KEY)), "Full speed while hot");
        require(FanSpeedCommand.reconcile(pod, false, -1) == FanSpeedCommand.APPLIED
                && "45,45,45,45".equals(pod.global.get(FanSpeed.TABLE_KEY)), "Cool: the custom speed again");
        require(FanSpeedCommand.reconcile(pod, false, 0) == FanSpeedCommand.APPLIED
                && "0,30,50,75".equals(pod.global.get(FanSpeed.TABLE_KEY)) && !pod.global.containsKey(FanSpeed.STOCK_KEY)
                && !pod.global.containsKey(FanSpeed.CUSTOM_KEY), "INAIR's speeds: the Pod's own table back, keys gone");
        require(pod.broadcasts.equals(List.of("45,45,45,45", "65,65,65,65", "45,45,45,45", "0,30,50,75")),
                "Broadcasts in order: " + pod.broadcasts);
        n += 7;
        // Heat alone (no custom speed): the Pod's own table remembered and put back.
        FakePod heat = new FakePod(true, "0,30,50,75");
        require(FanSpeedCommand.reconcile(heat, true, -1) == FanSpeedCommand.APPLIED
                && "0,30,50,75".equals(heat.global.get(FanSpeed.STOCK_KEY)), "Heat remembers the Pod's own");
        require(FanSpeedCommand.reconcile(heat, false, -1) == FanSpeedCommand.APPLIED
                && "0,30,50,75".equals(heat.global.get(FanSpeed.TABLE_KEY)) && !heat.global.containsKey(FanSpeed.STOCK_KEY),
                "Heat ends: the Pod's own back");
        n += 2;
        // Changed elsewhere: the heat rule leaves it alone; the user's choice still applies.
        FakePod other = new FakePod(true, "0,30,50,75");
        FanSpeedCommand.reconcile(other, false, 40);
        other.global.put(FanSpeed.TABLE_KEY, "0,40,60,80");
        int before = other.broadcasts.size();
        require(FanSpeedCommand.reconcile(other, true, -1) == FanSpeedCommand.NOT_OURS && other.broadcasts.size() == before,
                "Not ours: no write");
        require(FanSpeedCommand.reconcile(other, false, 0) == FanSpeedCommand.APPLIED
                && "0,30,50,75".equals(other.global.get(FanSpeed.TABLE_KEY)), "The user's choice applies anyway");
        n += 2;
        // No saved table on the Pod: remembered as unset; put back as INAIR's built-in table, then the setting removed.
        FakePod unset = new FakePod(true, null);
        require(FanSpeedCommand.reconcile(unset, false, 30) == FanSpeedCommand.APPLIED
                && FanSpeed.UNSET.equals(unset.global.get(FanSpeed.STOCK_KEY)), "Unset remembered");
        require(FanSpeedCommand.reconcile(unset, false, 0) == FanSpeedCommand.APPLIED
                && !unset.global.containsKey(FanSpeed.TABLE_KEY) && !unset.global.containsKey(FanSpeed.STOCK_KEY)
                && "0,30,60,100".equals(unset.broadcasts.get(unset.broadcasts.size() - 1)), "Unset put back");
        n += 2;
        // Failures are reported, not hidden.
        FakePod failing = new FakePod(true, "0,30,50,75");
        failing.broadcastFails = true;
        require(FanSpeedCommand.reconcile(failing, false, 30) == FanSpeedCommand.UNCONFIRMED, "Broadcast failed");
        FakePod ignoring = new FakePod(true, "0,30,50,75");
        ignoring.inairIgnores = true;
        require(FanSpeedCommand.reconcile(ignoring, false, 30) == FanSpeedCommand.UNCONFIRMED, "INAIR didn't save it");
        FakePod refused = new FakePod(true, "0,30,50,75");
        require(FanSpeedCommand.reconcile(refused, false, 70) == FanSpeedCommand.UNAVAILABLE
                && refused.broadcasts.isEmpty() && !refused.global.containsKey(FanSpeed.CUSTOM_KEY), "70% refused");
        n += 3;
        // The live reading and the fan service's replies.
        FakePod live = new FakePod(true, "0,30,50,75");
        live.global.put(FanSpeed.CUSTOM_KEY, "45");
        require(Arrays.equals(FanSpeedCommand.status(live), new int[]{1, 45, 65, 32820, 1}),
                "Status: " + Arrays.toString(FanSpeedCommand.status(live)));
        require(Arrays.equals(FanSpeedCommand.status(none), new int[]{0, 0, -1, -1, -1}), "No fan: no reading");
        require(FanSpeedCommand.parseReply("Result: Parcel(\t00000000 00008034   '....4...')") == 32820
                && FanSpeedCommand.parseReply("Result: Parcel(ffffffb5 00000000 '....')") == -1
                && FanSpeedCommand.parseReply("Service not found") == -1 && FanSpeedCommand.parseReply(null) == -1,
                "Fan service replies");
        n += 3;
        return n;
    }

    // ----- Stored, backed up, searchable, in All settings -----

    private static int storage(Context app) throws Exception {
        int n = 0;
        app.getSharedPreferences(FanHeatRule.STORE, Context.MODE_PRIVATE).edit().remove(FanHeatRule.FULL).commit();
        require(!FanHeatRule.full(app), "Default speeds when hot by default");
        require(FanHeatRule.saveFull(app, true) && FanHeatRule.full(app), "Full speed saved");
        String exported = new String(SettingsBackup.encode(SettingsBackup.capture(app)), StandardCharsets.UTF_8);
        require(exported.contains("fan_heat_full\": true"), "Backups include full speed");
        require(!exported.contains(FanSpeed.CUSTOM_KEY) && !exported.contains(FanSpeed.STOCK_KEY),
                "The Pod's own fan speed isn't in Toolkit's backups");
        n += 4;
        String[][] searches = {{"fan speed", FanSpeed.TITLE}, {"custom fan", FanSpeed.TITLE}, {"rpm", FanSpeed.TITLE},
                {"dark theme", AndroidDarkTheme.SEARCH_TITLE}, {"night mode", AndroidDarkTheme.SEARCH_TITLE},
                {"system theme", AndroidDarkTheme.SEARCH_TITLE},
                {"full speed", PerAppAutomationsActivity.HEAT_SPEED_LABEL}};
        for (String[] search : searches) {
            List<SettingsSearch.Entry> found = SettingsSearch.search(search[0]);
            require(found.stream().anyMatch(e -> search[1].equals(e.title())), "Search \"" + search[0] + "\" finds " + search[1]);
            n++;
        }
        for (String title : new String[]{FanSpeed.TITLE, AndroidDarkTheme.SEARCH_TITLE, PerAppAutomationsActivity.HEAT_SPEED_LABEL}) {
            AllSettingsCatalog.Row row = AllSettingsCatalog.rows().stream().filter(r -> title.equals(r.name())).findFirst().orElse(null);
            require(row != null && row.description() != null && !row.description().isEmpty(), "All settings: " + title);
            n++;
        }
        AllSettingsCatalog.Row full = AllSettingsCatalog.rows().stream()
                .filter(r -> PerAppAutomationsActivity.HEAT_SPEED_LABEL.equals(r.name())).findFirst().orElseThrow();
        require(full.current(app).startsWith("Full speed") && full.changed(app), "All settings: full speed changed");
        FanHeatRule.saveFull(app, false);
        // 1120: INAIR's Default is called Auto.
        require("Auto".equals(full.current(app)) && !full.changed(app), "All settings: Auto");
        n += 2;
        return n;
    }

    // ----- Plain words -----

    private static int words() {
        int n = 0;
        for (String line : new String[]{ShizukuKind.ROOT_FEATURES, ShizukuKind.ROOT_FEATURES_NO_BOOT, ShizukuKind.NO_ROOT_HINT}) {
            require(!line.contains("Root features") && line.contains("2D/3D format"), "Plain root line: " + line);
            n++;
        }
        require(ShizukuKind.ROOT.rootFeatures(false, true).equals(ShizukuKind.ROOT_FEATURES)
                && ShizukuKind.ROOT.rootFeatures(false, false).equals(ShizukuKind.ROOT_FEATURES_NO_BOOT)
                && ShizukuKind.NO_ROOT.rootFeatures(true, false).equals(ShizukuKind.NO_ROOT_HINT)
                && ShizukuKind.NO_ROOT.rootFeatures(false, false).isEmpty(), "Same rules as before");
        require(FanSpeed.LIMIT_NOTE.contains("33,000 rpm") && FanSpeed.LIMIT_NOTE.contains("65%"), "Why 65%");
        require(AndroidDarkTheme.NOTE.contains("INAIR’s own pages (Settings, the app installer) and Toolkit are always dark")
                && AndroidDarkTheme.NOTE.contains("follow the system theme") && !AndroidDarkTheme.NOTE.contains("Android Settings and"),
                "Says what the dark theme changes (not INAIR's Settings)");
        require(SettingsBackup.EXCLUSIONS.contains("Android's dark theme") && SettingsBackup.EXCLUSIONS.contains("fan speed"),
                "Backups say the dark theme and fan speed stay on the Pod");
        require(PerAppAutomationsActivity.HEAT_DETAIL.contains("an external display is connected")
                && PerAppAutomationsActivity.HEAT_DETAIL.contains("hottest processor core"), "Heat rule notes");
        require(FanHeatRule.SILENT_HINT.contains("When the Pod is hot"), "Silent/Off hint");
        require("com.android.settings.Settings$DarkThemeSettingsActivity".equals(AndroidDarkTheme.PAGE), "Android's page");
        // INAIR's Home restarts when the theme changes (the Pod's log, Dec 10): said on the row and before switching.
        require(AndroidDarkTheme.NOTE.contains("restarts INAIR’s Home") && AndroidDarkTheme.RESTART.contains("INAIR logo")
                && AndroidDarkTheme.RESTART.contains("apps open on the external display close")
                && AndroidDarkTheme.NOTE.contains("closes apps open on the external display")
                && AndroidDarkTheme.confirmTitle(true).startsWith("Turn on")
                && AndroidDarkTheme.confirmTitle(false).startsWith("Turn off"), "Says Home restarts");
        n += 8;
        return n;
    }

    // ----- The Fan speed dialog, Dark theme rows and the heat rule's speed row -----

    private static int pages(Instrumentation test, Context app, File folder) throws Exception {
        int n = 0;
        // Toolkit's Settings keeps its place when the theme changes (no night resources: nothing to reload).
        android.content.pm.ActivityInfo hub = app.getPackageManager().getActivityInfo(
                new android.content.ComponentName(app, SettingsHubActivity.class), 0);
        require((hub.configChanges & android.content.pm.ActivityInfo.CONFIG_UI_MODE) != 0, "Settings keeps its place");
        n++;
        Activity settings = test.startActivitySync(new Intent(app, SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicReference<AlertDialog> dialog = new AtomicReference<>();
        try {
            test.waitForIdleSync();
            test.runOnMainSync(() -> {
                try {
                    java.lang.reflect.Field status = SettingsHubActivity.class.getDeclaredField("fanStatus");
                    status.setAccessible(true);
                    status.set(settings, new int[]{1, 30, 65, 32820, 1});
                    // Since 1116 the page is Fan mode's Custom choice (slider only); no INAIR settings here.
                    dialog.set(((SettingsHubActivity) settings).showFanSpeed(null));
                } catch (Throwable t) { failure.set(t); }
            });
            if (failure.get() != null) throw new AssertionError("Opening Fan speed: " + failure.get());
            // The Android pages card is on every device (this emulator has no INAIR settings card).
            AtomicReference<View> pagesCard = new AtomicReference<>();
            test.runOnMainSync(() -> {
                View card = settings.getWindow().getDecorView().findViewWithTag("settings-android-pages");
                if (card == null || card.findViewWithTag("android-dark-theme-note") == null)
                    failure.set(new AssertionError("Android pages card with its note"));
                pagesCard.set(card);
            });
            if (failure.get() != null) throw new AssertionError(failure.get().getMessage());
            saveView(test, pagesCard.get(), folder, "android-pages-card");
            n++;
            test.waitForIdleSync();
            View root = dialog.get().getWindow().getDecorView();
            test.runOnMainSync(() -> {
                try {
                    // From 1121 the live reading is a panel pinned under the title (FanLive.Panel).
                    TextView value = root.findViewWithTag("fan-speed-value");
                    View live = root.findViewWithTag("fan-speed-live");
                    TextView notes = root.findViewWithTag("fan-speed-notes");
                    SeekBar slider = root.findViewWithTag("fan-speed-slider");
                    require(value != null && live != null && notes != null && slider != null
                            && root.findViewWithTag("fan-speed-custom") == null && root.findViewWithTag("fan-speed-inair") == null,
                            "Dialog parts, no INAIR's speeds / Custom choice (it's in Fan mode now)");
                    require(slider.isEnabled() && slider.getMax() == 60, "Custom 30%, 5 to 65");
                    require("30% · about 21,000 rpm".equals(flat(value)), "Value: " + value.getText());
                    String liveText = live instanceof FanLive.Panel p ? p.line() : flat((TextView) live);
                    require("65% · 32,820 rpm".equals(liveText) || "Now: Fan 65% · 32,820 rpm".equals(liveText), "Live: " + liveText);
                    require(flat(notes).contains(FanSpeed.LIMIT_NOTE), "Why 65%, said");
                    slider.setProgress(40);
                    require(FanSpeed.choice(45, true).equals(flat(value)), "Slider moves: " + value.getText());
                    require(flat(notes).contains(FanSpeed.DEFAULT_NOTE), "Says how automations use it");
                    require(FanSpeed.TITLE.equals("Custom fan speed"), "Its title");
                } catch (Throwable t) { failure.set(t); }
            });
            if (failure.get() != null) throw new AssertionError(failure.get().getMessage());
            n += 7;
            saveView(test, root, folder, "fan-speed-dialog");
            test.runOnMainSync(() -> dialog.get().dismiss());
            // Dark theme rows: a switch with Shizuku or Root, Android's page without.
            AtomicReference<LinearLayout> rows = new AtomicReference<>();
            for (boolean connected : new boolean[]{false, true}) {
                test.runOnMainSync(() -> {
                    try {
                        LinearLayout section = new LinearLayout(settings);
                        section.setOrientation(LinearLayout.VERTICAL);
                        java.lang.reflect.Method dark = SettingsHubActivity.class.getDeclaredMethod("darkThemeRows",
                                LinearLayout.class, boolean.class);
                        dark.setAccessible(true);
                        dark.invoke(settings, section, connected);
                        require(section.findViewWithTag(connected ? "android-dark-theme" : "android-dark-theme-open") != null
                                && section.findViewWithTag("android-dark-theme-note") != null, "Dark theme row, connected=" + connected);
                        rows.set(section);
                    } catch (Throwable t) { failure.set(t); }
                });
                if (failure.get() != null) throw new AssertionError(failure.get().getMessage());
                saveView(test, rows.get(), folder, connected ? "dark-theme-switch" : "dark-theme-open");
                n++;
            }
        } finally { settings.finish(); }
        // The heat rule's speed row (shown on a Pod with a fan; built directly here, as in 1114).
        FanHeatRule.save(app, 60, 50);
        FanHeatRule.saveFull(app, true);
        Activity automations = test.startActivitySync(new Intent(app, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            test.waitForIdleSync();
            AtomicReference<LinearLayout> holder = new AtomicReference<>();
            test.runOnMainSync(() -> {
                try {
                    LinearLayout fields = new LinearLayout(automations);
                    fields.setOrientation(LinearLayout.VERTICAL);
                    java.lang.reflect.Method heat = PerAppAutomationsActivity.class.getDeclaredMethod("heatRule", LinearLayout.class);
                    heat.setAccessible(true);
                    heat.invoke(automations, fields);
                    holder.set(fields);
                } catch (Throwable t) { failure.set(t); }
            });
            if (failure.get() != null) throw new AssertionError("Building the rows: " + failure.get());
            SystemClock.sleep(600);
            test.runOnMainSync(() -> {
                try {
                    View speed = holder.get().findViewWithTag("fan-heat-speed");
                    require(speed != null && speed.getVisibility() == View.VISIBLE, "Speed row while the rule is on");
                } catch (Throwable t) { failure.set(t); }
            });
            if (failure.get() != null) throw new AssertionError(failure.get().getMessage());
            saveView(test, holder.get(), folder, "heat-rule-speed");
            n++;
        } finally { automations.finish(); }
        require(PerAppAutomationsActivity.heatDetail("47 °C", "Fan 65% · 32,000 rpm")
                .endsWith("Processor now: 47 °C · Fan 65% · 32,000 rpm.")
                && PerAppAutomationsActivity.heatDetail("47 °C", "").endsWith("Processor now: 47 °C."), "Now line");
        n++;
        return n;
    }

    private static void saveView(Instrumentation test, View view, File folder, String name) throws Exception {
        AtomicReference<Bitmap> image = new AtomicReference<>();
        test.runOnMainSync(() -> {
            int width = view.getWidth() > 0 ? view.getWidth() : (int) (420 * view.getResources().getDisplayMetrics().density);
            if (view.getWidth() == 0) {
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
            }
            Bitmap bitmap = Bitmap.createBitmap(Math.max(1, view.getWidth()), Math.max(1, view.getHeight()), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(Color.rgb(20, 24, 29));
            view.draw(canvas);
            image.set(bitmap);
        });
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            image.get().compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    /** The text with no-break spaces read as spaces (the app keeps the last two words together). */
    private static String flat(TextView view) { return view.getText().toString().replace('\u00a0', ' '); }

    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
