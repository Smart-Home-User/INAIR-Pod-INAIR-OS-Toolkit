package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Development aid for the settings search: opens each settings page and writes the labels
 * it shows (text, size, whether a clickable row holds it) to the app's cache as
 * settings-labels.txt. Synthetic only; changes nothing. Run through SettingsDesignInstrumentation
 * with -e dumpLabels 1 (the test manifest is at Android's instrumentation limit).
 */
final class SettingsLabelDump {
    private static final Class<?>[] PAGES = {
            MainActivity.class, SettingsHubActivity.class, ButtonRemappingActivity.class,
            CustomGesturesActivity.class, GestureModesActivity.class, GuideActivity.class,
            WidgetDeckSettingsActivity.class, CameraSettingsActivity.class,
            MediaControlsSettingsActivity.class, QrCardSettingsActivity.class,
            SketchpadSettingsActivity.class, UtilitiesSettingsActivity.class,
            BatteryBackgroundActivity.class, TvRemoteSetupActivity.class,
            AndroidWidgetSettingsActivity.class, AdbDevicesActivity.class, UpdateActivity.class,
            BackupRestoreActivity.class, WindowLayoutAppsActivity.class,
            WindowPositionAppsActivity.class, Ai3dAppsActivity.class};

    static String run(Instrumentation in) throws Exception {
        StringBuilder out = new StringBuilder();
        for (Class<?> page : PAGES) {
            Activity activity = null;
            try {
                activity = in.startActivitySync(new Intent(in.getTargetContext(), page)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                in.waitForIdleSync();
                Thread.sleep(700);
                if (activity instanceof SettingsHubActivity hub) {
                    Class<?> pageEnum = Class.forName("app.inairos.toolkit.SettingsHubActivity$Page");
                    java.lang.reflect.Method select = SettingsHubActivity.class
                            .getDeclaredMethod("selectPage", pageEnum);
                    select.setAccessible(true);
                    for (Object value : pageEnum.getEnumConstants()) {
                        in.runOnMainSync(() -> {
                            try { select.invoke(hub, value); } catch (Exception error) { throw new RuntimeException(error); }
                        });
                        in.waitForIdleSync();
                        Thread.sleep(700);
                        dump(in, out, page.getSimpleName() + "#" + value, hub);
                    }
                } else {
                    dump(in, out, page.getSimpleName(), activity);
                }
            } catch (Throwable error) {
                out.append("== ").append(page.getSimpleName()).append(" FAILED ").append(error).append('\n');
            } finally {
                if (activity != null) {
                    Activity done = activity;
                    in.runOnMainSync(done::finish);
                    in.waitForIdleSync();
                }
            }
        }
        try (FileOutputStream file = new FileOutputStream(new java.io.File(
                in.getTargetContext().getCacheDir(), "settings-labels.txt"))) {
            file.write(out.toString().getBytes(StandardCharsets.UTF_8));
        }
        return "dumped " + PAGES.length + " pages";
    }

    private static void dump(Instrumentation in, StringBuilder out, String name, Activity activity) {
        out.append("== ").append(name).append('\n');
        in.runOnMainSync(() -> walk(activity.getWindow().getDecorView(), out, 0));
    }

    private static void walk(View view, StringBuilder out, int depth) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (view instanceof TextView text && text.getText() != null && text.getText().length() > 0
                && !(view instanceof android.widget.EditText)) {
            boolean clickable = false;
            for (View v = view; v != null; v = v.getParent() instanceof View p ? p : null)
                if (v.isClickable()) { clickable = true; break; }
            out.append(String.format(java.util.Locale.US, "%5.1f %s %s | tag=%s\n",
                    text.getTextSize() / view.getResources().getDisplayMetrics().density,
                    clickable ? "C" : "-", text.getText().toString().replace('\n', ' '),
                    view.getTag()));
        }
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) walk(group.getChildAt(i), out, depth + 1);
    }
}
