package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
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
 * 1120: Custom fan speed's By temperature tab (FanCurve: the curve, its steppers, what the helper writes to INAIR's fan
 * tables and puts back), the Same speed / By temperature tabs, and INAIR's Default shown as Auto. The Pod's fan service
 * is simulated: the emulator has no fan.
 */
final class Checks1120 {
    private Checks1120() {}

    private static final String FANS = "com.duoping.system.fans.";

    static String run(Instrumentation test) throws Exception {
        // First, so exact 1119 fails here: it has no fan curve.
        try {
            Class.forName("app.inairos.toolkit.FanCurve");
        } catch (ClassNotFoundException older) {
            throw new AssertionError("No fan curve");
        }
        Context app = test.getTargetContext();
        File folder = new File(app.getExternalFilesDir(null), "audit/checks1120");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        int model = model();
        int command = command();
        int words = words();
        int stored = storage(app);
        int pages = pages(test, app, folder);
        return model + " curve checks, " + command + " fan service checks, " + words + " wording checks, " + stored
                + " search and backup checks, " + pages + " page checks";
    }

    // ----- The curve itself -----

    private static int model() {
        int n = 0;
        FanCurve.Curve c = new FanCurve.Curve(45, 55, 65, 10, 30, 50, 65, true);
        require(c.valid() && "45,55,65,10,30,50,65,1".equals(c.encode()) && c.equals(FanCurve.parse(c.encode())),
                "Saved and read back");
        require(FanCurve.parse("45,55,65,0,30,50,65,0") != null, "The coolest row may be Off");
        for (String bad : new String[]{"45,55,65,10,30,50,65,2", "45,46,65,10,30,50,65,1", "29,55,65,10,30,50,65,1",
                "45,55,81,10,30,50,65,1", "45,55,65,3,30,50,65,1", "45,55,65,10,30,20,65,1", "45,55,65,10,30,50,70,1",
                "45,55,65,10,30,50,65", "junk", ""}) {
            require(FanCurve.parse(bad) == null, "Refuses " + bad);
            n++;
        }
        require(FanCurve.parse(null) == null, "Refuses nothing");
        n += 3;
        require(Arrays.equals(c.table(0), new int[]{45, 55, 65}) && Arrays.equals(c.table(1), new int[]{40, 50, 60})
                && Arrays.equals(c.table(2), new int[]{100, 100, 100}) && Arrays.equals(c.table(5), new int[]{100, 100, 100})
                && c.withTemperatureOnly(false).table(2) == null && c.withTemperatureOnly(false).table(5) == null,
                "INAIR's points: up, 5° lower, and load only while Also speed up under heavy CPU or GPU load is off");
        require(c.row(400) == 0 && c.row(450) == 0 && c.row(451) == 1 && c.row(550) == 1 && c.row(551) == 2
                && c.row(651) == 3 && c.row(Integer.MIN_VALUE) == -1, "The row in use (INAIR speeds up past a point)");
        n += 2;
        // Steppers keep the order and the limits.
        require(Arrays.equals(FanCurve.stepTemp(new int[]{45, 55, 65}, 0, 1), new int[]{46, 55, 65}), "Temp up");
        require(Arrays.equals(FanCurve.stepTemp(new int[]{45, 47, 65}, 0, 1), new int[]{46, 48, 65}), "Pushes the next one");
        require(Arrays.equals(FanCurve.stepTemp(new int[]{45, 55, 65}, 2, -11), new int[]{45, 52, 54}), "Pushes the ones before");
        require(!FanCurve.canStepTemp(new int[]{30, 32, 34}, 0, -1) && !FanCurve.canStepTemp(new int[]{45, 55, 80}, 2, 1)
                && !FanCurve.canStepTemp(new int[]{45, 78, 80}, 1, 1), "Stops at 30 and 80 °C");
        require(Arrays.equals(FanCurve.stepSpeed(new int[]{10, 30, 50, 65}, 0, -5), new int[]{5, 30, 50, 65})
                && Arrays.equals(FanCurve.stepSpeed(new int[]{5, 30, 50, 65}, 0, -5), new int[]{0, 30, 50, 65})
                && Arrays.equals(FanCurve.stepSpeed(new int[]{0, 30, 50, 65}, 0, 5), new int[]{5, 30, 50, 65}),
                "The coolest row goes down to Off and back to 5%");
        require(!FanCurve.canStepSpeed(new int[]{0, 30, 50, 65}, 0, -5) && !FanCurve.canStepSpeed(new int[]{10, 30, 50, 65}, 3, 5)
                && Arrays.equals(FanCurve.stepSpeed(new int[]{10, 30, 50, 65}, 1, 25), new int[]{10, 55, 55, 65})
                && Arrays.equals(FanCurve.stepSpeed(new int[]{10, 30, 50, 65}, 2, -45), new int[]{5, 5, 5, 65}),
                "Speeds stay in order, 5% to 65%");
        require(Arrays.equals(FanCurve.stepSpeed(new int[]{0, 30, 50, 65}, 1, -25), new int[]{0, 5, 50, 65}),
                "Off stays Off below a lower row");
        n += 7;
        FanCurve.Curve inair = FanCurve.starter(null, null, true);
        require(inair.equals(new FanCurve.Curve(40, 50, 55, 0, 30, 60, 65, true)), "INAIR's built-in curve: " + inair);
        FanCurve.Curve pod = FanCurve.starter(new int[]{40, 50, 55}, new int[]{0, 30, 50, 75}, false);
        require(pod.equals(new FanCurve.Curve(40, 50, 55, 0, 30, 50, 65, false)), "The fan Pod's own curve: " + pod);
        require(FanCurve.starter(new int[]{20, 21, 99}, new int[]{3, 2, 90, 80}, true).valid(), "Odd values come into range");
        n += 3;
        require("Off".equals(FanCurve.speedLabel(0)) && "30%".equals(FanCurve.speedLabel(30))
                && "about 21,000 rpm".equals(FanCurve.rpmLine(30, true)) && "Fan stopped".equals(FanCurve.rpmLine(0, true))
                && FanCurve.rpmLine(30, false).isEmpty(), "Row words");
        require("Up to 45 °C".equals(FanCurve.upToLabel(45, false)) && "Up to 113 °F".equals(FanCurve.upToLabel(45, true))
                && "Over".equals(FanCurve.OVER), "Both units, Up to and Over");
        n += 2;
        int[][] tables = {{40, 50, 55}, null, {44, 56, 69}, {25, 44, 56}, null, {0, 45, 55}};
        String stock = FanCurve.encodeStock(tables);
        require("40,50,55xux44,56,69x25,44,56xux0,45,55".equals(stock) && Arrays.deepEquals(FanCurve.parseStock(stock), tables)
                && FanCurve.parseStock("40,50,55xu") == null && FanCurve.parseStock("1,2xuxuxuxuxu") == null,
                "The Pod's own points remembered");
        n++;
        // The plan for INAIR's six point tables.
        String[] unset = {"null", "null", "null", "null", "null", "null"};
        FanCurve.Plan p = FanCurve.plan(unset, "null", c, true);
        require(p.action() == FanCurve.WRITE && "uxuxuxuxuxu".equals(p.stock()) && Arrays.equals(p.write()[0], new int[]{45, 55, 65})
                && Arrays.equals(p.write()[1], new int[]{40, 50, 60}) && Arrays.equals(p.write()[4], new int[]{100, 100, 100})
                && !p.delete()[0] && !p.clearStock(), "Curve: remember the Pod's own, then write");
        String[] curveTables = {"45,55,65", "40,50,60", "100,100,100", "100,100,100", "100,100,100", "100,100,100"};
        require(FanCurve.plan(curveTables, "uxuxuxuxuxu", c, false).action() == FanCurve.NONE, "Already in: nothing");
        p = FanCurve.plan(curveTables, "uxuxuxuxuxu", null, true);
        require(p.action() == FanCurve.WRITE && Arrays.equals(p.write()[0], FanCurve.BUILT_IN[0]) && p.delete()[0]
                && p.delete()[5] && p.clearStock(), "No curve: INAIR's own back (its built-in values, setting removed)");
        require(FanCurve.plan(unset, "null", null, false).action() == FanCurve.NONE, "No curve, nothing held: nothing");
        String[] changed = {"50,60,70", "null", "null", "null", "null", "null"};
        require(FanCurve.plan(changed, "uxuxuxuxuxu", null, false).action() == FanCurve.NOT_OURS,
                "Changed elsewhere: left alone");
        require(FanCurve.plan(new String[]{null, "null", "null", "null", "null", "null"}, "null", c, true).action() == FanCurve.BAD_READ
                && FanCurve.plan(unset, null, c, true).action() == FanCurve.BAD_READ
                && FanCurve.plan(new String[]{"a,b,c", "null", "null", "null", "null", "null"}, "null", c, true).action() == FanCurve.BAD_READ,
                "Unreadable: nothing");
        n += 6;
        // The speed table follows the curve, under the heat rule's full speed.
        FanSpeed.Plan s = FanSpeed.plan("0,30,50,75", "null", 0, c.speeds(), false, true);
        require(s.action() == FanSpeed.WRITE && "0,30,50,75".equals(s.stock()) && Arrays.equals(s.write(), c.speeds()),
                "Speeds: remember the Pod's own, then write");
        s = FanSpeed.plan("65,65,65,65", "0,30,50,75", 0, c.speeds(), false, false);
        require(Arrays.equals(s.write(), c.speeds()), "Back to the curve after full speed");
        s = FanSpeed.plan("10,30,50,65", "0,30,50,75", 0, c.speeds(), true, false);
        require(Arrays.equals(s.write(), FanSpeed.uniform(FanSpeed.FULL)), "Full speed while hot");
        n += 3;
        return n;
    }

