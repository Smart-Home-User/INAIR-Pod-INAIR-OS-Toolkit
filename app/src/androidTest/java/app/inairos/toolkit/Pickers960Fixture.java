package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.List;

/**
 * The pickers in 1, 2 or 3 columns (portrait 810, landscape 1440, widescreen 1920 px wide): Run
 * automation (the Launch app card, search, headings, dimmed and Off rows, an empty card with the Automations page),
 * the external action list (group headings over 2 or 3 columns; portrait keeps one list) and Launch app (Apps in
 * columns; Activities in two panes; the Cancel button on screen).
 */
final class Pickers960Fixture {
    private static final String PREFIX = "qa.pickers.app";
    private static final String[] NAMES = {"Zero", "One", "Two", "Three", "Four", "Five", "Six", "Seven"};
    private static final int S = PerAppAutomationSettings.SINGLE, M = PerAppAutomationSettings.MULTI;
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Pickers960Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Pickers960Fixture fixture = new Pickers960Fixture(inst);
        fixture.search();
        fixture.seed();
        try {
            fixture.dimming();
            fixture.automationPicker();
            fixture.emptyPicker();
            fixture.actionList();
            fixture.launchPicker();
        } finally {
            fixture.unseed();
        }
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    /** Columns the 960 pickers use at this emulator width. */
    static void checkShortcutIcons(Instrumentation inst) throws Exception {
        new Pickers960Fixture(inst).shortcutIcons();
    }

