package app.inairos.toolkit;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Run automation's picker, in the Launch app picker's card: a count, the Automations page's search
 * (any word, in any order), rows with the app's icon or the display / 3D icon, in 1, 2 or 3 columns (portrait,
 * landscape, widescreen) under two headings. Turned-off automations say "Off"; ones with nothing set for the
 * shortcut's window mode are dimmed with a note. With no automations it says so and offers the Automations page
 *.
 */
final class AutomationPicker {
    static final String EMPTY_TITLE = "No automations yet";
    static final String EMPTY_TEXT = "Add one on the Automations page, then choose it here.";
    static final String OPEN_AUTOMATIONS = "Open Automations ›";
    static final String DISPLAY_HEADING = "External display", APPS_HEADING = "Apps";
    /** Search shows from this many automations (fewer fit on one screen). */
    static final int SEARCH_FROM = 7;
    private static final int ROW_TEXT = Color.rgb(220, 225, 233);

    private AutomationPicker() {}

    /** One row: the saved automation, its icon kind and whether this window mode has anything set. */
    record Row(AutomationRunner.Choice choice, ConnectAutomation.Trigger trigger, boolean setHere) {}

    /** The rows for a shortcut in {@code policyMode} (ExternalShortcutPolicy.SINGLE/MULTI; anything else: no dimming). */
    static List<Row> rows(android.content.Context context, int policyMode) {
        int mode = policyMode == ExternalShortcutPolicy.MULTI ? PerAppAutomationSettings.MULTI
                : policyMode == ExternalShortcutPolicy.SINGLE ? PerAppAutomationSettings.SINGLE : 0;
        Map<String, PerAppAutomationSettings.Rule> rules = PerAppAutomationSettings.load(context);
        List<Row> rows = new ArrayList<>();
        for (AutomationRunner.Choice choice : AutomationRunner.choices(context)) {
            ConnectAutomation.Trigger trigger = ConnectAutomation.Trigger.forResultKey(choice.key());
            boolean here = true;
            if (mode != 0 && trigger != null) {
                ConnectAutomation.Modes modes = ConnectAutomation.modes(context, trigger);
                here = (mode == PerAppAutomationSettings.MULTI ? modes.multi() : modes.single()).configured();
            } else if (mode != 0) {
                PerAppAutomationSettings.Rule rule = rules.get(choice.key());
                here = rule == null || rule.configuredIn(mode);
            }
            rows.add(new Row(choice, trigger, here));
        }
        return rows;
    }

    /** Pure: the search matches any word of the name, or of the app's name, in any order. */
    static boolean matches(String label, String appName, String query) {
        List<String> words = SettingsSearch.words(query == null ? "" : query);
        if (words.isEmpty()) return true;
        return SettingsSearch.wordStarts(label + " " + (appName == null ? "" : appName), words);
    }

    static String modeNote(int policyMode) {
        return "Nothing set for " + (policyMode == ExternalShortcutPolicy.MULTI ? "Multi-window" : "Single-window");
    }

    static Dialog show(Activity activity, String title, String selected, int policyMode, Consumer<String> chosen) {
        return show(activity, title, selected, policyMode, rows(activity, policyMode), chosen);
    }

