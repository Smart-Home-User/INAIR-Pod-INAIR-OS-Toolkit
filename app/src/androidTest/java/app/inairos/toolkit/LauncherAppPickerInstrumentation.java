package app.inairos.toolkit;

import android.app.Activity;
import android.app.Dialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;

/** Emulator-only picker checks; no shortcut is saved or privileged service started. */
public final class LauncherAppPickerInstrumentation extends Instrumentation {
    private int checks;
    private Activity activity;
    private Dialog dialog;
    private boolean drawerOnly;
    private final ArrayList<String> chosen = new ArrayList<>();

    private void check(boolean value, String label) {
        checks++;
        if (!value) throw new AssertionError(label);
    }

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        drawerOnly = args != null && "drawerOnly".equals(args.getString("fixture"));
        try {
            String emulator = (String) Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "ro.kernel.qemu");
            check("1".equals(emulator) && Build.VERSION.SDK_INT == 35,
                    "Owned API35 emulator only");
            getTargetContext().getSharedPreferences("inair_os_toolkit", 0).edit()
                    .putBoolean("start_on_boot", false)
                    .putBoolean("controller_requested", false).commit();
            BootRecoveryCoordinator.startupSettingChanged(getTargetContext(), false);
            start();
        } catch (Throwable failure) {
            Bundle result = new Bundle();
            result.putString("result", "FAIL: " + failure);
            finish(0, result);
        }
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            // Measure resting looks: an earlier suite's key presses leave the emulator out of touch
            // mode, where the first button shows its D-pad focus outline.
            setInTouchMode(true);
            if (drawerOnly) {
                result.putString("result", "PASS: " + drawerChecks() + " app drawer checks");
                finish(-1, result);
                return;
            }
            activity = startActivitySync(new Intent(getTargetContext(),
                    ButtonRemappingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Throwable[] failure = {null};
            waitForIdleSync();
            runOnMainSync(() -> {
                try {
                    save(activity.getWindow().getDecorView(),
                            "button-remapping-553.png");
                } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw failure[0];
            runOnMainSync(() -> dialog = LauncherAppPicker.show(activity, "Choose an app",
                    "app.inairos.toolkit", 0, chosen::add));
            waitForIdleSync();
            runOnMainSync(() -> {
                try { inspect(); }
                catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw failure[0];
            // Apps / Activities / Shortcuts picker, prompt and permission records.
            int launchChecks = LaunchTargetChecks.run(this, activity);
            int drawerChecks = drawerChecks();
            result.putString("result", "PASS: " + checks
                    + " launcher picker search/selection/cancel/layout checks; "
                    + launchChecks + " launch target checks; " + drawerChecks + " app drawer checks");
            finish(-1, result);
        } catch (Throwable failure) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(failure));
            finish(0, result);
        } finally {
            runOnMainSync(() -> {
                if (dialog != null && dialog.isShowing()) dialog.dismiss();
                if (activity != null) activity.finish();
            });
        }
    }

    private void inspect() throws Exception {
        View content = dialog.getWindow().getDecorView();
        check(dialog.isShowing(), "Picker shown");
        check(content.getWidth() > 0 && content.getHeight() > 0,
                "Picker has measured bounds");
        EditText search = findSearch(content);
        Button cancel = findButton(content, "Cancel");
        check(search != null && cancel != null, "Search and Cancel visible");
        check(cancel.getHeight() >= PodUi.dp(activity, 48), "Cancel target height");
        check(findRow(content, "INAIR OS Toolkit, selected app") != null,
                "Saved app has selected state");
        save(content, "launcher-picker-553.png");

        search.setText("  ina  ");
        check(findRow(content, "INAIR OS Toolkit, selected app") != null,
                "Case-insensitive trimmed app-name prefix");
        search.setText("AIR");
        check(findRow(content, "INAIR OS Toolkit, selected app") == null,
                "Interior app-name substring does not match");
        search.setText("app.inairos.toolkit");
        check(findRow(content, "INAIR OS Toolkit, selected app") == null,
                "Package identifier does not match");
        check(findText(content, "No app names start with that search.") != null,
                "Search empty state");
        cancel.performClick();
        check(!dialog.isShowing() && chosen.isEmpty(), "Cancel leaves assignment untouched");

        dialog = LauncherAppPicker.show(activity, "Choose an app",
                "app.inairos.toolkit", 0, chosen::add);
        View row = findRow(dialog.getWindow().getDecorView(),
                "INAIR OS Toolkit, selected app");
        check(row != null && row.getMinimumHeight() >= PodUi.dp(activity, 56),
                "App row has accessible target");
        row.performClick();
        row.performClick();
        check(chosen.size() == 1 && "app.inairos.toolkit".equals(chosen.get(0)),
                "Row returns package exactly once");
    }

    /** Build 704 app drawer: grid, two-line names, first-letters search. Nothing is opened. */
    private int drawerChecks() throws Throwable {
        int before = checks;
        check(AppDrawerActivity.columnsFor(300, 104) == 3 && AppDrawerActivity.columnsFor(1040, 104) == 10
                && AppDrawerActivity.columnsFor(0, 104) == 3, "Drawer column count");
        check(AppDrawerActivity.isDrawer("app.inairos.toolkit", AppDrawerActivity.COMPONENT)
                && !AppDrawerActivity.isDrawer("app.inairos.toolkit", "app.inairos.toolkit.MainActivity")
                && !AppDrawerActivity.isDrawer("other.app", AppDrawerActivity.COMPONENT), "Drawer task identity");
        // 709 drawer choices (favorites, recent, hidden, names, view) start empty for these
        // checks and are put back afterwards; folders are handled by folderChecks.
        java.util.Map<String, ?> savedStore = new java.util.HashMap<>(drawerStore().getAll());
        drawerStore().edit().remove(DrawerPrefs.FAVORITES).remove(DrawerPrefs.HIDDEN)
                .remove(DrawerPrefs.NAMES).remove(DrawerPrefs.RECENT).remove(DrawerPrefs.SORT)
                .remove(DrawerPrefs.ICON_SIZE).remove(DrawerPrefs.LABELS)
                .remove(DrawerPrefs.SHOW_RECENT).remove(DrawerPrefs.SEARCH_KEYBOARD)
                .remove(DrawerPrefs.LAYOUT).remove(DrawerPrefs.SMART_HIDDEN).remove(DrawerPrefs.SMART_OVERRIDES)
                .remove(DrawerPrefs.CONTENT).remove(DrawerFolders.KEY)
                // The older grid checks expect no smart folder section; 713's checks turn it on.
                .putBoolean(DrawerPrefs.SMART_ON, false).commit();
        Activity drawer = startActivitySync(new Intent(getTargetContext(), AppDrawerActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            waitForIdleSync();
            Throwable[] failure = {null};
            runOnMainSync(() -> {
                try {
                    View root = drawer.getWindow().getDecorView();
                    ViewGroup grid = root.findViewWithTag("app-drawer-grid");
                    EditText search = root.findViewWithTag("app-drawer-search");
                    check(grid != null && search != null && grid.getChildCount() > 1, "Drawer grid and search");
                    ViewGroup first = (ViewGroup) grid.getChildAt(0);
                    check(first.getChildCount() >= 3, "At least three columns");
                    int height = -1, nameHeight = -1;
                    for (int r = 0; r < grid.getChildCount(); r++) {
                        if (!(grid.getChildAt(r) instanceof ViewGroup row)) continue;
                        for (int c = 0; c < row.getChildCount(); c++) {
                            View cell = row.getChildAt(c);
                            if (!(cell instanceof ViewGroup group) || group.getChildCount() < 2) continue;
                            TextView name = (TextView) group.getChildAt(1);
                            if (height < 0) { height = cell.getHeight(); nameHeight = name.getHeight(); }
                            check(cell.getHeight() == height && name.getHeight() == nameHeight,
                                    "Every cell and name the same height (two lines reserved)");
                            check(name.getMaxLines() == 2 && name.getEllipsize() == android.text.TextUtils.TruncateAt.END,
                                    "Names wrap to two lines then end with ...");
                            check(cell.getHeight() >= PodUi.dp(drawer, 48), "Cell touch target");
                        }
                    }
                    check(nameHeight > 0 && hasCell(grid, "INAIR OS Toolkit"), "Toolkit listed");
                    // The count moved under the search box, at the right of the
                    // All / Apps / Folders tabs, in regular weight.
                    TextView count = root.findViewWithTag("app-drawer-count");
                    View tabRow = root.findViewWithTag("app-drawer-tab-row");
                    View tabsView = root.findViewWithTag("app-drawer-tabs");
                    View searchBox = (View) search.getParent();
                    check(count != null && tabsView != null && count.getParent() == tabRow
                            && tabsView.getParent() == tabRow && count.getLeft() >= tabsView.getRight()
                            && tabRow.getTop() >= ((View) searchBox.getParent()).getBottom()
                            && count.getText().toString().endsWith("apps") && tabsView.getVisibility() == View.VISIBLE,
                            "715: tabs under the search box, the count at their right: " + (count == null ? null : count.getText()));
                    check(count.getTypeface() == null || !count.getTypeface().isBold(), "715: the count is regular weight");
                    check(root.findViewWithTag("app-drawer-tab-all").isSelected()
                            && !root.findViewWithTag("app-drawer-tab-apps").isSelected(), "715: All is the default tab");
                    TextView allTab = root.findViewWithTag("app-drawer-tab-all"), appsTab = root.findViewWithTag("app-drawer-tab-apps");
                    check(Math.abs((tabsView.getLeft() + tabsView.getRight()) / 2 - tabRow.getWidth() / 2) <= 2
                            && tabsView.getBackground() == null && allTab.getBackground() == null,
                            "715: All | Apps | Folders are plain text, centred under the search box");
                    check(allTab.getTypeface() != null && allTab.getTypeface().isBold()
                            && (appsTab.getTypeface() == null || !appsTab.getTypeface().isBold())
                            && allTab.getCurrentTextColor() != appsTab.getCurrentTextColor()
                            && allTab.getHeight() >= PodUi.dp(drawer, 40) - 1,
                            "715: the open tab is bold and coloured; tabs keep a 40-unit target");
                    headerChecks((AppDrawerActivity) drawer, root);
                    gridDotsChecks(drawer, root);
                    check(search.getHeight() == PodUi.dp(drawer, AppDrawerActivity.SEARCH_DP),
                            "Search box is the compact height");
                    check(root.findViewWithTag("app-drawer-message").getVisibility() == View.GONE,
                            "No message line until there is a message");
                    save(root, "app-drawer-706.png");
                    // A Keyboard menu replaces the "Keyboard on open" switch.
                    boolean keyboardBefore = AppPreferences.isAppDrawerKeyboardEnabled(drawer);
                    root.findViewWithTag("app-drawer-keyboard").performClick();
                    View keyboardMenu = root.findViewWithTag(DrawerMenu.TAG);
                    check(keyboardMenu != null && findText(keyboardMenu, "Full built-in keyboard") != null
                            && findText(keyboardMenu, "Show when the drawer opens") != null
                            && (AppDrawerActivity.SYSTEM_KEYBOARD + ", selected").contentEquals(
                                    findText(keyboardMenu, AppDrawerActivity.SYSTEM_KEYBOARD).getContentDescription()),
                            "Keyboard menu: system keyboard chosen by default, keypad, Show when the drawer opens");
                    // The longer "System keyboard & side keys" still fits the menu on one
                    // line next to its check mark, so it is never cut short.
                    // Menus fit their longest row; the card's own width is the limit.
                    int menuWidth = root.findViewWithTag(DrawerMenu.TAG + "-card").getLayoutParams().width;
                    TextView systemRow = findText(keyboardMenu, AppDrawerActivity.SYSTEM_KEYBOARD);
                    float systemNeeded = systemRow.getPaint().measureText(AppDrawerActivity.SYSTEM_KEYBOARD)
                            + systemRow.getCompoundPaddingLeft() + systemRow.getCompoundPaddingRight();
                    check(systemNeeded <= menuWidth,
                            "System keyboard & side keys fits the menu: " + systemNeeded + " of " + menuWidth);
                    // The menu is wide enough for "Show when the drawer opens" on one line
                    // beside its switch, inside its inset card.
                    TextView onOpen = findText(keyboardMenu, "Show when the drawer opens");
                    View onOpenBox = (View) onOpen.getParent();
                    float onOpenNeeded = onOpen.getPaint().measureText("Show when the drawer opens")
                            + onOpen.getCompoundPaddingLeft() + onOpen.getCompoundPaddingRight()
                            + onOpenBox.getPaddingLeft() + onOpenBox.getPaddingRight();
                    check(onOpenNeeded <= menuWidth,
                            "716: Show when the drawer opens fits on one line: " + onOpenNeeded + " of " + menuWidth);
                    check(menuWidth <= PodUi.dp(drawer, DrawerMenu.MAX_WIDTH_DP)
                            && menuWidth <= onOpenNeeded + PodUi.dp(drawer, DrawerMenu.SLACK_DP + 1),
                            "716: the keyboard menu is just wider than its longest row (" + menuWidth + ")");
                    // "Show when the drawer opens" is a setting, not a third keyboard: its
                    // own card with a switch, and no divider line above it.
                    TextView setting = findText(keyboardMenu, "Show when the drawer opens");
                    View settingBox = (View) setting.getParent();
                    ViewGroup menuRows = (ViewGroup) settingBox.getParent();
                    int settingIndex = menuRows.indexOfChild(settingBox);
                    View above = settingIndex > 0 ? menuRows.getChildAt(settingIndex - 1) : null;
                    check((DrawerMenu.TAG + "-setting").equals(setting.getTag())
                            && setting.getCompoundDrawables()[2] instanceof DrawerMenu.SwitchMark mark
                            && mark.on == keyboardBefore
                            && setting.getContentDescription().toString().startsWith(
                                    "Show when the drawer opens, " + (keyboardBefore ? "on" : "off"))
                            && above instanceof TextView && settingIndex == menuRows.getChildCount() - 1,
                            "715: the keyboard setting is a card with a switch, no line above it");
                    check(settingBox.getPaddingLeft() > 0 && settingBox.getPaddingRight() > 0,
                            "715: the setting card is inset from the menu's edges");
                    save(root, "app-drawer-keyboard-menu-715.png");
                    findText(keyboardMenu, "Show when the drawer opens").performClick();
                    check(AppPreferences.isAppDrawerKeyboardEnabled(drawer) == !keyboardBefore
                            && root.findViewWithTag(DrawerMenu.TAG) != null,
                            "Show when the drawer opens saves the choice; the menu stays open");
                    findText(root.findViewWithTag(DrawerMenu.TAG), "Show when the drawer opens").performClick();
                    check(AppPreferences.isAppDrawerKeyboardEnabled(drawer) == keyboardBefore,
                            "Show when the drawer opens restores the choice");
                    check(((AppDrawerActivity) drawer).closeNavigationMenus() && root.findViewWithTag(DrawerMenu.TAG) == null
                            && root.findViewWithTag("app-drawer-keyboard-switch") == null,
                            "Back closes the Keyboard menu; the old switch is gone");
                    search.setText("  set ");
                    check(hasCell(grid, "Settings"), "Prefix search finds Settings");
                    check(allCellsStartWith(grid, "set"), "Search matches name starts only");
                    check(count.getText().toString().contains(" of "), "Count shows matches while searching");
                    check(tabsView.getVisibility() == View.INVISIBLE && count.isShown(),
                            "715: the tabs step aside while searching; the count stays");
                    // 706 regression: focusing or typing in search hid the whole app list.
                    View results = root.findViewWithTag("app-drawer-scroll");
                    search.requestFocus();
                    check(search.hasFocus() && results.getVisibility() == View.VISIBLE
                                    && grid.isShown(),
                            "App list stays visible while search has focus and text");
                    save(root, "app-drawer-search-706.png");
                    search.setText("com.android");
                    check(findText(root, "No app names start with that search.") != null,
                            "Package names never match");
                    search.setText("");
                    check(hasCell(grid, "INAIR OS Toolkit"), "Clearing search restores the list");
                    check(tabsView.getVisibility() == View.VISIBLE, "715: the tabs come back with the full list");
                } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw failure[0];
            folderChecks((AppDrawerActivity) drawer);
            folderSizeChecks((AppDrawerActivity) drawer);
            drawer724Checks((AppDrawerActivity) drawer);
            drawer725Checks((AppDrawerActivity) drawer);
            drawer709Checks((AppDrawerActivity) drawer);
            // 713 runs before 711, whose last check closes the drawer with its X.
            drawer713Checks((AppDrawerActivity) drawer);
            drawer711Checks((AppDrawerActivity) drawer);
        } finally {
            runOnMainSync(drawer::finish);
            restoreDrawerStore(savedStore);
        }
        return checks - before;
    }

    /** Header Sort (current order in bold), Layout toggle, Keyboard, Menu (three dots)
     *  and X in that order, every button with a tooltip; labels only outside portrait. */
    private void headerChecks(AppDrawerActivity drawer, View root) {
        // The search box is see-through: a faint fill, a light outline, blue while typing.
        View searchBox = root.findViewWithTag("app-drawer-search-box");
        android.graphics.drawable.StateListDrawable looks = (android.graphics.drawable.StateListDrawable) searchBox.getBackground();
        android.graphics.drawable.Drawable restLook = looks.getStateDrawable(looks.findStateDrawableIndex(new int[0]));
        android.graphics.drawable.Drawable typingLook = looks.getStateDrawable(
                looks.findStateDrawableIndex(new int[]{android.R.attr.state_focused}));
        EditText field = root.findViewWithTag("app-drawer-search");
        check(restLook instanceof android.graphics.drawable.GradientDrawable fill && fill.getColor() != null
                && android.graphics.Color.alpha(fill.getColor().getDefaultColor()) <= 24
                && field.getCurrentTextColor() == PodUi.TEXT && field.getCurrentHintTextColor() == PodUi.SECONDARY
                && typingLook != restLook && ((ViewGroup) searchBox).addStatesFromChildren(),
                "720: the search box is see-through with a light outline that changes while typing");
        View sort = root.findViewWithTag("app-drawer-sort"), layoutButton = root.findViewWithTag("app-drawer-layout"),
                keyboard = root.findViewWithTag("app-drawer-keyboard"), menuButton = root.findViewWithTag("app-drawer-menu-button"),
                close = root.findViewWithTag("app-drawer-close"), newFolder = root.findViewWithTag("app-drawer-new-folder");
        View searchRowBox = root.findViewWithTag("app-drawer-search-box");
        check(sort != null && layoutButton != null && keyboard != null && menuButton != null && close != null
                && sort.getRight() <= layoutButton.getLeft() && layoutButton.getRight() <= menuButton.getLeft()
                && menuButton.getRight() <= close.getLeft() && keyboard.getParent() != sort.getParent(),
                "731: header order Sort, Layout, Window, Menu, X; Keyboard is no longer in the top bar");
        ViewGroup searchRowGroup = (ViewGroup) searchRowBox.getParent();
        View backspace = root.findViewWithTag("app-drawer-search-backspace");
        check(backspace instanceof SearchBackspaceButton && backspace.getParent() == searchRowGroup
                && searchRowGroup.getChildAt(1) == backspace && backspace.getLeft() >= searchRowBox.getRight()
                && keyboard.getLeft() >= backspace.getRight() && backspace.getHeight() >= PodUi.dp(drawer, 36) - 1,
                "743: backspace sits between the search box and the Keyboard button");
        check(keyboard.getParent() == searchRowGroup && searchRowGroup.getChildCount() == 3
                && searchRowGroup.getChildAt(2) == keyboard && searchRowBox.getRight() <= keyboard.getLeft()
                && keyboard.getHeight() == searchRowBox.getHeight() && keyboard.getBackground() == null
                && keyboard.getWidth() >= PodUi.dp(drawer, 44) - 1
                && (newFolder == null || newFolder.getParent().getParent() != searchRowGroup.getParent()),
                "731: the search row is the box, backspace (743) and Keyboard (no box of its own, as tall as the box); New folder moved");
        check(root.findViewWithTag("app-drawer-view") == null, "715: the old View button is gone");
        boolean portrait = PodUi.windowClass(drawer) == PodUi.WindowClass.PORTRAIT;
        TextView sortLabel = root.findViewWithTag("app-drawer-sort-label");
        String expected = portrait ? "A\u2013Z" : "Sort by: A\u2013Z";
        check(sortLabel != null && expected.contentEquals(sortLabel.getText()),
                "715: the Sort button shows the current order: " + (sortLabel == null ? null : sortLabel.getText()));
        boolean boldValue = false;
        if (sortLabel.getText() instanceof android.text.Spanned spanned)
            for (android.text.style.StyleSpan span : spanned.getSpans(0, spanned.length(), android.text.style.StyleSpan.class))
                boldValue |= span.getStyle() == android.graphics.Typeface.BOLD
                        && spanned.getSpanStart(span) == spanned.length() - 3 && spanned.getSpanEnd(span) == spanned.length();
        check(boldValue, "715: only the order itself (A-Z) is bold");
        check(sortLabel.getWidth() >= sortLabel.getPaint().measureText(sortLabel.getText().toString()) - 1,
                "715: the Sort text is not cut short");
        check("Sort by: Name (A\u2013Z)".contentEquals(sort.getContentDescription()), "715: Sort says its full order to screen readers");
        TextView viewLabel = root.findViewWithTag("app-drawer-layout-label");
        boolean gridNow = DrawerPrefs.layout(drawer) == DrawerPrefs.LAYOUT_GRID;
        check("Change view".contentEquals(layoutButton.getTooltipText())
                && ("View: " + (gridNow ? "Grid" : "List")).contentEquals(layoutButton.getContentDescription())
                && viewLabel != null && viewLabel.getText().toString().equals((portrait ? "" : "View: ") + (gridNow ? "Grid" : "List"))
                && root.findViewWithTag("app-drawer-layout-chevron") != null
                && viewLabel.getWidth() >= viewLabel.getPaint().measureText(viewLabel.getText().toString()) - 1,
                "721: the layout button names the current view (" + (viewLabel == null ? null : viewLabel.getText())
                + ") and opens a dropdown");
        check(sort.getTooltipText() != null && keyboard.getTooltipText() != null && menuButton.getTooltipText() != null
                && close.getTooltipText() != null && (newFolder == null || newFolder.getTooltipText() != null),
                "715: every icon button has a hover tooltip");
        check(portrait == (root.findViewWithTag("app-drawer-menu-button-label") == null)
                && root.findViewWithTag("app-drawer-keyboard-label") == null,
                "715: Menu label only outside portrait; 731: Keyboard is an icon and chevron in every shape");
        check(portrait == (root.findViewWithTag("app-drawer-menu-button-icon") != null),
                "715: the three dots only in portrait; elsewhere just \"Menu\"");
        if (portrait) {
            android.widget.ImageView dots = root.findViewWithTag("app-drawer-menu-button-icon");
            int rest = dots.getImageTintList().getColorForState(dots.getDrawableState(), 0);
            menuButton.setHovered(true);
            int hovered = dots.getImageTintList().getColorForState(dots.getDrawableState(), 0);
            menuButton.setHovered(false);
            check(menuButton.getBackground() == null && rest == PodUi.SECONDARY && hovered == PodUi.CYAN
                    && menuButton.getWidth() >= PodUi.dp(drawer, AppDrawerActivity.HEADER_MIN_WIDTH_DP) - 1
                    && menuButton.getHeight() >= PodUi.dp(drawer, 48) - 1,
                    "718: the Menu ⋮ has nothing behind it and turns cyan on hover");
        }
        check(root.findViewWithTag("app-drawer-sort-chevron") != null
                && root.findViewWithTag("app-drawer-keyboard-chevron") != null
                && portrait == (root.findViewWithTag("app-drawer-menu-button-chevron") == null),
                "715: labelled buttons that open a list end in a chevron; 731: Keyboard always has one");
        android.widget.ImageView keyboardIcon = root.findViewWithTag("app-drawer-keyboard-icon");
        int keyboardRest = keyboardIcon.getImageTintList().getColorForState(keyboardIcon.getDrawableState(), 0);
        keyboard.setHovered(true);
        int keyboardHover = keyboardIcon.getImageTintList().getColorForState(keyboardIcon.getDrawableState(), 0);
        keyboard.setHovered(false);
        check(keyboardRest == PodUi.SECONDARY && keyboardHover == PodUi.CYAN,
                "731: the Keyboard icon is gray and turns cyan on hover, like the main page's");
        View divider = root.findViewWithTag("app-drawer-header-divider");
        check(divider != null && !divider.isClickable() && divider.getWidth() >= 1 && divider.getWidth() <= 3
                && menuButton.getRight() <= divider.getLeft() && divider.getRight() <= close.getLeft(),
                "715: a thin line between Menu and Close");
        check(root.findViewWithTag("app-drawer-header-divider-tools") == null,
                "731: no line before Menu now that Keyboard has moved to the search box");
        View windowButton = root.findViewWithTag("app-drawer-window");
        TextView windowLabel = root.findViewWithTag("app-drawer-window-label");
        int shape = DrawerShape870Fixture.expectedShape(drawer);
        check(windowButton != null && layoutButton.getRight() <= windowButton.getLeft()
                && windowButton.getRight() <= menuButton.getLeft()
                && ("Window: " + DrawerPrefs.WINDOW_LABELS[shape + 1]).contentEquals(windowButton.getContentDescription())
                && "Window shape".contentEquals(windowButton.getTooltipText())
                && root.findViewWithTag("app-drawer-window-chevron") != null
                && root.findViewWithTag("app-drawer-window-icon") != null
                && portrait == (windowLabel == null)
                && (windowLabel == null || (windowLabel.getText().toString().equals("Window: " + DrawerPrefs.WINDOW_LABELS[shape + 1])
                        && windowLabel.getWidth() >= windowLabel.getPaint().measureText(windowLabel.getText().toString()) - 1)),
                "722: the Window button sits after View, names the drawer's shape (icon only in portrait)");
        View header = (View) sort.getParent();
        check(close.getRight() <= header.getWidth(), "715: the header buttons fit the window");
        // One centred row (no subtitle), a little thinner; the hint sits under the tabs.
        int middle = header.getHeight() / 2;
        boolean centred = true;
        for (View child : new View[]{sort, layoutButton, windowButton, menuButton, close, divider})
            centred &= Math.abs((child.getTop() + child.getBottom()) / 2 - middle) <= 2;
        check(centred && header.getHeight() <= PodUi.dp(drawer, 48 + 2 * AppDrawerActivity.HEADER_PAD_DP) + 2,
                "716: the top bar is one centred row, " + header.getHeight() + " high");
        check(findText(root, "Tap an app to open it") == null, "716: the old subtitle is gone from the top bar");
        int pad = PodUi.dp(drawer, AppDrawerActivity.HEADER_SIDE_PAD_DP);
        check(layoutButton.getPaddingLeft() == pad && layoutButton.getPaddingRight() == pad
                && menuButton.getPaddingLeft() == pad && sort.getPaddingRight() == pad,
                "716/726: header buttons keep their (now 4-unit) side padding after the inset background");
        topBarGapChecks(drawer, header, portrait);
        TextView hint = root.findViewWithTag("app-drawer-hint");
        View tabRow = root.findViewWithTag("app-drawer-tab-row");
        boolean listLayout = DrawerPrefs.layout(drawer) == DrawerPrefs.LAYOUT_LIST;
        // On-screen positions: the hint sits inside the hint row with the smart-folder legend.
        int[] hintAt = new int[2], tabRowAt = new int[2];
        if (hint != null) hint.getLocationInWindow(hintAt);
        tabRow.getLocationInWindow(tabRowAt);
        check(hint != null && hintAt[1] >= tabRowAt[1] + tabRow.getHeight()
                && hint.getText().toString().startsWith("Tap to open")
                && hint.getText().toString().contains(listLayout ? "for options" : "Hold for options")
                && Math.abs(hintAt[0] + hint.getWidth() / 2 - (tabRowAt[0] + tabRow.getWidth() / 2)) <= 2
                && (hint.getGravity() & android.view.Gravity.HORIZONTAL_GRAVITY_MASK) == android.view.Gravity.CENTER_HORIZONTAL,
                "716: the hint is centred under the tabs: " + (hint == null ? null : hint.getText()));
    }

    /** Grid tiles show a ⋮ in their top-right corner only while hovered; a click on it
     *  opens the tile's menu, the rest of the tile still opens the app. */
    private void gridDotsChecks(Activity drawer, View root) {
        if (DrawerPrefs.layout(drawer) != DrawerPrefs.LAYOUT_GRID) return;
        View cell = root.findViewWithTag("app-drawer-cell:com.android.settings");
        check(cell != null && cell.getForeground() instanceof GridHoverDots, "716: grid tiles carry the hover dots");
        GridHoverDots dots = (GridHoverDots) cell.getForeground();
        check(!dots.shown(), "716: no dots at rest");
        float dotX = cell.getWidth() - PodUi.dp(drawer, 14), dotY = PodUi.dp(drawer, 14);
        tileHover(cell, android.view.MotionEvent.ACTION_HOVER_ENTER, cell.getWidth() / 2f, cell.getHeight() / 2f);
        tileHover(cell, android.view.MotionEvent.ACTION_HOVER_MOVE, cell.getWidth() / 2f, cell.getHeight() / 2f);
        int white = sample(cell, (int) dotX, (int) dotY);
        check(dots.shown() && !dots.pointed() && !dotsCyan(white) && luma(white) >= 200,
                "718: hovering the tile shows white dots (" + Integer.toHexString(white) + ")");
        tileHover(cell, android.view.MotionEvent.ACTION_HOVER_MOVE, dotX, dotY);
        int onDots = sample(cell, (int) dotX, (int) dotY);
        check(dots.pointed() && dotsCyan(onDots), "718: the dots turn cyan with the cursor on them ("
                + Integer.toHexString(onDots) + ")");
        try { save(cell, "app-drawer-grid-dots-718.png"); } catch (Exception error) { throw new RuntimeException(error); }
        tileHover(cell, android.view.MotionEvent.ACTION_HOVER_MOVE, cell.getWidth() / 2f, cell.getHeight() / 2f);
        check(dots.shown() && !dots.pointed(), "718: back to white when the cursor moves off them");
        tileHover(cell, android.view.MotionEvent.ACTION_HOVER_MOVE, dotX, dotY);
        tileHover(cell, android.view.MotionEvent.ACTION_HOVER_EXIT, dotX, dotY);
        check(!dots.shown() && !dots.pointed(), "718: leaving the tile from the dots hides them");
        cell.setHovered(true);
        check(dots.shown(), "716: the dots show while the tile is hovered");
        // The highlight is inset inside the cell; look at the drawable it wraps.
        android.graphics.drawable.Drawable tileBackground = cell.getBackground();
        if (tileBackground instanceof android.graphics.drawable.InsetDrawable insetBackground)
            tileBackground = insetBackground.getDrawable();
        check(tileBackground != null && tileBackground.getCurrent() instanceof android.graphics.drawable.GradientDrawable fill
                && fill.getColor() != null && android.graphics.Color.alpha(fill.getColor().getDefaultColor()) < 80,
                "720: the hover highlight is see-through, so the background shows");
        long now = android.os.SystemClock.uptimeMillis();
        float corner = cell.getWidth() - PodUi.dp(drawer, 10);
        check(dots.hit(corner, PodUi.dp(drawer, 10), now)
                && !dots.hit(cell.getWidth() / 2f, cell.getHeight() / 2f, now),
                "716: only the top-right corner counts as the dots");
        android.view.MotionEvent press = android.view.MotionEvent.obtain(now, now,
                android.view.MotionEvent.ACTION_DOWN, corner, PodUi.dp(drawer, 10), 0);
        cell.dispatchTouchEvent(press);
        press.recycle();
        android.view.MotionEvent cancel = android.view.MotionEvent.obtain(now, now,
                android.view.MotionEvent.ACTION_CANCEL, corner, PodUi.dp(drawer, 10), 0);
        cell.dispatchTouchEvent(cancel);
        cancel.recycle();
        cell.performClick();
        check(root.findViewWithTag(DrawerMenu.TAG) != null, "716: clicking the dots opens the tile's menu");
        ((AppDrawerActivity) drawer).closeNavigationMenus();
        cell.setHovered(false);
        check(!dots.shown() && !dots.hit(corner, PodUi.dp(drawer, 10),
                android.os.SystemClock.uptimeMillis() + GridHoverDots.PRESS_GRACE_MS + 50),
                "716: the dots hide again and stop counting once the cursor leaves");
    }

    /** Smart folders (built from the real apps' categories, the built-in list and hand
     *  choices; never moving apps) and the List layout. Leaves both off/grid. */
    private void drawer713Checks(AppDrawerActivity drawer) throws Throwable {
        View root = drawer.getWindow().getDecorView();
        String settings = "com.android.settings", chrome = "com.android.chrome";
        try {
            step(() -> {
                ((EditText) root.findViewWithTag("app-drawer-search")).setText("");
                DrawerFolders.save(drawer, new ArrayList<>());
                DrawerPrefs.setSmartFolders(drawer, true);
                drawer.reloadFolders();
            });
            step(() -> {
                ViewGroup grid = root.findViewWithTag("app-drawer-grid");
                check(root.findViewWithTag("app-drawer-section:Folders") != null
                        && root.findViewWithTag("app-drawer-section:Smart folders") == null,
                        "715: smart folders sit in the Folders section above the app list");
                // Expected folders from the same rules over the emulator's real apps.
                android.content.pm.PackageManager pm = drawer.getPackageManager();
                java.util.List<DrawerSmartFolders.AppInfo> infos = new ArrayList<>();
                java.util.Set<String> hiddenApps = DrawerPrefs.hidden(drawer);
                java.util.Set<String> vendor = java.util.Set.of("com.duoping.launcher",
                        "com.android.inairlauncher3", "com.android.dplauncher3");
                for (LauncherAppPicker.App app : LauncherAppPicker.installedLaunchers(pm, 0)) {
                    if (vendor.contains(app.packageName()) || hiddenApps.contains(app.packageName())) continue;
                    try {
                        android.content.pm.PackageInfo info = pm.getPackageInfo(app.packageName(), 0);
                        infos.add(new DrawerSmartFolders.AppInfo(app.packageName(),
                                info.applicationInfo.category,
                                (info.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_IS_GAME) != 0,
                                info.firstInstallTime));
                    } catch (Exception ignored) { }
                }
                java.util.Map<DrawerSmartFolders.Kind, java.util.List<String>> expected =
                        DrawerSmartFolders.build(infos, java.util.Map.of(), java.util.Set.of(), System.currentTimeMillis());
                check(!expected.isEmpty(), "The emulator's apps fill at least one smart folder: " + expected.keySet());
                for (DrawerSmartFolders.Kind kind : DrawerSmartFolders.Kind.values()) {
                    View cell = root.findViewWithTag("app-drawer-smart:" + kind.id);
                    check((cell != null) == expected.containsKey(kind),
                            "Smart folder " + kind.title + " shows only when it has apps");
                    if (cell != null) check(cell.findViewWithTag("app-drawer-smart-badge") != null
                            && cell.getContentDescription().toString().contains("smart folder"),
                            kind.title + " has the sparkle badge and says it is a smart folder");
                    // The badge pokes past the tile's corner, so its cell must not clip it.
                    if (cell instanceof ViewGroup group) check(!group.getClipChildren(),
                            kind.title + "'s sparkle badge is not cut off at the tile's corner");
                    if (cell != null) badgeChecks(drawer, cell, kind.title);
                }
                check(expected.containsKey(DrawerSmartFolders.Kind.TOOLS)
                                && expected.get(DrawerSmartFolders.Kind.TOOLS).contains(settings),
                        "Settings is in Tools (built-in list)");
                // Smart folders never move apps: Settings is still in the app list.
                check(root.findViewWithTag("app-drawer-cell:" + settings) != null,
                        "Apps in smart folders stay in the app list");
                check(grid.getChildCount() > 0, "Grid still renders");
                // Open Tools: a panel with no Rename/Delete and the note; Settings inside.
                root.findViewWithTag("app-drawer-smart:" + DrawerSmartFolders.Kind.TOOLS.id).performClick();
                View panel = root.findViewWithTag(AppDrawerActivity.FOLDER_PANEL_TAG);
                check(panel != null && panel.findViewWithTag("app-drawer-smart-note") != null
                        && panel.findViewWithTag("app-drawer-folder-rename") == null
                        && panel.findViewWithTag("app-drawer-folder-delete") == null
                        && panel.findViewWithTag("app-drawer-cell:" + settings) != null,
                        "A smart folder opens with its apps, a note and no Rename/Delete");
            });
            step(() -> save(root, "app-drawer-smart-713.png"));
            step(() -> {
                drawer.closeNavigationMenus();
                // 715 tabs: Folders shows only folders, Apps every app, All brings both back.
                root.findViewWithTag("app-drawer-tab-folders").performClick();
                check(DrawerPrefs.content(drawer) == DrawerPrefs.CONTENT_FOLDERS
                        && root.findViewWithTag("app-drawer-tab-folders").isSelected(), "715: Folders tab saved");
                TextView count = root.findViewWithTag("app-drawer-count");
                check(root.findViewWithTag("app-drawer-cell:" + settings) == null
                        && root.findViewWithTag("app-drawer-smart:" + DrawerSmartFolders.Kind.TOOLS.id) != null
                        && count.getText().toString().endsWith("folders")
                        && root.findViewWithTag("app-drawer-letters").getVisibility() == View.GONE,
                        "715: Folders tab: only folders, counted, no A-Z rail (" + count.getText() + ")");
                View heading = root.findViewWithTag("app-drawer-folders-heading");
                check(heading != null && heading.findViewWithTag("app-drawer-new-folder") != null
                        && ((ViewGroup) root.findViewWithTag("app-drawer-grid")).indexOfChild(heading) == 0,
                        "731: the Folders tab starts with its heading and New folder");
            });
            step(() -> save(root, "app-drawer-tab-folders-715.png"));
            step(() -> {
                root.findViewWithTag("app-drawer-tab-apps").performClick();
                check(root.findViewWithTag("app-drawer-cell:" + settings) != null
                        && root.findViewWithTag("app-drawer-smart:" + DrawerSmartFolders.Kind.TOOLS.id) == null
                        && root.findViewWithTag("app-drawer-section:Folders") == null
                        && ((TextView) root.findViewWithTag("app-drawer-count")).getText().toString().endsWith("apps"),
                        "715: Apps tab: apps only, no folders or sections");
                root.findViewWithTag("app-drawer-tab-all").performClick();
                check(DrawerPrefs.content(drawer) == DrawerPrefs.CONTENT_ALL
                        && root.findViewWithTag("app-drawer-section:Folders") != null, "715: All brings everything back");
                // The Recently installed smart folder says when each app was installed.
                View recentFolder = root.findViewWithTag("app-drawer-smart:" + DrawerSmartFolders.Kind.RECENT.id);
                if (recentFolder != null) {
                    recentFolder.performClick();
                    View panel = root.findViewWithTag(AppDrawerActivity.FOLDER_PANEL_TAG);
                    TextView recentNote = panel.findViewWithTag("app-drawer-smart-note");
                    check(recentNote != null && displayText(recentNote)
                                    .equals(DrawerSmartFolders.Kind.RECENT.description + "."),
                            "Recently installed describes the date range without a manual-picker hint");
                    java.util.List<View> inside = new ArrayList<>();
                    collectCells(panel, inside);
                    boolean dated = !inside.isEmpty();
                    for (View cell : inside) {
                        CharSequence d = cell.getContentDescription();
                        dated &= d != null && d.toString().matches(
                                ".*, (Installed )?(Today|today|Yesterday|yesterday|\\D+ \\d+)$");
                    }
                    check(dated, "715: Recently installed apps say when they were installed");
                    drawer.closeNavigationMenus();
                }
                // The next step expects the Tools panel open again.
                root.findViewWithTag("app-drawer-smart:" + DrawerSmartFolders.Kind.TOOLS.id).performClick();
            });
            step(() -> {
                check(drawer.closeNavigationMenus() && root.findViewWithTag(AppDrawerActivity.FOLDER_PANEL_TAG) == null,
                        "Back closes the smart folder");
                // Add both apps through their menus so the Smart home folder has two members.
                for (String pkg : new String[]{chrome, settings}) {
                    View cell = root.findViewWithTag("app-drawer-cell:" + pkg);
                    check(cell != null && cell.performLongClick(), "Menu opens on " + pkg);
                    View menu = root.findViewWithTag(DrawerMenu.TAG);
                    TextView row = findTextStarting(menu, "Smart folder: ");
                    check(row != null, "App menu offers Smart folder for " + pkg);
                    row.performClick();
                    check(findTextStarting(root.findViewWithTag(DrawerMenu.TAG), "Automatic (") != null,
                            "Smart folder choices start with Automatic, naming the automatic folder");
                    findText(root.findViewWithTag(DrawerMenu.TAG), "Smart home").performClick();
                    drawer.closeNavigationMenus();
                }
                check("home".equals(DrawerPrefs.smartOverrides(drawer).get(chrome))
                        && "home".equals(DrawerPrefs.smartOverrides(drawer).get(settings)),
                        "Hand choices are saved");
                check(root.findViewWithTag("app-drawer-smart:home") != null,
                        "Smart home appears once two apps are put in it");
                // Hide it from its menu, show it again from View, Smart folders.
                root.findViewWithTag("app-drawer-smart:home").performLongClick();
                findText(root.findViewWithTag(DrawerMenu.TAG), "Hide this smart folder").performClick();
                check(root.findViewWithTag("app-drawer-smart:home") == null
                        && DrawerPrefs.smartHidden(drawer).contains("home"), "Hiding a smart folder is saved");
                root.findViewWithTag("app-drawer-menu-button").performClick();
                check(findText(root.findViewWithTag(DrawerMenu.TAG), "Show app size") == null,
                        "717: the grid's Menu has no Show app size (sizes are a list-row detail)");
            });
            step(() -> {
                TextView smartRow = findText(root.findViewWithTag(DrawerMenu.TAG), "Smart folders");
                check(smartRow != null && smartStatus(smartRow) == PodUi.SUCCESS
                        && "Smart folders, on".contentEquals(smartRow.getContentDescription())
                        && smartRow.getLayout() != null && smartRow.getLayout().getEllipsisCount(0) == 0,
                        "720: the Smart folders row ends with a green dot and On");
                save(root, "app-drawer-menu-smart-on-720.png");
                smartRow.performClick();
                findText(root.findViewWithTag(DrawerMenu.TAG), "Smart home").performClick();
                check(root.findViewWithTag("app-drawer-smart:home") != null, "View, Smart folders shows it again");
            });
            smartSelectAllChecks(drawer, root);
            hiddenTabChecks(drawer, root, chrome, settings);
            favoritesTabChecks(drawer, root, chrome, settings);
            step(() -> {
                findText(root.findViewWithTag(DrawerMenu.TAG), "Show smart folders").performClick();
                check(root.findViewWithTag("app-drawer-section:Folders") == null
                        && !DrawerPrefs.smartFolders(drawer), "Smart folders can be turned off");
                findText(root.findViewWithTag(DrawerMenu.TAG), "\u2039 Back").performClick();
            });
            int[] windowShapeBefore = {0};
            step(() -> {
                TextView smartRow = findText(root.findViewWithTag(DrawerMenu.TAG), "Smart folders");
                check(smartRow != null && smartStatus(smartRow) == PodUi.SWITCH_OFF_TRACK
                        && "Smart folders, off".contentEquals(smartRow.getContentDescription()),
                        "720: turned off, the row ends with a gray dot and Off");
                save(root, "app-drawer-menu-smart-off-720.png");
                drawer.closeNavigationMenus();
                DrawerPrefs.saveSmartOverrides(drawer, java.util.Map.of());
                DrawerPrefs.saveSmartHidden(drawer, java.util.Set.of());
                // The dropdown checks the saved rule; the button names the actual window.
                windowShapeBefore[0] = DrawerPrefs.windowLayout(drawer);
                root.findViewWithTag("app-drawer-window").performClick();
                View windowMenu = root.findViewWithTag(DrawerMenu.TAG);
                TextView windowNote = root.findViewWithTag(DrawerMenu.TAG + "-subtitle");
                check(windowMenu != null && findText(windowMenu, "INAIR default") != null
                        && findText(windowMenu, "Portrait") != null && findText(windowMenu, "Landscape") != null
                        && findText(windowMenu, "Widescreen") != null
                        && (windowNote == null || windowNote.getVisibility() == View.GONE),
                        "723: Window offers INAIR default / Portrait / Landscape / Widescreen, with no "
                        + "Multi-window only line (the shapes work in single window too)");
            });
            step(() -> {
                // The saved launch preference is explained below the selectable window shapes.
                View windowMenu = root.findViewWithTag(DrawerMenu.TAG);
                View card = root.findViewWithTag(DrawerMenu.TAG + "-card");
                TextView note = root.findViewWithTag(DrawerMenu.TAG + "-note");
                int saved = windowShapeBefore[0], actual = DrawerShape870Fixture.expectedShape(drawer);
                String savedName = DrawerPrefs.WINDOW_LABELS[saved + 1];
                TextView savedRow = findText(windowMenu, savedName);
                check(savedRow != null && (savedName + ", selected").contentEquals(savedRow.getContentDescription()),
                        "The Window menu checks the saved launch rule");
                TextView current = root.findViewWithTag(DrawerMenu.TAG + "-current-window");
                check(saved == actual ? current == null || !current.isShown()
                                : current != null && current.isShown() && ("Current window: " + DrawerPrefs.WINDOW_LABELS[actual + 1])
                                        .equals(displayText(current)),
                        "The saved row names the actual window only if the launch rule differs");
                check(note != null && note.getVisibility() == View.VISIBLE
                        && DrawerShape870Fixture.noteText(windowShapeBefore[0]).equals(
                                displayText(note))
                        && note.getLayout() != null && note.getLineCount() >= 1
                        && note.getLayout().getEllipsisCount(note.getLineCount() - 1) == 0,
                        "The Window menu explains the saved launch choice without truncation");
                check(card.getWidth() <= root.getWidth() && card.getWidth() >= PodUi.dp(drawer, DrawerMenu.MIN_WIDTH_DP),
                        "The Window menu fits within the drawer");
                int[] noteAt = new int[2], lastRowAt = new int[2];
                note.getLocationInWindow(noteAt);
                View lastRow = findText(windowMenu, "Widescreen");
                lastRow.getLocationInWindow(lastRowAt);
                check(noteAt[1] >= lastRowAt[1] + lastRow.getHeight() && !note.isClickable() && !note.isFocusable(),
                        "The launch note follows Widescreen and is informational");
                save(root, "app-drawer-window-menu-724.png");
                findText(windowMenu, "Portrait").performClick();
                check(DrawerPrefs.windowLayout(drawer) == DisplayModePanel.LAYOUT_PORTRAIT
                        && root.findViewWithTag(DrawerMenu.TAG) == null
                        && ("Window: " + DrawerPrefs.WINDOW_LABELS[DrawerShape870Fixture.expectedShape(drawer) + 1])
                                .contentEquals(root.findViewWithTag("app-drawer-window").getContentDescription()),
                        "Picking Portrait saves it and the button continues to report the actual window");
                DrawerPrefs.setWindowLayout(drawer, windowShapeBefore[0]);
                drawer.reloadFolders();
                saveWindowIcons(drawer);
                // List layout: the header's View dropdown.
                root.findViewWithTag("app-drawer-layout").performClick();
                View viewMenu = root.findViewWithTag(DrawerMenu.TAG);
                check(viewMenu != null && findText(viewMenu, "Grid") != null && findText(viewMenu, "List") != null
                        && root.findViewWithTag("app-drawer-layout").isSelected(),
                        "721: the View button opens Grid / List");
                check(root.findViewWithTag(DrawerMenu.TAG + "-note").getVisibility() == View.GONE,
                        "724: other menus have no note");
                findText(viewMenu, "List").performClick();
                check(DrawerPrefs.layout(drawer) == DrawerPrefs.LAYOUT_LIST
                        && root.findViewWithTag(DrawerMenu.TAG) == null, "List layout saved, dropdown closed");
                check("View: List".contentEquals(root.findViewWithTag("app-drawer-layout").getContentDescription())
                        && ((TextView) root.findViewWithTag("app-drawer-layout-label")).getText().toString().endsWith("List"),
                        "721: the View button now says List");
                root.findViewWithTag("app-drawer-menu-button").performClick();
                check(findTextStarting(root.findViewWithTag(DrawerMenu.TAG), AppDrawerActivity.NAMES_LABEL) == null,
                        "App names (a grid choice) is not offered in the list");
                drawer.closeNavigationMenus();
            });
            step(() -> {
                ViewGroup grid = root.findViewWithTag("app-drawer-grid");
                View row = root.findViewWithTag("app-drawer-cell:" + settings);
                View scroll = root.findViewWithTag("app-drawer-scroll");
                check(row instanceof android.widget.LinearLayout line && line.getOrientation() == android.widget.LinearLayout.HORIZONTAL
                        && row.findViewWithTag("app-drawer-row-name") != null,
                        "List rows: icon then name on one line");
                int width = scroll.getWidth() - grid.getPaddingLeft() - grid.getPaddingRight()
                        - scroll.getPaddingLeft() - scroll.getPaddingRight();
                int gap = PodUi.dp(drawer, AppDrawerActivity.LIST_GAP_DP);
                int expectedColumns = Math.max(1, (width + gap) / (PodUi.dp(drawer, DrawerPrefs.LIST_COLUMN_MIN_DP) + gap));
                check(((ViewGroup) row.getParent()).getChildCount() == expectedColumns,
                        "List columns follow the width (" + expectedColumns + ")");
                // Narrower columns (more across, options button closer to the app) and
                // compact rows outside portrait.
                PodUi.WindowClass windowClass = PodUi.windowClass(drawer);
                int wantColumns = windowClass == PodUi.WindowClass.WIDE ? 4
                        : windowClass == PodUi.WindowClass.LANDSCAPE ? 3 : 1;
                check(expectedColumns >= wantColumns,
                        "716: list shows at least " + wantColumns + " columns here (" + expectedColumns + ")");
                TextView listHint = root.findViewWithTag("app-drawer-hint");
                check(listHint.getText() instanceof android.text.Spanned spanned
                        && spanned.toString().endsWith("for options")
                        && spanned.getSpans(0, spanned.length(), android.text.style.ImageSpan.class).length == 1,
                        "716: in list view the hint shows the ⋮ icon: " + listHint.getText());
                int minHeight = PodUi.dp(drawer, DrawerPrefs.listRowMinDp(
                        DrawerPrefs.LIST_ICON_DP[DrawerPrefs.iconSize(drawer)]));
                check(row.getPaddingTop() >= PodUi.dp(drawer, 8) && row.getPaddingBottom() >= PodUi.dp(drawer, 8)
                        && row.getHeight() <= minHeight + PodUi.dp(drawer, 2),
                        "716: list tiles keep 8 units above and below the icon (" + row.getHeight() + " vs " + minHeight + ")");
                check(row.getHeight() >= minHeight - 1
                        && row.getWidth() >= PodUi.dp(drawer, DrawerPrefs.LIST_COLUMN_MIN_DP) - 2,
                        "List rows are tall and wide enough to tap (" + row.getWidth() + "x" + row.getHeight()
                        + ", need " + minHeight + " high)");
                // List rows end with an options button; columns keep a gap.
                View more = row.findViewWithTag("app-drawer-more:" + settings);
                ViewGroup line = (ViewGroup) row;
                check(more != null && more.getParent() == row && line.indexOfChild(more) == line.getChildCount() - 1
                        && more.getWidth() >= PodUi.dp(drawer, AppDrawerActivity.MORE_DP) - 1
                        && more.getTooltipText() != null && more.getRight() <= row.getWidth(),
                        "715: a list row ends with its options button (" + (more == null ? "missing"
                        : "parent=" + (more.getParent() == row) + " index=" + line.indexOfChild(more) + "/" + line.getChildCount()
                        + " width=" + more.getWidth() + " right=" + more.getRight() + " row=" + row.getWidth()) + ")");
                ViewGroup columnRow = (ViewGroup) row.getParent();
                if (columnRow.getChildCount() > 1)
                    check(Math.abs(columnRow.getChildAt(1).getLeft() - columnRow.getChildAt(0).getRight() - gap) <= 1,
                            "715: list columns keep a gap between them");
                check(more.getBackground() == null && dotsTint(more) == PodUi.SECONDARY,
                        "718: the options button is gray dots with nothing behind them");
                more.performClick();
                View rowMenu = root.findViewWithTag(DrawerMenu.TAG);
                check(rowMenu != null && findText(rowMenu, "App info") != null && more.isSelected()
                        && dotsTint(more) == PodUi.CYAN,
                        "715/718: the options button opens the app menu and stays cyan");
                packageLineChecks(drawer, root, settings, "list");
                drawer.closeNavigationMenus();
                check(!more.isSelected() && dotsTint(more) == PodUi.SECONDARY, "715: its highlight ends with the menu");
                // Folder rows get the same button, opening the folder's own menu.
                DrawerPrefs.setSmartFolders(drawer, true);
                drawer.reloadFolders();
                View folderRow = root.findViewWithTag("app-drawer-smart:" + DrawerSmartFolders.Kind.TOOLS.id);
                View folderMore = folderRow == null ? null
                        : folderRow.findViewWithTag("app-drawer-more-smart:" + DrawerSmartFolders.Kind.TOOLS.id);
                check(folderMore != null && folderMore.getTooltipText() != null, "715: folder rows end with an options button");
                folderMore.performClick();
                check(findText(root.findViewWithTag(DrawerMenu.TAG), "Open folder") != null,
                        "715: a folder's options button opens the folder menu");
                drawer.closeNavigationMenus();
                DrawerPrefs.setSmartFolders(drawer, false);
                drawer.reloadFolders();
                // Search and the letter filter still work in the list.
                ((EditText) root.findViewWithTag("app-drawer-search")).setText("set");
                check(root.findViewWithTag("app-drawer-cell:" + settings) != null
                        && root.findViewWithTag("app-drawer-cell:" + chrome) == null, "Search filters the list");
                ((EditText) root.findViewWithTag("app-drawer-search")).setText("");
            });
            listSizeChecks(drawer, root, settings);
            listHoverChecks(drawer, root, settings);
            step(() -> {
                DrawerPrefs.setSmartFolders(drawer, true);
                drawer.reloadFolders();
            });
            step(() -> {
                badgeChecks(drawer, root.findViewWithTag("app-drawer-smart:" + DrawerSmartFolders.Kind.TOOLS.id),
                        "Tools (list row)");
                DrawerPrefs.setSmartFolders(drawer, false);
                drawer.reloadFolders();
            });
            step(() -> save(root, "app-drawer-list-713.png"));
        } finally {
            step(() -> {
                drawer.closeNavigationMenus();
                DrawerPrefs.setLayout(drawer, DrawerPrefs.LAYOUT_GRID);
                DrawerPrefs.setSmartFolders(drawer, false);
                DrawerPrefs.saveSmartOverrides(drawer, java.util.Map.of());
                DrawerPrefs.saveSmartHidden(drawer, java.util.Set.of());
                drawer.reloadFolders();
            });
        }
    }

    /** The first TextView under {@code root} whose text starts with {@code prefix}. */
    private static TextView findTextStarting(View root, String prefix) {
        if (root instanceof TextView text && displayText(text).startsWith(prefix)) return text;
        if (root instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findTextStarting(group.getChildAt(i), prefix);
                if (found != null) return found;
            }
        return null;
    }

    /** The built-in keypad, chosen in the Keyboard menu, types into search, holds Delete,
     *  hides with Hide or Back, comes back with a tap on search and opens with the drawer when
     *  that is on. Leaves the system keyboard chosen. */
    private void drawer711Checks(AppDrawerActivity drawer) throws Throwable {
        View root = drawer.getWindow().getDecorView();
        boolean onOpenBefore = AppPreferences.isAppDrawerKeyboardEnabled(drawer);
        java.util.function.Function<String, View> key = name -> root.findViewWithTag(DrawerKeypad.KEY_TAG + name);
        java.util.List<Integer> haptics = new ArrayList<>();
        java.util.function.IntConsumer[] realHaptics = new java.util.function.IntConsumer[1];
        try {
            step(() -> {
                EditText search = root.findViewWithTag("app-drawer-search");
                search.setText("");
                check(!drawer.keypadShown() && search.getShowSoftInputOnFocus(), "Keypad starts put away");
                root.findViewWithTag("app-drawer-keyboard").performClick();
                findText(root.findViewWithTag(DrawerMenu.TAG), "Full built-in keyboard").performClick();
                check(DrawerPrefs.searchKeyboard(drawer) == DrawerPrefs.KEYBOARD_KEYPAD, "Full built-in keyboard saved");
                check(!search.getShowSoftInputOnFocus(), "Search no longer asks for the system keyboard");
                check(drawer.keypadShown(), "Choosing the keypad shows it straight away");
                check("Full built-in keyboard, selected".contentEquals(findText(root.findViewWithTag(DrawerMenu.TAG),
                        "Full built-in keyboard").getContentDescription()), "The keypad row is checked");
                check(drawer.closeNavigationMenus() && root.findViewWithTag(DrawerMenu.TAG) == null
                        && drawer.keypadShown(), "Back closes the menu first; the keypad stays");
                // The keys filter by first letter, and above them the rail would only fit
                // every third letter, so it steps aside while the keypad shows.
                check(root.findViewWithTag("app-drawer-letters").getVisibility() != View.VISIBLE,
                        "The A-Z rail steps aside while the keypad shows");
            });
            step(() -> {
                // A full letter key rests on glass, function keys have just an outline,
                // and a press still moves the key down before it springs back.
                View a = key.apply("A"), clear = key.apply("clear");
                int[] letter = keySurface(a), function = keySurface(clear);
                int[] hover = keySurface(a, android.R.attr.state_hovered), pressed = keySurface(a, android.R.attr.state_pressed);
                check(android.graphics.Color.alpha(letter[0]) >= 15 && android.graphics.Color.alpha(letter[0]) <= 30
                                && android.graphics.Color.alpha(letter[1]) > android.graphics.Color.alpha(letter[0]),
                        "Letter keys have a translucent glass face and brighter outline");
                check(android.graphics.Color.alpha(function[0]) == 0 && android.graphics.Color.alpha(function[1]) > 0,
                        "The function key has a transparent face and visible outline");
                check(android.graphics.Color.alpha(hover[0]) > android.graphics.Color.alpha(letter[0])
                                && android.graphics.Color.green(hover[1]) > android.graphics.Color.red(hover[1])
                                && android.graphics.Color.green(pressed[0]) > android.graphics.Color.red(pressed[0])
                                && android.graphics.Color.alpha(pressed[0]) > android.graphics.Color.alpha(hover[0]),
                        "Hover brightens the key edge and a press gives it a cyan wash");
                a.setPressed(true);
                a.jumpDrawablesToCurrentState();
                float sunk = a.getTranslationY();
                a.setPressed(false);
                a.jumpDrawablesToCurrentState();
                check(Math.abs(sunk - PodUi.dp(drawer, DrawerKeypad.PRESS_DP)) <= 1 && a.getTranslationY() == 0f,
                        "A press sinks the key " + DrawerKeypad.PRESS_DP + "dp and it springs back (" + sunk + ")");
                // Haptics follow the main screen's Haptic strength; record them here instead.
                DrawerKeypad keypad = root.findViewWithTag(DrawerKeypad.TAG);
                realHaptics[0] = keypad.setHaptics(haptics::add);
            });
            step(() -> {
                ViewGroup keypad = root.findViewWithTag(DrawerKeypad.TAG);
                View scroll = root.findViewWithTag("app-drawer-scroll");
                int[] k = new int[2], s = new int[2];
                keypad.getLocationInWindow(k);
                scroll.getLocationInWindow(s);
                KeypadStage stage = (KeypadStage) keypad.getParent();
                int bottom = k[1] + keypad.getHeight(), scrollBottom = s[1] + scroll.getHeight();
                check((stage.contentBeside() ? Math.abs(scrollBottom - bottom) <= 2 : scrollBottom <= k[1] + 1)
                                && bottom <= root.getHeight(), "The grid ends beside or above the keypad as space allows");
                View keys = keypad.getChildAt(0);
                View numberRow = keys.findViewWithTag(DrawerKeypad.NUMBER_ROW_TAG), numpad = keys.findViewWithTag(DrawerKeypad.NUMPAD_TAG);
                boolean wideNumbers = numpad.isShown();
                int innerWidth = keypad.getWidth() - keypad.getPaddingLeft() - keypad.getPaddingRight();
                check(wideNumbers != numberRow.isShown() && wideNumbers == (innerWidth >= PodUi.dp(drawer, DrawerKeypad.NUMPAD_MIN_WIDTH_DP)),
                        "The visible digit source matches the available keypad width");
                int cap = wideNumbers ? DrawerKeypad.NUMPAD_MAX_WIDTH_DP : DrawerKeypad.MAX_WIDTH_DP;
                check(keys.getWidth() <= PodUi.dp(drawer, cap) + 1
                        && Math.abs(keys.getLeft() + keys.getRight() - keypad.getWidth()) <= 2,
                        "The keys are width-capped and centred");
                java.util.List<String> names = new ArrayList<>(java.util.List.of("delete", "clear", "space", "hide"));
                for (char c = 'A'; c <= 'Z'; c++) names.add(String.valueOf(c));
                for (char c = '0'; c <= '9'; c++) names.add((wideNumbers ? "pad" : "") + c);
                if (wideNumbers) names.add("pad.");
                for (String name : names) {
                    View view = key.apply(name);
                    check(view != null && view.isShown() && view.getHeight() >= PodUi.dp(drawer, DrawerKeypad.KEY_DP)
                            && view.getWidth() > 0, "Key " + name + " shows at full height");
                }
                View q = key.apply("Q"), a = key.apply("A");
                check(Math.abs(q.getWidth() - a.getWidth()) <= 2 && a.getLeft() > q.getLeft(),
                        "Letter keys are the same width; the A row is staggered");
                EditText search = root.findViewWithTag("app-drawer-search");
                key.apply("C").performClick();
                key.apply("H").performClick();
                check("ch".contentEquals(search.getText()), "Keys type lower case into search");
                ViewGroup grid = root.findViewWithTag("app-drawer-grid");
                check(hasCell(grid, "Chrome") && !hasCell(grid, "Settings"), "Typing filters the apps");
                key.apply("space").performClick();
                check("ch ".contentEquals(search.getText()), "Space types a space");
                key.apply("space").performClick();
                check("ch ".contentEquals(search.getText()), "No doubled spaces");
                key.apply("delete").performClick();
                check("ch".contentEquals(search.getText()), "Delete removes the last character");
                key.apply("clear").performClick();
                check(search.getText().length() == 0, "Clear empties the search");
                key.apply("space").performClick();
                check(search.getText().length() == 0, "No leading space");
                check(haptics.equals(java.util.Collections.nCopies(5, HapticEngine.KEY)),
                        "One light tick per key that changed the search, none for keys that did nothing: " + haptics);
                key.apply("delete").performClick();
                key.apply("clear").performClick();
                check(haptics.size() == 5, "Delete and Clear on an empty search stay quiet");
                key.apply("C").performClick();
            });
            step(() -> save(root, "app-drawer-keypad-711.png"));
            step(() -> {
                ToolkitScrollView scroll = root.findViewWithTag("app-drawer-scroll");
                KeypadStage stage = (KeypadStage) root.findViewWithTag(DrawerKeypad.TAG).getParent();
                check((!stage.contentBeside() && scroll.canScrollVertically(1)) == (scroll.bottomFadeLength() > 0),
                        "The apps fade above the keys only while more continue below (filtered list)");
                ((EditText) root.findViewWithTag("app-drawer-search")).setText("");
            });
            step(() -> {
                ToolkitScrollView scroll = root.findViewWithTag("app-drawer-scroll");
                int full = PodUi.dp(drawer, DrawerKeypad.FADE_DP);
                KeypadStage stage = (KeypadStage) root.findViewWithTag(DrawerKeypad.TAG).getParent();
                check((!stage.contentBeside() && scroll.canScrollVertically(1)) == (scroll.bottomFadeLength() > 0)
                        && scroll.bottomFadeLength() <= full,
                        "The fade follows the full list too (fade " + scroll.bottomFadeLength() + " of " + full + ")");
                check(((ViewGroup) root.findViewWithTag(DrawerKeypad.TAG)).getChildCount() == 1,
                        "No line above the keys: the keypad holds only its keys");
            });
            step(() -> save(root, "app-drawer-keypad-full-711.png"));
            // A row half way into the fade, to see the apps slipping under the keys.
            step(() -> ((View) root.findViewWithTag("app-drawer-scroll")).scrollTo(0, PodUi.dp(drawer, 70)));
            step(() -> save(root, "app-drawer-keypad-fade-711.png"));
            step(() -> ((View) root.findViewWithTag("app-drawer-scroll")).scrollTo(0, 0));
            step(() -> {
                ((EditText) root.findViewWithTag("app-drawer-search")).setText("chrome");
                View delete = key.apply("delete");
                long now = android.os.SystemClock.uptimeMillis();
                android.view.MotionEvent down = android.view.MotionEvent.obtain(now, now,
                        android.view.MotionEvent.ACTION_DOWN, delete.getWidth() / 2f, delete.getHeight() / 2f, 0);
                delete.dispatchTouchEvent(down);
                down.recycle();
            });
            Thread.sleep(900);
            step(() -> {
                View delete = key.apply("delete");
                long now = android.os.SystemClock.uptimeMillis();
                android.view.MotionEvent up = android.view.MotionEvent.obtain(now, now,
                        android.view.MotionEvent.ACTION_UP, delete.getWidth() / 2f, delete.getHeight() / 2f, 0);
                delete.dispatchTouchEvent(up);
                up.recycle();
                EditText search = root.findViewWithTag("app-drawer-search");
                check(search.getText().length() <= 2, "Holding Delete keeps deleting: " + search.getText());
                long limits = haptics.stream().filter(type -> type == HapticEngine.VOLUME_LIMIT).count();
                check(limits == (search.getText().length() == 0 ? 1 : 0),
                        "Held Delete doesn't buzz: one firmer pulse only if it emptied the search (" + haptics + ")");
                DrawerKeypad keypad = root.findViewWithTag(DrawerKeypad.TAG);
                keypad.setHaptics(realHaptics[0]);
                search.setText("");
                key.apply("hide").performClick();
                check(!drawer.keypadShown(), "Hide puts the keypad away");
                check(root.findViewWithTag("app-drawer-letters").getVisibility() == View.GONE,
                        "The A-Z rail stays hidden when the built-in keyboard is dismissed");
                search.performClick();
                check(drawer.keypadShown(), "A tap on search brings the keypad back");
                check(drawer.closeNavigationMenus() && !drawer.keypadShown() && !drawer.isFinishing(),
                        "Back puts the keypad away before closing the drawer");
                // Show when the drawer opens: reopening the drawer shows the keypad.
                AppPreferences.setAppDrawerKeyboardEnabled(drawer, true);
                drawer.startActivity(new Intent(drawer, AppDrawerActivity.class));
            });
            // Reopening is delivered asynchronously, so wait for it rather than checking once.
            // The keypad opens with the drawer in every window shape (715 waited for search
            // outside widescreen).
            check(waitUntil(drawer::keypadShown), "716: with Show when the drawer opens, reopening shows the keypad here");
            step(() -> {
                AppPreferences.setAppDrawerKeyboardEnabled(drawer, false);
                drawer.startActivity(new Intent(drawer, AppDrawerActivity.class));
            });
            check(waitUntil(() -> !drawer.keypadShown()), "Without it, reopening starts with the keypad put away");
            step(() -> {
                root.findViewWithTag("app-drawer-keyboard").performClick();
                findText(root.findViewWithTag(DrawerMenu.TAG), AppDrawerActivity.SYSTEM_KEYBOARD).performClick();
                EditText search = root.findViewWithTag("app-drawer-search");
                check(DrawerPrefs.searchKeyboard(drawer) == DrawerPrefs.KEYBOARD_SYSTEM
                        && search.getShowSoftInputOnFocus() && !drawer.keypadShown(),
                        "Back to the system keyboard: the keypad goes away");
                // "System keyboard" alone hides the side keys; the default brings them back.
                View rail = root.findViewWithTag("app-drawer-letters");
                boolean railShownBefore = rail.getVisibility() == View.VISIBLE;
                findText(root.findViewWithTag(DrawerMenu.TAG), AppDrawerActivity.SYSTEM_KEYBOARD_ONLY).performClick();
                check(DrawerPrefs.searchKeyboard(drawer) == DrawerPrefs.KEYBOARD_SYSTEM_ONLY
                        && rail.getVisibility() == View.GONE && search.getShowSoftInputOnFocus() && !drawer.keypadShown()
                        && (AppDrawerActivity.SYSTEM_KEYBOARD_ONLY + ", selected").contentEquals(
                                findText(root.findViewWithTag(DrawerMenu.TAG), AppDrawerActivity.SYSTEM_KEYBOARD_ONLY).getContentDescription()),
                        "745: System keyboard alone hides the A-Z side keys");
                findText(root.findViewWithTag(DrawerMenu.TAG), AppDrawerActivity.SYSTEM_KEYBOARD).performClick();
                check(DrawerPrefs.searchKeyboard(drawer) == DrawerPrefs.KEYBOARD_SYSTEM
                        && (rail.getVisibility() == View.VISIBLE) == railShownBefore,
                        "745: System keyboard & side keys brings them back");
                drawer.closeNavigationMenus();
            });
            step(() -> {
                // Header: no Back arrow; "Apps" lines up with the search box; X at the far right.
                check(root.findViewWithTag("toolkit-page-back") == null, "No Back arrow in the drawer header");
                TextView title = findText(root, "Apps");
                View searchBox = (View) root.findViewWithTag("app-drawer-search").getParent();
                View menuButton = root.findViewWithTag("app-drawer-menu-button");
                View close = root.findViewWithTag("app-drawer-close");
                int[] t = new int[2], b = new int[2], k = new int[2], c = new int[2];
                title.getLocationInWindow(t);
                searchBox.getLocationInWindow(b);
                menuButton.getLocationInWindow(k);
                close.getLocationInWindow(c);
                check(Math.abs(t[0] - b[0]) <= 2, "Apps title starts where the search box starts");
                check(close.getParent() == menuButton.getParent() && c[0] >= k[0] + menuButton.getWidth()
                        && c[0] + close.getWidth() <= root.getWidth()
                        && close.getHeight() >= PodUi.dp(drawer, 48)
                        && close.getWidth() >= PodUi.dp(drawer, AppDrawerActivity.HEADER_CLOSE_WIDTH_DP),
                        "X sits after the Menu button, inside the window, with a 40 x 48 target");
                check("Close the app drawer".contentEquals(close.getContentDescription()), "X has a spoken name");
                close.performClick();
                check(drawer.isFinishing(), "X closes the drawer");
            });
        } finally {
            AppPreferences.setAppDrawerKeyboardEnabled(drawer, onOpenBefore);
        }
    }

    /** Folders come first, hide their apps from the main grid, open in a panel, and the
     *  right-click / press-and-hold menus move apps in and out. Restores the saved folders. */
    private void folderChecks(AppDrawerActivity drawer) throws Throwable {
        View root = drawer.getWindow().getDecorView();
        java.util.List<DrawerFolders.Folder> saved = DrawerFolders.load(drawer);
        String[] folderId = {null};
        try {
            step(() -> {
                java.util.List<DrawerFolders.Folder> seeded = DrawerFolders.create(
                        new ArrayList<>(), "Tools", "com.android.settings");
                check(DrawerFolders.save(drawer, seeded), "Folder seeded");
                folderId[0] = seeded.get(0).id();
                ((EditText) root.findViewWithTag("app-drawer-search")).setText("");
                drawer.reloadFolders();
                ViewGroup grid = root.findViewWithTag("app-drawer-grid");
                View first = root.findViewWithTag("app-drawer-folder:" + folderId[0]);
                View folderLabel = root.findViewWithTag("app-drawer-section:Folders");
                // The label sits in the Folders heading row, with New folder at its right.
                check(first != null && folderLabel != null && grid.indexOfChild((View) folderLabel.getParent()) == 0
                        && grid.indexOfChild((View) first.getParent()) == 1
                        && first.getContentDescription().toString().startsWith("Tools, folder, 1 app")
                        && root.findViewWithTag("app-drawer-section:All apps") != null,
                        "715: your folders sit in their own Folders section, before All apps");
                check(!hasCell(grid, "Settings"), "An app in a folder leaves the main grid");
                // 715 Apps tab: every app, the one in a folder too, saying which folder.
                root.findViewWithTag("app-drawer-tab-apps").performClick();
                check(hasCell(grid, "Settings, in Tools") && root.findViewWithTag("app-drawer-folder:" + folderId[0]) == null,
                        "715: the Apps tab lists apps in folders too, and names the folder");
                root.findViewWithTag("app-drawer-tab-folders").performClick();
                check(root.findViewWithTag("app-drawer-folder:" + folderId[0]) != null && !hasCell(grid, "Settings"),
                        "715: the Folders tab shows your folder");
                root.findViewWithTag("app-drawer-tab-all").performClick();
            });
            step(() -> {
                ViewGroup grid = root.findViewWithTag("app-drawer-grid");
                int height = -1;
                for (int r = 0; r < grid.getChildCount(); r++) {
                    if (!(grid.getChildAt(r) instanceof ViewGroup row)) continue;
                    for (int c = 0; c < row.getChildCount(); c++) {
                        View cell = row.getChildAt(c);
                        if (!(cell instanceof ViewGroup group) || group.getChildCount() < 2) continue;
                        if (height < 0) height = cell.getHeight();
                        check(cell.getHeight() == height, "Folder cells match app cell height");
                    }
                }
                save(root, "app-drawer-folders-708.png");
                EditText search = root.findViewWithTag("app-drawer-search");
                search.setText("set");
                check(hasCell(grid, "Settings, in Tools"), "Search finds an app in a folder and names it");
            });
            step(() -> save(root, "app-drawer-folder-search-708.png"));
            step(() -> {
                ((EditText) root.findViewWithTag("app-drawer-search")).setText("");
                root.findViewWithTag("app-drawer-folder:" + folderId[0]).performClick();
                View panel = root.findViewWithTag(AppDrawerActivity.FOLDER_PANEL_TAG);
                check(panel != null && panel.findViewWithTag("app-drawer-cell:com.android.settings") != null,
                        "Folder opens with its apps");
            });
            step(() -> save(root, "app-drawer-folder-panel-708.png"));
            step(() -> {
                View panel = root.findViewWithTag(AppDrawerActivity.FOLDER_PANEL_TAG);
                panel.findViewWithTag("app-drawer-cell:com.android.settings").performLongClick();
                View menu = root.findViewWithTag(DrawerMenu.TAG);
                check(menu != null && findText(menu, "Remove from folder") != null
                        && findText(menu, "App info") != null && findText(menu, "Uninstall app") == null,
                        "In-folder app menu, no Uninstall for a system app");
                packageLineChecks(drawer, root, "com.android.settings", "grid");
                findText(menu, "App window settings...").performClick();
                check(root.findViewWithTag(DrawerMenu.TAG + "-subtitle").getVisibility() == View.GONE,
                        "717: a submenu has no package line");
                findText(root.findViewWithTag(DrawerMenu.TAG), "‹ Back").performClick();
                check(root.findViewWithTag(DrawerMenu.TAG + "-subtitle").getVisibility() == View.VISIBLE
                        && findText(root.findViewWithTag(DrawerMenu.TAG), "Remove from folder") != null,
                        "717: Back to the app's menu brings the package line back");
            });
            step(() -> save(root, "app-drawer-menu-708.png"));
            step(() -> {
                View menu = root.findViewWithTag(DrawerMenu.TAG);
                findText(menu, "Remove from folder").performClick();
                check(root.findViewWithTag(DrawerMenu.TAG) == null, "Menu closes after its action");
                check(DrawerFolders.load(drawer).get(0).packages().isEmpty(), "Remove from folder is saved");
                View panel = root.findViewWithTag(AppDrawerActivity.FOLDER_PANEL_TAG);
                check(panel != null && findText(panel, "This folder is empty. Right-click an app, "
                        + "or press and hold it, then choose Move to folder.") != null,
                        "Empty folder explains how to fill it");
                root.findViewWithTag("app-drawer-folder-close").performClick();
                check(root.findViewWithTag(AppDrawerActivity.FOLDER_PANEL_TAG) == null, "Close button closes the folder");
                ViewGroup grid = root.findViewWithTag("app-drawer-grid");
                check(hasCell(grid, "Settings"), "Removed app is back in the main grid");
                // Right-click (context click) on a main-grid app: move it into the folder.
                View settings = root.findViewWithTag("app-drawer-cell:com.android.settings");
                check(settings.performContextClick(), "Right-click opens the menu");
                View appMenu = root.findViewWithTag(DrawerMenu.TAG);
                check(appMenu != null && findText(appMenu, "Move to folder...") != null
                        && findText(appMenu, "New folder with this app") != null
                        && findText(appMenu, "Remove from folder") == null, "Main-grid app menu");
                findText(appMenu, "Move to folder...").performClick();
                check(root.findViewWithTag(DrawerMenu.TAG) != null && findText(root.findViewWithTag(DrawerMenu.TAG), "Tools") != null,
                        "Move to folder lists folders in the same menu");
                findText(root.findViewWithTag(DrawerMenu.TAG), "Tools").performClick();
                check(DrawerFolders.load(drawer).get(0).packages().contains("com.android.settings")
                        && !hasCell(grid, "Settings"), "Move to folder is saved and leaves the main grid");
                // Folder menu, then Back closes it.
                View folderCell = root.findViewWithTag("app-drawer-folder:" + folderId[0]);
                folderCell.performLongClick();
                View folderMenu = root.findViewWithTag(DrawerMenu.TAG);
                check(folderMenu != null && findText(folderMenu, "Rename folder") != null
                        && findText(folderMenu, "Delete folder") != null && findText(folderMenu, "Open folder") != null,
                        "Folder menu");
                check(drawer.closeNavigationMenus() && root.findViewWithTag(DrawerMenu.TAG) == null,
                        "Back closes the menu first");
                ViewGroup heading = root.findViewWithTag("app-drawer-folders-heading");
                android.widget.ImageView newFolder = root.findViewWithTag("app-drawer-new-folder");
                TextView foldersLabel = heading == null ? null : heading.findViewWithTag("app-drawer-section:Folders");
                check(heading != null && newFolder != null && foldersLabel != null && newFolder.getParent() == heading
                        && heading.indexOfChild(foldersLabel) == 0 && heading.indexOfChild(newFolder) == 1,
                        "732: the New folder icon comes right after the Folders title");
            });
            step(() -> {
                // Measured after layout (the heading was just rebuilt). About two spaces from the word
                // to the icon: the drawn glyph starts a few units after the text ends (the label has no
                // end padding; the icon has a small start inset).
                ViewGroup heading = root.findViewWithTag("app-drawer-folders-heading");
                android.widget.ImageView newFolder = root.findViewWithTag("app-drawer-new-folder");
                TextView foldersLabel = heading.findViewWithTag("app-drawer-section:Folders");
                float unit = PodUi.dp(drawer, 100) / 100f;
                float textEnd = foldersLabel.getLeft() + foldersLabel.getPaddingLeft()
                        + foldersLabel.getPaint().measureText("Folders");
                float glyphStart = newFolder.getLeft() + newFolder.getPaddingLeft();
                check((glyphStart - textEnd) / unit >= 2 && (glyphStart - textEnd) / unit <= 9,
                        "732: about two spaces between \"Folders\" and the icon (" + Math.round((glyphStart - textEnd) / unit) + " units)");
                check(newFolder.getWidth() >= PodUi.dp(drawer, 36) - 1 && newFolder.getHeight() >= PodUi.dp(drawer, 36) - 1
                        && "New folder".contentEquals(newFolder.getTooltipText())
                        && "New folder".contentEquals(newFolder.getContentDescription()),
                        "732: a 36-unit target with a \"New folder\" tooltip and spoken name");
                root.findViewWithTag("app-drawer-menu-button").performClick();
                View mainMenu = root.findViewWithTag(DrawerMenu.TAG);
                check(mainMenu != null && findText(mainMenu, "New folder...") != null,
                        "731: Menu offers New folder... too");
                check(drawer.closeNavigationMenus(), "Back closes the Menu");
            });
        } finally {
            runOnMainSync(() -> {
                DrawerFolders.save(drawer, saved);
                drawer.reloadFolders();
            });
        }
    }

    /** The folder window fits its apps: compact for a few, wider for many (one grid row up
     *  to about eight across, a list column per six rows), never past 960 units or the window,
     *  and it follows Icon size and View while open. Restores folders and choices. */
    private void folderSizeChecks(AppDrawerActivity drawer) throws Throwable {
        View root = drawer.getWindow().getDecorView();
        java.util.List<DrawerFolders.Folder> saved = DrawerFolders.load(drawer);
        int layoutBefore = DrawerPrefs.layout(drawer), iconBefore = DrawerPrefs.iconSize(drawer);
        int contentBefore = DrawerPrefs.content(drawer);
        String[] ids = {null, null};
        int[] many = {0};
        int[] fewGrid = {0};
        try {
            step(() -> {
                java.util.List<String> pkgs = new ArrayList<>();
                for (LauncherAppPicker.App app : drawer.appsForTest())
                    if (!DrawerPrefs.hidden(drawer).contains(app.packageName())) pkgs.add(app.packageName());
                check(pkgs.size() >= 10, "723: enough apps for a big folder");
                many[0] = Math.min(pkgs.size() - 1, 16);
                java.util.List<DrawerFolders.Folder> seeded = DrawerFolders.createWith(
                        new ArrayList<>(), "Few", pkgs.subList(0, 1));
                seeded = DrawerFolders.createWith(seeded, "Many", pkgs.subList(1, 1 + many[0]));
                check(DrawerFolders.save(drawer, seeded), "723: folders seeded");
                for (DrawerFolders.Folder folder : seeded) {
                    if ("Few".equals(folder.name())) ids[0] = folder.id();
                    if ("Many".equals(folder.name())) ids[1] = folder.id();
                }
                DrawerPrefs.setLayout(drawer, DrawerPrefs.LAYOUT_GRID);
                DrawerPrefs.setChoice(drawer, DrawerPrefs.ICON_SIZE, DrawerPrefs.ICON_MEDIUM);
                DrawerPrefs.setContent(drawer, DrawerPrefs.CONTENT_ALL);
                ((EditText) root.findViewWithTag("app-drawer-search")).setText("");
                drawer.reloadFolders();
                root.findViewWithTag("app-drawer-folder:" + ids[0]).performClick();
            });
            step(() -> {
                fewGrid[0] = folderCard(root).getWidth();
                int expected = expectedFolderWidth(drawer, 1, false, DrawerPrefs.ICON_MEDIUM);
                check(fewGrid[0] == expected, "A one-app folder keeps its compact card width, expected " + expected + " got " + fewGrid[0]);
                ViewGroup card = (ViewGroup) folderCard(root);
                ViewGroup scroll = (ViewGroup) card.getChildAt(card.getChildCount() - 1);
                ViewGroup grid = (ViewGroup) scroll.getChildAt(0);
                java.util.List<View> tiles = new ArrayList<>();
                collectCells(grid, tiles);
                check(tiles.size() == 1, "One actual app tile in the compact folder");
                View tile = tiles.get(0);
                int[] tileAt = new int[2], gridAt = new int[2];
                tile.getLocationOnScreen(tileAt);
                grid.getLocationOnScreen(gridAt);
                check(Math.abs(tile.getWidth() - (expected - folderChrome(drawer)) / 3) <= 1
                                && Math.abs(2 * tileAt[0] + tile.getWidth() - (2 * gridAt[0] + grid.getWidth())) <= 2,
                        "A single centered app retains its normal three-column grid cell width");
                root.findViewWithTag("app-drawer-folder-close").performClick();
                root.findViewWithTag("app-drawer-folder:" + ids[1]).performClick();
            });
            step(() -> save(root, "app-drawer-folder-many-723.png"));
            step(() -> {
                int width = folderCard(root).getWidth();
                int max = folderMax(drawer);
                check(width == expectedFolderWidth(drawer, many[0], false, DrawerPrefs.ICON_MEDIUM)
                        && width <= max && width <= PodUi.dp(drawer, AppDrawerActivity.FOLDER_MAX_DP),
                        "723: a big folder widens to fit its apps, up to 960 units and the window, got " + width);
                check(folderColumns(root) == Math.min(many[0], gridFits(drawer, DrawerPrefs.ICON_MEDIUM)),
                        "723: a big folder's first row holds as many apps as fit (about eight)");
                if (gridFits(drawer, DrawerPrefs.ICON_MEDIUM) > 3)
                    check(width > fewGrid[0], "723: a big folder is wider than a one-app folder");
                // Icon size changes while the folder is open: the window follows.
                DrawerPrefs.setChoice(drawer, DrawerPrefs.ICON_SIZE, DrawerPrefs.ICON_LARGE);
                drawer.reloadFolders();
            });
            step(() -> {
                int width = folderCard(root).getWidth();
                check(width == expectedFolderWidth(drawer, many[0], false, DrawerPrefs.ICON_LARGE)
                        && folderColumns(root) == Math.min(many[0], gridFits(drawer, DrawerPrefs.ICON_LARGE)),
                        "723: with large icons the open folder re-sizes for the bigger cells, got " + width);
                DrawerPrefs.setChoice(drawer, DrawerPrefs.ICON_SIZE, DrawerPrefs.ICON_MEDIUM);
                DrawerPrefs.setLayout(drawer, DrawerPrefs.LAYOUT_LIST);
                drawer.reloadFolders();
            });
            step(() -> save(root, "app-drawer-folder-many-list-723.png"));
            step(() -> {
                int width = folderCard(root).getWidth();
                check(width == expectedFolderWidth(drawer, many[0], true, DrawerPrefs.ICON_MEDIUM)
                        && folderColumns(root) == listColumns(drawer, many[0]),
                        "723: in List a big folder gets a column per six rows, as many as fit, got " + width);
                root.findViewWithTag("app-drawer-folder-close").performClick();
                root.findViewWithTag("app-drawer-folder:" + ids[0]).performClick();
            });
            step(() -> {
                int width = folderCard(root).getWidth();
                check(width == expectedFolderWidth(drawer, 1, true, DrawerPrefs.ICON_MEDIUM)
                        && width == Math.min(folderMax(drawer), PodUi.dp(drawer, AppDrawerActivity.FOLDER_MIN_DP))
                        && folderColumns(root) == 1,
                        "723: in List a one-app folder is one column at the 360-unit minimum, got " + width);
                save(root, "app-drawer-folder-few-list-723.png");
            });
        } finally {
            runOnMainSync(() -> {
                drawer.closeNavigationMenus();
                DrawerFolders.save(drawer, saved);
                DrawerPrefs.setLayout(drawer, layoutBefore);
                DrawerPrefs.setChoice(drawer, DrawerPrefs.ICON_SIZE, iconBefore);
                DrawerPrefs.setContent(drawer, contentBefore);
                drawer.reloadFolders();
            });
        }
    }

    private View folderCard(View root) {
        ViewGroup panel = root.findViewWithTag(AppDrawerActivity.FOLDER_PANEL_TAG);
        check(panel != null && panel.getChildCount() > 0, "723: the folder window is open");
        return panel.getChildAt(0);
    }

    /** Columns in the open folder's first row (app cells plus the spacers that pad a short row). */
    private int folderColumns(View root) {
        ViewGroup panel = root.findViewWithTag(AppDrawerActivity.FOLDER_PANEL_TAG);
        View first = findTagged(panel, "app-drawer-cell:");
        check(first != null && first.getParent() instanceof ViewGroup, "723: the folder shows its apps");
        return ((ViewGroup) first.getParent()).getChildCount();
    }

    private static View findTagged(View view, String prefix) {
        if (view == null) return null;
        if (view.getTag() instanceof String tag && tag.startsWith(prefix)) return view;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findTagged(group.getChildAt(i), prefix);
                if (found != null) return found;
            }
        return null;
    }

    private static int folderMax(AppDrawerActivity drawer) {
        int host = drawer.findViewById(android.R.id.content).getWidth();
        return Math.min(host - 2 * PodUi.dp(drawer, 16), PodUi.dp(drawer, AppDrawerActivity.FOLDER_MAX_DP));
    }

    private static int folderChrome(AppDrawerActivity drawer) {
        return PodUi.dp(drawer, 28) + PodUi.dp(drawer, ScrollRailMetrics.GUTTER);
    }

    private static int gridFits(AppDrawerActivity drawer, int iconSize) {
        return AppDrawerActivity.columnsFor(folderMax(drawer) - folderChrome(drawer),
                PodUi.dp(drawer, DrawerPrefs.CELL_MIN_DP[iconSize]));
    }

    private static int listColumns(AppDrawerActivity drawer, int items) {
        int column = PodUi.dp(drawer, DrawerPrefs.LIST_COLUMN_MIN_DP);
        int gap = PodUi.dp(drawer, AppDrawerActivity.LIST_GAP_DP);
        int fits = Math.max(1, (folderMax(drawer) - folderChrome(drawer) + gap) / (column + gap));
        return Math.max(1, Math.min(fits, (items + AppDrawerActivity.FOLDER_LIST_ROWS - 1)
                / AppDrawerActivity.FOLDER_LIST_ROWS));
    }

    private static int expectedFolderWidth(AppDrawerActivity drawer, int items, boolean list, int iconSize) {
        int need;
        if (list) {
            int columns = listColumns(drawer, items);
            need = columns * PodUi.dp(drawer, DrawerPrefs.LIST_COLUMN_MIN_DP)
                    + (columns - 1) * PodUi.dp(drawer, AppDrawerActivity.LIST_GAP_DP);
        } else {
            need = Math.min(gridFits(drawer, iconSize), Math.max(3, items))
                    * PodUi.dp(drawer, DrawerPrefs.CELL_MIN_DP[iconSize]);
        }
        return Math.min(folderMax(drawer), Math.max(PodUi.dp(drawer, AppDrawerActivity.FOLDER_MIN_DP),
                need + folderChrome(drawer)));
    }

    private static double luminance(int color) {
        return 0.2126 * android.graphics.Color.red(color) + 0.7152 * android.graphics.Color.green(color)
                + 0.0722 * android.graphics.Color.blue(color);
    }

    /** Yours and smart folders in one A-Z list, the badge's legend beside the hint,
     *  folders as favorites, folders in the drawer's Sort order, the folder window's ⋮ with
     *  Choose apps, Close window rows, Select all, and messages that fold away. Restores what
     *  it changes. */
    private void drawer724Checks(AppDrawerActivity drawer) throws Throwable {
        View root = drawer.getWindow().getDecorView();
        String chrome = "com.android.chrome", settings = "com.android.settings";
        java.util.List<DrawerFolders.Folder> savedFolders = DrawerFolders.load(drawer);
        java.util.List<String> savedFavorites = DrawerPrefs.favorites(drawer);
        java.util.Map<String, String> savedOverrides = DrawerPrefs.smartOverrides(drawer);
        java.util.Set<String> savedSmartHidden = DrawerPrefs.smartHidden(drawer);
        boolean smartBefore = DrawerPrefs.smartFolders(drawer);
        int sortBefore = DrawerPrefs.sort(drawer), layoutBefore = DrawerPrefs.layout(drawer);
        int contentBefore = DrawerPrefs.content(drawer);
        String recentBefore = drawerStore().getString(DrawerPrefs.RECENT, null);
        String[] ids = {null, null};
        String[] other = {null, null};
        String[] smartId = {null};
        int[] visibleCount = {0};
        try {
            step(() -> {
                drawer.closeNavigationMenus();
                java.util.Set<String> hidden = DrawerPrefs.hidden(drawer);
                for (LauncherAppPicker.App app : drawer.appsForTest()) {
                    String pkg = app.packageName();
                    if (hidden.contains(pkg)) continue;
                    visibleCount[0]++;
                    if (other[0] == null && !pkg.equals(chrome) && !pkg.equals(settings)
                            && !pkg.equals(drawer.getPackageName())) {
                        other[0] = pkg;
                        other[1] = drawer.nameOf(app);
                    }
                }
                check(other[0] != null, "724: an app to move around");
                java.util.List<DrawerFolders.Folder> seeded = DrawerFolders.createWith(
                        new ArrayList<>(), "Zebra", java.util.List.of(chrome, settings));
                seeded = DrawerFolders.createWith(seeded, "Aardvark", java.util.List.of(other[0]));
                check(DrawerFolders.save(drawer, seeded), "724: folders seeded");
                for (DrawerFolders.Folder folder : seeded) {
                    if ("Zebra".equals(folder.name())) ids[0] = folder.id();
                    if ("Aardvark".equals(folder.name())) ids[1] = folder.id();
                }
                DrawerPrefs.setSmartFolders(drawer, true);
                DrawerPrefs.saveSmartOverrides(drawer, java.util.Map.of());
                DrawerPrefs.saveSmartHidden(drawer, java.util.Set.of());
                DrawerPrefs.saveFavorites(drawer, new ArrayList<>());
                DrawerPrefs.setLayout(drawer, DrawerPrefs.LAYOUT_GRID);
                DrawerPrefs.setChoice(drawer, DrawerPrefs.SORT, DrawerPrefs.SORT_NAME);
                DrawerPrefs.setContent(drawer, DrawerPrefs.CONTENT_FOLDERS);
                ((EditText) root.findViewWithTag("app-drawer-search")).setText("");
                drawer.reloadFolders();
            });
            step(() -> {
                // One A-Z list: Aardvark first, Zebra last, the smart folders between them.
                java.util.List<String> titles = new ArrayList<>(), tags = new ArrayList<>();
                collectFolderCells(root.findViewWithTag("app-drawer-grid"), titles, tags);
                java.text.Collator collator = java.text.Collator.getInstance();
                boolean sorted = true;
                for (int i = 1; i < titles.size(); i++)
                    sorted &= collator.compare(titles.get(i - 1), titles.get(i)) <= 0;
                for (String tag : tags)
                    if (smartId[0] == null && tag.startsWith("app-drawer-smart:")
                            && !tag.endsWith(":" + DrawerSmartFolders.Kind.RECENT.id))
                        smartId[0] = tag.substring("app-drawer-smart:".length());
                check(sorted && smartId[0] != null && titles.size() >= 3 && "Aardvark".equals(titles.get(0))
                        && "Zebra".equals(titles.get(titles.size() - 1)),
                        "724: your folders and smart folders share one A-Z list: " + titles);
            });
            step(() -> {
                View legend = root.findViewWithTag("app-drawer-smart-legend");
                TextView hint = root.findViewWithTag("app-drawer-hint");
                AppDrawerActivity.HintRow row = root.findViewWithTag("app-drawer-hint-row");
                View count = root.findViewWithTag("app-drawer-count");
                check(legend != null && legend.getVisibility() == View.VISIBLE
                        && findText(legend, "Smart folder") != null
                        && ((ViewGroup) legend).getChildAt(0) instanceof android.widget.ImageView,
                        "724: the legend (badge, Smart folder) shows in Folders");
                int[] legendAt = new int[2], hintAt = new int[2], countAt = new int[2];
                legend.getLocationInWindow(legendAt);
                hint.getLocationInWindow(hintAt);
                count.getLocationInWindow(countAt);
                if (!row.stacked()) {
                    // A single-line TextView lays out on a very wide line, so use the words' width
                    // around the centre rather than the line's right edge.
                    float wordsRight = hintAt[0] + hint.getWidth() / 2f + hint.getLayout().getLineWidth(0) / 2f;
                    check(legendAt[0] - wordsRight >= PodUi.dp(drawer, AppDrawerActivity.LEGEND_GAP_DP) - 1
                            && Math.abs(legendAt[0] + legend.getWidth() - (countAt[0] + count.getWidth())) <= 2,
                            "724: the legend sits at the right end, under the count, clear of the hint (legend "
                            + legendAt[0] + "+" + legend.getWidth() + ", words right " + wordsRight + ", count "
                            + countAt[0] + "+" + count.getWidth() + ", hint " + hintAt[0] + "+" + hint.getWidth() + ")");
                } else {
                    check(legendAt[1] >= hintAt[1] + hint.getHeight(),
                            "724: with no room beside the hint, the legend sits under it");
                }
                save(root, "app-drawer-legend-724.png");
                root.findViewWithTag("app-drawer-tab-apps").performClick();
                check(legend.getVisibility() == View.GONE, "724: no legend in Apps (no smart folders there)");
                // Folders follow Sort by: Settings, opened last, comes first in Recently used.
                long now = System.currentTimeMillis();
                DrawerPrefs.recordOpened(drawer, chrome, now - 60_000);
                DrawerPrefs.recordOpened(drawer, settings, now);
                DrawerPrefs.setChoice(drawer, DrawerPrefs.SORT, DrawerPrefs.SORT_RECENT);
                root.findViewWithTag("app-drawer-tab-folders").performClick();
                drawer.reloadFolders();
                root.findViewWithTag("app-drawer-folder:" + ids[0]).performClick();
            });
            step(() -> {
                View panel = root.findViewWithTag(AppDrawerActivity.FOLDER_PANEL_TAG);
                check(comesBefore(panel, settings, chrome),
                        "724: with Sort by Recently used, the folder lists Settings (opened last) before Chrome");
                DrawerPrefs.setChoice(drawer, DrawerPrefs.SORT, DrawerPrefs.SORT_NAME);
                drawer.reloadFolders();
            });
            step(() -> {
                View panel = root.findViewWithTag(AppDrawerActivity.FOLDER_PANEL_TAG);
                check(comesBefore(panel, chrome, settings), "724: back on A-Z, Chrome comes first");
                TextView folderClose = panel.findViewWithTag("app-drawer-folder-close");
                check(folderClose.getBackground() == null
                        && folderClose.getTextColors().getColorForState(new int[]{android.R.attr.state_hovered}, 0) == PodUi.CYAN,
                        "725: the folder window's X matches its ⋮: no box, cyan on hover");
                View more = panel.findViewWithTag("app-drawer-folder-more");
                check(more != null && panel.findViewWithTag("app-drawer-folder-rename") == null
                        && panel.findViewWithTag("app-drawer-folder-delete") == null
                        && "Folder options".contentEquals(more.getTooltipText()),
                        "724: the folder window has a ⋮ (Folder options) instead of Rename and Delete");
                more.performClick();
                View menu = root.findViewWithTag(DrawerMenu.TAG);
                check(menu != null && findText(menu, "Add to favorites") != null
                        && findText(menu, "Choose apps...") != null && findText(menu, "Rename folder") != null
                        && findText(menu, "Delete folder") != null && findText(menu, "Open folder") == null,
                        "724: the ⋮ menu: Add to favorites, Choose apps, Rename folder, Delete folder");
            });
            step(() -> {
                View card = root.findViewWithTag(DrawerMenu.TAG + "-card");
                View more = root.findViewWithTag("app-drawer-folder-more");
                int[] c = new int[2], m = new int[2];
                card.getLocationInWindow(c);
                more.getLocationInWindow(m);
                check(c[1] >= m[1] + more.getHeight() - 1 || c[1] + card.getHeight() <= m[1] + 1,
                        "724: the ⋮ menu drops under (or over) its button");
                save(root, "app-drawer-folder-menu-724.png");
                findText(root.findViewWithTag(DrawerMenu.TAG), "Choose apps...").performClick();
                View menu = root.findViewWithTag(DrawerMenu.TAG);
                TextView chromeRow = rowFor(menu, "Chrome"), otherRow = rowFor(menu, other[1]);
                check(findText(menu, "Apps in Zebra") != null && chromeRow != null && otherRow != null
                        && chromeRow.getContentDescription().toString().endsWith(", checked")
                        && (other[1] + " · in Aardvark").equals(displayText(otherRow))
                        && otherRow.getContentDescription().toString().endsWith(", not checked"),
                        "724: Choose apps: ticked = in this folder; an app in another folder names it");
                check(chromeRow.getCompoundDrawables()[0] != null
                        && chromeRow.getCompoundDrawables()[0].getBounds().width() == PodUi.dp(drawer, DrawerMenu.APP_ICON_DP)
                        && chromeRow.getCompoundDrawables()[2] != null,
                        "725: each Choose apps row starts with the app's icon and keeps its box");
                otherRow.performClick();
                DrawerFolders.Folder holder = DrawerFolders.folderOf(DrawerFolders.load(drawer), other[0]);
                check(holder != null && holder.id().equals(ids[0]) && root.findViewWithTag(DrawerMenu.TAG) != null
                        && rowFor(root.findViewWithTag(DrawerMenu.TAG), other[1]).getContentDescription().toString()
                        .endsWith(", checked"), "724: ticking moves the app here and keeps the list open");
            });
            step(() -> {
                save(root, "app-drawer-choose-apps-724.png");
                rowFor(root.findViewWithTag(DrawerMenu.TAG), other[1]).performClick();
                check(DrawerFolders.folderOf(DrawerFolders.load(drawer), other[0]) == null,
                        "724: unticking takes the app out of the folder");
                findText(root.findViewWithTag(DrawerMenu.TAG), "‹ Back").performClick();
                View menu = root.findViewWithTag(DrawerMenu.TAG);
                check(findText(menu, "Rename folder") != null, "724: Back returns to the folder's menu");
                findText(menu, "Add to favorites").performClick();
                check(DrawerPrefs.favorites(drawer).equals(java.util.List.of(ids[0])), "724: a folder can be a favorite");
                drawer.closeNavigationMenus();
                root.findViewWithTag("app-drawer-tab-all").performClick();
                check(root.findViewWithTag(AppDrawerActivity.FOLDER_PANEL_TAG) == null
                        && root.findViewWithTag("app-drawer-favorite:" + ids[0]) != null,
                        "724: the folder shows in Favorites");
                root.findViewWithTag("app-drawer-smart:" + smartId[0]).performLongClick();
                menu = root.findViewWithTag(DrawerMenu.TAG);
                check(findText(menu, "Open folder") != null && findText(menu, "Choose apps...") != null
                        && findText(menu, "Hide this smart folder") != null && findText(menu, "Rename folder") == null,
                        "724: a smart folder's menu: Open, favorites, Choose apps, Hide, settings");
                findText(menu, "Add to favorites").performClick();
                check(DrawerPrefs.favorites(drawer).equals(java.util.List.of(ids[0], "smart:" + smartId[0])),
                        "724: smart folders can be favorites too, in the order added");
                root.findViewWithTag("app-drawer-tab-favorites").performClick();
            });
            step(() -> {
                View legend = root.findViewWithTag("app-drawer-smart-legend");
                check(root.findViewWithTag("app-drawer-favorite:" + ids[0]) != null
                        && root.findViewWithTag("app-drawer-favorite:smart:" + smartId[0]) != null
                        && legend.getVisibility() == View.VISIBLE,
                        "724: the Favorites tab lists both folders, with the legend for the smart one");
                save(root, "app-drawer-favorite-folders-724.png");
                root.findViewWithTag("app-drawer-favorite:" + ids[0]).performLongClick();
                View menu = root.findViewWithTag(DrawerMenu.TAG);
                check(findText(menu, "Remove from favorites") != null && findText(menu, "Move right") != null
                        && findText(menu, "Move left") == null, "724: a favorite folder can move among favorites");
                findText(menu, "Move right").performClick();
                check(DrawerPrefs.favorites(drawer).equals(java.util.List.of("smart:" + smartId[0], ids[0])),
                        "724: Move right saves the new order");
                check(DrawerPrefs.validList("com.android.chrome,f0123abcd,smart:tools")
                        && !DrawerPrefs.validList("smart:nope") && !DrawerPrefs.validList("f0123"),
                        "724: saved favorites accept apps, folder ids and smart folder ids only");
                root.findViewWithTag("app-drawer-tab-folders").performClick();
                root.findViewWithTag("app-drawer-smart:" + smartId[0]).performClick();
            });
            step(() -> {
                View panel = root.findViewWithTag(AppDrawerActivity.FOLDER_PANEL_TAG);
                TextView note = panel.findViewWithTag("app-drawer-smart-note");
                check(displayText(note).equals(DrawerSmartFolders.Kind.byId(smartId[0]).description
                                + ". Fills automatically.\nAdd more in ⋮ → Choose apps.")
                                && FolderPanels870Fixture.startsManualHintLine(note),
                        "A category Smart folder explains automatic filling and where to add more apps");
                panel.findViewWithTag("app-drawer-folder-more").performClick();
                View menu = root.findViewWithTag(DrawerMenu.TAG);
                check(findText(menu, "Remove from favorites") != null && findText(menu, "Choose apps...") != null
                        && findText(menu, "Hide this smart folder") != null
                        && findText(menu, "Smart folder settings...") != null
                        && findText(menu, "Rename folder") == null && findText(menu, "Open folder") == null,
                        "724: a smart folder window's ⋮ menu");
                findText(menu, "Choose apps...").performClick();
                menu = root.findViewWithTag(DrawerMenu.TAG);
                DrawerSmartFolders.Kind kind = DrawerSmartFolders.Kind.byId(smartId[0]);
                String pick = null, pickName = null;
                java.util.Set<String> hidden = DrawerPrefs.hidden(drawer);
                for (LauncherAppPicker.App app : drawer.appsForTest()) {
                    if (hidden.contains(app.packageName())) continue;
                    TextView row = rowFor(menu, drawer.nameOf(app));
                    if (row != null && row.getContentDescription().toString().endsWith(", not checked")) {
                        pick = app.packageName();
                        pickName = drawer.nameOf(app);
                        break;
                    }
                }
                check(findText(menu, "Apps in " + kind.title) != null && pick != null,
                        "724: a smart folder's Choose apps lists apps outside it");
                rowFor(menu, pickName).performClick();
                check(kind.id.equals(DrawerPrefs.smartOverrides(drawer).get(pick))
                        && rowFor(root.findViewWithTag(DrawerMenu.TAG), pickName).getContentDescription().toString()
                        .endsWith(", checked"), "724: ticking puts the app in this smart folder (saved as its choice)");
                rowFor(root.findViewWithTag(DrawerMenu.TAG), pickName).performClick();
                String now = DrawerPrefs.smartOverrides(drawer).get(pick);
                check((now == null || DrawerSmartFolders.NONE.equals(now))
                        && rowFor(root.findViewWithTag(DrawerMenu.TAG), pickName).getContentDescription().toString()
                        .endsWith(", not checked"), "724: unticking sends it back to Automatic (or none)");
                drawer.closeNavigationMenus();
                drawer.closeNavigationMenus();
                root.findViewWithTag("app-drawer-tab-apps").performClick();
                // Close window: only while the app has a window open (the helper's list).
                drawer.setOpenWindowsForTest(java.util.List.of(other[0]));
                root.findViewWithTag("app-drawer-cell:" + other[0]).performLongClick();
                check(findText(root.findViewWithTag(DrawerMenu.TAG), "Close window") != null,
                        "724: Close window shows while the app has a window open");
                drawer.closeNavigationMenus();
                drawer.setOpenWindowsForTest(java.util.List.of());
                root.findViewWithTag("app-drawer-cell:" + other[0]).performLongClick();
                check(findText(root.findViewWithTag(DrawerMenu.TAG), "Close window") == null,
                        "724: no Close window without an open window");
                drawer.closeNavigationMenus();
                drawer.setOpenWindowsForTest(java.util.List.of(other[0], other[0]));
                root.findViewWithTag("app-drawer-cell:" + other[0]).performLongClick();
                TextView close = findText(root.findViewWithTag(DrawerMenu.TAG), "Close 2 windows");
                check(close != null, "724: two open windows say so");
                close.performClick();
            });
            step(() -> {
                TextView message = root.findViewWithTag("app-drawer-message");
                check(message.getVisibility() == View.VISIBLE
                        && message.getText().toString().startsWith("The window couldn't be closed"),
                        "724: with no helper (emulator), Close window says it couldn't close it");
            });
            Thread.sleep(AppDrawerActivity.LONG_MESSAGE_MS + 800);
            step(() -> {
                check(root.findViewWithTag("app-drawer-message").getVisibility() == View.GONE,
                        "724: the message folds away after a few seconds");
                drawer.setOpenWindowsForTest(java.util.List.of());
                root.findViewWithTag("app-drawer-cell:" + other[0]).performLongClick();
                findText(root.findViewWithTag(DrawerMenu.TAG), "Select app").performClick();
                TextView box = root.findViewWithTag("app-drawer-select-all");
                TextView count = root.findViewWithTag("app-drawer-selection-count");
                check(box != null && "All".contentEquals(box.getText()) && box.getVisibility() == View.VISIBLE
                        && box.getContentDescription().toString().endsWith("partly checked")
                        && "Select all".contentEquals(box.getTooltipText()),
                        "724: Select all shows a dash while some apps are selected");
                box.setHovered(true);
                boolean lit = box.getCompoundDrawables()[0] instanceof DrawerMenu.BoxMark mark && mark.lit();
                box.setHovered(false);
                check(box.getBackground() == null && lit
                        && box.getCompoundDrawables()[0] instanceof DrawerMenu.BoxMark rest && !rest.lit(),
                        "725: Select all has no box; the box itself turns cyan on hover");
                box.performClick();
                check(box.getContentDescription().toString().endsWith(", checked")
                        && "Clear selection".contentEquals(box.getTooltipText())
                        && (visibleCount[0] + " apps selected").contentEquals(count.getText()),
                        "724: Select all selects every app shown (" + count.getText() + ")");
            });
            step(() -> {
                View box = root.findViewWithTag("app-drawer-select-all");
                View move = root.findViewWithTag("app-drawer-selection-move");
                check(box.getRight() <= move.getLeft() + 1 && box.getWidth() >= PodUi.dp(drawer, 44) - 1,
                        "724: the box sits just left of Move to folder, a 44-unit target");
                // Picked tiles side by side keep a gap between their blue boxes.
                ViewGroup grid = root.findViewWithTag("app-drawer-grid");
                ViewGroup firstRow = null;
                for (int i = 0; i < grid.getChildCount() && firstRow == null; i++)
                    if (grid.getChildAt(i) instanceof ViewGroup gridRow && gridRow.getChildCount() > 1
                            && gridRow.getChildAt(0).isActivated() && gridRow.getChildAt(1).isActivated())
                        firstRow = gridRow;
                check(firstRow != null, "725: two picked tiles side by side");
                View left = firstRow.getChildAt(0), right = firstRow.getChildAt(1);
                android.graphics.Rect inset = new android.graphics.Rect();
                check(left.getBackground() instanceof android.graphics.drawable.InsetDrawable
                        && left.getBackground().getPadding(inset)
                        && inset.left == PodUi.dp(drawer, AppDrawerActivity.CELL_INSET_X_DP)
                        && inset.top == PodUi.dp(drawer, AppDrawerActivity.CELL_INSET_Y_DP)
                        && left.getPaddingLeft() == PodUi.dp(drawer, 6) && left.getPaddingTop() == PodUi.dp(drawer, 10),
                        "725: a tile's highlight sits inside its cell; the cell keeps its padding");
                android.graphics.Bitmap whole = android.graphics.Bitmap.createBitmap(root.getWidth(), root.getHeight(),
                        android.graphics.Bitmap.Config.ARGB_8888);
                root.draw(new android.graphics.Canvas(whole));
                int[] l = new int[2], r = new int[2];
                left.getLocationInWindow(l);
                right.getLocationInWindow(r);
                int y = l[1] + left.getHeight() / 2, seam = r[0];
                boolean gap = !blueEdge(whole.getPixel(seam - 1, y)) && !blueEdge(whole.getPixel(seam, y));
                boolean edge = false;
                for (int x = seam + 1; x < seam + PodUi.dp(drawer, 6) && !edge; x++) edge = blueEdge(whole.getPixel(x, y));
                whole.recycle();
                check(gap && edge, "725: picked tiles keep a gap between their boxes (gap " + gap + ", edge " + edge + ")");
                save(root, "app-drawer-select-all-724.png");
                box.performClick();
                TextView count = root.findViewWithTag("app-drawer-selection-count");
                check(box.getContentDescription().toString().endsWith("not checked")
                        && "Tap apps to select them".contentEquals(count.getText()),
                        "724: tapping it again clears the selection");
            });
        } finally {
            runOnMainSync(() -> {
                for (int i = 0; i < 4; i++) drawer.closeNavigationMenus();
                drawer.setOpenWindowsForTest(java.util.List.of());
                DrawerFolders.save(drawer, savedFolders);
                DrawerPrefs.saveFavorites(drawer, savedFavorites);
                DrawerPrefs.saveSmartOverrides(drawer, savedOverrides);
                DrawerPrefs.saveSmartHidden(drawer, savedSmartHidden);
                DrawerPrefs.setSmartFolders(drawer, smartBefore);
                DrawerPrefs.setChoice(drawer, DrawerPrefs.SORT, sortBefore);
                DrawerPrefs.setLayout(drawer, layoutBefore);
                DrawerPrefs.setContent(drawer, contentBefore);
                if (recentBefore == null) drawerStore().edit().remove(DrawerPrefs.RECENT).commit();
                else drawerStore().edit().putString(DrawerPrefs.RECENT, recentBefore).commit();
                drawer.reloadFolders();
            });
        }
    }

    /** Folder and smart folder cells in grid order, with their titles. */
    private static void collectFolderCells(View view, java.util.List<String> titles, java.util.List<String> tags) {
        if (view == null) return;
        if (view.getTag() instanceof String tag
                && (tag.startsWith("app-drawer-folder:") || tag.startsWith("app-drawer-smart:"))) {
            String description = String.valueOf(view.getContentDescription());
            int comma = description.indexOf(", ");
            titles.add(comma < 0 ? description : description.substring(0, comma));
            tags.add(tag);
            return;
        }
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collectFolderCells(group.getChildAt(i), titles, tags);
    }

    /** True when app {@code first}'s cell comes before {@code second}'s (row, then column). */
    private static boolean comesBefore(View panel, String first, String second) {
        View a = panel.findViewWithTag("app-drawer-cell:" + first), b = panel.findViewWithTag("app-drawer-cell:" + second);
        if (a == null || b == null) return false;
        int[] at = new int[2], bt = new int[2];
        a.getLocationInWindow(at);
        b.getLocationInWindow(bt);
        return at[1] < bt[1] - 4 || (Math.abs(at[1] - bt[1]) <= 4 && at[0] < bt[0]);
    }

    /** A Choose apps row: the app's name, alone or with " · in <folder>". */
    private static TextView rowFor(View menu, String name) {
        if (menu == null) return null;
        if (menu instanceof TextView text) {
            String value = displayText(text);
            return value.equals(name) || value.startsWith(name + " · in ") ? text : null;
        }
        if (menu instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = rowFor(group.getChildAt(i), name);
                if (found != null) return found;
            }
        return null;
    }

    /** Grid names never break inside a word: a too-long single word shrinks that label
     *  to fit (down to 85%), else stays whole on one line with "…"; the cell keeps its height.
     *  Also in folder windows. Uses drawer-only names; restores them. */
    private void drawer725Checks(AppDrawerActivity drawer) throws Throwable {
        View root = drawer.getWindow().getDecorView();
        java.util.Map<String, String> savedNames = DrawerPrefs.names(drawer);
        java.util.List<DrawerFolders.Folder> savedFolders = DrawerFolders.load(drawer);
        int iconBefore = DrawerPrefs.iconSize(drawer), layoutBefore = DrawerPrefs.layout(drawer);
        int contentBefore = DrawerPrefs.content(drawer), labelsBefore = DrawerPrefs.labels(drawer);
        String[] pkgs = {null, null, null};
        String[] folderId = {null};
        try {
            step(() -> {
                drawer.closeNavigationMenus();
                java.util.Set<String> hidden = DrawerPrefs.hidden(drawer);
                int found = 0;
                for (LauncherAppPicker.App app : drawer.appsForTest()) {
                    String pkg = app.packageName();
                    if (hidden.contains(pkg) || pkg.equals(drawer.getPackageName()) || found == 3) continue;
                    pkgs[found++] = pkg;
                }
                check(found == 3, "725: three apps to rename");
                hoverLookChecks(drawer, root);
                java.util.Map<String, String> names = new java.util.HashMap<>(savedNames);
                names.put(pkgs[0], "Magnetometer");
                names.put(pkgs[1], "Pneumonoultramicroscopic");
                names.put(pkgs[2], "Magnetic Sensor Pro");
                DrawerPrefs.saveNames(drawer, names);
                // No folders yet: in Apps an app in a folder gets an "in Folder" second line.
                DrawerFolders.save(drawer, new ArrayList<>());
                DrawerPrefs.setLayout(drawer, DrawerPrefs.LAYOUT_GRID);
                DrawerPrefs.setChoice(drawer, DrawerPrefs.LABELS, DrawerPrefs.LABELS_TWO);
                // Small icons make the narrowest cells.
                DrawerPrefs.setChoice(drawer, DrawerPrefs.ICON_SIZE, DrawerPrefs.ICON_SMALL);
                DrawerPrefs.setContent(drawer, DrawerPrefs.CONTENT_APPS);
                ((EditText) root.findViewWithTag("app-drawer-search")).setText("");
                drawer.reloadFolders();
            });
            boolean[] lineSeen = {false};
            for (int size : new int[]{DrawerPrefs.ICON_SMALL, DrawerPrefs.ICON_MEDIUM, DrawerPrefs.ICON_LARGE}) {
                step(() -> {
                    DrawerPrefs.setChoice(drawer, DrawerPrefs.ICON_SIZE, size);
                    drawer.reloadFolders();
                });
                step(() -> { });
                step(() -> {
                    ViewGroup grid = root.findViewWithTag("app-drawer-grid");
                    String where = DrawerPrefs.ICON_LABELS[size] + " icons";
                    wholeWordChecks(grid, pkgs, where);
                    highlightGapCheck(root, grid, where);
                    lineSeen[0] |= edgeLineCheck(root, where);
                    if (size == DrawerPrefs.ICON_SMALL) save(root, "app-drawer-names-small-725.png");
                });
            }
            // The emulator's 19 apps only scroll in the tall portrait window; wider windows check
            // that no line shows while nothing scrolls.
            if (root.getHeight() > root.getWidth())
                check(lineSeen[0], "726: the list scrolled at some icon size, so the edge-to-edge line was checked");
            step(() -> {
                java.util.List<DrawerFolders.Folder> seeded = DrawerFolders.createWith(
                        new ArrayList<>(), "Words", java.util.List.of(pkgs[0], pkgs[1]));
                DrawerFolders.save(drawer, seeded);
                folderId[0] = seeded.get(0).id();
                DrawerPrefs.setChoice(drawer, DrawerPrefs.ICON_SIZE, DrawerPrefs.ICON_SMALL);
                drawer.reloadFolders();
                root.findViewWithTag("app-drawer-tab-folders").performClick();
                root.findViewWithTag("app-drawer-folder:" + folderId[0]).performClick();
            });
            step(() -> { });
            step(() -> {
                View panel = root.findViewWithTag(AppDrawerActivity.FOLDER_PANEL_TAG);
                check(panel != null, "725: the folder window opens");
                for (String pkg : new String[]{pkgs[0], pkgs[1]}) {
                    TextView name = nameIn(panel.findViewWithTag("app-drawer-cell:" + pkg));
                    check(name != null && noWordSplit(name),
                            "725: in a folder window too, " + (name == null ? pkg : name.getText()) + " stays whole");
                }
                save(root, "app-drawer-names-folder-725.png");
            });
        } finally {
            runOnMainSync(() -> {
                for (int i = 0; i < 3; i++) drawer.closeNavigationMenus();
                DrawerPrefs.saveNames(drawer, savedNames);
                DrawerFolders.save(drawer, savedFolders);
                DrawerPrefs.setChoice(drawer, DrawerPrefs.ICON_SIZE, iconBefore);
                DrawerPrefs.setChoice(drawer, DrawerPrefs.LABELS, labelsBefore);
                DrawerPrefs.setLayout(drawer, layoutBefore);
                DrawerPrefs.setContent(drawer, contentBefore);
                drawer.reloadFolders();
            });
        }
    }

    /** Every grid name stays whole; the long single words shrink (>= 85%) or end in "…" on one
     *  line; multi-word names keep their size; every cell keeps one height. */
    private void wholeWordChecks(ViewGroup grid, String[] pkgs, String where) {
        java.util.List<TextView> names = new ArrayList<>();
        collectNames(grid, names);
        check(!names.isEmpty(), "725: grid names found (" + where + ")");
        for (TextView name : names)
            check(noWordSplit(name), "725: no name breaks inside a word (" + where + "): " + name.getText());
        TextView normal = nameIn(grid.findViewWithTag("app-drawer-cell:" + pkgs[2]));
        TextView fits = nameIn(grid.findViewWithTag("app-drawer-cell:" + pkgs[0]));
        TextView longest = nameIn(grid.findViewWithTag("app-drawer-cell:" + pkgs[1]));
        check(normal != null && fits != null && longest != null, "725: the renamed apps show (" + where + ")");
        float base = normal.getTextSize();
        boolean shrunk = fits.getTextSize() < base - .01f;
        check(fits.getLineCount() == 1 && fits.getLayout().getEllipsisCount(0) == 0
                && (!shrunk || fits.getTextSize() >= base * AppDrawerActivity.MIN_NAME_SCALE - .5f),
                "725: Magnetometer is one whole word on one line (" + where + ", " + fits.getTextSize() + " of " + base + ")");
        boolean ellipsized = longest.getLayout() != null && longest.getLayout().getEllipsisCount(0) > 0;
        check(longest.getLineCount() == 1 && (ellipsized || longest.getTextSize() >= base * AppDrawerActivity.MIN_NAME_SCALE - .5f),
                "725: a very long word stays on one line, shrunk or ending in an ellipsis (" + where + ")");
        View a = (View) normal.getParent(), b = (View) longest.getParent(), c = (View) fits.getParent();
        check(a.getHeight() == b.getHeight() && a.getHeight() == c.getHeight(),
                "725: cells keep one height (" + where + ": " + a.getHeight() + "/" + b.getHeight() + "/" + c.getHeight() + ")");
    }

    /** The name label of a grid cell (its tile is the first child). */
    private static TextView nameIn(View cell) {
        if (!(cell instanceof ViewGroup group)) return null;
        for (int i = 0; i < group.getChildCount(); i++)
            if (group.getChildAt(i) instanceof TextView text && text.getVisibility() == View.VISIBLE) return text;
        return null;
    }

    private static void collectNames(View view, java.util.List<TextView> out) {
        if (view instanceof ViewGroup group) {
            if (group.getTag() instanceof String tag && tag.startsWith("app-drawer-cell:")) {
                TextView name = nameIn(group);
                if (name != null) out.add(name);
                return;
            }
            for (int i = 0; i < group.getChildCount(); i++) collectNames(group.getChildAt(i), out);
        }
    }

    /** True when every line break falls at a space or line end, never inside a word. */
    private static boolean noWordSplit(TextView view) {
        android.text.Layout layout = view.getLayout();
        if (layout == null) return true;
        CharSequence text = layout.getText();
        for (int line = 0; line < layout.getLineCount() - 1; line++) {
            int end = layout.getLineEnd(line);
            if (end <= 0 || end >= text.length()) continue;
            if (!Character.isWhitespace(text.charAt(end - 1)) && !Character.isWhitespace(text.charAt(end))) return false;
        }
        return true;
    }

    private android.content.SharedPreferences drawerStore() {
        return getTargetContext().getSharedPreferences(DrawerPrefs.STORE, 0);
    }

    @SuppressWarnings("unchecked")
    private void restoreDrawerStore(java.util.Map<String, ?> saved) {
        android.content.SharedPreferences.Editor edit = drawerStore().edit().clear();
        for (java.util.Map.Entry<String, ?> entry : saved.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof String text) edit.putString(entry.getKey(), text);
            else if (value instanceof Integer number) edit.putInt(entry.getKey(), number);
            else if (value instanceof Boolean flag) edit.putBoolean(entry.getKey(), flag);
            else if (value instanceof java.util.Set<?> set) edit.putStringSet(entry.getKey(), (java.util.Set<String>) set);
        }
        edit.commit();
    }

    /** Down at {@code fromY}, a move to {@code toY}, then up there. */
    private void dragRail(View rail, float fromY, float toY) {
        long now = android.os.SystemClock.uptimeMillis();
        float x = rail.getWidth() / 2f;
        int[] actions = {android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE,
                android.view.MotionEvent.ACTION_UP};
        float[] ys = {fromY, toY, toY};
        for (int i = 0; i < actions.length; i++) {
            android.view.MotionEvent event = android.view.MotionEvent.obtain(now, now + 40L * i,
                    actions[i], x, ys[i], 0);
            rail.dispatchTouchEvent(event);
            event.recycle();
        }
    }

    static void collectCells(View view, java.util.List<View> out) {
        if (view.getTag() instanceof String tag && tag.startsWith("app-drawer-cell:")) out.add(view);
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collectCells(group.getChildAt(i), out);
    }

    /** Every cell's name (its spoken label) is filed under {@code letter}. */
    private static boolean allStartWith(java.util.List<View> cells, String letter) {
        for (View cell : cells)
            if (cell.getContentDescription() == null
                    || !letter.equals(DrawerLetterRail.letterOf(cell.getContentDescription().toString()))) return false;
        return true;
    }

    private void tapRail(View rail, float y) {
        long now = android.os.SystemClock.uptimeMillis();
        android.view.MotionEvent down = android.view.MotionEvent.obtain(now, now,
                android.view.MotionEvent.ACTION_DOWN, rail.getWidth() / 2f, y, 0);
        rail.dispatchTouchEvent(down);
        down.recycle();
        android.view.MotionEvent up = android.view.MotionEvent.obtain(now, now + 50,
                android.view.MotionEvent.ACTION_UP, rail.getWidth() / 2f, y, 0);
        rail.dispatchTouchEvent(up);
        up.recycle();
    }

    /** Favorites, recent, A-Z rail, View menu, hide/rename, selection, per-app links. */
    private void drawer709Checks(AppDrawerActivity drawer) throws Throwable {
        View root = drawer.getWindow().getDecorView();
        String chrome = "com.android.chrome", settings = "com.android.settings";
        java.util.List<DrawerFolders.Folder> savedFolders = DrawerFolders.load(drawer);
        try {
            // Pure rules first.
            check(DrawerPrefs.decodeList("a.b,c.d").equals(java.util.List.of("a.b", "c.d"))
                    && !DrawerPrefs.validList("a.b,a.b") && !DrawerPrefs.validList("bad")
                    && DrawerPrefs.validList(""), "Favorite lists: ordered, unique, valid packages");
            check(DrawerPrefs.validNames(java.util.Set.of("a.b\u001fVideos"))
                    && !DrawerPrefs.validNames(java.util.Set.of("a.b\u001f"))
                    && !DrawerPrefs.validNames(java.util.Set.of("bad\u001fName")), "Drawer names validate");
            check(DrawerLetterRail.letterOf("Éclair").equals("E") && DrawerLetterRail.letterOf("7-Zip").equals("#")
                    && DrawerLetterRail.letterOf("chrome").equals("C") && DrawerLetterRail.letterOf(" ").equals("#"),
                    "Letters: accents folded, digits and symbols under #");
            check(DrawerLetterRail.stepFor(26, 260, 18) == 2 && DrawerLetterRail.stepFor(10, 500, 18) == 1
                    && DrawerLetterRail.stepFor(26, 100, 18) == 5, "Short rails draw every other letter or fewer");
            java.util.List<String> az = DrawerLetterRail.ALL;
            check(az.size() == 27 && az.get(0).equals("#") && az.get(26).equals("Z"), "Full #, A-Z rail");
            java.util.LinkedHashMap<String, Long> recent = DrawerPrefs.opened(
                    DrawerPrefs.opened(new java.util.LinkedHashMap<>(), "a.b", 1), "c.d", 2);
            recent = DrawerPrefs.opened(recent, "a.b", 3);
            check(new java.util.ArrayList<>(recent.keySet()).equals(java.util.List.of("a.b", "c.d"))
                    && DrawerPrefs.decodeRecent(DrawerPrefs.encodeRecent(recent)).equals(recent)
                    && DrawerPrefs.decodeRecent("x=1,bad,a.b=zz").isEmpty(),
                    "Recent list: newest first, each app once, damaged entries dropped");

            step(() -> {
                ((EditText) root.findViewWithTag("app-drawer-search")).setText("");
                DrawerFolders.save(drawer, new ArrayList<>());
                // Large icons make the emulator's short app list taller than the window.
                DrawerPrefs.setChoice(drawer, DrawerPrefs.ICON_SIZE, DrawerPrefs.ICON_LARGE);
                drawer.reloadFolders();
            });
            step(() -> {
                View rail = root.findViewWithTag("app-drawer-letters");
                View scroll = root.findViewWithTag("app-drawer-scroll");
                check(rail != null && rail.getVisibility() == View.VISIBLE, "A-Z rail shows in Name order");
                check(rail.getLeft() >= scroll.getRight() && rail.getHeight() > PodUi.dp(drawer, 100),
                        "Rail sits at the right of the grid, full height");
                check(root.findViewWithTag("app-drawer-section:Favorites") == null
                        && root.findViewWithTag("app-drawer-section:Recent") == null
                        && root.findViewWithTag("app-drawer-section:All apps") == null,
                        "No section labels until there are favorites or recent apps");
                DrawerLetterRail letters = (DrawerLetterRail) rail;
                check(letters.letters().equals(DrawerLetterRail.ALL)
                        && letters.indexAt(letters.centreOf(1)) == 1
                        && letters.indexAt(letters.centreOf(26)) == 26, "Rail shows #, A-Z; each letter maps to its own spot");
                check(DrawerLetterRail.stepFor(27, rail.getHeight() - rail.getPaddingTop() - rail.getPaddingBottom(),
                        PodUi.dp(drawer, DrawerLetterRail.MIN_LETTER_DP)) == 1, "Every letter is drawn at this window size");
                check(letters.hasApps("C") && letters.active() == null, "C has apps; no letter chosen yet");
                // Tap C: only apps whose name starts with C show.
                tapRail(rail, letters.centreOf(az.indexOf("C")));
            });
            step(() -> save(root, "app-drawer-rail-709.png"));
            step(() -> {
                DrawerLetterRail letters = root.findViewWithTag("app-drawer-letters");
                ViewGroup grid = root.findViewWithTag("app-drawer-grid");
                java.util.List<View> cells = new ArrayList<>();
                collectCells(grid, cells);
                check(root.findViewWithTag("app-drawer-letter-filter") != null && !cells.isEmpty()
                        && allStartWith(cells, "C") && root.findViewWithTag("app-drawer-cell:" + chrome) != null
                        && root.findViewWithTag("app-drawer-cell:" + settings) == null,
                        "Tapping C shows only apps whose name starts with C");
                check(((TextView) root.findViewWithTag("app-drawer-count")).getText().toString()
                        .startsWith(cells.size() + " of "), "The count says how many apps match");
                check("C".equals(letters.active()) && letters.getVisibility() == View.VISIBLE,
                        "C stays marked and the rail stays");
                // A dimmed letter changes nothing.
                String dimmed = null;
                for (String letter : az) if (!letters.hasApps(letter)) { dimmed = letter; break; }
                if (dimmed != null) {
                    tapRail(letters, letters.centreOf(az.indexOf(dimmed)));
                    check("C".equals(letters.active()), "Tapping a dimmed letter keeps the filter");
                }
                // Tap C again: every app is back.
                tapRail(letters, letters.centreOf(az.indexOf("C")));
                check(letters.active() == null && root.findViewWithTag("app-drawer-letter-filter") == null
                        && root.findViewWithTag("app-drawer-cell:" + settings) != null,
                        "Tapping the chosen letter again shows every app");
                // Drag from C to the next letter with apps: the filter follows the finger.
                String next = null;
                for (int index = az.indexOf("C") + 1; index < az.size() && next == null; index++)
                    if (letters.hasApps(az.get(index))) next = az.get(index);
                check(next != null, "Another letter has apps");
                dragRail(letters, letters.centreOf(az.indexOf("C")), letters.centreOf(az.indexOf(next)));
                cells.clear();
                collectCells(grid, cells);
                check(next.equals(letters.active()) && !cells.isEmpty() && allStartWith(cells, next),
                        "Dragging along the rail filters to the letter under the finger");
                check(drawer.closeNavigationMenus() && letters.active() == null
                        && root.findViewWithTag("app-drawer-letter-filter") == null, "Back clears the letter filter");
                // Show all clears it too.
                tapRail(letters, letters.centreOf(az.indexOf("C")));
                TextView showAll = root.findViewWithTag("app-drawer-letter-clear");
                check(showAll.getBackground() == null
                        && showAll.getTextColors().getDefaultColor() == PodUi.CYAN
                        && showAll.getTextColors().getColorForState(new int[]{android.R.attr.state_hovered}, 0) == PodUi.TEXT,
                        "725: Show all is a link (no box): cyan, white while hovered");
                hoverEvent(showAll, android.view.MotionEvent.ACTION_HOVER_MOVE);
                boolean underlined = (showAll.getPaintFlags() & android.graphics.Paint.UNDERLINE_TEXT_FLAG) != 0;
                hoverEvent(showAll, android.view.MotionEvent.ACTION_HOVER_EXIT);
                check(underlined && (showAll.getPaintFlags() & android.graphics.Paint.UNDERLINE_TEXT_FLAG) == 0,
                        "725: Show all is underlined while the cursor is on it");
                showAll.performClick();
                check(letters.active() == null, "Show all clears the letter filter");
                // Typing a search replaces the letter filter.
                tapRail(letters, letters.centreOf(az.indexOf("C")));
                EditText search = root.findViewWithTag("app-drawer-search");
                search.setText("set");
                check(root.findViewWithTag("app-drawer-letter-filter") == null
                        && root.findViewWithTag("app-drawer-cell:" + settings) != null, "A search replaces the letter filter");
                search.setText("");
                check(letters.active() == null && root.findViewWithTag("app-drawer-cell:" + settings) != null,
                        "Clearing the search does not bring the old letter back");
                // Apps inside folders show under their letter too, like a search.
                java.util.List<DrawerFolders.Folder> tools = DrawerFolders.create(new ArrayList<>(), "Tools", chrome);
                DrawerFolders.save(drawer, tools);
                drawer.reloadFolders();
                check(root.findViewWithTag("app-drawer-cell:" + chrome) == null, "Chrome is in its folder");
                tapRail(letters, letters.centreOf(az.indexOf("C")));
                check(root.findViewWithTag("app-drawer-cell:" + chrome) != null
                        && root.findViewWithTag("app-drawer-folder:" + tools.get(0).id()) == null,
                        "The C filter finds Chrome inside its folder and leaves the T folder out");
                drawer.closeNavigationMenus();
                DrawerFolders.save(drawer, new ArrayList<>());
                drawer.reloadFolders();
                View scroll = root.findViewWithTag("app-drawer-scroll");
                DrawerPrefs.setChoice(drawer, DrawerPrefs.ICON_SIZE, DrawerPrefs.ICON_MEDIUM);
                drawer.reloadFolders();
                scroll.scrollTo(0, 0);
                // Add the app to favorites from its menu.
                root.findViewWithTag("app-drawer-cell:" + chrome).performLongClick();
                View menu = root.findViewWithTag(DrawerMenu.TAG);
                check(menu != null && findText(menu, "Add to favorites") != null
                        && findText(menu, "Rename...") != null && findText(menu, "Hide app") != null
                        && findText(menu, "App window settings...") != null && findText(menu, "Select app") != null
                        && lineBefore(findText(menu, "Select app")) && !lineBefore(findText(menu, "Hide app"))
                        && lineBefore(findText(menu, "Rename...")) && findText(menu, "Select") == null,
                        "App menu has the 709 rows");
                findText(menu, "Add to favorites").performClick();
                check(DrawerPrefs.favorites(drawer).equals(java.util.List.of(chrome)), "Favorite saved");
                grid = root.findViewWithTag("app-drawer-grid");
                check(grid.getChildAt(0) == root.findViewWithTag("app-drawer-section:Favorites")
                        && root.findViewWithTag("app-drawer-favorite:" + chrome) != null
                        && root.findViewWithTag("app-drawer-section:All apps") != null,
                        "Favorites row sits on top, then All apps");
                root.findViewWithTag("app-drawer-cell:" + settings).performContextClick();
                findText(root.findViewWithTag(DrawerMenu.TAG), "Add to favorites").performClick();
                root.findViewWithTag("app-drawer-favorite:" + settings).performLongClick();
                View favMenu = root.findViewWithTag(DrawerMenu.TAG);
                check(findText(favMenu, "Move left") != null && findText(favMenu, "Move right") == null
                        && findText(favMenu, "Remove from favorites") != null, "Favorite menu can reorder");
                findText(favMenu, "Move left").performClick();
                check(DrawerPrefs.favorites(drawer).equals(java.util.List.of(settings, chrome)), "Move left saved");
                // Recent apps come from the drawer's own launches.
                DrawerPrefs.recordOpened(drawer, chrome, System.currentTimeMillis());
            });
            step(() -> drawer.reloadFolders());
            step(() -> {
                check(root.findViewWithTag("app-drawer-section:Recent") != null
                        && root.findViewWithTag("app-drawer-recent:" + chrome) != null, "Recent row shows");
                View recentCell = root.findViewWithTag("app-drawer-recent:" + chrome);
                check("Chrome, Just now".contentEquals(recentCell.getContentDescription()),
                        "715: Recent apps say when they were opened: " + recentCell.getContentDescription());
                save(root, "app-drawer-sections-709.png");
                root.findViewWithTag("app-drawer-menu-button").performClick();
            });
            step(() -> {
                View menu = root.findViewWithTag(DrawerMenu.TAG);
                check(menu != null && "Medium".equals(rowValue(findText(menu, "Icon size")))
                        && "Two lines".equals(rowValue(findText(menu, AppDrawerActivity.NAMES_LABEL)))
                        && findTextStarting(menu, "Icon size:") == null && findTextStarting(menu, AppDrawerActivity.NAMES_LABEL + ":") == null
                        && findText(menu, "Show recent apps") != null
                        && findText(menu, "Clear recent apps") != null
                        && findText(menu, "Select apps") != null
                        && findTextStarting(menu, "Sort by") == null && findTextStarting(menu, "Layout") == null,
                        "715 Menu rows (Sort and Layout have their own buttons)");
                check(menu.findViewWithTag(DrawerMenu.TAG + "-group:Appearance") != null
                        && menu.findViewWithTag(DrawerMenu.TAG + "-group:Sections") != null
                        && menu.findViewWithTag(DrawerMenu.TAG + "-group:Manage") != null,
                        "715: the Menu is in three labelled groups");
                check(findText(menu, "Icon size").getCompoundDrawables()[0] != null
                        && findText(menu, "Select apps").getCompoundDrawables()[0] != null,
                        "715: Menu rows have icons");
                check(findText(menu, "Show recent apps").getTypeface() == null
                        || !findText(menu, "Show recent apps").getTypeface().isBold(),
                        "715: an option that is on keeps its weight");
                check(findText(menu, "Show recent apps").getCompoundDrawables()[2] instanceof DrawerMenu.SwitchMark mark
                        && mark.on && "Show recent apps, on".contentEquals(findText(menu, "Show recent apps").getContentDescription()),
                        "715: on/off rows show a switch, not a check mark");
                checkDropDown(root, "app-drawer-menu-button", "Menu");
                save(root, "app-drawer-menu-715.png");
                findText(menu, "Show recent apps").performClick();
                check(!DrawerPrefs.showRecent(drawer) && root.findViewWithTag("app-drawer-section:Recent") == null
                        && root.findViewWithTag(DrawerMenu.TAG) != null, "Show recent apps toggles, menu stays open");
                findText(root.findViewWithTag(DrawerMenu.TAG), "Show recent apps").performClick();
                check(DrawerPrefs.showRecent(drawer), "Show recent apps back on");
                findText(root.findViewWithTag(DrawerMenu.TAG), "Icon size").performClick();
                findText(root.findViewWithTag(DrawerMenu.TAG), "Large").performClick();
                check(DrawerPrefs.iconSize(drawer) == DrawerPrefs.ICON_LARGE
                        && "Large".equals(rowValue(findText(root.findViewWithTag(DrawerMenu.TAG), "Icon size")))
                        && "Icon size, Large".contentEquals(findText(root.findViewWithTag(DrawerMenu.TAG), "Icon size")
                        .getContentDescription()),
                        "Large icons saved, back on the View rows");
            });
            step(() -> {
                ViewGroup cell = root.findViewWithTag("app-drawer-cell:" + chrome);
                check(cell.getChildAt(0).getWidth() == PodUi.dp(drawer, 72), "Large icons are 72");
                drawer.closeNavigationMenus();
            });
            step(() -> {
                save(root, "app-drawer-large-709.png");
                root.findViewWithTag("app-drawer-menu-button").performClick();
                findText(root.findViewWithTag(DrawerMenu.TAG), AppDrawerActivity.NAMES_LABEL).performClick();
                TextView chosen = findText(root.findViewWithTag(DrawerMenu.TAG), "Two lines");
                check(chosen.getTypeface() != null && chosen.getTypeface().isBold(),
                        "715: the current choice in a list is bold");
                findText(root.findViewWithTag(DrawerMenu.TAG), "Hidden").performClick();
                drawer.closeNavigationMenus();
                // Sort is its own dropdown under its button.
                root.findViewWithTag("app-drawer-sort").performClick();
            });
            step(() -> {
                View sortMenu = root.findViewWithTag(DrawerMenu.TAG);
                TextView name = findText(sortMenu, "Name (A\u2013Z)");
                check(sortMenu != null && name != null && "Name (A\u2013Z), selected".contentEquals(name.getContentDescription())
                        && name.getTypeface() != null && name.getTypeface().isBold()
                        && findText(sortMenu, "Recently used") != null && findText(sortMenu, "Recently installed") != null,
                        "715: Sort dropdown: full names, the current one checked and bold");
                checkDropDown(root, "app-drawer-sort", "Sort dropdown");
                // The Sort dropdown is only as wide as "Recently installed" plus its check.
                View sortCard = root.findViewWithTag(DrawerMenu.TAG + "-card");
                check(root.findViewWithTag(DrawerMenu.TAG + "-subtitle").getVisibility() == View.GONE,
                        "717: the Sort menu has no package line");
                TextView longest = findText(sortMenu, "Recently installed");
                android.graphics.Paint bold = new android.graphics.Paint(longest.getPaint());
                bold.setTypeface(android.graphics.Typeface.create(longest.getTypeface(), android.graphics.Typeface.BOLD));
                float sortNeeded = bold.measureText("Recently installed") + longest.getCompoundPaddingLeft()
                        + longest.getCompoundPaddingRight() + PodUi.dp(drawer, 26);
                check(sortCard.getWidth() >= sortNeeded - 1
                        && sortCard.getWidth() <= sortNeeded + PodUi.dp(drawer, DrawerMenu.SLACK_DP + 2),
                        "716: Sort dropdown fits its longest row (" + sortCard.getWidth() + " for " + sortNeeded + ")");
                save(root, "app-drawer-sort-715.png");
                findText(sortMenu, "Recently used").performClick();
                check(root.findViewWithTag(DrawerMenu.TAG) == null && DrawerPrefs.sort(drawer) == DrawerPrefs.SORT_RECENT
                        && ((TextView) root.findViewWithTag("app-drawer-sort-label")).getText().toString().endsWith("Last used"),
                        "715: picking an order closes the dropdown and the button shows it");
            });
            step(() -> {
                ViewGroup cell = root.findViewWithTag("app-drawer-cell:" + chrome);
                check(cell.getChildAt(1).getVisibility() == View.GONE, "Hidden names");
                // Hidden hides folder tile names too.
                java.util.List<View> folderCells = new java.util.ArrayList<>();
                java.util.ArrayDeque<View> todo = new java.util.ArrayDeque<>(java.util.List.of(root));
                while (!todo.isEmpty()) {
                    View v = todo.poll();
                    Object tag = v.getTag();
                    if (tag instanceof String s2 && (s2.startsWith("app-drawer-folder:") || s2.startsWith("app-drawer-smart:"))
                            && v instanceof ViewGroup) folderCells.add(v);
                    if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) todo.add(g.getChildAt(i));
                }
                boolean folderNamesHidden = true;
                for (View f : folderCells) {
                    ViewGroup g = (ViewGroup) f;
                    for (int i = 0; i < g.getChildCount(); i++)
                        if (g.getChildAt(i) instanceof TextView t2 && t2.getVisibility() == View.VISIBLE
                                && t2.getText().length() > 0) folderNamesHidden = false;
                }
                check(folderNamesHidden, "745: Hidden hides folder names under their tiles too (" + folderCells.size() + " folders)");
                check(root.findViewWithTag("app-drawer-letters").getVisibility() == View.VISIBLE,
                        "The A-Z rail also shows outside Name order (it filters, so order does not matter)");
                View label = root.findViewWithTag("app-drawer-section:All apps");
                ViewGroup grid = root.findViewWithTag("app-drawer-grid");
                ViewGroup firstRow = (ViewGroup) grid.getChildAt(grid.indexOfChild(label) + 1);
                check(("app-drawer-cell:" + chrome).equals(firstRow.getChildAt(0).getTag()),
                        "Recently used puts the last opened app first");
                // Back to the defaults through the Sort button and the Menu.
                root.findViewWithTag("app-drawer-sort").performClick();
                findText(root.findViewWithTag(DrawerMenu.TAG), "Name (A\u2013Z)").performClick();
                root.findViewWithTag("app-drawer-menu-button").performClick();
                check("Large".equals(rowValue(findText(root.findViewWithTag(DrawerMenu.TAG), "Icon size")))
                        && "Hidden".equals(rowValue(findText(root.findViewWithTag(DrawerMenu.TAG), AppDrawerActivity.NAMES_LABEL))),
                        "720: Icon size and App names show their current choice at the end");
                findText(root.findViewWithTag(DrawerMenu.TAG), "Icon size").performClick();
                findText(root.findViewWithTag(DrawerMenu.TAG), "Medium").performClick();
                findText(root.findViewWithTag(DrawerMenu.TAG), AppDrawerActivity.NAMES_LABEL).performClick();
                findText(root.findViewWithTag(DrawerMenu.TAG), "Two lines").performClick();
                check(DrawerPrefs.sort(drawer) == 0 && DrawerPrefs.iconSize(drawer) == 1
                        && DrawerPrefs.labels(drawer) == 0, "View choices back to defaults");
                check(drawer.closeNavigationMenus() && root.findViewWithTag(DrawerMenu.TAG) == null, "Back closes the Menu");
                check(!root.findViewWithTag("app-drawer-menu-button").isSelected(), "Menu button highlight ends with the menu");
            });
            step(() -> {
                // Hide and show again.
                root.findViewWithTag("app-drawer-cell:" + chrome).performLongClick();
                findText(root.findViewWithTag(DrawerMenu.TAG), "Hide app").performClick();
                check(DrawerPrefs.hidden(drawer).contains(chrome)
                        && root.findViewWithTag("app-drawer-cell:" + chrome) == null
                        && root.findViewWithTag("app-drawer-favorite:" + chrome) == null
                        && root.findViewWithTag("app-drawer-recent:" + chrome) == null,
                        "A hidden app leaves the grid, favorites and recent");
                EditText search = root.findViewWithTag("app-drawer-search");
                search.setText("chr");
                check(root.findViewWithTag("app-drawer-cell:" + chrome) == null, "Search skips hidden apps");
                search.setText("");
                root.findViewWithTag("app-drawer-menu-button").performClick();
                findText(root.findViewWithTag(DrawerMenu.TAG), "Hidden apps (1)...").performClick();
                TextView showRow = findText(root.findViewWithTag(DrawerMenu.TAG), "Show Chrome");
                check(showRow.getCompoundDrawables()[0] != null && showRow.getCompoundDrawables()[0].getBounds().width()
                        == PodUi.dp(drawer, DrawerMenu.APP_ICON_DP), "725: the Hidden apps list shows each app's icon");
                showRow.performClick();
                check(DrawerPrefs.hidden(drawer).isEmpty() && root.findViewWithTag("app-drawer-cell:" + chrome) != null,
                        "Show brings it back");
                drawer.closeNavigationMenus();
                // Drawer-only names: shown, sorted and searchable; the real name still matches.
                java.util.Map<String, String> names = new java.util.HashMap<>();
                names.put(chrome, "Web");
                DrawerPrefs.saveNames(drawer, names);
                drawer.reloadFolders();
                ViewGroup grid = root.findViewWithTag("app-drawer-grid");
                check(hasCell(grid, "Web") && !hasCell(grid, "Chrome"), "Renamed app shows its drawer name");
                search.setText("chr");
                check(hasCell(grid, "Web"), "Search still finds it by its real name");
                search.setText("web");
                check(hasCell(grid, "Web"), "Search finds it by its drawer name");
                search.setText("");
                DrawerPrefs.saveNames(drawer, new java.util.HashMap<>());
                drawer.reloadFolders();
            });
            String[] folderId = {null};
            step(() -> {
                // Selection mode: pick two apps, move them into a folder.
                java.util.List<DrawerFolders.Folder> seeded = DrawerFolders.create(new ArrayList<>(), "Picked", null);
                folderId[0] = seeded.get(0).id();
                DrawerFolders.save(drawer, seeded);
                drawer.reloadFolders();
                root.findViewWithTag("app-drawer-menu-button").performClick();
                findText(root.findViewWithTag(DrawerMenu.TAG), "Select apps").performClick();
            });
            step(() -> {
                View bar = root.findViewWithTag("app-drawer-selection");
                TextView count = root.findViewWithTag("app-drawer-selection-count");
                check(bar.getVisibility() == View.VISIBLE && "Tap apps to select them".contentEquals(count.getText())
                        && root.findViewWithTag("app-drawer-folder:" + folderId[0]) == null
                        && root.findViewWithTag("app-drawer-section:Favorites") == null
                        && !root.findViewWithTag("app-drawer-selection-move").isEnabled(),
                        "Selection mode: bar, no folders or sections, actions off until something is picked");
                check(root.findViewWithTag("app-drawer-letters").getVisibility() == View.VISIBLE,
                        "A-Z rail stays while selecting");
                // One compact row, no card, right under the search box; icon actions.
                View searchRow = (View) root.findViewWithTag("app-drawer-search").getParent();
                int[] barAt = new int[2], searchAt = new int[2];
                bar.getLocationInWindow(barAt);
                searchRow.getLocationInWindow(searchAt);
                check(bar.getBackground() == null && ((android.widget.LinearLayout) bar).getOrientation()
                        == android.widget.LinearLayout.HORIZONTAL && bar.getHeight() <= PodUi.dp(drawer, 44) + 1
                        && root.findViewWithTag("app-drawer-tab-row").getVisibility() == View.GONE
                        && root.findViewWithTag("app-drawer-hint").getVisibility() == View.GONE
                        && barAt[1] - (searchAt[1] + searchRow.getHeight()) <= PodUi.dp(drawer, 16),
                        "720: the selection bar is one plain row right under the search box ("
                        + (barAt[1] - searchAt[1] - searchRow.getHeight()) + " px gap)");
                boolean icons = true;
                for (String[] action : new String[][]{{"move", "Move to folder"}, {"favorite", "Add to favorites"},
                        {"hide", "Hide"}, {"done", "Stop selecting"}}) {
                    View button = root.findViewWithTag("app-drawer-selection-" + action[0]);
                    icons &= button instanceof android.widget.ImageView image && action[1].contentEquals(button.getTooltipText())
                            && action[1].contentEquals(button.getContentDescription())
                            && button.getWidth() >= PodUi.dp(drawer, 44) - 1
                            && image.getImageTintList().getColorForState(new int[]{android.R.attr.state_enabled,
                                    android.R.attr.state_hovered}, 0) == PodUi.CYAN;
                }
                check(icons, "720: the bar's actions are icon buttons with tooltips, cyan on hover");
                root.findViewWithTag("app-drawer-cell:" + chrome).performClick();
            });
            step(() -> root.findViewWithTag("app-drawer-cell:" + settings).performClick());
            step(() -> {
                check("2 apps selected".contentEquals(((TextView) root.findViewWithTag("app-drawer-selection-count")).getText())
                        && root.findViewWithTag("app-drawer-cell:" + chrome).isActivated()
                        && root.findViewWithTag("app-drawer-selection-move").isEnabled(), "Two apps picked");
                save(root, "app-drawer-selection-720.png");
                root.findViewWithTag("app-drawer-selection-move").performClick();
            });
            step(() -> {
                View menu = root.findViewWithTag(DrawerMenu.TAG);
                check(menu != null && findText(menu, "Picked") != null && findText(menu, "New folder...") != null,
                        "Move to folder lists folders and New folder");
                checkDropDown(root, "app-drawer-selection-move", "Selection Move to folder menu");
                findText(menu, "Picked").performClick();
                java.util.List<String> inside = DrawerFolders.load(drawer).get(0).packages();
                check(inside.contains(chrome) && inside.contains(settings), "Both apps moved");
                check(root.findViewWithTag("app-drawer-selection").getVisibility() == View.GONE,
                        "Selection ends after the action");
                check(findText(root, "Moved 2 apps to Picked") != null, "Move is confirmed");
                // Back leaves selection mode.
                root.findViewWithTag("app-drawer-menu-button").performClick();
                findText(root.findViewWithTag(DrawerMenu.TAG), "Select apps").performClick();
                check(drawer.closeNavigationMenus()
                        && root.findViewWithTag("app-drawer-selection").getVisibility() == View.GONE,
                        "Back leaves selection mode");
                DrawerFolders.save(drawer, new ArrayList<>());
                drawer.reloadFolders();
            });
            step(() -> {
                // App window settings: opens the page searched for this app.
                root.findViewWithTag("app-drawer-cell:" + chrome).performLongClick();
                findText(root.findViewWithTag(DrawerMenu.TAG), "App window settings...").performClick();
                View menu = root.findViewWithTag(DrawerMenu.TAG);
                check(findText(menu, "Window shape") != null && findText(menu, "AI 3D") != null
                        && findText(menu, "Window position (multi-window)") != null, "Per-app settings rows");
            });
            ActivityMonitor monitor = addMonitor(WindowLayoutAppsActivity.class.getName(), null, false);
            step(() -> findText(root.findViewWithTag(DrawerMenu.TAG), "Window shape").performClick());
            Activity page = waitForMonitorWithTimeout(monitor, 5000);
            removeMonitor(monitor);
            check(page != null, "Window shape page opens");
            try {
                waitForIdleSync();
                step(() -> {
                    EditText pageSearch = findSearch(page.getWindow().getDecorView());
                    check(pageSearch != null && "Chrome".contentEquals(pageSearch.getText()),
                            "Window shape page opens searched for the app: "
                                    + (pageSearch == null ? null : pageSearch.getText()));
                });
            } finally {
                runOnMainSync(page::finish);
            }
        } finally {
            runOnMainSync(() -> {
                DrawerFolders.save(drawer, savedFolders);
                drawer.reloadFolders();
            });
        }
    }

    private interface Step { void run() throws Throwable; }

    /** One check on the main thread, after pending layout and posts have run. */
    /** Polls {@code condition} on the main thread for up to three seconds. */
    private boolean waitUntil(java.util.function.BooleanSupplier condition) throws InterruptedException {
        for (int attempt = 0; attempt < 30; attempt++) {
            waitForIdleSync();
            boolean[] met = {false};
            runOnMainSync(() -> met[0] = condition.getAsBoolean());
            if (met[0]) return true;
            Thread.sleep(100);
        }
        return false;
    }

    private void step(Step step) throws Throwable {
        waitForIdleSync();
        Throwable[] failure = {null};
        runOnMainSync(() -> {
            try { step.run(); } catch (Throwable error) { failure[0] = error; }
        });
        if (failure[0] != null) throw failure[0];
    }

    /** List rows show each app's size (its package files) in small gray text right
     *  before the ⋮; Menu > Show app size turns it off and on; the grid menu has no such
     *  switch. */
    private void listSizeChecks(AppDrawerActivity drawer, View root, String pkg) throws Throwable {
        check(waitUntil(() -> {
            View label = root.findViewWithTag(AppDrawerActivity.SIZE_TAG + pkg);
            return label instanceof TextView text && text.getVisibility() == View.VISIBLE && text.length() > 0;
        }), "717: the app size appears once the sizes are read");
        step(() -> {
            android.content.pm.ApplicationInfo info = drawer.getPackageManager().getApplicationInfo(pkg, 0);
            long bytes = new File(info.sourceDir).length();
            if (info.splitSourceDirs != null) for (String split : info.splitSourceDirs) bytes += new File(split).length();
            ViewGroup row = root.findViewWithTag("app-drawer-cell:" + pkg);
            TextView size = row.findViewWithTag(AppDrawerActivity.SIZE_TAG + pkg);
            View more = row.findViewWithTag("app-drawer-more:" + pkg);
            View name = row.findViewWithTag("app-drawer-row-name");
            check(size.getText().toString().equals(android.text.format.Formatter.formatShortFileSize(drawer, bytes)),
                    "717: the size is the app's package files (" + size.getText() + ")");
            check(row.indexOfChild(size) == row.indexOfChild(more) - 1 && size.getRight() <= more.getLeft()
                    && more.getLeft() - size.getRight() <= PodUi.dp(drawer, 6),
                    "717: the size sits right before the ⋮");
            int[] nameAt = new int[2], sizeAt = new int[2];
            name.getLocationInWindow(nameAt);
            size.getLocationInWindow(sizeAt);
            check(nameAt[0] + name.getWidth() <= sizeAt[0] && name.getHeight() > 0 && size.getLineCount() == 1,
                    "717: the name and the size don't overlap and the size is one line");
            check(Math.abs(size.getTextSize() - PodUi.dp(drawer, 12) * 1f) <= PodUi.dp(drawer, 1)
                    && size.getCurrentTextColor() == PodUi.SECONDARY, "717: the size is small and gray");
            // Folder rows show no size.
            DrawerPrefs.setSmartFolders(drawer, true);
            drawer.reloadFolders();
        });
        step(() -> {
            View folderRow = root.findViewWithTag("app-drawer-smart:" + DrawerSmartFolders.Kind.TOOLS.id);
            check(folderRow != null && !hasSizeLabel(folderRow), "717: folder rows show no size");
            DrawerPrefs.setSmartFolders(drawer, false);
            drawer.reloadFolders();
            root.findViewWithTag("app-drawer-menu-button").performClick();
            TextView option = findText(root.findViewWithTag(DrawerMenu.TAG), "Show app size");
            check(option != null, "717: the list's Menu offers Show app size");
            option.performClick();
        });
        step(() -> {
            check(!DrawerPrefs.showSize(drawer) && root.findViewWithTag(AppDrawerActivity.SIZE_TAG + pkg) == null,
                    "717: Show app size off removes the sizes and is saved");
            findText(root.findViewWithTag(DrawerMenu.TAG), "Show app size").performClick();
            drawer.closeNavigationMenus();
        });
        check(waitUntil(() -> root.findViewWithTag(AppDrawerActivity.SIZE_TAG + pkg) instanceof TextView text
                && text.length() > 0 && DrawerPrefs.showSize(drawer)), "717: Show app size on brings them back");
        step(() -> save(root.findViewWithTag("app-drawer-cell:" + pkg), "app-drawer-row-size-717.png"));
    }

    private static boolean hasSizeLabel(View view) {
        if (view.getTag() != null && view.getTag().toString().startsWith(AppDrawerActivity.SIZE_TAG)) return true;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++)
            if (hasSizeLabel(group.getChildAt(i))) return true;
        return false;
    }

    /** An app's menu shows its package name in small gray text under its name, on one
     *  line, inside the card; the drop-down menus (Sort, Menu) have none. */
    private void packageLineChecks(AppDrawerActivity drawer, View root, String pkg, String view) {
        View card = root.findViewWithTag(DrawerMenu.TAG + "-card");
        TextView line = root.findViewWithTag(DrawerMenu.TAG + "-subtitle");
        TextView title = (TextView) ((ViewGroup) line.getParent()).getChildAt(0);
        check(line.getVisibility() == View.VISIBLE && pkg.contentEquals(line.getText()),
                "717: the app menu shows the package name (" + view + ": " + line.getText() + ")");
        int[] lineAt = new int[2], titleAt = new int[2], cardAt = new int[2];
        line.getLocationInWindow(lineAt);
        title.getLocationInWindow(titleAt);
        card.getLocationInWindow(cardAt);
        check(lineAt[1] >= titleAt[1] + title.getHeight() - 1 && lineAt[0] == titleAt[0]
                && line.getLineCount() == 1 && line.getCurrentTextColor() == PodUi.SECONDARY
                && line.getTextSize() < title.getTextSize(),
                "717: the package line sits under the name, lined up, one line, smaller and gray (" + view + ")");
        check(lineAt[0] + line.getWidth() <= cardAt[0] + card.getWidth()
                && line.getLayout() != null && line.getLayout().getEllipsisCount(0) == 0,
                "717: the package name fits the menu in full (" + view + ")");
    }

    /** Menu, Smart folders lists the folders with square boxes (the top "Show smart
     *  folders" stays a switch) under one Select all box: ticked when all show, empty when none,
     *  a dash when some. Lines only between groups. Ticking a box further down keeps the list
     *  where it was. No row is cut short by the scroll rail. Each step runs after the menu has
     *  laid out, so renders and scroll checks see the real screen. */
    private void smartSelectAllChecks(AppDrawerActivity drawer, View root) throws Throwable {
        DrawerSmartFolders.Kind[] kinds = DrawerSmartFolders.Kind.values();
        // The folder at the bottom of the menu's list (A-Z, after Recently installed).
        DrawerSmartFolders.Kind lowest = DrawerSmartFolders.categories().get(DrawerSmartFolders.categories().size() - 1);
        int[] fixedAt = new int[2];
        check(waitUntil(() -> {
            View menu = root.findViewWithTag(DrawerMenu.TAG);
            TextView master = findText(menu, "Show smart folders"), recent = findText(menu, DrawerSmartFolders.Kind.RECENT.title);
            return master.getLayout() != null && master.getLayout().getEllipsisCount(0) == 0
                    && recent.getLayout() != null && recent.getLayout().getEllipsisCount(0) == 0;
        }), "719: no smart folder row is cut short, even with the scroll rail showing");
        step(() -> {
            View menu = root.findViewWithTag(DrawerMenu.TAG);
            TextView master = findText(menu, "Show smart folders"), all = findText(menu, "Select all"),
                    first = findText(menu, kinds[0].title), second = findText(menu, kinds[1].title),
                    back = findText(menu, "\u2039 Back");
            ViewGroup list = (ViewGroup) all.getParent();
            check(findText(menu, "Clear all") == null, "719: one Select all box, no separate Clear all");
            check(master.getCompoundDrawables()[2] instanceof DrawerMenu.SwitchMark,
                    "719: Show smart folders stays a switch");
            ViewGroup folders = (ViewGroup) first.getParent(), fixedBack = (ViewGroup) back.getParent();
            check(list.indexOfChild(master) < list.indexOfChild(all)
                    && (DrawerMenu.TAG + "-top").equals(list.getTag())
                    && (DrawerMenu.TAG + "-bottom").equals(fixedBack.getTag())
                    && folders.getParent() instanceof android.widget.ScrollView
                    && !(list.getParent() instanceof android.widget.ScrollView),
                    "719: the switch and Select all are fixed above the scrolling folder list, Back below it");
            java.util.List<DrawerSmartFolders.Kind> categories = DrawerSmartFolders.categories();
            boolean abc = true;
            for (int i = 1; i < categories.size(); i++)
                abc &= folders.indexOfChild(findText(menu, categories.get(i - 1).title))
                        < folders.indexOfChild(findText(menu, categories.get(i).title));
            check(abc && lineBefore(findText(menu, categories.get(0).title))
                    && folders.indexOfChild(findText(menu, categories.get(0).title)) == 2,
                    "719: Recently installed first with a line under it, then the folders A-Z");
            check(lineBefore(all) && lineBefore(back) && !lineBefore(second) && lineBefore(master)
                    && (DrawerMenu.TAG + "-line").equals(list.getChildAt(list.getChildCount() - 1).getTag())
                    && folders.indexOfChild(first) == 0,
                    "719: lines only between groups (title, switch, Select all, folders, Back)");
            boolean boxes = true;
            for (DrawerSmartFolders.Kind kind : kinds) {
                TextView row = findText(menu, kind.title);
                boxes &= row != null && row.getCompoundDrawables()[2] instanceof DrawerMenu.BoxMark box && box.checked
                        && (kind.title + ", checked").contentEquals(row.getContentDescription());
            }
            check(boxes, "719: every smart folder has a filled, checked box while all show");
            check(all.getCompoundDrawables()[2] instanceof DrawerMenu.BoxMark box && box.checked && !box.some
                    && "Select all, checked".contentEquals(all.getContentDescription()),
                    "719: Select all is ticked while every folder shows");
            // Ticked = white box with a dark check; some = white box with a dark dash; empty = outline.
            DrawerMenu.BoxMark on = new DrawerMenu.BoxMark(36, 4, true), off = new DrawerMenu.BoxMark(36, 4, false),
                    some = new DrawerMenu.BoxMark(36, 4, false, true);
            Bitmap pixels = Bitmap.createBitmap(36, 108, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(pixels);
            on.setBounds(0, 0, 36, 36);
            on.draw(canvas);
            off.setBounds(0, 36, 36, 72);
            off.draw(canvas);
            some.setBounds(0, 72, 36, 108);
            some.draw(canvas);
            int fill = pixels.getPixel(30, 6), tick = pixels.getPixel(15, 25), edge = pixels.getPixel(1, 54),
                    hollow = pixels.getPixel(18, 54), dash = pixels.getPixel(18, 90), dashFill = pixels.getPixel(18, 80);
            pixels.recycle();
            check(fill == PodUi.TEXT && luma(tick) < 40 && luma(edge) > 100 && android.graphics.Color.alpha(hollow) == 0
                    && luma(dash) < 40 && dashFill == PodUi.TEXT,
                    "719: checked = white box with a dark check, some = dark dash, unchecked = empty outline ("
                    + Integer.toHexString(fill) + " " + Integer.toHexString(tick) + " " + Integer.toHexString(edge)
                    + " " + Integer.toHexString(hollow) + " " + Integer.toHexString(dash) + ")");
            check(menu.isShown() && all.getHeight() > 0, "719: the menu is on screen");
            if (folders.getHeight() > ((View) folders.getParent()).getHeight()) {
                int[] allAt = new int[2], firstAt = new int[2];
                all.getLocationOnScreen(allAt);
                first.getLocationOnScreen(firstAt);
                check(Math.abs(allAt[0] + all.getWidth() - firstAt[0] - first.getWidth()) <= 2,
                        "719: with the scroll rail showing, Select all's box lines up with the folder boxes");
            }
            save(root, "app-drawer-smart-menu-719.png");
            all.performClick();
        });
        step(() -> {
            View menu = root.findViewWithTag(DrawerMenu.TAG);
            check(DrawerPrefs.smartHidden(drawer).size() == kinds.length
                    && root.findViewWithTag("app-drawer-smart:home") == null && menu != null,
                    "719: unticking Select all hides every smart folder, saves it and keeps the menu open");
            TextView home = findText(menu, "Smart home"), all = findText(menu, "Select all");
            check(home.getCompoundDrawables()[2] instanceof DrawerMenu.BoxMark box && !box.checked
                    && "Smart home, not checked".contentEquals(home.getContentDescription())
                    && "Select all, not checked".contentEquals(all.getContentDescription()),
                    "719: after that every box is empty, Select all too");
            save(root, "app-drawer-smart-menu-cleared-719.png");
            home.performClick();
        });
        step(() -> {
            View menu = root.findViewWithTag(DrawerMenu.TAG);
            TextView all = findText(menu, "Select all");
            check(!DrawerPrefs.smartHidden(drawer).contains("home") && root.findViewWithTag("app-drawer-smart:home") != null
                    && all.getCompoundDrawables()[2] instanceof DrawerMenu.BoxMark box && box.some
                    && "Select all, partly checked".contentEquals(all.getContentDescription()),
                    "719: with only some folders ticked, Select all shows a dash");
            save(root, "app-drawer-smart-menu-some-719.png");
            all.performClick();
        });
        step(() -> {
            View menu = root.findViewWithTag(DrawerMenu.TAG);
            check(DrawerPrefs.smartHidden(drawer).isEmpty() && "Select all, checked".contentEquals(
                    findText(menu, "Select all").getContentDescription()),
                    "719: Select all with a dash shows every smart folder");
            // Scroll the list to its end (when it is long enough to scroll).
            View rows = (View) findText(menu, kinds[0].title).getParent();
            android.widget.ScrollView scroll = (android.widget.ScrollView) rows.getParent();
            int room = rows.getHeight() - scroll.getHeight();
            findText(menu, "Select all").getLocationOnScreen(fixedAt);
            if (room > 0) scroll.scrollTo(0, room);
        });
        int[] scrolled = {-1};
        step(() -> {
            View menu = root.findViewWithTag(DrawerMenu.TAG);
            android.widget.ScrollView scroll = (android.widget.ScrollView) ((View) findText(menu, kinds[0].title).getParent()).getParent();
            if (scroll.getScrollY() <= 0) return;
            int[] now = new int[2];
            findText(menu, "Select all").getLocationOnScreen(now);
            check(now[1] == fixedAt[1] && findText(menu, "\u2039 Back").isShown(),
                    "719: scrolling the folders leaves Select all and Back where they are");
            save(root, "app-drawer-smart-menu-scrolled-719.png");
            scrolled[0] = scroll.getScrollY();
            findText(menu, lowest.title).performClick();
        });
        step(() -> {
            View menu = root.findViewWithTag(DrawerMenu.TAG);
            android.widget.ScrollView scroll = (android.widget.ScrollView) ((View) findText(menu, kinds[0].title).getParent()).getParent();
            if (scrolled[0] > 0) {
                check(scroll.getScrollY() == scrolled[0] && DrawerPrefs.smartHidden(drawer).size() == 1,
                        "719: ticking a box lower down keeps the list where it was (" + scroll.getScrollY()
                        + " vs " + scrolled[0] + ")");
                findText(menu, lowest.title).performClick();
            }
            android.util.Log.i("INAIRHoverCheck", "719 smart list scrolled=" + scrolled[0]);
        });
        step(() -> check(DrawerPrefs.smartHidden(drawer).isEmpty(), "719: back to every smart folder shown"));
    }

    /** The color of the dot a STATUS row draws at its end (0 when it has none); the drawable
     *  is drawn where it already sits, its bounds untouched. */
    private static int smartStatus(TextView row) {
        if (!(row.getCompoundDrawables()[2] instanceof DrawerMenu.StatusMark mark)) return 0;
        android.graphics.Rect bounds = mark.copyBounds();
        Bitmap pixels = Bitmap.createBitmap(Math.max(1, bounds.right), Math.max(1, bounds.bottom), Bitmap.Config.ARGB_8888);
        mark.draw(new Canvas(pixels));
        int color = pixels.getPixel(bounds.left + PodUi.dp(row.getContext(), 4), bounds.centerY());
        pixels.recycle();
        return color;
    }

    /** The Favorites tab (All | Favorites | Apps | Folders) shows while there are favorites,
     *  lists only them in your order, is saved as the opening tab, and goes away (back to All)
     *  with the last favorite. */
    private void favoritesTabChecks(AppDrawerActivity drawer, View root, String first, String second) throws Throwable {
        java.util.List<String> before = new ArrayList<>(DrawerPrefs.favorites(drawer));
        step(() -> {
            drawer.closeNavigationMenus();
            DrawerPrefs.saveFavorites(drawer, new ArrayList<>());
            drawer.reloadFolders();
            check(root.findViewWithTag("app-drawer-tab-favorites").getVisibility() == View.GONE,
                    "722: no Favorites tab without favorites");
            DrawerPrefs.saveFavorites(drawer, new ArrayList<>(java.util.List.of(second, first)));
            drawer.reloadFolders();
        });
        step(() -> {
            ViewGroup tabsView = root.findViewWithTag("app-drawer-tabs");
            View all = root.findViewWithTag("app-drawer-tab-all"), favs = root.findViewWithTag("app-drawer-tab-favorites"),
                    appsTab = root.findViewWithTag("app-drawer-tab-apps");
            check(favs.getVisibility() == View.VISIBLE && tabsView.indexOfChild(all) < tabsView.indexOfChild(favs)
                    && tabsView.indexOfChild(favs) < tabsView.indexOfChild(appsTab),
                    "722: All | Favorites | Apps | Folders");
            favs.performClick();
        });
        step(() -> {
            // Favorites cells carry the favorites tag (their menu offers Move left / right).
            boolean only = root.findViewWithTag("app-drawer-favorite:" + first) != null
                    && root.findViewWithTag("app-drawer-favorite:" + second) != null;
            for (LauncherAppPicker.App app : drawer.appsForTest()) {
                only &= root.findViewWithTag("app-drawer-cell:" + app.packageName()) == null;
                if (!app.packageName().equals(first) && !app.packageName().equals(second))
                    only &= root.findViewWithTag("app-drawer-favorite:" + app.packageName()) == null;
            }
            View a = root.findViewWithTag("app-drawer-favorite:" + second), b = root.findViewWithTag("app-drawer-favorite:" + first);
            int[] at = new int[2], bt = new int[2];
            a.getLocationInWindow(at);
            b.getLocationInWindow(bt);
            check(only && "2 favorites".contentEquals(((TextView) root.findViewWithTag("app-drawer-count")).getText())
                    && DrawerPrefs.content(drawer) == DrawerPrefs.CONTENT_FAVORITES
                    && root.findViewWithTag("app-drawer-tab-favorites").isSelected()
                    && (at[1] < bt[1] || (at[1] == bt[1] && at[0] < bt[0])),
                    "722: Favorites lists only the favorites, in your order, and is saved");
            save(root, "app-drawer-favorites-tab-722.png");
            // Selecting from Favorites stays in Favorites.
            root.findViewWithTag("app-drawer-favorite:" + first).performLongClick();
            findText(root.findViewWithTag(DrawerMenu.TAG), "Select app").performClick();
        });
        step(() -> {
            boolean onlyFavorites = root.findViewWithTag("app-drawer-favorite:" + first) != null
                    && root.findViewWithTag("app-drawer-favorite:" + second) != null;
            for (LauncherAppPicker.App app : drawer.appsForTest())
                if (!app.packageName().equals(first) && !app.packageName().equals(second))
                    onlyFavorites &= root.findViewWithTag("app-drawer-favorite:" + app.packageName()) == null
                            && root.findViewWithTag("app-drawer-cell:" + app.packageName()) == null;
            android.widget.ImageView star = root.findViewWithTag("app-drawer-selection-favorite");
            check(onlyFavorites && DrawerPrefs.content(drawer) == DrawerPrefs.CONTENT_FAVORITES
                    && root.findViewWithTag("app-drawer-selection").getVisibility() == View.VISIBLE,
                    "732: selecting from Favorites shows only the favorite apps");
            check("Remove from favorites".contentEquals(star.getTooltipText())
                    && "Remove from favorites".contentEquals(star.getContentDescription()),
                    "732: in Favorites the star removes from favorites");
            TextView all = root.findViewWithTag("app-drawer-select-all");
            check("All".contentEquals(all.getText()), "Favorites selection shows the All label");
            all.performClick();
        });
        step(() -> {
            check("2 apps selected".contentEquals(((TextView) root.findViewWithTag("app-drawer-selection-count")).getText()),
                    "732: Select all picks just the favorites shown");
            save(root, "app-drawer-favorites-select-732.png");
            // Removing both favorites: selection ends and, with no favorites left, back to All.
            root.findViewWithTag("app-drawer-selection-favorite").performClick();
        });
        step(() -> {
            check(DrawerPrefs.favorites(drawer).isEmpty()
                    && root.findViewWithTag("app-drawer-selection").getVisibility() == View.GONE,
                    "732: the star removed the selected favorites and selection ended");
            root.findViewWithTag("app-drawer-tab-all").performClick();
            root.findViewWithTag("app-drawer-cell:" + first).performLongClick();
            findText(root.findViewWithTag(DrawerMenu.TAG), "Select app").performClick();
        });
        step(() -> {
            android.widget.ImageView star = root.findViewWithTag("app-drawer-selection-favorite");
            check("Add to favorites".contentEquals(star.getTooltipText())
                    && root.findViewWithTag("app-drawer-cell:" + second) != null,
                    "732: elsewhere selection covers every app and the star adds favorites");
            root.findViewWithTag("app-drawer-selection-done").performClick();
        });
        step(() -> {
            check(root.findViewWithTag("app-drawer-tab-favorites").getVisibility() == View.GONE
                    && DrawerPrefs.content(drawer) == DrawerPrefs.CONTENT_ALL
                    && root.findViewWithTag("app-drawer-tab-all").isSelected(),
                    "722: removing the last favorite goes back to All");
            DrawerPrefs.saveFavorites(drawer, before);
            drawer.reloadFolders();
            root.findViewWithTag("app-drawer-menu-button").performClick();
        });
        step(() -> findText(root.findViewWithTag(DrawerMenu.TAG), "Smart folders").performClick());
    }

    /** The Hidden tab shows only while apps are hidden, lists just those apps, is never
     *  saved as the opening tab, offers Unhide app, and goes away with the last hidden app. */
    private void hiddenTabChecks(AppDrawerActivity drawer, View root, String first, String second) throws Throwable {
        int saved = DrawerPrefs.content(drawer);
        step(() -> {
            // Runs between the Smart folders menu checks: put that menu away, reopen it at the end.
            drawer.closeNavigationMenus();
            DrawerPrefs.saveHidden(drawer, new java.util.LinkedHashSet<>());
            drawer.reloadFolders();
            check(root.findViewWithTag("app-drawer-tab-hidden").getVisibility() == View.GONE,
                    "720: no Hidden tab while no app is hidden");
            DrawerPrefs.saveHidden(drawer, new java.util.LinkedHashSet<>(java.util.List.of(first, second)));
            drawer.reloadFolders();
        });
        step(() -> {
            View tab = root.findViewWithTag("app-drawer-tab-hidden");
            check(tab.getVisibility() == View.VISIBLE && "Hidden".contentEquals(((TextView) tab).getText())
                    && root.findViewWithTag("app-drawer-cell:" + first) == null,
                    "720: hidden apps leave All, and a Hidden tab appears");
            // Hidden is set apart: eye-off icon before the word, dimmer gray at rest, same line before it.
            TextView hidden = (TextView) tab, apps = root.findViewWithTag("app-drawer-tab-apps");
            android.graphics.drawable.Drawable icon = hidden.getCompoundDrawablesRelative()[0];
            ViewGroup row = (ViewGroup) hidden.getParent();
            View lineBefore = row.getChildAt(row.indexOfChild(hidden) - 1);
            View lineBeforeApps = row.getChildAt(row.indexOfChild(apps) - 1);
            check(icon != null && icon.getBounds().width() == PodUi.dp(drawer, DrawerTabs.APART_ICON_DP)
                    && hidden.getCompoundDrawablePadding() == PodUi.dp(drawer, DrawerTabs.APART_ICON_GAP_DP)
                    && !hidden.isSelected() && !hidden.isHovered()
                    && hidden.getCurrentTextColor() == DrawerTabs.APART_REST
                    && apps.getTextColors().getDefaultColor() == PodUi.SECONDARY
                    && hidden.getCompoundDrawableTintList() != null
                    && hidden.getCompoundDrawableTintList().getDefaultColor() == DrawerTabs.APART_REST
                    && luminance(DrawerTabs.APART_REST) < luminance(PodUi.SECONDARY)
                    && lineBefore.getBackground() instanceof android.graphics.drawable.ColorDrawable before
                    && lineBeforeApps.getBackground() instanceof android.graphics.drawable.ColorDrawable other
                    && before.getColor() == other.getColor() && lineBefore.getVisibility() == View.VISIBLE,
                    "723: the Hidden tab has an eye-off icon and a dimmer gray; the line before it is unchanged");
            check(hidden.getLeft() >= lineBefore.getRight() && hidden.getRight() <= row.getWidth()
                    && hidden.getWidth() >= hidden.getCompoundPaddingLeft() + hidden.getCompoundPaddingRight()
                    + (int) hidden.getPaint().measureText("Hidden"),
                    "723: the icon and word fit in the Hidden tab");
            save(root, "app-drawer-hidden-tab-rest-723.png");
            tab.performClick();
        });
        step(() -> {
            TextView count = root.findViewWithTag("app-drawer-count");
            boolean onlyHidden = root.findViewWithTag("app-drawer-cell:" + first) != null
                    && root.findViewWithTag("app-drawer-cell:" + second) != null;
            for (LauncherAppPicker.App app : drawer.appsForTest())
                if (!app.packageName().equals(first) && !app.packageName().equals(second))
                    onlyHidden &= root.findViewWithTag("app-drawer-cell:" + app.packageName()) == null;
            check(onlyHidden && "2 hidden apps".contentEquals(count.getText()) && DrawerPrefs.content(drawer) == saved
                    && root.findViewWithTag("app-drawer-tab-hidden").isSelected(),
                    "720: the Hidden tab lists only the hidden apps and isn't saved (" + count.getText() + ")");
            TextView open = root.findViewWithTag("app-drawer-tab-hidden");
            check(open.getCurrentTextColor() == ((TextView) root.findViewWithTag("app-drawer-tab-all"))
                    .getTextColors().getColorForState(new int[]{android.R.attr.state_selected}, 0)
                    && open.getTypeface() != null && open.getTypeface().isBold(),
                    "723: open, Hidden looks like any open tab (same blue, bold)");
            save(root, "app-drawer-hidden-tab-720.png");
            root.findViewWithTag("app-drawer-cell:" + first).performLongClick();
        });
        step(() -> {
            View menu = root.findViewWithTag(DrawerMenu.TAG);
            check(findText(menu, "Unhide app") != null && findText(menu, "Hide app") == null
                    && findText(menu, "Select app") == null, "720: a hidden app's menu offers Unhide app");
            findText(menu, "Unhide app").performClick();
        });
        step(() -> {
            check(!DrawerPrefs.hidden(drawer).contains(first) && root.findViewWithTag("app-drawer-cell:" + first) == null
                    && root.findViewWithTag("app-drawer-cell:" + second) != null
                    && "1 hidden app".contentEquals(((TextView) root.findViewWithTag("app-drawer-count")).getText()),
                    "720: Unhide app takes it out of the Hidden tab");
            root.findViewWithTag("app-drawer-cell:" + second).performLongClick();
            findText(root.findViewWithTag(DrawerMenu.TAG), "Unhide app").performClick();
        });
        step(() -> {
            check(DrawerPrefs.hidden(drawer).isEmpty()
                    && root.findViewWithTag("app-drawer-tab-hidden").getVisibility() == View.GONE
                    && root.findViewWithTag("app-drawer-cell:" + first) != null
                    && root.findViewWithTag(saved == DrawerPrefs.CONTENT_ALL ? "app-drawer-tab-all"
                    : saved == DrawerPrefs.CONTENT_APPS ? "app-drawer-tab-apps" : "app-drawer-tab-folders").isSelected(),
                    "720: unhiding the last app removes the tab and goes back to the saved tab");
            root.findViewWithTag("app-drawer-menu-button").performClick();
        });
        step(() -> findText(root.findViewWithTag(DrawerMenu.TAG), "Smart folders").performClick());
    }

    /** The Window shape icons for review: INAIR default, Portrait, Landscape, Widescreen.
     *  Top row at the top bar's real size, bottom row enlarged; gray on the top bar's color. */
    private void saveWindowIcons(AppDrawerActivity drawer) {
        int[] icons = {R.drawable.ic_window_default, R.drawable.ic_window_portrait, R.drawable.ic_window_landscape,
                R.drawable.ic_window_wide};
        int small = PodUi.dp(drawer, 22), big = PodUi.dp(drawer, 72), gap = PodUi.dp(drawer, 24);
        int cell = big + gap;
        Bitmap strip = Bitmap.createBitmap(icons.length * cell + gap, gap + small + gap + big + gap, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(strip);
        canvas.drawColor(PodUi.HEADER_FILL);
        for (int i = 0; i < icons.length; i++) {
            int left = gap + i * cell;
            for (int[] at : new int[][]{{small, gap}, {big, gap + small + gap}}) {
                android.graphics.drawable.Drawable icon = drawer.getDrawable(icons[i]).mutate();
                icon.setTint(PodUi.SECONDARY);
                int x = left + (big - at[0]) / 2;
                icon.setBounds(x, at[1], x + at[0], at[1] + at[0]);
                icon.draw(canvas);
            }
        }
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new File(drawer.getExternalFilesDir(null), "app-drawer-window-icons-722.png"))) {
            strip.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (java.io.IOException ignored) { }
        strip.recycle();
    }

    /** The value a VALUE row shows at its end ("Medium"), or null. */
    private static String rowValue(TextView row) {
        return row != null && row.getCompoundDrawables()[2] instanceof DrawerMenu.StatusMark mark ? mark.word : null;
    }

    /** Whether a menu line sits right above {@code row}. */
    private static boolean lineBefore(View row) {
        ViewGroup list = (ViewGroup) row.getParent();
        int at = list.indexOfChild(row);
        return at > 0 && (DrawerMenu.TAG + "-line").equals(list.getChildAt(at - 1).getTag());
    }

    /** The colour an options button's dots are tinted in its current state. */
    private static int dotsTint(View more) {
        return ((android.widget.ImageView) more).getImageTintList().getColorForState(more.getDrawableState(), 0);
    }

    private static boolean dotsCyan(int color) {
        return android.graphics.Color.blue(color) >= 200 && android.graphics.Color.green(color) >= 180
                && android.graphics.Color.red(color) <= 150;
    }

    /** Sends one mouse hover event straight to a tile, at ({@code x}, {@code y}) in it. */
    private static void tileHover(View cell, int action, float x, float y) {
        long now = android.os.SystemClock.uptimeMillis();
        android.view.MotionEvent.PointerProperties[] properties = {new android.view.MotionEvent.PointerProperties()};
        properties[0].id = 0;
        properties[0].toolType = android.view.MotionEvent.TOOL_TYPE_MOUSE;
        android.view.MotionEvent.PointerCoords[] coords = {new android.view.MotionEvent.PointerCoords()};
        coords[0].x = x;
        coords[0].y = y;
        android.view.MotionEvent event = android.view.MotionEvent.obtain(now, now, action, 1, properties, coords,
                0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_MOUSE, 0);
        cell.dispatchGenericMotionEvent(event);
        event.recycle();
    }

    /** Whether {@code view} currently draws its hover look. */
    private static boolean hoverDrawn(View view) {
        for (int value : view.getDrawableState()) if (value == android.R.attr.state_hovered) return true;
        return false;
    }

    /** The smart-folder badge is small, centred on the tile's rounded top-right corner,
     *  clear of the top-right mini icon, and drawn whole: none of it falls outside its cell
     *  (or list row). */
    private void badgeChecks(Activity drawer, View cell, String title) {
        View badge = cell.findViewWithTag("app-drawer-smart-badge");
        View tile = ((ViewGroup) badge.getParent()).getChildAt(0);
        int[] badgeAt = new int[2], tileAt = new int[2], cellAt = new int[2], miniAt = new int[2];
        badge.getLocationInWindow(badgeAt);
        tile.getLocationInWindow(tileAt);
        cell.getLocationInWindow(cellAt);
        check(badge.getWidth() <= Math.max(PodUi.dp(drawer, 12), tile.getWidth() * .27f) + 1,
                "717: " + title + "'s badge is small (" + badge.getWidth() + " on a " + tile.getWidth() + " tile)");
        float onBorder = tile.getWidth() / 4f * (1 - (float) Math.sqrt(.5));
        float centreX = badgeAt[0] + badge.getWidth() / 2f, centreY = badgeAt[1] + badge.getHeight() / 2f;
        float fromRight = tileAt[0] + tile.getWidth() - centreX, fromTop = centreY - tileAt[1];
        check(Math.abs(fromRight - fromTop) <= 2 && fromRight >= -1 && fromRight <= onBorder + 2,
                "717: " + title + "'s badge is centred on the tile's top-right corner (" + fromRight + ","
                + fromTop + ", border at " + onBorder + ")");
        View mini = ((ViewGroup) ((ViewGroup) ((ViewGroup) tile).getChildAt(0)).getChildAt(0)).getChildAt(1);
        mini.getLocationInWindow(miniAt);
        double apart = Math.hypot(miniAt[0] + mini.getWidth() / 2f - centreX, miniAt[1] + mini.getHeight() / 2f - centreY)
                - badge.getWidth() / 2f - mini.getWidth() / 2f;
        check(apart >= PodUi.dp(drawer, AppDrawerActivity.BADGE_GAP_DP - 2),
                "717: " + title + "'s badge keeps a gap from the top-right mini icon (" + apart + " px)");
        check(badgeAt[0] + badge.getWidth() > tileAt[0] + tile.getWidth() && badgeAt[1] < tileAt[1],
                "717: " + title + "'s badge reaches past the tile's corner (badge " + badgeAt[0] + "," + badgeAt[1]
                + " " + badge.getWidth() + "x" + badge.getHeight() + ", tile " + tileAt[0] + "," + tileAt[1]
                + " " + tile.getWidth() + "x" + tile.getHeight() + ")");
        check(badgeAt[0] >= cellAt[0] && badgeAt[1] >= cellAt[1]
                && badgeAt[0] + badge.getWidth() <= cellAt[0] + cell.getWidth()
                && badgeAt[1] + badge.getHeight() <= cellAt[1] + cell.getHeight(),
                "717: " + title + "'s whole badge is inside its cell, so nothing crops it");
        // And it is drawn whole: the badge's cyan ring shows at its very top, past the tile
        // (a padding clip would leave plain background there).
        int[] rootAt = new int[2];
        View root = cell.getRootView();
        root.getLocationInWindow(rootAt);
        Bitmap whole = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(whole));
        boolean ringTop = false, ringRight = false;
        int bx = badgeAt[0] - rootAt[0], by = badgeAt[1] - rootAt[1];
        for (int dy = 0; dy < 4 && !ringTop; dy++)
            for (int dx = -2; dx <= 2 && !ringTop; dx++)
                ringTop = cyan(whole.getPixel(bx + badge.getWidth() / 2 + dx, by + dy));
        for (int dx = 0; dx < 4 && !ringRight; dx++)
            for (int dy = -2; dy <= 2 && !ringRight; dy++)
                ringRight = cyan(whole.getPixel(bx + badge.getWidth() - 1 - dx, by + badge.getHeight() / 2 + dy));
        whole.recycle();
        check(ringTop && ringRight, "717: " + title + "'s badge ring is drawn at its top and right edges (top="
                + ringTop + " right=" + ringRight + ")");
    }

    /** Every neighbour in the top bar (buttons, dividers, ×) is about the same distance from
     *  the next, measured between the drawn ink, half the old widest gaps (24-30 units). */
    private void topBarGapChecks(AppDrawerActivity drawer, View header, boolean portrait) {
        View root = header.getRootView();
        android.graphics.Bitmap whole = android.graphics.Bitmap.createBitmap(root.getWidth(), root.getHeight(),
                android.graphics.Bitmap.Config.ARGB_8888);
        root.draw(new android.graphics.Canvas(whole));
        int[] at = new int[2];
        header.getLocationInWindow(at);
        ViewGroup row = (ViewGroup) header;
        java.util.List<int[]> inks = new ArrayList<>();
        java.util.List<String> names = new ArrayList<>();
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE || !(child.getTag() instanceof String tag)
                    || !tag.startsWith("app-drawer-")) continue;
            int first = -1, last = -1;
            for (int x = child.getLeft(); x < child.getRight(); x++) {
                boolean ink = false;
                for (int y = child.getTop(); y < child.getBottom() && !ink; y++) {
                    int color = whole.getPixel(at[0] + x, at[1] + y);
                    ink = android.graphics.Color.red(color) + android.graphics.Color.green(color)
                            + android.graphics.Color.blue(color) > 150;
                }
                if (ink) { if (first < 0) first = x; last = x; }
            }
            if (first >= 0) { inks.add(new int[]{first, last}); names.add(tag); }
        }
        whole.recycle();
        float unit = PodUi.dp(drawer, 100) / 100f;
        float smallest = Float.MAX_VALUE, largest = 0;
        StringBuilder gaps = new StringBuilder();
        for (int i = 1; i < inks.size(); i++) {
            float gap = (inks.get(i)[0] - inks.get(i - 1)[1] - 1) / unit;
            smallest = Math.min(smallest, gap);
            largest = Math.max(largest, gap);
            gaps.append(names.get(i - 1).replace("app-drawer-", "")).append(" ").append(Math.round(gap)).append(" ");
        }
        check(inks.size() >= 6 && smallest >= 9 && largest <= 17 && largest - smallest <= 6,
                "726: top-bar neighbours are evenly spaced, about 13 units (" + (portrait ? "portrait" : "wide")
                + ": " + gaps + ")");
    }

    /** While the list scrolls, the line under the fixed controls runs edge to edge (past the
     *  scroll rail and the A-Z letters); with nothing to scroll there's no line. */
    private boolean edgeLineCheck(View root, String where) {
        ToolkitScrollView scroll = root.findViewWithTag("app-drawer-scroll");
        View body = root.findViewWithTag("app-drawer-body");
        android.graphics.Bitmap whole = android.graphics.Bitmap.createBitmap(root.getWidth(), root.getHeight(),
                android.graphics.Bitmap.Config.ARGB_8888);
        root.draw(new android.graphics.Canvas(whole));
        int[] at = new int[2];
        body.getLocationInWindow(at);
        int y = at[1] + scroll.getTop();
        int start = whole.getPixel(at[0] + 2, y), end = whole.getPixel(at[0] + body.getWidth() - 3, y);
        int overRail = whole.getPixel(at[0] + body.getWidth() - PodUi.dp(root.getContext(), 20), y);
        whole.recycle();
        boolean shown = scroll.topEdgeDividerShown();
        if (shown)
            check(start == AppDrawerActivity.EDGE_LINE && end == AppDrawerActivity.EDGE_LINE && overRail == AppDrawerActivity.EDGE_LINE,
                    "726: the line runs edge to edge, over the rails too (" + where + ": "
                    + Integer.toHexString(start) + " " + Integer.toHexString(overRail) + " " + Integer.toHexString(end) + ")");
        else
            check(!(start == AppDrawerActivity.EDGE_LINE && end == AppDrawerActivity.EDGE_LINE),
                    "726: no line while nothing scrolls (" + where + ")");
        return shown;
    }

    /** Two picked tiles side by side keep a gap between their blue boxes (any icon size). */
    private void highlightGapCheck(View root, ViewGroup grid, String where) {
        ViewGroup row = null;
        for (int i = 0; i < grid.getChildCount() && row == null; i++)
            if (grid.getChildAt(i) instanceof ViewGroup gridRow && gridRow.getChildCount() > 1
                    && gridRow.getChildAt(0).getTag() instanceof String tag && tag.startsWith("app-drawer-cell:")
                    && gridRow.getChildAt(1).getTag() instanceof String next && next.startsWith("app-drawer-cell:"))
                row = gridRow;
        check(row != null, "725: two tiles side by side (" + where + ")");
        View left = row.getChildAt(0), right = row.getChildAt(1);
        left.setActivated(true);
        right.setActivated(true);
        android.graphics.Bitmap whole = android.graphics.Bitmap.createBitmap(root.getWidth(), root.getHeight(),
                android.graphics.Bitmap.Config.ARGB_8888);
        root.draw(new android.graphics.Canvas(whole));
        left.setActivated(false);
        right.setActivated(false);
        int[] l = new int[2], r = new int[2];
        left.getLocationInWindow(l);
        right.getLocationInWindow(r);
        int y = l[1] + left.getHeight() / 2, seam = r[0];
        boolean gap = !blueEdge(whole.getPixel(seam - 1, y)) && !blueEdge(whole.getPixel(seam, y));
        boolean leftEdge = false, rightEdge = false;
        int reach = PodUi.dp(root.getContext(), 6);
        for (int x = seam + 1; x < seam + reach && !rightEdge; x++) rightEdge = blueEdge(whole.getPixel(x, y));
        for (int x = seam - 2; x > seam - reach && !leftEdge; x--) leftEdge = blueEdge(whole.getPixel(x, y));
        whole.recycle();
        check(gap && leftEdge && rightEdge, "725: picked tiles keep a gap between their boxes (" + where
                + ": gap " + gap + ", edges " + leftEdge + "/" + rightEdge + ")");
    }

    /** Icon-only buttons have no box and turn cyan; labelled top-bar buttons keep their box
     *  and brighten their words; the search box's outline brightens on hover. */
    private void hoverLookChecks(AppDrawerActivity drawer, View root) {
        TextView close = root.findViewWithTag("app-drawer-close");
        check(close.getBackground() == null && close.getTextColors().getDefaultColor() == PodUi.SECONDARY
                && close.getTextColors().getColorForState(new int[]{android.R.attr.state_hovered}, 0) == PodUi.CYAN,
                "725: the top-bar X has no box and turns cyan on hover");
        android.widget.ImageView newFolder = root.findViewWithTag("app-drawer-new-folder");
        if (newFolder != null)
            check(newFolder.getBackground() == null && newFolder.getImageTintList() != null
                    && newFolder.getImageTintList().getDefaultColor() == ((PodUi.CYAN & 0xffffff) | 0xb3000000)
                    && newFolder.getImageTintList().getColorForState(new int[]{android.R.attr.state_hovered}, 0) == PodUi.TEXT,
                    "The New folder icon has no box, 70% cyan at rest, white on hover like Show all");
        View sort = root.findViewWithTag("app-drawer-sort");
        TextView sortLabel = root.findViewWithTag("app-drawer-sort-label");
        android.widget.ImageView sortIcon = root.findViewWithTag("app-drawer-sort-icon");
        check(sort.getBackground() != null && sortLabel.getTextColors().getDefaultColor() == PodUi.SECONDARY
                && sortLabel.getTextColors().getColorForState(new int[]{android.R.attr.state_hovered}, 0) == PodUi.TEXT
                && sortIcon.getImageTintList() != null
                && sortIcon.getImageTintList().getColorForState(new int[]{android.R.attr.state_hovered}, 0) == PodUi.TEXT,
                "725: labelled top-bar buttons keep their box and turn their words and icon white on hover");
        sort.setHovered(true);
        boolean bright = sortLabel.getCurrentTextColor() == PodUi.TEXT;
        sort.setHovered(false);
        check(bright && sortLabel.getCurrentTextColor() == PodUi.SECONDARY, "725: the label follows its button's hover");
        View box = root.findViewWithTag("app-drawer-search-box");
        android.graphics.drawable.StateListDrawable look = (android.graphics.drawable.StateListDrawable) box.getBackground();
        int hovered = look.findStateDrawableIndex(new int[]{android.R.attr.state_hovered});
        int resting = look.findStateDrawableIndex(new int[]{});
        check(hovered >= 0 && hovered != resting, "725: the search box has a hover look");
    }

    private static void hoverEvent(View view, int action) {
        long now = android.os.SystemClock.uptimeMillis();
        android.view.MotionEvent event = android.view.MotionEvent.obtain(now, now, action,
                view.getWidth() / 2f, view.getHeight() / 2f, 0);
        event.setSource(android.view.InputDevice.SOURCE_MOUSE);
        view.dispatchGenericMotionEvent(event);
        event.recycle();
    }

    /** The picked tile's blue border (PodUi.BLUE), not its faint fill or the background. */
    private static boolean blueEdge(int color) {
        int r = android.graphics.Color.red(color), b = android.graphics.Color.blue(color);
        return b > 170 && b > r + 80;
    }

    private static boolean cyan(int color) {
        int r = android.graphics.Color.red(color), g = android.graphics.Color.green(color), b = android.graphics.Color.blue(color);
        return g > 90 && b > 90 && r < g - 30;
    }

    /** Real mouse hover, injected through the window (not setHovered), on a list row
     *  and its options button: the row keeps its highlight while the cursor is on the ⋮,
     *  and the ⋮ gets its own, brighter one. */
    private void listHoverChecks(Activity drawer, View root, String pkg) throws Throwable {
        // Injected points are display coordinates; only the run without a size override
        // (widescreen) has window and display coordinates that match.
        android.util.DisplayMetrics real = new android.util.DisplayMetrics();
        drawer.getDisplay().getRealMetrics(real);
        if (real.widthPixels != 1920 || real.heightPixels != 1080) return;
        int[] dots = new int[2], body = new int[2], away = new int[2];
        // The emulator's system keyboard (from earlier search typing) would sit over the rows.
        step(() -> {
            View search = root.findViewWithTag("app-drawer-search");
            search.clearFocus();
            ((android.view.inputmethod.InputMethodManager) drawer.getSystemService(
                    android.content.Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(root.getWindowToken(), 0);
        });
        Thread.sleep(800);
        step(() -> {
            View row = root.findViewWithTag("app-drawer-cell:" + pkg);
            View more = row.findViewWithTag("app-drawer-more:" + pkg);
            more.getLocationOnScreen(dots);
            dots[0] += more.getWidth() / 2;
            dots[1] += more.getHeight() / 2;
            row.getLocationOnScreen(body);
            body[0] += PodUi.dp(drawer, 24);
            body[1] += row.getHeight() / 2;
            root.findViewWithTag("app-drawer-search").getLocationOnScreen(away);
            away[0] += PodUi.dp(drawer, 20);
            away[1] += PodUi.dp(drawer, 10);
        });
        String[] state = new String[1];
        java.util.function.Consumer<String> record = label -> {
            try {
                step(() -> {
                    View row = root.findViewWithTag("app-drawer-cell:" + pkg);
                    View more = row.findViewWithTag("app-drawer-more:" + pkg);
                    state[0] = label + " row=" + hoverDrawn(row) + " more=" + hoverDrawn(more);
                    android.util.Log.i("INAIRHoverCheck", state[0]);
                });
            } catch (Throwable error) { throw new RuntimeException(error); }
        };
        // Only HOVER_MOVE is injected: the input system makes the enter and exit events itself
        // (injecting them stops the emulator's input dispatcher).
        hover(android.view.MotionEvent.ACTION_HOVER_MOVE, body);
        hover(android.view.MotionEvent.ACTION_HOVER_MOVE, body);
        record.accept("body");
        check(state[0].endsWith("row=true more=false"), "717: hovering a list row highlights it: " + state[0]);
        hover(android.view.MotionEvent.ACTION_HOVER_MOVE, dots);
        hover(android.view.MotionEvent.ACTION_HOVER_MOVE, dots);
        record.accept("dots");
        check(state[0].endsWith("row=true more=true"),
                "717: on the ⋮ both the row and the ⋮ show hover: " + state[0]);
        step(() -> {
            View row = root.findViewWithTag("app-drawer-cell:" + pkg);
            View more = row.findViewWithTag("app-drawer-more:" + pkg);
            int edge = PodUi.dp(drawer, 3);
            int dotsEdge = sample(more, edge, more.getHeight() / 2);
            // The row's see-through highlight shows the starfield, so compare with the row
            // just above the ⋮ rather than a far-off spot over different background.
            int rowFill = sample(row, more.getLeft() + edge, PodUi.dp(drawer, 3));
            check(Math.abs(luma(dotsEdge) - luma(rowFill)) <= 6,
                    "718: no circle behind the hovered ⋮ (" + luma(dotsEdge) + " vs row " + luma(rowFill) + ")");
            int dot = sample(more, more.getWidth() / 2, more.getHeight() / 2);
            check(dotsCyan(dot), "718: the hovered ⋮ dots are cyan (" + Integer.toHexString(dot) + ")");
            save(row, "app-drawer-row-hover-718.png");
        });
        hover(android.view.MotionEvent.ACTION_HOVER_MOVE, body);
        record.accept("back");
        check(state[0].endsWith("row=true more=false"), "717: back on the row body: " + state[0]);
        step(() -> {
            View more = root.findViewWithTag("app-drawer-cell:" + pkg).findViewWithTag("app-drawer-more:" + pkg);
            int dot = sample(more, more.getWidth() / 2, more.getHeight() / 2);
            check(!dotsCyan(dot) && Math.abs(luma(dot) - luma(PodUi.SECONDARY)) <= 12,
                    "718: on the row body the ⋮ stays gray (" + Integer.toHexString(dot) + ")");
        });
        hover(android.view.MotionEvent.ACTION_HOVER_MOVE, dots);
        hover(android.view.MotionEvent.ACTION_HOVER_MOVE, away);
        record.accept("away");
        check(state[0].endsWith("row=false more=false"), "717: leaving from the ⋮ clears both: " + state[0]);
    }

    /** Injects one mouse hover event at screen point {@code at} (off the main thread). */
    private void hover(int action, int[] at) throws InterruptedException {
        long now = android.os.SystemClock.uptimeMillis();
        android.view.MotionEvent.PointerProperties[] properties = {new android.view.MotionEvent.PointerProperties()};
        properties[0].id = 0;
        properties[0].toolType = android.view.MotionEvent.TOOL_TYPE_MOUSE;
        android.view.MotionEvent.PointerCoords[] coords = {new android.view.MotionEvent.PointerCoords()};
        coords[0].x = at[0];
        coords[0].y = at[1];
        android.view.MotionEvent event = android.view.MotionEvent.obtain(now, now, action, 1, properties, coords,
                0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_MOUSE, 0);
        check(getUiAutomation().injectInputEvent(event, true), "Hover event injected");
        event.recycle();
        waitForIdleSync();
        Thread.sleep(120);
    }

    /** The colour on screen at (x, y) inside {@code view}: the whole window is drawn into a
     *  bitmap (as the saved renders are) and read at the view's position. */
    private static int sample(View view, int x, int y) {
        View root = view.getRootView();
        int[] at = new int[2], origin = new int[2];
        view.getLocationInWindow(at);
        root.getLocationInWindow(origin);
        Bitmap bitmap = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bitmap));
        int px = at[0] - origin[0] + Math.max(0, Math.min(view.getWidth() - 1, x));
        int py = at[1] - origin[1] + Math.max(0, Math.min(view.getHeight() - 1, y));
        int color = bitmap.getPixel(Math.max(0, Math.min(root.getWidth() - 1, px)),
                Math.max(0, Math.min(root.getHeight() - 1, py)));
        bitmap.recycle();
        return color;
    }

    /** Samples the actual key background on transparency so the page behind the keypad cannot mask its alpha. */
    private static int[] keySurface(View key, int... state) {
        android.graphics.drawable.Drawable background = key.getBackground().getConstantState().newDrawable(key.getResources()).mutate();
        android.graphics.Bitmap image = android.graphics.Bitmap.createBitmap(key.getWidth(), key.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
        try {
            background.setBounds(0, 0, image.getWidth(), image.getHeight());
            background.setState(state);
            background.jumpToCurrentState();
            background.draw(new android.graphics.Canvas(image));
            return new int[]{image.getPixel(image.getWidth() / 2, image.getHeight() / 2), image.getPixel(image.getWidth() / 2, 0)};
        } finally { image.recycle(); }
    }

    private static int luma(int color) {
        return (android.graphics.Color.red(color) * 299 + android.graphics.Color.green(color) * 587
                + android.graphics.Color.blue(color) * 114) / 1000;
    }

    private static boolean hasCell(ViewGroup grid, String label) {
        for (int r = 0; r < grid.getChildCount(); r++) {
            if (!(grid.getChildAt(r) instanceof ViewGroup row)) continue;
            for (int c = 0; c < row.getChildCount(); c++) {
                CharSequence description = row.getChildAt(c).getContentDescription();
                if (description != null && label.contentEquals(description)) return true;
            }
        }
        return false;
    }

    private static boolean allCellsStartWith(ViewGroup grid, String prefix) {
        boolean any = false;
        for (int r = 0; r < grid.getChildCount(); r++) {
            if (!(grid.getChildAt(r) instanceof ViewGroup row)) continue;
            for (int c = 0; c < row.getChildCount(); c++) {
                CharSequence description = row.getChildAt(c).getContentDescription();
                if (description == null) continue;
                any = true;
                if (!description.toString().toLowerCase(java.util.Locale.ROOT).startsWith(prefix)) return false;
            }
        }
        return any;
    }

    private void save(View view, String fileName) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(),
                Bitmap.Config.ARGB_8888);
        try {
            view.draw(new Canvas(bitmap));
            File output = new File(getTargetContext().getExternalFilesDir(null), fileName);
            try (FileOutputStream stream = new FileOutputStream(output)) {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream),
                        "Emulator picker render saved");
            }
        } finally { bitmap.recycle(); }
    }

    private static EditText findSearch(View view) {
        if (view instanceof EditText edit && "Search apps by name...".contentEquals(edit.getHint()))
            return edit;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            EditText found = findSearch(group.getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    private static Button findButton(View view, String label) {
        if (view instanceof Button button && label.equals(displayText(button))) return button;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            Button found = findButton(group.getChildAt(i), label);
            if (found != null) return found;
        }
        return null;
    }

    private static View findRow(View view, String description) {
        if (view.getContentDescription() != null
                && description.contentEquals(view.getContentDescription())) return view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View found = findRow(group.getChildAt(i), description);
            if (found != null) return found;
        }
        return null;
    }

    /** The menu card sits under (or, without room, above) the button that opened it, with
     *  right or left edges lined up, and the button stays highlighted while it is open. */
    private void checkDropDown(View root, String anchorTag, String what) {
        View anchor = root.findViewWithTag(anchorTag);
        ViewGroup scrim = root.findViewWithTag(DrawerMenu.TAG);
        View card = scrim.getChildAt(0);
        int[] a = new int[2], c = new int[2];
        anchor.getLocationInWindow(a);
        card.getLocationInWindow(c);
        boolean below = c[1] >= a[1] + anchor.getHeight();
        boolean above = c[1] + card.getHeight() <= a[1];
        boolean aligned = Math.abs(c[0] + card.getWidth() - (a[0] + anchor.getWidth())) <= 1
                || Math.abs(c[0] - a[0]) <= 1;
        int gap = below ? c[1] - (a[1] + anchor.getHeight()) : a[1] - (c[1] + card.getHeight());
        check(card.getVisibility() == View.VISIBLE && (below || above) && aligned
                && gap <= PodUi.dp(root.getContext(), 12), what + " drops down from its button");
        check(anchor.isSelected(), what + " keeps its button highlighted");
        int[] w = new int[2];
        root.getLocationInWindow(w);
        check(c[0] >= w[0] && c[1] >= w[1] && c[0] + card.getWidth() <= w[0] + root.getWidth()
                && c[1] + card.getHeight() <= w[1] + root.getHeight(), what + " stays inside the window");
    }

    private static String displayText(TextView text) {
        return text.getText().toString().replace(LastWords.NO_BREAK, ' ');
    }

    private static TextView findText(View view, String label) {
        if (view instanceof TextView text && label.equals(displayText(text))) return text;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            TextView found = findText(group.getChildAt(i), label);
            if (found != null) return found;
        }
        return null;
    }
}
