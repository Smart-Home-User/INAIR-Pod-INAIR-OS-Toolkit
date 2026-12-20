package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.Map;
import java.util.Set;

/**
 * Window Controls stays open when the app it is over moves between its own screens (an app's splash to
 * its main screen closed it on the Pod), and the display and 3D cards keep "Last triggered" across installs.
 */
final class Run942Fixture {
    private static final String SEP = String.valueOf((char) 0x1f);
    private static final char NBSP = (char) 0xa0;
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Run942Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Run942Fixture fixture = new Run942Fixture(inst);
        fixture.sameWindow();
        fixture.lastTriggered();
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private void sameWindow() {
        ComponentName splash = new ComponentName("com.apkpure.aegon", "com.apkpure.aegon.main.activity.FirstSeemPageActivity");
        ComponentName main = new ComponentName("com.apkpure.aegon", "com.apkpure.aegon.main.activity.MainTabActivity");
        ComponentName other = new ComponentName("com.android.chrome", "org.chromium.chrome.browser.customtabs.CustomTabActivity");
        check(NativePopupTask.sameApp(splash, main), "The app's own next screen is the same window");
        check(!NativePopupTask.sameApp(splash, other), "Another app on top is not");
        Object token = new Object();
        NativePopupTask.Identity opening = new NativePopupTask.Identity(token, 40, 11426, splash, new int[0]);
        check(NativePopupTask.same(opening, new NativePopupTask.Identity(token, 40, 11426, main, new int[0])),
                "Splash to main screen in the same task keeps Window Controls open");
        check(!NativePopupTask.same(opening, new NativePopupTask.Identity(token, 40, 11426, other, new int[0])),
                "Another app's screen on top still closes it");
        check(!NativePopupTask.same(opening, new NativePopupTask.Identity(token, 40, 11427, main, new int[0]))
                        && !NativePopupTask.same(opening, new NativePopupTask.Identity(new Object(), 40, 11426, main, new int[0]))
                        && !NativePopupTask.same(opening, new NativePopupTask.Identity(token, 41, 11426, main, new int[0]))
                        && !NativePopupTask.same(opening, new NativePopupTask.Identity(token, 40, 11426, main, new int[]{5})),
                "Another task, window, display or child tasks still close it");
    }

    private void lastTriggered() throws Exception {
        ConnectAutomation.Trigger connect = ConnectAutomation.Trigger.CONNECT;
        SharedPreferences prefs = context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE);
        Set<String> keptTimes = prefs.getStringSet(PerAppAutomationSettings.LAST_TRIGGERED, Set.of());
        ConnectAutomation.Rule original = ConnectAutomation.load(context, connect);
        String originalName = AutomationNames.get(context, ConnectAutomation.RESULT_KEY);
        Activity page = null;
        try {
            check(ConnectAutomation.save(context, connect, ConnectAutomation.DEFAULT.withOpen(ConnectAutomation.WINDOW_CONTROLS))
                    && AutomationNames.set(context, ConnectAutomation.RESULT_KEY, ""), "Set up a display automation");
            long now = System.currentTimeMillis();
            Map<String, Long> merged = PerAppAutomationSettings.mergeTriggers(context,
                    Map.of(ConnectAutomation.RESULT_KEY, now - 5 * 60_000L),
                    Set.of(ConnectAutomation.RESULT_KEY), now);
            check(merged.containsKey(ConnectAutomation.RESULT_KEY)
                            && PerAppAutomationSettings.lastTriggered(context).containsKey(ConnectAutomation.RESULT_KEY),
                    "Toolkit keeps the time the helper reported for a display trigger");
            // A fresh page without a helper (as right after an install): the kept time still shows.
            page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            inst.waitForIdleSync();
            View decor = page.getWindow().getDecorView();
            String[] status = new String[1];
            inst.runOnMainSync(() -> status[0] = ((TextView) decor.findViewWithTag("automation-connect-card")
                    .findViewWithTag("automation-display-status")).getText().toString().replace(NBSP, ' '));
            check("Last triggered 5 min ago".equals(status[0]), "The display card keeps Last triggered: " + status[0]);
            capture("run-942-card");
            // Clear actions forgets it.
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-connect-card")
                    .findViewWithTag("automation-connect-more").performClick());
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> globalTagged("automation-menu-clear").performClick());
            inst.waitForIdleSync();
            View[] clear = new View[1];
            inst.runOnMainSync(() -> {
                for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                    if (!window.isShown()) continue;
                    View found = findOption(window, "Clear");
                    if (found != null) clear[0] = found;
                }
                if (clear[0] != null) clear[0].performClick();
            });
            inst.waitForIdleSync();
            check(clear[0] != null, "Clear actions asks first");
            check(!PerAppAutomationSettings.lastTriggered(context).containsKey(ConnectAutomation.RESULT_KEY),
                    "Clearing the actions forgets the time");
        } finally {
            if (page != null) {
                Activity open = page;
                inst.runOnMainSync(open::finish);
                inst.waitForIdleSync();
            }
            ConnectAutomation.save(context, connect, original);
            AutomationNames.set(context, ConnectAutomation.RESULT_KEY, originalName);
            prefs.edit().putStringSet(PerAppAutomationSettings.LAST_TRIGGERED, keptTimes).commit();
        }
    }

    private static View globalTagged(String tag) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            if (!window.isShown()) continue;
            View found = window.findViewWithTag(tag);
            if (found != null && found.isShown()) return found;
        }
        return null;
    }

    private static View findOption(View node, String label) {
        if (!node.isShown()) return null;
        if (node instanceof TextView text && node.isClickable()
                && text.getText().toString().replace(NBSP, ' ').equals(label)) return node;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View option = findOption(group.getChildAt(i), label);
                if (option != null) return option;
            }
        }
        return null;
    }

    private void capture(String name) throws java.io.IOException {
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(360L);
        android.graphics.Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) return;
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }
}
