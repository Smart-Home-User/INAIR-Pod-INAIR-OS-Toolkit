package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * What an external-display shortcut opens. Apps (as before), one exported activity of
 * an app, or one of an app's launcher shortcuts (listed by the helper). Activities and shortcuts
 * are grouped under their app and listed flat while searching. Choosing changes nothing until
 * the caller saves it.
 */
final class LaunchTargetPicker {
    enum Tab { APPS, ACTIVITIES, SHORTCUTS }

    private static final int ROW_TEXT = Color.rgb(220, 225, 233);
    private static final int MAX_FLAT_RESULTS = 150;

    /** One activity or shortcut row. */
    private record Entry(LaunchTarget target, String appLabel, String label, String detail) {}

    /** Mutable picker state, touched on the main thread only. */
    private static final class State {
        Tab tab;
        List<Entry> activities;
        boolean activitiesLoading;
        List<Entry> shortcuts;
        boolean shortcutsLoading, shortcutsUnavailable;
        String expanded;
        boolean finished;
    }

    static Dialog show(Activity activity, String title, String selectedValue, Consumer<String> chosen) {
        return show(activity, title, selectedValue, chosen, false);
    }

    static Dialog showShortcuts(Activity activity, String selectedValue, Consumer<String> chosen) {
        return show(activity, "Choose shortcut", selectedValue, chosen, true);
    }

    interface ShortcutSource {
        void list(Consumer<List<LaunchTarget>> callback);
    }

    private static Dialog show(Activity activity, String title, String selectedValue, Consumer<String> chosen,
            boolean shortcutsOnly) {
        return show(activity, title, selectedValue, chosen, shortcutsOnly,
                callback -> PrivilegeBridge.get(activity).listLauncherShortcuts(callback));
    }

