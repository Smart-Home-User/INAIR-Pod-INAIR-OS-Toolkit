package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.view.View;
import android.widget.TextView;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A Multi-window gesture mode only switches while the app is fullscreen. When neither the app nor its
 * group goes fullscreen when it opens, the editor says so with a "Make it fullscreen" link, and the card adds
 * "(when fullscreen)".
 */
final class Fullscreen952Fixture {
    private static final String CHROME = "com.android.chrome";
    private static final int S = PerAppAutomationSettings.SINGLE, M = PerAppAutomationSettings.MULTI;
    private static final int MEDIA = 5;
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Fullscreen952Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Fullscreen952Fixture fixture = new Fullscreen952Fixture(inst);
        Context context = fixture.context;
        SharedPreferences store = context.getSharedPreferences(AutomationGroups.STORE, Context.MODE_PRIVATE);
        Set<String> groupsBefore = store.getStringSet(AutomationGroups.GROUPS, null);
        Set<String> skipsBefore = store.getStringSet(AutomationGroups.SKIPS, null);
        Map<String, PerAppAutomationSettings.Rule> rulesBefore = PerAppAutomationSettings.load(context);
        Set<String> offBefore = PerAppAutomationSettings.turnedOff(context);
        try {
            store.edit().remove(AutomationGroups.GROUPS).remove(AutomationGroups.SKIPS).commit();
            PerAppAutomationSettings.setTurnedOff(context, CHROME, false);
            fixture.cards();
            fixture.editor();
            fixture.group();
        } finally {
            SharedPreferences.Editor edit = store.edit();
            if (groupsBefore == null) edit.remove(AutomationGroups.GROUPS); else edit.putStringSet(AutomationGroups.GROUPS, groupsBefore);
            if (skipsBefore == null) edit.remove(AutomationGroups.SKIPS); else edit.putStringSet(AutomationGroups.SKIPS, skipsBefore);
            edit.commit();
            PerAppAutomationSettings.save(context, CHROME,
                    PerAppAutomationSettings.load(context).getOrDefault(CHROME, PerAppAutomationSettings.DEFAULT),
                    rulesBefore.getOrDefault(CHROME, PerAppAutomationSettings.DEFAULT));
            PerAppAutomationSettings.setTurnedOff(context, CHROME, offBefore.contains(CHROME));
        }
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private static PerAppAutomationSettings.Rule rule() { return PerAppAutomationSettings.DEFAULT; }

    // ---- Cards ----

    private void cards() {
        PerAppAutomationSettings.Rule gesture = rule().withGesture(M, MEDIA);
        String multi = PerAppAutomationsActivity.summary(CHROME, gesture, false, PerAppAutomationsActivity.TAB_MULTI);
        check(multi.contains("Gesture: Media") && multi.endsWith("(when fullscreen)"),
                "A Multi-window gesture mode without fullscreen on open says when it runs: " + multi);
        String opens = PerAppAutomationsActivity.summary(CHROME, gesture.withOpen(PerAppAutomationSettings.OPEN_FULLSCREEN),
                false, PerAppAutomationsActivity.TAB_MULTI);
        check(opens.contains("Gesture: Media") && !opens.contains("when fullscreen"),
                "With fullscreen on open it doesn't: " + opens);
        String recenter = PerAppAutomationsActivity.summary(CHROME, gesture.withOpen(PerAppAutomationSettings.OPEN_RECENTER),
                false, PerAppAutomationsActivity.TAB_MULTI);
        check(recenter.contains("(when fullscreen)"), "Recenter on open isn't fullscreen: " + recenter);
        String single = PerAppAutomationsActivity.summary(CHROME, rule().withGesture(S, MEDIA), false,
                PerAppAutomationsActivity.TAB_SINGLE);
        check(single.contains("Gesture: Media") && !single.contains("when fullscreen"),
                "Single-window's gesture mode runs while focused: " + single);
        String all = PerAppAutomationsActivity.summary(CHROME, gesture.withGesture(S, MEDIA), false,
                PerAppAutomationsActivity.TAB_ALL);
        check(all.equals("Gesture: Media"), "All keeps one gesture part when both modes set the same: " + all);
    }

    // ---- The editor ----

