package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Exercise the keyboard menus through both of their real entry points on the project AVD. */
final class KeyboardGroups870Fixture {
    private static final String GROUP = "Custom layouts";
    private static final String OUTSIDE = "Hide when tapping outside the keyboard";
    private static final String ON_OPEN = "Show when the drawer opens";
    private static final String[] LABELS = {"System keyboard", "System keyboard & side keys",
            "Full built-in keyboard", "Compact built-in keyboard"};
    private static final int[] VALUES = {DrawerPrefs.KEYBOARD_SYSTEM_ONLY, DrawerPrefs.KEYBOARD_SYSTEM,
            DrawerPrefs.KEYBOARD_KEYPAD, DrawerPrefs.KEYBOARD_COMPACT};
    private final Instrumentation inst;
    private int checks;

    private KeyboardGroups870Fixture(Instrumentation inst) { this.inst = inst; }

    static int run(Instrumentation inst) {
        KeyboardGroups870Fixture test = new KeyboardGroups870Fixture(inst);
        Context context = inst.getTargetContext();
        SharedPreferences prefs = context.getSharedPreferences(DrawerPrefs.STORE, 0);
        boolean hadChoice = prefs.contains(DrawerPrefs.SEARCH_KEYBOARD);
        int saved = prefs.getInt(DrawerPrefs.SEARCH_KEYBOARD, DrawerPrefs.KEYBOARD_SYSTEM);
        try {
            test.menuPage(AppDrawerActivity.class, true);
            test.menuPage(MainActivity.class, false);
        } finally {
            SharedPreferences.Editor restore = prefs.edit();
            if (hadChoice) restore.putInt(DrawerPrefs.SEARCH_KEYBOARD, saved);
            else restore.remove(DrawerPrefs.SEARCH_KEYBOARD);
            restore.commit();
        }
        return test.checks;
    }

