package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicInteger;

/** Emulator-only checks for the shared, presentation-only battery menu. */
public final class BatteryOptimizationUiInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        Activity activity = null;
        try {
            if (!Build.MODEL.contains("sdk") && !Build.FINGERPRINT.contains("generic"))
                throw new AssertionError("Isolated emulator required");
            activity = startActivitySync(new Intent(getTargetContext(), MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            Activity page = activity;
            AtomicInteger requests = new AtomicInteger();
            AtomicInteger restores = new AtomicInteger();
            AtomicInteger appSettings = new AtomicInteger();
            AtomicInteger list = new AtomicInteger();
            AlertDialog[] dialog = new AlertDialog[1];
            runOnMainSync(() -> dialog[0] = BatteryOptimizationDialog.show(page, false, false,
                    requests::incrementAndGet, restores::incrementAndGet,
                    appSettings::incrementAndGet,
                    list::incrementAndGet));
            waitForIdleSync();
            View decor = dialog[0].getWindow().getDecorView();
            TextView status = decor.findViewWithTag("battery-dialog-status");
            if (status == null || !"Enabled".contentEquals(status.getText()))
                throw new AssertionError("Enabled status missing");
            View request = decor.findViewWithTag("battery-dialog-request");
            if (request == null) throw new AssertionError("Request action missing");
            TextView appInfo = decor.findViewWithTag("battery-dialog-app-settings");
            if (appInfo == null || !"Open INAIR OS Toolkit app info".contentEquals(appInfo.getText()))
                throw new AssertionError("Android App info route is unclear");
            Thread.sleep(300);
            File first = capture("not-exempt");
            runOnMainSync(request::performClick);
            waitForIdleSync();
            if (requests.get() != 1 || dialog[0].isShowing() || appSettings.get() != 0
                    || list.get() != 0)
                throw new AssertionError("Request callback/close contract failed");

            runOnMainSync(() -> dialog[0] = BatteryOptimizationDialog.show(page, true, true,
                    requests::incrementAndGet, restores::incrementAndGet,
                    appSettings::incrementAndGet,
                    list::incrementAndGet));
            waitForIdleSync();
            decor = dialog[0].getWindow().getDecorView();
            status = decor.findViewWithTag("battery-dialog-status");
            if (status == null || !"Disabled".contentEquals(status.getText())
                    || decor.findViewWithTag("battery-dialog-request") != null
                    || decor.findViewWithTag("battery-dialog-restore") == null)
                throw new AssertionError("Disabled state/action incorrect");
            View close = decor.findViewWithTag("battery-dialog-close");
            if (close == null) throw new AssertionError("Close button missing");
            Thread.sleep(300);
            File second = capture("exempt");
            runOnMainSync(close::performClick);
            waitForIdleSync();
            if (dialog[0].isShowing() || requests.get() != 1 || restores.get() != 0
                    || appSettings.get() != 0
                    || list.get() != 0)
                throw new AssertionError("Close invoked an action");

            runOnMainSync(() -> dialog[0] = BatteryOptimizationDialog.show(page, false, true,
                    requests::incrementAndGet, restores::incrementAndGet,
                    appSettings::incrementAndGet, list::incrementAndGet));
            waitForIdleSync();
            TextView directEnable = dialog[0].getWindow().getDecorView()
                    .findViewWithTag("battery-dialog-request");
            if (directEnable == null || !"Disable optimization".contentEquals(directEnable.getText()))
                throw new AssertionError("Direct enable action missing");
            runOnMainSync(directEnable::performClick);
            waitForIdleSync();
            if (requests.get() != 2 || dialog[0].isShowing())
                throw new AssertionError("Direct enable callback/close contract failed");

            runOnMainSync(() -> dialog[0] = BatteryOptimizationDialog.show(page, true, true,
                    requests::incrementAndGet, restores::incrementAndGet,
                    appSettings::incrementAndGet, list::incrementAndGet));
            waitForIdleSync();
            TextView directRestore = dialog[0].getWindow().getDecorView()
                    .findViewWithTag("battery-dialog-restore");
            if (directRestore == null || !"Restore optimization".contentEquals(directRestore.getText()))
                throw new AssertionError("Direct restore action missing");
            runOnMainSync(directRestore::performClick);
            waitForIdleSync();
            if (restores.get() != 1 || dialog[0].isShowing())
                throw new AssertionError("Direct restore callback/close contract failed");
            result.putString("result", "PASS: Android and direct actions, both states, close without action; "
                    + first.getAbsolutePath() + "; " + second.getAbsolutePath());
            finish(-1, result);
        } catch (Throwable failure) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(failure));
            finish(0, result);
        } finally {
            if (activity != null) {
                Activity page = activity;
                runOnMainSync(page::finish);
            }
        }
    }

    private File capture(String state) throws Exception {
        Bitmap bitmap = getUiAutomation().takeScreenshot();
        if (bitmap == null || bitmap.getWidth() < 300 || bitmap.getHeight() < 300)
            throw new AssertionError("Battery dialog screenshot missing");
        File dir = new File(getTargetContext().getExternalFilesDir(null), "ui538");
        if (!dir.isDirectory() && !dir.mkdirs())
            throw new AssertionError("Cannot create render directory");
        File output = new File(dir, state + "-" + bitmap.getWidth() + "x"
                + bitmap.getHeight() + ".png");
        try (FileOutputStream stream = new FileOutputStream(output)) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
                throw new AssertionError("Screenshot write failed");
        } finally { bitmap.recycle(); }
        return output;
    }
}
