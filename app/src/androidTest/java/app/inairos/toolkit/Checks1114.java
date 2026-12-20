package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1114: Runs as: Root respects the root manager's decision for Shizuku (Magisk's answer read and judged); the fan heat
 * rule (levels, the hot/cool switch, units, storage, backup, search, All settings, its rows in Manage rules); the CPU
 * temperature reader's parsing. The helper's fan switching needs a Pod with a fan, so it is covered by source checks.
 */
final class Checks1114 {
    private Checks1114() {}

    static String run(Instrumentation test) throws Exception {
        // First, so exact 1113 fails here: it has no fan heat rule.
        try {
            Class.forName("app.inairos.toolkit.FanHeatRule");
        } catch (ClassNotFoundException older) {
            throw new AssertionError("No fan heat rule");
        }
        Context app = test.getTargetContext();
        File folder = new File(app.getExternalFilesDir(null), "audit/checks1114");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        int beforeOn = FanHeatRule.on(app), beforeCool = FanHeatRule.cool(app);
        try {
            int root = rootManager();
            int fan = fanRule();
            int cpu = cpuTemperature();
            int stored = storage(app);
            int page = page(test, app, folder);
            String sketch = SketchChecks1114.run(test, folder);
            return root + " root manager checks, " + fan + " heat rule checks, " + cpu + " temperature checks, "
                    + stored + " setting checks, " + page + " page checks; " + sketch;
        } finally {
            FanHeatRule.save(app, beforeOn, beforeCool);
        }
    }

    // ----- Runs as: Root and the root manager's decision for Shizuku -----

    private static String policy(String row, long now) {
        return ShizukuRootStart.policyError(true, java.util.List.of(row), now);
    }

    private static int rootManager() {
        int n = 0;
        require("SELECT policy, until FROM policies WHERE uid=10271".equals(ShizukuRootStart.policyStatement(10271)),
                "Reads only Shizuku's own row by its UID");
        require(ShizukuRootStart.policyStatement(0) == null && ShizukuRootStart.policyStatement(2000) == null
                && ShizukuRootStart.policyStatement(9999) == null && ShizukuRootStart.policyStatement(1_010_271) == null,
                "No row for a non-app UID or another Android user");
        n += 2;
        long now = 1_800_000_000L;
        require(ShizukuRootStart.SHIZUKU_DENIED.equals(policy("policy=1|until=0", now)), "Denied forever");
        require(ShizukuRootStart.SHIZUKU_DENIED.equals(policy("policy=1|until=" + (now + 600), now)), "Still denied");
        require(policy("policy=1|until=" + (now - 600), now) != null, "Expired denial is not an allow");
        require(policy("policy=2|until=0", now) == null, "Allowed");
        require(policy("policy=0|until=0", now) != null && policy("", now) != null, "No decision");
        require(ShizukuRootStart.SHIZUKU_DENIED.equals(policy("until=0|policy=1", now))
                && policy("policy=1", now) != null, "Column order and a missing until");
        require(policy("logging=1|policy=21", now) != null && policy("xpolicy=1", now) != null, "Exact columns");
        n += 7;
        require(ShizukuRootStart.SHIZUKU_DENIED.contains("denies Shizuku root"), "Says why");
        require(ShizukuControlsView.runsAsNote().startsWith("Root uses Toolkit's root access only if Magisk also allows Shizuku."),
                "The Runs as note says whose root it uses");
        n += 2;
        return n;
    }

    // ----- The fan heat rule: levels, switching, units -----

