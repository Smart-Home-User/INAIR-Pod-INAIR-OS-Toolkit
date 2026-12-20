package app.inairos.toolkit;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** One staged picker for app window layouts and the Toolkit default. */
public final class WindowLayoutAppsActivity extends ToolkitActivity {
    /** Older entry points can still choose an initial filter, never a save target. */
    static final String EXTRA_LAYOUT = "window_layout";
    private static final String[] FILTER_LABELS = {
            "All", "Portrait", "Landscape", "Widescreen", "Ultrawide", "INAIR default",
            "Use Toolkit default"
    };
    private static final AppPreferences.WindowLayout[] APP_CHOICES = {
            AppPreferences.WindowLayout.DEFAULT, AppPreferences.WindowLayout.FOLLOW,
            AppPreferences.WindowLayout.PORTRAIT, AppPreferences.WindowLayout.LANDSCAPE,
            AppPreferences.WindowLayout.WIDE
    };
    /** INAIR Space's PC stream: Widescreen or Ultrawide (its own two layouts). */
    private static final AppPreferences.WindowLayout[] INAIR_SPACE_CHOICES = {
            AppPreferences.WindowLayout.DEFAULT, AppPreferences.WindowLayout.FOLLOW,
            AppPreferences.WindowLayout.WIDE, AppPreferences.WindowLayout.ULTRAWIDE
    };
    private static final AppPreferences.WindowLayout[] DEFAULT_CHOICES = {
            AppPreferences.WindowLayout.FOLLOW, AppPreferences.WindowLayout.PORTRAIT,
            AppPreferences.WindowLayout.LANDSCAPE, AppPreferences.WindowLayout.WIDE
    };

    private static final class LaunchApp {
        final String packageName;
        final String label;
        final Drawable icon;

        LaunchApp(String packageName, String label, Drawable icon) {
            this.packageName = packageName;
            this.label = label;
            this.icon = icon;
        }
    }

