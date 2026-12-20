package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The Draw gestures page's header ("Test gestures ›" and the gear), the Test card shown only while testing
 * with its result in colours and the strictness checklist, and the Draw settings page (radio rows). Run by
 * PopupPolishInstrumentation with "-e fixture draw865" (the test APK is at Android's limit of 100 runners). Synthetic
 * gestures in the app's Draw store, which is saved first and put back after; screenshots go to the app's cache. A test
 * drawing goes through the page's own onTest; no helper, backend or Pod.
 */
final class DrawPagesFixture {
    private final Instrumentation inst;
    private int checks;

    private DrawPagesFixture(Instrumentation inst) { this.inst = inst; }

    private void onMain(Runnable action) throws Exception {
        // Re-throw assertions on the instrumentation thread so the preference restore runs on failure.
        java.util.concurrent.FutureTask<Void> task = new java.util.concurrent.FutureTask<>(action, null);
        inst.runOnMainSync(task);
        task.get();
    }

    /** Returns the number of checks passed; throws on the first failure. */
    static int run(Instrumentation inst) throws Exception {
        DrawPagesFixture fixture = new DrawPagesFixture(inst);
        Context context = inst.getTargetContext();
        SharedPreferences draw = context.getSharedPreferences(DrawGestureStore.STORE, 0);
        Map<String, Object> saved = new HashMap<>();
        for (Map.Entry<String, ?> entry : draw.getAll().entrySet()) {
            Object value = entry.getValue();
            saved.put(entry.getKey(), value instanceof Set<?> set ? new HashSet<>(set) : value);
        }
        SharedPreferences first = context.getSharedPreferences("draw865_first_draw_prefs", Context.MODE_PRIVATE);
        if (!first.contains("complete")) {
            SharedPreferences.Editor backup = first.edit();
            for (Map.Entry<String, Object> entry : saved.entrySet())
                writeValue(backup, "value:" + entry.getKey(), entry.getValue());
            if (!backup.putBoolean("complete", true).commit()) throw new AssertionError("Save the first private Draw snapshot");
        }
        try {
            fixture.check(draw.edit().clear().commit(), "Clear the Draw store (saved first)");
            fixture.pages(context);
        } finally {
            SharedPreferences.Editor restore = draw.edit().clear();
            for (Map.Entry<String, Object> entry : saved.entrySet())
                writeValue(restore, entry.getKey(), entry.getValue());
            if (!restore.commit() || !saved.equals(draw.getAll())) throw new AssertionError("Restore the exact Draw store");
        }
        return fixture.checks;
    }

    private static void writeValue(SharedPreferences.Editor editor, String key, Object value) {
        if (value instanceof String s) editor.putString(key, s);
        else if (value instanceof Boolean b) editor.putBoolean(key, b);
        else if (value instanceof Integer i) editor.putInt(key, i);
        else if (value instanceof Long l) editor.putLong(key, l);
        else if (value instanceof Float f) editor.putFloat(key, f);
        else if (value instanceof Set<?> set) {
            Set<String> strings = new HashSet<>();
            for (Object element : set) strings.add((String) element);
            editor.putStringSet(key, strings);
        } else throw new AssertionError("Unexpected Draw preference type");
    }

    private void pages(Context context) throws Exception {
        // Pure rules first.
        check(DrawGesturesActivity.testLinkShown(true, true) && !DrawGesturesActivity.testLinkShown(false, true)
                && !DrawGesturesActivity.testLinkShown(true, false), "Test link: idle with a gesture turned on");
        check(DrawGestureStore.showsResult(DrawGestureStore.RESULT_ALWAYS, false)
                && DrawGestureStore.showsResult(DrawGestureStore.RESULT_RUNS, true)
                && !DrawGestureStore.showsResult(DrawGestureStore.RESULT_RUNS, false)
                && !DrawGestureStore.showsResult(DrawGestureStore.RESULT_OFF, true), "Result card setting");

        // Two synthetic gestures: a circle and a zigzag.
        check(DrawGestureStore.save(context, gesture(1L, "Circle", circle(0f), circle(6f), circle(-5f))),
                "Save the circle");
        check(DrawGestureStore.save(context, gesture(2L, "Zigzag", zigzag(0f), zigzag(5f), zigzag(-4f))),
                "Save the zigzag");

        Activity page = inst.startActivitySync(new Intent(context, DrawGesturesActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        checkModeHint(context, page);
        onMain(() -> {
            check(visible(page, "draw-test-link") && visible(page, "draw-settings-gear"), "Header: Test link and gear");
            check(!testCard(page).isShown(), "The bottom Test card is hidden when idle");
            check(!visible(page, "draw-strictness"), "No Strictness buttons on the Draw page");
        });
        shot(context, "draw865-idle");

        // A test: the page's own phase and onTest with a slightly rough circle.
        onMain(() -> {
            try {
                set(page, "phase", 4);  // TESTING
                invoke(page, "render", new Class[]{});
                check(testCard(page).isShown() && visible(page, "draw-test-split"),
                        "The active Test card shows its drawing area before a result");
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        inst.waitForIdleSync();
        shot(context, "draw865-test-start");  // before the first drawing: no result side yet
        onMain(() -> {
            try {
                invoke(page, "onTest", new Class[]{float[].class, float[][].class, int.class}, roughCircle(), null, 1);
            } catch (Exception e) { throw new RuntimeException(e); }
            check(!visible(page, "draw-test-link") && !visible(page, "draw-settings-gear"),
                    "Header link and gear hide while testing");
            check(visible(page, "draw-test-levels") && visible(page, "draw-test-details"), "Result: checklist and details");
            // The result beside the drawing when the card is wide enough (stacked in portrait).
            View split = page.getWindow().getDecorView().findViewWithTag("draw-test-split");
            float density = page.getResources().getDisplayMetrics().density;
            check(split instanceof CardColumns columns && (columns.wide() == CardColumns.wideAt(split.getWidth(), density)),
                    "Result in columns when wide (three across; portrait: drawing on top, checklist and scores under it)");
        });
        inst.waitForIdleSync();
        shot(context, "draw865-test-match");
        // A drawing that matches nothing: a short straight line.
        onMain(() -> {
            try {
                invoke(page, "onTest", new Class[]{float[].class, float[][].class, int.class}, line(), null, 1);
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        inst.waitForIdleSync();
        shot(context, "draw865-test-miss");
        onMain(() -> {
            try {
                invoke(page, "stopSession", new Class[]{boolean.class, String.class, String.class}, false, "test-done",
                        "Test stopped.");
            } catch (Exception e) { throw new RuntimeException(e); }
            check(visible(page, "draw-test-link") && visible(page, "draw-settings-gear"), "Header back after the test");
            check(!testCard(page).isShown() && !visible(page, "draw-test-end") && !visible(page, "draw-test-split"),
                    "Stopping the test hides the bottom Test card and its ended message");
        });
        inst.waitForIdleSync();
        shot(context, "draw865-ended");
        recordingAlerts(page, context);
        onMain(page::finish);
        inst.waitForIdleSync();

        // Draw settings: radio rows, saved at once.
        Activity settings = inst.startActivitySync(new Intent(context, DrawSettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        shot(context, "draw865-settings");
        onMain(() -> {
            View root = settings.getWindow().getDecorView();
            View normal = root.findViewWithTag("draw-strictness-normal");
            View runs = root.findViewWithTag("draw-result-1");
            check(normal != null && runs != null, "Rows present");
            normal.performClick();
            runs.performClick();
            check(DrawGestureStore.strictness(context) == DrawGestureMatcher.NORMAL, "Normal saved");
            check(DrawGestureStore.resultCard(context) == DrawGestureStore.RESULT_RUNS, "Only when a gesture runs saved");
            check(normal.isSelected() && !root.findViewWithTag("draw-strictness-strict").isSelected(), "One chosen row");
        });
        inst.waitForIdleSync();
        shot(context, "draw865-settings-changed");
        settings.finish();
        inst.waitForIdleSync();
    }

    private static View testCard(Activity page) {
        View root = page.getWindow().getDecorView();
        View card = root.findViewWithTag("draw-test-card");
        if (card != null) return card;
        // The historical control has the same real card, without the newer tag.
        View split = root.findViewWithTag("draw-test-split");
        if (split != null && split.getParent() instanceof View parent) return parent;
        throw new AssertionError("Locate the Test card on the Draw page");
    }

    private void checkModeHint(Context context, Activity page) throws Exception {
        SharedPreferences prefs = context.getSharedPreferences(GestureModeSettings.STORE, Context.MODE_PRIVATE);
        Map<String, ?> original = prefs.getAll();
        String hidden = GestureModeSettings.KEY_HIDDEN, optedIn = GestureModeSettings.KEY_OPTED_IN;
        int draw = GestureModeOrder.ordinalOf("DRAW");
        try {
            for (boolean shown : new boolean[]{false, true}) {
                // No helper calls. Only the two stored visibility keys are exercised.
                java.util.Set<String> modes = new java.util.HashSet<>(
                        prefs.getStringSet(hidden, java.util.Collections.emptySet()));
                java.util.Set<String> chosen = new java.util.HashSet<>(
                        prefs.getStringSet(optedIn, java.util.Collections.emptySet()));
                chosen.add(GestureModeOrder.NAMES[draw]);
                if (shown) modes.remove("DRAW"); else modes.add("DRAW");
                check(prefs.edit().putStringSet(hidden, modes).putStringSet(optedIn, chosen).commit(), "Set Draw visibility");
                onMain(() -> {
                    try { invoke(page, "showSessionLayout", new Class[]{boolean.class}, false); }
                    catch (Exception e) { throw new RuntimeException(e); }
                    check(visible(page, "draw-mode-off-hint") == !shown, "Only hidden Draw needs the enable hint");
                });
            }
        } finally {
            SharedPreferences.Editor restore = prefs.edit();
            for (String key : new String[]{hidden, optedIn}) {
                if (original.containsKey(key)) writeValue(restore, key, original.get(key));
                else restore.remove(key);
            }
            check(restore.commit(), "Restore Draw visibility preferences");
            onMain(() -> {
                try { invoke(page, "showSessionLayout", new Class[]{boolean.class}, false); }
                catch (Exception e) { throw new RuntimeException(e); }
            });
        }
    }

    private void recordingAlerts(Activity page, Context context) throws Exception {
        onMain(() -> {
            try {
                set(page, "phase", 1);  // SAMPLES, without switching the Pod's controller mode
                invoke(page, "render", new Class[]{});
                invoke(page, "onSample", new Class[]{float[].class, float[][].class, int.class}, circle(0), null, 1);
            } catch (Exception e) { throw new RuntimeException(e); }
            View root = page.getWindow().getDecorView();
            TextView status = root.findViewWithTag("draw-record-status");
            check(status != null && status.isShown() && status.getCurrentTextColor() == PodUi.WARNING
                            && status.getText().toString().contains("Circle")
                            && !status.getText().toString().replace(LastWords.NO_BREAK, ' ').contains("of 3")
                            && status.getAccessibilityLiveRegion() == View.ACCESSIBILITY_LIVE_REGION_POLITE,
                    "The recording prompt names the look-alike in yellow without repeating the step count");
            check(countWarnings(root, "Circle") == 1, "The recording warning appears once");
            check(!testCard(page).isShown(), "The Test card stays hidden while recording");
        });
        shot(context, "draw-record-look-alike");
        onMain(() -> {
            View root = page.getWindow().getDecorView();
            TextView status = root.findViewWithTag("draw-record-status");
            Rect statusBounds = new Rect(), stepsBounds = new Rect(), stopBounds = new Rect();
            View steps = root.findViewWithTag("draw-record-steps");
            View stopHint = root.findViewWithTag("draw-session-stop-hint");
            View preview = root.findViewWithTag("draw-record-preview");
            View referenceShape = root.findViewWithTag("draw-record-reference-shape");
            TextView reference = root.findViewWithTag("draw-record-reference-label");
            Rect referenceBounds = new Rect(), previewBounds = new Rect();
            check(referenceShape.getGlobalVisibleRect(referenceBounds)
                            && referenceBounds.width() == referenceShape.getWidth()
                            && referenceBounds.height() == referenceShape.getHeight(),
                    "The whole reference thumbnail fits its side column");
            check(reference.getText().toString().replace(LastWords.NO_BREAK, ' ').equals("Similar gesture")
                            && reference.getGlobalVisibleRect(referenceBounds) && preview.getGlobalVisibleRect(previewBounds)
                            && referenceBounds.right <= previewBounds.left,
                    "The saved gesture is labeled to the left of the live preview");
            check(status.getGlobalVisibleRect(statusBounds) && statusBounds.height() == status.getHeight()
                            && steps.getGlobalVisibleRect(stepsBounds) && stepsBounds.bottom <= statusBounds.top,
                    "The full warning is visible under the progress dots");
            check(stopHint.getGlobalVisibleRect(stopBounds) && stopBounds.height() == stopHint.getHeight(),
                    "The fixed two-finger stop instruction stays visible");
            try {
                invoke(page, "onSample", new Class[]{float[].class, float[][].class, int.class},
                        new float[]{208, 208}, null, 1);
                check(status.getCurrentTextColor() == PodUi.TEXT && status.isShown()
                                && status.getText().toString().replace(LastWords.NO_BREAK, ' ').contains("Too small to read"),
                        "The next ordinary recording message replaces the yellow look-alike alert");
                invoke(page, "onSample", new Class[]{float[].class, float[][].class, int.class}, line(), null, 1);
            } catch (Exception e) { throw new RuntimeException(e); }
            check(status.getCurrentTextColor() == PodUi.TEXT && status.isShown()
                            && status.getText().toString().replace(LastWords.NO_BREAK, ' ').contains("1 of 3"),
                    "The next accepted drawing clears the warning and restores normal recording progress");
            check(reference.isShown() && reference.getText().toString().replace(LastWords.NO_BREAK, ' ').equals("Match this"),
                    "The left preview returns to the first accepted drawing");
            try {
                invoke(page, "stopSession", new Class[]{boolean.class, String.class, String.class},
                        false, "fixture", "Recording stopped.");
            } catch (Exception e) { throw new RuntimeException(e); }
        });
    }

    private static int countWarnings(View view, String name) {
        if (view instanceof TextView text && text.isShown() && text.getCurrentTextColor() == PodUi.WARNING
                && text.getText().toString().contains(name)) return 1;
        int count = 0;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            count += countWarnings(group.getChildAt(i), name);
        }
        return count;
    }

    // ---- synthetic drawings (Pod coordinates, 0..416) -------------------------------------------------------------
    private static float[] circle(float wobble) {
        float[] xy = new float[2 * 64];
        for (int i = 0; i < 64; i++) {
            double a = -Math.PI / 2 + i * 2 * Math.PI / 63;
            float r = 120f + wobble * (float) Math.sin(3 * a);
            xy[2 * i] = 208f + r * (float) Math.cos(a);
            xy[2 * i + 1] = 208f + r * (float) Math.sin(a);
        }
        return xy;
    }

    /** A slightly different circle than the three recorded (matches). */
    private static float[] roughCircle() {
        float[] xy = circle(3f);
        for (int i = 0; i < xy.length; i++) xy[i] *= 0.97f;
        return xy;
    }

    private static float[] zigzag(float wobble) {
        float[] xy = new float[2 * 5];
        float[][] points = {{90, 120}, {170, 300 + wobble}, {208, 120}, {250, 300 - wobble}, {330, 120}};
        for (int i = 0; i < points.length; i++) { xy[2 * i] = points[i][0]; xy[2 * i + 1] = points[i][1]; }
        return xy;
    }

    private static float[] line() {
        return new float[]{100, 300, 160, 240, 220, 180, 280, 120, 330, 70};
    }

    private static DrawGestureStore.Gesture gesture(long id, String name, float[]... raw) {
        float[][] samples = new float[raw.length][];
        for (int i = 0; i < raw.length; i++) samples[i] = DrawGestureMatcher.normalize(raw[i]);
        return new DrawGestureStore.Gesture(id, name, true, 1,
                new int[]{DrawActions.RECENTER_CURSOR, DrawActions.RECENTER_CURSOR}, new String[]{"", ""}, samples,
                DrawGestureStore.RUN_RELEASE);
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------
    private static boolean visible(Activity activity, String tag) {
        View view = activity.getWindow().getDecorView().findViewWithTag(tag);
        return view != null && view.isShown();
    }

    private void shot(Context context, String name) throws Exception {
        android.os.SystemClock.sleep(600);  // the last change reaches the screen (idle main thread isn't composited)
        Bitmap image = inst.getUiAutomation().takeScreenshot();
        check(image != null, "Screenshot " + name);
        try (FileOutputStream out = new FileOutputStream(new File(context.getCacheDir(), name + ".png"))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
            if (name.equals("draw-record-look-alike") || name.equals("draw865-ended")) {
                File audit = new File(context.getExternalFilesDir(null), "audit/draw865");
                if (!audit.isDirectory() && !audit.mkdirs()) throw new java.io.IOException("Create draw865 screenshot directory");
                try (FileOutputStream copy = new FileOutputStream(new File(audit, name + ".png"))) {
                    image.compress(Bitmap.CompressFormat.PNG, 100, copy);
                }
            }
        } finally {
            image.recycle();
        }
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Object invoke(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(target, args);
    }

    private void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }
}
