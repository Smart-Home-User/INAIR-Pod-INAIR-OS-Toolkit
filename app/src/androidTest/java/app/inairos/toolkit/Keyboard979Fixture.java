package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * With "Hide when tapping outside the keyboard" on, a
 * tap on a scroll bar's arrows or track scrolls the page and leaves the built-in keyboard open; a tap anywhere else
 * outside still closes it (and still reaches what's underneath). Both keyboards (full and compact) on surfaces with
 * three of the four kinds of scroll bar: the main page's rail, the shared scroll view (All settings, the App Drawer)
 * and the Automations list (seeded with 200 synthetic window-position rules so it scrolls). The fourth kind, the
 * Settings rail, has no built-in keyboard on its page; it's checked to answer for its bar too. Real window dispatch,
 * like a Pod tap. The keyboard choices, the outside-tap setting and the position rules are put back after.
 * Run by PopupPolishInstrumentation with "-e fixture keyboard979".
 */
final class Keyboard979Fixture {
    private final Instrumentation inst;
    private int checks;
    private final List<String> surfaces = new ArrayList<>();

    private Keyboard979Fixture(Instrumentation inst) { this.inst = inst; }

    static String run(Instrumentation inst) throws Exception {
        Keyboard979Fixture fixture = new Keyboard979Fixture(inst);
        Context context = inst.getTargetContext();
        SharedPreferences drawer = context.getSharedPreferences(DrawerPrefs.STORE, 0);
        Map<String, ?> before = new HashMap<>(drawer.getAll());
        SharedPreferences positions = context.getSharedPreferences(WindowPositionSettings.STORE, 0);
        java.util.Set<String> savedPositions = positions.getStringSet(WindowPositionSettings.KEY, null);
        try {
            fixture.kinds(context);
            for (int choice : new int[]{DrawerPrefs.KEYBOARD_KEYPAD, DrawerPrefs.KEYBOARD_COMPACT}) {
                drawer.edit().putInt(DrawerPrefs.SEARCH_KEYBOARD, choice)
                        .putBoolean(DrawerPrefs.HIDE_KEYBOARD_OUTSIDE, true).commit();
                String layout = choice == DrawerPrefs.KEYBOARD_KEYPAD ? "full" : "compact";
                fixture.main(context, layout);
                fixture.searchPage(context, AllSettingsActivity.class, "All settings", layout);
                fixture.drawer(context, layout);
                Map<String, Integer> rules = new HashMap<>();
                for (int i = 1000; i < 1200; i++) rules.put("qa.keyboard979.app" + i, WindowPositionRules.CENTER);
                fixture.check(WindowPositionSettings.save(context, rules), "Seed the Automations list");
                fixture.searchPage(context, PerAppAutomationsActivity.class, "Automations", layout);
            }
        } finally {
            SharedPreferences.Editor restore = drawer.edit();
            for (String key : new String[]{DrawerPrefs.SEARCH_KEYBOARD}) {
                if (before.containsKey(key)) restore.putInt(key, (Integer) before.get(key));
                else restore.remove(key);
            }
            if (before.containsKey(DrawerPrefs.HIDE_KEYBOARD_OUTSIDE))
                restore.putBoolean(DrawerPrefs.HIDE_KEYBOARD_OUTSIDE, (Boolean) before.get(DrawerPrefs.HIDE_KEYBOARD_OUTSIDE));
            else restore.remove(DrawerPrefs.HIDE_KEYBOARD_OUTSIDE);
            restore.commit();
            if (savedPositions != null) positions.edit().putStringSet(WindowPositionSettings.KEY, savedPositions).commit();
            else positions.edit().remove(WindowPositionSettings.KEY).commit();
        }
        return fixture.checks + " (" + String.join(", ", fixture.surfaces) + ")";
    }

    /** Every kind of scroll bar answers for its own bar. */
    private void kinds(Context context) throws Exception {
        for (String name : new String[]{"app.inairos.toolkit.ToolkitScrollView", "app.inairos.toolkit.AutomationRuleList",
                "app.inairos.toolkit.MainActivity$ScrollRailView", "app.inairos.toolkit.SettingsHubActivity$PageScrollRail"}) {
            check(ScrollRailTarget.class.isAssignableFrom(Class.forName(name, false, context.getClassLoader())),
                    name + " reports taps on its scroll bar");
        }
    }

    private void main(Context context, String layout) throws Exception {
        Activity main = start(context, MainActivity.class);
        try {
            inst.runOnMainSync(() -> {
                // The emulator has no Shizuku, so the page opens in setup mode; show the normal page (only the views).
                for (String name : new String[]{"bodyRowView", "settingsSearchRow", "serviceControlsRow"}) {
                    View view = field(main, name);
                    if (view != null) view.setVisibility(View.VISIBLE);
                }
                View setup = field(main, "setupBlock");
                if (setup != null) setup.setVisibility(View.GONE);
                call(main, "showSearchKeypad");
            });
            settle();
            DrawerKeypad keypad = field(main, "searchKeypad");
            check(keypad.isShown(), "Main page: the " + layout + " keyboard opens");
            railTaps(main, keypad, "Main page, " + layout + " keyboard", null);
        } finally {
            finish(main);
        }
    }

    private void drawer(Context context, String layout) throws Exception {
        context.getSharedPreferences(DrawerPrefs.STORE, 0).edit()
                .putInt(DrawerPrefs.CONTENT, DrawerPrefs.CONTENT_APPS).commit();
        Activity drawer = start(context, AppDrawerActivity.class);
        try {
            inst.runOnMainSync(() -> call(drawer, "showKeypad"));
            settle();
            DrawerKeypad keypad = field(drawer, "keypad");
            check(keypad.isShown(), "App Drawer: the " + layout + " keyboard opens");
            // The emulator's app list may fit beside the keyboard; then the drawer has no scroll bar to tap.
            if (findRail(drawer) == null) { surfaces.add("App Drawer " + layout + ": fits, no scroll bar"); return; }
            railTaps(drawer, keypad, "App Drawer, " + layout + " keyboard", null);
        } finally {
            finish(drawer);
        }
    }

    private void searchPage(Context context, Class<? extends Activity> type, String name, String layout) throws Exception {
        Activity page = start(context, type);
        try {
            View root = page.getWindow().getDecorView();
            SearchKeyboard keyboard = (SearchKeyboard) root.findViewWithTag(SearchKeyboard.TAG);
            check(keyboard != null, name + ": the page has the shared search keyboard");
            EditText search = sfield(keyboard, "search");
            DrawerKeypad keypad = sfield(keyboard, "keypad");
            inst.runOnMainSync(search::performClick);
            settle();
            check(keypad.isShown(), name + ": the " + layout + " keyboard opens");
            // The shared search keyboard watches taps on the page it wraps: the probe goes into that page's row.
            railTaps(page, keypad, name + ", " + layout + " keyboard", (ViewGroup) keyboard.getChildAt(0));
        } finally {
            finish(page);
        }
    }

    /** Tap the scroll bar's down arrow, then its up arrow: the page scrolls each way and the keyboard stays open.
     *  Then an empty spot outside: the keyboard closes and the tap reaches what's there. */
    private void railTaps(Activity activity, DrawerKeypad keypad, String where, ViewGroup pageRow) throws Exception {
        View[] rail = new View[1];
        inst.runOnMainSync(() -> rail[0] = findRail(activity));
        check(rail[0] != null, where + ": a scroll bar shows while the keyboard is open");
        // Start at the top (a page can reopen where it was left), so the down arrow has somewhere to go.
        inst.runOnMainSync(() -> {
            View target = rail[0] instanceof ScrollView || rail[0] instanceof AbsListView ? rail[0] : sfield(rail[0], "target");
            if (target instanceof AbsListView list) list.setSelection(0);
            else target.scrollTo(0, 0);
        });
        settle();
        // The arrows sit at the bar's ends, beyond the track, so the thumb is never under them.
        float[] down = railPoint(rail[0], false), up = railPoint(rail[0], true);
        check(down[0] > 0 && up[0] > 0, where + ": the scroll bar's arrows are found");
        long top = scrollOf(rail[0]);
        tap(activity, down[0], down[1]);
        SystemClock.sleep(700);
        inst.waitForIdleSync();
        check(keypad.isShown(), where + ": tapping the scroll bar's down arrow keeps the keyboard open");
        long lower = scrollOf(rail[0]);
        if (lower <= top) {
            check(false, where + ": tapping the scroll bar's down arrow scrolls the page (" + describe(activity, rail[0], down)
                    + ", scroll " + top + " -> " + lower + ")");
        }
        tap(activity, up[0], up[1]);
        SystemClock.sleep(700);
        inst.waitForIdleSync();
        check(keypad.isShown(), where + ": tapping the scroll bar's up arrow keeps the keyboard open");
        long back = scrollOf(rail[0]);
        check(back < lower, where + ": tapping the scroll bar's up arrow scrolls back up (scroll " + lower + " -> " + back + ")");
        // An empty spot outside the keyboard and the bar still closes it, and the tap reaches what's there.
        FrameLayout content = activity.findViewById(android.R.id.content);
        ViewGroup host = pageRow != null ? pageRow : content;
        View probe = new View(activity);
        int[] clicks = {0};
        inst.runOnMainSync(() -> {
            probe.setOnClickListener(v -> clicks[0]++);
            if (pageRow != null) {
                // A narrow strip at the page row's left edge: inside the page, away from its scroll bar and search.
                pageRow.addView(probe, 0, new android.widget.LinearLayout.LayoutParams(PodUi.dp(activity, 40),
                        ViewGroup.LayoutParams.MATCH_PARENT));
            } else {
                FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(PodUi.dp(activity, 40),
                        PodUi.dp(activity, 32));
                params.leftMargin = PodUi.dp(activity, 6);
                params.topMargin = content.getHeight() / 3;
                content.addView(probe, params);
            }
        });
        inst.waitForIdleSync();
        try {
            int[] at = new int[2];
            inst.runOnMainSync(() -> probe.getLocationOnScreen(at));
            tap(activity, at[0] + probe.getWidth() / 2f, at[1] + Math.min(probe.getHeight() / 2f, PodUi.dp(activity, 60)));
            inst.waitForIdleSync();
            check(clicks[0] == 1 && !keypad.isShown(), where + ": a tap elsewhere outside still closes the keyboard"
                    + " and reaches what's there");
        } finally {
            inst.runOnMainSync(() -> host.removeView(probe));
        }
        surfaces.add(where);
    }

    /** A point on the bar's up arrow ({@code top}) or down arrow: 18 dp from that end, at the bar's touch band. */
    private float[] railPoint(View rail, boolean top) {
        float[] point = new float[2];
        inst.runOnMainSync(() -> {
            int[] at = new int[2];
            rail.getLocationOnScreen(at);
            int end = PodUi.dp(rail.getContext(), 18);
            float y = top ? at[1] + end : at[1] + rail.getHeight() - end;
            for (int dx = 1; dx < PodUi.dp(rail.getContext(), 80); dx++) {
                float x = at[0] + rail.getWidth() - dx;
                if (((ScrollRailTarget) rail).railAt(x, y)) { point[0] = x; point[1] = y; break; }
            }
        });
        return point;
    }

    /** Where a tap landed and what was there (failure messages). */
    private String describe(Activity activity, View rail, float[] point) {
        String[] info = new String[1];
        inst.runOnMainSync(() -> {
            int[] at = new int[2];
            rail.getLocationOnScreen(at);
            View target = rail instanceof ScrollView || rail instanceof AbsListView ? rail : sfield(rail, "target");
            View child = target instanceof ViewGroup g && g.getChildCount() > 0 ? g.getChildAt(0) : null;
            info[0] = rail.getClass().getName() + " at " + at[0] + "," + at[1] + " " + rail.getWidth() + "x"
                    + rail.getHeight() + "; list " + target.getWidth() + "x" + target.getHeight() + " child "
                    + (child == null ? "-" : child.getHeight()) + " canScrollDown=" + target.canScrollVertically(1)
                    + "; tap " + point[0] + "," + point[1] + "; under it: "
                    + under(activity.getWindow().getDecorView(), point[0], point[1]);
        });
        return info[0];
    }

    /** The views containing a screen point, front first (failure messages). */
    private static String under(View view, float x, float y) {
        if (view == null || !view.isShown()) return "";
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        if (x < at[0] || y < at[1] || x >= at[0] + view.getWidth() || y >= at[1] + view.getHeight()) return "";
        StringBuilder out = new StringBuilder();
        if (view instanceof ViewGroup group) {
            for (int i = group.getChildCount() - 1; i >= 0; i--) out.append(under(group.getChildAt(i), x, y));
        }
        String name = view.getClass().getName().replace("app.inairos.toolkit.", "").replace("android.widget.", "");
        out.append(name).append(view.isClickable() ? "(clickable)" : "").append(view.getTag() != null ? "[" + view.getTag()
                + "]" : "").append(" < ");
        return out.toString();
    }

    /** The first showing scroll bar in the window (any kind that answers for its bar), searching from the front. */
    private static View findRail(Activity activity) {
        return findRail(activity.getWindow().getDecorView());
    }

    private static View findRail(View view) {
        if (view == null || !view.isShown()) return null;
        if (view instanceof ViewGroup group) {
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                View found = findRail(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        if (!(view instanceof ScrollRailTarget target)) return null;
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        float y = at[1] + view.getHeight() * .8f;
        for (int dx = 1; dx < PodUi.dp(view.getContext(), 80); dx++) {
            if (target.railAt(at[0] + view.getWidth() - dx, y)) return view;
        }
        return null;
    }

    /** Where the list behind a scroll bar is: its scroll offset, or for a recycled list its first row and offset. */
    private long scrollOf(View rail) throws Exception {
        long[] out = new long[1];
        inst.runOnMainSync(() -> {
            View target = rail;
            if (!(rail instanceof ScrollView) && !(rail instanceof AbsListView)) target = sfield(rail, "target");
            if (target instanceof AbsListView list) {
                View first = list.getChildAt(0);
                out[0] = list.getFirstVisiblePosition() * 100000L - (first == null ? 0 : first.getTop());
            } else {
                out[0] = target.getScrollY();
            }
        });
        return out[0];
    }

    private void tap(Activity activity, float x, float y) {
        inst.runOnMainSync(() -> {
            long now = SystemClock.uptimeMillis(), down = now - 40;
            dispatch(activity, down, down, MotionEvent.ACTION_DOWN, x, y);
            dispatch(activity, down, now, MotionEvent.ACTION_UP, x, y);
        });
        inst.waitForIdleSync();
    }

    private static void dispatch(Activity activity, long down, long time, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, time, action, x, y, 0);
        int[] decor = new int[2];
        activity.getWindow().getDecorView().getLocationOnScreen(decor);
        event.offsetLocation(-decor[0], -decor[1]);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try { activity.dispatchTouchEvent(event); } finally { event.recycle(); }
    }

    private Activity start(Context context, Class<? extends Activity> type) {
        Activity activity = inst.startActivitySync(new Intent(context, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle();
        return activity;
    }

    private void settle() {
        inst.waitForIdleSync();
        SystemClock.sleep(800);
        inst.waitForIdleSync();
    }

    private void finish(Activity activity) {
        if (activity != null && !activity.isFinishing()) inst.runOnMainSync(activity::finish);
        inst.waitForIdleSync();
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

    /** A field declared on the object's class or one of its superclasses. */
    @SuppressWarnings("unchecked")
    private static <T> T sfield(Object target, String name) {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return (T) field.get(target);
            } catch (NoSuchFieldException ignored) {
                // Look in the superclass.
            } catch (IllegalAccessException e) { throw new RuntimeException(e); }
        }
        throw new RuntimeException("No field " + name);
    }

    private void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }
}
