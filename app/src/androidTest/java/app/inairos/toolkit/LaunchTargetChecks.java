package app.inairos.toolkit;

import android.app.Activity;
import android.app.Dialog;
import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Build 670, emulator only (run from LauncherAppPickerInstrumentation): the Apps / Activities /
 * Shortcuts picker, the background-start prompt, and the app-side permission records. Nothing
 * privileged is started; no helper is connected, so the Shortcuts tab shows its offline text.
 */
final class LaunchTargetChecks {
    private final Instrumentation instrumentation;
    private final Activity activity;
    private int checks;

    private LaunchTargetChecks(Instrumentation instrumentation, Activity activity) {
        this.instrumentation = instrumentation;
        this.activity = activity;
    }

    static int run(Instrumentation instrumentation, Activity activity) throws Throwable {
        LaunchTargetChecks c = new LaunchTargetChecks(instrumentation, activity);
        c.picker();
        c.prompt();
        c.permissions();
        return c.checks;
    }

    private void check(boolean value, String label) {
        checks++;
        if (!value) throw new AssertionError(label);
    }

    private void onMain(ThrowingRunnable body) throws Throwable {
        Throwable[] failure = {null};
        instrumentation.runOnMainSync(() -> {
            try { body.run(); } catch (Throwable error) { failure[0] = error; }
        });
        if (failure[0] != null) throw failure[0];
    }

    interface ThrowingRunnable { void run() throws Throwable; }

    // ----- Picker -----