    private void shortcutIcons() throws Exception {
        Activity page = page();
        android.app.Dialog[] dialog = {null};
        String[] picked = {null};
        try {
            // Use a real Activities tab first; this assertion also runs against the previous APK.
            onPickerUi(() -> dialog[0] = LaunchTargetPicker.show(page, "Choose what opens", null, v -> {}));
            await("launch-target-app-grid");
            onPickerUi(() -> topWindowView(LaunchTargetPicker.Tab.ACTIVITIES).performClick());
            if (expectedColumns() > 1) {
                TextView heading = (TextView)await("launch-target-pane-title");
                onPickerUi(() -> check(hasIcon(heading,24), "Selected app heading has a 24 dp icon"));
            }
            onPickerUi(() -> dialog[0].dismiss());
            var clock = LaunchTarget.shortcut("com.google.android.deskclock", "alarm", "Display alarm");
            var saved = LaunchTarget.shortcut("com.android.settings", "display", "Display settings");
            var data = List.of(clock, saved,
                    LaunchTarget.shortcut(saved.packageName, "wifi", "Wi-Fi settings"),
                    LaunchTarget.shortcut(saved.packageName, "bluetooth", "Bluetooth settings"),
                    LaunchTarget.shortcut(saved.packageName, "sound", "Sound settings"));
            // Only the published shortcut data is synthetic. Navigation and callbacks use the shared dialog.
            onPickerUi(() -> dialog[0] = LaunchTargetPicker.show(page, "Choose shortcut", saved.encode(),
                    value -> picked[0] = value, true, callback -> callback.accept(data)));
            if (expectedColumns() > 1) {
                View other = await("launch-target-pane-app-" + clock.packageName);
                onPickerUi(other::performClick);
                View owner = await("launch-target-pane-app-" + saved.packageName);
                onPickerUi(owner::performClick);
                TextView title = (TextView) await("launch-target-pane-title");
                onPickerUi(() -> {
                    check(hasIcon(title, 24) && title.isAccessibilityHeading(), "Shortcut heading icon and accessibility");
                    check(title.getText().toString().equals(appName(saved.packageName)), "Heading changes with the app");
                });
            }
            android.widget.LinearLayout list = (android.widget.LinearLayout) await("launch-target-shortcuts");
            onPickerUi(() -> {
                check(list.getChildCount() == 4 && list.getShowDividers() == android.widget.LinearLayout.SHOW_DIVIDER_MIDDLE,
                        "Four shortcuts share one list with dividers only between them");
                View bluetooth = list.getChildAt(0);
                View display = list.getChildAt(1);
                check(bluetooth.getContentDescription().toString().startsWith("Bluetooth settings")
                        && display.getContentDescription().toString().startsWith("Display settings"),
                        "Rows belong to Settings and follow the shortcut order");
                check(bluetooth.getBottom() <= display.getTop() && bluetooth.getHeight() >= PodUi.dp(page, 48),
                        "Rows remain separate full-sized targets");
                bluetooth.setHovered(true);
                check(bluetooth.isHovered() && !bluetooth.isSelected() && display.isSelected()
                        && ownerLabel(display, "✓") != null && ownerLabel(bluetooth, "✓") == null,
                        "Hover leaves the checkmark on the saved shortcut");
            });
            capture("shortcut-detail-1019");
            onPickerUi(() -> {
                View first = list.getChildAt(0);
                first.setHovered(false);
                check(first.requestFocusFromTouch() && first.hasFocus() && !first.isSelected(),
                        "D-pad focus can move independently of the saved shortcut");
            });
            inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_DOWN);
            onPickerUi(() -> check(list.getChildAt(1).hasFocus() && list.getChildAt(1).isSelected(),
                    "Down moves to the next shortcut"));
            onPickerUi(() -> findSearch(dialog[0].getWindow().getDecorView()).setText("display"));
            ViewGroup results = (ViewGroup) await("launch-target-results");
            onPickerUi(() -> {
                check(results.getChildCount() == 2, "Search finds both publishers");
                for (int index = 0; index < results.getChildCount(); index++) {
                    View row = results.getChildAt(index);
                    boolean isClock = row.getContentDescription().toString().startsWith("Display alarm");
                    TextView byline = ownerLabel(row, appName(isClock ? clock.packageName : saved.packageName));
                    check(byline != null && hasIcon(byline, 20), "Search result identifies its publisher with a 20 dp icon");
                    check(row.isFocusable() && row.isClickable() && row.isSelected() == !isClock,
                            "Only the saved shortcut is selected and both results can receive focus");
                }
            });
            capture("shortcut-search-1019");
            onPickerUi(() -> {
                View row = results.getChildAt(0);
                if (!row.getContentDescription().toString().startsWith("Display alarm")) row = results.getChildAt(1);
                check(row.requestFocusFromTouch() && row.hasFocus(), "Shortcut result takes D-pad focus");
            });
            inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_CENTER);
            inst.waitForIdleSync();
            check(clock.encode().equals(picked[0]) && !dialog[0].isShowing(), "Selection returns the original shortcut identity");
            picked[0] = null;
            onPickerUi(() -> {
                dialog[0]=LaunchTargetPicker.show(page,"Choose what opens",clock.encode(),v -> picked[0]=v,false,
                        callback -> callback.accept(data));
                View cancel = dialog[0].findViewById(android.R.id.content).findViewWithTag("launch-target-cancel");
                cancel.performClick();
            });
            check(picked[0]==null && !dialog[0].isShowing(),"Cancel preserves the saved choice");
        } finally {
            onPickerUi(() -> { if (dialog[0]!=null) dialog[0].dismiss(); page.finish(); });
        }
    }

    private void onPickerUi(Runnable action) {
        Throwable[] failure = {null};
        inst.runOnMainSync(() -> {
            try { action.run(); }
            catch (Throwable error) { failure[0] = error; }
        });
        if (failure[0] != null) throw new AssertionError(failure[0]);
    }

    private boolean hasIcon(TextView view,int sizeDp) {
        android.graphics.drawable.Drawable icon=view.getCompoundDrawablesRelative()[0];
        int size=Math.round(context.getResources().getDisplayMetrics().density*sizeDp);
        return icon!=null && icon.getBounds().width()==size && icon.getBounds().height()==size;
    }

    private String appName(String pkg) {
        android.content.pm.PackageManager pm=context.getPackageManager();
        try { return pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString(); }
        catch (android.content.pm.PackageManager.NameNotFoundException missing) { return pkg; }
    }

    private static TextView ownerLabel(View v,String name) {
        if (v instanceof TextView text && text.getText().toString().startsWith(name)) return text;
        if (v instanceof ViewGroup g) for (int i=0;i<g.getChildCount();i++) {
            TextView match=ownerLabel(g.getChildAt(i),name);
            if(match!=null) return match;
        }
        return null;
    }

    private static EditText findSearch(View v) {
        if(v instanceof EditText search) return search;
        if(v instanceof ViewGroup g) for(int i=0;i<g.getChildCount();i++) {
            EditText found=findSearch(g.getChildAt(i));
            if(found!=null) return found;
        }
        return null;
    }

    private int expectedColumns() {
        int width = context.getResources().getDisplayMetrics().widthPixels;
        return width <= 900 ? 1 : width <= 1500 ? 2 : 3;
    }

    // ---- Pure search ----

    private void search() {
        check(AutomationPicker.matches("When App Three opens", "", "three"), "A word anywhere in the name");
        check(AutomationPicker.matches("When App Three opens", "", "opens wh"), "Words in any order");
        check(AutomationPicker.matches("Movie night", "Simple Notes", "notes"), "A named automation by its app");
        check(!AutomationPicker.matches("When App Three opens", "", "hree"), "Only word starts");
        check(AutomationPicker.matches("Anything", "", "  "), "An empty search shows everything");
        check(LaunchTargetPicker.matches("Simple Notes", "notes"), "Launch app finds the second word");
        check(!LaunchTargetPicker.matches("Simple Notes", "otes"), "Launch app: word starts only");
    }

    // ---- Sample automations ----

    private String key(int i) { return PREFIX + i; }

    private void seed() {
        for (int i = 0; i < NAMES.length; i++) {
            PerAppAutomationSettings.Rule rule = i == 7
                    ? PerAppAutomationSettings.DEFAULT.withLayout(M, AppPreferences.WindowLayout.LANDSCAPE)
                    : PerAppAutomationSettings.DEFAULT.withLayout(S, AppPreferences.WindowLayout.LANDSCAPE);
            check(PerAppAutomationSettings.save(context, key(i), PerAppAutomationSettings.DEFAULT, rule), "Sample " + i);
            AutomationNames.set(context, key(i), "When App " + NAMES[i] + " opens");
        }
        check(PerAppAutomationSettings.setTurnedOff(context, key(5), true), "Turn one off");
    }

    private void unseed() {
        PerAppAutomationSettings.setTurnedOff(context, key(5), false);
        for (int i = 0; i < NAMES.length; i++) {
            PerAppAutomationSettings.Rule now = PerAppAutomationSettings.load(context)
                    .getOrDefault(key(i), PerAppAutomationSettings.DEFAULT);
            PerAppAutomationSettings.save(context, key(i), now, PerAppAutomationSettings.DEFAULT);
            AutomationNames.set(context, key(i), "");
        }
    }

    private void dimming() {
        AutomationPicker.Row single = row(AutomationPicker.rows(context, ExternalShortcutPolicy.SINGLE), key(7));
        AutomationPicker.Row multi = row(AutomationPicker.rows(context, ExternalShortcutPolicy.MULTI), key(7));
        AutomationPicker.Row any = row(AutomationPicker.rows(context, ExternalShortcutPolicy.UNKNOWN), key(7));
        check(single != null && !single.setHere(), "A Multi-window-only automation is dimmed for Single-window");
        check(multi != null && multi.setHere() && any != null && any.setHere(), "...not for Multi-window or no mode");
        check("Nothing set for Single-window".equals(AutomationPicker.modeNote(ExternalShortcutPolicy.SINGLE)),
                "The dimmed note names the window mode");
        AutomationPicker.Row off = row(AutomationPicker.rows(context, ExternalShortcutPolicy.SINGLE), key(5));
        check(off != null && off.choice().off(), "A turned-off automation is marked off");
    }

    private static AutomationPicker.Row row(List<AutomationPicker.Row> rows, String key) {
        for (AutomationPicker.Row row : rows) if (row.choice().key().equals(key)) return row;
        return null;
    }

    // ---- Run automation ----

    private Activity page() {
        Activity page = inst.startActivitySync(new Intent(context, ButtonRemappingActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        return page;
    }

    private void close(Activity page) {
        inst.runOnMainSync(page::finish);
        inst.waitForIdleSync();
    }

    private void automationPicker() throws Exception {
        Activity page = page();
        try {
            inst.runOnMainSync(() -> AutomationPicker.show(page, "Choose an automation for Single-window", key(2),
                    ExternalShortcutPolicy.SINGLE, k -> {}));
            View grid = await("automation-picker-grid-apps");
            check(grid instanceof ViewGroup group && group.getChildCount() >= NAMES.length, "Apps in a grid");
            ViewGroup apps = (ViewGroup) grid;
            int[] tops = new int[2];
            inst.runOnMainSync(() -> { tops[0] = apps.getChildAt(0).getTop(); tops[1] = apps.getChildAt(1).getTop(); });
            check(expectedColumns() == 1 ? tops[1] > tops[0] : tops[1] == tops[0],
                    "Rows side by side in landscape and widescreen, stacked in portrait");
            check(global("automation-picker-heading-apps") != null, "The Apps heading");
            check(global("automation-picker-search") != null, "Search shows with 7 or more automations");
            boolean[] states = new boolean[4];
            inst.runOnMainSync(() -> {
                View chosen = global("automation-picker-row-" + key(2));
                states[0] = chosen != null && chosen.isSelected();
                states[1] = global("automation-picker-off-" + key(5)) != null;
                states[2] = global("automation-picker-note-" + key(7)) != null;
                states[3] = global("automation-picker-note-" + key(1)) == null;
            });
            check(states[0], "The current automation is selected");
            check(states[1], "Off on the turned-off automation");
            check(states[2] && states[3], "Only the Multi-window-only automation is dimmed with a note");
            checkOnScreen("automation-picker-cancel");
            capture("pickers-960-automation");
            inst.runOnMainSync(() -> ((EditText) global("automation-picker-search")).setText("seven app"));
            inst.waitForIdleSync();
            String[] count = new String[1];
            boolean[] filtered = new boolean[1];
            inst.runOnMainSync(() -> {
                // (Typing collapses the lines above the results, the count among them: read it hidden.)
                View counter = global("automation-picker").findViewWithTag("automation-picker-count");
                count[0] = counter instanceof TextView text ? String.valueOf(text.getText()) : "";
                filtered[0] = global("automation-picker-row-" + key(7)) != null
                        && global("automation-picker-row-" + key(3)) == null;
            });
            check(count[0].startsWith("1 of "), "Search counts its matches: " + count[0]);
            check(filtered[0], "Words in any order find the one automation");
        } finally {
            close(page);
        }
    }

    private void emptyPicker() throws Exception {
        Activity page = page();
        try {
            inst.runOnMainSync(() -> AutomationPicker.show(page, "Choose an automation for Single-window", null,
                    ExternalShortcutPolicy.SINGLE, List.of(), k -> {}));
            View title = await("automation-picker-empty-title");
            String[] text = new String[2];
            inst.runOnMainSync(() -> {
                // (Reading text keeps its last two words together with a no-break space.)
                text[0] = String.valueOf(((TextView) title).getText()).replace(' ', ' ');
                View open = global("automation-picker-open");
                text[1] = open instanceof TextView button ? String.valueOf(button.getText()).replace(' ', ' ') : null;
            });
            check(AutomationPicker.EMPTY_TITLE.equals(text[0]), "No automations: says so");
            check(AutomationPicker.OPEN_AUTOMATIONS.equals(text[1]), "...and offers the Automations page");
            capture("pickers-960-empty");
        } finally {
            close(page);
        }
    }

    // ---- The action list ----

    private void actionList() throws Exception {
        Method show = ButtonRemappingActivity.class.getDeclaredMethod("showActionChoices", boolean.class, int.class);
        show.setAccessible(true);
        Activity page = page();
        try {
            Exception[] failure = new Exception[1];
            inst.runOnMainSync(() -> {
                try { show.invoke(page, true, 1); } catch (Exception e) { failure[0] = e; }
            });
            if (failure[0] != null) throw failure[0];
            await("shortcut-menu-choice-0");
            View launch = global("shortcut-menu-grid-" + ShortcutActionMenu.SECTION_LAUNCH);
            if (expectedColumns() == 1) {
                check(launch == null, "Portrait keeps the one-column list");
            } else {
                check(launch instanceof ViewGroup, "Landscape and widescreen: the actions in columns");
                ViewGroup group = (ViewGroup) launch;
                int[] tops = new int[2];
                inst.runOnMainSync(() -> { tops[0] = group.getChildAt(0).getTop(); tops[1] = group.getChildAt(1).getTop(); });
                check(tops[0] == tops[1], "Two actions side by side");
                boolean[] headings = new boolean[1];
                inst.runOnMainSync(() -> headings[0] = hasText(ShortcutActionMenu.HEADING_LAUNCH)
                        && hasText(ShortcutActionMenu.HEADING_CONTROLS));
                check(headings[0], "Group headings over the columns");
            }
            int which=ShortcutActionChoices.choices(true,ExternalShortcutPolicy.MULTI,1)
                    .indexOf(AppPreferences.ShortcutAction.WINDOW_CONTROLS);
            check(which>=0,"Window controls in action list");
            inst.runOnMainSync(()->{
                for (int index=0;index<50;index++){
                    View item=global("shortcut-menu-choice-"+index);
                    if(item==null)break;
                    if(!item.isClickable()||!item.isFocusable()||item.getHeight()<PodUi.dp(context,48)
                         || !PodUi.hasHoverState(item.getBackground()))failure[0]=new Exception("Missing full row target or hover "+index);
                }
                global("shortcut-menu-choice-1").setHovered(true);
            });
            if(failure[0]!=null)throw failure[0];
            capture("pickers-960-actions");
            // Staging still moves the check mark (Window / Display Controls: no follow-up picker).
            inst.runOnMainSync(() -> global("shortcut-menu-choice-"+which).performClick());
            inst.waitForIdleSync();
            boolean[] staged = new boolean[1];
            inst.runOnMainSync(() -> staged[0] = global("shortcut-menu-choice-"+which).isSelected()
                    && !global("shortcut-menu-choice-0").isSelected());
            check(staged[0], "Tapping an action moves the check mark");
            checkOnScreen("shortcut-menu-done");
            capture("pickers-960-selected");
        } finally {
            close(page);
        }
    }

    // ---- Launch app ----

    private void launchPicker() throws Exception {
        Activity page = page();
        try {
            inst.runOnMainSync(() -> LaunchTargetPicker.show(page, "Choose what opens in Multi-window", null, t -> {}));
            View grid = await("launch-target-app-grid");
            ViewGroup apps = (ViewGroup) grid;
            int[] tops = new int[2];
            inst.runOnMainSync(() -> { tops[0] = apps.getChildAt(0).getTop(); tops[1] = apps.getChildAt(1).getTop(); });
            check(expectedColumns() == 1 ? tops[1] > tops[0] : tops[1] == tops[0], "Apps in 1, 2 or 3 columns");
            checkOnScreen("launch-target-cancel");
            capture("pickers-960-launch-apps");
            inst.runOnMainSync(() -> {
                View tab = topWindowView(LaunchTargetPicker.Tab.ACTIVITIES);
                if (tab != null) tab.performClick();
            });
            long until = android.os.SystemClock.uptimeMillis() + 15_000;
            View found = null;
            boolean onePane = expectedColumns() == 1;
            while (android.os.SystemClock.uptimeMillis() < until) {
                View[] seen = new View[1];
                inst.runOnMainSync(() -> {
                    if (!onePane) seen[0] = global("launch-target-pane-items");
                    else if (!hasText("Loading activities…")) seen[0] = global("launch-target-cancel");
                });
                if (seen[0] != null) { found = seen[0]; break; }
                android.os.SystemClock.sleep(200);
            }
            check(found != null, "Activities loaded");
            boolean[] panes = new boolean[2];
            inst.runOnMainSync(() -> {
                panes[0] = global("launch-target-panes") != null;
                View title = global("launch-target-pane-title");
                panes[1] = title instanceof TextView text && text.getText().length() > 0;
            });
            if (expectedColumns() == 1) check(!panes[0], "Portrait keeps apps opening in place");
            else check(panes[0] && panes[1], "Landscape and widescreen: apps left, the chosen app's activities right");
            capture("pickers-960-launch-panes");
        } finally {
            close(page);
        }
    }

    // ---- Helpers ----

    private View await(String tag) {
        long until = android.os.SystemClock.uptimeMillis() + 4000;
        View[] found = new View[1];
        while (android.os.SystemClock.uptimeMillis() < until) {
            inst.runOnMainSync(() -> found[0] = global(tag));
            if (found[0] != null) return found[0];
            android.os.SystemClock.sleep(100);
        }
        throw new AssertionError("Shown: " + tag);
    }

    /** The view's bottom edge is on screen (the dialog fits below the window's top bar). */
    private void checkOnScreen(String tag) {
        int[] bottom = new int[1];
        inst.runOnMainSync(() -> {
            View view = global(tag);
            int[] at = new int[2];
            view.getLocationOnScreen(at);
            bottom[0] = at[1] + view.getHeight();
        });
        android.util.DisplayMetrics real = new android.util.DisplayMetrics();
        context.getSystemService(android.view.WindowManager.class).getDefaultDisplay().getRealMetrics(real);
        check(bottom[0] <= real.heightPixels, tag + " is on screen (" + bottom[0] + " of " + real.heightPixels + ")");
    }

    private static boolean hasText(String text) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews())
            if (window.isShown() && findText(window, text)) return true;
        return false;
    }

    private static boolean findText(View view, String text) {
        if (view instanceof TextView label && view.isShown()
                && text.equals(String.valueOf(label.getText()).replace(' ', ' '))) return true;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) if (findText(group.getChildAt(i), text)) return true;
        return false;
    }

    private static View topWindowView(Object tag) {
        List<View> windows = android.view.inspector.WindowInspector.getGlobalWindowViews();
        for (int i = windows.size() - 1; i >= 0; i--) {
            View window = windows.get(i);
            if (!window.isShown()) continue;
            View found = window.findViewWithTag(tag);
            if (found != null) return found;
        }
        return null;
    }

    private static View global(String tag) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            if (!window.isShown()) continue;
            View found = window.findViewWithTag(tag);
            if (found != null && found.isShown()) return found;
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
