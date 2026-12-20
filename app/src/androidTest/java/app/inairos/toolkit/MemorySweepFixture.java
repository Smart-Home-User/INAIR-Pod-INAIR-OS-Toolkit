package app.inairos.toolkit;

import android.app.Activity;
import android.app.Dialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Debug;
import android.os.SystemClock;
import android.widget.EditText;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Opens every page, the app pickers, the main search and the App Drawer, and
 * records this process's memory with each one open and after it closes. Uses nothing new in 978, so the same test
 * runs on 977 and 978 for a before/after comparison. Writes memsweep.json (kB) to the app's shared files folder and
 * returns a short summary.
 * Not a pass/fail check except that every page opens and closes; the numbers are compared by the release script.
 */
final class MemorySweepFixture {
    private static final String[] PAGES = {"MainActivity", "SettingsHubActivity", "AllSettingsActivity",
            "PerAppAutomationsActivity", "AppDrawerActivity", "BackupRestoreActivity", "BatteryBackgroundActivity",
            "ButtonRemappingActivity", "CustomGesturesActivity", "GestureModesActivity", "DrawGesturesActivity",
            "DrawSettingsActivity", "GuideActivity", "MediaControlsSettingsActivity", "PodSettingsActivity",
            "QrCardSettingsActivity", "RemoteControlsSettingsActivity", "RestrictedSettingsActivity",
            "SketchpadSettingsActivity", "UtilitiesSettingsActivity", "WallpaperSettingsActivity",
            "WidgetDeckSettingsActivity", "WindowLayoutAppsActivity", "WindowPositionAppsActivity",
            "AdbDevicesActivity", "AndroidWidgetSettingsActivity"};
    private final Instrumentation inst;
    private final Context context;
    private final StringBuilder json = new StringBuilder("{\"rows\":[");
    private int rows;

    private MemorySweepFixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static String run(Instrumentation inst) throws Exception {
        MemorySweepFixture f = new MemorySweepFixture(inst);
        if (!ControlOverlayService.isRunning()) {
            AppPreferences.setControllerRequested(f.context, false);
            AppPreferences.setControllerState(f.context, AppPreferences.ControllerState.STOPPED);
        }
        long[] start = read();
        f.row("start", start, start, start);
        for (String name : PAGES) f.page(name);
        f.picker("ChooseAppPicker");
        f.picker("LaunchAppPicker");
        f.picker("RunAutomationPicker");
        f.search();
        // Leaks: the App Drawer and Automations opened and closed four more times each.
        for (int i = 1; i <= 4; i++) f.page("AppDrawerActivity#" + i);
        for (int i = 1; i <= 4; i++) f.page("PerAppAutomationsActivity#" + i);
        long[] end = read();
        f.row("end", end, end, end);
        f.json.append("],\"versionCode\":").append(context(f).getPackageManager()
                .getPackageInfo(f.context.getPackageName(), 0).getLongVersionCode()).append('}');
        // The app isn't debuggable, so its private files can't be read from the PC: the shared files folder.
        File out = new File(f.context.getExternalFilesDir(null), "memsweep.json");
        try (FileOutputStream stream = new FileOutputStream(out)) {
            stream.write(f.json.toString().getBytes(StandardCharsets.UTF_8));
        }
        return String.format(Locale.US, "%d memory rows; start PSS %d kB, end PSS %d kB; written to %s",
                f.rows, start[0], end[0], out.getAbsolutePath());
    }

    private static Context context(MemorySweepFixture f) { return f.context; }

    /** {total PSS, native heap PSS, graphics, Java heap PSS, native heap allocated} in kB, after collecting. */
    private static long[] read() {
        for (int i = 0; i < 3; i++) {
            Runtime.getRuntime().gc();
            System.runFinalization();
            SystemClock.sleep(150);
        }
        Debug.MemoryInfo info = new Debug.MemoryInfo();
        Debug.getMemoryInfo(info);
        return new long[]{info.getTotalPss(), stat(info, "summary.native-heap"), stat(info, "summary.graphics"),
                stat(info, "summary.java-heap"), Debug.getNativeHeapAllocatedSize() / 1024};
    }

    private static long stat(Debug.MemoryInfo info, String key) {
        try {
            String value = info.getMemoryStat(key);
            return value == null ? -1 : Long.parseLong(value.trim());
        } catch (RuntimeException e) {
            return -1;
        }
    }

    private void row(String name, long[] base, long[] open, long[] closed) {
        if (rows++ > 0) json.append(',');
        json.append("{\"name\":\"").append(name).append("\",\"base\":").append(array(base))
                .append(",\"open\":").append(array(open)).append(",\"closed\":").append(array(closed)).append('}');
    }

    private static String array(long[] values) {
        StringBuilder text = new StringBuilder("[");
        for (int i = 0; i < values.length; i++) text.append(i > 0 ? "," : "").append(values[i]);
        return text.append(']').toString();
    }

    private Activity start(String name) throws Exception {
        String type = name.contains("#") ? name.substring(0, name.indexOf('#')) : name;
        Activity page = inst.startActivitySync(new Intent(context, Class.forName("app.inairos.toolkit." + type))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        return page;
    }

    private void finish(Activity page) {
        inst.runOnMainSync(page::finish);
        inst.waitForIdleSync();
        SystemClock.sleep(500);
    }

    private void stopControllerIfStarted(boolean before) {
        boolean now = ControlOverlayService.isRunning() || AppPreferences.isControllerRequested(context);
        if (!before && now) {
            ControlOverlayService.stopController(context);
            AppPreferences.setControllerState(context, AppPreferences.ControllerState.STOPPED);
            SystemClock.sleep(500);
        }
    }

    private void page(String name) throws Exception {
        boolean before = ControlOverlayService.isRunning() || AppPreferences.isControllerRequested(context);
        long[] base = read();
        Activity page = start(name);
        long[] open;
        try {
            SystemClock.sleep(1500);  // app icons and previews finish loading
            inst.waitForIdleSync();
            open = read();
        } finally {
            finish(page);
            stopControllerIfStarted(before);
        }
        row(name, base, open, read());
    }

    private void picker(String name) throws Exception {
        long[] base = read();
        Activity main = start("MainActivity");
        Dialog[] dialog = new Dialog[1];
        long[] open;
        try {
            inst.runOnMainSync(() -> dialog[0] = switch (name) {
                case "ChooseAppPicker" -> LauncherAppPicker.show(main, "Choose app", null, 0, chosen -> { });
                case "LaunchAppPicker" -> LaunchTargetPicker.show(main, "Launch app", null, chosen -> { });
                default -> AutomationPicker.show(main, "Run automation", null, 0, chosen -> { });
            });
            SystemClock.sleep(1500);
            inst.waitForIdleSync();
            open = read();
            inst.runOnMainSync(() -> { if (dialog[0] != null) dialog[0].dismiss(); });
            inst.waitForIdleSync();
        } finally {
            finish(main);
        }
        row(name, base, open, read());
    }

    private void search() throws Exception {
        long[] base = read();
        Activity main = start("MainActivity");
        long[] open;
        try {
            java.lang.reflect.Field field = MainActivity.class.getDeclaredField("settingsSearch");
            field.setAccessible(true);
            EditText search = (EditText) field.get(main);
            inst.runOnMainSync(() -> { if (search != null) search.setText("a"); });
            SystemClock.sleep(1500);
            inst.waitForIdleSync();
            open = read();
            inst.runOnMainSync(() -> { if (search != null) search.setText(""); });
        } finally {
            finish(main);
        }
        row("MainSearch", base, open, read());
    }
}