    private static int fanRule() {
        int n = 0;
        require(Arrays.equals(FanHeatRule.ON_LEVELS, new int[]{50, 60, 70}), "On at Warm, Hot or Very hot");
        require(Arrays.equals(FanHeatRule.coolLevels(60), new int[]{45, 50})
                && Arrays.equals(FanHeatRule.coolLevels(50), new int[]{45})
                && Arrays.equals(FanHeatRule.coolLevels(70), new int[]{45, 50, 60}), "Back only at levels below");
        require(FanHeatRule.validCool(60, 50) && !FanHeatRule.validCool(60, 60) && !FanHeatRule.validCool(60, 70)
                && !FanHeatRule.validCool(60, 52) && !FanHeatRule.validOn(55) && !FanHeatRule.validOn(45), "Only named levels");
        require(FanHeatRule.below(60) == 50 && FanHeatRule.below(50) == 45 && FanHeatRule.below(70) == 60, "The next level below");
        n += 4;
        // Hot from 60 °C, back at 50 °C: no flicking around one value.
        boolean hot = false;
        int[] readings = {400, 590, 600, 560, 520, 501, 500, 550, 599, 600};
        boolean[] expected = {false, false, true, true, true, true, false, false, false, true};
        for (int i = 0; i < readings.length; i++) {
            hot = FanHeatRule.nextHot(hot, readings[i], 60, 50);
            require(hot == expected[i], "Reading " + readings[i] + " gives " + expected[i]);
            n++;
        }
        require(FanHeatRule.nextHot(true, CpuTemperature.UNKNOWN, 60, 50) && !FanHeatRule.nextHot(false, CpuTemperature.UNKNOWN, 60, 50),
                "An unknown reading keeps the state");
        // A starting app spikes one core: the half-minute average keeps it from switching the fan.
        FanHeatRule.Average average = new FanHeatRule.Average();
        int smoothed = 0;
        for (int reading : new int[]{453, 457, 453, 570, 563, 477}) smoothed = average.add(reading);
        require(smoothed == 496 && !FanHeatRule.nextHot(false, smoothed, 50, 45), "A launch spike alone isn't hot: " + smoothed);
        for (int i = 0; i < 6; i++) smoothed = average.add(610);
        require(smoothed == 610 && FanHeatRule.nextHot(false, smoothed, 60, 50), "Staying hot is");
        require(average.add(CpuTemperature.UNKNOWN) == 610, "An unknown reading isn't averaged in");
        average.clear();
        require(average.add(CpuTemperature.UNKNOWN) == CpuTemperature.UNKNOWN, "Nothing known after clearing");
        n += 4;
        require(!FanHeatRule.nextHot(true, 900, 0, 0), "Off: never hot");
        n += 2;
        require("Hot (60 °C)".equals(FanHeatRule.label(60, false)) && "Hot (140 °F)".equals(FanHeatRule.label(60, true)),
                "Named levels in either unit");
        require("122 °F".equals(FanHeatRule.degrees(50, true)) && "158 °F".equals(FanHeatRule.degrees(70, true))
                && "113 °F".equals(FanHeatRule.degrees(45, true)), "Exact Fahrenheit conversions");
        require("41 °C".equals(FanHeatRule.reading(406, false)) && "105 °F".equals(FanHeatRule.reading(406, true)),
                "The processor's reading in either unit");
        n += 3;
        return n;
    }

    // ----- The CPU temperature reader -----

    private static int cpuTemperature() {
        int n = 0;
        require(CpuTemperature.tenths("40600") == 406 && CpuTemperature.tenths("40600\n") == 406, "Millidegrees");
        require(CpuTemperature.tenths("41") == 410, "Whole degrees on a kernel that reports them");
        require(CpuTemperature.tenths("-40960") == CpuTemperature.UNKNOWN, "The Pod's missing skin sensor is no reading");
        require(CpuTemperature.tenths("200000") == CpuTemperature.UNKNOWN && CpuTemperature.tenths("x") == CpuTemperature.UNKNOWN
                && CpuTemperature.tenths(null) == CpuTemperature.UNKNOWN, "Out of range or unreadable");
        n += 4;
        for (String type : new String[]{"cpu-1-4-usr", "cpuss-0-usr", "cpu-0-0-step", "CPU0"}) {
            require(CpuTemperature.cpuType(type), "CPU zone: " + type);
            n++;
        }
        for (String type : new String[]{"gpuss-0-step", "msm-skin-therm-usr", "thermal-cpufreq-0", "battery", "", null}) {
            require(!CpuTemperature.cpuType(type), "Not a CPU zone: " + type);
            n++;
        }
        int now = CpuTemperature.read();  // This emulator: a reading or none, never a crash or a nonsense value
        require(now == CpuTemperature.UNKNOWN || now > -400 && now < 1500, "The reader's own result is a temperature or none");
        n++;
        return n;
    }

    // ----- Stored, backed up, searchable, in All settings -----

