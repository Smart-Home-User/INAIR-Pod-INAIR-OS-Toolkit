package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.FrameLayout;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * The search keypads and side keys in the app drawer and on the main page: the full keypad (glass keys,
 * Hide as an icon key), the compact keypad (three letter rows, 123 / abc, cyan hover dot) and the side keys,
 * with screenshots of each. Run by PopupPolishInstrumentation with "-e fixture keypad868". The search-keyboard
 * choice is saved first and put back after.
 */
final class KeypadPages868Fixture {
    private final Instrumentation inst;
    private int checks;

    private KeypadPages868Fixture(Instrumentation inst) { this.inst = inst; }

    static int runDrawer870(Instrumentation inst) throws Exception {
        KeypadPages868Fixture fixture = new KeypadPages868Fixture(inst);
        Context context = inst.getTargetContext();
        SharedPreferences prefs = context.getSharedPreferences(DrawerPrefs.STORE, 0);
        java.util.Map<String, ?> before = prefs.getAll();
        AppDrawerActivity drawer = null;
        try {
            prefs.edit().putInt(DrawerPrefs.CONTENT, DrawerPrefs.CONTENT_APPS)
                    .putInt(DrawerPrefs.SEARCH_KEYBOARD, DrawerPrefs.KEYBOARD_SYSTEM)
                    .putBoolean(DrawerPrefs.HIDE_KEYBOARD_OUTSIDE, true).commit();
            drawer = (AppDrawerActivity) fixture.start(context, AppDrawerActivity.class);
            fixture.drawer870(drawer);
            // The negative control on 869 must reach its actual keyboard assertion before the 870-only launch checks.
            return fixture.checks + DrawerClose870Fixture.run(inst, drawer);
        } finally {
            if (drawer != null && !drawer.isFinishing()) inst.runOnMainSync(drawer::finish);
            inst.waitForIdleSync();
            SharedPreferences.Editor restore = prefs.edit();
            for (String key : new String[]{DrawerPrefs.CONTENT, DrawerPrefs.SEARCH_KEYBOARD}) {
                if (before.containsKey(key)) restore.putInt(key, (Integer) before.get(key));
                else restore.remove(key);
            }
            if (before.containsKey(DrawerPrefs.HIDE_KEYBOARD_OUTSIDE))
                restore.putBoolean(DrawerPrefs.HIDE_KEYBOARD_OUTSIDE, (Boolean) before.get(DrawerPrefs.HIDE_KEYBOARD_OUTSIDE));
            else restore.remove(DrawerPrefs.HIDE_KEYBOARD_OUTSIDE);
            restore.commit();
        }
    }

    private void drawer870(AppDrawerActivity drawer) throws Exception {
        EditText search = field(drawer, "search");
        DrawerKeypad keypad = field(drawer, "keypad");
        DrawerLetterRail rail = field(drawer, "rail");
        Method choose = AppDrawerActivity.class.getDeclaredMethod("setSearchKeyboard", int.class);
        choose.setAccessible(true);
        // The alphabet rail needs a minimum number of populated initials. Wait for the real emulator app catalog.
        long deadline = android.os.SystemClock.uptimeMillis() + 8000;
        while (!rail.isShown() && android.os.SystemClock.uptimeMillis() < deadline) {
            android.os.SystemClock.sleep(100);
            inst.waitForIdleSync();
        }
        check(rail.isShown(), "System keyboard & side keys shows the alphabet before testing dismissal");
        FrameLayout content = drawer.findViewById(android.R.id.content);
        View blank = new View(drawer);
        inst.runOnMainSync(() -> {
            // An empty, inert patch of content prevents a tap from accidentally launching an installed app.
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(36, 32);
            int[] stage = location((View) keypad.getParent()), root = location(content);
            params.leftMargin = stage[0] - root[0] + 3;
            params.topMargin = stage[1] - root[1] + 3;
            blank.setClickable(true);
            content.addView(blank, params);
        });
        try {
            for (int choice : new int[]{DrawerPrefs.KEYBOARD_KEYPAD, DrawerPrefs.KEYBOARD_COMPACT}) {
                select(drawer, choose, choice);
                check(keypad.isShown() && !rail.isShown(), "Built-in keyboard is visible before the tap");
                tap(drawer, blank, 0, 30);
                check(!keypad.isShown(), "An empty-area tap dismisses the built-in keyboard");
                String layout = choice == DrawerPrefs.KEYBOARD_KEYPAD ? "Full" : "Compact";
                check(!rail.isShown(), layout + " keyboard dismissal keeps the unselected side keys hidden");
                check(DrawerPrefs.searchKeyboard(drawer) == choice, layout + " choice survives dismissal");
                tap(drawer, search, 0, 30);
                check(keypad.isShown() && keypad.compact() == (choice == DrawerPrefs.KEYBOARD_COMPACT),
                        "Tapping search reopens the selected " + layout + " keyboard");
            }
            select(drawer, choose, DrawerPrefs.KEYBOARD_SYSTEM_ONLY);
            check(!rail.isShown() && !keypad.isShown() && search.getShowSoftInputOnFocus(),
                    "System keyboard alone keeps the alphabet hidden");
            select(drawer, choose, DrawerPrefs.KEYBOARD_SYSTEM);
            check(rail.isShown() && !keypad.isShown() && search.getShowSoftInputOnFocus(),
                    "The side-key option brings the alphabet back");
        } finally {
            inst.runOnMainSync(() -> content.removeView(blank));
        }
        inst.runOnMainSync(() -> checkBareRail(drawer));
        shot(drawer, "drawer870-side-keys");
    }