    /** With the rows given (the check passes none for the empty card, without clearing saved automations). */
    static Dialog show(Activity activity, String title, String selected, int policyMode, List<Row> all,
            Consumer<String> chosen) {
        Dialog dialog = new SearchKeyboard.SearchDialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = column(activity);
        card.setTag("automation-picker");
        card.setPadding(dp(activity, 18), dp(activity, 16), dp(activity, 18), dp(activity, 14));
        card.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL, PodUi.PAGE_CARD_BORDER, 20, activity));
        TextView heading = PodUi.readingText(activity, title, 19f, PodUi.TEXT);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        card.addView(heading, new LinearLayout.LayoutParams(-1, -2));

        int columns = PickerSizing.columns(activity);
        if (all.isEmpty()) {
            showEmpty(activity, dialog, card, title, columns);
            return dialog;
        }
        TextView count = PodUi.readingText(activity, "", 13f, PodUi.SECONDARY);
        count.setTag("automation-picker-count");
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(-1, -2);
        countParams.topMargin = dp(activity, 3);
        card.addView(count, countParams);

        EditText search = new EditText(activity);
        boolean searchable = all.size() >= SEARCH_FROM;
        if (searchable) {
            LinearLayout searchBox = new LinearLayout(activity);
            searchBox.setGravity(Gravity.CENTER_VERTICAL);
            searchBox.setPadding(dp(activity, 12), 0, dp(activity, 12), 0);
            searchBox.setBackground(GlassSurface.field(activity, 12));
            ImageView searchIcon = new ImageView(activity);
            searchIcon.setImageResource(android.R.drawable.ic_menu_search);
            searchIcon.setColorFilter(PodUi.SECONDARY);
            searchIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            searchBox.addView(searchIcon, new LinearLayout.LayoutParams(dp(activity, 22), dp(activity, 22)));
            search.setTag("automation-picker-search");
            search.setSingleLine(true);
            search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(activity, 15));
            search.setTextColor(PodUi.TEXT);
            search.setHintTextColor(PodUi.SECONDARY);
            search.setHint("Search automations...");
            search.setContentDescription("Search automations");
            SearchImeSupport.configure(search, EditorInfo.IME_ACTION_SEARCH);
            search.setBackgroundColor(Color.TRANSPARENT);
            search.setPadding(dp(activity, 10), 0, 0, 0);
            searchBox.addView(search, new LinearLayout.LayoutParams(0, dp(activity, 48), 1f));
            LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, -2);
            searchParams.topMargin = dp(activity, 12);
            card.addView(searchBox, searchParams);
        }

        ToolkitScrollView scroll = new ToolkitScrollView(activity);
        VisibleAppIcons icons = new VisibleAppIcons(scroll, 30);
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.SURFACE_RAISED, PodUi.BORDER, PodUi.BLUE);
        scroll.setTopEdgeDivider(true, 0, 0, PodUi.CONTROL_BORDER);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout sections = column(activity);
        sections.setTag("automation-picker-sections");
        scroll.addView(sections, new android.widget.FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(-1, 0, 1f);
        scrollParams.topMargin = dp(activity, 8);
        card.addView(scroll, scrollParams);
        if (searchable) SearchImeSupport.collapseAboveResults(search, scroll, count);

        addCancel(activity, dialog, card);

        // The app's own name, so a named automation is found by its app too.
        Map<String, String> appNames = new java.util.HashMap<>();
        android.content.pm.PackageManager manager = activity.getPackageManager();
        for (Row row : all) {
            if (row.trigger() != null) continue;
            String key = row.choice().key();
            try {
                appNames.put(key, String.valueOf(manager.getApplicationLabel(manager.getApplicationInfo(key, 0))));
            } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException missing) {
                appNames.put(key, "");
            }
        }
        boolean[] finished = {false};
        Consumer<String> choose = key -> {
            if (finished[0] || !dialog.isShowing()) return;
            finished[0] = true;
            dialog.dismiss();
            if (!activity.isFinishing() && !activity.isDestroyed()) chosen.accept(key);
        };
        Runnable render = () -> {
            icons.reset(null);
            sections.removeAllViews();
            String query = searchable ? search.getText().toString() : "";
            List<Row> display = new ArrayList<>(), apps = new ArrayList<>();
            for (Row row : all) {
                String appName = appNames.getOrDefault(row.choice().key(), "");
                if (!matches(row.choice().label(), appName, query)) continue;
                (row.trigger() != null ? display : apps).add(row);
            }
            addSection(activity, icons, sections, DISPLAY_HEADING, display, selected, policyMode, choose);
            addSection(activity, icons, sections, APPS_HEADING, apps, selected, policyMode, choose);
            int matches = display.size() + apps.size();
            String noun = all.size() == 1 ? " automation" : " automations";
            count.setText(query.trim().isEmpty() ? all.size() + noun : matches + " of " + all.size() + noun);
            if (matches == 0) {
                TextView empty = PodUi.readingText(activity, "No automation names match that search.", 14f,
                        PodUi.SECONDARY);
                empty.setPadding(dp(activity, 12), dp(activity, 22), dp(activity, 12), dp(activity, 22));
                sections.addView(empty, new LinearLayout.LayoutParams(-1, -2));
            }
            scroll.scrollTo(0, 0);
        };
        if (searchable) search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { render.run(); }
            @Override public void afterTextChanged(Editable value) {}
        });
        render.run();
        card.setFocusableInTouchMode(true);
        card.requestFocus();
        if (searchable) SearchKeyboard.wrapContents(card, search);
        dialog.setContentView(card);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            prepare(window, title);
            int displayRows = 0, appRows = 0;
            for (Row row : all) if (row.trigger() != null) displayRows++; else appRows++;
            int lines = (displayRows + columns - 1) / columns + (appRows + columns - 1) / columns;
            int wanted = dp(activity, (searchable ? 220 : 160) + (displayRows > 0 ? 34 : 0) + (appRows > 0 ? 34 : 0)
                    + Math.min(lines, 8) * 58);
            PickerSizing.apply(activity, window, columns, wanted, 660);
            PodUi.immersive(window.getDecorView());
        }
        return dialog;
    }

    private static void showEmpty(Activity activity, Dialog dialog, LinearLayout card, String title, int columns) {
        card.setTag("automation-picker-empty");
        TextView headline = PodUi.readingText(activity, EMPTY_TITLE, 16f, PodUi.TEXT);
        headline.setTag("automation-picker-empty-title");
        LinearLayout.LayoutParams headlineParams = new LinearLayout.LayoutParams(-1, -2);
        headlineParams.topMargin = dp(activity, 14);
        card.addView(headline, headlineParams);
        TextView text = PodUi.readingText(activity, EMPTY_TEXT, 14f, PodUi.SECONDARY);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(-1, -2);
        textParams.topMargin = dp(activity, 4);
        card.addView(text, textParams);
        Button open = PodUi.button(activity, OPEN_AUTOMATIONS, false);
        open.setTag("automation-picker-open");
        open.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        open.setMinHeight(dp(activity, 48));
        open.setOnClickListener(view -> {
            dialog.dismiss();
            if (activity.isFinishing() || activity.isDestroyed()) return;
            activity.startActivity(new Intent(activity, PerAppAutomationsActivity.class));
        });
        LinearLayout.LayoutParams openParams = new LinearLayout.LayoutParams(-1, -2);
        openParams.topMargin = dp(activity, 16);
        card.addView(open, openParams);
        addCancel(activity, dialog, card);
        dialog.setContentView(card);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            prepare(window, title);
            // One column's width: there are no rows to lay out.
            window.setLayout(PickerSizing.width(activity, 1), ViewGroup.LayoutParams.WRAP_CONTENT);
            PodUi.immersive(window.getDecorView());
        }
    }

    private static void prepare(Window window, String title) {
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setTitle(title);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }

    private static void addCancel(Activity activity, Dialog dialog, LinearLayout card) {
        View divider = new View(activity);
        divider.setBackgroundColor(PodUi.CONTROL_BORDER);
        divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, dp(activity, 1));
        dividerParams.topMargin = dp(activity, 12);
        card.addView(divider, dividerParams);
        Button cancel = PodUi.button(activity, "Cancel", false);
        cancel.setTag("automation-picker-cancel");
        cancel.setMinHeight(dp(activity, 48));
        cancel.setOnClickListener(view -> dialog.dismiss());
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(-1, -2);
        cancelParams.topMargin = dp(activity, 10);
        card.addView(cancel, cancelParams);
    }

    private static void addSection(Activity activity, VisibleAppIcons icons, LinearLayout sections, String title,
            List<Row> rows, String selected, int policyMode, Consumer<String> choose) {
        if (rows.isEmpty()) return;
        TextView heading = PodUi.readingText(activity, title, 12f, PodUi.SECONDARY);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        heading.setTag("automation-picker-heading-" + (title.equals(DISPLAY_HEADING) ? "display" : "apps"));
        heading.setPadding(dp(activity, 4), 0, dp(activity, 4), 0);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(-1, -2);
        headingParams.topMargin = dp(activity, sections.getChildCount() == 0 ? 4 : 14);
        headingParams.bottomMargin = dp(activity, 6);
        sections.addView(heading, headingParams);
        AppRowGrid grid = new AppRowGrid(activity);
        if (title.equals(APPS_HEADING)) icons.reset(grid);
        grid.setTag("automation-picker-grid-" + (title.equals(DISPLAY_HEADING) ? "display" : "apps"));
        grid.setCenterLoneRow(true);  // A row with one automation sits in the middle
        for (Row row : rows)
            grid.addView(row(activity, icons, row, row.choice().key().equals(selected), policyMode, choose),
                    new ViewGroup.LayoutParams(-1, -2));
        sections.addView(grid, new LinearLayout.LayoutParams(-1, -2));
    }

    private static View row(Activity activity, VisibleAppIcons icons, Row item, boolean selected, int policyMode,
            Consumer<String> choose) {
        String key = item.choice().key();
        LinearLayout row = new LinearLayout(activity);
        row.setTag("automation-picker-row-" + key);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(activity, 48));
        row.setPadding(dp(activity, 10), dp(activity, 5), dp(activity, 12), dp(activity, 5));
        row.setClickable(true);
        row.setFocusable(true);
        row.setSelected(selected);
        row.setDefaultFocusHighlightEnabled(false);
        row.setBackground(LauncherAppPicker.rowBackground(activity));
        ImageView icon = new ImageView(activity);
        if (item.trigger() == null) icons.add(row, icon, key);
        else icon.setImageDrawable(item.trigger().scoped()
                ? new PerAppAutomationsActivity.Mode3dGlyph(activity,
                        item.trigger() == ConnectAutomation.Trigger.MODE3D_END)
                : new PerAppAutomationsActivity.GlassesGlyph(activity, false));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(icon, new LinearLayout.LayoutParams(dp(activity, 30), dp(activity, 30)));
        LinearLayout labels = column(activity);
        labels.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        TextView name = PodUi.readingText(activity, item.choice().label(), 15f, selected ? PodUi.TEXT : ROW_TEXT);
        name.setTypeface(Typeface.create(selected ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(name, new LinearLayout.LayoutParams(-1, -2));
        String note = item.setHere() ? null : modeNote(policyMode);
        if (note != null) {
            TextView line = PodUi.readingText(activity, note, 12f, PodUi.SECONDARY);
            line.setTag("automation-picker-note-" + key);
            labels.addView(line, new LinearLayout.LayoutParams(-1, -2));
        }
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1f);
        labelParams.setMarginStart(dp(activity, 10));
        row.addView(labels, labelParams);
        if (item.choice().off()) {
            TextView off = PodUi.readingText(activity, "Off", 12f, PodUi.SECONDARY);
            off.setTag("automation-picker-off-" + key);
            off.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams offParams = new LinearLayout.LayoutParams(-2, -2);
            offParams.setMarginStart(dp(activity, 8));
            row.addView(off, offParams);
        }
        if (selected) {
            TextView check = PodUi.readingText(activity, "✓", 20f, PodUi.BLUE);
            check.setGravity(Gravity.CENTER);
            check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams checkParams = new LinearLayout.LayoutParams(dp(activity, 24), dp(activity, 24));
            checkParams.setMarginStart(dp(activity, 6));
            row.addView(check, checkParams);
        }
        // Dimmed: nothing to run in this window mode (still choosable: it may get set later).
        if (!item.setHere()) {
            icon.setAlpha(0.5f);
            name.setAlpha(0.6f);
        }
        row.setContentDescription(item.choice().label() + (item.choice().off() ? ", off" : "")
                + (note != null ? ", " + note : "") + (selected ? ", selected" : ", choose"));
        row.setOnClickListener(view -> choose.accept(key));
        return row;
    }

    private static LinearLayout column(Activity activity) {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private static int dp(Activity activity, float amount) { return PodUi.dp(activity, amount); }
}