    private void picker() throws Throwable {
        List<String> chosen = new ArrayList<>();
        Dialog[] dialog = new Dialog[1];
        onMain(() -> dialog[0] = LaunchTargetPicker.show(activity, "Choose what opens in Single-window",
                "app.inairos.toolkit", chosen::add));
        instrumentation.waitForIdleSync();
        try {
            onMain(() -> {
                View root = dialog[0].getWindow().getDecorView();
                check(findText(root, "Apps") != null && findText(root, "Activities") != null
                        && findText(root, "Shortcuts") != null, "Three tabs");
                check(findText(root, "Apps").isSelected(), "A bare package opens on the Apps tab");
                check(findDescription(root, "INAIR OS Toolkit, selected") != null, "Saved app is selected");
                check(findButton(root, "Cancel") != null
                        && findButton(root, "Cancel").getHeight() >= PodUi.dp(activity, 48), "Cancel target");
                save(root, "launch-picker-apps-670.png");
                findText(root, "Activities").performClick();
            });
            // Activities load off the main thread.
            long deadline = SystemClock.uptimeMillis() + 30_000L;
            boolean loaded = false;
            while (SystemClock.uptimeMillis() < deadline && !loaded) {
                SystemClock.sleep(200L);
                instrumentation.waitForIdleSync();
                boolean[] state = {false};
                instrumentation.runOnMainSync(() -> state[0] = findText(
                        dialog[0].getWindow().getDecorView(), "Loading activities…") == null);
                loaded = state[0];
            }
            check(loaded, "Activities finished loading");
            String[] firstApp = {null};
            onMain(() -> {
                View root = dialog[0].getWindow().getDecorView();
                check(findText(root, "Activities").isSelected(), "Activities tab selected");
                TextView count = findTextStartingWith(root, null, " activities in ");
                check(count != null, "Activity count line");
                View group = firstGroupRow(root);
                check(group != null, "Activities are grouped under apps");
                firstApp[0] = String.valueOf(group.getContentDescription());
                save(root, "launch-picker-activities-670.png");
                group.performClick();
            });
            instrumentation.waitForIdleSync();
            onMain(() -> {
                View root = dialog[0].getWindow().getDecorView();
                View item = firstItemRow(root);
                check(item != null, "Expanding an app shows its activities");
                item.performClick();
            });
            instrumentation.waitForIdleSync();
            check(chosen.size() == 1, "One activity chosen");
            LaunchTarget activityTarget = LaunchTarget.parse(chosen.get(0));
            check(activityTarget != null && activityTarget.kind == LaunchTarget.Kind.ACTIVITY,
                    "Activity row returns an activity target: " + chosen.get(0));
            ActivityInfo info = activity.getPackageManager().getActivityInfo(
                    new ComponentName(activityTarget.packageName, activityTarget.name), 0);
            check(info.exported && info.permission == null && info.isEnabled()
                    && !"app.inairos.toolkit".equals(activityTarget.packageName),
                    "Only exported, permission-free activities of other apps are offered");

            // Reopen on that activity: Activities tab, its app expanded, the row selected; search is flat.
            chosen.clear();
            onMain(() -> dialog[0] = LaunchTargetPicker.show(activity, "Choose what opens in Multi-window",
                    activityTarget.encode(), chosen::add));
            deadline = SystemClock.uptimeMillis() + 30_000L;
            loaded = false;
            while (SystemClock.uptimeMillis() < deadline && !loaded) {
                SystemClock.sleep(200L);
                instrumentation.waitForIdleSync();
                boolean[] state = {false};
                instrumentation.runOnMainSync(() -> state[0] = findText(
                        dialog[0].getWindow().getDecorView(), "Loading activities…") == null);
                loaded = state[0];
            }
            check(loaded, "Activities loaded again");
            onMain(() -> {
                View root = dialog[0].getWindow().getDecorView();
                check(findText(root, "Activities").isSelected(), "An activity opens on the Activities tab");
                check(findDescriptionEnding(root, ", selected") != null, "Saved activity is selected");
                EditText search = findEdit(root);
                check(search != null && "Search activities or apps...".contentEquals(search.getHint()),
                        "Activities search hint");
                search.setText("zzzzzz-no-match");
                check(findText(root, "Nothing starts with that search.") != null, "Flat search empty state");
                findText(root, "Shortcuts").performClick();
            });
            instrumentation.waitForIdleSync();
            // No helper is connected here, so the list reply arrives as unavailable.
            deadline = SystemClock.uptimeMillis() + 5_000L;
            boolean offline = false;
            while (SystemClock.uptimeMillis() < deadline && !offline) {
                SystemClock.sleep(100L);
                instrumentation.waitForIdleSync();
                boolean[] state = {false};
                instrumentation.runOnMainSync(() -> state[0] = findText(dialog[0].getWindow().getDecorView(),
                        "Connect Shizuku or root in Toolkit to list app shortcuts.") != null);
                offline = state[0];
            }
            check(offline, "Shortcuts tab explains it needs Shizuku or root");
            onMain(() -> {
                View root = dialog[0].getWindow().getDecorView();
                EditText search = findEdit(root);
                check(search != null && search.getText().length() == 0
                        && "Search shortcuts or apps...".contentEquals(search.getHint()),
                        "Switching tabs clears the search");
                save(root, "launch-picker-shortcuts-670.png");
                findButton(root, "Cancel").performClick();
                check(!dialog[0].isShowing() && chosen.isEmpty(), "Cancel changes nothing");
            });
        } finally {
            instrumentation.runOnMainSync(() -> { if (dialog[0] != null && dialog[0].isShowing()) dialog[0].dismiss(); });
        }
    }

    // ----- Prompt -----

