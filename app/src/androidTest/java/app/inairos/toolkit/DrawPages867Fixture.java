package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.text.Spanned;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * Normal is the default strictness; a Very strict level (Draw settings' fourth stop, the Test card's fourth
 * row); New gesture is the gesture grid's last tile (full steps with no gestures, a short hint after, "30 of 30" at the
 * limit); the Draw page's cards have the All settings look (title strip, "1 of 30" in it); a check's numbers never split
 * and the scores column is a little wider. Run by PopupPolishInstrumentation with "-e fixture draw867". The app's Draw
 * store is saved first and put back after; screenshots go to the app's cache.
 */
final class DrawPages867Fixture {
    private final Instrumentation inst;
    private int checks;

    private DrawPages867Fixture(Instrumentation inst) { this.inst = inst; }

    static int run(Instrumentation inst) throws Exception {
        DrawPages867Fixture fixture = new DrawPages867Fixture(inst);
        Context context = inst.getTargetContext();
        SharedPreferences draw = context.getSharedPreferences(DrawGestureStore.STORE, 0);
        Map<String, ?> saved = new HashMap<>(draw.getAll());
        try {
            fixture.check(draw.edit().clear().commit(), "Clear the Draw store (saved first)");
            fixture.rules(context);
            fixture.page(context);
            fixture.settings(context);
        } finally {
            SharedPreferences.Editor restore = draw.edit().clear();
            for (Map.Entry<String, ?> entry : saved.entrySet()) {
                if (entry.getValue() instanceof String text) restore.putString(entry.getKey(), text);
                else if (entry.getValue() instanceof Integer number) restore.putInt(entry.getKey(), number);
            }
            restore.commit();
        }
        return fixture.checks;
    }

    private void rules(Context context) {
        check(DrawGestureStore.strictness(context) == DrawGestureMatcher.NORMAL, "Normal is the default (nothing saved)");
        check(DrawGestureMatcher.rank(DrawGestureMatcher.VERY_STRICT) == 0 && DrawGestureMatcher.rank(DrawGestureMatcher.LOOSE) == 3,
                "Very strict is the tightest, Loose the loosest");
        check("Very strict".equals(DrawGestureMatcher.strictnessName(DrawGestureMatcher.VERY_STRICT)), "Very strict's name");
        DrawGestureStore.setStrictness(context, DrawGestureMatcher.VERY_STRICT);
        check(DrawGestureStore.strictness(context) == DrawGestureMatcher.VERY_STRICT, "Very strict is saved");
        DrawGestureStore.setStrictness(context, 7);
        check(DrawGestureStore.strictness(context) == DrawGestureMatcher.VERY_STRICT, "A number that isn't a level is ignored");
        long[] atLevel = {-1, 5, 5, -1};  // Strict no, Normal yes, Loose yes, Very strict no
        String hint = DrawGestureMatcher.acceptsHint(atLevel, DrawGestureMatcher.VERY_STRICT, 5);
        check(hint != null && hint.startsWith("Normal would accept"), "From Very strict the strictest looser match is named: " + hint);
        check(context.getSharedPreferences(DrawGestureStore.STORE, 0).edit().clear().commit(), "Store cleared again");
    }