    private static int storage(Context app) throws Exception {
        int n = 0;
        require(FanHeatRule.save(app, 0, 0) && FanHeatRule.on(app) == 0 && FanHeatRule.cool(app) == 0, "Off by default");
        require(FanHeatRule.save(app, 60, 50) && FanHeatRule.on(app) == 60 && FanHeatRule.cool(app) == 50, "Hot, back at Warm");
        require(FanHeatRule.save(app, 50, 50) && FanHeatRule.on(app) == 50 && FanHeatRule.cool(app) == 45,
                "A back level that isn't below becomes the next level below");
        require(!FanHeatRule.save(app, 52, 45) && FanHeatRule.on(app) == 50, "An unnamed level isn't saved");
        n += 4;
        app.getSharedPreferences(FanHeatRule.STORE, Context.MODE_PRIVATE).edit().putInt(FanHeatRule.ON, 65).commit();
        require(FanHeatRule.on(app) == 0, "A stored value that isn't a level reads as off");
        n++;
        FanHeatRule.save(app, 70, 60);
        String exported = new String(SettingsBackup.encode(SettingsBackup.capture(app)), StandardCharsets.UTF_8);
        // Keys are "store/key" (the JSON writes the slash as \/).
        require(exported.contains("fan_heat_on\": 70") && exported.contains("fan_heat_cool\": 60"), "Backups include the heat rule");
        n++;
        for (String query : new String[]{"fan hot", "temperature", "overheat", "fan heat"}) {
            List<SettingsSearch.Entry> found = SettingsSearch.search(query);
            require(found.stream().anyMatch(e -> "Fan when the Pod is hot".equals(e.title())), "Search finds the heat rule: " + query);
            n++;
        }
        AllSettingsCatalog.Row row = AllSettingsCatalog.rows().stream()
                .filter(r -> "Fan when the Pod is hot".equals(r.name())).findFirst().orElse(null);
        require(row != null && row.description() != null && row.description().contains("processor temperature"),
                "All settings row and description");
        require(row.current(app).startsWith("Very hot (") && row.changed(app), "All settings shows the level as changed");
        FanHeatRule.save(app, 0, 0);
        require("Off".equals(row.current(app)) && !row.changed(app), "All settings default: Off");
        n += 3;
        return n;
    }

    // ----- The rows in Manage rules -----

    private static int page(Instrumentation test, Context app, File folder) throws Exception {
        int n = 0;
        FanHeatRule.save(app, 60, 50);
        Activity activity = test.startActivitySync(new Intent(app, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            test.waitForIdleSync();
            AtomicReference<LinearLayout> holder = new AtomicReference<>();
            AtomicReference<Throwable> failure = new AtomicReference<>();
            // The rows show only on a Pod with a fan (this emulator has none), so they are built directly here.
            test.runOnMainSync(() -> {
                try {
                    LinearLayout fields = new LinearLayout(activity);
                    fields.setOrientation(LinearLayout.VERTICAL);
                    java.lang.reflect.Method heat = PerAppAutomationsActivity.class.getDeclaredMethod("heatRule", LinearLayout.class);
                    heat.setAccessible(true);
                    heat.invoke(activity, fields);
                    holder.set(fields);
                } catch (Throwable t) { failure.set(t); }
            });
            if (failure.get() != null) throw new AssertionError("Building the rows: " + failure.get());
            LinearLayout fields = holder.get();
            SystemClock.sleep(600);  // The temperature read (no helper here: the line stays without it)
            test.runOnMainSync(() -> {
                try {
                    View rule = fields.findViewWithTag("fan-heat-rule"), cool = fields.findViewWithTag("fan-heat-cool");
                    TextView detail = fields.findViewWithTag("fan-heat-detail");
                    require(rule != null && cool != null && detail != null, "Heading, back level and explanation");
                    require(cool.getVisibility() == View.VISIBLE, "The back level shows while the rule is on");
                    require(plain(detail).startsWith(PerAppAutomationsActivity.HEAT_DETAIL), "Explanation");
                } catch (Throwable t) { failure.set(t); }
            });
            if (failure.get() != null) throw new AssertionError(failure.get().getMessage());
            n += 3;
            save(test, activity, fields, folder, "heat-rule");
        } finally { activity.finish(); }
        return n;
    }

    private static void save(Instrumentation test, Activity activity, LinearLayout fields, File folder, String name) throws Exception {
        AtomicReference<Bitmap> image = new AtomicReference<>();
        test.runOnMainSync(() -> {
            int width = (int) (420 * activity.getResources().getDisplayMetrics().density);
            fields.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            fields.layout(0, 0, fields.getMeasuredWidth(), fields.getMeasuredHeight());
            Bitmap bitmap = Bitmap.createBitmap(Math.max(1, fields.getWidth()), Math.max(1, fields.getHeight()), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(Color.rgb(20, 24, 29));
            fields.draw(canvas);
            image.set(bitmap);
        });
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            image.get().compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private static String plain(TextView view) { return view.getText().toString().replace(' ', ' '); }

    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