    private final List<LaunchApp> apps = new ArrayList<>();
    private VisibleAppIcons icons;
    private final Map<String, AppPreferences.WindowLayout> draftRules = new LinkedHashMap<>();
    private final List<AppRow> rows = new ArrayList<>();
    private PodUi.Selector filterSelector, defaultSelector;
    private AppPreferences.WindowLayout draftDefault;
    private Map<String, AppPreferences.WindowLayout> savedRules;
    private AppPreferences.WindowLayout savedDefault;
    private AppRowGrid rowsHost;
    private TextView summary, clearAction, listHeading, empty;
    private Button saveButton;
    private EditText search;
    private AppRow openRow;
    private String query = "";
    private int filterIndex;
    private boolean loadingFailed, saving;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(PodUi.BG);
        getWindow().setNavigationBarColor(PodUi.BG);
        SearchImeSupport.resizeActivity(getWindow());
        savedRules = AppPreferences.getAppWindowLayouts(this);
        savedDefault = AppPreferences.getDefaultWindowLayout(this);
        draftRules.putAll(savedRules);
        draftDefault = savedDefault;
        filterIndex = filterFromIntent(getIntent().getStringExtra(EXTRA_LAYOUT));
        restoreDraft(state);
        loadApps();
        setContentView(buildContent());
        PodUi.immersive(getWindow().getDecorView());
        renderApps();
        search.setText(query);
        search.setSelection(search.length());
        // Opened from the app drawer's menu for one app: search for that app's name.
        String preset = getIntent().getStringExtra(AppDrawerActivity.EXTRA_APP_SEARCH);
        if (preset != null && !preset.isEmpty() && query.isEmpty()) {
            search.setText(preset);
            search.setSelection(search.length());
        }
    }

    @Override protected void onDestroy() {
        if (icons != null) icons.release();
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        PodUi.immersive(getWindow().getDecorView());
    }

    @Override protected void onPause() {
        closeMenus();
        super.onPause();
    }

    /** Back closes an open selector menu first; a second Back leaves without saving. */
    @Override public void onBackPressed() {
        if (closeMenus()) return;
        super.onBackPressed();
    }

    @Override protected boolean hasUnsavedChanges(){return draftDefault!=savedDefault||!draftRules.equals(savedRules);}
    // The Unsaved changes prompt offers Save.
    @Override protected boolean canSaveFromPrompt(){return !saving;}
    @Override protected boolean saveFromPrompt(){save();return true;}
    @Override protected boolean navigationBusy(){return saving;}

    private boolean closeMenus() {
        boolean wasOpen = (filterSelector != null && filterSelector.isOpen())
                || (defaultSelector != null && defaultSelector.isOpen()) || openRow != null;
        if (filterSelector != null) filterSelector.close();
        if (defaultSelector != null) defaultSelector.close();
        if (openRow != null) { openRow.close(); openRow = null; }
        return wasOpen;
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        ArrayList<String> encoded = new ArrayList<>();
        for (Map.Entry<String, AppPreferences.WindowLayout> entry : draftRules.entrySet()) {
            encoded.add(entry.getKey() + '\u001f' + entry.getValue().name());
        }
        out.putStringArrayList("draft_rules", encoded);
        out.putString("draft_default", draftDefault.name());
        out.putString("query", query);
        out.putInt("filter", filterIndex);
        super.onSaveInstanceState(out);
    }

    private void restoreDraft(Bundle state) {
        if (state == null) return;
        ArrayList<String> encoded = state.getStringArrayList("draft_rules");
        if (encoded != null) {
            Map<String, AppPreferences.WindowLayout> restored = new LinkedHashMap<>();
            for (String value : encoded) {
                if (value == null) continue;
                int separator = value.lastIndexOf('\u001f');
                if (separator < 1 || separator == value.length() - 1) continue;
                AppPreferences.WindowLayout layout = AppPreferences.WindowLayout.fromName(
                        value.substring(separator + 1), AppPreferences.WindowLayout.DEFAULT);
                if (layout != AppPreferences.WindowLayout.DEFAULT) {
                    restored.put(value.substring(0, separator), layout);
                }
            }
            draftRules.clear();
            draftRules.putAll(restored);
        }
        AppPreferences.WindowLayout restoredDefault = AppPreferences.WindowLayout.fromName(
                state.getString("draft_default"), savedDefault);
        if (restoredDefault != AppPreferences.WindowLayout.DEFAULT) draftDefault = restoredDefault;
        query = state.getString("query", "");
        filterIndex = Math.max(0, Math.min(FILTER_LABELS.length - 1,
                state.getInt("filter", filterIndex)));
    }

    private int filterFromIntent(String value) {
        AppPreferences.WindowLayout layout = AppPreferences.WindowLayout.fromName(value,
                AppPreferences.WindowLayout.DEFAULT);
        if (layout == AppPreferences.WindowLayout.PORTRAIT) return 1;
        if (layout == AppPreferences.WindowLayout.LANDSCAPE) return 2;
        if (layout == AppPreferences.WindowLayout.WIDE) return 3;
        if (layout == AppPreferences.WindowLayout.ULTRAWIDE) return 4;
        if (layout == AppPreferences.WindowLayout.FOLLOW) return 5;
        return 0;
    }

    private void loadApps() {
        try {
            PackageManager manager = getPackageManager();
            Intent launcher = new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> resolved = manager.queryIntentActivities(launcher,
                    PackageManager.MATCH_ALL);
            Map<String, LaunchApp> unique = new LinkedHashMap<>();
            for (ResolveInfo info : resolved) {
                if (info.activityInfo == null || info.activityInfo.packageName == null) continue;
                String packageName = info.activityInfo.packageName;
                // Icons load in the background after the list shows (AppIconLoader).
                unique.putIfAbsent(packageName, new LaunchApp(packageName,
                        String.valueOf(info.loadLabel(manager)), null));
            }
            apps.addAll(unique.values());
            apps.sort((left, right) -> left.label.compareToIgnoreCase(right.label));
        } catch (RuntimeException unavailable) {
            loadingFailed = true;
        }
    }

    private View buildContent() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(PodUi.pageBackground(this));
        int inset = PodUi.windowClass(this) == PodUi.WindowClass.PORTRAIT ? 16 : 24;

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(inset), dp(12), dp(inset), dp(10));
        header.setBackgroundColor(PodUi.SURFACE_RAISED);
        Button back = PodUi.backButton(this);
        back.setContentDescription("Back without saving window layout changes");
        back.setOnClickListener(view -> onBackPressed());
        header.addView(back, PodUi.backLayout(this));
        TextView title = PodUi.readingText(this, "App window layouts", 20, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setMaxLines(2);
        title.setMinHeight(dp(46));
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        saveButton = PodUi.headerSaveButton(this, "Save app window layout rules and Toolkit default");
        saveButton.setOnClickListener(view -> save());
        header.addView(saveButton, PodUi.headerSaveLayout(this));
        root.addView(PodUi.pageHeader(this, header, back, title,
                "Set layouts when apps open"),
                new LinearLayout.LayoutParams(-1, -2));

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.VERTICAL);
        tools.setPadding(dp(inset), dp(2), dp(inset), dp(4));  // The list starts close below the search
        // No band; the search sits on the page like the Clear top bar above it.
        summary = PodUi.text(this, "", 12, PodUi.SECONDARY);
        summary.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        summary.setMinHeight(dp(28));
        summary.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        tools.addView(summary, new LinearLayout.LayoutParams(-1, -2));
        search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("Search apps by name...");
        search.setHintTextColor(PodUi.SECONDARY);
        search.setTextColor(PodUi.TEXT);
        search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(this));
        search.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 14, this));
        search.setPadding(dp(14), 0, dp(14), 0);
        SearchImeSupport.configure(search, EditorInfo.IME_ACTION_DONE);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                refresh();
            }
            @Override public void afterTextChanged(Editable value) {}
        });
        // Filters only change row visibility; they never touch draftRules.
        filterSelector = new PodUi.Selector(this, "Show apps", index -> {
            filterIndex = index;
            refresh();
        });
        filterSelector.setOptions(FILTER_LABELS);
        LinearLayout.LayoutParams searchRowParams = new LinearLayout.LayoutParams(-1, -2);
        tools.addView(new PodUi.SearchFilterRow(this, search, filterSelector), searchRowParams);
        root.addView(tools, new LinearLayout.LayoutParams(-1, -2));

        ToolkitScrollView scroll = new ToolkitScrollView(this);
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.BG, PodUi.BORDER, PodUi.BLUE);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        // The default card and "Apps" heading stay put above the app list when there is room;
        // only the list scrolls, beside its scrollbar.
        LinearLayout listHeader = new LinearLayout(this);
        listHeader.setOrientation(LinearLayout.VERTICAL);
        listHeader.setTag("layout-apps-header");
        listHeader.setPadding(dp(inset), dp(4), dp(inset), 0);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(inset), 0, dp(inset), dp(28));
        View defaultCard = buildDefaultCard();
        listHeader.addView(defaultCard, new LinearLayout.LayoutParams(-1, -2));
        listHeading = PodUi.readingText(this, "Apps", 15, PodUi.TEXT);
        listHeading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(-1, -2);
        headingParams.topMargin = dp(18);
        headingParams.bottomMargin = dp(4);
        listHeader.addView(listHeading, headingParams);
        empty = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0, dp(24), 0, dp(24));
        content.addView(empty, new LinearLayout.LayoutParams(-1, -2));
        // Two columns of app rows on wide windows; the default card above stays full width.
        rowsHost = new AppRowGrid(this);
        icons = new VisibleAppIcons(rowsHost, 38);
        content.addView(rowsHost, new LinearLayout.LayoutParams(-1, -2));
        SearchImeSupport.collapseAboveResults(search, scroll,
                defaultCard, summary, listHeading);
        PinnedHeaderScroll pinned = new PinnedHeaderScroll(this, listHeader, content, scroll);
        pinned.reserve(dp(PodUi.windowClass(this) == PodUi.WindowClass.PORTRAIT ? 27 : 72));
        pinned.setTag("layout-apps-pinned");
        root.addView(pinned, new LinearLayout.LayoutParams(-1, 0, 1f));
        SearchKeyboard.wrapContents(root, search);
        return root;
    }

    private View buildDefaultCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(PodUi.pageCard(16, this));
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        TextView heading = PodUi.readingText(this, "Window layout default", 15, PodUi.TEXT);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setAccessibilityHeading(true);
        text.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        TextView explanation = PodUi.readingText(this,
                "Toolkit's main window and apps set to Use Toolkit default follow this choice. INAIR default never forces a layout.",
                12, PodUi.SECONDARY);
        text.addView(explanation, rowParams(5));

        LinearLayout choice = new LinearLayout(this);
        choice.setOrientation(LinearLayout.VERTICAL);
        LinearLayout picker = new LinearLayout(this);
        picker.setOrientation(LinearLayout.VERTICAL);
        TextView caption = PodUi.readingText(this, "Apps using Toolkit default open as", 12,
                PodUi.SECONDARY);
        caption.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        picker.addView(caption, new LinearLayout.LayoutParams(-1, -2));
        defaultSelector = new PodUi.Selector(this, "Toolkit default window layout", index -> {
            // Picking only stages the draft; Save is still the only write.
            draftDefault = DEFAULT_CHOICES[index];
            bindDefault();
            updateSummary();
        });
        String[] defaultLabels = new String[DEFAULT_CHOICES.length];
        for (int index = 0; index < DEFAULT_CHOICES.length; index++) {
            defaultLabels[index] = DEFAULT_CHOICES[index].label;
        }
        defaultSelector.setOptions(defaultLabels);
        picker.addView(defaultSelector, rowParams(6));
        choice.addView(picker, new LinearLayout.LayoutParams(-1, -2));
        View divider = new View(this);
        divider.setBackgroundColor(PodUi.BORDER);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, dp(1));
        dividerParams.topMargin = dp(14);
        dividerParams.bottomMargin = dp(10);
        choice.addView(divider, dividerParams);
        View controlGap = new View(this);
        controlGap.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        controlGap.setVisibility(View.GONE);
        choice.addView(controlGap, new LinearLayout.LayoutParams(dp(12), 1));
        clearAction = optionRow("Reset window layouts", this::confirmClear);
        // Disabled stays at full opacity: dim text on the shared inactive surface.
        clearAction.setTextColor(new android.content.res.ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{PodUi.DISABLED_TEXT, PodUi.ERROR}));
        clearAction.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL, PodUi.ERROR, 12, this));
        clearAction.setContentDescription(
                "Set the window layout default to INAIR default and clear all app layout assignments.");
        choice.addView(clearAction, new LinearLayout.LayoutParams(-1, dp(48)));

        card.addView(new DefaultRow(text, choice, picker, divider, controlGap, clearAction),
                new LinearLayout.LayoutParams(-1, -2));
        bindDefault();
        return card;
    }

    private TextView optionRow(String text, Runnable action) {
        TextView row = PodUi.readingText(this, text, 13, PodUi.TEXT);
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        row.setMinHeight(dp(48));
        row.setClickable(true);
        row.setFocusable(true);
        row.setBackground(GlassSurface.control(this, 12));
        row.setOnClickListener(view -> action.run());
        return row;
    }

    private void bindFilters() {
        filterSelector.setSelectedIndex(filterIndex);
    }

    private void bindDefault() {
        int selectedIndex = 0;
        for (int index = 0; index < DEFAULT_CHOICES.length; index++) {
            if (DEFAULT_CHOICES[index] == draftDefault) selectedIndex = index;
        }
        defaultSelector.setSelectedIndex(selectedIndex);
        boolean canReset = !draftRules.isEmpty()
                || draftDefault != AppPreferences.WindowLayout.FOLLOW;
        clearAction.setEnabled(canReset);
    }

    private void renderApps() {
        if (rowsHost == null) return;
        icons.reset(rowsHost);
        rowsHost.removeAllViews();
        rows.clear();
        openRow = null;
        for (LaunchApp app : apps) {
            AppRow row = new AppRow(app);
            rows.add(row);
            rowsHost.addView(row, rowParams(rows.size() == 1 ? 0 : 8));
        }
        refresh();
    }

    private void refresh() {
        if (rowsHost == null) return;
        int visible = 0;
        for (AppRow row : rows) {
            AppPreferences.WindowLayout choice = choiceFor(row.app.packageName);
            boolean matchesFilter = filterIndex == 0
                    || (filterIndex == 1 && choice == AppPreferences.WindowLayout.PORTRAIT)
                    || (filterIndex == 2 && choice == AppPreferences.WindowLayout.LANDSCAPE)
                    || (filterIndex == 3 && choice == AppPreferences.WindowLayout.WIDE)
                    || (filterIndex == 4 && choice == AppPreferences.WindowLayout.ULTRAWIDE)
                    || (filterIndex == 5 && choice == AppPreferences.WindowLayout.FOLLOW)
                    || (filterIndex == 6 && choice == AppPreferences.WindowLayout.DEFAULT);
            boolean matchesName = WidgetPickerSearch.matches(row.app.label, query)
                    || (getPackageName().equals(row.app.packageName)
                            && WidgetPickerSearch.matches("Toolkit", query));
            boolean show = matchesFilter && matchesName;
            row.setVisibility(show ? View.VISIBLE : View.GONE);
            if (!show && openRow == row) { row.close(); openRow = null; }
            if (show) visible++;
        }
        bindFilters();
        bindDefault();
        updateSummary();
        listHeading.setText("Apps" + (loadingFailed ? "" : " · " + visible + " shown"));
        empty.setVisibility(visible == 0 ? View.VISIBLE : View.GONE);
        if (loadingFailed) empty.setText("Could not load apps. Saved rules are unchanged.");
        else if (apps.isEmpty()) empty.setText("No launchable apps were found");
        else empty.setText(query.isEmpty() ? "No apps in this filter"
                : "No apps match your search in this filter");
    }

    private void updateSummary() {
        if (summary == null) return;
        int count = draftRules.size();
        boolean dirty = !draftRules.equals(savedRules) || draftDefault != savedDefault;
        summary.setText((count == 0 ? "No app rules" : count + (count == 1 ? " app rule" : " app rules"))
                + " · Window layout default: " + draftDefault.label + (dirty ? " · Unsaved" : ""));
        summary.setTextColor(dirty ? PodUi.WARNING : PodUi.SECONDARY);
        if (saveButton != null) saveButton.setEnabled(dirty && !saving);
    }

    private AppPreferences.WindowLayout choiceFor(String packageName) {
        return draftRules.getOrDefault(packageName, AppPreferences.WindowLayout.DEFAULT);
    }

    private void chooseApp(String packageName, AppPreferences.WindowLayout layout) {
        if (layout == AppPreferences.WindowLayout.DEFAULT) draftRules.remove(packageName);
        else draftRules.put(packageName, layout);
        if (openRow != null) { openRow.close(); openRow = null; }
        for (AppRow row : rows) {
            if (row.app.packageName.equals(packageName)) { row.bind(); break; }
        }
        refresh();
    }

    private void confirmClear() {
        String own = getPackageName();
        if (draftRules.size() == 1 && draftRules.get(own) == AppPreferences.TOOLKIT_DEFAULT_LAYOUT
                && draftDefault == AppPreferences.WindowLayout.FOLLOW) return;
        ToolkitDialog.builder(this)
                .setTitle("Reset window layouts?")
                .setMessage("Set Window layout default to INAIR default and remove all per-app "
                        + "layout assignments? Toolkit returns to Landscape. AI 3D rules stay "
                        + "unchanged. Save to apply.")
                .setPositiveButton("Reset layouts", (dialog, which) -> {
                    draftRules.clear();
                    draftRules.put(own, AppPreferences.TOOLKIT_DEFAULT_LAYOUT);
                    draftDefault = AppPreferences.WindowLayout.FOLLOW;
                    if (openRow != null) { openRow.close(); openRow = null; }
                    for (AppRow row : rows) row.bind();
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void save() {
        if (saving) return;
        saving = true;
        boolean stored = AppPreferences.saveWindowLayoutConfiguration(this,
                draftDefault, new HashMap<>(draftRules));
        if (!stored) {
            saving = false;
            Toast.makeText(this, "Could not save window layouts. Try again.", Toast.LENGTH_LONG).show();
            return;
        }
        PerAppAutomationSettings.retainMultiLayouts(this, draftRules.keySet());
        ControlOverlayService.pushWindowLayoutPolicy(this);
        Toast.makeText(this, "App window layouts saved", Toast.LENGTH_SHORT).show();
        savedRules = new LinkedHashMap<>(draftRules);
        savedDefault = draftDefault;
        saving = false;
        refresh();
        setResult(RESULT_OK);
    }

    /** INAIR Space's choices, keeping an older saved Portrait or Landscape rule visible. */
    static AppPreferences.WindowLayout[] spaceChoices(AppPreferences.WindowLayout saved) {
        if (saved != AppPreferences.WindowLayout.PORTRAIT
                && saved != AppPreferences.WindowLayout.LANDSCAPE) return INAIR_SPACE_CHOICES;
        AppPreferences.WindowLayout[] choices = java.util.Arrays.copyOf(INAIR_SPACE_CHOICES,
                INAIR_SPACE_CHOICES.length + 1);
        choices[choices.length - 1] = saved;
        return choices;
    }

    /** A rule's shape name (INAIR Space's PC stream uses the same names: Widescreen, Ultrawide). */
    static String choiceLabel(String packageName, AppPreferences.WindowLayout layout) {
        return layout.label;
    }

    private int dp(float value) { return PodUi.dp(this, value); }

    /** Compact Toolkit-default layout; keep the confirmed clear action separate. */
    private final class DefaultRow extends LinearLayout {
        private final View text, picker, divider, gap, clear;
        private final LinearLayout choice;

        DefaultRow(View text, LinearLayout choice, View picker, View divider, View gap, View clear) {
            super(WindowLayoutAppsActivity.this);
            this.text = text;
            this.choice = choice;
            this.picker = picker;
            this.divider = divider;
            this.gap = gap;
            this.clear = clear;
            setGravity(Gravity.TOP);
            addView(text, new LinearLayout.LayoutParams(-1, -2));
            addView(choice, new LinearLayout.LayoutParams(-1, -2));
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            // Same 600dp breakpoint as the search/filter row: from there the picker and Clear share a row, otherwise
            // they stack. A wider card puts that row beside the text, so its right side isn't left empty.
            boolean wide = View.MeasureSpec.getMode(widthSpec) != View.MeasureSpec.UNSPECIFIED
                    && View.MeasureSpec.getSize(widthSpec) >= dp(600);
            boolean side = wide && View.MeasureSpec.getSize(widthSpec) >= dp(760);
            setOrientation(side ? HORIZONTAL : VERTICAL);
            setGravity(side ? Gravity.CENTER_VERTICAL : Gravity.TOP);
            LinearLayout.LayoutParams textParams = (LinearLayout.LayoutParams) text.getLayoutParams();
            LinearLayout.LayoutParams choiceParams = (LinearLayout.LayoutParams) choice.getLayoutParams();
            textParams.width = side ? 0 : -1;
            textParams.weight = side ? 1f : 0f;
            textParams.setMarginEnd(side ? dp(24) : 0);
            choiceParams.width = side ? -2 : -1;
            choiceParams.topMargin = side ? 0 : dp(12);
            choice.setOrientation(wide ? HORIZONTAL : VERTICAL);
            choice.setGravity(wide ? Gravity.BOTTOM : Gravity.NO_GRAVITY);
            divider.setVisibility(wide ? GONE : VISIBLE);
            gap.setVisibility(wide ? VISIBLE : GONE);
            LinearLayout.LayoutParams pickerParams = (LinearLayout.LayoutParams) picker.getLayoutParams();
            pickerParams.width = wide ? dp(260) : -1;
            LinearLayout.LayoutParams clearParams = (LinearLayout.LayoutParams) clear.getLayoutParams();
            clearParams.width = wide ? dp(220) : -1;
            clearParams.setMarginStart(0);
            clearParams.leftMargin = clearParams.rightMargin = 0;
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    private LinearLayout.LayoutParams rowParams(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        return params;
    }

    private final class AppRow extends LinearLayout {
        final LaunchApp app;
        final LinearLayout main, head;
        final View gap;
        final PodUi.Selector selector;
        final AppPreferences.WindowLayout[] choices;
        private boolean wide;

        AppRow(LaunchApp app) {
            super(WindowLayoutAppsActivity.this);
            this.app = app;
            setOrientation(VERTICAL);
            setPadding(dp(12), dp(8), dp(12), dp(8));
            setBackground(GlassSurface.panel(WindowLayoutAppsActivity.this, 14));  // See-through app rows
            main = new LinearLayout(WindowLayoutAppsActivity.this);
            // The menu floats over the page, so the row never changes height when it opens.
            main.setGravity(Gravity.TOP);
            head = new LinearLayout(WindowLayoutAppsActivity.this);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setMinimumHeight(dp(48));
            ImageView icon = new ImageView(WindowLayoutAppsActivity.this);
            if (app.icon != null) icon.setImageDrawable(app.icon);
            else icons.add(this, icon, app.packageName);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            head.addView(icon, new LinearLayout.LayoutParams(dp(38), dp(38)));
            LinearLayout labels = new LinearLayout(WindowLayoutAppsActivity.this);
            labels.setOrientation(VERTICAL);
            labels.setPadding(dp(12), 0, dp(8), 0);
            TextView name = PodUi.readingText(WindowLayoutAppsActivity.this,
                    app.label, 14, PodUi.TEXT);
            // Full text, no ellipsis: long names and package ids wrap instead of clipping.
            name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            labels.addView(name, new LinearLayout.LayoutParams(-1, -2));
            TextView pkg = PodUi.readingText(WindowLayoutAppsActivity.this,
                    app.packageName, 12, PodUi.SECONDARY);
            pkg.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE);
            labels.addView(pkg, new LinearLayout.LayoutParams(-1, -2));
            boolean space = InairSpaceLayout.isSpace(app.packageName);
            if (space) {
                TextView note = PodUi.readingText(WindowLayoutAppsActivity.this,
                        "Set when a PC stream starts · Multi-window only", 12, PodUi.SECONDARY);
                labels.addView(note, rowParams(2));
            }
            // Toolkit's row shapes its main window only; the drawer has its own setting.
            if (getPackageName().equals(app.packageName)) {
                TextView note = PodUi.readingText(WindowLayoutAppsActivity.this,
                        "Main Toolkit window only. The app drawer has its own Window setting in its top bar.",
                        12, PodUi.SECONDARY);
                note.setTag("window-layout-toolkit-note");
                labels.addView(note, rowParams(2));
            }
            head.addView(labels, new LinearLayout.LayoutParams(0, -2, 1f));
            main.addView(head, new LinearLayout.LayoutParams(-1, -2));
            gap = new View(WindowLayoutAppsActivity.this);
            gap.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            gap.setVisibility(GONE);
            main.addView(gap, new LinearLayout.LayoutParams(dp(12), 1));
            choices = space ? spaceChoices(choiceFor(app.packageName)) : APP_CHOICES;
            selector = new PodUi.Selector(WindowLayoutAppsActivity.this,
                    "Window layout for " + app.label,
                    index -> chooseApp(app.packageName, choices[index]));
            String[] choiceLabels = new String[choices.length];
            for (int index = 0; index < choices.length; index++) {
                choiceLabels[index] = choiceLabel(app.packageName, choices[index]);
            }
            selector.setOptions(choiceLabels);
            selector.setGlass(true);  // See-through, inside the see-through app row
            // Opening a menu stages nothing; one row menu is open at a time.
            selector.setOnToggle(open -> {
                if (open) {
                    if (openRow != null && openRow != this) openRow.close();
                    openRow = this;
                } else if (openRow == this) {
                    openRow = null;
                }
            });
            main.addView(selector, new LinearLayout.LayoutParams(-1, -2));
            addView(main, new LinearLayout.LayoutParams(-1, -2));
            bind();
        }

        void close() { selector.close(); }

        void bind() {
            AppPreferences.WindowLayout selected = choiceFor(app.packageName);
            for (int index = 0; index < choices.length; index++) {
                if (choices[index] == selected) selector.setSelectedIndex(index);
            }
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            // Beside the name whenever the selector (180-240 units) and a 120-unit name fit.
            int choiceWidth = Math.max(dp(180), Math.min(selector.preferredWidthPx(), dp(240)));
            boolean nextWide = View.MeasureSpec.getSize(widthSpec)
                    >= getPaddingLeft() + getPaddingRight() + dp(38 + 12 + 120 + 12) + choiceWidth;
            if (nextWide != wide || main.getOrientation() != (nextWide ? HORIZONTAL : VERTICAL)) {
                wide = nextWide;
                main.setOrientation(wide ? HORIZONTAL : VERTICAL);
                gap.setVisibility(wide ? VISIBLE : GONE);
            }
            LinearLayout.LayoutParams headParams = (LinearLayout.LayoutParams) head.getLayoutParams();
            LinearLayout.LayoutParams choiceParams = (LinearLayout.LayoutParams) selector.getLayoutParams();
            headParams.width = wide ? 0 : -1;
            headParams.weight = wide ? 1f : 0f;
            choiceParams.width = wide ? choiceWidth : -1;
            choiceParams.topMargin = wide ? 0 : dp(6);
            choiceParams.setMarginStart(0);
            choiceParams.leftMargin = choiceParams.rightMargin = 0;
            super.onMeasure(widthSpec, heightSpec);
        }
    }
}
