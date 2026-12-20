package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.StateListDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Presentation only. Cloned from the per-app AI 3D page; multi-window only, so no scope selector. */
final class WindowPositionAppsView extends LinearLayout {
    interface Actions {
        void back();
        void save();
        void change(String packageName, int rule);
        void clearRules();
    }

    // Top center, Bottom center, then Center & recenter view, as in every window position list.
    private static final int[] RULES = {WindowPositionRules.DEFAULT, WindowPositionRules.TOP_CENTER,
            WindowPositionRules.BOTTOM_CENTER, WindowPositionRules.CENTER};
    private static final String[] FILTER_LABELS = {"All", "Top center", "Bottom center", "Center & recenter view",
            "Leave unchanged"};
    // The rule each filter (after All) keeps.
    private static final int[] FILTER_RULES = {0, WindowPositionRules.TOP_CENTER,
            WindowPositionRules.BOTTOM_CENTER, WindowPositionRules.CENTER,
            WindowPositionRules.DEFAULT};
    private static final int SELECTED_FILL = PodUi.PRIMARY_FILL;

    private final Actions actions;
    private final Map<String,Integer> rules = new HashMap<>();
    private final Map<String,Row> rows = new HashMap<>();
    private final List<Row> orderedRows = new ArrayList<>();
    private final Button back, save;
    private final TextView clearRules;
    private final TextView summary, status;
    private final PodUi.Selector filterSelector;
    private final ProgressBar spinner;
    private final LinearLayout statusBox;
    private final AppRowGrid rowsHost;
    private PodUi.Selector openRowSelector;
    private boolean saving, loaded, failed, dirty;
    private int filter;
    private int viewportWidthPx;
    private String query = "", rawQuery = "";
    private EditText searchInput;