    private void menuPage(Class<? extends Activity> type, boolean drawer) {
        Context context = inst.getTargetContext();
        Activity page = inst.startActivitySync(new Intent(context, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        String name = drawer ? "Drawer" : "Toolkit main page";
        try {
            settle();
            View root = page.getWindow().getDecorView();
            if (!drawer) {
                exposeMainSearch((MainActivity) page);
                settle();
            }
            click(root.findViewWithTag(drawer ? "app-drawer-keyboard" : "main-settings-keyboard"));
            View menu = root.findViewWithTag(DrawerMenu.TAG);
            check(menu != null && menu.isShown(), name + " opens the keyboard menu");
            TextView heading = find(menu, GROUP);
            check(heading != null, name + " places the custom keyboard choices under a group heading");
            TextView system = find(menu, LABELS[0]);
            TextView side = find(menu, LABELS[1]);
            check(system != null && side != null && y(system) + system.getHeight() < y(heading)
                    && y(heading) + heading.getHeight() <= y(side), name + " groups the side keys below System keyboard");
            check(heading.isAccessibilityHeading() && !heading.isClickable() && !heading.isFocusable() && !heading.isLongClickable()
                    && (heading.getGravity() & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.CENTER_HORIZONTAL,
                    name + " centers its informational group heading");
            ViewGroup rows = (ViewGroup) heading.getParent();
            int index = rows.indexOfChild(heading);
            check(index > 0 && index + 1 < rows.getChildCount(), name + " lays out the heading between the choices");
            View line = rows.getChildAt(index - 1);
            check((DrawerMenu.TAG + "-line").equals(line.getTag()) && line.getAlpha() > 0f && line.getAlpha() < 1f && line.getHeight() > 0
                            && line.getHeight() <= Math.max(1, PodUi.dp(page, 1)) && line.getWidth() > heading.getWidth() / 2,
                    name + " uses a hairline above the custom group");
            int before = y(line) - y(system) - system.getHeight();
            int after = y(heading) - y(line) - line.getHeight();
            check(before > 0 && Math.abs(before - after) <= 1 && rows.getChildAt(index + 1) == side,
                    name + " gives the divider equal vertical space and leaves the group without a lower divider");
            TextView full = find(menu, LABELS[2]), compact = find(menu, LABELS[3]);
            check(full != null && compact != null && y(side) + side.getHeight() <= y(full)
                            && y(full) + full.getHeight() <= y(compact), name + " orders side keys, full and compact");
            boolean outsideBefore = DrawerPrefs.hideKeyboardOutside(page);
            boolean onOpenBefore = AppPreferences.isAppDrawerKeyboardEnabled(page);
            for (int choice = 0; choice < LABELS.length; choice++) {
                click(find(menu, LABELS[choice]));
                check(DrawerPrefs.searchKeyboard(page) == VALUES[choice], name + " applies " + LABELS[choice]);
                for (int j = 0; j < LABELS.length; j++) {
                    TextView row = find(menu, LABELS[j]);
                    check(row != null && (LABELS[j] + ", selected").equals(String.valueOf(row.getContentDescription())) == (j == choice),
                            name + " marks the current choice after selecting " + LABELS[choice]);
                }
                TextView outside = find(menu, OUTSIDE), onOpen = find(menu, ON_OPEN);
                check((outside != null) == (choice >= 2) && (outside == null || outside.isClickable()),
                        name + " offers the outside-tap setting only for built-in keyboards");
                check((onOpen != null) == drawer && (onOpen == null || onOpen.isClickable()),
                        name + " preserves the drawer-only startup switch");
            }
            check(DrawerPrefs.hideKeyboardOutside(page) == outsideBefore && AppPreferences.isAppDrawerKeyboardEnabled(page) == onOpenBefore,
                    name + " changes keyboard choices independently of their switches");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    /** On the stock AVD setup mode hides both the settings search row and its ancestor keypad stage. */
    private void exposeMainSearch(MainActivity page) {
        Throwable[] failure = {null};
        inst.runOnMainSync(() -> {
            try {
                for (String name : new String[]{"bodyRowView", "settingsSearchRow", "serviceControlsRow", "setupBlock"}) {
                    Field field = MainActivity.class.getDeclaredField(name);
                    field.setAccessible(true);
                    ((View) field.get(page)).setVisibility(name.equals("setupBlock") ? View.GONE : View.VISIBLE);
                }
                Method update = MainActivity.class.getDeclaredMethod("updateSearchKeys");
                update.setAccessible(true);
                update.invoke(page);
            } catch (ReflectiveOperationException e) { failure[0] = e; }
        });
        if (failure[0] != null) throw new AssertionError("Expose the main search UI on the emulator", failure[0]);
    }

    private static int y(View v) { int[] at = new int[2]; v.getLocationOnScreen(at); return at[1]; }
    private static TextView find(View view, String label) {
        if (view instanceof TextView text && label.equals(text.getText().toString().replace(LastWords.NO_BREAK, ' '))) return text;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            TextView item = find(group.getChildAt(i), label);
            if (item != null) return item;
        }
        return null;
    }
    private void click(View v) {
        String[] blocked = {null};
        inst.runOnMainSync(() -> {
            if (v != null && v.isEnabled() && v.isShown() && v.isClickable() && v.performClick()) return;
            StringBuilder chain = new StringBuilder();
            for (View item = v; item != null; item = item.getParent() instanceof View parent ? parent : null) {
                chain.append(item.getClass().getSimpleName()).append('(').append(item.getTag()).append(", visibility=")
                        .append(item.getVisibility()).append(", enabled=").append(item.isEnabled())
                        .append(", clickable=").append(item.isClickable()).append(") ");
            }
            blocked[0] = v == null ? "missing view" : chain.toString();
        });
        check(blocked[0] == null, "Keyboard action is available: " + blocked[0]);
        settle();
    }
    private void settle() {
        inst.waitForIdleSync();
        SystemClock.sleep(150);
        inst.waitForIdleSync();
    }
    private void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }
}