    private void editor() throws Exception {
        save(rule().withGesture(M, MEDIA).withGesture(S, MEDIA));
        Activity page = open();
        View decor = page.getWindow().getDecorView();
        try {
            click(decor, "automation-edit-multi");
            String line = text(decor, "automation-gesture-fullscreen");
            check(line.startsWith(PerAppAutomationsActivity.FULLSCREEN_MISSING)
                            && line.endsWith(PerAppAutomationsActivity.FULLSCREEN_FIX),
                    "Multi-window: the gesture mode says the app doesn't go fullscreen: " + line);
            View link = find(decor, "automation-gesture-fullscreen");
            check(link.isClickable() && link.getHeight() >= PodUi.dp(context, 32), "The line is a tappable link");
            capture("fullscreen-952-editor");
            click(decor, "automation-edit-single");
            check(text(decor, "automation-gesture-fullscreen").isEmpty(), "Single-window has no fullscreen line");
            click(decor, "automation-edit-multi");
            click(decor, "automation-gesture-fullscreen");
            check(text(decor, "automation-gesture-fullscreen").isEmpty(), "Make it fullscreen hides the line");
            check(find(decor, "automation-header-save").isShown(), "It's a change to save");
            capture("fullscreen-952-fixed");
            click(decor, "automation-header-save");
            long until = android.os.SystemClock.uptimeMillis() + 5000;
            while (openOf(CHROME) != PerAppAutomationSettings.OPEN_FULLSCREEN
                    && android.os.SystemClock.uptimeMillis() < until) android.os.SystemClock.sleep(100);
            check(openOf(CHROME) == PerAppAutomationSettings.OPEN_FULLSCREEN, "Save keeps When it opens: Make it fullscreen");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
        // Recenter view on open isn't fullscreen: the line comes back.
        save(rule().withGesture(M, MEDIA).withOpen(PerAppAutomationSettings.OPEN_RECENTER));
        page = open();
        decor = page.getWindow().getDecorView();
        try {
            click(decor, "automation-edit-multi");
            check(text(decor, "automation-gesture-fullscreen").startsWith(PerAppAutomationsActivity.FULLSCREEN_MISSING),
                    "With Recenter view on open the line shows");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- A group that makes its apps fullscreen ----

    private void group() throws Exception {
        save(rule().withGesture(M, MEDIA));
        check(AutomationGroups.save(context, new AutomationGroups.Group("g1", "Video apps", true, "", List.of(CHROME),
                rule().withOpen(PerAppAutomationSettings.OPEN_FULLSCREEN))), "Save a group that makes its apps fullscreen");
        Activity page = open();
        View decor = page.getWindow().getDecorView();
        try {
            click(decor, "automation-edit-multi");
            check(text(decor, "automation-gesture-fullscreen").isEmpty(),
                    "The group's Make it fullscreen counts for the app");
            capture("fullscreen-952-group");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
        check(AutomationGroups.saveSkips(context, CHROME, Set.of(AutomationGroups.OPEN)), "Skip the group's fullscreen");
        page = open();
        decor = page.getWindow().getDecorView();
        try {
            click(decor, "automation-edit-multi");
            check(text(decor, "automation-gesture-fullscreen").startsWith(PerAppAutomationsActivity.FULLSCREEN_MISSING),
                    "Skipping the group's fullscreen brings the line back");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
        AutomationGroups.removeAll(context);
    }

    // ---- Helpers ----

    private void save(PerAppAutomationSettings.Rule next) {
        PerAppAutomationSettings.save(context, CHROME,
                PerAppAutomationSettings.load(context).getOrDefault(CHROME, PerAppAutomationSettings.DEFAULT), next);
    }

    private int openOf(String pkg) {
        return PerAppAutomationSettings.load(context).getOrDefault(pkg, PerAppAutomationSettings.DEFAULT).open();
    }

    private Activity open() {
        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, CHROME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        return page;
    }

    private static View find(View decor, String tag) {
        return decor.findViewWithTag(tag);
    }

    private String text(View decor, String tag) {
        String[] out = new String[1];
        inst.runOnMainSync(() -> {
            View view = decor.findViewWithTag(tag);
            out[0] = view instanceof TextView text && view.isShown()
                    ? text.getText().toString().replace(' ', ' ') : "";
        });
        return out[0];
    }

    private void click(View decor, String tag) {
        inst.runOnMainSync(() -> {
            View view = decor.findViewWithTag(tag);
            if (view == null) throw new AssertionError("Missing " + tag);
            view.performClick();
        });
        inst.waitForIdleSync();
    }

    private void capture(String name) throws java.io.IOException {
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(360L);
        Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) return;
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