    private void page(Context context) throws Exception {
        // No gestures: the New gesture tile alone, with the full steps.
        Activity page = inst.startActivitySync(new Intent(context, DrawGesturesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> {
            View root = page.getWindow().getDecorView();
            View tile = root.findViewWithTag("draw-new-gesture");
            check(tile != null && tile.isShown() && tile.isEnabled(), "Empty: the New gesture tile shows");
            check(hasText(tile, DrawGesturesActivity.NEW_GESTURE_HINT), "Empty: the tile has the full steps");
            View grid = (View) tile.getParent();
            int leftGap = tile.getLeft(), rightGap = grid.getWidth() - tile.getRight();
            check(tile.getWidth() == grid.getWidth() || Math.abs(leftGap - rightGap) <= 1,
                    "Empty: the lone tile is centred (" + leftGap + " | " + rightGap + ")");
            check(hasText(root.findViewWithTag("draw-list-count"), "0 of " + DrawGestureStore.MAX_GESTURES), "Strip count 0 of 30");
        });
        shot(context, "draw867-empty");
        page.finish();
        inst.waitForIdleSync();

        check(DrawGestureStore.save(context, gesture(1L, "Circle", circle(0f), circle(6f), circle(-5f))), "Save the circle");
        check(DrawGestureStore.save(context, gesture(2L, "App drawer", zigzag(0f), zigzag(5f), zigzag(-4f))), "Save the zigzag");
        Activity page2 = inst.startActivitySync(new Intent(context, DrawGesturesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> {
            View root = page2.getWindow().getDecorView();
            View tile = root.findViewWithTag("draw-new-gesture");
            check(tile != null && tile.isShown() && hasText(tile, DrawGesturesActivity.NEW_GESTURE_SHORT), "Tile with the short hint");
            check(tile.getParent() instanceof ViewGroup grid && grid.getChildAt(grid.getChildCount() - 1) == tile,
                    "The tile is the grid's last tile");
            ViewGroup grid = (ViewGroup) tile.getParent();
            View before = grid.getChildAt(grid.getChildCount() - 2);
            if (before.getTop() == tile.getTop()) {
                check(tile.getLeft() > before.getRight(), "On a row with gestures: right after the last one");
            } else {
                int leftGap = tile.getLeft(), rightGap = grid.getWidth() - tile.getRight();
                check(tile.getWidth() == grid.getWidth() || Math.abs(leftGap - rightGap) <= 1,
                        "Alone on its row: centred (" + leftGap + " | " + rightGap + ")");
            }
            check(hasText(root.findViewWithTag("draw-list-count"), "2 of " + DrawGestureStore.MAX_GESTURES), "Strip count 2 of 30");
        });
        shot(context, "draw867-idle");
        // A test with a drawing that matches nothing (a short line), at Normal (the default).
        inst.runOnMainSync(() -> {
            try {
                set(page2, "phase", 4);  // TESTING
                invoke(page2, "render", new Class[]{});
                invoke(page2, "onTest", new Class[]{float[].class, float[][].class, int.class}, line(), null, 1);
            } catch (Exception e) { throw new RuntimeException(e); }
            View root = page2.getWindow().getDecorView();
            check(root.findViewWithTag("draw-new-gesture") == null || !root.findViewWithTag("draw-new-gesture").isShown(),
                    "No New gesture tile while testing");
            ViewGroup levels = root.findViewWithTag("draw-test-levels");
            int rows = 0;
            for (int i = 0; i < levels.getChildCount(); i++)
                if (levels.getChildAt(i).getClass().getSimpleName().equals("LevelRow")) rows++;  // a private class
            check(rows == 4, "Four strictness rows (" + rows + ")");
            TextView details = root.findViewWithTag("draw-test-details");
            CharSequence text = details.getText();
            check(text.toString().contains("(limit\u00a0") && !text.toString().contains("(limit "), "Numbers keep together");
            check(text instanceof Spanned spanned && spanned.getSpans(0, text.length(),
                    android.text.style.LeadingMarginSpan.Standard.class).length >= 5, "Wrapped check lines continue under the name");
            View split = root.findViewWithTag("draw-test-split");
            if (split instanceof CardColumns columns && columns.wide()) {
                ViewGroup g = (ViewGroup) split;
                check(g.getChildAt(2).getWidth() > g.getChildAt(1).getWidth(), "The scores column is the widest");
            }
        });
        inst.waitForIdleSync();
        shot(context, "draw867-test");
        inst.runOnMainSync(() -> {
            try {
                invoke(page2, "stopSession", new Class[]{boolean.class, String.class, String.class}, false, "fixture", "Test stopped.");
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        page2.finish();
        inst.waitForIdleSync();

        // At the limit: "30 of 30", not tappable.
        for (long id = 3; id <= DrawGestureStore.MAX_GESTURES; id++)
            DrawGestureStore.save(context, gesture(id, "G" + id, circle(id % 5), circle(id % 7 + 1f), circle(-(id % 3) - 1f)));
        Activity page3 = inst.startActivitySync(new Intent(context, DrawGesturesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> {
            View tile = page3.getWindow().getDecorView().findViewWithTag("draw-new-gesture");
            check(tile != null && !tile.isEnabled() && hasText(tile, "Delete one to add more"), "At the limit the tile says so");
        });
        page3.finish();
        inst.waitForIdleSync();
    }

    private void settings(Context context) throws Exception {
        check(context.getSharedPreferences(DrawGestureStore.STORE, 0).edit().clear().commit(), "Store cleared for settings");
        Activity settings = inst.startActivitySync(new Intent(context, DrawSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> {
            View root = settings.getWindow().getDecorView();
            View very = root.findViewWithTag("draw-strictness-very-strict");
            check(very != null && very.isShown(), "Draw settings: a Very strict stop");
            check(root.findViewWithTag("draw-strictness-normal").isSelected(), "Normal chosen (the default)");
            View reset = root.findViewWithTag("draw-settings-reset");
            check(reset != null && !reset.isEnabled(), "Reset is off at the defaults");
            View column = (View) reset.getParent();
            int leftGap = reset.getLeft() - column.getPaddingLeft(), rightGap = column.getWidth() - column.getPaddingRight() - reset.getRight();
            check(Math.abs(leftGap - rightGap) <= 1, "Reset is centred under the cards (" + leftGap + " | " + rightGap + ")");
            very.performClick();
            check(DrawGestureStore.strictness(context) == DrawGestureMatcher.VERY_STRICT, "Very strict saved");
            check(reset.isEnabled(), "Reset is on once a setting differs");
        });
        shot(context, "draw867-settings");
        inst.runOnMainSync(() -> {
            View root = settings.getWindow().getDecorView();
            View reset = root.findViewWithTag("draw-settings-reset");
            check(DrawGestureStore.save(context, gesture(41L, "Kept", circle(0f), circle(4f), circle(-3f))), "A gesture to keep");
            reset.performClick();
            check(DrawGestureStore.strictness(context) == DrawGestureMatcher.NORMAL
                    && DrawGestureStore.resultCard(context) == DrawGestureStore.RESULT_ALWAYS, "Reset: Normal and Always");
            check(root.findViewWithTag("draw-strictness-normal").isSelected() && !reset.isEnabled(), "Reset shows the defaults");
            check(DrawGestureStore.all(context).size() == 1, "Reset keeps the gestures");
        });
        settings.finish();
        inst.waitForIdleSync();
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

    private static float[] zigzag(float wobble) {
        return new float[]{90, 120, 170, 300 + wobble, 208, 120, 250, 300 - wobble, 330, 120};
    }

    private static float[] line() { return new float[]{100, 300, 160, 240, 220, 180, 280, 120, 330, 70}; }

    private static DrawGestureStore.Gesture gesture(long id, String name, float[]... raw) {
        float[][] samples = new float[raw.length][];
        for (int i = 0; i < raw.length; i++) samples[i] = DrawGestureMatcher.normalize(raw[i]);
        return new DrawGestureStore.Gesture(id, name, true, 1,
                new int[]{DrawActions.RECENTER_CURSOR, DrawActions.RECENTER_CURSOR}, new String[]{"", ""}, samples,
                DrawGestureStore.RUN_RELEASE);
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------
    private static boolean hasText(View view, String text) {
        if (view instanceof TextView t && text.equals(t.getText().toString().replace('\u00a0', ' '))) return true;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) if (hasText(group.getChildAt(i), text)) return true;
        return false;
    }

    private void shot(Context context, String name) throws Exception {
        android.os.SystemClock.sleep(600);
        Bitmap image = inst.getUiAutomation().takeScreenshot();
        check(image != null, "Screenshot " + name);
        try (FileOutputStream out = new FileOutputStream(new File(context.getCacheDir(), name + ".png"))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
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
