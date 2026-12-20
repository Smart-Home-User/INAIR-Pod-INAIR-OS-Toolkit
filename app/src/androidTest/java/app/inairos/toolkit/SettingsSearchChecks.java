package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import java.io.FileOutputStream;
import java.util.List;

/**
 * 727 settings search: matching rules, the main page's box and results, and every index entry
 * opening its page with its setting found, scrolled into view and outlined. Run through
 * SettingsDesignInstrumentation with -e settingsSearch 1 (the test manifest is at Android's
 * instrumentation limit). Synthetic only; no backend, display or settings changes.
 */
final class SettingsSearchChecks {
    private final Instrumentation in;
    private int checks;

    private SettingsSearchChecks(Instrumentation in) { this.in = in; }

    private void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks++;
    }

    static String run(Instrumentation in) throws Exception {
        SettingsSearchChecks run = new SettingsSearchChecks(in);
        run.matching();
        run.mainPage();
        run.sideKeys();
        run.everyEntry();
        return run.checks + " settings search checks";
    }

    private static boolean has(List<SettingsSearch.Entry> found, String title) {
        for (SettingsSearch.Entry entry : found) if (entry.title().equals(title)) return true;
        return false;
    }

    private void matching() {
        check(has(SettingsSearch.search("dist"), "Multi-window distance"), "727: a word start in the name matches (dist)");
        check(has(SettingsSearch.search("boot"), "Start on boot"), "727: boot finds Start on boot");
        check(SettingsSearch.search("oot").isEmpty(), "727: letters inside a word don't match (oot)");
        check(SettingsSearch.search("tra").get(0).title().equals("Trackpad settings"),
                "727: names that start with the query come first (tra)");
        check(has(SettingsSearch.search("ai 3d"), "Per-app AI 3D"), "727: every query word must start a word (ai 3d)");
        List<SettingsSearch.Entry> cursor = SettingsSearch.search("cursor");
        check(cursor.indexOf(find(cursor, "Hide cursor in custom gestures")) < cursor.indexOf(find(cursor, "Trackpad settings")),
                "727: a match in the name ranks above one in the extra words (cursor)");
        check(has(SettingsSearch.search("backup"), "Back up settings")
                && has(SettingsSearch.search("resolution"), "Window controls"), "727: extra words find settings (backup, resolution)");
        check(SettingsSearch.search("   ").isEmpty() && SettingsSearch.search("zzzz").isEmpty(), "727: blank or unknown finds nothing");
        List<SettingsSearch.Entry> reset = SettingsSearch.search("reset");
        check(!has(reset, "Back up settings") && !has(reset, "Restore settings") && !has(reset, "What a backup contains"),
                "730: the page name alone no longer matches (Backup, restore & reset)");
        check(has(reset, "Backup, restore & reset") && has(reset, "Erase all Toolkit app data")
                && has(reset, "Multi-window distance") && has(reset, "Reset preferences"),
                "730: names and hand-picked extra words still match");
        List<SettingsSearch.App> apps = List.of(new SettingsSearch.App("com.example.chrome", "Chrome", null),
                new SettingsSearch.App("com.example.chromebeta", "Chrome Beta", null),
                new SettingsSearch.App("com.example.gcam", "Google Camera", null),
                new SettingsSearch.App("com.example.camera", "Camera", null),
                new SettingsSearch.App("com.example.calc", "Calculator", "Sums"),
                new SettingsSearch.App("com.cam.thing", "Thing", null));
        List<SettingsSearch.App> cam = SettingsSearch.searchApps(apps, "cam");
        check(cam.size() == 2 && cam.get(0).label().equals("Camera") && cam.get(1).label().equals("Google Camera"),
                "730: app names starting with the query first, then a word start; never package names");
        check(SettingsSearch.searchApps(apps, "sums").size() == 1 && SettingsSearch.searchApps(apps, "chrome b").size() == 1
                && SettingsSearch.searchApps(apps, "hrome").isEmpty() && SettingsSearch.searchApps(null, "cam").isEmpty(),
                "730: drawer renames match, every word must start a word, letters inside a word don't");
        check("3 settings \u00b7 2 apps".equals(MainActivity.searchCount(3, 2)) && "1 setting".equals(MainActivity.searchCount(1, 0))
                && "1 app".equals(MainActivity.searchCount(0, 1)) && SettingsSearch.MAX_APP_CARDS == 6,
                "730: the count names settings and apps; at most 6 app cards");
        java.util.Set<String> titles = new java.util.HashSet<>();
        for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES)
            check(titles.add(entry.title() + "|" + entry.where()), "727: no duplicate entry " + entry.title());
    }

    private static SettingsSearch.Entry find(List<SettingsSearch.Entry> found, String title) {
        for (SettingsSearch.Entry entry : found) if (entry.title().equals(title)) return entry;
        return null;
    }

    private void mainPage() throws Exception {
        // Start from the system keyboard (the shared drawer choice); restored afterwards.
        int keyboardBefore = DrawerPrefs.searchKeyboard(in.getTargetContext());
        DrawerPrefs.setSearchKeyboard(in.getTargetContext(), DrawerPrefs.KEYBOARD_SYSTEM);
        MainActivity main = (MainActivity) in.startActivitySync(new Intent(in.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            in.waitForIdleSync();
            View root = main.getWindow().getDecorView();
            Throwable[] failure = {null};
            in.runOnMainSync(() -> {
                try {
                    View box = root.findViewWithTag("main-settings-search-box");
                    View service = findText(root, "Start service") != null ? findText(root, "Start service")
                            : findText(root, "Stop service");
                    View row = (View) service.getParent();
                    int[] b = new int[2], r = new int[2];
                    box.getLocationInWindow(b);
                    row.getLocationInWindow(r);
                    View serviceLeft = ((ViewGroup) row).getChildAt(0);
                    View serviceRight = ((ViewGroup) row).getChildAt(((ViewGroup) row).getChildCount() - 1);
                    int[] sl = new int[2], sr = new int[2];
                    serviceLeft.getLocationInWindow(sl);
                    serviceRight.getLocationInWindow(sr);
                    View keyboard = root.findViewWithTag("main-settings-keyboard");
                    int[] k = new int[2];
                    keyboard.getLocationInWindow(k);
                    check(b[1] >= r[1] + row.getHeight() && Math.abs(b[0] - sl[0]) <= 2
                            && Math.abs(k[0] + keyboard.getWidth() - (sr[0] + serviceRight.getWidth())) <= 2
                            && k[0] >= b[0] + box.getWidth(),
                            "728: the search box and its keyboard button sit under the service row, lined up with its edges");
                    View header = (View) box.getParent().getParent();
                    ViewGroup page = (ViewGroup) header.getParent();
                    View divider = page.getChildAt(page.indexOfChild(header) + 1);
                    int[] d = new int[2];
                    divider.getLocationInWindow(d);
                    // With the side keys their hint line sits under the box; the two stay centred.
                    View hint = root.findViewWithTag("main-search-keys-hint");
                    int bottom = b[1] + box.getHeight();
                    if (hint != null && hint.getVisibility() == View.VISIBLE) {
                        int[] h = new int[2];
                        hint.getLocationInWindow(h);
                        check(h[1] >= bottom && h[1] + hint.getHeight() <= d[1],
                                "743: the side-key hint sits between the search box and the divider");
                        // Centre gravity and never ellipsized, so the view's centre is the text's centre
                        // (a single-line layout reports a huge line edge).
                        TextView hintText = (TextView) hint;
                        float textCentre = h[0] + hintText.getWidth() / 2f;
                        check((hintText.getGravity() & android.view.Gravity.HORIZONTAL_GRAVITY_MASK) == android.view.Gravity.CENTER_HORIZONTAL
                                        && hintText.getLayout().getEllipsisCount(0) == 0
                                        && Math.abs(textCentre - root.getWidth() / 2f) <= PodUi.dp(main, 3),
                                "743: the hint line is centred on the window (" + textCentre + "/" + root.getWidth() / 2f + ")");
                        bottom = h[1] + hint.getHeight();
                    }
                    int above = b[1] - (r[1] + row.getHeight()), below = d[1] - bottom;
                    check(above > 0 && Math.abs(above - below) <= 1,
                            "727: the search box sits centred between the service row and the divider (" + above + "/" + below + ")");
                    java.lang.reflect.Field statusField = MainActivity.class.getDeclaredField("modeStatusValue");
                    statusField.setAccessible(true);
                    View status = (View) ((View) statusField.get(main)).getParent().getParent();
                    android.graphics.drawable.GradientDrawable statusLook =
                            (android.graphics.drawable.GradientDrawable) status.getBackground();
                    check(statusLook.getColor() != null && statusLook.getColor().getDefaultColor() == AppDrawerActivity.SEARCH_FILL,
                            "729: the gesture status card has the search box's see-through fill");
                    check(box.getHeight() >= PodUi.dp(main, 36) - 1 && root.findViewWithTag("main-settings-search-clear")
                            .getVisibility() == View.GONE, "727: a 36-unit box, no clear × while empty");
                    ((EditText) root.findViewWithTag("main-settings-search")).setText("reset");
                } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw failure[0] instanceof Exception ex ? ex : new RuntimeException(failure[0]);
            in.waitForIdleSync();
            save(root, "main-search-groups-728.png");
            in.runOnMainSync(() -> {
                try { groups(main, root, "reset"); } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw failure[0] instanceof Exception ex ? ex : new RuntimeException(failure[0]);
            // "backup" has a one-setting card and a card with three settings ("reset" no longer
            // lists the Backup page's other settings).
            in.runOnMainSync(() -> ((EditText) root.findViewWithTag("main-settings-search")).setText("backup"));
            in.waitForIdleSync();
            in.runOnMainSync(() -> {
                try { highlightGaps(main, root); } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw failure[0] instanceof Exception ex ? ex : new RuntimeException(failure[0]);
            in.runOnMainSync(() -> hoverRows(root, true));
            in.waitForIdleSync();
            save(root, "main-search-hover-729.png");
            in.runOnMainSync(() -> hoverRows(root, false));
            in.waitForIdleSync();
            in.runOnMainSync(() -> ((EditText) root.findViewWithTag("main-settings-search")).setText("Start on boot"));
            in.waitForIdleSync();
            save(root, "main-search-results-727.png");
            in.runOnMainSync(() -> {
                try {
                    View results = root.findViewWithTag("main-search-results");
                    View first = root.findViewWithTag("main-search-result:0");
                    check(results.getVisibility() == View.VISIBLE && first != null
                            && root.findViewWithTag("main-settings-search-clear").getVisibility() == View.VISIBLE
                            && String.valueOf(first.getContentDescription()).startsWith("Start on boot"),
                            "727: typing shows results in the cards' place, with a clear ×");
                    check(first.getHeight() >= PodUi.dp(main, 48) - 1, "728: results are tall enough to tap (48 units)");
                    View box = root.findViewWithTag("main-settings-search-box");
                    int[] b = new int[2], f = new int[2];
                    View keyboard = root.findViewWithTag("main-settings-keyboard");
                    int[] k = new int[2];
                    box.getLocationInWindow(b);
                    first.getLocationInWindow(f);
                    keyboard.getLocationInWindow(k);
                    View columns = root.findViewWithTag("main-search-columns");
                    int[] c = new int[2];
                    columns.getLocationInWindow(c);
                    View keysView = root.findViewWithTag("main-search-keys");
                    boolean keysShown = keysView != null && keysView.getVisibility() == View.VISIBLE;
                    int[] kv = new int[2];
                    if (keysShown) keysView.getLocationInWindow(kv);
                    View resultsView = root.findViewWithTag("main-search-results");
                    boolean resultsScroll = ((ViewGroup) resultsView).getChildAt(0).getHeight() > resultsView.getHeight();
                    if (keysShown && !resultsScroll) {
                        int gap = kv[0] - (c[0] + columns.getWidth());
                        check(Math.abs(gap - PodUi.dp(main, MainActivity.SEARCH_KEYS_GAP_DP)) <= 2,
                                "743: results stop 14 units before the side keys (" + gap + ")");
                    }
                    check(Math.abs(f[0] - b[0]) <= 2 && Math.abs(c[0] - b[0]) <= 2
                            && (keysShown ? c[0] + columns.getWidth() <= kv[0]
                                : Math.abs(c[0] + columns.getWidth() - k[0] - keyboard.getWidth()) <= 2),
                            "728: results line up with the search row's left edge and end at the keyboard button (743: or before the side keys)");
                    TextView title = (TextView) ((ViewGroup) ((ViewGroup) first).getChildAt(0)).getChildAt(0);
                    check(title.getLayout().getLineLeft(0) <= 1, "727: result names are left-aligned");
                    TextView heading = (TextView) root.findViewWithTag("main-search-group:0");
                    check(heading != null && "Main page".contentEquals(heading.getText())
                            && "Start on boot, Main page".contentEquals(first.getContentDescription()),
                            "728: a main-page setting sits in the Main page card (not Home); its row still names the page for TalkBack");
                    first.performClick();
                } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw failure[0] instanceof Exception ex ? ex : new RuntimeException(failure[0]);
            in.waitForIdleSync();
            Thread.sleep(300);
            in.runOnMainSync(() -> {
                try {
                    View outlined = SettingsSearch.lastRevealed.get();
                    check(root.findViewWithTag("main-search-results").getVisibility() == View.GONE
                            && ((EditText) root.findViewWithTag("main-settings-search")).getText().length() == 0
                            && outlined != null && findText(outlined, "Start on boot") != null && visible(outlined),
                            "727: a home result clears the search and outlines the setting on the page");
                    ((EditText) root.findViewWithTag("main-settings-search")).setText("zzzz");
                } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw failure[0] instanceof Exception ex ? ex : new RuntimeException(failure[0]);
            in.waitForIdleSync();
            save(root, "main-search-empty-727.png");
            in.runOnMainSync(() -> {
                try {
                    check(root.findViewWithTag("main-search-empty") != null, "727: no match explains what to try");
                    check(main.closeNavigationMenus() && root.findViewWithTag("main-search-results").getVisibility() == View.GONE,
                            "727: Back clears the search first");
                } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw failure[0] instanceof Exception ex ? ex : new RuntimeException(failure[0]);
            in.waitForIdleSync();
            keypad(main, root);
            appSearch(main, root);
        } finally {
            DrawerPrefs.setSearchKeyboard(main, keyboardBefore);
            in.runOnMainSync(main::finish);
            in.waitForIdleSync();
        }
    }

    private interface Step { void run() throws Exception; }

    private void onMain(Step step) throws Exception {
        Throwable[] failure = {null};
        in.runOnMainSync(() -> { try { step.run(); } catch (Throwable error) { failure[0] = error; } });
        if (failure[0] != null) throw failure[0] instanceof Exception ex ? ex : new RuntimeException(failure[0]);
        in.waitForIdleSync();
    }

    /** Clicks the menu row labelled {@code label} (its clickable row, not the text). */
    private static void clickRow(View menu, String label) {
        View view = findText(menu, label);
        while (view != null && !view.isClickable()) view = view.getParent() instanceof View parent ? parent : null;
        if (view == null) throw new AssertionError("728: no menu row " + label);
        view.performClick();
    }

    /** The keyboard button opens the drawer's Keyboard menu (shared choice); the built-in
     *  keypad types into the search, results and cards fade above it, and Hide, Back or opening a
     *  result put it away. */
    private void keypad(MainActivity main, View root) throws Exception {
        EditText search = (EditText) root.findViewWithTag("main-settings-search");
        View button = root.findViewWithTag("main-settings-keyboard");
        java.lang.reflect.Field cardsField = MainActivity.class.getDeclaredField("mainScroll");
        cardsField.setAccessible(true);
        android.widget.ScrollView cards = (android.widget.ScrollView) cardsField.get(main);
        onMain(() -> {
            check(button.getWidth() >= PodUi.dp(main, 44) - 1 && button.getBackground() == null
                    && "Search keyboard".contentEquals(button.getContentDescription())
                    && root.findViewWithTag("main-settings-keyboard-chevron") != null,
                    "728: keyboard button beside the box: icon and down chevron, at least 44 wide, no box");
            check(search.getShowSoftInputOnFocus() && !main.searchKeypadShown(),
                    "728: with the system keyboard chosen there is no keypad");
            button.performClick();
        });
        onMain(() -> {
            View menu = root.findViewWithTag(DrawerMenu.TAG);
            check(menu != null && findText(menu, AppDrawerActivity.SYSTEM_KEYBOARD) != null
                    && findText(menu, AppDrawerActivity.SYSTEM_KEYBOARD_ONLY) != null
                    && findText(menu, "Built-in keypad") != null && findText(menu, "Show when the drawer opens") == null,
                    "728: the drawer's Keyboard menu without its drawer-only switch; 743: \"System keyboard & side keys\" again");
            check(button.isSelected(), "728: the keyboard button stays lit while its menu is open");
            clickRow(menu, "Built-in keypad");
        });
        onMain(() -> {
            check(DrawerPrefs.searchKeyboard(main) == DrawerPrefs.KEYBOARD_KEYPAD && main.searchKeypadShown()
                    && !search.getShowSoftInputOnFocus(),
                    "728: choosing the keypad saves the shared choice, shows the keys, no system keyboard");
            check(main.closeNavigationMenus() && main.searchKeypadShown(), "728: Back closes the menu first");
        });
        onMain(() -> {
            check(!button.isSelected(), "728: the button goes back to gray when its menu closes");
            check(cards.isVerticalFadingEdgeEnabled(), "728: with an empty search the cards fade above the keys");
        });
        save(root, "main-search-keypad-cards-728.png");
        onMain(() -> {
            for (String key : new String[]{"H", "A", "P"})
                root.findViewWithTag(DrawerKeypad.KEY_TAG + key).performClick();
        });
        onMain(() -> {
            ToolkitScrollView results = (ToolkitScrollView) root.findViewWithTag("main-search-results");
            View keys = root.findViewWithTag(DrawerKeypad.TAG);
            check("hap".contentEquals(search.getText()) && root.findViewWithTag("main-search-result:0") != null,
                    "728: keypad keys type into the search and results show");
            check(results.getVerticalFadingEdgeLength() >= PodUi.dp(main, DrawerKeypad.FADE_DP) - 1,
                    "728: results fade out above the keys");
            int[] k = new int[2], r = new int[2];
            keys.getLocationInWindow(k);
            results.getLocationInWindow(r);
            check(r[1] + results.getHeight() <= k[1] + 1, "728: the keys sit below the results, not over them");
        });
        save(root, "main-search-keypad-728.png");
        onMain(() -> root.findViewWithTag(DrawerKeypad.KEY_TAG + "hide").performClick());
        onMain(() -> {
            check(!main.searchKeypadShown() && "hap".contentEquals(search.getText()) && !cards.isVerticalFadingEdgeEnabled(),
                    "728: Hide puts the keys away and keeps the search");
            search.performClick();
        });
        onMain(() -> {
            check(main.searchKeypadShown(), "728: a tap on the box brings the keypad back");
            check(main.closeNavigationMenus() && !main.searchKeypadShown() && "hap".contentEquals(search.getText()),
                    "728: Back puts the keypad away before clearing the search");
            search.performClick();
        });
        onMain(() -> root.findViewWithTag("main-search-result:0").performClick());
        Thread.sleep(300);
        onMain(() -> {
            check(!main.searchKeypadShown(), "728: opening a result puts the keypad away");
            button.performClick();
        });
        onMain(() -> clickRow(root.findViewWithTag(DrawerMenu.TAG), MainActivity.SYSTEM_KEYBOARD));
        onMain(() -> {
            check(DrawerPrefs.searchKeyboard(main) == DrawerPrefs.KEYBOARD_SYSTEM && !main.searchKeypadShown()
                    && search.getShowSoftInputOnFocus(), "728: choosing the system keyboard puts the keypad away");
            main.closeNavigationMenus();
        });
    }

    /** Apps in the settings search: one card per app after the settings cards, its icon and
     *  name at the top, rows for the per-app pages that list it (with its current rule), each
     *  opening the page searched for the app with its row outlined; at most 6 app cards. */
    private void appSearch(MainActivity main, View root) throws Exception {
        EditText search = (EditText) root.findViewWithTag("main-settings-search");
        onMain(() -> check("Search settings, apps & voice commands...".contentEquals(search.getHint())
                && "Search settings, apps & voice commands".contentEquals(search.getContentDescription()),
                "730: the hint ends in \"...\"; the spoken label doesn't"));
        // A real launcher app on this device, as the page loads them.
        android.content.pm.PackageManager pm = main.getPackageManager();
        SettingsSearch.App target = null;
        for (android.content.pm.ResolveInfo info : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER), android.content.pm.PackageManager.MATCH_ALL)) {
            String pkg = info.activityInfo.packageName, label = String.valueOf(info.loadLabel(pm));
            if (pkg.equals(main.getPackageName()) || AppDrawerActivity.vendorLauncher(pkg)
                    || !Ai3dRules.packageName(pkg) || Ai3dRules.excluded(pkg) || WindowPositionRules.excluded(pkg)
                    || !BatteryAppCommand.validPackage(pkg) || label.length() < 4) continue;
            target = new SettingsSearch.App(pkg, label, null);
            break;
        }
        check(target != null, "730: a launcher app to search for");
        SettingsSearch.App app = target;
        AppPreferences.WindowLayout layoutBefore = AppPreferences.getAppWindowLayout(main, app.packageName());
        AppPreferences.setAppWindowLayout(main, app.packageName(), AppPreferences.WindowLayout.LANDSCAPE);
        try {
            onMain(() -> search.setText(app.label()));
            ViewGroup[] card = {null};
            long until = System.currentTimeMillis() + 5000;
            while (card[0] == null && System.currentTimeMillis() < until) {
                Thread.sleep(100);
                onMain(() -> {
                    ViewGroup columns = (ViewGroup) root.findViewWithTag("main-search-columns");
                    if (columns == null) return;
                    for (int i = 0; i < columns.getChildCount(); i++) {
                        View child = columns.getChildAt(i);
                        View name = child.findViewWithTag("main-search-app-name");
                        if (name != null && app.label().contentEquals(((TextView) name).getText().toString()))
                            card[0] = (ViewGroup) child;
                    }
                });
            }
            check(card[0] != null, "730: typing an app's name shows its card (" + app.label() + ")");
            save(root, "main-search-app-730.png");
            onMain(() -> {
                ViewGroup columns = (ViewGroup) root.findViewWithTag("main-search-columns");
                int index = columns.indexOfChild(card[0]);
                for (int i = index + 1; i < columns.getChildCount(); i++)
                    check(!String.valueOf(columns.getChildAt(i).getTag()).startsWith("main-search-card:"),
                            "730: app cards come after the settings cards");
                check(card[0].findViewWithTag("main-search-app-icon") != null, "730: the app card shows the app's icon");
                String prefix = String.valueOf(card[0].getTag()).replace("main-search-app-card:", "main-search-app-row:");
                for (String key : new String[]{"window-shape", "window-position", "ai3d", "battery"})
                    check(card[0].findViewWithTag(prefix + ":" + key) != null, "730: the app card offers " + key);
                View shape = card[0].findViewWithTag(prefix + ":window-shape");
                View value = shape.findViewWithTag("main-search-row-value");
                check(value != null && "Landscape".contentEquals(((TextView) value).getText()),
                        "730: a row shows the app's current rule (Window shape: Landscape)");
                check(card[0].findViewWithTag(prefix + ":battery").findViewWithTag("main-search-row-value") == null,
                        "730: no value where Toolkit keeps no rule");
                TextView count = (TextView) root.findViewWithTag("main-search-count");
                check(count.getText().toString().matches("(\\d+ settings? \u00b7 )?\\d+ apps?"), "730: the count includes apps");
            });
            openFromCard(card[0], "window-shape", WindowLayoutAppsActivity.class, app);
            openFromCard(card[0], "battery", BatteryBackgroundActivity.class, app);
        } finally {
            AppPreferences.setAppWindowLayout(main, app.packageName(), layoutBefore);
        }
        // More than 6 matching apps: 6 cards and a "keep typing" line (synthetic apps).
        java.lang.reflect.Field appsField = MainActivity.class.getDeclaredField("searchApps");
        appsField.setAccessible(true);
        // Returning from the opened pages refreshes the app list in the background; let it finish.
        java.lang.reflect.Field loadingField = MainActivity.class.getDeclaredField("searchAppsLoading");
        loadingField.setAccessible(true);
        // The page also loads the list for the side keys, so allow a slower emulator more time.
        long settle = System.currentTimeMillis() + 12000;
        boolean[] loading = {true};
        while (loading[0] && System.currentTimeMillis() < settle) {
            onMain(() -> loading[0] = loadingField.getBoolean(main));
            if (loading[0]) Thread.sleep(100);
        }
        Object realApps = appsField.get(main);
        List<SettingsSearch.App> many = new java.util.ArrayList<>();
        for (int i = 0; i < 8; i++) many.add(new SettingsSearch.App("com.example.zz" + i, "Zz App " + i, null));
        onMain(() -> { appsField.set(main, many); search.setText("zz app"); });
        onMain(() -> {
            ViewGroup columns = (ViewGroup) root.findViewWithTag("main-search-columns");
            int cards = 0;
            for (int i = 0; i < columns.getChildCount(); i++)
                if (String.valueOf(columns.getChildAt(i).getTag()).startsWith("main-search-app-card:")) cards++;
            TextView more = (TextView) root.findViewWithTag("main-search-more-apps");
            check(cards == 6 && more != null && more.getText().toString().startsWith("2 more apps match"),
                    "730: at most 6 app cards, then a keep-typing line (" + cards + ")");
            appsField.set(main, realApps);
            search.setText("");
        });
    }

    /** Opens {@code key}'s page from an app card: it opens searched for the app with its row outlined. */
    private void openFromCard(ViewGroup card, String key, Class<? extends Activity> page, SettingsSearch.App app)
            throws Exception {
        SettingsSearch.lastRevealed = new java.lang.ref.WeakReference<>(null);
        Instrumentation.ActivityMonitor monitor = in.addMonitor(page.getName(), null, false);
        String prefix = String.valueOf(card.getTag()).replace("main-search-app-card:", "main-search-app-row:");
        onMain(() -> card.findViewWithTag(prefix + ":" + key).performClick());
        Activity opened = in.waitForMonitorWithTimeout(monitor, 5000);
        in.removeMonitor(monitor);
        check(opened != null, "730: " + key + " opens its page");
        try {
            long until = System.currentTimeMillis() + 6000;
            while (SettingsSearch.lastRevealed.get() == null && System.currentTimeMillis() < until) Thread.sleep(100);
            onMain(() -> {
                EditText box = findEdit(opened.getWindow().getDecorView());
                check(box != null && app.label().contentEquals(box.getText()), "730: " + key + " opens searched for the app");
                View outlined = SettingsSearch.lastRevealed.get();
                check(outlined != null && outlined.getRootView() == opened.getWindow().getDecorView()
                        && findText(outlined, app.label()) != null && visible(outlined),
                        "730: " + key + " outlines the app's row");
            });
        } finally {
            in.runOnMainSync(opened::finish);
            in.waitForIdleSync();
        }
    }

    private static EditText findEdit(View view) {
        if (view instanceof EditText edit) return edit;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                EditText found = findEdit(group.getChildAt(i));
                if (found != null) return found;
            }
        return null;
    }

    /** One card per page, cards in the order of their best match; the page name inside the
     *  card, lined up with the setting names; thin lines only between rows; rows without a box of
     *  their own; matched word starts bold and blue. */
    private void groups(Activity main, View root, String query) {
        List<SettingsSearch.Entry> found = SettingsSearch.search(query);
        List<String> order = new java.util.ArrayList<>();
        for (SettingsSearch.Entry entry : found) if (!order.contains(entry.where())) order.add(entry.where());
        check(order.size() >= 3, "728: \"" + query + "\" spans several pages (" + order.size() + ")");
        SearchColumns list = (SearchColumns) root.findViewWithTag("main-search-columns");
        // Columns by window width: 1 in portrait, 2 in landscape, 3 in widescreen.
        float units = root.getWidth() / (PodUi.dp(main, 100) / 100f);
        int n = list.columns(), expected = units < 800 ? 1 : units < 1200 ? 2 : 3;
        check(n == expected, "728: " + expected + " result column(s) at " + Math.round(units) + " units wide (" + n + ")");
        int gap = PodUi.dp(main, SearchColumns.GAP_DP);
        int columnWidth = (list.getWidth() - gap * (n - 1)) / n;
        int[] bottoms = new int[n];
        int cards = 0, rows = 0;
        for (int i = 0; i < list.getChildCount(); i++) {
            if (!String.valueOf(list.getChildAt(i).getTag()).startsWith("main-search-card:")) continue;
            ViewGroup card = (ViewGroup) list.getChildAt(i);
            String page = order.get(cards);
            check(String.valueOf(card.getTag()).equals("main-search-card:" + cards) && card.getClipToOutline(),
                    "728: card " + cards + " clips its rows to its rounded corners");
            // Each card goes into the shortest column so far (leftmost on a tie): the best
            // matches run across the top row.
            int column = 0;
            for (int c = 1; c < n; c++) if (bottoms[c] < bottoms[column]) column = c;
            int top = bottoms[column] == 0 ? 0 : bottoms[column] + gap;
            check(card.getLeft() == column * (columnWidth + gap) && card.getTop() == top
                    && card.getWidth() == columnWidth,
                    "728: card " + cards + " sits in the shortest column (" + column + "), all columns one width");
            check(cards >= n || card.getTop() == 0, "728: the best " + n + " matches run across the top row");
            bottoms[column] = top + card.getHeight();
            TextView heading = (TextView) card.getChildAt(0);
            check(String.valueOf(heading.getTag()).equals("main-search-group:" + cards)
                    && page.contentEquals(heading.getText()) && heading.isAccessibilityHeading(),
                    "728: card " + cards + " starts with its page name (normal case)");
            View previous = heading;
            for (int j = 1; j < card.getChildCount(); j++) {
                View item = card.getChildAt(j);
                String tag = String.valueOf(item.getTag());
                if (tag.startsWith("main-search-result:")) {
                    check(String.valueOf(item.getContentDescription()).endsWith(", " + page),
                            "728: " + item.getContentDescription() + " sits in its own page's card");
                    check(item.getHeight() >= PodUi.dp(main, 48) - 1, "728: rows stay tall enough to tap");
                    check(((ViewGroup) item).getChildCount() == 1, "728: rows have no chevron");
                    check(previous == heading || "main-search-divider".equals(previous.getTag()),
                            "728: a thin line sits between rows, none under the page name");
                    android.graphics.drawable.Drawable look = ((android.graphics.drawable.InsetDrawable) item.getBackground())
                            .getDrawable().getCurrent();
                    check(look instanceof android.graphics.drawable.ColorDrawable cd && android.graphics.Color.alpha(cd.getColor()) == 0,
                            "728: rows have no box of their own at rest");
                    TextView title = (TextView) ((ViewGroup) ((ViewGroup) item).getChildAt(0)).getChildAt(0);
                    int[] t = new int[2], h = new int[2];
                    title.getLocationInWindow(t);
                    heading.getLocationInWindow(h);
                    check(Math.abs(t[0] + title.getPaddingLeft() - h[0] - heading.getPaddingLeft()) <= 2,
                            "728: the page name lines up with the setting names");
                    rows++;
                } else {
                    check("main-search-divider".equals(tag) && "main-search-result".regionMatches(0,
                            String.valueOf(previous.getTag()), 0, 18), "728: lines only between rows");
                }
                previous = item;
            }
            check(String.valueOf(previous.getTag()).startsWith("main-search-result:"), "728: no line after the last row");
            cards++;
        }
        check(cards == order.size() && rows == found.size(), "728: cards follow the best match, every result shown once");
        TextView title = (TextView) ((ViewGroup) ((ViewGroup) root.findViewWithTag("main-search-result:0")).getChildAt(0)).getChildAt(0);
        android.text.Spanned text = (android.text.Spanned) title.getText();
        android.text.style.ForegroundColorSpan[] blue = text.getSpans(0, text.length(), android.text.style.ForegroundColorSpan.class);
        android.text.style.StyleSpan[] bold = text.getSpans(0, text.length(), android.text.style.StyleSpan.class);
        check(blue.length > 0 && blue[0].getForegroundColor() == PodUi.SELECTED_FOCUS && bold.length > 0
                && text.subSequence(text.getSpanStart(blue[0]), text.getSpanEnd(blue[0])).toString()
                        .equalsIgnoreCase(query.substring(0, Math.min(query.length(), text.getSpanEnd(blue[0]) - text.getSpanStart(blue[0])))),
                "728: the matched start is bold and in the focus blue");
    }

    /** A one-setting card's row and a row with lines above and below, from the current results. */
    private static View[] sampleRows(View root) {
        ViewGroup columns = (ViewGroup) root.findViewWithTag("main-search-columns");
        View single = null, middle = null;
        for (int i = 0; i < columns.getChildCount(); i++) {
            ViewGroup card = (ViewGroup) columns.getChildAt(i);
            if (!String.valueOf(card.getTag()).startsWith("main-search-card:")) continue;
            if (single == null && card.getChildCount() == 2) single = card.getChildAt(1);
            if (middle == null && card.getChildCount() >= 6) middle = card.getChildAt(3);
        }
        return new View[]{single, middle};
    }

    private static void hoverRows(View root, boolean hovered) {
        for (View row : sampleRows(root)) if (row != null) row.setHovered(hovered);
    }

    /** The result highlight floats inside its card: 6 units from the card's sides, as far from
     *  the bottom edge of a one-setting card, and clear of the lines above and below a row. */
    private void highlightGaps(Activity main, View root) {
        View[] rows = sampleRows(root);
        check(rows[0] != null && rows[1] != null, "729: \"reset\" has a one-setting card and a card with 3+ settings");
        int side = PodUi.dp(main, MainActivity.RESULT_HIGHLIGHT_INSET_X_DP);
        for (View row : rows) {
            ViewGroup card = (ViewGroup) row.getParent();
            android.graphics.drawable.InsetDrawable look = (android.graphics.drawable.InsetDrawable) row.getBackground();
            look.setBounds(0, 0, row.getWidth(), row.getHeight());
            android.graphics.Rect inner = look.getDrawable().getBounds();
            int left = row.getLeft() + inner.left, right = row.getLeft() + inner.right;
            int top = row.getTop() + inner.top, bottom = row.getTop() + inner.bottom;
            check(Math.abs(left - side) <= 1 && Math.abs(card.getWidth() - right - side) <= 1,
                    "729: the highlight sits " + MainActivity.RESULT_HIGHLIGHT_INSET_X_DP + " units in from the card's sides");
            int index = card.indexOfChild(row);
            View above = card.getChildAt(index - 1);
            check(top - above.getBottom() >= PodUi.dp(main, 2), "729: a gap between the highlight and what's above it");
            if (index == card.getChildCount() - 1) {
                check(Math.abs((card.getHeight() - bottom) - (card.getWidth() - right)) <= 1,
                        "729: under a card's last row the highlight sits as far from the bottom edge as from the sides ("
                                + (card.getHeight() - bottom) + "/" + (card.getWidth() - right) + " px)");
            } else {
                View below = card.getChildAt(index + 1);
                check("main-search-divider".equals(above.getTag()) && "main-search-divider".equals(below.getTag())
                        && below.getTop() - bottom >= PodUi.dp(main, 2),
                        "729: the highlight stops short of the lines above and below");
            }
            check(row.getPaddingLeft() == PodUi.dp(main, 14), "729: the inset doesn't change the row's own padding");
        }
    }

    /** Every entry opens its page; a setting entry is found, scrolled into view and outlined. */
    private void everyEntry() throws Exception {
        for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) {
            SettingsSearch.lastRevealed = new java.lang.ref.WeakReference<>(null);
            Intent intent = new Intent(in.getTargetContext(), entry.page()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (entry.find() != null) intent.putExtra(SettingsSearch.EXTRA_FIND, entry.find());
            if (entry.hubPage() != null) intent.putExtra(SettingsSearch.EXTRA_HUB_PAGE, entry.hubPage());
            Activity page = in.startActivitySync(intent);
            Activity[] recreated = {null};
            try {
                in.waitForIdleSync();
                long until = System.currentTimeMillis() + 6000; // the page outlines for up to ~5 s
                while (entry.find() != null && SettingsSearch.lastRevealed.get() == null && System.currentTimeMillis() < until)
                    Thread.sleep(100);
                Throwable[] failure = {null};
                in.runOnMainSync(() -> {
                    try {
                        check(page.getClass() == entry.page(), "727: " + entry.title() + " opens its page");
                        if (entry.hubPage() != null) {
                            View tab = page.getWindow().getDecorView().findViewWithTag(tabOf(entry.hubPage()));
                            check(tab != null && tab.isSelected(), "727: " + entry.title() + " opens the " + entry.hubPage() + " tab");
                        }
                        if (entry.find() != null) {
                            View outlined = SettingsSearch.lastRevealed.get();
                            // On a resized emulator a page can be recreated while it opens; the
                            // live copy of the same page counts (both copies are closed below).
                            Activity owner = outlined == null ? null : activityOf(outlined);
                            if (owner != null && owner != page) recreated[0] = owner;
                            check(outlined != null && (outlined.getRootView() == page.getWindow().getDecorView()
                                            || owner != null && owner.getClass() == entry.page() && !owner.isDestroyed()),
                                    "727: " + entry.title() + " finds \"" + entry.find() + "\" on its page"
                                            + (outlined == null ? whyMissing(page, entry.find()) : ""));
                            check(visible(outlined), "727: " + entry.title() + " is scrolled into view");
                        }
                    } catch (Throwable error) { failure[0] = error; }
                });
                if (failure[0] != null) throw failure[0] instanceof Exception ex ? ex : new RuntimeException(failure[0]);
            } finally {
                in.runOnMainSync(() -> {
                    page.finish();
                    if (recreated[0] != null) recreated[0].finish();
                });
                in.waitForIdleSync();
            }
        }
    }

    /** The activity a view belongs to, or null. */
    private static Activity activityOf(View view) {
        android.content.Context context = view.getContext();
        while (context instanceof android.content.ContextWrapper wrapper) {
            if (context instanceof Activity activity) return activity;
            context = wrapper.getBaseContext();
        }
        return null;
    }

    /** The first of a find's "a|b" labels. */
    private static String firstLabel(String find) {
        int bar = find.indexOf('|');
        return bar < 0 ? find : find.substring(0, bar);
    }

    /** For a failure: where the label is (ignoring visibility), its chain, and what has focus. */
    private static String whyMissing(Activity page, String find) {
        View decor = page.getWindow().getDecorView();
        StringBuilder out = new StringBuilder(" [focus=").append(decor.findFocus() == null ? "none"
                : decor.findFocus().getClass().getSimpleName()).append(" touchMode=").append(decor.isInTouchMode());
        java.util.ArrayDeque<View> todo = new java.util.ArrayDeque<>();
        todo.add(decor);
        while (!todo.isEmpty()) {
            View v = todo.poll();
            if (v instanceof TextView text && SettingsSearch.labelMatches(text.getText(), firstLabel(find))) {
                out.append(" label w=").append(v.getWidth()).append(" chain=");
                for (View c = v; c != null; c = c.getParent() instanceof View pv ? pv : null)
                    out.append(c.getVisibility() == View.VISIBLE ? "V" : c.getVisibility() == View.GONE ? "G" : "I");
                break;
            }
            if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) todo.add(g.getChildAt(i));
        }
        return out.append("]").toString();
    }

    private static Object tabOf(String hubPage) throws Exception {
        Class<?> pageEnum = Class.forName("app.inairos.toolkit.SettingsHubActivity$Page");
        for (Object value : pageEnum.getEnumConstants()) if (value.toString().equals(hubPage)) return value;
        return null;
    }

    /** At least the top part of the view is on screen inside its window. */
    private static boolean visible(View view) {
        Rect rect = new Rect();
        return view.getGlobalVisibleRect(rect) && rect.height() >= Math.min(view.getHeight(), PodUi.dp(view.getContext(), 24));
    }

    private static TextView findText(View view, String text) {
        if (view instanceof TextView t && text.contentEquals(t.getText())) return t;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findText(group.getChildAt(i), text);
                if (found != null) return found;
            }
        return null;
    }

    /** The drawer's letter column on the main page, typing into the settings search. */
    private void sideKeys() throws Exception {
        android.content.Context target = in.getTargetContext();
        int keyboardBefore = DrawerPrefs.searchKeyboard(target);
        DrawerPrefs.setSearchKeyboard(target, DrawerPrefs.KEYBOARD_SYSTEM);
        MainActivity main = (MainActivity) in.startActivitySync(new Intent(target, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Throwable[] failure = {null};
        try {
            in.waitForIdleSync();
            View root = main.getWindow().getDecorView();
            save(root, "main-side-keys-743.png");
            in.runOnMainSync(() -> {
                try {
                    DrawerLetterRail keys = root.findViewWithTag("main-search-keys");
                    TextView hint = root.findViewWithTag("main-search-keys-hint");
                    EditText search = root.findViewWithTag("main-settings-search");
                    SearchBackspaceButton back = root.findViewWithTag("main-settings-search-backspace");
                    View box = root.findViewWithTag("main-settings-search-box");
                    View keyboard = root.findViewWithTag("main-settings-keyboard");
                    check(keys != null && keys.getVisibility() == View.VISIBLE && keys.typing()
                            && keys.letters().equals(DrawerLetterRail.ALL) && "#".equals(keys.letters().get(0)),
                            "743: System keyboard & side keys shows # and A-Z on the main page");
                    check(hint != null && hint.getVisibility() == View.VISIBLE
                            && MainActivity.SEARCH_KEYS_HINT.contentEquals(hint.getText())
                            && hint.getLayout() != null && hint.getLayout().getEllipsisCount(0) == 0,
                            "743: the hint line is shown in full");
                    check(MainActivity.SYSTEM_KEYBOARD.equals(AppDrawerActivity.SYSTEM_KEYBOARD),
                            "743: the main page's choice is called System keyboard & side keys again");
                    int[] kl = new int[2], bl = new int[2], xl = new int[2], yl = new int[2], body = new int[2];
                    keys.getLocationInWindow(kl);
                    View bodyView = ((ViewGroup) keys.getParent()).getChildAt(0);
                    bodyView.getLocationInWindow(body);
                    int width = root.getWidth();
                    check(kl[0] + keys.getWidth() <= width && width - (kl[0] + keys.getWidth()) <= PodUi.dp(main, 10)
                            && kl[0] >= body[0] + bodyView.getWidth(),
                            "743: the keys sit at the far right, right of the cards, results and their scroll rail");
                    box.getLocationInWindow(bl);
                    back.getLocationInWindow(xl);
                    keyboard.getLocationInWindow(yl);
                    check(xl[0] >= bl[0] + box.getWidth() && yl[0] >= xl[0] + back.getWidth()
                            && back.getHeight() >= PodUi.dp(main, 36) - 1,
                            "743: backspace sits between the search box and the keyboard button (36 units)");
                    // Drawn heights: backspace outline 12/24 of its box, keyboard outline 13/24 of 24 units.
                    float backInk = (back.getHeight() - back.getPaddingTop() - back.getPaddingBottom()) * 12f / 24f;
                    float keyInk = root.findViewWithTag("main-settings-keyboard-icon").getHeight() * 13f / 24f;
                    check(Math.abs(backInk - keyInk) <= PodUi.dp(main, 1),
                            "743: the backspace icon is as tall as the keyboard icon (" + backInk + "/" + keyInk + ")");
                    search.setText("");
                    check(!back.isEnabled() && back.getAlpha() < .5f, "743: backspace is dimmed while the search is empty");
                    // A real tap on the T key types it (lower case, as the keypad does).
                    tapKey(keys, "T");
                    check("t".contentEquals(search.getText()) && !search.hasFocus(),
                            "743: tapping T types t without focusing the box (no system keyboard)");
                    check(back.isEnabled() && back.getAlpha() == 1f, "743: backspace is usable once there is text");
                    java.lang.reflect.Field appsField = MainActivity.class.getDeclaredField("searchApps");
                    appsField.setAccessible(true);
                    @SuppressWarnings("unchecked") List<SettingsSearch.App> apps = (List<SettingsSearch.App>) appsField.get(main);
                    boolean consistent = true, anyDim = false;
                    for (String key : keys.letters()) {
                        String next = "t" + key.toLowerCase(java.util.Locale.ROOT);
                        boolean expected = "#".equals(key) || !SettingsSearch.search(next).isEmpty()
                                || !SettingsSearch.searchApps(apps, next).isEmpty();
                        if (keys.hasApps(key) != expected) consistent = false;
                        if (!keys.hasApps(key)) anyDim = true;
                    }
                    check(consistent && anyDim, "743: after t, keys that would find nothing are dimmed, the rest are not");
                    SettingsSearch.Finder finder = new SettingsSearch.Finder(apps);
                    for (String query : new String[]{"t", "tr", "3", "3d", "ai 3", "zz", "back", "q", "ha", "x"})
                        check(finder.finds(query) == (!SettingsSearch.search(query).isEmpty()
                                || !SettingsSearch.searchApps(apps, query).isEmpty()), "743: the key finder agrees with the search (" + query + ")");
                    String dim = null;
                    for (String key : keys.letters()) if (!keys.hasApps(key)) { dim = key; break; }
                    tapKey(keys, dim);
                    check("t".contentEquals(search.getText()), "743: a dimmed key types nothing (" + dim + ")");
                    back.performClick();
                    check(search.getText().length() == 0, "743: backspace deletes one letter");
                    tapKey(keys, "#");
                    check(keys.letters().equals(DrawerLetterRail.DIGITS) && "ABC".equals(keys.letters().get(0))
                            && search.getText().length() == 0, "743: # swaps the letters for ABC and 0-9, typing nothing");
                    main.onSearchKey("3");
                    tapKey(keys, "ABC");
                    check(keys.letters().equals(DrawerLetterRail.ALL), "743: ABC brings the letters back");
                    main.onSearchKey("D");
                    check("3d".contentEquals(search.getText()) && has(SettingsSearch.search("3d"), "Per-app AI 3D")
                            && root.findViewWithTag("main-search-results").getVisibility() == View.VISIBLE,
                            "743: # 3 ABC D types 3d and finds Per-app AI 3D");
                    search.setText("backup");
                } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw failure[0] instanceof Exception ex ? ex : new RuntimeException(failure[0]);
            in.waitForIdleSync();
            save(root, "main-side-keys-results-743.png");
            // Holding backspace keeps deleting; its release doesn't delete one more.
            SearchBackspaceButton back = root.findViewWithTag("main-settings-search-backspace");
            long down = android.os.SystemClock.uptimeMillis();
            in.runOnMainSync(() -> back.dispatchTouchEvent(android.view.MotionEvent.obtain(down, down,
                    android.view.MotionEvent.ACTION_DOWN, back.getWidth() / 2f, back.getHeight() / 2f, 0)));
            Thread.sleep(640);
            int[] held = {0};
            in.runOnMainSync(() -> {
                held[0] = ((EditText) root.findViewWithTag("main-settings-search")).length();
                back.dispatchTouchEvent(android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(),
                        android.view.MotionEvent.ACTION_UP, back.getWidth() / 2f, back.getHeight() / 2f, 0));
            });
            in.runOnMainSync(() -> {
                int after = ((EditText) root.findViewWithTag("main-settings-search")).length();
                check(held[0] <= 4 && after == held[0], "743: holding backspace keeps deleting (" + held[0]
                        + " of 6 left), the release deletes no more (" + after + ")");
                try {
                    java.lang.reflect.Method choose = MainActivity.class.getDeclaredMethod("setSearchKeyboard", int.class);
                    choose.setAccessible(true);
                    choose.invoke(main, DrawerPrefs.KEYBOARD_KEYPAD);
                    check(root.findViewWithTag("main-search-keys").getVisibility() == View.GONE
                            && root.findViewWithTag("main-search-keys-hint").getVisibility() == View.GONE,
                            "743: the built-in keypad hides the side keys and their hint");
                    choose.invoke(main, DrawerPrefs.KEYBOARD_SYSTEM_ONLY);
                    EditText box = root.findViewWithTag("main-settings-search");
                    check(root.findViewWithTag("main-search-keys").getVisibility() == View.GONE
                            && root.findViewWithTag("main-search-keys-hint").getVisibility() == View.GONE
                            && box.getShowSoftInputOnFocus() && !main.searchKeypadShown(),
                            "745: System keyboard alone: no side keys or hint, the box opens the system keyboard");
                    choose.invoke(main, DrawerPrefs.KEYBOARD_SYSTEM);
                    check(root.findViewWithTag("main-search-keys").getVisibility() == View.VISIBLE
                            && root.findViewWithTag("main-search-keys-hint").getVisibility() == View.VISIBLE,
                            "743: System keyboard & side keys brings them back");
                    ((EditText) root.findViewWithTag("main-settings-search")).setText("");
                    // System keyboard alone for the edge checks below.
                    choose.invoke(main, DrawerPrefs.KEYBOARD_SYSTEM_ONLY);
                } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw failure[0] instanceof Exception ex ? ex : new RuntimeException(failure[0]);
            in.waitForIdleSync();
            save(root, "main-system-only-745.png");
            // Without side keys the edges are as before 743: cards that fit have equal side
            // gaps, and results run from the search box's left edge to the keyboard button's right.
            in.runOnMainSync(() -> {
                try {
                    java.lang.reflect.Field scrollField = MainActivity.class.getDeclaredField("mainScroll");
                    scrollField.setAccessible(true);
                    android.widget.ScrollView scroll = (android.widget.ScrollView) scrollField.get(main);
                    ViewGroup cards = (ViewGroup) scroll.getChildAt(0);
                    boolean scrolls = cards.getHeight() > scroll.getHeight() - scroll.getPaddingTop() - scroll.getPaddingBottom();
                    View first = cards.getChildAt(0), last = cards.getChildAt(cards.getChildCount() - 1);
                    int[] fl = new int[2], ll = new int[2];
                    first.getLocationInWindow(fl);
                    last.getLocationInWindow(ll);
                    int leftGap = fl[0], rightGap = root.getWidth() - (ll[0] + last.getWidth());
                    if (!scrolls) check(Math.abs(leftGap - rightGap) <= 2,
                            "745: System keyboard alone: cards have equal side gaps (" + leftGap + "/" + rightGap + ")");
                    else check(scroll.getPaddingRight() == PodUi.dp(main, ScrollRailMetrics.PAGE_GUTTER),
                            "745: System keyboard alone: scrolling cards keep the usual rail room");
                    ((EditText) root.findViewWithTag("main-settings-search")).setText("backup");
                } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw failure[0] instanceof Exception ex ? ex : new RuntimeException(failure[0]);
            in.waitForIdleSync();
            save(root, "main-system-only-results-745.png");
            in.runOnMainSync(() -> {
                try {
                    View box = root.findViewWithTag("main-settings-search-box");
                    View keyboard = root.findViewWithTag("main-settings-keyboard");
                    View columns = root.findViewWithTag("main-search-columns");
                    int[] b = new int[2], k = new int[2], c = new int[2];
                    box.getLocationInWindow(b);
                    keyboard.getLocationInWindow(k);
                    columns.getLocationInWindow(c);
                    check(Math.abs(c[0] - b[0]) <= 2 && Math.abs(c[0] + columns.getWidth() - k[0] - keyboard.getWidth()) <= 2,
                            "745: System keyboard alone: results run from the box's left edge to the keyboard button's right ("
                                    + c[0] + "/" + b[0] + ", " + (c[0] + columns.getWidth()) + "/" + (k[0] + keyboard.getWidth()) + ")");
                    ((EditText) root.findViewWithTag("main-settings-search")).setText("");
                    java.lang.reflect.Method choose = MainActivity.class.getDeclaredMethod("setSearchKeyboard", int.class);
                    choose.setAccessible(true);
                    choose.invoke(main, DrawerPrefs.KEYBOARD_SYSTEM);
                } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw failure[0] instanceof Exception ex ? ex : new RuntimeException(failure[0]);
        } finally {
            DrawerPrefs.setSearchKeyboard(target, keyboardBefore);
            main.finish();
            in.waitForIdleSync();
        }
    }

    /** A real tap (down, then up) on {@code key} of the side keys. */
    private static void tapKey(DrawerLetterRail keys, String key) {
        int index = keys.letters().indexOf(key);
        float x = keys.getWidth() / 2f, y = keys.centreOf(index);
        long now = android.os.SystemClock.uptimeMillis();
        android.view.MotionEvent downEvent = android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_DOWN, x, y, 0);
        android.view.MotionEvent upEvent = android.view.MotionEvent.obtain(now, now + 40, android.view.MotionEvent.ACTION_UP, x, y, 0);
        keys.dispatchTouchEvent(downEvent);
        keys.dispatchTouchEvent(upEvent);
        downEvent.recycle();
        upEvent.recycle();
    }

    private void save(View root, String name) throws Exception {
        Bitmap[] bitmap = {null};
        in.runOnMainSync(() -> {
            bitmap[0] = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
            root.draw(new Canvas(bitmap[0]));
        });
        try (FileOutputStream out = new FileOutputStream(new java.io.File(in.getTargetContext().getExternalFilesDir(null), name))) {
            bitmap[0].compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        bitmap[0].recycle();
    }
}
