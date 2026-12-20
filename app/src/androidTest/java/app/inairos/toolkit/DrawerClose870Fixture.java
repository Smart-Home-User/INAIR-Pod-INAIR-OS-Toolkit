package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

/** Exercises the menu, mode policy, helper-result handling and normal Android fallback on the project emulator. */
final class DrawerClose870Fixture {
    private static final String LABEL = "Close drawer on app launch";
    private final Instrumentation inst;
    private final AppDrawerActivity drawer;
    private final Method open, launchResult;
    private final Field launching;
    private int checks;

    private DrawerClose870Fixture(Instrumentation inst, AppDrawerActivity drawer) throws Exception {
        this.inst = inst;
        this.drawer = drawer;
        open = AppDrawerActivity.class.getDeclaredMethod("open", String.class);
        launchResult = AppDrawerActivity.class.getDeclaredMethod("launchResult", String.class, String.class, boolean.class);
        launching = AppDrawerActivity.class.getDeclaredField("launching");
        open.setAccessible(true);
        launchResult.setAccessible(true);
        launching.setAccessible(true);
    }

    static int run(Instrumentation inst, AppDrawerActivity drawer) throws Exception {
        DrawerClose870Fixture fixture = new DrawerClose870Fixture(inst, drawer);
        SharedPreferences prefs = drawer.getSharedPreferences(DrawerPrefs.STORE, Context.MODE_PRIVATE);
        Map<String, ?> before = prefs.getAll();
        try {
            prefs.edit().remove(DrawerPrefs.CLOSE_AFTER_OPEN).remove(DrawerPrefs.RECENT).commit();
            fixture.policy();
            fixture.menu();
            fixture.launches();
        } finally {
            SharedPreferences.Editor restore = prefs.edit();
            if (before.containsKey(DrawerPrefs.CLOSE_AFTER_OPEN))
                restore.putInt(DrawerPrefs.CLOSE_AFTER_OPEN, (Integer) before.get(DrawerPrefs.CLOSE_AFTER_OPEN));
            else restore.remove(DrawerPrefs.CLOSE_AFTER_OPEN);
            if (before.containsKey(DrawerPrefs.RECENT))
                restore.putString(DrawerPrefs.RECENT, (String) before.get(DrawerPrefs.RECENT));
            else restore.remove(DrawerPrefs.RECENT);
            restore.commit();
        }
        return fixture.checks;
    }

    private void policy() {
        check(DrawerPrefs.closeAfterOpen(drawer) == DrawerPrefs.CLOSE_BOTH, "Existing installations default to Both modes");
        int[] choices = {DrawerPrefs.CLOSE_BOTH, DrawerPrefs.CLOSE_SINGLE, DrawerPrefs.CLOSE_MULTI, DrawerPrefs.CLOSE_NEVER};
        int[] modes = {ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI, ExternalShortcutPolicy.UNKNOWN};
        boolean[][] expected = {{true,true,true}, {true,false,false}, {false,true,false}, {false,false,false}};
        for (int row = 0; row < choices.length; row++) {
            for (int col = 0; col < modes.length; col++)
                check(DrawerPrefs.shouldCloseAfterOpen(choices[row], modes[col]) == expected[row][col],
                        "Close choice " + choices[row] + " with mode " + modes[col]);
        }
        check(!DrawerPrefs.setCloseAfterOpen(drawer, 4) && DrawerPrefs.closeAfterOpen(drawer) == DrawerPrefs.CLOSE_BOTH,
                "An invalid choice cannot replace the saved default");
    }

    private void menu() throws Exception {
        View root = drawer.getWindow().getDecorView();
        String[] labels = {"Both modes", "Single-window only", "Multi-window only", "Never"};
        View menuButton = root.findViewWithTag("app-drawer-menu-button");
        inst.runOnMainSync(menuButton::performClick);
        for (int choice = 0; choice < labels.length; choice++) {
            clickRow(root, LABEL);
            View menu = root.findViewWithTag(DrawerMenu.TAG);
            int previous = choice == 0 ? 0 : choice - 1;
            for (int i = 0; i < labels.length; i++) {
                TextView row = row(menu, labels[i]);
                check(row != null, "The drawer menu offers " + labels[i]);
                check((labels[i] + ", selected").contentEquals(String.valueOf(row.getContentDescription())) == (i == previous),
                        "The current choice is marked for " + labels[i]);
            }
            if (choice == 0) {
                Bitmap shot = inst.getUiAutomation().takeScreenshot();
                check(shot != null, "Drawer launch-choice menu screenshot");
                try (FileOutputStream out = new FileOutputStream(new File(drawer.getCacheDir(), "drawer870-close-menu.png"))) {
                    check(shot.compress(Bitmap.CompressFormat.PNG, 100, out), "The launch-choice screenshot was saved");
                } finally { shot.recycle(); }
            }
            clickRow(root, labels[choice]);
            check(DrawerPrefs.closeAfterOpen(drawer) == choice, labels[choice] + " selection is persisted");
        }
        inst.runOnMainSync(drawer::closeNavigationMenus);
        inst.waitForIdleSync();
    }