    private void prompt() throws Throwable {
        onMain(() -> {
            DisplayModePanel renderer = new DisplayModePanel(activity, null);
            try {
                for (int[] size : new int[][]{{1732, 1504}, {866, 752}, {3840, 2160}, {1920, 1080}}) {
                    {
                        List<String> answers = new ArrayList<>();
                        BackgroundStartPrompt prompt = new BackgroundStartPrompt(activity,
                                "A deliberately long synthetic application name for wrapping",
                                "app.inairos.toolkit", answers::add, renderer);
                        try {
                            Bitmap bitmap = Bitmap.createBitmap(size[0], size[1], Bitmap.Config.ARGB_8888);
                            prompt.drawPopup(new Canvas(bitmap), size[0], size[1]);
                            if (size[0] == 1732) save(bitmap, "background-start-prompt-670.png");
                            bitmap.recycle();
                            float scale = field(prompt, "scale"), left = field(prompt, "left"), top = field(prompt, "top");
                            RectF card = (RectF) raw(prompt, "card");
                            RectF[] boxes = (RectF[]) raw(prompt, "boxes");
                            check(left >= 0 && top >= 0 && left + card.width() * scale <= size[0] + 1
                                    && top + card.height() * scale <= size[1] + 1,
                                    "Card fits " + size[0] + "x" + size[1]);
                            for (RectF box : boxes)
                                check(card.contains(box) && box.width() >= 150 && box.height() >= 48,
                                        "Buttons inside the card and large enough");
                            String[] expected = {BackgroundStartPrompt.ONCE, BackgroundStartPrompt.ALWAYS,
                                    BackgroundStartPrompt.DENY};
                            for (int i = 0; i < boxes.length; i++) {
                                tap(prompt, size, left + boxes[i].centerX() * scale, top + boxes[i].centerY() * scale);
                                check(answers.size() == i + 1 && expected[i].equals(answers.get(i)),
                                        "Button " + i + " answers " + expected[i]);
                            }
                            // The card body and a press that slides off a button answer nothing.
                            tap(prompt, size, left + card.centerX() * scale, top + 60 * scale);
                            check(answers.size() == 3, "Card body answers nothing");
                            long t = SystemClock.uptimeMillis();
                            float bx = left + boxes[0].centerX() * scale, by = top + boxes[0].centerY() * scale;
                            send(prompt, size, MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, bx, by, 0));
                            send(prompt, size, MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_UP,
                                    left + boxes[2].centerX() * scale, by, 0));
                            check(answers.size() == 3, "Press and release on different buttons answers nothing");
                            check(prompt.containsPointer(left + 10, top + 10, size[0], size[1])
                                    && !prompt.containsPointer(1, 1, size[0], size[1]) == (left > 2 || top > 2),
                                    "Pointer containment follows the card");
                        } finally {
                            prompt.release();
                        }
                    }
                }
            } finally {
                renderer.destroy();
            }
        });
    }

    private void tap(BackgroundStartPrompt prompt, int[] size, float x, float y) {
        long t = SystemClock.uptimeMillis();
        send(prompt, size, MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0));
        send(prompt, size, MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, x, y, 0));
    }

    private static void send(BackgroundStartPrompt prompt, int[] size, MotionEvent event) {
        try { prompt.pointer(event, size[0], size[1]); } finally { event.recycle(); }
    }

    // ----- Permission records -----

    private void permissions() throws Throwable {
        String pkg = "app.inairos.toolkit";
        LaunchPermissions.forget(activity, pkg);
        check(!LaunchPermissions.alwaysAllowed(activity, pkg), "Not remembered by default");
        LaunchPermissions.rememberAlways(activity, pkg);
        check(LaunchPermissions.alwaysAllowed(activity, pkg)
                && LaunchPermissions.alwaysAllowedPackages(activity).contains(pkg), "Remembered with its install");
        // A different install of the same package (other first-install time) is asked again.
        activity.getSharedPreferences("launch_permissions", 0).edit()
                .putStringSet("always_allow", java.util.Set.of(pkg + "\u001f1")).commit();
        check(!LaunchPermissions.alwaysAllowed(activity, pkg), "A reinstall is not remembered");
        check(!LaunchPermissions.alwaysAllowedPackages(activity).contains(pkg)
                && activity.getSharedPreferences("launch_permissions", 0)
                .getStringSet("always_allow", java.util.Set.of()).isEmpty(), "Stale entries are pruned");
        activity.getSharedPreferences("launch_permissions", 0).edit()
                .putStringSet("always_allow", java.util.Set.of("com.example.not.installed\u001f5")).commit();
        check(LaunchPermissions.alwaysAllowedPackages(activity).isEmpty(), "Uninstalled apps are forgotten");
        check(LaunchPermissions.markPending(activity, "com.example.app")
                && LaunchPermissions.pending(activity).contains("com.example.app"), "Pending recorded");
        check(LaunchPermissions.markPending(activity, "com.example.app"), "Recording twice is fine");
        check(!LaunchPermissions.markPending(activity, "not a package"), "Invalid package refused");
        check(LaunchPermissions.clearPending(activity, "com.example.app")
                && !LaunchPermissions.pending(activity).contains("com.example.app"), "Pending cleared");
        check(LaunchPermissions.clearPending(activity, "com.example.app"), "Clearing twice is fine");
        check(LaunchTargetRunner.awaitIdle(50L), "No launch holds an exemption: teardown doesn't wait");
        // The helper's journal callback refuses anyone but the connected helper.
        LaunchPermissions.markPending(activity, "com.example.app");
        Object bridge = PrivilegeBridge.get(activity);
        java.lang.reflect.Field field = PrivilegeBridge.class.getDeclaredField("gestureCallback");
        field.setAccessible(true);
        IGestureEventCallback callback = (IGestureEventCallback) field.get(bridge);
        check(!callback.onBackgroundStartExemption(new android.os.Binder(), "com.example.app", false)
                && LaunchPermissions.pending(activity).contains("com.example.app"),
                "A caller that isn't the connected helper can't clear the record");
        check(!callback.onBackgroundStartExemption(new android.os.Binder(), "com.example.other", true)
                && !LaunchPermissions.pending(activity).contains("com.example.other"),
                "A caller that isn't the connected helper can't write a record");
        activity.getSharedPreferences("launch_permissions", 0).edit().clear().commit();
    }

    // ----- Helpers -----

    private void save(View view, String name) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(Math.max(1, view.getWidth()), Math.max(1, view.getHeight()),
                Bitmap.Config.ARGB_8888);
        try {
            view.draw(new Canvas(bitmap));
            save(bitmap, name);
        } finally { bitmap.recycle(); }
    }

    private void save(Bitmap bitmap, String name) throws Exception {
        File output = new File(activity.getExternalFilesDir(null), name);
        try (FileOutputStream stream = new FileOutputStream(output)) {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream), "Render saved " + name);
        }
    }

    private static float field(Object target, String name) throws Exception {
        return ((Number) raw(target, name)).floatValue();
    }

    private static Object raw(Object target, String name) throws Exception {
        java.lang.reflect.Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static TextView findText(View view, String label) {
        if (view instanceof TextView text && !(view instanceof EditText) && label.contentEquals(text.getText()))
            return text;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            TextView found = findText(group.getChildAt(i), label);
            if (found != null) return found;
        }
        return null;
    }

    private static TextView findTextStartingWith(View view, String start, String contains) {
        if (view instanceof TextView text && !(view instanceof EditText)
                && text.getText().toString().contains(contains)) return text;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            TextView found = findTextStartingWith(group.getChildAt(i), start, contains);
            if (found != null) return found;
        }
        return null;
    }

    private static Button findButton(View view, String label) {
        if (view instanceof Button button && label.contentEquals(button.getText())) return button;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            Button found = findButton(group.getChildAt(i), label);
            if (found != null) return found;
        }
        return null;
    }

    private static EditText findEdit(View view) {
        if (view instanceof EditText edit) return edit;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            EditText found = findEdit(group.getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    private static View findDescription(View view, String description) {
        if (view.getContentDescription() != null && description.contentEquals(view.getContentDescription()))
            return view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View found = findDescription(group.getChildAt(i), description);
            if (found != null) return found;
        }
        return null;
    }

    private static View findDescriptionEnding(View view, String ending) {
        if (view.getContentDescription() != null && view.getContentDescription().toString().endsWith(ending))
            return view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View found = findDescriptionEnding(group.getChildAt(i), ending);
            if (found != null) return found;
        }
        return null;
    }

    /** App group headers describe themselves as "<App>, <n> items". */
    private static View firstGroupRow(View view) {
        if (view.isClickable() && view.getContentDescription() != null
                && view.getContentDescription().toString().endsWith(" items")) return view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View found = firstGroupRow(group.getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    private static View firstItemRow(View view) {
        if (view.isClickable() && view.getContentDescription() != null
                && view.getContentDescription().toString().endsWith(", choose")) return view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View found = firstItemRow(group.getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }
}
