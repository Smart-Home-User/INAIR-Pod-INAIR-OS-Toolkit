package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Custom gestures is the modes page (GestureModesActivity) with Guides and a gear that opens Gesture
 * settings (CustomGesturesActivity, popup and cursor); the Draw page's Test gestures link has a clipboard icon; every
 * gesture picture has the same ring (app pages and the glasses' cards); the strictness levels differ in their "like
 * your own drawings" limit. Run by PopupPolishInstrumentation with "-e fixture gestures866". Synthetic gestures in the
 * app's Draw store (saved first and put back after); screenshots and rendered glasses cards go to the app's cache.
 */
final class GesturePages866Fixture {
    private final Instrumentation inst;
    private int checks;

    private GesturePages866Fixture(Instrumentation inst) { this.inst = inst; }

    static int run(Instrumentation inst) throws Exception {
        GesturePages866Fixture fixture = new GesturePages866Fixture(inst);
        Context context = inst.getTargetContext();
        SharedPreferences draw = context.getSharedPreferences(DrawGestureStore.STORE, 0);
        Map<String, ?> saved = new HashMap<>(draw.getAll());
        try {
            fixture.check(draw.edit().clear().commit(), "Clear the Draw store (saved first)");
            fixture.strictness();
            fixture.navigation();
            fixture.pages(context);
            fixture.draw(context);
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

    /** The own-drawings limit grows with the level; Strict keeps 2.0 / 0.07. */
    private void strictness() {
        float[] spread = DrawGestureMatcher.OWN_SPREAD, floor = DrawGestureMatcher.OWN_FLOOR;
        check(spread[DrawGestureMatcher.STRICT] == 2.0f && floor[DrawGestureMatcher.STRICT] == 0.07f, "Strict unchanged");
        check(spread[0] < spread[1] && spread[1] < spread[2] && floor[0] < floor[1] && floor[1] < floor[2],
                "Normal and Loose allow more than Strict");
        DrawGestureMatcher.Template careful = new DrawGestureMatcher.Template(1L, 1, new float[][]{
                DrawGestureMatcher.normalize(circle(0f)), DrawGestureMatcher.normalize(circle(2f)),
                DrawGestureMatcher.normalize(circle(-2f))});
        float[] limits = new float[3];
        for (int s = 0; s <= 2; s++) {
            DrawGestureMatcher.Evaluation e = DrawGestureMatcher.evaluate(circle(4f), 1, careful, s);
            check(e != null, "Evaluated at level " + s);
            limits[s] = e.ownLimit();
        }
        check(limits[0] < limits[1] && limits[1] < limits[2], "A carefully recorded gesture: three different limits ("
                + limits[0] + ", " + limits[1] + ", " + limits[2] + ")");
    }

    private void navigation() {
        check(ToolkitNavigation.parentFor(GestureModesActivity.class) == MainActivity.class, "Custom gestures under the main page");
        check(ToolkitNavigation.parentFor(CustomGesturesActivity.class) == GestureModesActivity.class,
                "Gesture settings under Custom gestures");
        check(ToolkitNavigation.parentFor(GuideActivity.class) == GestureModesActivity.class, "Guides under Custom gestures");
        boolean main = false, settings = false, modesEntry = false;
        for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) {
            if (entry.title().equals("Custom gestures")) main = entry.page() == GestureModesActivity.class;
            if (entry.title().equals("Gesture settings")) settings = entry.page() == CustomGesturesActivity.class
                    && entry.where().equals("Custom gestures");
            if (entry.title().equals("Gesture modes")) modesEntry = true;
        }
        check(main && settings && !modesEntry, "Search: Custom gestures = modes, Gesture settings under it, no Gesture modes");
        boolean listed = false, old = false;
        for (String[] page : AllSettingsCatalog.PAGES) {
            if (page[0].equals("Gesture settings") && page[1].equals("Custom gestures")) listed = true;
            if (page[0].equals("Gesture modes")) old = true;
        }
        check(listed && !old, "All settings: Gesture settings page, no Gesture modes page");
    }

    private void pages(Context context) throws Exception {
        Instrumentation.ActivityMonitor settingsMonitor =
                inst.addMonitor(CustomGesturesActivity.class.getName(), null, false);
        Activity modes = inst.startActivitySync(new Intent(context, GestureModesActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> {
            View root = modes.getWindow().getDecorView();
            check(hasText(root, GestureModesActivity.TITLE) && hasText(root, GestureModesActivity.SUBTITLE),
                    "Main gestures page: Custom gestures title and subtitle");
            check(visible(modes, "gesture-modes-guides") && settingsAction(root).isShown(), "Guides and the settings action");
            check(root.findViewWithTag("gesture-modes-save-room") == null, "No kept room for a Save button");
        });
        shot(context, "gestures866-main");
        inst.runOnMainSync(() -> settingsAction(modes.getWindow().getDecorView()).performClick());
        Activity settings = inst.waitForMonitorWithTimeout(settingsMonitor, 5000);
        check(settings != null, "The header action opens Gesture settings");
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> {
            View root = settings.getWindow().getDecorView();
            check(hasText(root, CustomGesturesActivity.TITLE) && hasText(root, CustomGesturesActivity.SUBTITLE),
                    "Gesture settings title and subtitle");
            check(root.findViewWithTag("custom-gesture-guides") == null && root.findViewWithTag("custom-gesture-customize") == null,
                    "No Guides or Gesture modes links on Gesture settings");
        });
        shot(context, "gestures866-settings");
        settings.finish();
        modes.finish();
        inst.removeMonitor(settingsMonitor);
        inst.waitForIdleSync();
    }

    private void draw(Context context) throws Exception {
        check(DrawGestureStore.save(context, gesture(1L, "Circle", circle(0f), circle(6f), circle(-5f))), "Save the circle");
        Activity page = inst.startActivitySync(new Intent(context, DrawGesturesActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> {
            View link = page.getWindow().getDecorView().findViewWithTag("draw-test-link");
            check(link instanceof TextView, "Test link present");
            TextView text = (TextView) link;
            Drawable[] icons = text.getCompoundDrawablesRelative();
            check("Test gestures".contentEquals(text.getText()) && icons[0] != null && icons[2] == null,
                    "Test gestures: icon at the start, no chevron");
        });
        shot(context, "draw866-idle");
        inst.runOnMainSync(() -> {
            try {
                set(page, "phase", 4);  // TESTING
                invoke(page, "render", new Class[]{});
                invoke(page, "onTest", new Class[]{float[].class, float[][].class, int.class}, circle(3f), null, 1);
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        inst.waitForIdleSync();
        shot(context, "draw866-test-match");
        inst.runOnMainSync(() -> {
            try {
                invoke(page, "stopSession", new Class[]{boolean.class, String.class, String.class}, false, "fixture",
                        "Test stopped.");
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        page.finish();
        inst.waitForIdleSync();
        // The glasses' result card and gesture sheet (PNG bytes the helper shows), with the ring.
        save(context, "glasses866-result", DrawFeedbackRenderer.result(context, circle(3f), 1, "Circle", "Recenter cursor"));
        List<DrawGestureStore.Gesture> all = DrawGestureStore.all(context);
        save(context, "glasses866-sheet", DrawFeedbackRenderer.sheet(context, all));
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------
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

    private static DrawGestureStore.Gesture gesture(long id, String name, float[]... raw) {
        float[][] samples = new float[raw.length][];
        for (int i = 0; i < raw.length; i++) samples[i] = DrawGestureMatcher.normalize(raw[i]);
        return new DrawGestureStore.Gesture(id, name, true, 1,
                new int[]{DrawActions.RECENTER_CURSOR, DrawActions.RECENTER_CURSOR}, new String[]{"", ""}, samples,
                DrawGestureStore.RUN_RELEASE);
    }

    private static boolean visible(Activity activity, String tag) {
        View view = activity.getWindow().getDecorView().findViewWithTag(tag);
        return view != null && view.isShown();
    }

    private static View settingsAction(View root) {
        View action = root.findViewWithTag("gesture-popup-cursor-link");
        return action != null ? action : root.findViewWithTag("gesture-settings-gear");
    }

    /** Page text joins its last two words with a no-break space (ReadingText), so compare with plain spaces. */
    private static boolean hasText(View view, String text) {
        if (view instanceof TextView t && text.equals(t.getText().toString().replace(' ', ' ')) && t.isShown())
            return true;
        if (view instanceof android.view.ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) if (hasText(group.getChildAt(i), text)) return true;
        return false;
    }

    private void save(Context context, String name, byte[] png) throws Exception {
        check(png != null && BitmapFactory.decodeByteArray(png, 0, png.length) != null, "Rendered " + name);
        try (FileOutputStream out = new FileOutputStream(new File(context.getCacheDir(), name + ".png"))) {
            out.write(png);
        }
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
        java.lang.reflect.Field field = target.getClass().getDeclaredField(name);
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
