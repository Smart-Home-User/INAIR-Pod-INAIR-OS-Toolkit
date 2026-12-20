package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The line under a page's title shows only where the list slides under it, the space under every search bar, and the
 * reworded descriptions. Reads the pages as shown, so the previous build can run the same checks and fail them.
 */
final class Checks1236 {
    static final String[] PAGES = {"AllSettingsActivity", "BackupRestoreActivity", "BatteryBackgroundActivity",
            "ButtonRemappingActivity", "CustomGesturesActivity", "DrawGesturesActivity", "DrawSettingsActivity",
            "GestureModesActivity", "GuideActivity", "MediaControlsSettingsActivity", "PodSettingsActivity",
            "QrCardSettingsActivity", "RemoteControlsSettingsActivity", "RestrictedSettingsActivity", "ShizukuIntentsActivity",
            "SettingsHubActivity", "SketchpadSettingsActivity", "UtilitiesSettingsActivity", "WallpaperSettingsActivity",
            "WidgetDeckSettingsActivity", "WindowLayoutAppsActivity", "WindowPositionAppsActivity", "AdbDevicesActivity",
            "AndroidWidgetSettingsActivity", "PerAppAutomationsActivity", "VoiceCommandsActivity", "BluetoothMouseSettingsActivity",
            "CameraSettingsActivity", "TvRemoteSetupActivity", "SecurityPrivacyActivity", "OpenSourceLicensesActivity", "UpdateActivity"};
    /** Pages with a search bar right above their cards, and the popups with one. */
    private static final List<String> CLOSE = List.of("AllSettingsActivity", "WindowLayoutAppsActivity", "WindowPositionAppsActivity", "RestrictedSettingsActivity", "Ai3dAppsActivity", "VoiceCommandsActivity");
    private static final List<String> POPUPS = List.of("ChooseApp", "ChooseApps", "LaunchApp", "RunAutomation", "AndroidWidget");
    private final Instrumentation inst;
    private final Context app;
    private final int width;
    private final List<String> problems = new ArrayList<>();
    private int checked;

    private Checks1236(Instrumentation inst) {
        this.inst = inst;
        app = inst.getTargetContext();
        width = app.getResources().getDisplayMetrics().widthPixels;
    }

    static String run(Instrumentation inst, String part) throws Exception {
        Checks1116.stopControls(inst.getTargetContext());
        Checks1236 checks = new Checks1236(inst);
        String done = switch (part) {
            case "gaps" -> checks.gaps();
            case "words" -> checks.words();
            case "wraps" -> checks.wraps();
            case "room" -> checks.room();
            default -> checks.lines();
        };
        if (!checks.problems.isEmpty()) throw new AssertionError(checks.problems.size() + " of " + checks.checked + ": " + String.join(" | ", checks.problems));
        return done + ", " + checks.checked + " checks";
    }

    private void check(boolean ok, String problem) {
        checked++;
        if (!ok) problems.add(problem);
    }

