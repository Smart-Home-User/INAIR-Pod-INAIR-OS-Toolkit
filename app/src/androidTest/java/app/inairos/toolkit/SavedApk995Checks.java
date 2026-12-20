package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Operates only on the owned emulator snapshot. Never opens a release or installer. */
final class SavedApk995Checks {
    private final Instrumentation runner;

    SavedApk995Checks(Instrumentation runner) { this.runner = runner; }

    void run(boolean previous) throws Exception {
        Context app = runner.getTargetContext();
        ShizukuApkStore store = new ShizukuApkStore(app.getFilesDir());
        byte[] bytes = new byte[2048];
        ShizukuReleaseClient.Release first = seed(store, "next", bytes);
        ShizukuReleaseClient.Release other = seed(store, "rikka", new byte[12]);
        PackageInfo installed = ShizukuSigners.installed(app.getPackageManager());
        Activity activity = runner.startActivitySync(new Intent(app, SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        ShizukuBuildChooser chooser = main(() -> {
            ShizukuBuildChooser view = new ShizukuBuildChooser(activity, new ShizukuBuildChooser.Host() {
                public boolean helperReady() { return false; }
                public boolean rootHelperReady() { return false; }
                public boolean shizukuSelected() { return false; }
                public PrivilegeBridge bridge() { return null; }
                public Activity activity() { return activity; }
                public void openPage(String url) { throw new AssertionError("Unexpected external page"); }
                public int maxDialogHeight() { return 800; }
            });
            field("userChose").setBoolean(view, true);
            field("selected").setInt(view, ShizukuBuildCatalog.BUILDS.indexOf(ShizukuBuildCatalog.NEXT));
            activity.setContentView(view);
            return view;
        });
        try {
            if (previous) {
                check(main(() -> chooser.findViewWithTag("shizuku-build-delete-saved") != null),
                        "Previous build has no per-build saved APK control");
                return;
            }
            await(() -> chooser.findViewWithTag("shizuku-build-delete-saved").getVisibility() == View.VISIBLE);
            main(() -> {
                TextView note = chooser.findViewWithTag("shizuku-build-saved-note");
                TextView link = chooser.findViewWithTag("shizuku-build-delete-saved");
                View references = chooser.findViewWithTag("shizuku-build-links");
                check(chooser.indexOfChild(note) == chooser.indexOfChild(references) + 1
                        && chooser.indexOfChild(link) == chooser.indexOfChild(note) + 1
                        && note.getCurrentTextColor() == PodUi.WARNING, "Yellow note directly below Release notes");
                Spanned label = (Spanned) link.getText();
                ForegroundColorSpan[] spans = label.getSpans(0, 1, ForegroundColorSpan.class);
                check(spans.length == 1 && spans[0].getForegroundColor() == PodUi.CYAN
                        && label.getSpanEnd(spans[0]) == "Click here".length()
                        && link.getCurrentTextColor() == PodUi.WARNING && link.isFocusable() && link.isEnabled(),
                        "Focusable full-line action with cyan prefix and yellow explanation");
                link.performClick();
                AlertDialog dialog = (AlertDialog) field("confirmDialog").get(chooser);
                TextView message = dialog.findViewById(android.R.id.message);
                check(dialog.isShowing() && message != null
                        && message.getText().toString().contains(ShizukuBuildCatalog.NEXT.label())
                        && message.getText().toString().contains(android.text.format.Formatter.formatFileSize(activity, bytes.length)),
                        "Confirmation identifies the build and its saved size");
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
                return null;
            });
            runner.waitForIdleSync();
            check(store.find(first) != null && store.find(other) != null, "Cancel retains both downloads");
            main(() -> {
                chooser.findViewWithTag("shizuku-build-delete-saved").performClick();
                AlertDialog dialog = (AlertDialog) field("confirmDialog").get(chooser);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                return null;
            });
            await(() -> chooser.findViewWithTag("shizuku-build-delete-saved").getVisibility() == View.GONE);
            check(store.find(first) == null && store.find(other) != null
                    && ShizukuBuildInstaller.sameInstallation(installed, ShizukuSigners.installed(app.getPackageManager())),
                    "Confirm removes exactly the selected download and preserves the installed manager");
        } finally {
            main(() -> { chooser.dispose(); activity.finish(); return null; });
        }
    }

    private <T> T main(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        runner.runOnMainSync(task);
        return task.get(5, TimeUnit.SECONDS);
    }

    private void await(Callable<Boolean> condition) throws Exception {
        long deadline = android.os.SystemClock.elapsedRealtime() + 8000;
        do {
            if (main(condition)) return;
            android.os.SystemClock.sleep(50);
        } while (android.os.SystemClock.elapsedRealtime() < deadline);
        throw new AssertionError("Timed out waiting for saved APK action");
    }

    private static Field field(String name) throws Exception {
        Field field = ShizukuBuildChooser.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static ShizukuReleaseClient.Release seed(ShizukuApkStore store, String id, byte[] bytes) throws Exception {
        ShizukuReleaseClient.Release release = new ShizukuReleaseClient.Release(id, "saved-test", "saved-test",
                "", "", "", "", "fixture.apk", "https://invalid.example/fixture.apk", bytes.length, 1, "", 0);
        Files.write(store.stagedFile().toPath(), bytes);
        store.publish(release, ShizukuSigners.hex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        return release;
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
