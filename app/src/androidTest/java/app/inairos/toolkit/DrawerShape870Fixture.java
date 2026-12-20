package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Runs on the guarded project AVD at each Pod width. The host owns changes to the emulator display size. */
final class DrawerShape870Fixture {
    private final Instrumentation inst;
    private final Context context;
    private AppDrawerActivity drawer;
    private int checks;

    private DrawerShape870Fixture(Instrumentation inst) {
        this.inst = inst;
        context = inst.getTargetContext();
    }

    static int run(Instrumentation inst, boolean shape, boolean select) throws Exception {
        DrawerShape870Fixture test = new DrawerShape870Fixture(inst);
        SharedPreferences prefs = test.context.getSharedPreferences(DrawerPrefs.STORE, 0);
        Map<String, ?> before = prefs.getAll();
        try {
            prefs.edit().remove(DrawerPrefs.WINDOW).putInt(DrawerPrefs.LAYOUT, DrawerPrefs.LAYOUT_GRID)
                    .putInt(DrawerPrefs.CONTENT, DrawerPrefs.CONTENT_ALL).putBoolean(DrawerPrefs.SMART_ON, true)
                    .putInt(DrawerPrefs.SEARCH_KEYBOARD, DrawerPrefs.KEYBOARD_COMPACT).commit();
            inst.setInTouchMode(true);
            test.start();
            if (shape) test.shape();
            if (select) test.selection();
        } finally {
            test.finish();
            SharedPreferences.Editor restore = prefs.edit();
            for (String key : new String[]{DrawerPrefs.WINDOW, DrawerPrefs.LAYOUT, DrawerPrefs.CONTENT, DrawerPrefs.SEARCH_KEYBOARD}) {
                if (before.containsKey(key)) restore.putInt(key, (Integer) before.get(key));
                else restore.remove(key);
            }
            if (before.containsKey(DrawerPrefs.SMART_ON)) restore.putBoolean(DrawerPrefs.SMART_ON, (Boolean) before.get(DrawerPrefs.SMART_ON));
            else restore.remove(DrawerPrefs.SMART_ON);
            restore.commit();
        }
        return test.checks;
    }

