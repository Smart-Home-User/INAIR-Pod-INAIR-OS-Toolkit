package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Owned-emulator page audit: opens every ordinary app page (and each Settings tab), saves a
 * screenshot of the top and of the scrolled bottom, and finishes. Run once per window size with
 * {@code -e tag p|l|w}. Read-only: it changes no settings and starts no service.
 */
public final class PageAuditInstrumentation extends Instrumentation {
    private static final Class<?>[] PAGES = {
            MainActivity.class, SettingsHubActivity.class, CustomGesturesActivity.class,
            GestureModesActivity.class, GuideActivity.class, ButtonRemappingActivity.class,
            WidgetDeckSettingsActivity.class, AndroidWidgetSettingsActivity.class,
            QrCardSettingsActivity.class, UtilitiesSettingsActivity.class,
            SketchpadSettingsActivity.class, MediaControlsSettingsActivity.class,
            WindowLayoutAppsActivity.class, Ai3dAppsActivity.class, BatteryBackgroundActivity.class,
            BackupRestoreActivity.class, UpdateActivity.class, TvRemoteSetupActivity.class,
            AdbDevicesActivity.class, AllSettingsActivity.class, AppDrawerActivity.class,
            BluetoothMouseSettingsActivity.class, CameraSettingsActivity.class, DrawGesturesActivity.class,
            DrawSettingsActivity.class, PodSettingsActivity.class, RemoteControlsSettingsActivity.class,
            RestrictedSettingsActivity.class, ShizukuIntentsActivity.class, WallpaperSettingsActivity.class,
            WindowPositionAppsActivity.class,
    };
    private String tag = "x";
    // Optional: -e only <page simple name> limits the run; -e focus <view tag> adds a shot
    // scrolled to that view (e.g. one Settings card).
    private String only, focus;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        if (args != null && args.getString("tag") != null) tag = args.getString("tag");
        if (args != null) { only = args.getString("only"); focus = args.getString("focus"); }
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        List<String> saved = new ArrayList<>();
        try {
            if (!Build.MODEL.contains("sdk") || !"1".equals(Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "ro.kernel.qemu")))
                throw new AssertionError("Owned emulator only");
            if (ControlOverlayService.isRunning()) throw new AssertionError("Controller must be stopped");
            File dir = new File(getTargetContext().getExternalFilesDir(null), "audit");
            dir.mkdirs();
            for (Class<?> page : PAGES) {
                if (only != null && !page.getSimpleName().equals(only)) continue;
                Activity activity = startActivitySync(new Intent(getTargetContext(), page)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                settle();
                String name = page.getSimpleName().replace("Activity", "");
                if (page == SettingsHubActivity.class) {
                    Class<?> pageEnum = Class.forName(SettingsHubActivity.class.getName() + "$Page");
                    Method select = SettingsHubActivity.class.getDeclaredMethod("selectPage", pageEnum);
                    select.setAccessible(true);
                    for (Object tab : pageEnum.getEnumConstants()) {
                        runOnMainSync(() -> { try { select.invoke(activity, tab); } catch (Exception e) { throw new RuntimeException(e); } });
                        settle();
                        capture(activity, dir, name + "-" + tab, saved);
                    }
                } else {
                    capture(activity, dir, name, saved);
                }
                runOnMainSync(activity::finish);
                waitForIdleSync();
            }
            result.putString("result", "PASS: " + saved.size() + " screenshots " + String.join(",", saved));
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(error));
            finish(0, result);
        }
    }

    private void settle() {
        waitForIdleSync();
        SystemClock.sleep(900);
        waitForIdleSync();
    }

    /** Top of the page, then (when it scrolls) the bottom of its main vertical scroller. */
    private void capture(Activity activity, File dir, String name, List<String> saved) throws Exception {
        shot(dir, tag + "-" + name + "-top", saved);
        View[] scroller = {null};
        runOnMainSync(() -> scroller[0] = largestScroller(activity.getWindow().getDecorView()));
        if (scroller[0] != null) {
            runOnMainSync(() -> scroller[0].scrollBy(0, 100000));
            settle();
            shot(dir, tag + "-" + name + "-bottom", saved);
            View target = focus == null ? null
                    : activity.getWindow().getDecorView().findViewWithTag(focus);
            if (target != null && target.isShown()) {
                int[] offset = {0};
                runOnMainSync(() -> {
                    int y = 0;
                    for (View v = target; v != scroller[0] && v.getParent() instanceof View;
                            v = (View) v.getParent()) y += v.getTop();
                    offset[0] = y;
                    scroller[0].scrollTo(0, Math.max(0, y - 24));
                });
                settle();
                shot(dir, tag + "-" + name + "-focus", saved);
            }
            runOnMainSync(() -> scroller[0].scrollTo(0, 0));
        }
    }

    private void shot(File dir, String name, List<String> saved) throws Exception {
        Bitmap bitmap = getUiAutomation().takeScreenshot();
        if (bitmap == null) return;
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        bitmap.recycle();
        saved.add(name);
    }

    private static View largestScroller(View view) {
        View best = null;
        if (view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof ScrollView && view.canScrollVertically(1)) best = view;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = largestScroller(group.getChildAt(i));
                if (child != null && (best == null || child.getHeight() * child.getWidth()
                        > best.getHeight() * best.getWidth())) best = child;
            }
        }
        return best;
    }
}
