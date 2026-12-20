package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.SystemClock;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

/**
 * The action list names a saved target only under the action that uses it, and the line above the tabs says which
 * combination is open. Synthetic shortcuts only: no service, privileged calls or Pod settings.
 */
final class Checks1235 {
    private static final String SETTINGS = "com.android.settings";
    private static final String REMOTE = "ir:1|vol_up";
    private static final AppPreferences.ShortcutAction LAUNCH = AppPreferences.ShortcutAction.LAUNCH_APP,
            RUN = AppPreferences.ShortcutAction.RUN_AUTOMATION, SEND = AppPreferences.ShortcutAction.SEND_IR,
            DRAWER = AppPreferences.ShortcutAction.APP_DRAWER;
    private final Instrumentation inst;
    private final Context app;
    private final int width;
    private int checks;

    private Checks1235(Instrumentation inst) {
        this.inst = inst;
        app = inst.getTargetContext();
        width = app.getResources().getDisplayMetrics().widthPixels;
    }

    static String run(Instrumentation inst, String part) throws Exception {
        Checks1235 test = new Checks1235(inst);
        inst.waitForIdleSync();
        Context app = inst.getTargetContext();
        Checks1116.stopControls(app);
        if (!SettingsBackup.canRestore(app)) throw new AssertionError("Toolkit's service must be stopped");
        var before = SettingsBackup.capture(app);
        try {
            switch (part) {
                case "card" -> test.cards();
                case "hint" -> test.hints();
                default -> throw new AssertionError(part);
            }
        } finally {
            SettingsBackup.restore(app, before);
        }
        return test.checks + " " + part + " checks at " + test.width + " px";
    }

    private void onMain(Runnable step) {
        Throwable[] failure = new Throwable[1];
        inst.runOnMainSync(() -> {
            try {
                step.run();
            } catch (Throwable error) {
                failure[0] = error;
            }
        });
        if (failure[0] instanceof Error error) throw error;
        if (failure[0] instanceof RuntimeException error) throw error;
    }