    private void clickRow(View root, String label) {
        TextView button = row(root.findViewWithTag(DrawerMenu.TAG), label);
        check(button != null, "Clickable drawer menu row: " + label);
        inst.runOnMainSync(button::performClick);
        inst.waitForIdleSync();
    }

    private static TextView row(View view, String label) {
        if (view instanceof TextView text && text.isClickable()
                && label.equals(text.getText().toString().replace(LastWords.NO_BREAK, ' '))) return text;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            TextView result = row(group.getChildAt(i), label);
            if (result != null) return result;
        }
        return null;
    }

    private void launches() throws Exception {
        check(!PrivilegeBridge.get(drawer).isConnected(), "The direct-launch tests require the emulator without a helper");
        String settings = "com.android.settings";
        Intent launch = drawer.getPackageManager().getLaunchIntentForPackage(settings);
        check(launch != null && launch.getComponent() != null, "Stock Settings has a launcher activity");
        // Intercept just this component at the platform boundary; no unrelated app is opened on the test emulator.
        Instrumentation.ActivityMonitor monitor = inst.addMonitor(launch.getComponent().getClassName(),
                new Instrumentation.ActivityResult(Activity.RESULT_OK, null), true);
        try {
            open("example.drawer.missing");
            check(!drawer.isFinishing() && DrawerPrefs.recent(drawer).isEmpty(), "An unavailable app leaves the drawer and history alone");
            for (int i = 1; i <= 2; i++) {
                open(settings);
                check(monitor.getHits() == i && !drawer.isFinishing() && DrawerPrefs.recent(drawer).containsKey(settings),
                        "Never keeps the drawer reusable after direct launch " + i);
            }
            check(WindowSceneControl.currentMode(drawer) == ExternalShortcutPolicy.UNKNOWN,
                    "The stock emulator reports no INAIR window mode");
            for (int choice : new int[]{DrawerPrefs.CLOSE_SINGLE, DrawerPrefs.CLOSE_MULTI}) {
                int previousHits = monitor.getHits();
                check(DrawerPrefs.setCloseAfterOpen(drawer, choice), "Set mode-specific choice " + choice);
                open(settings);
                check(monitor.getHits() == previousHits + 1 && !drawer.isFinishing(),
                        "A mode-specific launch keeps the drawer when the window mode is unknown");
            }
            simulateResult("example.drawer.busy", "busy", true);
            check(!launching.getBoolean(drawer) && !drawer.isFinishing() && !DrawerPrefs.recent(drawer).containsKey("example.drawer.busy"),
                    "A rejected helper launch releases the drawer without recording success");
            for (String status : new String[]{"accepted", "accepted_always"}) {
                String pkg = status.equals("accepted") ? "example.drawer.first" : "example.drawer.second";
                simulateResult(pkg, status, false);
                check(!launching.getBoolean(drawer) && !drawer.isFinishing() && DrawerPrefs.recent(drawer).containsKey(pkg),
                        "A retained " + status + " launch is recorded and releases the drawer");
            }
            check(DrawerPrefs.setCloseAfterOpen(drawer, DrawerPrefs.CLOSE_BOTH), "Both modes selected");
            int previousHits = monitor.getHits();
            open(settings);
            check(monitor.getHits() == previousHits + 1 && drawer.isFinishing(),
                    "The default closes the drawer after a successful direct launch");
        } finally { inst.removeMonitor(monitor); }
    }

    private void open(String pkg) throws Exception {
        inst.runOnMainSync(() -> invoke(open, pkg));
        inst.waitForIdleSync();
        long deadline = SystemClock.uptimeMillis() + 5000;
        while (launching.getBoolean(drawer) && !drawer.isFinishing() && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(50);
            inst.waitForIdleSync();
        }
        check(!launching.getBoolean(drawer), "Launch lock released for " + pkg);
    }

    private void simulateResult(String pkg, String result, boolean close) {
        inst.runOnMainSync(() -> {
            try { launching.setBoolean(drawer, true); }
            catch (IllegalAccessException e) { throw new AssertionError(e); }
            invoke(launchResult, pkg, result, close);
        });
        inst.waitForIdleSync();
    }

    private void invoke(Method method, Object... args) {
        try { method.invoke(drawer, args); }
        catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
