package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

/**
 * Window position and Recenter view wording: {@code words} reads every page, menu, search and popup that has it, and
 * {@code panel} measures and draws the glasses popup's App windows list with its longest lines.
 */
final class Checks1241 {
    private static final String CHROME = "com.android.chrome", CENTER = "Center & recenter view", WARNING = "Another pinned window stays at the top";
    private static final String HINT_TOP = "Pins the app's window at the top, centered above the other app windows. Look up to see it, or drag down the mini bar under your app windows if your display doesn't support 3DoF.",
            HINT_BOTTOM = "Moves the app's window to the middle of the bottom row, even if it was pinned at the top. It doesn't recenter the view.",
            HINT_AMBER = "INAIR keeps one window pinned at a time, so Toolkit briefly pins the app's window to move it. Another window that was pinned at the top gets pinned again.",
            HINT_CENTER = "Moves the app's window to the middle of the row and centers the view in front of you. If it was pinned at the top, it gets unpinned first.",
            HINT_VIEW = "Every window stays where it was. Only the view gets centered in front of you.";
    private final Instrumentation inst;
    private final Context app;
    private final int width;
    private final List<String> problems = new ArrayList<>();
    private int checked;

    private Checks1241(Instrumentation inst) {
        this.inst = inst;
        app = inst.getTargetContext();
        width = app.getResources().getDisplayMetrics().widthPixels;
    }

    static String run(Instrumentation inst, String part) throws Exception {
        Checks1241 checks = new Checks1241(inst);
        if ("panel".equals(part)) checks.ui(() -> { checks.panel(); return null; }); else checks.words();
        if (!checks.problems.isEmpty()) throw new AssertionError(checks.problems.size() + " of " + checks.checked + ": " + String.join(" | ", checks.problems));
        return checks.checked + " checks";
    }

    private void check(boolean ok, String problem) {
        checked++;
        if (!ok) problems.add(problem);
    }
    private void same(String want, Object got, String where) { check(want.equals(got), where + " says \"" + got + "\""); }

    // ---- words -------------------------------------------------------------------------------------------------------

    private void words() throws Exception {
        editor();
        String page = pageText("WindowPositionAppsActivity");
        for (String line : new String[]{"Moves an app's window once, when it opens in Multi-window.", "Top center: Pins the app's window above the others",
                "Bottom center: Moves the app's window to the bottom row", CENTER + ": Centers the app's window and the view"})
            check(page.contains(line), "Window position doesn't say \"" + line + "\"");
        check(!page.contains("recenter all"), "Window position keeps the old name");
        picker();
        Map<String, String> all = AllSettingsCatalog.DESCRIPTIONS;
        same("Where an app's window goes when it opens in Multi-window: top center, bottom center, or center & recenter view.", all.get("Window position"), "All settings, Window position");
        same("A button, touch zone or drawn gesture that pins the focused window at the top center.", all.get("Pin window at top center"), "All settings, Pin window");
        same("A button, touch zone or drawn gesture that moves the focused window to the middle of the bottom row.", all.get("Move window to bottom center"), "All settings, Move window");
        same("A button, touch zone or drawn gesture that moves the focused window to the middle and centers the view.", all.get("Center window & recenter view"), "All settings, Center window");
        for (Map.Entry<String, String> entry : all.entrySet())
            check(!(entry.getKey() + entry.getValue()).contains("recenter all") && !entry.getValue().contains("window in focus"), "All settings keeps old words: " + entry);
        for (String typed : new String[]{"center & recenter view", "center and recenter view", "center & recenter all", "center and recenter all", "recenter view"}) {
            check(found(typed, "Window position"), "Searching \"" + typed + "\" doesn't find Window position");
            check(found(typed, "Center window & recenter view"), "Searching \"" + typed + "\" doesn't find the button action");
        }
        check(found("recenter view", "Recenter view in a display automation"), "Searching recenter view doesn't find Recenter view");
        check(SettingsSearch.ENTRIES.stream().noneMatch(entry -> entry.title().contains("recenter all")), "A search result keeps the old name");
        for (String source : new String[]{"CENTER_WINDOW", "PIN_WINDOW_TOP", "WINDOW_BOTTOM_CENTER"})
            same(AppPreferences.ShortcutAction.valueOf(source).label, AppPreferences.HomeAction.valueOf(source).label, "Home's " + source);
        same("Center window & recenter view", AppPreferences.ShortcutAction.CENTER_WINDOW.label, "The button action");
        same(HINT_TOP.replace("the app's window", "the focused window"), ShortcutActionChoices.detail(AppPreferences.ShortcutAction.PIN_WINDOW_TOP, ShortcutActionChoices.DRAW), "The button action's full line");
        Map<String, byte[]> popups = ControllerFeedbackAssets.render(app);
        popup(popups, ControllerFeedbackAssets.RECENTER_REQUESTED, "Recentering view", "Your windows keep their places", PodUi.SUCCESS);
        popup(popups, ControllerFeedbackAssets.WINDOW_NEEDS_APP, "Window position works on app windows", "Focus an app window first", PodUi.WARNING);
    }

