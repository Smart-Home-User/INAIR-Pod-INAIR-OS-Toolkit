package app.inairos.toolkit;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Launcher-package chooser; selection changes no shortcut until its caller accepts it. */
final class LauncherAppPicker {
    private static final int ROW = PodUi.CONTROL_FILL;
    private static final int ROW_BORDER = PodUi.CONTROL_BORDER;
    private static final int ROW_TEXT = Color.rgb(220, 225, 233);

    record App(String packageName, String label) {}

    static Dialog show(Activity activity, String title, String selectedPackage, int flags,
            Consumer<String> chosen) {
        return show(activity, title, selectedPackage, flags, List.of(), chosen);
    }

    static Dialog show(Activity activity, String title, String selectedPackage, int flags,
            List<App> additionalApps, Consumer<String> chosen) {
        return show(activity, title, selectedPackage, flags, additionalApps, Map.of(), chosen);
    }

    /** {@code notes}: a grey line under some apps (for example "Has an automation"). */
    static Dialog show(Activity activity, String title, String selectedPackage, int flags,
            List<App> additionalApps, Map<String, String> notes, Consumer<String> chosen) {
        PackageManager manager = activity.getPackageManager();
        Map<String, App> byPackage = new LinkedHashMap<>();
        for (App app : installedLaunchers(manager, flags)) byPackage.put(app.packageName, app);
        for (App app : additionalApps) byPackage.putIfAbsent(app.packageName, app);
        List<App> apps = new ArrayList<>(byPackage.values());
        apps.sort(Comparator.comparing(App::label, String.CASE_INSENSITIVE_ORDER));
        Dialog dialog = new SearchKeyboard.SearchDialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = column(activity);
        card.setPadding(dp(activity, 18), dp(activity, 16),
                dp(activity, 18), dp(activity, 14));
        card.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL,
                PodUi.PAGE_CARD_BORDER, 20, activity));

        TextView heading = PodUi.readingText(activity, title, 19f, PodUi.TEXT);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        card.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        TextView count = PodUi.readingText(activity, "", 13f, PodUi.SECONDARY);
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(-1, -2);
        countParams.topMargin = dp(activity, 3);
        card.addView(count, countParams);

        LinearLayout searchBox = new LinearLayout(activity);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setPadding(dp(activity, 12), 0, dp(activity, 12), 0);
        searchBox.setBackground(PodUi.roundRect(ROW, PodUi.BORDER, 12, activity));
        ImageView searchIcon = new ImageView(activity);
        searchIcon.setImageResource(android.R.drawable.ic_menu_search);
        searchIcon.setColorFilter(PodUi.SECONDARY);
        searchIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        searchBox.addView(searchIcon, new LinearLayout.LayoutParams(
                dp(activity, 22), dp(activity, 22)));
        EditText search = new EditText(activity);
        search.setSingleLine(true);
        search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(activity, 15));
        search.setTextColor(PodUi.TEXT);
        search.setHintTextColor(PodUi.SECONDARY);
        search.setHint("Search apps by name...");
        search.setContentDescription("Search apps by name");
        SearchImeSupport.configure(search, EditorInfo.IME_ACTION_SEARCH);
        search.setBackgroundColor(Color.TRANSPARENT);
        search.setPadding(dp(activity, 10), 0, 0, 0);
        searchBox.addView(search, new LinearLayout.LayoutParams(0, dp(activity, 48), 1f));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, -2);
        searchParams.topMargin = dp(activity, 14);
        searchParams.bottomMargin = dp(activity, 8);
        card.addView(searchBox, searchParams);

        ToolkitScrollView scroll = new ToolkitScrollView(activity);
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.SURFACE_RAISED, PodUi.BORDER, PodUi.BLUE);
        scroll.setTopEdgeDivider(true, 0, 0, ROW_BORDER);
        scroll.setHorizontalScrollBarEnabled(false);
        // One, two or three columns (portrait, landscape, widescreen) in a wider dialog, so more
        // apps show side by side with less scrolling (AppRowGrid: the shared ~300 dp column rule).
        AppRowGrid rows = new AppRowGrid(activity);
        VisibleAppIcons icons = new VisibleAppIcons(rows, 36);
        rows.setTag("launcher-app-grid");
        scroll.addView(rows, new android.widget.FrameLayout.LayoutParams(-1, -2));
        card.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        SearchImeSupport.collapseAboveResults(search, scroll, count);

        View divider = new View(activity);
        divider.setBackgroundColor(ROW_BORDER);
        divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, dp(activity, 1));
        dividerParams.topMargin = dp(activity, 12);
        card.addView(divider, dividerParams);
        Button cancel = PodUi.button(activity, "Cancel", false);
        cancel.setMinHeight(dp(activity, 48));
        cancel.setOnClickListener(view -> dialog.dismiss());
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(-1, -2);
        cancelParams.topMargin = dp(activity, 10);
        card.addView(cancel, cancelParams);

        boolean[] finished = {false};
        Runnable render = () -> {
            icons.reset(rows);
            rows.removeAllViews();
            String query = search.getText().toString();
            int matches = 0;
            for (App app : apps) {
                if (!WidgetPickerSearch.matches(app.label, query)) continue;
                matches++;
                android.view.ViewGroup.LayoutParams rowParams = new android.view.ViewGroup.LayoutParams(-1, -2);
                rows.addView(row(activity, icons, app,
                        app.packageName.equals(selectedPackage), notes.get(app.packageName), packageName -> {
                            if (finished[0] || !dialog.isShowing()) return;
                            finished[0] = true;
                            dialog.dismiss();
                            if (!activity.isFinishing() && !activity.isDestroyed())
                                chosen.accept(packageName);
                        }), rowParams);
            }
            count.setText(query.trim().isEmpty()
                    ? apps.size() + (apps.size() == 1 ? " app" : " apps")
                    : matches + " of " + apps.size() + " apps");
            if (matches == 0) {
                TextView empty = PodUi.readingText(activity,
                        apps.isEmpty() ? "No launchable apps are available." : "No app names start with that search.",
                        14f, PodUi.SECONDARY);
                empty.setPadding(dp(activity, 12), dp(activity, 22),
                        dp(activity, 12), dp(activity, 22));
                rows.addView(empty, new android.view.ViewGroup.LayoutParams(-1, -2));
            }
            scroll.scrollTo(0, 0);
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count,
                    int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before,
                    int count) { render.run(); }
            @Override public void afterTextChanged(Editable value) {}
        });
        render.run();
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
            int[] size = windowSize(activity);
            int available = size[0] - dp(activity, 32);
            int columns = columnsFor(activity, available);
            int width = Math.max(1, Math.min(dp(activity, dialogWidthDp(columns)), available));
            int lines = (apps.size() + columns - 1) / columns;
            int wantedHeight = dp(activity, 210 + Math.min(lines, 7) * 64);
            int height = Math.max(1, Math.min(Math.min(dp(activity, 660), wantedHeight),
                    size[1] - dp(activity, 32)));
            window.setLayout(width, height);
            PodUi.immersive(window.getDecorView());
        }
        return dialog;
    }

    /**
     * App groups' Choose apps: the same list, where each tap checks or unchecks an app and Done returns
     * the checked ones. {@code notes}: a grey second line for some apps (for example "In Music apps").
     */
    static Dialog showMany(Activity activity, String title, java.util.Collection<String> checked,
            Map<String, String> notes, Consumer<List<String>> done) {
        return showMany(activity, title, checked, notes, List.of(), 0, pkg -> true, done);
    }

    static Dialog showMany(Activity activity, String title, java.util.Collection<String> checked,
            Map<String, String> notes, List<App> additionalApps, int limit, java.util.function.Predicate<String> eligible,
            Consumer<List<String>> done) {
        Map<String,App> choices = new LinkedHashMap<>();
        for (App app : installedLaunchers(activity.getPackageManager(), PackageManager.MATCH_ALL))
            if (eligible.test(app.packageName)) choices.put(app.packageName, app);
        for (App app : additionalApps)
            if (eligible.test(app.packageName)) choices.putIfAbsent(app.packageName, app);
        if (limit > 0) for (String pkg : checked) choices.putIfAbsent(pkg, new App(pkg, pkg));
        List<App> apps = new ArrayList<>(choices.values());
        apps.sort(Comparator.comparing(App::label, String.CASE_INSENSITIVE_ORDER));
        java.util.Set<String> chosen = new java.util.LinkedHashSet<>(checked);
        Dialog dialog = new SearchKeyboard.SearchDialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = column(activity);
        card.setTag(limit > 0 ? "ordered-app-picker" : "group-app-picker");
        card.setPadding(dp(activity, 18), dp(activity, 16), dp(activity, 18), dp(activity, 14));
        card.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL, PodUi.PAGE_CARD_BORDER, 20, activity));
        TextView heading = PodUi.readingText(activity, title, 19f, PodUi.TEXT);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        card.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        TextView count = PodUi.readingText(activity, "", 13f, PodUi.SECONDARY);
        if (limit > 0) {
            count.setTag("ordered-app-count");
            count.setMaxLines(2);
            count.setEllipsize(TextUtils.TruncateAt.END);
            count.setOnClickListener(view -> count.setMaxLines(count.getMaxLines() == 2 ? Integer.MAX_VALUE : 2));
        }
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(-1, -2);
        countParams.topMargin = dp(activity, 3);
        card.addView(count, countParams);
        LinearLayout searchBox = new LinearLayout(activity);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setPadding(dp(activity, 12), 0, dp(activity, 12), 0);
        searchBox.setBackground(GlassSurface.field(activity, 12));
        ImageView searchIcon = new ImageView(activity);
        searchIcon.setImageResource(android.R.drawable.ic_menu_search);
        searchIcon.setColorFilter(PodUi.SECONDARY);
        searchIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        searchBox.addView(searchIcon, new LinearLayout.LayoutParams(dp(activity, 22), dp(activity, 22)));
        EditText search = new EditText(activity);
        search.setTag("group-app-search");
        search.setSingleLine(true);
        search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(activity, 15));
        search.setTextColor(PodUi.TEXT);
        search.setHintTextColor(PodUi.SECONDARY);
        search.setHint("Search apps by name...");
        search.setContentDescription("Search apps by name");
        SearchImeSupport.configure(search, EditorInfo.IME_ACTION_SEARCH);
        search.setBackgroundColor(Color.TRANSPARENT);
        search.setPadding(dp(activity, 10), 0, 0, 0);
        searchBox.addView(search, new LinearLayout.LayoutParams(0, dp(activity, 48), 1f));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, -2);
        searchParams.topMargin = dp(activity, 14);
        searchParams.bottomMargin = dp(activity, 8);
        card.addView(searchBox, searchParams);
        ToolkitScrollView scroll = new ToolkitScrollView(activity);
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.SURFACE_RAISED, PodUi.BORDER, PodUi.BLUE);
        scroll.setTopEdgeDivider(true, 0, 0, ROW_BORDER);
        scroll.setHorizontalScrollBarEnabled(false);
        AppRowGrid rows = new AppRowGrid(activity);
        VisibleAppIcons icons = new VisibleAppIcons(rows, 36);
        rows.setTag("group-app-grid");
        scroll.addView(rows, new android.widget.FrameLayout.LayoutParams(-1, -2));
        card.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        if (limit > 0) SearchImeSupport.scrollResultsToTop(search, scroll);
        else SearchImeSupport.collapseAboveResults(search, scroll, count);
        LinearLayout buttons = new LinearLayout(activity);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        Button cancel = PodUi.button(activity, "Cancel", false);
        cancel.setMinHeight(dp(activity, 48));
        cancel.setOnClickListener(view -> dialog.dismiss());
        buttons.addView(cancel, new LinearLayout.LayoutParams(0, -2, 1f));
        Button ok = PodUi.button(activity, "Done", true);
        ok.setTag("group-app-done");
        ok.setMinHeight(dp(activity, 48));
        LinearLayout.LayoutParams okParams = new LinearLayout.LayoutParams(0, -2, 1f);
        okParams.setMarginStart(dp(activity, 10));
        buttons.addView(ok, okParams);
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(-1, -2);
        buttonParams.topMargin = dp(activity, 12);
        card.addView(buttons, buttonParams);
        Runnable[] render = new Runnable[1];
        Runnable counted = () -> {
            String text = String.format(java.util.Locale.getDefault(), "%d chosen · %d %s", chosen.size(), apps.size(),
                    apps.size() == 1 ? "app" : "apps");
            if (limit > 0) {
                java.util.StringJoiner names = new java.util.StringJoiner(", ");
                for (String pkg : chosen) names.add(choices.get(pkg).label());
                text = chosen.size() + " of " + limit + " selected" + (chosen.isEmpty() ? "" : " · " + names);
                for (int i = 0; i < rows.getChildCount(); i++) {
                    View tile = rows.getChildAt(i);
                    boolean available = tile.isSelected() || chosen.size() < limit;
                    tile.setEnabled(available);
                    tile.setAlpha(available ? 1f : 0.45f);
                }
            }
            count.setText(text);
        };
        render[0] = () -> {
            icons.reset(rows);
            rows.removeAllViews();
            String query = search.getText().toString();
            int matches = 0;
            for (App app : apps) {
                if (!WidgetPickerSearch.matches(app.label, query)) continue;
                matches++;
                rows.addView(checkRow(activity, icons, app, chosen, notes.get(app.packageName), limit, counted),
                        new android.view.ViewGroup.LayoutParams(-1, -2));
            }
            if (matches == 0) {
                TextView empty = PodUi.readingText(activity,
                        apps.isEmpty() ? "No launchable apps are available." : "No app names start with that search.",
                        14f, PodUi.SECONDARY);
                empty.setPadding(dp(activity, 12), dp(activity, 22), dp(activity, 12), dp(activity, 22));
                rows.addView(empty, new android.view.ViewGroup.LayoutParams(-1, -2));
            }
            counted.run();
            scroll.scrollTo(0, 0);
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { render[0].run(); }
            @Override public void afterTextChanged(Editable value) {}
        });
        ok.setOnClickListener(view -> {
            dialog.dismiss();
            if (!activity.isFinishing() && !activity.isDestroyed()) done.accept(new ArrayList<>(chosen));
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
            int[] size = windowSize(activity);
            int available = size[0] - dp(activity, 32);
            int columns = columnsFor(activity, available);
            int width = Math.max(1, Math.min(dp(activity, dialogWidthDp(columns)), available));
            int lines = (apps.size() + columns - 1) / columns;
            // The same height rules as the one-app picker (its buttons stay on screen at 1080 px).
            int wantedHeight = dp(activity, 210 + Math.min(lines, 7) * 64);
            window.setLayout(width, Math.max(1, Math.min(Math.min(dp(activity, 660), wantedHeight),
                    size[1] - dp(activity, 32))));
            PodUi.immersive(window.getDecorView());
        }
        return dialog;
    }

    /** One app that a tap checks or unchecks (a check mark when chosen), with an optional grey note. */
    private static View checkRow(Activity activity, VisibleAppIcons icons, App app, java.util.Set<String> chosen,
            String note, int limit, Runnable changed) {
        LinearLayout row = new LinearLayout(activity);
        row.setTag("group-app-" + app.packageName);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(activity, 56));
        row.setPadding(dp(activity, 12), dp(activity, 7), dp(activity, 12), dp(activity, 7));
        row.setClickable(true);
        row.setFocusable(true);
        row.setDefaultFocusHighlightEnabled(false);
        // Ordered (limit > 0) tiles share the single Choose app tile body; App Groups keep their own.
        row.setBackground(limit > 0 ? rowBackground(activity) : GlassSurface.optionRow(activity, 14, false));
        ImageView icon = new ImageView(activity);
        icons.add(row, icon, app.packageName);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(icon, new LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 36)));
        LinearLayout labels = column(activity);
        TextView name = PodUi.readingText(activity, app.label, 15f, ROW_TEXT);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(name);
        if (note != null && !note.isEmpty()) labels.addView(PodUi.readingText(activity, note, 12f, PodUi.SECONDARY));
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1f);
        labelParams.setMarginStart(dp(activity, 12));
        row.addView(labels, labelParams);
        android.widget.CheckBox box = new android.widget.CheckBox(activity);
        box.setClickable(false);
        box.setFocusable(false);
        box.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        box.setButtonTintList(android.content.res.ColorStateList.valueOf(PodUi.BLUE));
        row.addView(box, new LinearLayout.LayoutParams(-2, -2));
        // A click on the row only ticks the box, so pointing at the row shows the box's halo instead of
        // lighting the row.
        PodUi.checkHalo(box);
        PodUi.toggleRow(row, box);
        Runnable show = () -> {
            boolean on = chosen.contains(app.packageName);
            box.setChecked(on);
            row.setSelected(on);
            name.setTextColor(on ? PodUi.TEXT : ROW_TEXT);
            if (limit > 0) name.setTypeface(Typeface.create(on ? "sans-serif-medium" : "sans-serif",
                    Typeface.NORMAL));
            row.setContentDescription(app.label + (limit > 0 ? (on ? ", selected" : ", not selected")
                    : on ? ", in this group" : ", not in this group")
                    + (note == null || note.isEmpty() ? "" : ", " + note));
        };
        show.run();
        row.setOnClickListener(view -> {
            if (!chosen.remove(app.packageName)) {
                if (limit > 0 && chosen.size() >= limit) return;
                chosen.add(app.packageName);
            }
            show.run();
            changed.run();
        });
        return row;
    }

    /** The dialog's width (dp) for 1, 2 or 3 columns: room for that many ~300 dp tiles, padding and rail. */
    static int dialogWidthDp(int columns) {
        return columns >= 3 ? 1080 : columns == 2 ? 760 : 520;
    }

    /** Columns that fit in {@code available} px once the card padding (36 dp) and scroll rail gutter (40 dp) are taken. */
    static int columnsFor(Activity activity, int available) {
        return ColumnGrid.columnsFor(available - dp(activity, 76), dp(activity, ColumnGrid.TILE_DP),
                dp(activity, ColumnGrid.GAP_DP));
    }

    static List<App> installedLaunchers(PackageManager manager, int flags) {
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Map<String, App> unique = new LinkedHashMap<>();
        // Each label is loaded once; sorting the resolved list by label reloaded them many times.
        for (ResolveInfo info : manager.queryIntentActivities(launcher, flags)) {
            if (info.activityInfo == null || info.activityInfo.packageName == null) continue;
            String packageName = info.activityInfo.packageName;
            String label = String.valueOf(info.loadLabel(manager));
            App known = unique.get(packageName);
            // A package with several launcher entries keeps its alphabetically first name, as before.
            if (known == null || String.CASE_INSENSITIVE_ORDER.compare(label, known.label) < 0)
                unique.put(packageName, new App(packageName, label));
        }
        List<App> apps = new ArrayList<>(unique.values());
        apps.sort(Comparator.comparing(App::label, String.CASE_INSENSITIVE_ORDER));
        return apps;
    }

    private static View row(Activity activity, VisibleAppIcons icons, App app,
            boolean selected, String note, Consumer<String> choose) {
        LinearLayout row = new LinearLayout(activity);
        if (note != null && !note.isEmpty()) row.setTag("launcher-app-note-" + app.packageName);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(activity, 56));
        row.setPadding(dp(activity, 12), dp(activity, 7),
                dp(activity, 12), dp(activity, 7));
        row.setClickable(true);
        row.setFocusable(true);
        row.setSelected(selected);
        row.setDefaultFocusHighlightEnabled(false);
        row.setBackground(rowBackground(activity));
        boolean noted = note != null && !note.isEmpty();
        row.setContentDescription(app.label + (selected ? ", selected app" : ", choose app")
                + (noted ? ", " + note : ""));

        ImageView icon = new ImageView(activity);
        icons.add(row, icon, app.packageName);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(icon, new LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 36)));
        TextView name = PodUi.readingText(activity, app.label, 15f,
                selected ? PodUi.TEXT : ROW_TEXT);
        name.setTypeface(Typeface.create(selected ? "sans-serif-medium" : "sans-serif",
                Typeface.NORMAL));
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1f);
        nameParams.setMarginStart(dp(activity, 12));
        if (noted) {  // The name with a grey line under it
            LinearLayout labels = column(activity);
            labels.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            labels.addView(name);
            TextView line = PodUi.readingText(activity, note, 12f, PodUi.SECONDARY);
            line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            labels.addView(line);
            row.addView(labels, nameParams);
        } else {
            row.addView(name, nameParams);
        }
        if (selected) {
            TextView check = PodUi.readingText(activity, "\u2713", 20f, PodUi.BLUE);
            check.setGravity(Gravity.CENTER);
            check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams checkParams = new LinearLayout.LayoutParams(
                    dp(activity, 24), dp(activity, 24));
            checkParams.setMarginStart(dp(activity, 8));
            row.addView(check, checkParams);
        }
        row.setOnClickListener(view -> choose.accept(app.packageName));
        return row;
    }

    static StateListDrawable rowBackground(Activity activity) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},
                PodUi.roundRect(Color.rgb(36, 50, 76), PodUi.BLUE, 14, activity, 1));
        states.addState(new int[]{android.R.attr.state_focused},
                PodUi.roundRect(Color.rgb(34, 44, 62), Color.rgb(120, 176, 255),
                        14, activity, 2));
        states.addState(new int[]{android.R.attr.state_selected, android.R.attr.state_hovered},
                PodUi.roundRect(Color.rgb(34, 52, 84), PodUi.BLUE, 14, activity, 1));
        states.addState(new int[]{android.R.attr.state_hovered},
                PodUi.roundRect(Color.rgb(46, 46, 50), Color.rgb(96, 96, 102),
                        14, activity, 1));
        states.addState(new int[]{android.R.attr.state_selected},
                PodUi.roundRect(Color.rgb(28, 42, 68), PodUi.BLUE, 14, activity, 1));
        states.addState(new int[]{},
                PodUi.roundRect(ROW, ROW_BORDER, 14, activity, 1));
        return states;
    }

    private static LinearLayout column(Activity activity) {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    static int[] windowSize(Activity activity) {
        WindowManager manager = activity.getSystemService(WindowManager.class);
        if (manager != null && android.os.Build.VERSION.SDK_INT >= 30) {
            Rect bounds = manager.getCurrentWindowMetrics().getBounds();
            return new int[]{bounds.width(), bounds.height()};
        }
        Point point = new Point();
        if (manager != null) manager.getDefaultDisplay().getSize(point);
        else {
            point.x = activity.getResources().getDisplayMetrics().widthPixels;
            point.y = activity.getResources().getDisplayMetrics().heightPixels;
        }
        return new int[]{point.x, point.y};
    }

    private static int dp(Activity activity, float amount) { return PodUi.dp(activity, amount); }

    private LauncherAppPicker() {}
}
