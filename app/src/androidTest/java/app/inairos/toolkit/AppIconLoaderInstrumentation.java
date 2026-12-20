package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.ImageView;

/**
 * App lists show names first and fill icons from a background thread; a closed loader
 * stops changing views. Settings has a confirmed reset for the saved window distance, enabled
 * only when the saved value differs from the default. Emulator only; distance is restored.
 */
public final class AppIconLoaderInstrumentation extends Instrumentation {
    private int checks;

    private void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        Context c = getTargetContext();
        float savedDistance = AppPreferences.getPreferredWindowDistance(c);
        Activity[] page = {null};
        try {
            check(Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic"), "Isolated emulator required");
            verifyLoader(c);
            verifyDistanceReset(c, page);
            result.putString("result", "PASS: " + checks + " background icon and distance-reset checks");
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(error));
            finish(0, result);
        } finally {
            if (page[0] != null) runOnMainSync(page[0]::finish);
            AppPreferences.savePreferredWindowDistance(c, savedDistance);
        }
    }

    private void verifyLoader(Context c) throws Exception {
        AppIconLoader[] loader = {null};
        ImageView[] views = new ImageView[3];
        Drawable[] placeholder = {null};
        runOnMainSync(() -> {
            loader[0] = new AppIconLoader(c);
            for (int i = 0; i < views.length; i++) views[i] = new ImageView(c);
            loader[0].bind(views[0], c.getPackageName());
            loader[0].bind(views[1], "app.inairos.toolkit.missing.package");
            placeholder[0] = views[0].getDrawable();
        });
        check(placeholder[0] != null, "a placeholder shows before the icon loads");
        long deadline = SystemClock.uptimeMillis() + 5000;
        boolean[] done = {false};
        while (!done[0] && SystemClock.uptimeMillis() < deadline) {
            runOnMainSync(() -> done[0] = loader[0].loaded(c.getPackageName())
                    && loader[0].loaded("app.inairos.toolkit.missing.package"));
            if (!done[0]) SystemClock.sleep(50);
        }
        check(done[0], "icons load in the background");
        runOnMainSync(() -> {
            check(views[0].getDrawable() != placeholder[0] && views[0].getDrawable() != null,
                    "loaded icon replaces the placeholder");
            check(views[1].getDrawable() != null && views[1].getDrawable() != placeholder[0],
                    "a missing app falls back to the default icon");
            // A view reused for another app shows that app, never the earlier one.
            loader[0].bind(views[0], "app.inairos.toolkit.missing.package");
            check(views[0].getDrawable() == views[1].getDrawable(), "cached icon reused for rebinding");
            loader[0].close();
            loader[0].bind(views[2], "android");
            check(views[2].getDrawable() != null && !loader[0].loaded("android"), "closed loader queues no work");
        });
        SystemClock.sleep(300);
        runOnMainSync(() -> check(!loader[0].loaded("android"), "closed loader stays closed"));
    }

    private void verifyDistanceReset(Context c, Activity[] page) throws Exception {
        float other = WindowSceneControl.DEFAULT_DISTANCE + 1.5f;
        // Reset belongs to the rule in use; Disabled grays it with the slider.
        check(AppPreferences.saveWindowDistanceRule(c, other, true,
                WindowSceneControl.TIMING_EVERY_WINDOW), "fixture distance saved");
        page[0] = startActivitySync(new Intent(c, SettingsHubActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitForIdleSync();
        runOnMainSync(() -> {
            View reset = page[0].getWindow().getDecorView().findViewWithTag("settings-reset-window-distance");
            check(reset != null && reset.isEnabled(), "reset is offered when the distance differs");
            check(reset.getHeight() >= PodUi.dp(page[0], 44), "reset keeps a 44-unit target");
        });
        check(AppPreferences.savePreferredWindowDistance(c, WindowSceneControl.DEFAULT_DISTANCE), "default saved");
        runOnMainSync(() -> ((SettingsHubActivity) page[0]).refreshCurrentPage());
        waitForIdleSync();
        runOnMainSync(() -> {
            View reset = page[0].getWindow().getDecorView().findViewWithTag("settings-reset-window-distance");
            check(reset != null && !reset.isEnabled(), "reset is disabled at the default");
        });
        check(AppPreferences.saveWindowDistanceRule(c, other, false,
                WindowSceneControl.TIMING_EVERY_WINDOW), "rule off saved");
        runOnMainSync(() -> ((SettingsHubActivity) page[0]).refreshCurrentPage());
        waitForIdleSync();
        runOnMainSync(() -> {
            View reset = page[0].getWindow().getDecorView().findViewWithTag("settings-reset-window-distance");
            View slider = page[0].getWindow().getDecorView().findViewWithTag("settings-distance-slider");
            View timing = page[0].getWindow().getDecorView().findViewWithTag("settings-distance-timing");
            check(reset != null && !reset.isEnabled(), "reset is disabled while the rule is off");
            check(slider != null && !slider.isEnabled(), "slider is disabled while the rule is off");
            check(timing != null && !timing.isShown(), "timing dropdown hidden while the rule is off");
        });
    }
}