    static Dialog show(Activity activity, String title, String selectedValue, Consumer<String> chosen,
            boolean shortcutsOnly, ShortcutSource shortcuts) {
        PackageManager manager = activity.getPackageManager();
        LaunchTarget selected = LaunchTarget.parse(selectedValue);
        List<LauncherAppPicker.App> apps = LauncherAppPicker.installedLaunchers(manager, 0);
        State state = new State();
        state.tab = selected == null || selected.kind == LaunchTarget.Kind.APP ? Tab.APPS
                : selected.kind == LaunchTarget.Kind.ACTIVITY ? Tab.ACTIVITIES : Tab.SHORTCUTS;
        if (shortcutsOnly) state.tab = Tab.SHORTCUTS;
        if (selected != null && selected.kind != LaunchTarget.Kind.APP) state.expanded = selected.packageName;

        Dialog dialog = new SearchKeyboard.SearchDialog(activity);
        AppIconLoader icons = new AppIconLoader(activity);
        ExecutorService loader = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "ToolkitLaunchTargetPicker");
            thread.setDaemon(true);
            return thread;
        });
        dialog.setOnDismissListener(closed -> {
            state.finished = true;
            icons.close();
            loader.shutdownNow();
        });
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = column(activity);
        card.setPadding(dp(activity, 18), dp(activity, 16), dp(activity, 18), dp(activity, 14));
        card.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL, PodUi.PAGE_CARD_BORDER, 20, activity));

        TextView heading = PodUi.readingText(activity, title, 19f, PodUi.TEXT);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        card.addView(heading, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout tabs = new LinearLayout(activity);
        PodUi.styleSegmentTrack(tabs, true, GlassSurface.FILL);  // The shared slim tab track
        List<TextView> tabViews = new ArrayList<>();
        LinearLayout.LayoutParams tabsParams = new LinearLayout.LayoutParams(-1, dp(activity, 48));
        tabsParams.topMargin = dp(activity, 8);
        if (!shortcutsOnly) card.addView(tabs, tabsParams);

        TextView count = PodUi.readingText(activity, "", 13f, PodUi.SECONDARY);
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(-1, -2);
        countParams.topMargin = dp(activity, 8);
        card.addView(count, countParams);

        LinearLayout searchBox = new LinearLayout(activity);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setPadding(dp(activity, 12), 0, dp(activity, 12), 0);
        searchBox.setBackground(GlassSurface.field(activity, 12));  // The see-through field of the other pickers
        ImageView searchIcon = new ImageView(activity);
        searchIcon.setImageResource(android.R.drawable.ic_menu_search);
        searchIcon.setColorFilter(PodUi.SECONDARY);
        searchIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        searchBox.addView(searchIcon, new LinearLayout.LayoutParams(dp(activity, 22), dp(activity, 22)));
        EditText search = new EditText(activity);
        search.setSingleLine(true);
        search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(activity, 15));
        search.setTextColor(PodUi.TEXT);
        search.setHintTextColor(PodUi.SECONDARY);
        SearchImeSupport.configure(search, EditorInfo.IME_ACTION_SEARCH);
        search.setBackgroundColor(Color.TRANSPARENT);
        search.setPadding(dp(activity, 10), 0, 0, 0);
        searchBox.addView(search, new LinearLayout.LayoutParams(0, dp(activity, 48), 1f));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, -2);
        searchParams.topMargin = dp(activity, 10);
        searchParams.bottomMargin = dp(activity, 8);
        card.addView(searchBox, searchParams);

        ToolkitScrollView scroll = new ToolkitScrollView(activity);
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.SURFACE_RAISED, PodUi.BORDER, PodUi.BLUE);
        scroll.setTopEdgeDivider(true, 0, 0, PodUi.CONTROL_BORDER);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout rows = column(activity);
        scroll.addView(rows, new android.widget.FrameLayout.LayoutParams(-1, -2));
        card.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        SearchImeSupport.collapseAboveResults(search, scroll, count);
        // Landscape and widescreen list Activities and Shortcuts in two panes: apps on the left, the
        // chosen app's activities or shortcuts on the right (1 or 2 columns). Each pane scrolls on its own.
        int columns = PickerSizing.columns(activity);
        Panes panes = new Panes(activity);
        panes.root.setVisibility(View.GONE);
        card.addView(panes.root, new LinearLayout.LayoutParams(-1, 0, 1f));

        View divider = new View(activity);
        divider.setBackgroundColor(PodUi.CONTROL_BORDER);
        divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, dp(activity, 1));
        dividerParams.topMargin = dp(activity, 12);
        card.addView(divider, dividerParams);
        Button remembered = PodUi.button(activity, "", false);
        remembered.setMinHeight(dp(activity, 48));
        LinearLayout.LayoutParams rememberedParams = new LinearLayout.LayoutParams(-1, -2);
        rememberedParams.topMargin = dp(activity, 10);
        card.addView(remembered, rememberedParams);
        Button cancel = PodUi.button(activity, "Cancel", false);
        cancel.setTag("launch-target-cancel");
        cancel.setMinHeight(dp(activity, 48));
        cancel.setOnClickListener(view -> dialog.dismiss());
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(-1, -2);
        cancelParams.topMargin = dp(activity, 8);
        card.addView(cancel, cancelParams);

        Consumer<LaunchTarget> choose = target -> {
            if (state.finished || !dialog.isShowing() || target == null) return;
            state.finished = true;
            dialog.dismiss();
            if (!activity.isFinishing() && !activity.isDestroyed()) chosen.accept(target.encode());
        };
        Runnable[] render = new Runnable[1];
        render[0] = () -> {
            for (TextView tab : tabViews) tab.setSelected(tab.getTag() == state.tab);
            search.setHint(switch (state.tab) {
                case APPS -> "Search apps by name...";
                case ACTIVITIES -> "Search activities or apps...";
                case SHORTCUTS -> "Search shortcuts or apps...";
            });
            // The visible hint ends in "..."; the spoken label doesn't.
            search.setContentDescription(search.getHint().toString().replace("...", ""));
            List<String> allowed = state.tab == Tab.SHORTCUTS
                    ? LaunchPermissions.alwaysAllowedPackages(activity) : List.of();
            remembered.setVisibility(allowed.isEmpty() ? View.GONE : View.VISIBLE);
            remembered.setText("Opens without asking (" + allowed.size() + ")");
            rows.removeAllViews();
            panes.show(false, scroll);
            String query = search.getText().toString();
            switch (state.tab) {
                case APPS -> renderApps(activity, icons, rows, count, apps, query, selected, choose);
                case ACTIVITIES -> {
                    if (state.activities == null) {
                        message(activity, rows, "Loading activities…");
                        count.setText("");
                        if (!state.activitiesLoading) {
                            state.activitiesLoading = true;
                            loader.execute(() -> {
                                List<Entry> loaded = loadActivities(manager);
                                activity.runOnUiThread(() -> {
                                    if (state.finished) return;
                                    state.activities = loaded;
                                    render[0].run();
                                });
                            });
                        }
                    } else renderGroups(activity, icons, rows, count, state, state.activities, query,
                            selected, choose, "activity", "activities", render[0],
                            "No exported activities are available.", columns >= 2 ? panes : null, scroll);
                }
                case SHORTCUTS -> {
                    if (state.shortcutsUnavailable) {
                        count.setText("");
                        message(activity, rows, "Connect Shizuku or root in Toolkit to list app shortcuts.");
                    } else if (state.shortcuts == null) {
                        count.setText("");
                        message(activity, rows, "Loading shortcuts…");
                        if (!state.shortcutsLoading) {
                            state.shortcutsLoading = true;
                            shortcuts.list(list -> {
                                if (state.finished) return;
                                if (list == null) state.shortcutsUnavailable = true;
                                else state.shortcuts = shortcutEntries(manager, list);
                                render[0].run();
                            });
                        }
                    } else renderGroups(activity, icons, rows, count, state, state.shortcuts, query,
                            selected, choose, "shortcut", "shortcuts", render[0],
                            "No app shortcuts were found.", columns >= 2 ? panes : null, scroll);
                }
            }
            scroll.scrollTo(0, 0);
        };
        remembered.setOnClickListener(view -> showRemembered(activity, render[0]));
        for (Tab tab : Tab.values()) {
            TextView view = PodUi.text(activity, switch (tab) {
                case APPS -> "Apps";
                case ACTIVITIES -> "Activities";
                case SHORTCUTS -> "Shortcuts";
            }, 14f, PodUi.SECONDARY);
            view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            view.setTextColor(PodUi.segmentText());
            view.setBackground(PodUi.trackSegmentBackground(activity, 17, 7));
            view.setDefaultFocusHighlightEnabled(false);
            view.setGravity(Gravity.CENTER);
            view.setClickable(true);
            view.setFocusable(true);
            view.setTag(tab);
            view.setOnClickListener(clicked -> {
                if (state.tab == tab) return;
                state.tab = tab;
                search.setText("");
                render[0].run();
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            params.setMarginStart(tabViews.isEmpty() ? 0 : dp(activity, 2));
            tabs.addView(view, params);
            tabViews.add(view);
        }
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                render[0].run();
            }
            @Override public void afterTextChanged(Editable value) {}
        });
        render[0].run();
        card.setFocusableInTouchMode(true);
        card.requestFocus();
        SearchKeyboard.wrapContents(card, search);
        dialog.setContentView(card);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setTitle(title);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            // 1, 2 or 3 columns wide; never taller than the room below the window's top bar (its Cancel
            // button was cut off on a 1080 px tall window).
            PickerSizing.apply(activity, window, columns, dp(activity, 700), 700);
            PodUi.immersive(window.getDecorView());
        }
        return dialog;
    }

    /** "12 activities in 5 apps" (one place for the one-list and two-pane counts). */
    private static String summary(int count, String singular, String plural, String apps) {
        return count + " " + (count == 1 ? singular : plural) + " in " + apps;
    }

    /** The Automations page's search: every typed word starts some word of the name, in any order. */
    static boolean matches(String text, String query) {
        List<String> words = SettingsSearch.words(query == null ? "" : query);
        return words.isEmpty() || SettingsSearch.wordStarts(text == null ? "" : text, words);
    }

    private static void renderApps(Activity activity, AppIconLoader icons, LinearLayout rows,
            TextView count, List<LauncherAppPicker.App> apps, String query, LaunchTarget selected,
            Consumer<LaunchTarget> choose) {
        int matches = 0;
        // 1, 2 or 3 columns, like the Choose app picker.
        AppRowGrid grid = new AppRowGrid(activity);
        grid.setTag("launch-target-app-grid");
        rows.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        for (LauncherAppPicker.App app : apps) {
            if (!matches(app.label(), query)) continue;
            LaunchTarget target = LaunchTarget.app(app.packageName());
            if (target == null) continue;
            matches++;
            grid.addView(appRow(activity, icons, app.packageName(), app.label(),
                    null, target.equals(selected), () -> choose.accept(target)),
                    new ViewGroup.LayoutParams(-1, -2));
        }
        count.setText(query.trim().isEmpty()
                ? apps.size() + (apps.size() == 1 ? " app" : " apps")
                : matches + " of " + apps.size() + " apps");
        if (matches == 0) message(activity, rows, apps.isEmpty() ? "No launchable apps are available."
                : "No app names match that search.");
    }

    /**
     * Grouped by app when not searching (in two panes when {@code panes} is given); flat (capped, in columns)
     * while searching.
     */
    private static void renderGroups(Activity activity, AppIconLoader icons, LinearLayout rows,
            TextView count, State state, List<Entry> entries, String query, LaunchTarget selected,
            Consumer<LaunchTarget> choose, String singular, String plural, Runnable rerender,
            String emptyText, Panes panes, View list) {
        Map<String, List<Entry>> groups = new LinkedHashMap<>();
        for (Entry entry : entries)
            groups.computeIfAbsent(entry.target().packageName, key -> new ArrayList<>()).add(entry);
        String apps = groups.size() + (groups.size() == 1 ? " app" : " apps");
        if (entries.isEmpty()) {
            count.setText("");
            message(activity, rows, emptyText);
            return;
        }
        if (query.trim().isEmpty() && panes != null) {
            count.setText(summary(entries.size(), singular, plural, apps));
            if (state.expanded == null || !groups.containsKey(state.expanded))
                state.expanded = groups.keySet().iterator().next();
            panes.show(true, list);
            panes.left.removeAllViews();
            panes.right.removeAllViews();
            for (Map.Entry<String, List<Entry>> group : groups.entrySet()) {
                String pkg = group.getKey();
                List<Entry> items = group.getValue();
                View appRow = appRow(activity, icons, pkg, items.get(0).appLabel(), items.size() + "  ›",
                        pkg.equals(state.expanded), () -> {
                            if (pkg.equals(state.expanded)) return;
                            state.expanded = pkg;
                            rerender.run();
                            panes.rightScroll.scrollTo(0, 0);
                        });
                appRow.setTag("launch-target-pane-app-" + pkg);
                addRow(activity, panes.left, panes.left.getChildCount(), appRow);
            }
            List<Entry> shown = groups.get(state.expanded);
            TextView title = PodUi.readingText(activity, shown.get(0).appLabel(), 15f, ROW_TEXT);
            title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            title.setAccessibilityHeading(true);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setCompoundDrawablePadding(dp(activity, 8));
            icons.bindStart(title, state.expanded, dp(activity, 24));
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            title.setTag("launch-target-pane-title");
            title.setPaddingRelative(dp(activity, 4), dp(activity, 4), dp(activity, 4), dp(activity, 8));
            panes.right.addView(title, new LinearLayout.LayoutParams(-1, -2));
            if (state.tab == Tab.SHORTCUTS) {
                panes.right.addView(shortcutRows(activity, icons, shown, selected, choose, false));
                return;
            }
            AppRowGrid grid = new AppRowGrid(activity);
            grid.setTag("launch-target-pane-items");
            for (Entry entry : shown)
                grid.addView(itemRow(activity, icons, entry, false, false, entry.target().equals(selected),
                        () -> choose.accept(entry.target())), new ViewGroup.LayoutParams(-1, -2));
            panes.right.addView(grid, new LinearLayout.LayoutParams(-1, -2));
            return;
        }
        if (query.trim().isEmpty()) {
            count.setText(summary(entries.size(), singular, plural, apps));
            int index = 0;
            for (Map.Entry<String, List<Entry>> group : groups.entrySet()) {
                String pkg = group.getKey();
                boolean open = pkg.equals(state.expanded);
                List<Entry> items = group.getValue();
                addRow(activity, rows, index++, appRow(activity, icons, pkg, items.get(0).appLabel(),
                        items.size() + (open ? "  ⌄" : "  ›"), false, () -> {
                            state.expanded = open ? null : pkg;
                            rerender.run();
                        }));
                if (!open) continue;
                if (state.tab == Tab.SHORTCUTS) {
                    addRow(activity, rows, index++, shortcutRows(activity, icons, items, selected, choose, true));
                    continue;
                }
                for (Entry entry : items)
                    addRow(activity, rows, index++, itemRow(activity, icons, entry, false, true,
                            entry.target().equals(selected), () -> choose.accept(entry.target())));
            }
            return;
        }
        int matches = 0;
        // Results in 1, 2 or 3 columns; any word of the name or its app's name, in any order.
        AppRowGrid grid = new AppRowGrid(activity);
        grid.setTag("launch-target-results");
        rows.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        for (Entry entry : entries) {
            if (!matches(entry.label() + " " + entry.appLabel(), query)) continue;
            if (matches >= MAX_FLAT_RESULTS) { matches++; continue; }
            matches++;
            grid.addView(itemRow(activity, icons, entry, true, false, entry.target().equals(selected),
                    () -> choose.accept(entry.target())), new ViewGroup.LayoutParams(-1, -2));
        }
        count.setText(matches > MAX_FLAT_RESULTS
                ? "Showing " + MAX_FLAT_RESULTS + " of " + matches + " matches"
                : matches + " of " + entries.size() + " " + plural);
        if (matches == 0) message(activity, rows, "Nothing matches that search.");
    }

    private static LinearLayout shortcutRows(Activity activity, AppIconLoader icons, List<Entry> entries,
            LaunchTarget selected, Consumer<LaunchTarget> choose, boolean underApp) {
        LinearLayout list = column(activity);
        list.setTag("launch-target-shortcuts");
        if (underApp) list.setPaddingRelative(dp(activity, 12), 0, 0, 0);
        GradientDrawable divider = new GradientDrawable();
        divider.setColor(PodUi.CONTROL_BORDER);
        divider.setSize(1, dp(activity, 1));
        list.setDividerDrawable(divider);
        list.setDividerPadding(dp(activity, 12));
        list.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        for (Entry entry : entries) {
            View row = itemRow(activity, icons, entry, false, false, entry.target().equals(selected),
                    () -> choose.accept(entry.target()));
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        return list;
    }

    /** The two panes (apps, then the chosen app's activities or shortcuts), each with its own scroll. */
    private static final class Panes {
        final LinearLayout root, left, right;
        final ToolkitScrollView leftScroll, rightScroll;

        Panes(Activity activity) {
            root = new LinearLayout(activity);
            root.setTag("launch-target-panes");
            root.setOrientation(LinearLayout.HORIZONTAL);
            leftScroll = paneScroll(activity);
            left = column(activity);
            left.setTag("launch-target-pane-apps");
            leftScroll.addView(left, new android.widget.FrameLayout.LayoutParams(-1, -2));
            root.addView(leftScroll, new LinearLayout.LayoutParams(dp(activity, 280), -1));
            rightScroll = paneScroll(activity);
            right = column(activity);
            right.setTag("launch-target-pane-right");
            rightScroll.addView(right, new android.widget.FrameLayout.LayoutParams(-1, -2));
            LinearLayout.LayoutParams rightParams = new LinearLayout.LayoutParams(0, -1, 1f);
            rightParams.setMarginStart(dp(activity, 12));
            root.addView(rightScroll, rightParams);
        }

        /** Shows the panes (or the one list) in the card's results area. */
        void show(boolean panes, View list) {
            root.setVisibility(panes ? View.VISIBLE : View.GONE);
            list.setVisibility(panes ? View.GONE : View.VISIBLE);
        }

        private static ToolkitScrollView paneScroll(Activity activity) {
            ToolkitScrollView scroll = new ToolkitScrollView(activity);
            scroll.setAdaptiveRailGutter(true);
            scroll.setPalette(PodUi.SURFACE_RAISED, PodUi.BORDER, PodUi.BLUE);
            scroll.setTopEdgeDivider(true, 0, 0, PodUi.CONTROL_BORDER);
            scroll.setHorizontalScrollBarEnabled(false);
            return scroll;
        }
    }

    /** Exported, enabled activities that need no permission, from every app except Toolkit. */
    private static List<Entry> loadActivities(PackageManager manager) {
        List<Entry> entries = new ArrayList<>();
        List<PackageInfo> packages;
        try {
            packages = manager.getInstalledPackages(PackageManager.GET_ACTIVITIES);
        } catch (RuntimeException unavailable) {
            return entries;
        }
        for (PackageInfo info : packages) {
            if (Thread.currentThread().isInterrupted()) break;
            ApplicationInfo app = info.applicationInfo;
            if (app == null || !app.enabled || info.activities == null
                    || BuildConfig.APPLICATION_ID.equals(info.packageName)) continue;
            String appLabel = String.valueOf(app.loadLabel(manager));
            for (ActivityInfo activity : info.activities) {
                if (!activity.exported || !activity.isEnabled() || activity.permission != null) continue;
                LaunchTarget target = LaunchTarget.activity(info.packageName, activity.name);
                if (target == null) continue;
                String simple = activity.name.substring(activity.name.lastIndexOf('.') + 1);
                boolean ownLabel = activity.labelRes != 0 || activity.nonLocalizedLabel != null;
                String label = ownLabel ? String.valueOf(activity.loadLabel(manager)) : simple;
                if (label.isBlank()) label = simple;
                entries.add(new Entry(target, appLabel, label, ownLabel ? simple : null));
            }
        }
        entries.sort(Comparator.comparing((Entry e) -> e.appLabel(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(Entry::label, String.CASE_INSENSITIVE_ORDER));
        return entries;
    }

    private static List<Entry> shortcutEntries(PackageManager manager, List<LaunchTarget> shortcuts) {
        Map<String, String> labels = new HashMap<>();
        List<Entry> entries = new ArrayList<>();
        for (LaunchTarget target : shortcuts) {
            if (BuildConfig.APPLICATION_ID.equals(target.packageName)) continue;
            String appLabel = labels.computeIfAbsent(target.packageName, pkg -> {
                try {
                    return String.valueOf(manager.getApplicationLabel(manager.getApplicationInfo(pkg, 0)));
                } catch (Exception missing) {
                    return null;
                }
            });
            if (appLabel == null) continue;
            entries.add(new Entry(target, appLabel, target.label.isEmpty() ? target.name : target.label, null));
        }
        entries.sort(Comparator.comparing((Entry e) -> e.appLabel(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(Entry::label, String.CASE_INSENSITIVE_ORDER));
        return entries;
    }

    /** Apps the user chose "Always allow" for; tapping one makes it ask again. */
    private static void showRemembered(Activity activity, Runnable changed) {
        List<String> packages = LaunchPermissions.alwaysAllowedPackages(activity);
        if (packages.isEmpty()) { changed.run(); return; }
        PackageManager manager = activity.getPackageManager();
        String[] names = new String[packages.size()];
        for (int i = 0; i < names.length; i++) {
            try {
                names[i] = String.valueOf(manager.getApplicationLabel(
                        manager.getApplicationInfo(packages.get(i), 0)));
            } catch (Exception missing) {
                names[i] = packages.get(i);
            }
        }
        AlertDialog dialog = ToolkitDialog.builder(activity)
                .setTitle("Opens without asking")
                .setItems(names, (shown, which) -> {
                    LaunchPermissions.forget(activity, packages.get(which));
                    Toast.makeText(activity, names[which] + " will ask again", Toast.LENGTH_SHORT).show();
                    changed.run();
                })
                .setNegativeButton("Close", null)
                .create();
        dialog.show();
    }

    private static void addRow(Activity activity, LinearLayout rows, int index, View row) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        if (index > 0) params.topMargin = dp(activity, 6);
        rows.addView(row, params);
    }

    private static void message(Activity activity, LinearLayout rows, String text) {
        TextView empty = PodUi.readingText(activity, text, 14f, PodUi.SECONDARY);
        empty.setPadding(dp(activity, 12), dp(activity, 22), dp(activity, 12), dp(activity, 22));
        rows.addView(empty, new LinearLayout.LayoutParams(-1, -2));
    }

    private static View appRow(Activity activity, AppIconLoader icons, String packageName,
            String label, String trailing, boolean selected, Runnable click) {
        LinearLayout row = baseRow(activity, selected, false);
        row.setContentDescription(label + (trailing != null ? ", " + trailing.replaceAll("[^0-9]", "")
                + " items" : selected ? ", selected" : ", choose"));
        ImageView icon = new ImageView(activity);
        icons.bind(icon, packageName);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(icon, new LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 36)));
        TextView name = PodUi.readingText(activity, label, 15f, selected ? PodUi.TEXT : ROW_TEXT);
        name.setTypeface(Typeface.create(selected ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1f);
        nameParams.setMarginStart(dp(activity, 12));
        row.addView(name, nameParams);
        if (trailing != null) {
            TextView side = PodUi.text(activity, trailing, 15f, PodUi.SECONDARY);
            side.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams sideParams = new LinearLayout.LayoutParams(-2, -2);
            sideParams.setMarginStart(dp(activity, 8));
            row.addView(side, sideParams);
        } else if (selected) addCheck(activity, row);
        row.setOnClickListener(view -> click.run());
        return row;
    }

    /** {@code indent}: under its app in the one list (not in the right pane, which names its app). */
    private static View itemRow(Activity activity, AppIconLoader icons, Entry entry, boolean showApp, boolean indent, boolean selected,
            Runnable click) {
        boolean flat = !showApp && entry.target().kind == LaunchTarget.Kind.SHORTCUT;
        LinearLayout row = baseRow(activity, selected, flat);
        if (indent) row.setPaddingRelative(dp(activity, 60), row.getPaddingTop(),
                row.getPaddingEnd(), row.getPaddingBottom());
        String detail = showApp ? entry.appLabel() + (entry.detail() == null ? "" : " · " + entry.detail())
                : entry.detail();
        row.setContentDescription(entry.label() + (detail == null ? "" : ", " + detail)
                + (selected ? ", selected" : ", choose"));
        LinearLayout text = column(activity);
        TextView name = PodUi.readingText(activity, entry.label(), 15f, selected ? PodUi.TEXT : ROW_TEXT);
        name.setTypeface(Typeface.create(selected ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(name, new LinearLayout.LayoutParams(-1, -2));
        if (detail != null && !detail.isEmpty()) {
            TextView sub = PodUi.readingText(activity, detail, 12.5f, PodUi.SECONDARY);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            if (showApp) {
                sub.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                sub.setCompoundDrawablePadding(dp(activity, 6));
                icons.bindStart(sub, entry.target().packageName, dp(activity, 20));
            }
            text.addView(sub, new LinearLayout.LayoutParams(-1, -2));
        }
        text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        if (selected) addCheck(activity, row);
        row.setOnClickListener(view -> click.run());
        return row;
    }

    private static LinearLayout baseRow(Activity activity, boolean selected, boolean flat) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(activity, flat ? 48 : 56));
        row.setPadding(dp(activity, 12), dp(activity, 7), dp(activity, 12), dp(activity, 7));
        row.setClickable(true);
        row.setFocusable(true);
        row.setSelected(selected);
        row.setDefaultFocusHighlightEnabled(false);
        row.setBackground(flat ? PodUi.hoverFace(activity, 8) : LauncherAppPicker.rowBackground(activity));
        return row;
    }

    private static void addCheck(Activity activity, LinearLayout row) {
        TextView check = PodUi.readingText(activity, "✓", 20f, PodUi.BLUE);
        check.setGravity(Gravity.CENTER);
        check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(activity, 24), dp(activity, 24));
        params.setMarginStart(dp(activity, 8));
        row.addView(check, params);
    }

    private static LinearLayout column(Activity activity) {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private static int dp(Activity activity, float amount) { return PodUi.dp(activity, amount); }

    private LaunchTargetPicker() {}
}