    private String lines() throws Exception {
        StringBuilder out = new StringBuilder("page\tscroller\tdp below header\town line\tscrolls\theader line shown\n");
        for (String name : PAGES) {
            Activity page = inst.startActivitySync(new Intent().setClassName(app, "app.inairos.toolkit." + name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            inst.waitForIdleSync();
            SystemClock.sleep(600L);
            View root = page.getWindow().getDecorView();
            View back = root.findViewWithTag("toolkit-page-back");
            if (back == null) {
                out.append(name).append("\tno shared header\n");
            } else {
                View header = (View) back.getParent().getParent();
                List<View> lists = new ArrayList<>();
                collect(root, header, lists);
                float unit = PodUi.dp(page, 100) / 100f;
                boolean shot = false;
                for (View list : lists) {
                    if (!list.isShown()) continue;
                    int[] a = new int[2], b = new int[2];
                    boolean[] can = new boolean[2];
                    inst.runOnMainSync(() -> {
                        header.getLocationOnScreen(a);
                        list.getLocationOnScreen(b);
                        can[0] = list.canScrollVertically(1);
                    });
                    if (can[0] && !shot) save(name + "-top");
                    inst.runOnMainSync(() -> list.scrollBy(0, 260));
                    SystemClock.sleep(450L);
                    inst.runOnMainSync(() -> can[1] = PodUi.headerEdgeShown(header));
                    if (can[0] && !shot) {
                        save(name + "-scrolled");
                        shot = true;
                    }
                    int below = Math.round((b[1] - a[1] - header.getHeight()) / unit);
                    boolean marked = list instanceof ToolkitScrollView drawn && drawn.drawsOwnTopEdge();
                    if (can[0] && !marked) check(can[1] == (below <= 24), name + " starts " + below + " units below its title and " + (can[1] ? "shows" : "doesn't show") + " the line");
                    out.append(name).append('\t').append(list.getClass().getSimpleName()).append(list.getTag() == null ? "" : ":" + list.getTag())
                            .append('\t').append(Math.round((b[1] - a[1] - header.getHeight()) / unit)).append('\t')
                            .append(list instanceof ToolkitScrollView own && own.drawsOwnTopEdge()).append('\t').append(can[0]).append('\t').append(can[1]).append('\n');
                }
            }
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
        try (FileOutputStream file = new FileOutputStream(new File(app.getExternalFilesDir(null), "lines-" + width + ".tsv"))) {
            file.write(out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        return "title lines on " + PAGES.length + " pages at " + width + " px";
    }

    /** The visible space under every search bar: to where the list is cut off, and to the first thing shown below. */
    private String gaps() throws Exception {
        StringBuilder out = new StringBuilder("place\tstate\tsearch to list\tsearch to next\tnext\n");
        List<String> added = new ArrayList<>();
        try {
            for (android.content.pm.ResolveInfo item : app.getPackageManager().queryIntentActivities(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
                String pkg = item.activityInfo.packageName;
                if (!added.contains(pkg) && PerAppAutomationSettings.save(app, pkg, PerAppAutomationSettings.DEFAULT,
                        PerAppAutomationSettings.DEFAULT.withGesture(PerAppAutomationSettings.MULTI, 4))) added.add(pkg);
            }
            for (String name : new String[]{"AllSettingsActivity", "WindowLayoutAppsActivity", "WindowPositionAppsActivity", "RestrictedSettingsActivity",
                    "Ai3dAppsActivity", "BatteryBackgroundActivity", "VoiceCommandsActivity", "PerAppAutomationsActivity", "AppDrawerActivity"}) {
                Activity page = open(name);
                measure(name, page.getWindow().getDecorView(), out);
                close(page);
            }
            Activity main = open("MainActivity");
            for (java.util.Map.Entry<String, Integer> row : java.util.Map.of("serviceControlsRow", View.VISIBLE, "settingsSearchRow", View.VISIBLE,
                    "bodyRowView", View.VISIBLE, "headerDivider", View.VISIBLE, "setupBlock", View.GONE).entrySet()) {  // The page after setup
                java.lang.reflect.Field field = MainActivity.class.getDeclaredField(row.getKey());
                field.setAccessible(true);
                inst.runOnMainSync(() -> {
                    try { ((View) field.get(main)).setVisibility(row.getValue()); } catch (IllegalAccessException error) { throw new AssertionError(error); }
                });
            }
            measure("MainActivity", main.getWindow().getDecorView(), out);
            View root = main.getWindow().getDecorView();
            inst.runOnMainSync(() -> search(root).setText("window"));
            measure("MainActivity-results", root, out);
            inst.runOnMainSync(() -> search(root).setText(""));
            for (String name : new String[]{"ChooseApp", "ChooseApps", "LaunchApp", "RunAutomation", "AndroidWidget"}) {
                android.app.Dialog[] shown = new android.app.Dialog[1];
                inst.runOnMainSync(() -> {
                    shown[0] = switch (name) {
                        case "ChooseApp" -> LauncherAppPicker.show(main, "Choose app", null, 0, chosen -> { });
                        case "ChooseApps" -> LauncherAppPicker.showMany(main, "Choose apps", List.of(), java.util.Map.of(), chosen -> { });
                        case "LaunchApp" -> LaunchTargetPicker.show(main, "Launch app", null, chosen -> { });
                        case "RunAutomation" -> AutomationPicker.show(main, "Run automation", null, 0, chosen -> { });
                        default -> widgets(main);
                    };
                    if (!shown[0].isShowing()) shown[0].show();
                });
                measure(name, shown[0].getWindow().getDecorView(), out);
                inst.runOnMainSync(shown[0]::dismiss);
                inst.waitForIdleSync();
            }
            close(main);
        } finally {
            for (String pkg : added) PerAppAutomationSettings.save(app, pkg, PerAppAutomationSettings.load(app).get(pkg), PerAppAutomationSettings.DEFAULT);
        }
        try (FileOutputStream file = new FileOutputStream(new File(app.getExternalFilesDir(null), "gaps-" + width + ".tsv"))) {
            file.write(out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        return "search gaps at " + width + " px";
    }

    private String words() throws Exception {
        String position = pageText("WindowPositionAppsActivity"), depth = pageText("Ai3dAppsActivity");
        check(position.contains("Moves an app's window once, when it opens in Multi-window.\n"), "Window position has no short first sentence");
        for (int rule : WindowPositionRules.ORDER) {
            String line = WindowPositionRules.label(rule) + ": " + WindowPositionRules.menuLine(WindowPositionRules.APP_WINDOW, rule, false);
            check(position.contains(line), "Window position doesn't explain \"" + line + "\"");
        }
        for (String name : new String[]{"WindowPositionAppsActivity", "Ai3dAppsActivity"}) {
            Activity page = open(name);
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> {
                android.widget.TextView body = startingWith(page.getWindow().getDecorView(), name.startsWith("Window") ? "Moves an app's window once" : "Turns AI 3D on or off");
                View card = body == null ? null : (View) body.getParent();
                String needs = "Requires: " + (name.startsWith("Window") ? "" : "3D display mode, ") + "Toolkit service and Shizuku or Root";
                check(body != null && yellowLine(body.getText(), needs), name + " has no yellow line saying \"" + needs + "\"");
                if (name.startsWith("Window")) {  // Two columns: the choices sit right of the description, up to the card's inner edge
                    View choices = page.getWindow().getDecorView().findViewWithTag("window-position-choices");
                    View columns = choices == null ? null : (View) choices.getParent();
                    check(columns != null && choices.getRight() == columns.getWidth() && choices.getLeft() > body.getRight() && Math.abs(choices.getWidth() - card.getWidth()) < PodUi.dp(page, 30),
                            "Window position doesn't use the right side of its card");
                } else check(card != null && body.getWidth() == card.getWidth() - card.getPaddingLeft() - card.getPaddingRight(), name + "'s description doesn't use the card's width");
            });
            close(page);
        }
        Activity layouts = open("WindowLayoutAppsActivity");
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> {
            View reset = withText(layouts.getWindow().getDecorView(), "Reset window layouts"), title = withText(layouts.getWindow().getDecorView(), "Window layout default");
            int[] a = new int[2], b = new int[2];
            if (reset != null && title != null) {
                reset.getLocationInWindow(a);
                title.getLocationInWindow(b);
            }
            check(reset != null && title != null && a[0] > b[0] + PodUi.dp(layouts, 400) && a[1] < b[1] + PodUi.dp(layouts, 60), "App window layouts leaves the right side of its card empty");
        });
        close(layouts);
        for (String old : new String[]{"dock icon", "Toolkit rule", "leaves any pinned window alone"}) check(!position.contains(old), "Window position still says \"" + old + "\"");
        String toggle = ShortcutActionChoices.detail(AppPreferences.ShortcutAction.TOGGLE_AI3D, 0);
        check((Ai3dRules.DEPTH_SHORT + ShortcutActionMenu.WARNING_LINE + "Requires: 3D display mode").equals(toggle), "Toggle AI 3D has no yellow requirement line");
        Activity editor = open("PerAppAutomationsActivity");
        inst.waitForIdleSync();
        inst.runOnMainSync(() -> {
            View card = editor.getWindow().getDecorView().findViewWithTag("automation-connect-card");
            if (card != null) card.performClick();
        });
        SystemClock.sleep(500L);
        save("gap-automation-note");
        inst.runOnMainSync(() -> {
            android.widget.TextView note = editor.getWindow().getDecorView().findViewWithTag("automation-connect-note");
            check(note != null && yellowLine(note.getText(), "Requires: Toolkit service and Shizuku or Root"), "The external display automation has no yellow requirement line");
            if (note != null) note.requestRectangleOnScreen(new android.graphics.Rect(0, 0, note.getWidth(), note.getHeight()), true);
        });
        SystemClock.sleep(300L);
        save("gap-automation-note");
        close(editor);
        String[] filters = (String[]) value("WindowPositionAppsView", "FILTER_LABELS");
        check(filters != null && filters.length == 5 && filters[3].equals(WindowPositionRules.label(WindowPositionRules.CENTER))
                && filters[4].equals(WindowPositionRules.label(WindowPositionRules.DEFAULT)), "The filter and the menu use different names");
        check(depth.contains("Turns AI 3D on or off when an app opens or you return to it. Apps that don't support it are skipped.")
                && depth.contains("\nAdjust AI 3D depth: Move the pointer to the top edge of the app window to reveal its title bar, then hover over AI 3D.\n") && !depth.contains("verified 3D"), "Per-app AI 3D keeps its old text");
        String[][] kept = {{"UtilitiesSettingsView", "SOUND_NOTE", "Readings are estimates. Point the small hole in the middle of the Pod's top edge at the sound. Very high-pitched sounds, like whistles, read low. The microphone is used only while this page is open."},
                {"SoundMeterSettings", "NO_READING", "Open Sound Meter and wait for a live reading first. Calibration is saved for that microphone only. Readings stay estimates until you calibrate against a real meter."},
                {"UpdateActivity", "NO_RELEASE", "No release found. The project may be private or not have a release yet."},
                {"AndroidWidgetSettingsActivity", "RELOAD_NOTE", "Reload refreshes the widget without restarting its app or losing its setup. If it keeps loading, finish setup in the widget's own app."}};
        for (String[] text : kept) check(text[2].equals(value(text[0], text[1])), text[0] + " keeps its old text");
        check(AllSettingsCatalog.rows().stream().anyMatch(row -> FanSpeed.TITLE.equals(row.name())
                && "Runs the fan at one steady speed, from 5% to 65%, while an external display is connected. Not included in backups.".equals(row.description())), "Custom fan speed keeps its long description in All settings");
        for (String[] search : new String[][]{{"window position", "Window position"}, {"ai 3d", "AI 3D"}, {"fan rpm", FanSpeed.TITLE}, {"sound meter", "Sound Meter"}})
            check(SettingsSearch.search(search[0]).stream().anyMatch(found -> found.title().contains(search[1])), "Searching " + search[0] + " doesn't find " + search[1]);
        return "reworded descriptions";
    }

    /** A constant as this app has it. Read at run time, so the previous build answers with its own. */
    private static Object value(String type, String name) throws Exception {
        try {
            java.lang.reflect.Field field = Class.forName("app.inairos.toolkit." + type).getDeclaredField(name);
            field.setAccessible(true);
            return field.get(null);
        } catch (NoSuchFieldException missing) {
            return null;
        }
    }

    private String pageText(String name) {
        Activity page = open(name);
        inst.waitForIdleSync();
        StringBuilder text = new StringBuilder();
        inst.runOnMainSync(() -> gather(page.getWindow().getDecorView(), text));
        close(page);
        return text.toString().replace(LastWords.NO_BREAK, ' ');
    }

    /** Text that wraps although its card has free space beside it. Lists them for review; narrow columns are expected. */
    private String wraps() throws Exception {
        StringBuilder out = new StringBuilder("page\tlines\ttext width\tfree beside it\ttext\n");
        for (String name : PAGES) {
            Activity page = open(name);
            inst.waitForIdleSync();
            SystemClock.sleep(500L);
            inst.runOnMainSync(() -> free(page.getWindow().getDecorView(), name, PodUi.dp(page, 100) / 100f, out));
            close(page);
        }
        try (FileOutputStream file = new FileOutputStream(new File(app.getExternalFilesDir(null), "wraps-" + width + ".tsv"))) {
            file.write(out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        check(true, "");
        return "wrapped text at " + width + " px";
    }

    /** Cards whose content leaves much of the right side empty, for review. */
    private String room() throws Exception {
        StringBuilder out = new StringBuilder("page\tcard width\tcard height\tused %\tfirst text\n");
        for (String name : PAGES) {
            Activity page = open(name);
            inst.waitForIdleSync();
            SystemClock.sleep(500L);
            inst.runOnMainSync(() -> cards(page.getWindow().getDecorView(), name, PodUi.dp(page, 100) / 100f, out));
            close(page);
        }
        try (FileOutputStream file = new FileOutputStream(new File(app.getExternalFilesDir(null), "room-" + width + ".tsv"))) {
            file.write(out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        check(true, "");
        return "card space at " + width + " px";
    }

    private static void cards(View view, String page, float unit, StringBuilder out) {
        if (view.getVisibility() != View.VISIBLE || !(view instanceof ViewGroup group)) return;
        if (view.getBackground() != null && view.getWidth() > 500 * unit && view.getHeight() > 70 * unit && view.getHeight() < 700 * unit && !view.isClickable()) {
            int[] at = new int[2];
            view.getLocationInWindow(at);
            int rows = 24, left = at[0];
            float used = 0f;
            int counted = 0;
            for (int i = 0; i < rows; i++) {
                int y = at[1] + (2 * i + 1) * view.getHeight() / (2 * rows), reach = reach(view, view, y);
                if (reach <= left) continue;
                used += (reach - left) / (float) view.getWidth();
                counted++;
            }
            if (counted > 0 && used / counted < .72f) {
                StringBuilder words = new StringBuilder();
                gather(view, words);
                out.append(page).append('\t').append(Math.round(view.getWidth() / unit)).append('\t').append(Math.round(view.getHeight() / unit)).append('\t')
                        .append(Math.round(100 * used / counted)).append('\t').append(words.toString().trim().replace('\n', '/'), 0, Math.min(70, words.toString().trim().length())).append('\n');
            }
        }
        for (int i = 0; i < group.getChildCount(); i++) cards(group.getChildAt(i), page, unit, out);
    }

    /** How far right anything is drawn at height {@code y}. */
    private static int reach(View root, View view, int y) {
        if (view.getVisibility() != View.VISIBLE) return 0;
        int[] at = new int[2];
        view.getLocationInWindow(at);
        if (y < at[1] || y >= at[1] + view.getHeight()) return 0;
        int best = view != root && view.getBackground() != null && (view.isClickable() || view instanceof android.widget.ImageView) || view instanceof android.widget.ImageView
                || view instanceof android.widget.CompoundButton || view instanceof android.widget.SeekBar ? at[0] + view.getWidth() : 0;
        if (view instanceof android.widget.TextView text && text.length() > 0 && text.getLayout() != null) {
            int line = text.getLayout().getLineForVertical(Math.max(0, y - at[1] - text.getTotalPaddingTop()));
            best = Math.max(best, at[0] + text.getTotalPaddingLeft() + Math.round(text.getLayout().getLineRight(line)));
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) best = Math.max(best, reach(root, group.getChildAt(i), y));
        } else if (best == 0 && !(view instanceof android.widget.TextView) && view.getClass() != View.class && !(view instanceof android.widget.Space)) best = at[0] + view.getWidth();
        return best;
    }

    private static void free(View view, String page, float unit, StringBuilder out) {
        if (view instanceof android.widget.TextView text && text.getLineCount() > 1 && text.getWidth() > 0 && text.getText().toString().indexOf('\n') < 0) {
            View card = text;
            while (card.getParent() instanceof View parent && (card == text || card.getBackground() == null)) card = parent;
            int[] a = new int[2], b = new int[2];
            text.getLocationInWindow(a);
            card.getLocationInWindow(b);
            int end = b[0] + card.getWidth() - Math.max(card.getPaddingRight(), a[0] - b[0]);
            int right = a[0] + text.getWidth() - text.getPaddingRight(), room = end - right;
            if (room > 60 * unit && !beside(card, text, right, a[1], a[1] + text.getHeight()))
                out.append(page).append('\t').append(text.getLineCount()).append('\t').append(Math.round(text.getWidth() / unit)).append('\t')
                        .append(Math.round(room / unit)).append('\t').append(text.getText().toString().substring(0, Math.min(90, text.length()))).append('\n');
        }
        if (view.getVisibility() == View.VISIBLE && view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) free(group.getChildAt(i), page, unit, out);
    }

    /** Whether anything else is drawn to the right of the text at its height. */
    private static boolean beside(View view, View text, int right, int top, int bottom) {
        if (view == text || view.getVisibility() != View.VISIBLE) return false;
        if (view instanceof ViewGroup group && group.getChildCount() > 0) {
            for (int i = 0; i < group.getChildCount(); i++) if (beside(group.getChildAt(i), text, right, top, bottom)) return true;
            return false;
        }
        int[] at = new int[2];
        view.getLocationInWindow(at);
        boolean shown = view instanceof android.widget.TextView words ? words.length() > 0 : view.getBackground() != null || view instanceof android.widget.ImageView || view.isClickable();
        return shown && at[0] + view.getWidth() / 2 > right && at[1] < bottom && at[1] + view.getHeight() > top;
    }

    private static View withText(View view, String words) {
        if (view instanceof android.widget.TextView text && words.equals(text.getText().toString().replace(LastWords.NO_BREAK, ' ')) && view.isShown()) return view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View found = withText(group.getChildAt(i), words);
            if (found != null) return found;
        }
        return null;
    }

    /** A line of its own, in the app's yellow, with the label in bold. */
    private static boolean yellowLine(CharSequence text, String line) {
        int at = text.toString().replace(LastWords.NO_BREAK, ' ').indexOf("\n" + line) + 1;
        if (at == 0 || !(text instanceof android.text.Spanned styled)) return false;
        boolean yellow = false, bold = false;
        for (android.text.style.ForegroundColorSpan color : styled.getSpans(at, at + line.length(), android.text.style.ForegroundColorSpan.class))
            yellow |= color.getForegroundColor() == PodUi.WARNING && styled.getSpanStart(color) == at && styled.getSpanEnd(color) == at + line.length();
        for (android.text.style.StyleSpan style : styled.getSpans(at, at + 9, android.text.style.StyleSpan.class)) bold |= style.getStyle() == android.graphics.Typeface.BOLD && styled.getSpanEnd(style) <= at + 10;
        return yellow && bold;
    }

    private static android.widget.TextView startingWith(View view, String words) {
        if (view instanceof android.widget.TextView text && text.getText().toString().startsWith(words)) return text;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            android.widget.TextView found = startingWith(group.getChildAt(i), words);
            if (found != null) return found;
        }
        return null;
    }

    private static void gather(View view, StringBuilder text) {
        if (view instanceof android.widget.TextView words && view.isShown()) text.append(words.getText()).append('\n');
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) gather(group.getChildAt(i), text);
    }

    private Activity open(String name) {
        return inst.startActivitySync(new Intent().setClassName(app, "app.inairos.toolkit." + name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void close(Activity page) {
        inst.runOnMainSync(page::finish);
        inst.waitForIdleSync();
    }

    private static android.app.Dialog widgets(Context context) {
        ArrayList<AndroidWidgetPicker.Item> items = new ArrayList<>();
        for (int i = 0; i < 17; i++) {
            items.add(new AndroidWidgetPicker.Item("App " + i, "test." + i, "Panel " + i, "1 × 1", "", "", "", true,
                    new android.graphics.drawable.ColorDrawable(0xff336699), new android.graphics.drawable.ColorDrawable(0xff666666),
                    () -> new android.graphics.drawable.ColorDrawable(0xff996633), () -> { }));
        }
        return new AndroidWidgetPicker(context, items, null);
    }

    private void measure(String name, View root, StringBuilder out) throws Exception {
        inst.waitForIdleSync();
        SystemClock.sleep(700L);
        save("gap-" + name);
        for (int pass = 0; pass < 2; pass++) {
            String state = pass == 0 ? "top" : "scrolled";
            boolean[] more = {true};
            inst.runOnMainSync(() -> {
                android.widget.EditText field = search(root);
                if (field == null) {
                    out.append(name).append("\tno search\n");
                    more[0] = false;
                    return;
                }
                View box = field.getParent() instanceof View parent && parent.getBackground() != null && parent.getHeight() < 2 * field.getHeight() ? parent : field;
                android.graphics.Rect drawn = new android.graphics.Rect();
                if (box.getBackground() != null) box.getBackground().getPadding(drawn);
                float unit = PodUi.dp(root.getContext(), 100) / 100f;
                int inset = box.getBackground() instanceof android.graphics.drawable.InsetDrawable ? PodUi.dp(root.getContext(), 6) : 0;
                int bottom = at(box) + box.getHeight() - inset;
                View list = below(root, bottom, box, true), next = below(root, bottom, box, false);
                if ("top".equals(state)) {
                    int first = next == null ? -1 : Math.round((at(next) - bottom) / unit), start = list == null ? -1 : Math.round((at(list) + list.getPaddingTop() - bottom) / unit);
                    int above = Math.round((at(box) + inset - textAbove(root, at(box) + inset, box)) / unit);
                    if (CLOSE.contains(name) && !name.startsWith("Voice")) check(above >= 9 && above <= 14, name + ": " + above + " units above the search, more than 14");
                    out.append(name).append("\tabove\t").append(above).append('\n');
                    if (CLOSE.contains(name)) check(first >= 13 && first <= 15, name + ": " + first + " units below the search, not 14");
                    if (POPUPS.contains(name)) check(start >= 8 && start <= 16, name + ": " + start + " units below the search, more than 16");
                    // The explanation card scrolls away with the apps here; fixed, it would leave only a few rows.
                    if (width == 1440 && List.of("WindowLayoutAppsActivity", "WindowPositionAppsActivity", "Ai3dAppsActivity").contains(name))
                        check(start >= 0 && start < 40, name + ": the card stays fixed and leaves few rows (" + start + ")");
                }
                out.append(name).append('\t').append(state).append('\t').append(list == null ? "-" : "" + Math.round((at(list) + list.getPaddingTop() - bottom) / unit))
                        .append('\t').append(next == null ? "-" : "" + Math.round((at(next) - bottom) / unit)).append('\t')
                        .append(next == null ? "" : next.getClass().getSimpleName() + (next instanceof android.widget.TextView text ? ":" + text.getText() : "")).append('\n');
            });
            if (!more[0] || pass == 1) return;
            inst.runOnMainSync(() -> {
                List<View> lists = new ArrayList<>();
                collect(root, null, lists);
                more[0] = false;
                for (View list : lists) {
                    if (!list.isShown() || !list.canScrollVertically(1)) continue;
                    if (list instanceof android.widget.AbsListView rows) rows.scrollListBy(90);
                    else list.scrollBy(0, 90);
                    more[0] = true;
                }
            });
            if (!more[0]) return;
            SystemClock.sleep(450L);
            save("gap-" + name + "-scrolled");
        }
    }

    private static android.widget.EditText search(View view) {
        if (view instanceof android.widget.EditText field && field.isShown()) return field;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            android.widget.EditText found = search(group.getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    private static int at(View view) {
        int[] spot = new int[2];
        view.getLocationInWindow(spot);
        return spot[1];
    }

    /** Where the last line of text above {@code top} ends. */
    private static int textAbove(View view, int top, View skip) {
        if (view == skip || !view.isShown()) return 0;
        int best = 0;
        if (view instanceof android.widget.TextView text && text.length() > 0 && text.getLayout() != null) {
            int end = at(view) + text.getTotalPaddingTop() + text.getLayout().getLineBottom(text.getLineCount() - 1);
            if (end <= top) best = end;
        }
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) best = Math.max(best, textAbove(group.getChildAt(i), top, skip));
        return best;
    }

    /** The topmost thing under {@code bottom}: a scrolling list, or anything drawn (text, a button, a card). */
    private static View below(View view, int bottom, View skip, boolean list) {
        if (view == skip || !view.isShown()) return null;
        View best = null;
        boolean scrolls = view instanceof android.widget.ScrollView || view instanceof android.widget.AbsListView;
        boolean drawn = list ? scrolls : !scrolls && view.getHeight() > 0 && (view.getBackground() != null
                || view instanceof android.widget.TextView text && text.length() > 0);
        if (drawn && at(view) >= bottom) best = view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View found = below(group.getChildAt(i), bottom, skip, list);
            if (found != null && (best == null || at(found) < at(best))) best = found;
        }
        return best;
    }

    private static void collect(View view, View skip, List<View> found) {
        if (view == skip) return;
        if (view instanceof android.widget.ScrollView || view instanceof android.widget.AbsListView) found.add(view);
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), skip, found);
    }

    private void save(String name) throws Exception {
        Bitmap image = inst.getUiAutomation().takeScreenshot();
        try (FileOutputStream out = new FileOutputStream(new File(app.getExternalFilesDir(null), "survey-" + name + "-" + width + ".png"))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }
}
