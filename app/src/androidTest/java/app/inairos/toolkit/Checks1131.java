package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.view.View;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

/** The actual Test card on the isolated emulator. No live Draw session or action dispatch. */
final class Checks1131 {
    private final Instrumentation inst;
    private final Context app;
    private DrawGesturesActivity page;
    private int checks;

    private Checks1131(Instrumentation inst) {
        this.inst = inst;
        app = inst.getTargetContext();
    }

    static String run(Instrumentation inst) throws Exception {
        Checks1131 test = new Checks1131(inst);
        test.exercise();
        return test.checks + " checks for disabled references, ties, finger counts, clearing and searches";
    }

    private void check(boolean ok, String why) {
        checks++;
        if (!ok) throw new AssertionError(why);
    }

    private static float[] stroke(float rise) {
        return new float[]{60, 175, 145, 175, 245, 175, 355, 175 + rise};
    }

    private static DrawGestureStore.Gesture gesture(long id, String name, boolean on, int fingers, float[] stroke) {
        float[] sample = DrawGestureMatcher.normalize(stroke);
        return new DrawGestureStore.Gesture(id, name, on, fingers,
                new int[]{DrawActions.RECENTER_CURSOR, DrawActions.RECENTER_CURSOR}, new String[]{"", ""},
                new float[][]{sample, sample, sample}, DrawGestureStore.RUN_RELEASE);
    }