    WindowPositionAppsView(Context context, Actions actions) {
        super(context);
        this.actions = actions;
        setOrientation(VERTICAL);
        setBackground(PodUi.pageBackground(getContext()));
        int inset = PodUi.windowClass(context) == PodUi.WindowClass.PORTRAIT ? 16 : 24;

        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(inset), dp(12), dp(inset), dp(10));
        header.setBackgroundColor(PodUi.SURFACE_RAISED);
        back = PodUi.backButton(context);
        back.setContentDescription("Back without saving");
        back.setOnClickListener(view -> { if (!this.saving) actions.back(); });
        header.addView(back, PodUi.backLayout(context));
        TextView title = PodUi.readingText(context, "Window position", 21, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setSingleLine(false);
        title.setMaxLines(Integer.MAX_VALUE);
        title.setMinHeight(dp(46));
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        save = PodUi.headerSaveButton(context, "Save window position rules");
        save.setOnClickListener(view -> { if (!this.saving && dirty) actions.save(); });
        header.addView(save, PodUi.headerSaveLayout(context));
        addView(PodUi.pageHeader(context, header, back, title,
                "Choose where each app's window opens"),
                new LinearLayout.LayoutParams(-1, -2));

        LinearLayout tools = new LinearLayout(context);
        tools.setOrientation(VERTICAL);
        tools.setPadding(dp(inset), dp(2), dp(inset), dp(4));  // The list starts close below the search
        // No band; the search sits on the page like the Clear top bar above it.
        summary = PodUi.text(context, "", 12, PodUi.SECONDARY);
        summary.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        summary.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        summary.setMinHeight(dp(28));
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        tools.addView(summary, new LinearLayout.LayoutParams(-1, -2));
        // Multi-window only: the card holds just the clear action. It keeps a readable
        // width on wide windows and spans the card on narrow Pod windows.
        LinearLayout scopeBox = new LinearLayout(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                LinearLayout.LayoutParams clearParams =
                        (LinearLayout.LayoutParams) clearRules.getLayoutParams();
                clearParams.width = viewportWidthPx >= dp(640) ? dp(260) : -1;
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        scopeBox.setOrientation(VERTICAL);
        clearRules = PodUi.readingText(context, "Clear window position rules", 14, PodUi.ERROR);
        // Disabled stays at full opacity: dim text on the shared inactive surface.
        clearRules.setTextColor(new android.content.res.ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{PodUi.DISABLED_TEXT, PodUi.ERROR}));
        clearRules.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        clearRules.setPadding(dp(14), 0, dp(14), 0);
        clearRules.setMinHeight(dp(48));
        clearRules.setClickable(true);
        clearRules.setFocusable(true);
        clearRules.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL, PodUi.ERROR, 12, context));
        clearRules.setContentDescription("Clear all window position rules; open windows stay where they are");
        clearRules.setOnClickListener(view -> {
            if (!this.saving && !rules.isEmpty()) actions.clearRules();
        });
        scopeBox.addView(clearRules, new LinearLayout.LayoutParams(-1, dp(48)));
        // Filters only change row visibility; they never touch window position rules.
        filterSelector = new PodUi.Selector(context, "Show apps", index -> {
            filter = index;
            refresh();
        });
        filterSelector.setOptions(FILTER_LABELS);
        LinearLayout.LayoutParams searchRowParams = new LinearLayout.LayoutParams(-1, -2);
        searchInput = searchField(context);
        tools.addView(new PodUi.SearchFilterRow(context, searchInput, filterSelector),
                searchRowParams);
        addView(tools, new LinearLayout.LayoutParams(-1, -2));

        ToolkitScrollView scroll = new ToolkitScrollView(context);
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.BG, PodUi.BORDER, PodUi.BLUE);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        // The rules card stays put above the app list when there is room; only the list scrolls.
        LinearLayout listHeader = new LinearLayout(context);
        listHeader.setOrientation(VERTICAL);
        listHeader.setTag("window-position-header");
        listHeader.setPadding(dp(inset), dp(4), dp(inset), 0);
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(VERTICAL);
        list.setPadding(dp(inset), 0, dp(inset), dp(28));
        View info = infoCard(context, scopeBox);
        listHeader.addView(info, new LinearLayout.LayoutParams(-1, -2));
        SearchImeSupport.collapseAboveResults(searchInput, scroll, info, summary);

        statusBox = new LinearLayout(context);
        statusBox.setOrientation(VERTICAL);
        statusBox.setGravity(Gravity.CENTER_HORIZONTAL);
        statusBox.setPadding(0, dp(28), 0, dp(28));
        spinner = new ProgressBar(context);
        spinner.setIndeterminate(true);
        spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(PodUi.BLUE));
        statusBox.addView(spinner, new LinearLayout.LayoutParams(dp(32), dp(32)));
        status = PodUi.text(context, "", 14, PodUi.SECONDARY);
        status.setLineSpacing(0, 1.15f);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
        statusParams.topMargin = dp(10);
        statusBox.addView(status, statusParams);
        list.addView(statusBox, new LinearLayout.LayoutParams(-1, -2));

        // Two columns of app rows on wide windows; the rules card above stays full width.
        rowsHost = new AppRowGrid(context);
        icons = new VisibleAppIcons(rowsHost, 40);
        rowsHost.setPadding(0, dp(8), 0, 0);
        list.addView(rowsHost, new LinearLayout.LayoutParams(-1, -2));
        PinnedHeaderScroll pinned = new PinnedHeaderScroll(context, listHeader, list, scroll);
        pinned.reserve(dp(PodUi.windowClass(context) == PodUi.WindowClass.PORTRAIT ? 27 : 84));
        pinned.setTag("window-position-pinned");
        addView(pinned, new LinearLayout.LayoutParams(-1, 0, 1f));
        SearchKeyboard.wrapContents(this, searchInput);
        bindClearAction();
        refresh();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int nextWidth = MeasureSpec.getSize(widthSpec);
        viewportWidthPx = nextWidth;
        super.onMeasure(widthSpec, heightSpec);
    }

    void saveUiState(android.os.Bundle out){out.putString("window_position_query",searchInput.getText().toString());out.putInt("window_position_filter",filter);}
    /** Opened from the app drawer's menu for one app: search for that app's name. */
    void presetQuery(String text){if(text==null||text.isEmpty())return;searchInput.setText(text);searchInput.setSelection(searchInput.length());refresh();}
    void restoreUiState(android.os.Bundle state){if(state==null)return;filter=Math.max(0,Math.min(FILTER_LABELS.length-1,state.getInt("window_position_filter",0)));searchInput.setText(state.getString("window_position_query",""));searchInput.setSelection(searchInput.length());refresh();}

    void setRules(Map<String,Integer> next) {
        rules.clear();
        if (next != null) rules.putAll(next);
        for (Row row : orderedRows) row.bind(ruleFor(row.app.packageName()));
        bindClearAction();
        refresh();
    }

    void setApps(List<WindowPositionAppsActivity.App> apps, boolean error) {
        icons.reset(rowsHost);
        rowsHost.removeAllViews();
        openRowSelector = null;
        rows.clear();
        orderedRows.clear();
        loaded = true;
        failed = error;
        if (apps != null) {
            for (WindowPositionAppsActivity.App app : apps) {
                if (app == null || app.packageName() == null || rows.containsKey(app.packageName())) continue;
                Row row = new Row(getContext(), app);
                row.bind(ruleFor(app.packageName()));
                row.setEnabledForEdit(!saving);
                rows.put(app.packageName(), row);
                orderedRows.add(row);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
                params.topMargin = dp(8);
                rowsHost.addView(row, params);
            }
        }
        refresh();
    }

    /** Save is available only while the draft differs from what is saved. */
    void setDirty(boolean value) {
        dirty = value;
        save.setEnabled(dirty && !saving);
    }

    void setSaving(boolean value) {
        saving = value;
        save.setEnabled(!value && dirty);
        save.setText(value ? "Saving…" : "Save");
        back.setEnabled(!value);
        bindClearAction();
        for (Row row : orderedRows) row.setEnabledForEdit(!value);
    }

    /** Close transient choice overlays before this Activity loses focus or handles Back. */
    boolean closeMenus() {
        boolean wasOpen = filterSelector.isOpen()
                || (openRowSelector != null && openRowSelector.isOpen());
        filterSelector.close();
        if (openRowSelector != null) openRowSelector.close();
        return wasOpen;
    }

    private int ruleFor(String pkg) {
        Integer rule = rules.get(pkg);
        return rule != null && WindowPositionRules.validRule(rule) ? rule : WindowPositionRules.DEFAULT;
    }

    private void bindClearAction() {
        boolean enabled = !saving && !rules.isEmpty();
        clearRules.setEnabled(enabled);
    }

    private int dp(float value) { return PodUi.dp(getContext(), value); }

    private EditText searchField(Context context) {
        EditText search = new EditText(context);
        search.setSingleLine(true);
        search.setHint("Search apps by name...");
        search.setHintTextColor(PodUi.SECONDARY);
        search.setTextColor(PodUi.TEXT);
        search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(context));
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_focused},
                PodUi.roundRect(PodUi.SURFACE, PodUi.BLUE, 14, context, 2));
        background.addState(new int[]{android.R.attr.state_hovered},
                PodUi.roundRect(PodUi.SURFACE, PodUi.SECONDARY, 14, context));
        background.addState(new int[]{}, PodUi.roundRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 14, context));
        search.setBackground(background);
        search.setPadding(dp(14), 0, dp(14), 0);
        SearchImeSupport.configure(search, EditorInfo.IME_ACTION_DONE);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                rawQuery = s == null ? "" : s.toString().trim();
                query = rawQuery.toLowerCase(Locale.ROOT);
                refresh();
            }
            @Override public void afterTextChanged(Editable editable) {}
        });
        return search;
    }

    private View infoCard(Context context, View scopeBox) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(PodUi.pageCard(14, context));
        LinearLayout about = new LinearLayout(context);
        about.setOrientation(VERTICAL);
        TextView title = PodUi.readingText(context, "Automatic window position", 14, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        about.addView(title, new LinearLayout.LayoutParams(-1, -2));
        TextView body = PodUi.readingText(context, "", 13, PodUi.SECONDARY);
        body.setTag("window-position-info");
        body.setText(PodUi.withRequires("Moves an app's window once, when it opens in Multi-window.", PodUi.NEEDS_TOOLKIT));
        body.setLineSpacing(0, 1.2f);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(-1, -2);
        bodyParams.topMargin = dp(6);
        about.addView(body, bodyParams);
        TextView choices = PodUi.readingText(context, "", 13, PodUi.SECONDARY);
        choices.setTag("window-position-choices");
        choices.setText(choiceLines());
        choices.setLineSpacing(0, 1.2f);
        card.addView(new TwoColumns(context, about, choices), new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams scopeParams = new LinearLayout.LayoutParams(-1, -2);
        scopeParams.topMargin = dp(10);
        card.addView(scopeBox, scopeParams);
        return card;
    }

    /** Each choice with the same name and line as its menu. */
    static CharSequence choiceLines() {
        android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder();
        for (int rule : WindowPositionRules.ORDER) {
            if (text.length() > 0) text.append('\n');
            int start = text.length();
            text.append(WindowPositionRules.label(rule)).append(':');
            text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), start, text.length(), 0);
            text.setSpan(new android.text.style.ForegroundColorSpan(PodUi.TEXT), start, text.length(), 0);
            text.append(' ').append(WindowPositionRules.menuLine(WindowPositionRules.APP_WINDOW, rule, false));
        }
        return text;
    }

    /** Side by side in a wide card, the second below the first in a narrow one. */
    private static final class TwoColumns extends LinearLayout {
        private static final int SIDE_BY_SIDE_DP = 620;
        private final View first, second;

        TwoColumns(Context context, View first, View second) {
            super(context);
            this.first = first;
            this.second = second;
            addView(first, new LinearLayout.LayoutParams(-1, -2));
            addView(second, new LinearLayout.LayoutParams(-1, -2));
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            boolean side = MeasureSpec.getSize(widthSpec) >= PodUi.dp(getContext(), SIDE_BY_SIDE_DP);
            setOrientation(side ? HORIZONTAL : VERTICAL);
            setGravity(Gravity.CENTER_VERTICAL);
            place(first, side, 0, 0);
            place(second, side, side ? PodUi.dp(getContext(), 24) : 0, side ? 0 : PodUi.dp(getContext(), 6));
            super.onMeasure(widthSpec, heightSpec);
        }

        private static void place(View column, boolean side, int start, int top) {
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) column.getLayoutParams();
            params.width = side ? 0 : -1;
            params.weight = side ? 1f : 0f;
            params.setMarginStart(start);
            params.topMargin = top;
        }
    }

    /** Applies the search filter and refreshes summary/status without touching scroll. */
    private void refresh() {
        int visible = 0;
        for (Row row : orderedRows) {
            boolean nameMatches = WidgetPickerSearch.matches(row.app.label(), query)
                    || (getContext().getPackageName().equals(row.app.packageName())
                            && WidgetPickerSearch.matches("Toolkit", query));
            int rowRule = ruleFor(row.app.packageName());
            boolean ruleMatches = filter == 0 || rowRule == FILTER_RULES[filter];
            boolean show = nameMatches && ruleMatches;
            row.setVisibility(show ? VISIBLE : GONE);
            if (show) visible++;
        }
        filterSelector.setSelectedIndex(filter);
        int count = 0;
        for (int rule : rules.values()) {
            if (WindowPositionRules.validRule(rule)) count++;
        }
        summary.setText(count == 0 ? "No window position rules selected"
                : count + (count == 1 ? " app rule selected" : " app rules selected")
                    + " · Multi-window only");
        summary.setTextColor(count > 0 ? PodUi.TEXT : PodUi.SECONDARY);
        String message = null;
        int color = PodUi.SECONDARY;
        if (!loaded) message = "Loading apps…";
        else if (failed) { message = "Could not load the app list. Your saved rules are unchanged."; color = PodUi.WARNING; }
        else if (orderedRows.isEmpty()) message = "No launchable apps were found";
        else if (visible == 0) message = rawQuery.isEmpty() ? "No apps in this filter"
                : "No apps match “" + rawQuery + "” in this filter";
        statusBox.setVisibility(message == null ? GONE : VISIBLE);
        spinner.setVisibility(!loaded ? VISIBLE : GONE);
        if (message != null) { status.setText(message); status.setTextColor(color); }
    }

    private final VisibleAppIcons icons;
    void closeIcons() { icons.release(); }

    private final class Row extends LinearLayout {
        final WindowPositionAppsActivity.App app;
        private final LinearLayout head;
        private View controlGap;
        private final PodUi.Selector control;
        private int current = WindowPositionRules.DEFAULT;
        private boolean wide;

        Row(Context context, WindowPositionAppsActivity.App app) {
            super(context);
            this.app = app;
            String label = app.label() == null ? "" : app.label();
            boolean available = !app.excluded() && WindowPositionRules.packageName(app.packageName());
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(64));
            setPadding(dp(12), dp(10), dp(12), dp(10));

            head = new LinearLayout(context);
            head.setGravity(Gravity.CENTER_VERTICAL);
            ImageView icon = new ImageView(context);
            if (app.icon() != null) icon.setImageDrawable(app.icon());
            else icons.add(this, icon, app.packageName());
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (!available) icon.setAlpha(.45f);
            head.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));
            LinearLayout names = new LinearLayout(context);
            names.setOrientation(VERTICAL);
            names.setPadding(dp(12), 0, dp(8), 0);
            TextView name = PodUi.readingText(context, label, 15, available ? PodUi.TEXT : PodUi.SECONDARY);
            name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            names.addView(name, new LinearLayout.LayoutParams(-1, -2));
            if (!available) {
                String reason = WindowPositionRules.excluded(app.packageName())
                        ? "INAIR system window" : "Unavailable in Toolkit";
                TextView note = PodUi.readingText(context, reason, 12, PodUi.SECONDARY);
                note.setSingleLine(true);
                note.setEllipsize(TextUtils.TruncateAt.END);
                names.addView(note, new LinearLayout.LayoutParams(-1, -2));
                setContentDescription(label + ", " + reason);
                setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            }
            head.addView(names, new LinearLayout.LayoutParams(0, -2, 1f));
            addView(head, new LinearLayout.LayoutParams(-1, -2));

            if (!available) {
                control = null;
                setBackground(GlassSurface.panel(context, 14));  // See-through app rows
                return;
            }
            setGravity(Gravity.TOP);
            head.setMinimumHeight(dp(48));
            control = new PodUi.Selector(context, "Window position for " + label, index -> {
                if (WindowPositionAppsView.this.saving || app.excluded() || RULES[index] == current) return;
                actions.change(app.packageName(), RULES[index]);
            });
            String[] choices = new String[RULES.length];
            for (int i = 0; i < RULES.length; i++) choices[i] = WindowPositionRules.label(RULES[i]);
            control.setOptions(choices);
            control.setGlass(true);  // See-through, inside the see-through app row
            // Keep at most one row menu open; opening never changes a rule.
            control.setOnToggle(open -> {
                if (open) {
                    PodUi.Selector previous = openRowSelector;
                    openRowSelector = control;
                    if (previous != null && previous != control) previous.close();
                } else if (openRowSelector == control) {
                    openRowSelector = null;
                }
            });
            controlGap = new View(context);
            controlGap.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            controlGap.setVisibility(GONE);
            addView(controlGap, new LinearLayout.LayoutParams(dp(16), 1));
            addView(control, new LinearLayout.LayoutParams(-1, -2));
        }

        void bind(int rule) {
            if (control == null) return;
            current = rule;
            for (int i = 0; i < RULES.length; i++) {
                if (RULES[i] == rule) control.setSelectedIndex(i);
            }
            boolean active = rule != WindowPositionRules.DEFAULT;
            setBackground(GlassSurface.panel(getContext(), 14, active));
        }

        void setEnabledForEdit(boolean enabled) {
            if (control == null) return;
            control.setEnabled(enabled);
            control.setAlpha(enabled ? 1f : .55f);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            if (control != null) {
                int width = MeasureSpec.getSize(widthSpec);
                // Beside the name whenever the rule (200-260 units) and a 120-unit name fit.
                int ruleWidth = Math.max(dp(200), Math.min(control.preferredWidthPx(), dp(260)));
                boolean nextWide = width >= getPaddingLeft() + getPaddingRight()
                        + dp(38 + 12 + 120 + 12) + ruleWidth;
                LinearLayout.LayoutParams headParams = (LinearLayout.LayoutParams) head.getLayoutParams();
                LinearLayout.LayoutParams controlParams = (LinearLayout.LayoutParams) control.getLayoutParams();
                if (nextWide != wide || getOrientation() != (nextWide ? HORIZONTAL : VERTICAL)) {
                    wide = nextWide;
                    setOrientation(wide ? HORIZONTAL : VERTICAL);
                    controlGap.setVisibility(wide ? VISIBLE : GONE);
                }
                if (wide) {
                    headParams.width = 0; headParams.weight = 1f;
                    controlParams.width = ruleWidth;
                    controlParams.topMargin = 0;
                    controlParams.setMarginStart(0);
                } else {
                    headParams.width = -1; headParams.weight = 0f;
                    controlParams.width = -1;
                    controlParams.topMargin = dp(6);
                    controlParams.setMarginStart(0);
                }
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }
}