    private void select(AppDrawerActivity drawer, Method choose, int choice) {
        inst.runOnMainSync(() -> {
            try { choose.invoke(drawer, choice); }
            catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        inst.waitForIdleSync();
    }

    private void checkBareRail(Context context) {
        // Both pages use this view. A transparent bitmap lets us distinguish the container from the glyphs.
        DrawerLetterRail rail = new DrawerLetterRail(context, ignored -> {});
        java.util.List<String> letters = java.util.Arrays.asList("A", "B", "C");
        rail.setLetters(letters, letters, null);
        int width = PodUi.dp(context, 40), height = PodUi.dp(context, 140);
        rail.layout(0, 0, width, height);
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            rail.draw(new Canvas(bitmap));
            int gap = Math.round((rail.centreOf(0) + rail.centreOf(1)) / 2f);
            for (int x = 0; x < width; x++)
                if (bitmap.getPixel(x, gap) != 0) throw new AssertionError("Side-key strip has a resting fill or outline");
            boolean ink = false;
            for (int y = (int) rail.centreOf(0); y < gap; y++)
                for (int x = 0; x < width; x++) ink |= bitmap.getPixel(x, y) != 0;
            check(ink, "The bare rail still draws its letters");
            rail.setLetters(letters, letters, "B");
            bitmap.eraseColor(0);
            rail.draw(new Canvas(bitmap));
            int y = Math.round(rail.centreOf(1));
            boolean selected = false;
            for (int x = 0; x < width; x++) selected |= bitmap.getPixel(x, y) == PodUi.CYAN;
            check(selected, "Selected letter keeps a local cyan highlight");
        } finally { bitmap.recycle(); }
    }

    static int run(Instrumentation inst) throws Exception {
        KeypadPages868Fixture fixture = new KeypadPages868Fixture(inst);
        Context context = inst.getTargetContext();
        int saved = DrawerPrefs.searchKeyboard(context);
        try {
            fixture.rules(context);
            fixture.drawer(context);
            fixture.main(context);
        } finally {
            DrawerPrefs.setSearchKeyboard(context, saved);
        }
        return fixture.checks;
    }

    private void rules(Context context) {
        check(DrawerPrefs.isKeypad(DrawerPrefs.KEYBOARD_KEYPAD) && DrawerPrefs.isKeypad(DrawerPrefs.KEYBOARD_COMPACT)
                && !DrawerPrefs.isKeypad(DrawerPrefs.KEYBOARD_SYSTEM) && !DrawerPrefs.isKeypad(DrawerPrefs.KEYBOARD_SYSTEM_ONLY),
                "Either built-in keypad counts as a keypad");
        check(DrawerPrefs.setSearchKeyboard(context, DrawerPrefs.KEYBOARD_COMPACT)
                && DrawerPrefs.searchKeyboard(context) == DrawerPrefs.KEYBOARD_COMPACT, "The compact choice is saved");
        check(!DrawerPrefs.setSearchKeyboard(context, 4), "A number that isn't a choice is refused");
        check("Full built-in keyboard".equals(AppDrawerActivity.BUILT_IN_KEYPAD)
                && "Compact built-in keyboard".equals(AppDrawerActivity.BUILT_IN_COMPACT), "Menu names");
    }

    private void drawer(Context context) throws Exception {
        check(DrawerPrefs.setSearchKeyboard(context, DrawerPrefs.KEYBOARD_KEYPAD), "Full keypad chosen");
        Activity drawer = start(context, AppDrawerActivity.class);
        inst.runOnMainSync(() -> call(drawer, "showKeypad"));
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> {
            View root = drawer.getWindow().getDecorView();
            check(visible(drawer, DrawerKeypad.TAG), "Drawer: the full keypad shows");
            View hide = root.findViewWithTag(DrawerKeypad.KEY_TAG + "hide");
            check(hide instanceof ImageView && hide.isShown(), "Full keypad: Hide is an icon key");
            View space = root.findViewWithTag(DrawerKeypad.KEY_TAG + "space");
            check(space.getWidth() > hide.getWidth() * 5, "Full keypad: Space is the wide key");
            // Number pad on the right when there's room, the number row above the letters otherwise.
            DrawerKeypad keypad = (DrawerKeypad) root.findViewWithTag(DrawerKeypad.TAG);
            View numberRow = root.findViewWithTag(DrawerKeypad.NUMBER_ROW_TAG);
            View numpad = root.findViewWithTag(DrawerKeypad.NUMPAD_TAG);
            check(numberRow.isShown() != numpad.isShown() && keypad.numpadShown() == numpad.isShown(),
                    "Full keypad: the number row or the number pad, not both");
            int inner = keypad.getWidth() - keypad.getPaddingLeft() - keypad.getPaddingRight();
            check(numpad.isShown() == (inner >= PodUi.dp(context, DrawerKeypad.NUMPAD_MIN_WIDTH_DP)),
                    "Full keypad: the number pad shows exactly when there's room (" + inner + " px)");
            if (numpad.isShown()) {
                View q = root.findViewWithTag(DrawerKeypad.KEY_TAG + "Q");
                View seven = root.findViewWithTag(DrawerKeypad.KEY_TAG + "pad7");
                check(location(seven)[0] > location(root.findViewWithTag(DrawerKeypad.KEY_TAG + "P"))[0],
                        "Number pad: on the right of the letters");
                check(Math.abs(location(seven)[1] - location(q)[1]) <= 1, "Number pad: 7 8 9 in line with Q W E");
                EditText search = field(drawer, "search");
                search.setText("");
                seven.performClick();
                root.findViewWithTag(DrawerKeypad.KEY_TAG + "pad0").performClick();
                check("70".contentEquals(search.getText()), "Number pad: digits type");
                search.setText("");
            } else {
                check(location(numberRow)[1] < location(root.findViewWithTag(DrawerKeypad.KEY_TAG + "Q"))[1],
                        "Narrow: the number row is above the letters");
            }
            stageCheck(context, root, keypad, "Drawer, full keypad");
            root.findViewWithTag(DrawerKeypad.KEY_TAG + "G").setHovered(true);  // hover look, for the screenshot
        });
        shot(context, "keypad868-drawer-full");
        outsideTaps(drawer, field(drawer, "search"), field(drawer, "keypad"));
        // Switch to the compact keypad in place (the menu's choice).
        inst.runOnMainSync(() -> {
            try {
                Method set = AppDrawerActivity.class.getDeclaredMethod("setSearchKeyboard", int.class);
                set.setAccessible(true);
                set.invoke(drawer, DrawerPrefs.KEYBOARD_COMPACT);
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> {
            View root = drawer.getWindow().getDecorView();
            DrawerKeypad keypad = (DrawerKeypad) root.findViewWithTag(DrawerKeypad.TAG);
            check(keypad.compact() && keypad.isShown(), "Drawer: the same keypad, now compact");
            check(keypad.fadeDp() == DrawerKeypad.COMPACT_FADE_DP, "Compact: the shorter fade");
            stageCheck(context, root, keypad, "Drawer, compact keypad");
            View g = root.findViewWithTag(DrawerKeypad.KEY_TAG + "g");
            check(g != null && g.isShown(), "Compact: letters show");
            check(root.findViewWithTag(DrawerKeypad.KEY_TAG + "hide") instanceof ImageView
                    && root.findViewWithTag(DrawerKeypad.KEY_TAG + "delete").isShown(), "Compact: Delete and Hide");
            EditText search = field(drawer, "search");
            search.setText("");
            g.performClick();
            check("g".contentEquals(search.getText()), "Compact: a letter types into the search");
            root.findViewWithTag(DrawerKeypad.KEY_TAG + "digits").performClick();
            View one = root.findViewWithTag(DrawerKeypad.KEY_TAG + "1");
            check(one != null && one.isShown() && !g.isShown(), "123 shows the digits");
            root.findViewWithTag(DrawerKeypad.KEY_TAG + "letters").performClick();
            check(g.isShown(), "abc shows the letters again");
            search.setText("");
            g.setHovered(true);  // the cyan dot under the pointer, for the screenshot
        });
        shot(context, "keypad868-drawer-compact");
        outsideTaps(drawer, field(drawer, "search"), field(drawer, "keypad"));
        drawer.finish();
        inst.waitForIdleSync();

        check(DrawerPrefs.setSearchKeyboard(context, DrawerPrefs.KEYBOARD_SYSTEM), "System keyboard & side keys chosen");
        Activity drawer2 = start(context, AppDrawerActivity.class);
        check(visible(drawer2, "app-drawer-letters"), "Side keys show");
        inst.runOnMainSync(() -> {  // the pointer over a side key, for the screenshot
            View rail = drawer2.getWindow().getDecorView().findViewWithTag("app-drawer-letters");
            long now = android.os.SystemClock.uptimeMillis();
            MotionEvent hover = MotionEvent.obtain(now, now, MotionEvent.ACTION_HOVER_MOVE,
                    rail.getWidth() / 2f, rail.getHeight() * 0.3f, 0);
            hover.setSource(InputDevice.SOURCE_MOUSE);
            rail.onHoverEvent(hover);
            hover.recycle();
        });
        shot(context, "keypad868-drawer-sidekeys");
        drawer2.finish();
        inst.waitForIdleSync();
    }

    private void main(Context context) throws Exception {
        for (int choice : new int[]{DrawerPrefs.KEYBOARD_KEYPAD, DrawerPrefs.KEYBOARD_COMPACT}) {
            check(DrawerPrefs.setSearchKeyboard(context, choice), "Keypad chosen (main)");
            Activity main = start(context, MainActivity.class);
            inst.runOnMainSync(() -> {
                // The emulator has no Shizuku, so the page opens in setup mode; show the normal page for the test (only
                // the views: no setting changes).
                for (String name : new String[]{"bodyRowView", "settingsSearchRow", "serviceControlsRow"}) {
                    View view = field(main, name);
                    if (view != null) view.setVisibility(View.VISIBLE);
                }
                View setup = field(main, "setupBlock");
                if (setup != null) setup.setVisibility(View.GONE);
                call(main, "showSearchKeypad");
                // The compact shot shows search results beside the keypad, the full one the cards.
                if (choice == DrawerPrefs.KEYBOARD_COMPACT) ((EditText) field(main, "settingsSearch")).setText("s");
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                DrawerKeypad keypad = field(main, "searchKeypad");
                check(keypad.compact() == (choice == DrawerPrefs.KEYBOARD_COMPACT), "Main page: the chosen keypad");
                stageCheck(context, main.getWindow().getDecorView(), keypad, "Main page");
            });
            shot(context, choice == DrawerPrefs.KEYBOARD_COMPACT ? "keypad868-main-compact" : "keypad868-main-full");
            outsideTaps(main, field(main, "settingsSearch"), field(main, "searchKeypad"));
            main.finish();
            inst.waitForIdleSync();
        }
    }

    /** Beside a keypad that leaves room, the content runs to the keypad's bottom with room at its end;
     *  otherwise it ends at the keypad's top. */
    private void stageCheck(Context context, View root, DrawerKeypad keypad, String where) {
        KeypadStage stage = (KeypadStage) root.findViewWithTag(KeypadStage.TAG);
        check(stage != null && keypad.getParent() == stage && keypad.isShown(), where + ": the keypad is on the stage");
        View content = stage.getChildAt(0);
        View panel = keypad.getChildAt(0);
        boolean room = (stage.getWidth() - panel.getWidth()) / 2 >= PodUi.dp(context, KeypadStage.MIN_SIDE_DP);
        check(stage.contentBeside() == room, where + ": content beside the keypad exactly when there's room");
        if (room) {
            check(content.getBottom() == stage.getHeight() && stage.room() > keypad.getHeight(),
                    where + ": beside the keypad the content (and its scroll bar) runs to the keypad's bottom");
        } else {
            check(content.getBottom() == keypad.getTop() && stage.room() == 0,
                    where + ": a keypad that fills the width has the content end above it");
        }
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------
    /** Exercise the window's real dispatch with a harmless results-area button, including the very first click. */
    private void outsideTaps(Activity activity, EditText search, DrawerKeypad keypad) {
        Context context = activity;
        android.content.SharedPreferences prefs = context.getSharedPreferences(DrawerPrefs.STORE, 0);
        boolean hadSetting = prefs.contains(DrawerPrefs.HIDE_KEYBOARD_OUTSIDE);
        boolean previous = prefs.getBoolean(DrawerPrefs.HIDE_KEYBOARD_OUTSIDE, true);
        FrameLayout content = activity.findViewById(android.R.id.content);
        View probe = new View(context);
        int[] clicks = {0};
        try {
            inst.runOnMainSync(() -> {
                prefs.edit().putBoolean(DrawerPrefs.HIDE_KEYBOARD_OUTSIDE, true).apply();
                search.setText("s");
                KeypadStage stage = (KeypadStage) keypad.getParent();
                FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(80, 48);
                params.leftMargin = location(stage)[0] - location(content)[0] + 4;
                params.topMargin = location(stage)[1] - location(content)[1] + 4;
                probe.setOnClickListener(v -> clicks[0]++);
                content.addView(probe, params);
            });
            inst.waitForIdleSync();
            tap(activity, search, 0, 30);
            check(keypad.isShown(), "Search tap keeps keyboard open");
            tap(activity, probe, PodUi.dp(context, 32), 80);
            check(keypad.isShown(), "Dragging outside keeps keyboard open");
            tap(activity, probe, 0, android.view.ViewConfiguration.getLongPressTimeout() + 50);
            check(keypad.isShown(), "Press and hold outside keeps keyboard open");
            int before = clicks[0];
            tap(activity, probe, 0, 30);
            check(clicks[0] == before + 1 && !keypad.isShown(), "First outside tap activates its target and closes keyboard");
            check("s".contentEquals(search.getText()), "Dismiss keeps the query");
            tap(activity, search, 0, 30);
            check(keypad.isShown(), "Tapping search reopens keyboard");
            inst.runOnMainSync(() -> prefs.edit().putBoolean(DrawerPrefs.HIDE_KEYBOARD_OUTSIDE, false).apply());
            before = clicks[0];
            tap(activity, probe, 0, 30);
            check(clicks[0] == before + 1 && keypad.isShown(), "Switch off keeps keyboard open; original target still works");
        } finally {
            inst.runOnMainSync(() -> {
                content.removeView(probe);
                search.setText("");
                if (hadSetting) prefs.edit().putBoolean(DrawerPrefs.HIDE_KEYBOARD_OUTSIDE, previous).apply();
                else prefs.edit().remove(DrawerPrefs.HIDE_KEYBOARD_OUTSIDE).apply();
            });
        }
    }

    private void tap(Activity activity, View target, int excursion, int duration) {
        inst.runOnMainSync(() -> {
            int[] at = location(target);
            float x = at[0] + target.getWidth() / 2f, y = at[1] + target.getHeight() / 2f;
            long now = android.os.SystemClock.uptimeMillis(), down = now - duration;
            dispatch(activity, down, down, MotionEvent.ACTION_DOWN, x, y);
            if (excursion > 0) dispatch(activity, down, down + duration / 2, MotionEvent.ACTION_MOVE, x + excursion, y);
            dispatch(activity, down, now, MotionEvent.ACTION_UP, x, y);
        });
        inst.waitForIdleSync();
    }

    private static void dispatch(Activity activity, long down, long time, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, time, action, x, y, 0);
        int[] decor = location(activity.getWindow().getDecorView());
        event.offsetLocation(-decor[0], -decor[1]);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try { activity.dispatchTouchEvent(event); } finally { event.recycle(); }
    }

    private Activity start(Context context, Class<? extends Activity> type) {
        Activity activity = inst.startActivitySync(new Intent(context, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(800);
        return activity;
    }

    private static void call(Object target, String name) {
        try {
            Method method = target.getClass().getDeclaredMethod(name);
            method.setAccessible(true);
            method.invoke(target);
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(Object target, String name) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return (T) field.get(target);
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    private static int[] location(View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return at;
    }

    private static boolean visible(Activity activity, String tag) {
        View view = activity.getWindow().getDecorView().findViewWithTag(tag);
        return view != null && view.isShown();
    }

    private void shot(Context context, String name) throws Exception {
        android.os.SystemClock.sleep(700);
        Bitmap image = inst.getUiAutomation().takeScreenshot();
        check(image != null, "Screenshot " + name);
        try (FileOutputStream out = new FileOutputStream(new File(context.getCacheDir(), name + ".png"))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }

    private void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }
}
