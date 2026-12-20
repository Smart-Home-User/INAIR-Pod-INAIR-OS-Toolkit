package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

/** Captures the real dialog on an isolated emulator for narrow/wide visual QA. */
public final class TouchZoneUiInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        Activity activity = null;
        try {
            if (!Build.MODEL.contains("sdk") && !Build.FINGERPRINT.contains("generic"))
                throw new AssertionError("Isolated emulator required");
            activity = startActivitySync(new Intent(getTargetContext(),
                    ButtonRemappingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            Activity page = activity;
            runOnMainSync(() -> TouchZoneDialog.show(page,
                    AppPreferences.getEdgeZoneSettings(page), ignored -> {}));
            waitForIdleSync();
            Thread.sleep(250);
            File dir = new File(getTargetContext().getExternalFilesDir(null), "ui537");
            if (!dir.isDirectory() && !dir.mkdirs())
                throw new AssertionError("Cannot create render directory");
            File linked = capture(dir, "touch-zones");
            AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
            if (root == null) throw new AssertionError("Dialog accessibility root missing");
            List<AccessibilityNodeInfo> switches = root.findAccessibilityNodeInfosByText(
                    "Same size for all edges");
            if (switches.isEmpty() || !switches.get(0).performAction(
                    AccessibilityNodeInfo.ACTION_CLICK))
                throw new AssertionError("Could not switch to independent edges");
            waitForIdleSync();
            Thread.sleep(250);
            File independent = capture(dir, "touch-zones-independent");
            result.putString("result", "PASS: linked and independent dialog renders at "
                    + linked.getAbsolutePath() + " and " + independent.getAbsolutePath());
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

    private File capture(File dir, String name) throws Exception {
        Bitmap image = getUiAutomation().takeScreenshot();
        if (image == null || image.getWidth() < 300 || image.getHeight() < 300)
            throw new AssertionError("Dialog screenshot missing");
        File output = new File(dir, name + "-" + image.getWidth()
                + "x" + image.getHeight() + ".png");
        try (FileOutputStream stream = new FileOutputStream(output)) {
            if (!image.compress(Bitmap.CompressFormat.PNG, 100, stream))
                throw new AssertionError("Dialog screenshot failed");
        } finally { image.recycle(); }
        return output;
    }
}