    private void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what + " (" + width + " px)");
        checks++;
    }

    private static String plain(CharSequence text) {
        return text == null ? "" : text.toString().replace('\u00a0', ' ').replace('\u2002', ' ').replace('\n', ' ');
    }

    // ---- one saved target, one name --------------------------------------------------------------------------------------
    private void cards() throws Exception {
        String activity = LaunchTarget.activity(SETTINGS, "com.android.settings.Settings").encode(),
                shortcut = LaunchTarget.shortcut(SETTINGS, "example", "Example shortcut").encode();
        Object[][] cases = {{SEND, REMOTE}, {LAUNCH, SETTINGS}, {LAUNCH, activity}, {LAUNCH, shortcut}, {RUN, SETTINGS}};
        for (int source : new int[]{ExternalShortcutPolicy.LONG_HOME, ExternalShortcutPolicy.CENTER_HOME, ExternalShortcutPolicy.BOTTOM_HOLD})
            for (Object[] one : cases) button(source, (AppPreferences.ShortcutAction) one[0], (String) one[1]);
        for (Object[] one : cases) drawing((AppPreferences.ShortcutAction) one[0], (String) one[1]);
    }

    private void button(int source, AppPreferences.ShortcutAction chosen, String target) throws Exception {
        boolean[] all = {true, true, true, true};
        onMain(() -> AppPreferences.saveShortcutSlots(app, source, codes(chosen), targets(target), targets(""), all, new boolean[4]));
        Activity page = open(new Intent(app, ButtonRemappingActivity.class));
        try {
            var show = ButtonRemappingActivity.class.getDeclaredMethod("showActionChoices", boolean.class, int.class);
            show.setAccessible(true);
            onMain(() -> call(() -> show.invoke(page, true, source)));
            names("Button " + source, source, chosen, target);
            onMain(() -> {
                for (int slot : ShortcutSlots.ALL) check(AppPreferences.getExternalAppPackage(app, slot, source).equals(target),
                        "Looking changes nothing that is saved");
            });
        } finally {
            close(page);
        }
    }

    private void drawing(AppPreferences.ShortcutAction chosen, String target) throws Exception {
        float[] sample = new float[DrawGestureMatcher.POINTS * 2];
        for (int i = 0; i < sample.length; i++) sample[i] = (float) i / sample.length;
        var gesture = new DrawGestureStore.Gesture(1235, "Example", true, 1, codes(chosen), targets(target), new float[][]{sample},
                DrawGestureStore.RUN_RELEASE);
        Activity page = open(new Intent(app, DrawGesturesActivity.class));
        try {
            java.lang.reflect.Method show = null;
            for (var method : DrawGesturesActivity.class.getDeclaredMethods()) if (method.getName().equals("chooseActions")) show = method;
            show.setAccessible(true);
            java.lang.reflect.Method open = show;
            onMain(() -> call(() -> open.invoke(page, gesture, null)));
            names("Draw", ShortcutActionChoices.DRAW, chosen, target);
        } finally {
            close(page);
        }
    }

    private void names(String where, int source, AppPreferences.ShortcutAction chosen, String target) {
        SystemClock.sleep(350L);
        for (int slot : new int[]{1, 0, 2, 3}) {
            tab(slot);
            onMain(() -> {
                View list = picker();
                for (var action : new AppPreferences.ShortcutAction[]{LAUNCH, RUN, SEND}) {
                    String said = first(row(list, slot, source, action));
                    check(said.equals(action.label) == (action != chosen),
                            where + ", " + ShortcutSlots.title(slot) + " with " + chosen.label + " " + target + ": the "
                                    + action.label + " card says '" + said + "'");
                }
            });
        }
        // Choosing something else leaves no old name behind in that combination, and the others keep theirs.
        onMain(() -> row(picker(), 3, source, DRAWER).performClick());
        SystemClock.sleep(150L);
        onMain(() -> {
            String said = first(row(picker(), 3, source, chosen));
            check(said.equals(chosen.label), where + ": after choosing App drawer the old card says '" + said + "'");
        });
        tab(1);
        onMain(() -> check(!first(row(picker(), 1, source, chosen)).equals(chosen.label), where + ": the other combinations keep their name"));
    }

    private static int[] codes(AppPreferences.ShortcutAction action) { return new int[]{action.code, action.code, action.code, action.code}; }

    private static String[] targets(String target) { return new String[]{target, target, target, target}; }

    /** A card's name without the line under it. */
    private static String first(View row) {
        String said = plain(row.getContentDescription());
        int at = said.indexOf(", Runs one of");
        if (at < 0) at = said.indexOf(", Choose a saved");
        if (at < 0) at = said.indexOf(", Needs a compatible");
        return at < 0 ? said : said.substring(0, at);
    }

    private static View row(View list, int slot, int source, AppPreferences.ShortcutAction action) {
        return list.findViewWithTag("shortcut-menu-choice-" + ShortcutActionChoices.slotChoices(slot, source).indexOf(action));
    }

    private void tab(int slot) {
        onMain(() -> picker().findViewWithTag((slot & 1) != 0 ? "shortcut-single" : "shortcut-multi").performClick());
        onMain(() -> picker().findViewWithTag((slot & 2) != 0 ? "shortcut-3d" : "shortcut-2d").performClick());
        SystemClock.sleep(120L);
    }

    private static View picker() {
        for (View root : android.view.inspector.WindowInspector.getGlobalWindowViews())
            if (root.findViewWithTag("shortcut-menu-mode-tabs") != null) return root;
        throw new AssertionError("The action list isn't open");
    }

    private interface Step { void run() throws Exception; }

    private static void call(Step step) {
        try {
            step.run();
        } catch (java.lang.reflect.InvocationTargetException error) {
            throw new AssertionError(error.getCause());
        } catch (Exception error) {
            throw new AssertionError(error);
        }
    }

    // ---- the line above the tabs ------------------------------------------------------------------------------------------
    private static final String EACH = "You can set each combination separately.", EACH_SHORT = "Set each combination separately.",
            SHARED = "Used in both window modes.";

    private void hints() throws Exception {
        pickerHints();
        editorHints();
    }

    private void pickerHints() throws Exception {
        Activity page = open(new Intent(app, ButtonRemappingActivity.class));
        try {
            var show = ButtonRemappingActivity.class.getDeclaredMethod("showActionChoices", boolean.class, int.class);
            show.setAccessible(true);
            onMain(() -> call(() -> show.invoke(page, true, ExternalShortcutPolicy.BOTTOM_HOLD)));
            SystemClock.sleep(350L);
            for (int slot : new int[]{1, 0, 2, 3}) {
                tab(slot);
                String window = (slot & 1) != 0 ? "Single" : "Multi", display = (slot & 2) != 0 ? "3D" : "2D";
                if (slot == 1) save(picker(), "hint-picker");
                onMain(() -> hint(picker(), window + "-window", window, display, EACH, EACH_SHORT,
                        picker().findViewWithTag("shortcut-single"), "Action list"));
            }
        } finally {
            close(page);
        }
    }

    private void editorHints() throws Exception {
        onMain(() -> check(AutomationGroups.save(app, new AutomationGroups.Group("g1", "Videos", true, "", List.of(SETTINGS),
                PerAppAutomationSettings.DEFAULT)), "Example group"));
        for (String kind : new String[]{"app", "group", "connect", "mode3d"}) {
            Intent intent = new Intent(app, PerAppAutomationsActivity.class);
            if (kind.equals("app")) intent.putExtra("automation_package", SETTINGS);
            Activity page = open(intent);
            try {
                SystemClock.sleep(300L);
                if (kind.equals("group")) {
                    var edit = PerAppAutomationsActivity.class.getDeclaredMethod("openGroupEditor", String.class);
                    edit.setAccessible(true);
                    onMain(() -> call(() -> edit.invoke(page, "g1")));
                } else if (!kind.equals("app")) press(page, "automation-" + kind + "-card");
                String[] second = kind.equals("connect") ? new String[]{"Connects", "Disconnects"}
                        : kind.equals("mode3d") ? new String[]{"Starts", "Ends"} : new String[]{"Opens", "Closes"};
                for (String event : second) {
                    press(page, "automation-edit-" + event.toLowerCase(java.util.Locale.ROOT));
                    if (event.equals("Disconnects")) {
                        onMain(() -> hint(root(page), "", "", event, SHARED, SHARED, root(page).findViewWithTag("automation-trigger-tabs"), kind));
                        save(root(page), "hint-" + kind + "-" + event);
                        continue;
                    }
                    for (String window : new String[]{"Single", "Multi"}) {
                        press(page, "automation-edit-" + window.toLowerCase(java.util.Locale.ROOT));
                        onMain(() -> hint(root(page), window + "-window", window + "-window", event, EACH, EACH_SHORT,
                                root(page).findViewWithTag("automation-editor-tabs"), kind));
                    }
                    if (event.equals(second[0])) save(root(page), "hint-" + kind);
                }
            } finally {
                close(page);
            }
        }
    }

    private void press(Activity page, String tag) {
        onMain(() -> {
            View view = root(page).findViewWithTag(tag);
            check(view != null && view.isShown(), tag + " is there");
            view.performClick();
        });
        SystemClock.sleep(250L);
    }

    private void hint(View root, String window, String brief, String second, String each, String small, View tabs, String where) {
        View found = root.findViewWithTag("setup-hint");
        where += ", " + window + " " + second;
        check(found instanceof TextView && found.isShown(), where + ": a line above the tabs says what is being set up");
        TextView line = (TextView) found;
        String names = window.isEmpty() ? second : window + " \u00b7 " + second, short_ = window.isEmpty() ? second : brief + " \u00b7 " + second;
        String said = plain(line.getText());
        Layout layout = line.getLayout();
        boolean one = said.equals("Setting up " + names + ". " + each);
        check(one || line.getWidth() < PodUi.dp(line.getContext(), 440) && (said.equals("Setting up " + names + " " + small) || said.equals("Setting up " + short_ + " " + small)),
                where + ": it says '" + said + "' in " + line.getWidth() + " of " + PodUi.dp(line.getContext(), 440) + " px, text " + line.getTextSize());
        check(plain(line.getContentDescription()).equals("Setting up " + names + ". " + each), where + ": and reads it in full");
        check(layout.getLineCount() <= (one ? 1 : 2), where + ": on " + layout.getLineCount() + " lines");
        for (int i = 0; i < layout.getLineCount(); i++)
            check(layout.getEllipsisCount(i) == 0 && layout.getLineWidth(i) <= line.getWidth() - line.getPaddingLeft() - line.getPaddingRight() + 1,
                    where + ": nothing is cut");
        check(layout.getHeight() + line.getPaddingTop() + line.getPaddingBottom() <= line.getHeight(), where + ": and it fits its box");
        check(!line.isClickable() && !line.isFocusable(), where + ": it isn't a control");
        Rect box = bounds(line), below = bounds(tabs);
        check(box.bottom < below.top && below.top - box.bottom <= PodUi.dp(app, 40), where + ": right above the tabs, " + box + " and " + below);
        check(Math.abs(box.left - below.left) <= PodUi.dp(app, 6), where + ": on the tabs' left edge, " + box.left + " and " + below.left);
        Bitmap image = Bitmap.createBitmap(line.getWidth(), line.getHeight(), Bitmap.Config.ARGB_8888);
        line.draw(new Canvas(image));
        int top = image.getPixel(line.getWidth() / 2, 1), bottom = image.getPixel(line.getWidth() / 2, line.getHeight() - 2);
        image.recycle();
        check(window.isEmpty() ? teal(top) : blue(top), where + ": the top of its border has the window mode's blue, " + Integer.toHexString(top));
        check(teal(bottom), where + ": the bottom has the second tab's teal, " + Integer.toHexString(bottom));
    }

    private static boolean blue(int c) { return Color.blue(c) > 150 && Color.blue(c) - Color.green(c) > 35; }

    private static boolean teal(int c) { return Color.green(c) > 120 && Math.abs(Color.green(c) - Color.blue(c)) < 25 && Color.green(c) - Color.red(c) > 60; }

    private static Rect bounds(View view) {
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return new Rect(at[0], at[1], at[0] + view.getWidth(), at[1] + view.getHeight());
    }

    private Activity open(Intent intent) {
        Activity page = inst.startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        return page;
    }

    private void close(Activity page) {
        onMain(page::finish);
        inst.waitForIdleSync();
        SystemClock.sleep(150L);
    }

    private static View root(Activity page) { return page.getWindow().getDecorView(); }

    private void save(View view, String name) throws Exception {
        Bitmap image = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        onMain(() -> view.draw(new Canvas(image)));
        try (FileOutputStream out = new FileOutputStream(new File(app.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }
}
