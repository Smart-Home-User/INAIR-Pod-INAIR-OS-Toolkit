package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;

final class CredentialPrivacyChecks {
    private static void check(boolean value, String description) {
        if (!value) throw new AssertionError(description);
    }

    static void run(Instrumentation test) {
        Activity activity = test.startActivitySync(new Intent(test.getTargetContext(), OpenSourceLicensesActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AlertDialog[] dialog = new AlertDialog[1];
        ShizukuControlsView[] controls = new ShizukuControlsView[1];
        Runnable checkUi = () -> {
            ShizukuControlsView panel = new ShizukuControlsView(activity, true);
            controls[0] = panel;
            panel.setExpanded(true);
            check(panel.keyField.length() == 0 && !panel.save.isEnabled(), "A saved token never populates the editor");
            check("Replace key".contentEquals(panel.save.getText()), "Explicit replacement action");
            panel.keyField.setText("  ");
            check(!panel.save.isEnabled(), "Empty replacement cannot clear the key");
            panel.keyField.setText("synthetic-replacement");
            check(panel.save.isEnabled(), "Valid replacement available");
            dialog[0] = new AlertDialog.Builder(activity).setView(panel).create();
            Window window = dialog[0].getWindow();
            panel.secret.protectWith(window);
            dialog[0].show();
            boolean secureOutput = (window.getWindowManager().getDefaultDisplay().getFlags() & Display.FLAG_SECURE) != 0;
            panel.secret.setShown(true);
            check((panel.keyField.getTransformationMethod() == null) == secureOutput, "Reveal only on secure output");
            CredentialDisplay second = new CredentialDisplay();
            check(second.protect(window) == secureOutput, "Secure output policy agrees");
            panel.keySaved(true);
            check(panel.keyField.length() == 0 && !panel.save.isEnabled(), "Draft discarded after saving");
            if (secureOutput) check((window.getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0,
                    "Another sensitive view keeps the window protected");
            second.release();
            panel.secret.protectWith(null);
            panel.keyField.setText("synthetic-hidden");
            panel.secret.setShown(true);
            check(panel.keyField.getTransformationMethod() == CredentialDisplay.MASK, "Unavailable output stays masked");
            StringBuilder digits = new StringBuilder("123");
            CharSequence masked = CredentialDisplay.MASK.getTransformation(digits, panel.keyField);
            digits.append("456");
            check("\u2022\u2022\u2022\u2022\u2022\u2022".contentEquals(masked) && masked.charAt(5) == '\u2022', "Digits remain masked as the text changes");
            panel.keySaved(false);
            check(panel.expanded() && panel.keyField.length() == 0, "Clearing returns to empty setup");
        };
        try {
            runUi(test, checkUi);
            // Let the last protected frame be replaced. Keep the dialog open for the assertion.
            android.os.SystemClock.sleep(220);
            runUi(test, () -> check((dialog[0].getWindow().getAttributes().flags
                    & WindowManager.LayoutParams.FLAG_SECURE) == 0, "Ordinary captures resume"));
            runUi(test, () -> verifyQrPreview(activity));
            verifyScreenCapture(test, activity);
        } finally {
            runUi(test, () -> {
                if (controls[0] != null) controls[0].dispose();
                if (dialog[0] != null) dialog[0].dismiss();
                activity.finish();
            });
        }
    }

    private static void verifyQrPreview(Activity activity) {
        android.content.Context isolated = new android.content.ContextWrapper(activity) {
            @Override public android.content.SharedPreferences getSharedPreferences(String name,int mode) {
                return super.getSharedPreferences("credential1059_synthetic", MODE_PRIVATE);
            }
        };
        android.content.SharedPreferences sample = isolated.getSharedPreferences("qr",0);
        android.graphics.Bitmap image = android.graphics.Bitmap.createBitmap(256,256,android.graphics.Bitmap.Config.ARGB_8888);
        try {
            sample.edit().putString("qr_type","WIFI").putString("qr_extra","WPA").commit();
            check(QrCard.savedContainsWifiPassword(isolated), "Protected Wi-Fi preview is classified before rendering");
            PodPagePreview preview = new PodPagePreview(isolated,null);
            preview.layout(0,0,256,256);
            preview.refresh();
            preview.draw(new android.graphics.Canvas(image));
            try {
                java.lang.reflect.Field cached = PodPagePreview.class.getDeclaredField("frame");
                cached.setAccessible(true);
                check(cached.get(preview) == null, "Insecure preview does not generate a credential QR bitmap");
            } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
            sample.edit().putString("qr_type","WEBSITE").commit();
            check(!QrCard.savedContainsWifiPassword(isolated), "Ordinary QR previews remain available");
        } finally { sample.edit().clear().commit(); image.recycle(); }
    }

    private static void verifyScreenCapture(Instrumentation test, Activity activity) {
        // Three real screenshots use a synthetic magenta surface, never a user token or QR payload.
        AlertDialog[] sample = new AlertDialog[1];
        android.view.View marker = new android.view.View(activity);
        CredentialDisplay capture = new CredentialDisplay();
        int[] center = new int[2];
        try {
            runUi(test, () -> {
                marker.setBackgroundColor(android.graphics.Color.MAGENTA);
                sample[0] = new AlertDialog.Builder(activity).setView(marker).create();
                sample[0].show();
                sample[0].getWindow().setLayout(220,220);
                marker.setMinimumHeight(180);
            });
            test.waitForIdleSync();
            runUi(test, () -> {
                marker.getLocationOnScreen(center);
                center[0] += marker.getWidth()/2;
                center[1] += marker.getHeight()/2;
            });
            check(awaitMarker(test, center, true), "Ordinary sample can be captured");
            boolean secureDisplay = (sample[0].getWindow().getWindowManager().getDefaultDisplay().getFlags()
                    & Display.FLAG_SECURE) != 0;
            check(secureDisplay, "Owned emulator display supports protected output");
            if (secureDisplay) {
                runUi(test, () -> check(capture.protect(sample[0].getWindow()), "Protect marker"));
                check(awaitMarker(test, center, false), "Android excludes protected sample from screenshot");
                runUi(test, capture::release);
                check(awaitMarker(test, center, true), "Captures resume after redaction commits");
            }
        } finally {
            runUi(test, () -> { capture.release(); if (sample[0] != null) sample[0].dismiss(); });
        }
    }

    private static boolean awaitMarker(Instrumentation test, int[] center, boolean expected) {
        for (int attempt=0; attempt<16; attempt++) {
            android.os.SystemClock.sleep(80);
            android.graphics.Bitmap captured = test.getUiAutomation().takeScreenshot();
            if (captured == null) continue;
            android.graphics.Bitmap bitmap = captured.getConfig() == android.graphics.Bitmap.Config.HARDWARE
                    ? captured.copy(android.graphics.Bitmap.Config.ARGB_8888, false) : captured;
            try {
                int color = bitmap.getPixel(center[0],center[1]);
                boolean shown = android.graphics.Color.red(color)>220 && android.graphics.Color.blue(color)>220
                        && android.graphics.Color.green(color)<30;
                if (shown == expected) return true;
            } finally {
                if (bitmap != captured) bitmap.recycle();
                captured.recycle();
            }
        }
        return false;
    }

    private static void runUi(Instrumentation test, Runnable action) {
        java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
        test.runOnMainSync(() -> {
            try { action.run(); } catch (Throwable problem) { failure.set(problem); }
        });
        if (failure.get() != null) throw new AssertionError(failure.get());
    }
}