    private void exercise() throws Exception {
        var prefs = app.getSharedPreferences(DrawGestureStore.STORE, 0);
        String original = prefs.getString(DrawGestureStore.KEY_GESTURES, null);
        boolean hadLevel = prefs.contains(DrawGestureStore.KEY_STRICTNESS);
        int originalLevel = DrawGestureStore.strictness(app);
        float[] line = stroke(0), vertical = {210, 70, 210, 150, 210, 240, 210, 350};
        var disabled = gesture(1, "Straight", false, 1, line);
        var down = gesture(2, "Down", true, 1, vertical);
        var left = gesture(3, "Small bend", true, 1, stroke(-9));
        var right = gesture(4, "Soft turn", true, 1, stroke(4));
        try {
            DrawGestureStore.setStrictness(app, DrawGestureMatcher.NORMAL);
            load(disabled, down);
            page = (DrawGesturesActivity) inst.startActivitySync(new Intent(app, DrawGesturesActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            inst.waitForIdleSync();
            main(() -> {
                field("phase").set(page, 4);  // TESTING
                call("render");
            });
            String saved = prefs.getString(DrawGestureStore.KEY_GESTURES, "");
            draw(-1, line, 1);
            check(text("testMatchLabel").contains("Off") && text("testDetails").contains("Straight” · Off")
                    && text("testStatus").contains("closest gesture is off"), "Missing disabled reference label");
            check(text("testLevelsHint").contains("Turn on") && text("testStatus").startsWith("No match"),
                    "Disabled shapes are comparisons only");
            shot("off");
            draw(1, vertical, 1);
            check(text("testStatus").startsWith("Matched “Down”") && text("testMatchLabel").equals("Testing\nOff")
                    && text("testDetails").startsWith("Compared with “Straight” · Off"), "Target differs from winner");
            draw(1, line, 2);
            check(text("testDetails").contains("(off) needs 1 finger"), "Show actual finger count");
            draw(1, new float[]{50, 50, 50, 50}, 1);
            check(text("testDetails").contains("larger shape"), "Unreadable is not a finger count problem");
            draw(-1, vertical, 1);
            check(text("testStatus").startsWith("Matched “Down”") && text("testMatchLabel").equals("Matched")
                    && !view("testLevelsHint").isShown(), "Ordinary match clears disabled feedback");
            check(saved.equals(prefs.getString(DrawGestureStore.KEY_GESTURES, "")), "No changes to saved shapes");

            // A disabled exact shape must never displace either enabled contender in the verdict.
            load(disabled, down, left, right);
            for (int level : DrawGestureMatcher.TIGHT_TO_LOOSE) {
                DrawGestureStore.setStrictness(app, level);
                var result = DrawGestureMatcher.match(line, 1, DrawGestureStore.templates(app), level);
                check(result.reason().equals("too-close-to-call") && result.runnerUp() > result.distance(),
                        "Real near tie at " + level + " " + result);
                draw(-1, line, 1);
                check(text("testStatus").contains("“Soft turn” and “Small bend”")
                        && !text("testStatus").contains("Straight") && text("testDetails").contains("Straight” · Off")
                        && text("testLevelsHint").contains("hook at the end"), "Two enabled contenders at " + level);
                check(DrawGestureStore.strictness(app) == level, "Test keeps strictness");
            }
            draw(2, line, 1);
            check(text("testDetails").startsWith("Compared with “Down”") && text("testStatus").contains("Small bend"),
                    "Keep chosen reference during a tie");
            load(left, right, down);
            draw(-1, line, 1);
            check(text("testDetails").startsWith("Closest: “Soft turn”")
                    && text("testDetails").contains("tap twice with two fingers"), "Closest enabled and correct stop hint");
            shot("tie");
            float[] corner = {85, 100, 85, 310, 320, 310};
            load(down, gesture(7, "Elbow", true, 1, corner), gesture(8, "Elbow", true, 1, corner));
            draw(-1, corner, 1);
            check(text("testStatus").contains("“Elbow” at positions 2 and 3")
                    && text("testLevelsHint").contains("sharper corner"), "Distinguish equal names and explain corners");
            load(gesture(5, "Parallel", true, 2, line), gesture(6, "Slide", true, 2, line), down);
            draw(-1, line, 2);
            check(text("testStatus").contains("“Parallel” and “Slide”") && text("testLevelsHint").contains("fingers"),
                    "Exact tie, same finger count, saved order");
            main(() -> call("onRetry"));
            check(!view("testDetails").isShown() && !view("testLevels").isShown()
                    && !text("testStatus").contains("Parallel"), "Clear both candidates");
            draw(-1, line, 3);
            check(!view("testMatchLabel").isShown() && !view("testLevelsHint").isShown()
                    && !text("testStatus").contains("Slide"), "Unrelated stroke clears the tie");
            for (String query : List.of("draw disabled", "gesture tie", "match closest", "too close to call")) {
                var found = SettingsSearch.search(query);
                check(found.stream().anyMatch(e -> e.title().equals("Test drawn gestures"))
                        && AllSettingsCatalog.rows().stream().anyMatch(r -> r.name().equals("Test drawn gestures")
                        && r.foundIn(found)), "Both searches " + query);
            }
        } finally {
            if (page != null) main(() -> {
                field("phase").set(page, 0);
                page.finish();
            });
            var edit = prefs.edit().putString(DrawGestureStore.KEY_GESTURES, original);
            if (hadLevel) edit.putInt(DrawGestureStore.KEY_STRICTNESS, originalLevel);
            else edit.remove(DrawGestureStore.KEY_STRICTNESS);
            check(edit.commit(), "Restore Draw preferences");
        }
    }

    private void load(DrawGestureStore.Gesture... gestures) {
        String data = DrawGestureStore.encode(List.of(gestures));
        check(app.getSharedPreferences(DrawGestureStore.STORE, 0).edit()
                .putString(DrawGestureStore.KEY_GESTURES, data).commit()
                && DrawGestureStore.all(app).size() == gestures.length, "Synthetic gestures");
    }

    private interface Task { void run() throws Exception; }
    private void main(Task task) throws Exception {
        Exception[] error = {null};
        inst.runOnMainSync(() -> {
            try { task.run(); } catch (Exception e) { error[0] = e; }
        });
        if (error[0] != null) throw error[0];
        inst.waitForIdleSync();
    }

    private java.lang.reflect.Field field(String name) throws Exception {
        var f = DrawGesturesActivity.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private View view(String name) throws Exception { return (View) field(name).get(page); }
    private String text(String name) throws Exception {
        return ((TextView) view(name)).getText().toString().replace('\u00a0', ' ');
    }

    private void call(String name) throws Exception {
        var method = DrawGesturesActivity.class.getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(page);
    }

    private void draw(long target, float[] stroke, int count) throws Exception {
        main(() -> {
            field("testExpectedId").set(page, target);
            var test = DrawGesturesActivity.class.getDeclaredMethod("onTest", float[].class, float[][].class, int.class);
            test.setAccessible(true);
            test.invoke(page, stroke, null, count);
        });
    }

    private void shot(String name) throws Exception {
        android.os.SystemClock.sleep(350);
        Bitmap image = inst.getUiAutomation().takeScreenshot();
        try (var out = new FileOutputStream(new File(app.getExternalFilesDir(null),
                "draw-" + name + "-" + image.getWidth() + ".png"))) {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, out), "Screenshot");
        } finally { image.recycle(); }
        for (String field : List.of("testMatchLabel", "testStatus", "testLevelsHint", "testDetails")) {
            View v = view(field);
            Rect rect = new Rect();
            // CardColumns rounds weighted widths to pixels. Check the actual text as well as the visible area.
            var layout = ((TextView) v).getLayout();
            for (int i = 0; i < layout.getLineCount(); i++) {
                check(layout.getEllipsisCount(i) == 0 && layout.getLineRight(i) <= v.getWidth() + 1,
                        name + " truncated " + field);
            }
            check(v.getGlobalVisibleRect(rect) && rect.height() == v.getHeight() && rect.width() >= v.getWidth() - 1,
                    name + " clipped " + field + " " + rect + " for " + v.getWidth() + "×" + v.getHeight());
        }
    }
}
