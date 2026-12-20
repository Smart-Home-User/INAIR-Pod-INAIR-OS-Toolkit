package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Choosing another app
 * in an open automation is a change (Discard and Save in the top bar; Discard goes back, Save moves the automation);
 * an app with its own automation asks first; the Unsaved changes prompt has Save (blue, far right), Keep editing, and
 * Discard changes (red, far left).
 */
final class Save969Fixture {
    private static final String FROM = "com.android.settings", TO = "com.android.chrome", OTHER = "com.android.vending";
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Save969Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Save969Fixture f = new Save969Fixture(inst);
        Context context = f.context;
        Map<String, PerAppAutomationSettings.Rule> before = PerAppAutomationSettings.load(context);
        SharedPreferences store = context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
        Map<String, Set<String>> kept = new HashMap<>();
        for (String key : List.of(PerAppAutomationSettings.TURNED_OFF, PerAppAutomationSettings.LAST_TRIGGERED,
                AutomationNames.APP_NAMES)) kept.put(key, store.getStringSet(key, null));
        try {
            for (String pkg : List.of(FROM, TO, OTHER))
                PerAppAutomationSettings.save(context, pkg, before.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT),
                        PerAppAutomationSettings.DEFAULT);
            PerAppAutomationSettings.Rule rule = PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER);
            f.check(PerAppAutomationSettings.save(context, FROM, PerAppAutomationSettings.DEFAULT, rule)
                    && AutomationNames.set(context, FROM, "Moving rule")
                    && PerAppAutomationSettings.setTurnedOff(context, FROM, true), "Seed the automation to move");
            f.moveAndDiscard();
            f.moveAndSave(rule);
            f.promptSave(rule);
            f.replaceAsks();
        } finally {
            Map<String, PerAppAutomationSettings.Rule> now = PerAppAutomationSettings.load(context);
            for (String pkg : List.of(FROM, TO, OTHER))
                PerAppAutomationSettings.save(context, pkg, now.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT),
                        before.getOrDefault(pkg, PerAppAutomationSettings.DEFAULT));
            SharedPreferences.Editor edit = store.edit();
            kept.forEach(edit::putStringSet);  // a null set removes the key
            edit.commit();
        }
        return f.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private Activity open(String pkg) {
        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        return page;
    }

    private void close(Activity page) {
        inst.runOnMainSync(page::finish);
        inst.waitForIdleSync();
    }

    private void moveAndDiscard() {
        Activity page = open(FROM);
        try {
            View decor = page.getWindow().getDecorView();
            check(!headerShown(decor, "automation-header-save"), "No Save before a change");
            retarget(page, TO);
            check(headerShown(decor, "automation-header-save") && headerShown(decor, "automation-header-discard"),
                    "969: choosing another app shows Discard and Save in the top bar");
            check(TO.equals(field(page, "selectedPackage")) && FROM.equals(field(page, "savedPackage")),
                    "The draft follows the new app; the saved one is kept");
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-header-discard").performClick());
            inst.waitForIdleSync();
            check(FROM.equals(field(page, "selectedPackage")) && !headerShown(decor, "automation-header-save"),
                    "969: Discard goes back to the app it is saved for");
        } finally {
            close(page);
        }
    }

    private void moveAndSave(PerAppAutomationSettings.Rule rule) throws Exception {
        Activity page = open(FROM);
        try {
            View decor = page.getWindow().getDecorView();
            retarget(page, TO);
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-header-save").performClick());
            awaitSaved(page);
            Map<String, PerAppAutomationSettings.Rule> now = PerAppAutomationSettings.load(context);
            check(rule.equals(now.get(TO)) && !now.getOrDefault(FROM, PerAppAutomationSettings.DEFAULT).configured(),
                    "969: Save moves the automation to the new app");
            check("Moving rule".equals(AutomationNames.get(context, TO)) && AutomationNames.get(context, FROM).isEmpty(),
                    "Its name moves with it");
            check(PerAppAutomationSettings.turnedOff(context).contains(TO)
                    && !PerAppAutomationSettings.turnedOff(context).contains(FROM), "Turned off stays off where it went");
        } finally {
            close(page);
        }
        // Back where it started for the next check.
        PerAppAutomationSettings.save(context, TO, rule, PerAppAutomationSettings.DEFAULT);
        PerAppAutomationSettings.save(context, FROM, PerAppAutomationSettings.DEFAULT, rule);
        AutomationNames.set(context, FROM, "Moving rule");
    }

    private void promptSave(PerAppAutomationSettings.Rule rule) throws Exception {
        Activity page = open(FROM);
        try {
            View decor = page.getWindow().getDecorView();
            retarget(page, TO);
            inst.runOnMainSync(page::onBackPressed);
            inst.waitForIdleSync();
            AlertDialog dialog = (AlertDialog) toolkitField(page, "discardDialog");
            check(dialog != null && dialog.isShowing(), "Back with a change asks first");
            String[] labels = new String[3];
            int[] colors = new int[2];
            inst.runOnMainSync(() -> {
                labels[0] = text(dialog.getButton(DialogInterface.BUTTON_POSITIVE));
                labels[1] = text(dialog.getButton(DialogInterface.BUTTON_NEGATIVE));
                labels[2] = text(dialog.getButton(DialogInterface.BUTTON_NEUTRAL));
                colors[0] = dialog.getButton(DialogInterface.BUTTON_NEUTRAL).getCurrentTextColor();
                Button save = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
                Button discard = dialog.getButton(DialogInterface.BUTTON_NEUTRAL);
                int[] a = new int[2], b = new int[2];
                save.getLocationOnScreen(a);
                discard.getLocationOnScreen(b);
                colors[1] = a[0] > b[0] ? 1 : 0;
            });
            check("Save".equals(labels[0]) && "Keep editing".equals(labels[1]) && "Discard changes".equals(labels[2]),
                    "969: the prompt offers Save, Keep editing and Discard changes (" + String.join(" / ", labels) + ")");
            check(colors[0] == PodUi.ERROR && colors[1] == 1, "Discard changes is red, at the other end from Save");
            save(dialog, "save-969-prompt");
            inst.runOnMainSync(() -> dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick());
            awaitSaved(page);
            check(field(page, "selectedPackage") == null && !page.isFinishing(),
                    "969: Save saves and goes back to the list (the page stays open)");
            check(rule.equals(PerAppAutomationSettings.load(context).get(TO)), "...with the automation moved");
        } finally {
            close(page);
        }
        PerAppAutomationSettings.save(context, TO, rule, PerAppAutomationSettings.DEFAULT);
        PerAppAutomationSettings.save(context, FROM, PerAppAutomationSettings.DEFAULT, rule);
    }

    private void replaceAsks() {
        PerAppAutomationSettings.Rule theirs = PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.TOP_CENTER);
        check(PerAppAutomationSettings.save(context, OTHER, PerAppAutomationSettings.DEFAULT, theirs),
                "Seed another app's automation");
        Activity page = open(FROM);
        try {
            retarget(page, OTHER);
            check(FROM.equals(field(page, "selectedPackage")),
                    "969: an app with its own automation isn't taken over at once");
            check(theirs.equals(PerAppAutomationSettings.load(context).get(OTHER)), "...and nothing is replaced yet");
        } finally {
            close(page);
        }
        PerAppAutomationSettings.save(context, OTHER, theirs, PerAppAutomationSettings.DEFAULT);
    }

    // ---- helpers ----

    private void retarget(Activity page, String pkg) {
        inst.runOnMainSync(() -> {
            try {
                java.lang.reflect.Method method = PerAppAutomationsActivity.class.getDeclaredMethod("retargetApp",
                        String.class);
                method.setAccessible(true);
                method.invoke(page, pkg);
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError(failure);
            }
        });
        inst.waitForIdleSync();
    }

    private void awaitSaved(Activity page) throws InterruptedException {
        for (int i = 0; i < 50; i++) {
            Thread.sleep(100L);
            inst.waitForIdleSync();
            if (!(boolean) field(page, "saving")) return;
        }
        throw new AssertionError("The save didn't finish");
    }

    private boolean headerShown(View decor, String tag) {
        boolean[] out = new boolean[1];
        inst.runOnMainSync(() -> {
            View view = decor.findViewWithTag(tag);
            out[0] = view != null && view.isShown();
        });
        return out[0];
    }

    private Object field(Activity page, String name) {
        Object[] out = new Object[1];
        inst.runOnMainSync(() -> {
            try {
                java.lang.reflect.Field f = PerAppAutomationsActivity.class.getDeclaredField(name);
                f.setAccessible(true);
                out[0] = f.get(page);
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError(failure);
            }
        });
        return out[0];
    }

    private Object toolkitField(Activity page, String name) {
        Object[] out = new Object[1];
        inst.runOnMainSync(() -> {
            try {
                java.lang.reflect.Field f = ToolkitActivity.class.getDeclaredField(name);
                f.setAccessible(true);
                out[0] = f.get(page);
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError(failure);
            }
        });
        return out[0];
    }

    private static String text(TextView view) {
        return view == null || view.getVisibility() != View.VISIBLE ? "" : view.getText().toString();
    }

    private void save(AlertDialog dialog, String name) {
        inst.runOnMainSync(() -> {
            View root = dialog.getWindow().getDecorView();
            if (root.getWidth() == 0) return;
            Bitmap shot = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(shot);
            canvas.drawColor(Color.BLACK);
            root.draw(canvas);
            int width = context.getResources().getDisplayMetrics().widthPixels;
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                    new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
                shot.compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (java.io.IOException ignored) {
                // the picture is only for review
            }
        });
    }
}