    // ----- What the helper writes, against a simulated INAIR fan service -----

    /** Global settings, INAIR's fan broadcast (any table: it saves it, as INAIR does) and its fan service getters. */
    private static final class FakePod implements InairSettingsCommand.Runner {
        final Map<String, String> global = new HashMap<>();
        final List<String> broadcasts = new ArrayList<>();
        boolean broadcastFails;

        FakePod(String table) {
            global.put(InairSettings.FAN_AVAILABLE, "1");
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
                int at = args.indexOf(FANS + "EXTRA_TYPE");
                require(args.contains(FANS + "ACTION_SET_FANS_PARAMS") && at > 0 && args.contains("android"),
                        "INAIR's own fan broadcast");
                String type = c[at + 1], values = c[c.length - 1];
                broadcasts.add(type + "=" + values);
                if (broadcastFails) return null;
                global.put("speed".equals(type) ? FanSpeed.TABLE_KEY : "fans-" + type, values);
                return "Broadcasting: Intent { act=... }\nBroadcast completed: result=0\n";
            }
            if (c[0].endsWith("/service") && c.length == 4) {
                int value = "3".equals(c[3]) ? 21000 : "6".equals(c[3]) ? 30 : -1;
                return value < 0 ? null : "Result: Parcel(00000000 " + String.format("%08x", value) + "   '....')\n";
            }
            return null;
        }
    }

    private static int command() {
        int n = 0;
        FanCurve.Curve c = new FanCurve.Curve(45, 55, 65, 10, 30, 50, 65, true);
        FakePod pod = new FakePod("0,30,50,75");
        require(FanSpeedCommand.reconcile(pod, false, -1, c) == FanSpeedCommand.APPLIED, "Curve set");
        require(c.encode().equals(pod.global.get(FanCurve.KEY)) && !pod.global.containsKey(FanSpeed.CUSTOM_KEY)
                && "10,30,50,65".equals(pod.global.get(FanSpeed.TABLE_KEY)) && "0,30,50,75".equals(pod.global.get(FanSpeed.STOCK_KEY)),
                "Its speeds written, the Pod's own kept: " + pod.global);
        require("45,55,65".equals(pod.global.get("fans-temp-up")) && "40,50,60".equals(pod.global.get("fans-temp-down"))
                && "100,100,100".equals(pod.global.get("fans-cpu-up")) && "100,100,100".equals(pod.global.get("fans-gpu-down"))
                && "uxuxuxuxuxu".equals(pod.global.get(FanCurve.STOCK_KEY)), "Its points written: " + pod.global);
        n += 3;
        require(FanSpeedCommand.reconcile(pod, true, -1) == FanSpeedCommand.APPLIED
                && "65,65,65,65".equals(pod.global.get(FanSpeed.TABLE_KEY)) && "45,55,65".equals(pod.global.get("fans-temp-up")),
                "Full speed while hot, the points stay");
        require(FanSpeedCommand.reconcile(pod, false, -1) == FanSpeedCommand.APPLIED
                && "10,30,50,65".equals(pod.global.get(FanSpeed.TABLE_KEY)), "Cool: the curve again");
        int before = pod.broadcasts.size();
        require(FanSpeedCommand.reconcile(pod, false, -1) == FanSpeedCommand.UNCHANGED && pod.broadcasts.size() == before,
                "Nothing to do: nothing sent");
        n += 3;
        // Also speed up under heavy CPU or GPU load on: INAIR's own load points come back (it had none saved: its built-in values).
        require(FanSpeedCommand.reconcile(pod, false, -1, c.withTemperatureOnly(false)) == FanSpeedCommand.APPLIED
                && !pod.global.containsKey("fans-cpu-up") && !pod.global.containsKey("fans-gpu-down")
                && pod.broadcasts.contains("cpu-up=44,56,69") && "45,55,65".equals(pod.global.get("fans-temp-up")),
                "Load points back to INAIR's own");
        n++;
        // Same speed ends the curve and puts the points back.
        require(FanSpeedCommand.reconcile(pod, false, 40) == FanSpeedCommand.APPLIED
                && !pod.global.containsKey(FanCurve.KEY) && !pod.global.containsKey(FanCurve.STOCK_KEY)
                && !pod.global.containsKey("fans-temp-up") && !pod.global.containsKey("fans-temp-down")
                && "40,40,40,40".equals(pod.global.get(FanSpeed.TABLE_KEY)) && "40".equals(pod.global.get(FanSpeed.CUSTOM_KEY)),
                "Same speed: curve gone, points back: " + pod.global);
        n++;
        // Auto (INAIR's speeds) from a curve: everything as the Pod had it.
        require(FanSpeedCommand.reconcile(pod, false, -1, c) == FanSpeedCommand.APPLIED
                && FanSpeedCommand.reconcile(pod, false, 0) == FanSpeedCommand.APPLIED, "Curve, then Auto");
        require("0,30,50,75".equals(pod.global.get(FanSpeed.TABLE_KEY)) && !pod.global.containsKey(FanSpeed.STOCK_KEY)
                && !pod.global.containsKey(FanCurve.KEY) && !pod.global.containsKey(FanCurve.STOCK_KEY)
                && !pod.global.containsKey(FanSpeed.CUSTOM_KEY) && !pod.global.containsKey("fans-temp-up"),
                "Auto: the Pod's own table and points, Toolkit's keys gone: " + pod.global);
        n += 2;
        // Saved points of the Pod's own come back as they were.
        FakePod saved = new FakePod(null);
        saved.global.put("fans-temp-up", "38,48,58");
        require(FanSpeedCommand.reconcile(saved, false, -1, c) == FanSpeedCommand.APPLIED
                && saved.global.get(FanCurve.STOCK_KEY).startsWith("38,48,58x"), "The Pod's own points remembered");
        int[] details = FanSpeedCommand.details(saved);
        require(details.length >= FanCurve.STATUS_LENGTH && c.equals(FanCurve.curveIn(details))
                && Arrays.equals(Arrays.copyOfRange(details, FanCurve.AT_OWN_SPEEDS, FanCurve.AT_OWN_SPEEDS + 4), FanSpeed.BUILT_IN)
                && Arrays.equals(Arrays.copyOfRange(details, FanCurve.AT_OWN_TEMPS, FanCurve.AT_OWN_TEMPS + 3), new int[]{38, 48, 58})
                && details[2] == 30 && details[3] == 21000, "Status: the curve and the Pod's own: " + Arrays.toString(details));
        require(FanSpeedCommand.reconcile(saved, false, 0) == FanSpeedCommand.APPLIED
                && "38,48,58".equals(saved.global.get("fans-temp-up")) && !saved.global.containsKey(FanSpeed.TABLE_KEY),
                "Back to the Pod's own points: " + saved.global);
        n += 3;
        // Refusals and failures.
        FakePod refused = new FakePod("0,30,50,75");
        require(FanSpeedCommand.reconcile(refused, false, -1, new FanCurve.Curve(45, 46, 65, 10, 30, 50, 65, true))
                == FanSpeedCommand.UNAVAILABLE && refused.broadcasts.isEmpty() && !refused.global.containsKey(FanCurve.KEY),
                "A bad curve is refused");
        FakePod failing = new FakePod("0,30,50,75");
        failing.broadcastFails = true;
        require(FanSpeedCommand.reconcile(failing, false, -1, c) == FanSpeedCommand.UNCONFIRMED, "Broadcast failed");
        FakePod none = new FakePod(null);
        none.global.put(InairSettings.FAN_AVAILABLE, "0");
        require(FanSpeedCommand.reconcile(none, false, -1, c) == FanSpeedCommand.UNAVAILABLE && none.broadcasts.isEmpty()
                && FanSpeedCommand.details(none).length >= FanCurve.STATUS_LENGTH
                && FanCurve.curveIn(FanSpeedCommand.details(none)) == null, "No fan: nothing");
        n += 3;
        return n;
    }

    // ----- Words: Auto, the tabs, the notes -----

    private static int words() {
        int n = 0;
        require("Auto".equals(InairSettings.FAN_LABELS.get(0)) && "Auto (INAIR default)".equals(InairSettings.FAN_AUTO_CHOICE)
                && InairSettings.FAN_AUTO_CHOICE.equals(SettingsHubActivity.FAN_CHOICES[0]), "INAIR's Default is Auto");
        require("Custom · By temperature".equals(SettingsHubActivity.fanModeLabel(0, -1, true))
                && "Auto".equals(SettingsHubActivity.fanModeLabel(0, -1, false))
                && "Silent".equals(SettingsHubActivity.fanModeLabel(1, -1, true))
                && SettingsHubActivity.fanChoice(0, 0, true) == SettingsHubActivity.CHOICE_CUSTOM
                && SettingsHubActivity.fanChoice(1, 0, true) == SettingsHubActivity.CHOICE_SILENT, "Fan mode row and list");
        require("Auto".equals(FanHeatRule.SPEED_CHOICES[0]) && "FAN SET TO AUTO".equals(FanHeatRule.NOTICE_TITLE)
                && PerAppAutomationsActivity.HEAT_DETAIL.startsWith("Sets the fan to Auto"), "The heat rule says Auto");
        require(FanSpeed.DEFAULT_NOTE.contains("set to Auto") && FanCurve.AUTO_NOTE.contains("sets it to Silent or Off")
                && FanCurve.AUTO_NOTE.contains("Full speed for when it's hot")
                && FanCurve.READING_NOTE.contains("built-in sensors")
                && !FanCurve.READING_NOTE.contains("When the Pod") && !FanCurve.AUTO_NOTE.contains("When the Pod")
                && !FanCurve.READING_NOTE.contains("heat rule") && !FanCurve.AUTO_NOTE.contains("heat rule"),
                "Notes describe the hot-Pod setting in plain words");
        require("Same speed".equals(FanCurve.SAME_TAB) && "By temperature".equals(FanCurve.TEMP_TAB)
                && FanCurve.SAME_HINT.startsWith("The fan always runs") && FanCurve.TEMP_HINT.startsWith("The fan speeds up"),
                "Tabs and their lines");
        require(SettingsBackup.EXCLUSIONS.contains("fan curve"), "Backups say the fan curve stays on the Pod");
        n += 6;
        return n;
    }

    // ----- Searches, All settings, backup -----

    private static int storage(Context app) throws Exception {
        int n = 0;
        String[][] searches = {{"fan curve", FanCurve.SEARCH_TITLE}, {"by temperature", FanCurve.SEARCH_TITLE},
                {"heavy cpu or gpu load", FanCurve.SEARCH_TITLE}, {"same speed", FanSpeed.TITLE}};
        for (String[] search : searches) {
            List<SettingsSearch.Entry> found = SettingsSearch.search(search[0]);
            require(found.stream().anyMatch(e -> search[1].equals(e.title())), "Search \"" + search[0] + "\" finds " + search[1]);
            n++;
        }
        AllSettingsCatalog.Row row = AllSettingsCatalog.rows().stream()
                .filter(r -> FanCurve.SEARCH_TITLE.equals(r.name())).findFirst().orElse(null);
        require(row != null && row.description() != null && row.description().contains("By temperature"),
                "All settings: " + FanCurve.SEARCH_TITLE);
        String exported = new String(SettingsBackup.encode(SettingsBackup.capture(app)), StandardCharsets.UTF_8);
        require(!exported.contains(FanCurve.KEY) && !exported.contains(FanCurve.STOCK_KEY), "The curve isn't in Toolkit's backups");
        n += 2;
        return n;
    }

    // ----- The Custom fan speed dialog and the Fan mode row -----

    private static int[] status(boolean curve) {
        int[] s = new int[FanCurve.STATUS_LENGTH];
        Arrays.fill(s, -1);
        System.arraycopy(new int[]{1, 0, 30, 21000, 1}, 0, s, 0, 5);
        s[FanCurve.AT_TEMP] = 520;
        if (curve) System.arraycopy(new int[]{45, 55, 65, 10, 30, 50, 65, 1}, 0, s, FanCurve.AT_CURVE, 8);
        System.arraycopy(new int[]{0, 30, 50, 75}, 0, s, FanCurve.AT_OWN_SPEEDS, 4);
        System.arraycopy(new int[]{40, 50, 55}, 0, s, FanCurve.AT_OWN_TEMPS, 3);
        return s;
    }

    private static int pages(Instrumentation test, Context app, File folder) throws Exception {
        int n = 0;
        Activity settings = test.startActivitySync(new Intent(app, SettingsHubActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicReference<AlertDialog> dialog = new AtomicReference<>();
        boolean f = FanHeatRule.fahrenheit();
        try {
            test.waitForIdleSync();
            // A helper before 1120 (five values): the Same speed slider only, as before.
            test.runOnMainSync(() -> {
                try {
                    set(settings, "fanStatus", new int[]{1, 30, 65, 32820, 1});
                    AlertDialog old = ((SettingsHubActivity) settings).showFanSpeed(null);
                    View root = old.getWindow().getDecorView();
                    require(root.findViewWithTag("fan-speed-tabs") == null && root.findViewWithTag("fan-curve") == null
                            && root.findViewWithTag("fan-speed-slider").getVisibility() == View.VISIBLE, "Older helper: slider only");
                    old.dismiss();
                } catch (Throwable t) { failure.set(t); }
            });
            check(failure);
            n++;
            // A saved curve: the By temperature tab opens.
            test.runOnMainSync(() -> {
                try {
                    set(settings, "fanStatus", status(true));
                    dialog.set(((SettingsHubActivity) settings).showFanSpeed(null));
                } catch (Throwable t) { failure.set(t); }
            });
            check(failure);
            test.waitForIdleSync();
            View root = dialog.get().getWindow().getDecorView();
            test.runOnMainSync(() -> {
                try {
                    require(root.findViewWithTag("fan-speed-tabs") != null, "Tabs");
                    require(shown(root, "fan-curve") && !shown(root, "fan-speed-same") && shown(root, "fan-curve-notes")
                            && !shown(root, "fan-speed-notes"), "By temperature open");
                    require(FanCurve.TEMP_HINT.equals(text(root, "fan-speed-tab-hint")), "Its line");
                    require(FanCurve.upToLabel(45, f).equals(text(root, "fan-curve-temp-0"))
                            && FanHeatRule.degrees(55, f).equals(text(root, "fan-curve-temp-2"))
                            && "10%".equals(text(root, "fan-curve-speed-0")) && "65%".equals(text(root, "fan-curve-speed-3")),
                            "Rows: " + text(root, "fan-curve-temp-0") + " " + text(root, "fan-curve-speed-0"));
                    require(shown(root, "fan-curve-now-1") && !shown(root, "fan-curve-now-0") && !shown(root, "fan-curve-now-2"),
                            "52 °C: the second row is in use");
                    // From 1121 the live reading is a panel pinned under the title (FanLive.Panel), not a Now line.
                    String live = FanHeatRule.reading(520, f) + " · 30% · 21,000 rpm";
                    View panel = root.findViewWithTag("fan-speed-live");
                    String shownLive = panel instanceof FanLive.Panel p ? p.line().replace('\u00a0', ' ').replace('\u202f', ' ')
                            : text(root, "fan-speed-live").replace("Now: ", "").replace("Fan ", "");
                    require(live.equals(shownLive), "Live: " + shownLive);
                    CheckBox busy = (CheckBox) root.findViewWithTag("fan-curve-busy");
                    require(!busy.isChecked() && FanCurve.BUSY.equals(busy.getText().toString())
                            && FanCurve.BUSY_NOTE.equals(text(root, "fan-curve-busy-note"))
                            && !allText(root).contains("Follow temperature only"), "Also speed up under heavy CPU or GPU load starts off");
                    // Headings over the columns, "Over" on the rows with steppers, "Fan speed" centred over the speeds.
                    boolean words = FanCurve.HEADING_TEMP.equals(text(root, "fan-curve-heading-temp"))
                            && FanCurve.HEADING_SPEED.equals(text(root, "fan-curve-heading-speed"));
                    for (int i = 1; i < 4; i++) {
                        String row = allText(root.findViewWithTag("fan-curve-row-" + i));
                        words &= row.startsWith(FanCurve.OVER + " ") && !row.contains("From");
                    }
                    int[] head = new int[2], value = new int[2];
                    View headSpeed = root.findViewWithTag("fan-curve-heading-speed"), speed0 = root.findViewWithTag("fan-curve-speed-0");
                    headSpeed.getLocationOnScreen(head);
                    speed0.getLocationOnScreen(value);
                    float gap = Math.abs((head[0] + headSpeed.getWidth() / 2f) - (value[0] + speed0.getWidth() / 2f));
                    // "Pod temperature" starts where "Up to" starts: both views start there, the heading's text at
                    // its start (the row label is as wide as its text).
                    TextView headTemp = root.findViewWithTag("fan-curve-heading-temp");
                    TextView temp0 = root.findViewWithTag("fan-curve-temp-0");
                    int[] a = new int[2], b = new int[2];
                    headTemp.getLocationOnScreen(a);
                    temp0.getLocationOnScreen(b);
                    float left = (headTemp.getGravity() & Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK) != Gravity.START
                            ? Float.MAX_VALUE : Math.abs(a[0] + headTemp.getTotalPaddingLeft()
                            - (b[0] + temp0.getTotalPaddingLeft()));
                    require(words && speed0.getWidth() > 0 && gap <= PodUi.dp(root.getContext(), 4)
                                    && left <= PodUi.dp(root.getContext(), 2),
                            "Headings and Up to / Over (Fan speed off centre by " + gap + " px, Pod temperature by "
                                    + left + " px)");
                } catch (Throwable t) { failure.set(t); }
            });
            check(failure);
            n += 8;
            saveBody(test, root, folder, "fan-curve-dialog");
            saveView(test, root, folder, "fan-curve-window");
            // Steppers: the coolest row's speed up, the second row's temperature down, the last row can't go faster.
            test.runOnMainSync(() -> {
                try {
                    FanCurveEditor editor = (FanCurveEditor) root.findViewWithTag("fan-curve");
                    ViewGroup row0 = (ViewGroup) root.findViewWithTag("fan-curve-row-0");
                    ViewGroup row1 = (ViewGroup) root.findViewWithTag("fan-curve-row-1");
                    ViewGroup row3 = (ViewGroup) root.findViewWithTag("fan-curve-row-3");
                    click(row0, "Faster");
                    require("15%".equals(text(root, "fan-curve-speed-0")) && editor.curve().s0() == 15, "Speed up");
                    click(row1, "Lower the temperature");
                    require(editor.curve().t1() == 44 && FanCurve.upToLabel(44, f).equals(text(root, "fan-curve-temp-0")),
                            "Temperature down, the row above follows");
                    require(!find(row3, "Faster").isEnabled() && find(row3, "Slower").isEnabled(), "65% is the most");
                    ((CheckBox) root.findViewWithTag("fan-curve-busy")).setChecked(true);
                    require(!editor.curve().temperatureOnly(), "Also speed up under heavy CPU or GPU load on");
                    root.findViewWithTag("fan-curve-start").performClick();
                    require(editor.curve().equals(new FanCurve.Curve(40, 50, 55, 0, 30, 50, 65, false))
                            && "Off".equals(text(root, "fan-curve-speed-0")), "Start from INAIR's curve: " + editor.curve());
                    // Same speed tab.
                    root.findViewWithTag("fan-speed-tab-same").performClick();
                    require(shown(root, "fan-speed-same") && !shown(root, "fan-curve") && shown(root, "fan-speed-notes")
                            && FanCurve.SAME_HINT.equals(text(root, "fan-speed-tab-hint")), "Same speed open");
                } catch (Throwable t) { failure.set(t); }
            });
            check(failure);
            n += 6;
            saveBody(test, root, folder, "fan-same-dialog");
            test.runOnMainSync(() -> dialog.get().dismiss());
            // No curve saved: Same speed opens; By temperature starts from the Pod's own curve.
            test.runOnMainSync(() -> {
                try {
                    set(settings, "fanStatus", status(false));
                    dialog.set(((SettingsHubActivity) settings).showFanSpeed(null));
                    View fresh = dialog.get().getWindow().getDecorView();
                    require(shown(fresh, "fan-speed-same") && !shown(fresh, "fan-curve"), "Same speed first without a curve");
                    FanCurveEditor editor = (FanCurveEditor) fresh.findViewWithTag("fan-curve");
                    require(editor.curve().equals(new FanCurve.Curve(40, 50, 55, 0, 30, 50, 65, true)),
                            "By temperature starts from the Pod's own: " + editor.curve());
                    dialog.get().dismiss();
                } catch (Throwable t) { failure.set(t); }
            });
            check(failure);
            n += 2;
            // The Fan mode row.
            AtomicReference<View> card = new AtomicReference<>();
            test.runOnMainSync(() -> {
                try {
                    set(settings, "fanStatus", status(true));
                    set(settings, "fanController", null);
                    java.lang.reflect.Method build = SettingsHubActivity.class.getDeclaredMethod("inairSettingsCard",
                            InairSettings.Snapshot.class, boolean.class);
                    build.setAccessible(true);
                    // Fan mode Auto (0) with a curve saved.
                    View view = (View) build.invoke(settings, new InairSettings.Snapshot(0, false, false, false, true, 0), true);
                    View row = view.findViewWithTag("inair-fan-mode");
                    require(row != null && allText(row).contains("Custom · By temperature"), "Row: " + allText(row));
                    card.set(view);
                } catch (Throwable t) { failure.set(t instanceof java.lang.reflect.InvocationTargetException e ? e.getCause() : t); }
            });
            check(failure);
            n++;
            saveView(test, card.get(), folder, "fan-mode-curve");
        } finally {
            test.runOnMainSync(() -> {
                if (dialog.get() != null && dialog.get().isShowing()) dialog.get().dismiss();
                settings.finish();
            });
        }
        return n;
    }

    // ----- Helpers -----

    private static void check(AtomicReference<Throwable> failure) {
        if (failure.get() != null) throw new AssertionError(failure.get().getMessage(), failure.get());
    }

    private static void set(Object target, String field, Object value) throws Exception {
        java.lang.reflect.Field f = target.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static boolean shown(View root, String tag) {
        View view = root.findViewWithTag(tag);
        return view != null && view.getVisibility() == View.VISIBLE;
    }

    private static String text(View root, String tag) {
        View view = root.findViewWithTag(tag);
        // Reading text keeps a number and its unit together with no-break spaces.
        return view instanceof TextView t ? t.getText().toString().replace('\u00a0', ' ').replace('\u202f', ' ') : "";
    }

    private static String allText(View view) {
        if (view instanceof TextView t) return t.getText().toString().replace('\u00a0', ' ').replace('\u202f', ' ');
        StringBuilder out = new StringBuilder();
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) out.append(allText(group.getChildAt(i))).append(' ');
        return out.toString();
    }

    private static View find(ViewGroup parent, String description) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (description.contentEquals(String.valueOf(child.getContentDescription()))) return child;
            if (child instanceof ViewGroup group) {
                View found = find(group, description);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void click(ViewGroup row, String description) {
        View button = find(row, description);
        require(button != null, "No " + description + " button");
        button.performClick();
    }

    /** The dialog's whole content (taller than its window), drawn in full. */
    private static void saveBody(Instrumentation test, View root, File folder, String name) {
        AtomicReference<View> body = new AtomicReference<>();
        // From 1121 the scrolling part has its own tag (the live panel sits outside it).
        test.runOnMainSync(() -> body.set(root.findViewWithTag("fan-speed-body") != null ? root.findViewWithTag("fan-speed-body")
                : (View) root.findViewWithTag("fan-speed-live").getParent()));
        saveView(test, body.get(), folder, name);
    }

    private static void saveView(Instrumentation test, View view, File folder, String name) {
        test.runOnMainSync(() -> {
            if (view.getWidth() == 0) {
                // A card built off screen: lay it out at a dialog's width first.
                view.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
            }
            Bitmap image = Bitmap.createBitmap(Math.max(1, view.getWidth()), Math.max(1, view.getHeight()), Bitmap.Config.ARGB_8888);
            image.eraseColor(android.graphics.Color.rgb(28, 29, 33));
            view.draw(new android.graphics.Canvas(image));
            try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
                image.compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (java.io.IOException failed) {
                throw new AssertionError("Couldn't save " + name, failed);
            }
        });
    }

    private static void require(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