    private static boolean found(String typed, String title) { return SettingsSearch.search(typed).stream().anyMatch(entry -> entry.title().equals(title)); }
    private void popup(Map<String, byte[]> popups, String key, String title, String line, int color) {
        check(java.util.Arrays.equals(popups.get(key), ModeChipRenderer.render(app, title, line, color)), key + " doesn't say " + title + " / " + line);
    }

    /** The app's own card: each choice in the menu with its line, then the note under the row. */
    private void editor() throws Exception {
        PerAppAutomationSettings.Rule kept = PerAppAutomationSettings.load(app).getOrDefault(CHROME, PerAppAutomationSettings.DEFAULT);
        Activity page = null;
        try {
            check(PerAppAutomationSettings.save(app, CHROME, kept, PerAppAutomationSettings.DEFAULT), "The test rule wasn't saved");
            page = inst.startActivitySync(new Intent(app, PerAppAutomationsActivity.class).putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, CHROME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            inst.waitForIdleSync();
            View decor = page.getWindow().getDecorView();
            ui(() -> decor.findViewWithTag("automation-edit-multi").performClick());
            inst.waitForIdleSync();
            String[] want = {"Leave unchanged", "Top center\n" + HINT_TOP, "Bottom center\n" + HINT_BOTTOM + "\n" + HINT_AMBER, CENTER + "\n" + HINT_CENTER};
            open(decor, "automation-position-value");
            List<String> got = choices(decor, "automation-position-value");
            for (int i = 0; i < want.length; i++) same(want[i], i < got.size() ? got.get(i) : null, "Automations, choice " + i);
            int empty = ui(() -> {
                List<TextView> all = options(decor, "automation-position-value");
                View last = all.get(all.size() - 1), menu = (View) last.getParent(), scroller = (View) menu.getParent();
                return scroller.getHeight() - scroller.getPaddingTop() - scroller.getPaddingBottom() - last.getBottom() - menu.getPaddingBottom();
            });
            check(empty <= PodUi.dp(page, 4), "The menu has " + empty + " px of empty space under its last choice");
            shot("editor-menu");
            String[][] notes = {{"1", HINT_TOP, null}, {"2", HINT_BOTTOM, HINT_AMBER}, {"3", HINT_CENTER, null}};
            for (String[] note : notes) {
                choose(decor, "automation-position-value", Integer.parseInt(note[0]));
                same(note[1], shown(decor, "automation-position-note"), "Automations, the note for choice " + note[0]);
                check(java.util.Objects.equals(note[2], shown(decor, "automation-position-warning")), "Automations, the yellow line for choice " + note[0] + ": " + shown(decor, "automation-position-warning"));
                shot("editor-" + note[0]);
            }
            same(CENTER, shown(decor, "automation-position-value"), "The chosen value");
            choose(decor, "automation-position-value", 0);
            open(decor, "automation-open-value");
            got = choices(decor, "automation-open-value");
            same("Recenter view\n" + HINT_VIEW, got.size() > 1 ? got.get(1) : null, "When it opens, Recenter view");
            choose(decor, "automation-open-value", 1);
            same(HINT_VIEW, shown(decor, "automation-open-recenter-note"), "Recenter view's note");
            ui(() -> { View discard = decor.findViewWithTag("automation-header-discard"); return discard != null && discard.performClick(); });
            inst.waitForIdleSync();
        } finally {
            if (page != null) inst.runOnMainSync(page::finish);
            PerAppAutomationSettings.save(app, CHROME, PerAppAutomationSettings.load(app).getOrDefault(CHROME, PerAppAutomationSettings.DEFAULT), kept);
        }
    }

    /** Buttons, edge holds and Draw share this list. */
    private void picker() throws Exception {
        Activity host = inst.startActivitySync(new Intent(app, ButtonRemappingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            for (int source : new int[]{ShortcutActionChoices.DRAW, 0, 3, ShortcutActionChoices.SOURCE_CENTER_HOME}) ui(() -> {
                List<AppPreferences.ShortcutAction> actions = ShortcutActionChoices.choices(true, ExternalShortcutPolicy.MULTI, source);
                String[] labels = new String[actions.size()], details = new String[actions.size()];
                int[] sections = new int[actions.size()];
                for (int i = 0; i < labels.length; i++) {
                    labels[i] = ShortcutActionChoices.label(actions.get(i), source);
                    sections[i] = ShortcutActionChoices.section(actions.get(i));
                    details[i] = ShortcutActionChoices.detail(actions.get(i), source);
                }
                View menu = ShortcutActionMenu.content(host, "Shortcut", true, new ShortcutActionMenu.ModeList(labels, 0, sections, details, ExternalShortcutPolicy.MULTI).withDestinations(actions), null, null);
                StringBuilder text = new StringBuilder();
                gather(menu, text);
                String all = text.toString();
                for (String line : new String[]{"Set window position\nApplies to the focused app window\n", "Top center\nPins the focused window above the others\n",
                        "Bottom center\nMoves the focused window to the bottom row\n" + WARNING + "\n", CENTER + "\nCenters the focused window and the view\n", "Recenter view\n" + HINT_VIEW + "\n"})
                    check(all.contains(line), "Source " + source + " doesn't say \"" + line.replace('\n', '/') + "\"");
                check(!all.contains("recenter all") && !all.contains("looking"), "Source " + source + " keeps old words");
                return null;
            });
        } finally { inst.runOnMainSync(host::finish); }
    }

    // ---- the glasses popup -------------------------------------------------------------------------------------------

    private void panel() throws Exception {
        List<DisplayModePanel.WindowTarget> live = new ArrayList<>();
        String[] names = {"Settings", "Calendar and Reminders", "Example app with a much longer window title", "Files"};
        for (int i = 0; i < names.length; i++) live.add(new DisplayModePanel.WindowTarget(25 + i, 201 + i, "synthetic.app" + i, "synthetic.app" + i + "/.Main", names[i], 1440, 1080, true, false));
        Map<Integer, Integer> known = new HashMap<>(Map.of(201, WindowPositionRules.CENTER, 202, WindowPositionRules.TOP_CENTER, 203, WindowPositionRules.CENTER));
        String longest = WindowPositionRules.label(WindowPositionRules.CENTER);
        same(CENTER, longest, "The Position box");
        for (int[] size : new int[][]{{1920, 1080}, {1440, 1080}, {810, 1080}, {3840, 1080}, {3840, 2160}}) {
            DisplayModePanel panel = new DisplayModePanel(app, host(live, known), backend());
            try {
                panel.setNativePointerView(new View(app));
                Display.Mode mode = Window979Fixture.mode(2, 1920, 1080, 90f);
                Window979Fixture.set(panel, "capabilities", new DisplayModePanel.DisplayCapabilities(42, "XREAL One Pro", mode, new Display.Mode[]{mode}, true, true));
                Window979Fixture.set(panel, "pendingCapabilities", null);
                Window979Fixture.reset(panel, 0);
                @SuppressWarnings("unchecked") List<DisplayModePanel.WindowTarget> windows = (List<DisplayModePanel.WindowTarget>) Window979Fixture.field(panel, "windows");
                windows.clear();
                windows.addAll(live);
                float s = PopupSizing.controls(size[0], size[1]), left = (size[0] - 760f * s) / 2f, top = (size[1] - PopupControlLayout.MAX_CARD_HEIGHT * s) / 2f;
                String at = " at " + size[0] + " x " + size[1];
                float text = textSize() * s;
                // The Window tab's own bar, for the Target window.
                RectF[] bar = (RectF[]) call(panel, "windowRowRects", new Class[]{float.class, float.class, float.class, float.class}, left + 32f * s, left + 728f * s, top, s);
                check(bar[2] != null && longest.equals(call(panel, "fitLabel", new Class[]{String.class, float.class, float.class}, longest, bar[2].width() - 46f * s, text)), "The Window tab cuts the longest position" + at);
                picture(panel, "bar", size);
                call(panel, "openTargetPicker", new Class[]{});
                @SuppressWarnings("unchecked") Map<Object, Integer> positions = (Map<Object, Integer>) Window979Fixture.field(panel, "listPositions");
                for (DisplayModePanel.WindowTarget target : windows) if (known.containsKey(target.taskId)) positions.put(call(panel, "listKey", new Class[]{DisplayModePanel.WindowTarget.class}, target), known.get(target.taskId));
                RectF shade = (RectF) call(panel, "targetPickerShade", new Class[]{float.class, float.class, float.class, float.class}, left, 760f * s, top, s);
                RectF row = (RectF) call(panel, "targetPickerRow", new Class[]{RectF.class, int.class, float.class}, shade, 0, s);
                RectF box = (RectF) call(panel, "listPositionRect", new Class[]{RectF.class, float.class}, row, s);
                check(longest.equals(call(panel, "fitLabel", new Class[]{String.class, float.class, float.class}, longest, box.width() - 46f * s, text)), "The App windows list cuts the longest position" + at);
                picture(panel, "list", size);
                // The open menu: a pinned window ("Now"), then a choice waiting for Apply.
                call(panel, "openPositionMenu", new Class[]{int.class}, 0);
                RectF menu = (RectF) call(panel, "positionMenuRect", new Class[]{RectF.class, RectF.class, float.class, float.class}, shade, box, top, s);
                check(menu.left >= shade.left && menu.right <= shade.right && menu.top >= top && menu.bottom <= top + PopupControlLayout.MAX_CARD_HEIGHT * s, "The menu leaves the card" + at);
                RectF item = (RectF) call(panel, "positionMenuItem", new Class[]{RectF.class, int.class, float.class}, menu, 2, s);
                float room = item.width() - 24f * s, applyMark = 28f * s + panel.measureTextWidth("To apply", 13f * s, false);
                check(panel.measureTextWidth(longest, 15.5f * s, true) <= room - applyMark, "The menu cuts the longest name beside To apply" + at);
                for (String[] line : new String[][]{{"1", "false", "Pins this window above the others"}, {"2", "false", "Moves this window to the bottom row"}, {"3", "false", "Centers this window and the view"},
                        {"3", "true", "Unpins then centers this window and the view"}, {"", "", WARNING}}) {
                    String now = line[0].isEmpty() ? WindowPositionRules.MENU_WARNING_BOTTOM : menuLine("this window", Integer.parseInt(line[0]), Boolean.parseBoolean(line[1]));
                    same(line[2], now, "The popup's menu");
                    check(!now.contains(","), "The glasses font draws a comma raised: " + now);
                    check(panel.measureTextWidth(now, 13f * s, false) <= room, "The menu has no room for \"" + now + "\"" + at);
                }
                @SuppressWarnings("unchecked") Set<Object> pinned = (Set<Object>) Window979Fixture.field(panel, "listPinnedNow");
                pinned.add(call(panel, "listKey", new Class[]{DisplayModePanel.WindowTarget.class}, windows.get(0)));
                picture(panel, "menu-pinned", size);
                pinned.clear();
                waiting(panel);
                picture(panel, "menu-waiting", size);
            } finally { panel.destroy(); }
        }
    }

    /** The waiting choice, set the way a tap leaves it. */
    private static void waiting(DisplayModePanel panel) throws Exception {
        @SuppressWarnings("unchecked") Map<Object, Integer> picked = (Map<Object, Integer>) Window979Fixture.field(panel, "pendingPositions");
        @SuppressWarnings("unchecked") List<DisplayModePanel.WindowTarget> windows = (List<DisplayModePanel.WindowTarget>) Window979Fixture.field(panel, "windows");
        picked.put(call(panel, "listKey", new Class[]{DisplayModePanel.WindowTarget.class}, windows.get(0)), WindowPositionRules.CENTER);
    }

    private static float textSize() throws Exception {
        try {
            Field field = DisplayModePanel.class.getDeclaredField("POSITION_TEXT");
            field.setAccessible(true);
            return field.getFloat(null);
        } catch (NoSuchFieldException older) { return 15f; }
    }
    /** The short line as this build has it, so the previous build answers with its own. */
    private static String menuLine(String window, int rule, boolean pinnedNow) throws Exception {
        for (Method method : WindowPositionRules.class.getDeclaredMethods()) if ("menuLine".equals(method.getName())) {
            method.setAccessible(true);
            return (String) (method.getParameterCount() == 3 ? method.invoke(null, window, rule, pinnedNow) : method.invoke(null, rule, pinnedNow));
        }
        return null;
    }
    private void picture(DisplayModePanel panel, String name, int[] size) throws Exception {
        Window979Fixture.save(panel, new File(app.getExternalFilesDir(null), "new41-" + name + "-" + size[0] + "x" + size[1] + ".png"), size[0], size[1]);
    }
    private static Object call(DisplayModePanel panel, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = DisplayModePanel.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(panel, args);
    }
    private static DisplayModePanel.Host host(List<DisplayModePanel.WindowTarget> live, Map<Integer, Integer> known) {
        return new DisplayModePanel.Host() {
            public int[] getTargetDisplayInfo() { return new int[]{25, 1920, 1080}; }
            public DisplayModePanel.DisplayCapabilities getDisplayCapabilities() { throw new AssertionError("Native read"); }
            public List<DisplayModePanel.WindowTarget> getAppWindows() { return new ArrayList<>(live); }
            public int getPreferredWindowLayout(DisplayModePanel.WindowTarget target) { return -1; }
            public boolean applyWindowLayout(DisplayModePanel.WindowTarget target, int layout) { throw new AssertionError("Native write"); }
            public boolean relaunchWindow(DisplayModePanel.WindowTarget target) { throw new AssertionError("Native write"); }
            public boolean closeWindow(DisplayModePanel.WindowTarget target) { throw new AssertionError("Native write"); }
            public boolean moveWindow(DisplayModePanel.WindowTarget target, int rule) { throw new AssertionError("Native write"); }
            public int lastKnownPosition(DisplayModePanel.WindowTarget target) { return known.getOrDefault(target.taskId, WindowPositionRules.DEFAULT); }
            public boolean isDpadNavigationEnabled() { return false; }
            public void onDpadNavigationRequested(boolean enabled) { }
            public void onDismissRequested(DisplayModePanel.DismissReason reason) { }
            public void onHaptic(int type) { }
            public void onDpadSelectArmed() { }
            public void onResultReady(String title, String detail) { }
        };
    }
    private static DisplayModePanel.ModeBackend backend() {
        return new DisplayModePanel.ModeBackend() {
            public DisplayModePanel.ModeState read() { throw new AssertionError("Native read"); }
            public void prepare(boolean reconnect) { throw new AssertionError("Native prepare"); }
            public boolean write(DisplayModePanel.ModeState state) { throw new AssertionError("Native write"); }
            public void transition(boolean reconnect) { throw new AssertionError("Display transition"); }
        };
    }

    // ---- helpers -----------------------------------------------------------------------------------------------------

    private void open(View decor, String tag) throws Exception {
        ui(() -> ((ViewGroup) decor.findViewWithTag(tag)).getChildAt(0).performClick());
        inst.waitForIdleSync();
    }
    private void choose(View decor, String tag, int index) throws Exception {
        if (!ui(() -> ((PodUi.Selector) decor.findViewWithTag(tag)).isOpen())) open(decor, tag);
        ui(() -> options(decor, tag).get(index).performClick());
        inst.waitForIdleSync();
    }
    @SuppressWarnings("unchecked")
    private static List<TextView> options(View decor, String tag) throws Exception {
        Field field = PodUi.Selector.class.getDeclaredField("options");
        field.setAccessible(true);
        return (List<TextView>) field.get(decor.findViewWithTag(tag));
    }
    /** Each choice's text; one that is cut short says so. */
    private List<String> choices(View decor, String tag) throws Exception {
        return ui(() -> {
            List<String> all = new ArrayList<>();
            for (TextView option : options(decor, tag)) all.add(plain(option.getText()) + (option.getLayout() != null && option.getLayout().getEllipsisCount(option.getLineCount() - 1) == 0 ? "" : " (cut)"));
            return all;
        });
    }
    private String shown(View decor, String tag) throws Exception {
        return ui(() -> {
            View view = decor.findViewWithTag(tag);
            if (view instanceof PodUi.Selector selector) view = selector.getChildAt(0);
            return view instanceof TextView text && text.isShown() ? plain(text.getText()) : null;
        });
    }
    private String pageText(String name) throws Exception {
        Activity page = inst.startActivitySync(new Intent().setClassName(app, "app.inairos.toolkit." + name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        StringBuilder text = new StringBuilder();
        inst.runOnMainSync(() -> gather(page.getWindow().getDecorView(), text));
        shot("position-page");
        inst.runOnMainSync(page::finish);
        return text.toString();
    }
    private static void gather(View view, StringBuilder text) {
        if (view instanceof TextView line && line.length() > 0) text.append(plain(line.getText())).append('\n');
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) gather(group.getChildAt(i), text);
    }
    private static String plain(CharSequence text) { return text.toString().replace('\u00a0', ' ').replace("\u2060", "").replace("\u200b", "").trim(); }
    private void shot(String name) throws Exception {
        inst.waitForIdleSync();
        SystemClock.sleep(360L);
        Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) return;
        try (FileOutputStream out = new FileOutputStream(new File(app.getExternalFilesDir(null), "new41-" + name + "-" + width + ".png"))) { image.compress(Bitmap.CompressFormat.PNG, 100, out); }
        image.recycle();
    }
    private <T> T ui(Callable<T> what) throws Exception {
        Object[] got = new Object[2];
        inst.runOnMainSync(() -> { try { got[0] = what.call(); } catch (Throwable problem) { got[1] = problem; } });
        if (got[1] instanceof Error error) throw error;
        if (got[1] != null) throw (Exception) got[1];
        @SuppressWarnings("unchecked") T result = (T) got[0];
        return result;
    }
}