    static int expectedShape(Activity activity) {
        int width, height;
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            Rect bounds = activity.getWindowManager().getCurrentWindowMetrics().getBounds();
            width = bounds.width();
            height = bounds.height();
        } else {
            Point size = new Point();
            activity.getWindowManager().getDefaultDisplay().getRealSize(size);
            width = size.x;
            height = size.y;
        }
        // Independent expectations for the three tested Pod profiles; this is the whole activity window.
        if (width < height) return DisplayModePanel.LAYOUT_PORTRAIT;
        return width * 10 >= height * 16 ? DisplayModePanel.LAYOUT_WIDE : DisplayModePanel.LAYOUT_LANDSCAPE;
    }

    static String noteText(int saved) {
        return saved < 0 ? "INAIR chooses the starting shape."
                : "Opens as " + DrawerPrefs.WINDOW_LABELS[saved + 1] + "\nOverrides INAIR on launch";
    }

    private void shape() throws Exception {
        int actual = expectedShape(drawer);
        String name = DrawerPrefs.WINDOW_LABELS[actual + 1];
        check(("Window: " + name).contentEquals(tag("app-drawer-window").getContentDescription()),
                "Header reports the live shape when the saved launch rule differs");
        checkHeader(actual);
        checkMenu(actual, -1);
        int saved = actual == DisplayModePanel.LAYOUT_LANDSCAPE ? DisplayModePanel.LAYOUT_PORTRAIT : DisplayModePanel.LAYOUT_LANDSCAPE;
        click(row(DrawerPrefs.WINDOW_LABELS[saved + 1]));
        check(DrawerPrefs.windowLayout(drawer) == saved, "An explicit shape becomes the saved launch rule");
        checkHeader(actual);
        checkMenu(actual, saved);
        // Act on a saved, currently nonmatching shape a second time. The unprivileged emulator cannot resize it.
        click(row(DrawerPrefs.WINDOW_LABELS[saved + 1]));
        check(tag(DrawerMenu.TAG) == null && DrawerPrefs.windowLayout(drawer) == saved,
                "An already saved shape remains actionable when the live window differs");
        click(tag("app-drawer-window"));
        click(row(name));
        checkMenu(actual, actual);
        click(row(DrawerPrefs.WINDOW_LABELS[saved + 1]));

        EditText search = tag("app-drawer-search");
        click(search);
        check(drawer.keypadShown(), "Compact keyboard opened inside the window");
        inst.runOnMainSync(() -> search.setText("sett"));
        inst.waitForIdleSync();
        checkHeader(actual);
        inst.runOnMainSync(() -> { search.setText(""); drawer.closeNavigationMenus(); });
        inst.waitForIdleSync();
        click(tag("app-drawer-layout")); click(row("List"));
        checkHeader(actual);
        click(tag("app-drawer-layout")); click(row("Grid"));

        Instrumentation.ActivityMonitor monitor = inst.addMonitor(AppDrawerActivity.class.getName(), null, false);
        try {
            AppDrawerActivity old = drawer;
            inst.runOnMainSync(old::recreate);
            Activity next = inst.waitForMonitorWithTimeout(monitor, 7000);
            check(next instanceof AppDrawerActivity && next != old, "Android recreated the open drawer");
            drawer = (AppDrawerActivity) next;
            settle();
        } finally { inst.removeMonitor(monitor); }
        checkHeader(actual);
        checkMenu(actual, saved);
        click(row("INAIR default"));
        check(DrawerPrefs.windowLayout(drawer) == -1, "INAIR default clears the launch override");
        checkHeader(actual);
        finish();
        start();
        checkMenu(actual, -1);
        inst.runOnMainSync(drawer::closeNavigationMenus);
        inst.waitForIdleSync();
    }

    private void checkHeader(int actual) {
        String expected = "Window: " + DrawerPrefs.WINDOW_LABELS[actual + 1];
        View button = tag("app-drawer-window");
        check(expected.contentEquals(button.getContentDescription()), "Shape announcement matches the open window");
        TextView label = tag("app-drawer-window-label");
        if (actual != DisplayModePanel.LAYOUT_PORTRAIT) check(label != null, "Wide header includes a shape label");
        if (label != null && label.isShown()) check(expected.equals(plain(label)), "Visible header text matches its announcement");
        int[] icons = {R.drawable.ic_window_portrait, R.drawable.ic_window_landscape, R.drawable.ic_window_wide};
        ImageView shown = tag("app-drawer-window-icon");
        check(shown != null && sameIcon(shown.getDrawable(), drawer.getDrawable(icons[actual])),
                "The header icon represents the observed shape");
    }

    private static boolean sameIcon(Drawable actual, Drawable expected) {
        if (actual == null || actual.getConstantState() == null || expected == null) return false;
        Bitmap first = icon(actual.getConstantState().newDrawable().mutate());
        Bitmap second = icon(expected.mutate());
        try { return first.sameAs(second); }
        finally { first.recycle(); second.recycle(); }
    }

    private static Bitmap icon(Drawable drawable) {
        drawable.clearColorFilter();
        drawable.setTint(Color.WHITE);
        drawable.setBounds(0, 0, 64, 64);
        Bitmap bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        drawable.draw(new Canvas(bitmap));
        return bitmap;
    }

    private void checkMenu(int actual, int saved) {
        click(tag("app-drawer-window"));
        for (int choice = -1; choice <= DisplayModePanel.LAYOUT_WIDE; choice++) {
            String label = DrawerPrefs.WINDOW_LABELS[choice + 1];
            TextView item = row(label);
            check(item != null && item.isEnabled(), "Shape chooser offers " + label);
            check((label + ", selected").equals(String.valueOf(item.getContentDescription())) == (choice == saved),
                    "Chooser checkmark follows the saved launch rule for " + label);
        }
        TextView selected = row(DrawerPrefs.WINDOW_LABELS[saved + 1]);
        check(selected.isClickable() && selected.isFocusable(), "The saved choice can still be selected again");
        TextView caption = tag(DrawerMenu.TAG + "-current-window");
        if (actual == saved) {
            check(caption == null || !caption.isShown(), "A matching saved shape has no duplicate current-window caption");
        } else {
            check(caption != null && caption.isShown() && plain(caption).equals("Current window: " + DrawerPrefs.WINDOW_LABELS[actual + 1]),
                    "The checked rule explains the actual current window shape");
            ViewGroup rows = (ViewGroup) selected.getParent();
            check(caption.getParent() == rows && rows.indexOfChild(caption) == rows.indexOfChild(selected) + 1
                            && screenY(caption) >= screenY(selected) + selected.getHeight(),
                    "Current window is immediately below the saved row");
            check(!caption.isClickable() && !caption.isFocusable() && caption.getTextSize() < selected.getTextSize()
                            && caption.getCurrentTextColor() == PodUi.SECONDARY && caption.getCompoundDrawables()[2] == null,
                    "The current shape is small gray information without another checkmark");
        }
        TextView note = tag(DrawerMenu.TAG + "-note");
        check(note != null && note.isShown() && plain(note).equals(noteText(saved)), "Chooser explains the separately saved launch shape");
        check(!note.isClickable() && !note.isFocusable() && screenY(note) >= screenY(row("Widescreen")) + row("Widescreen").getHeight(),
                "The informational note follows the Widescreen choice");
        check(note.getLayout() != null && note.getLineCount() > 0 && note.getLineCount() <= 2
                        && note.getLayout().getEllipsisCount(note.getLineCount() - 1) == 0, "Launch note is readable");
        int warningLength = 0;
        CharSequence value = note.getText();
        if (value instanceof Spanned spans) {
            for (ForegroundColorSpan span : spans.getSpans(0, value.length(), ForegroundColorSpan.class)) {
                if (span.getForegroundColor() == PodUi.WARNING) {
                    check(saved >= 0 && spans.getSpanStart(span) == plain(note).indexOf("Overrides INAIR on launch")
                            && spans.getSpanEnd(span) == value.length(), "Only the override explanation is amber");
                    warningLength += spans.getSpanEnd(span) - spans.getSpanStart(span);
                }
            }
        }
        check(warningLength == (saved < 0 ? 0 : "Overrides INAIR on launch".length()) && note.getCurrentTextColor() != PodUi.WARNING,
                "The default note is neutral and only an explicit launch override gets a warning");
        check(DrawerPrefs.windowLayout(drawer) == saved, "Reading the actual shape preserves the launch preference");
    }

    private void selection() {
        View shortcut = tag("app-drawer-select-shortcut");
        check(shortcut != null, "The hint row has a Select apps shortcut");
        View row = tag("app-drawer-hint-row");
        TextView hint = tag("app-drawer-hint");
        View legend = tag("app-drawer-smart-legend");
        check(shortcut.getParent() == row, "Select apps belongs to the hint row");
        float textLeft = screenX(hint) + (hint.getWidth() - hint.getLayout().getLineWidth(0)) / 2f;
        boolean displayed = shortcut.isShown() && shortcut.getWidth() > 0 && shortcut.getHeight() > 0;
        TextView shortcutLabel = null;
        int shortcutGap = 0;
        if (textLeft - screenX(row) >= shortcut.getMeasuredWidth() + PodUi.dp(drawer, 12)) {
            check(displayed, "Select apps is shown where the centered hint leaves room");
        }
        if (displayed) {
            check(shortcut.isClickable() && shortcut.isFocusable()
                            && "Select apps".contentEquals(String.valueOf(shortcut.getContentDescription())),
                    "Select apps has a named, focusable action");
            check(shortcut.getWidth() >= PodUi.dp(drawer, 44) && shortcut.getHeight() >= PodUi.dp(drawer, 44),
                    "The shortcut has a 44 dp tap target");
            // Sample the composed artwork while it is actually presented at the natural row width.
            ViewGroup action = (ViewGroup) shortcut;
            shortcutLabel = (TextView) action.getChildAt(1);
            int split = screenX(shortcutLabel) - screenX(shortcut);
            shortcutGap = inkBounds(shortcut, split, shortcut.getWidth()).left - inkBounds(shortcut, 0, split).right;
            check(screenX(shortcut) + shortcut.getWidth() <= textLeft + 2, "The shortcut leaves the centered hint readable");
            if (legend.isShown() && overlapsVertically(shortcut, legend)) {
                Rect leftInk = inkBounds(shortcut), rightInk = inkBounds(legend);
                int leftGap = screenX(shortcut) + leftInk.left - screenX(row);
                int rightGap = screenX(row) + row.getWidth() - screenX(legend) - rightInk.right;
                check(Math.abs(leftGap - rightGap) <= 2, "Select and Smart folder have matching visual edge insets: " + leftGap + ", " + rightGap);
            }
            click(shortcut);
            check(tag("app-drawer-selection").isShown() && !hint.isShown(), "Shortcut enters app selection");
            click(tag("app-drawer-selection-done"));
        }
        int initialWidth = row.getLayoutParams().width;
        try {
            setWidth(row, PodUi.dp(drawer, 130));
            check(!shortcut.isShown() || ((shortcut.getWidth() == 0 || shortcut.getHeight() == 0)
                            && !shortcut.isClickable() && !shortcut.isFocusable()
                            && shortcut.getImportantForAccessibility() == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS),
                    "A narrow hint row removes the shortcut from touch, focus and accessibility");
            click(tag("app-drawer-menu-button"));
            click(row("Select apps"));
            check(tag("app-drawer-selection").isShown(), "The overflow menu still enters selection when the shortcut is hidden");
            selectAll();
            click(tag("app-drawer-selection-done"));
        } finally { setWidth(row, initialWidth); }
        if (shortcutLabel != null) checkTwoSpaces("Select apps icon to label", shortcutLabel, shortcutGap);
    }

    private void selectAll() {
        View control = tag("app-drawer-select-all");
        check(control instanceof TextView && "All".contentEquals(((TextView) control).getText()),
                "Selection mode shows All beside the checkbox");
        TextView all = (TextView) control;
        check(all.isShown() && all.isClickable() && all.isFocusable() && all.getHeight() >= PodUi.dp(drawer, 44),
                "All is one focusable action with a 44 dp tap target");
        List<View> fullList = selectableCells();
        Set<String> allTags = cellTags(fullList);
        check(allTags.size() > 1, "The emulator supplies multiple selectable apps");
        checkAllState(all, false, false);
        checkPicked(Set.of());
        int initialGap = checkAllSpacing(all);
        checkNarrowCount(all);
        click(all);
        checkAllState(all, true, false);
        checkPicked(allTags);
        check(Math.abs(checkAllSpacing(all) - initialGap) <= PodUi.dp(drawer, 3),
                "The checked count keeps All next to its words");
        click(all);
        checkAllState(all, false, false);
        checkPicked(Set.of());

        String firstTag = (String) fullList.get(0).getTag();
        click(tag(firstTag));
        checkAllState(all, false, true);
        checkPicked(Set.of(firstTag));
        check(Math.abs(checkAllSpacing(all) - initialGap) <= PodUi.dp(drawer, 3),
                "A one-app count keeps All next to its words");
        click(tag(firstTag));

        EditText search = tag("app-drawer-search");
        inst.runOnMainSync(() -> search.setText("Sett"));
        settle();
        Set<String> matches = cellTags(selectableCells());
        check(matches.contains("app-drawer-cell:com.android.settings") && matches.size() < allTags.size(),
                "The Settings search narrows the actual selectable app list");
        click(all);
        checkAllState(all, true, false);
        checkPicked(matches);
        inst.runOnMainSync(() -> search.setText(""));
        settle();
        check(cellTags(selectableCells()).equals(allTags), "Clearing search restores every selectable app");
        checkAllState(all, false, true);
        checkPicked(matches);
    }

    private int checkAllSpacing(TextView all) {
        TextView count = tag("app-drawer-selection-count");
        View done = tag("app-drawer-selection-done"), bar = tag("app-drawer-selection");
        View move = tag("app-drawer-selection-move"), favorite = tag("app-drawer-selection-favorite"), hide = tag("app-drawer-selection-hide");
        check(count.getWidth() > 0 && count.getHeight() > 0 && count.getLineCount() == 1,
                "The selection count has room for one displayed line");
        Rect countInk = inkBounds(count);
        Rect checkboxInk = inkBounds(all, 0, all.getCompoundPaddingLeft());
        Rect allTextInk = inkBounds(all, all.getCompoundPaddingLeft(), all.getWidth());
        int gap = screenX(all) + checkboxInk.left - screenX(count) - countInk.right;
        check(gap >= PodUi.dp(drawer, 8) && gap <= PodUi.dp(drawer, 16),
                "All stays beside the displayed selection count; ink gap " + gap + " px");
        checkTwoSpaces("Close icon to selection count", count, screenX(count) + countInk.left - screenX(done) - inkBounds(done).right);
        checkTwoSpaces("Checkbox to All label", all, allTextInk.left - checkboxInk.right);
        check(screenX(done) + done.getWidth() <= screenX(count) && screenX(count) + count.getWidth() <= screenX(all)
                        && screenX(all) + all.getWidth() <= screenX(move) && screenX(move) + move.getWidth() <= screenX(favorite)
                        && screenX(favorite) + favorite.getWidth() <= screenX(hide),
                "The count and All stay together without overlapping the three actions");
        check(Math.abs(screenX(hide) + hide.getWidth() - (screenX(bar) + bar.getWidth() - bar.getPaddingRight())) <= 2,
                "The action buttons stay at the far right of the selection bar");
        check(all.getLineCount() == 1 && all.getLayout().getEllipsisCount(0) == 0 && all.getPaint().measureText("All")
                        <= all.getWidth() - all.getCompoundPaddingLeft() - all.getCompoundPaddingRight() + 1,
                "The label and checkbox both fit their control");
        return gap;
    }

    private void checkTwoSpaces(String pair, TextView label, int gap) {
        float spaces = label.getPaint().measureText("  ");
        check(Math.abs(gap - spaces) <= 2f, pair + " matches two spaces (" + gap + " px, expected " + spaces + " px)");
    }

    private void checkNarrowCount(TextView all) {
        View bar = tag("app-drawer-selection");
        int oldWidth = bar.getLayoutParams().width;
        int narrow = PodUi.dp(drawer, 72) + all.getWidth();
        for (String suffix : new String[]{"done", "move", "favorite", "hide"})
            narrow += tag("app-drawer-selection-" + suffix).getWidth();
        try {
            setWidth(bar, Math.min(narrow, bar.getWidth()));
            TextView count = tag("app-drawer-selection-count");
            check(count.getLayout() != null && count.getLayout().getEllipsisCount(0) > 0,
                    "The prompt ellipsizes in a narrow selection bar");
            checkAllSpacing(all);
        } finally { setWidth(bar, oldWidth); }
    }

    private void checkAllState(TextView all, boolean checked, boolean mixed) {
        String state = checked ? "checked" : mixed ? "partly checked" : "not checked";
        check(all.getCompoundDrawables()[0] instanceof DrawerMenu.BoxMark mark && mark.checked == checked && mark.some == mixed,
                "The leading checkbox displays " + state);
        check(("Select all, " + state).contentEquals(all.getContentDescription())
                        && (checked ? "Clear selection" : "Select all").contentEquals(all.getTooltipText()),
                "All announces its current state and next action");
        boolean[] announced = {false};
        inst.runOnMainSync(() -> {
            AccessibilityNodeInfo node = all.createAccessibilityNodeInfo();
            announced[0] = android.widget.CheckBox.class.getName().contentEquals(node.getClassName())
                    && node.isCheckable() && node.isChecked() == checked;
            node.recycle();
        });
        check(announced[0], "All exposes its checkbox role and state to accessibility");
    }

    private List<View> selectableCells() {
        List<View> cells = new ArrayList<>();
        LauncherAppPickerInstrumentation.collectCells(tag("app-drawer-grid"), cells);
        return cells;
    }

    private static Set<String> cellTags(List<View> cells) {
        Set<String> tags = new HashSet<>();
        for (View cell : cells) tags.add((String) cell.getTag());
        return tags;
    }

    private void checkPicked(Set<String> expected) {
        Set<String> active = new HashSet<>();
        for (View cell : selectableCells()) {
            String cellTag = (String) cell.getTag();
            if (cell.isActivated()) active.add(cellTag);
            String suffix = expected.contains(cellTag) ? ", selected" : ", not selected";
            check(String.valueOf(cell.getContentDescription()).endsWith(suffix), "Selected state for " + cellTag);
        }
        String count = expected.isEmpty() ? "Tap apps to select them"
                : expected.size() + (expected.size() == 1 ? " app selected" : " apps selected");
        TextView label = tag("app-drawer-selection-count");
        check(active.equals(expected) && count.equals(plain(label)), "Selected app tiles and count match the action");
    }

    private static Rect inkBounds(View view) {
        return inkBounds(view, 0, view.getWidth());
    }

    private static Rect inkBounds(View view, int start, int end) {
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        try {
            view.draw(new Canvas(bitmap));
            int left = bitmap.getWidth(), right = 0;
            for (int y = 0; y < bitmap.getHeight(); y++) for (int x = start; x < end; x++) {
                if (Color.alpha(bitmap.getPixel(x, y)) < 80) continue;
                left = Math.min(left, x); right = Math.max(right, x + 1);
            }
            if (right <= left) throw new AssertionError("The displayed control has no visible artwork");
            return new Rect(left, 0, right, bitmap.getHeight());
        } finally { bitmap.recycle(); }
    }

    private void setWidth(View view, int width) {
        inst.runOnMainSync(() -> {
            ViewGroup.LayoutParams params = view.getLayoutParams();
            params.width = width;
            view.setLayoutParams(params);
        });
        settle();
    }

    private static boolean overlapsVertically(View a, View b) {
        return screenY(a) < screenY(b) + b.getHeight() && screenY(b) < screenY(a) + a.getHeight();
    }
    private static int screenX(View view) { int[] at = new int[2]; view.getLocationOnScreen(at); return at[0]; }
    private static int screenY(View view) { int[] at = new int[2]; view.getLocationOnScreen(at); return at[1]; }

    private void start() {
        drawer = (AppDrawerActivity) inst.startActivitySync(new Intent(context, AppDrawerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle();
    }
    private void finish() {
        if (drawer != null && !drawer.isFinishing() && !drawer.isDestroyed()) inst.runOnMainSync(drawer::finish);
        inst.waitForIdleSync();
    }
    private void settle() {
        inst.waitForIdleSync();
        SystemClock.sleep(150);
        inst.waitForIdleSync();
    }
    private void click(View view) {
        check(view != null && view.isClickable() && view.isEnabled(), "Clickable control is available");
        inst.runOnMainSync(view::performClick);
        settle();
    }
    private <T extends View> T tag(String tag) { return drawer.getWindow().getDecorView().findViewWithTag(tag); }
    private static String plain(TextView text) { return text.getText().toString().replace(LastWords.NO_BREAK, ' '); }
    private TextView row(String label) { return find(tag(DrawerMenu.TAG), label); }
    private static TextView find(View view, String label) {
        if (view instanceof TextView text && text.isClickable() && plain(text).equals(label)) return text;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            TextView found = find(group.getChildAt(i), label);
            if (found != null) return found;
        }
        return null;
    }
    private void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }
}
