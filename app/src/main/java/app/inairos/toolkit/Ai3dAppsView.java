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

/** Presentation-only implementation. */
final class Ai3dAppsView extends LinearLayout {
    interface Actions {
        void back();
        void save();
        void change(String packageName, int rule);
        void changeScope(int scope);
        void clearRules();
    }

    private static final int[] RULES = {Ai3dRules.UNCHANGED, Ai3dRules.ENABLE, Ai3dRules.DISABLE};
    private static final String[] FILTER_LABELS = {"All", "Enabled", "Disabled", "Unchanged"};
    private static final int[] SCOPES = {Ai3dWindowScope.SINGLE, Ai3dWindowScope.MULTI, Ai3dWindowScope.BOTH};
    private static final int SELECTED_FILL = PodUi.PRIMARY_FILL;

    private final Actions actions;
    private final Map<String,Integer> rules = new HashMap<>();
    private final Map<String,Row> rows = new HashMap<>();
    private final List<Row> orderedRows = new ArrayList<>();
    private final Button back, save;
    private final TextView clearRules;
    private final TextView summary, status;
    private final PodUi.Selector scopeSelector, filterSelector;
    private final ProgressBar spinner;
    private final LinearLayout statusBox;
    private final AppRowGrid rowsHost;
    private PodUi.Selector openRowSelector;
    private boolean saving, loaded, failed, dirty;
    private int scope = Ai3dWindowScope.SINGLE, filter;
    private int viewportWidthPx;
    private String query = "", rawQuery = "";
    private EditText searchInput;

    Ai3dAppsView(Context context, Actions actions) {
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
        TextView title = PodUi.readingText(context, "Per-app AI 3D", 21, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setSingleLine(false);
        title.setMaxLines(Integer.MAX_VALUE);
        title.setMinHeight(dp(46));
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        save = PodUi.headerSaveButton(context, "Save per-app AI 3D rules");
        save.setOnClickListener(view -> { if (!this.saving && dirty) actions.save(); });
        header.addView(save, PodUi.headerSaveLayout(context));
        addView(PodUi.pageHeader(context, header, back, title,
                "Choose how each app opens in AI 3D"),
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
        TextView scopeLabel = PodUi.text(context, "Apply automatic rules in", 12, PodUi.SECONDARY);
        scopeLabel.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        scopeLabel.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams scopeLabelParams = new LinearLayout.LayoutParams(-1, -2);
        scopeLabelParams.topMargin = dp(2);
        scopeLabelParams.bottomMargin = dp(6);
        // The label spans the card. Controls share a row when there is room
        // and stack as full-width touch targets on narrow Pod windows.
        LinearLayout scopeBox = new LinearLayout(context);
        scopeBox.setOrientation(VERTICAL);
        scopeBox.addView(scopeLabel, scopeLabelParams);
        View scopeGap = new View(context);
        scopeGap.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        scopeGap.setVisibility(GONE);
        LinearLayout scopeRow = new LinearLayout(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                // The list's child width can retain a stale measure spec after
                // a wide INAIR window shrinks. Use the page's current width.
                boolean wide = viewportWidthPx >= dp(640);
                setOrientation(wide ? HORIZONTAL : VERTICAL);
                setGravity(wide ? Gravity.BOTTOM : Gravity.NO_GRAVITY);
                LinearLayout.LayoutParams selectorParams =
                        (LinearLayout.LayoutParams) scopeSelector.getLayoutParams();
                LinearLayout.LayoutParams clearParams =
                        (LinearLayout.LayoutParams) clearRules.getLayoutParams();
                selectorParams.width = wide ? dp(320) : -1;
                clearParams.width = wide ? dp(220) : -1;
                // A measured spacer stays visible across INAIR window resizes;
                // changing only a child's margin here can leave stale spacing.
                scopeGap.setVisibility(wide ? VISIBLE : GONE);
                clearParams.setMarginStart(0);
                clearParams.topMargin = wide ? 0 : dp(10);
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        scopeSelector = new PodUi.Selector(context, "Apply automatic AI 3D rules in", index -> {
            if (saving) return;
            actions.changeScope(SCOPES[index]);
        });
        String[] scopeLabels = new String[SCOPES.length];
        for (int i = 0; i < SCOPES.length; i++) scopeLabels[i] = Ai3dWindowScope.label(SCOPES[i]);
        scopeSelector.setOptions(scopeLabels);
        scopeRow.addView(scopeSelector, new LinearLayout.LayoutParams(-1, -2));
        scopeRow.addView(scopeGap, new LinearLayout.LayoutParams(dp(12), 1));
        clearRules = PodUi.readingText(context, "Clear AI 3D app rules", 14, PodUi.ERROR);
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
        clearRules.setContentDescription("Clear all automatic AI 3D app rules; window mode stays unchanged");
        clearRules.setOnClickListener(view -> {
            if (!this.saving && !rules.isEmpty()) actions.clearRules();
        });
        scopeRow.addView(clearRules, new LinearLayout.LayoutParams(-1, dp(48)));
        scopeBox.addView(scopeRow, new LinearLayout.LayoutParams(-1, -2));
        // Filters only change row visibility; they never touch AI 3D rules.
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
        // The scope card stays put above the app list when there is room; only the list scrolls.
        LinearLayout listHeader = new LinearLayout(context);
        listHeader.setOrientation(VERTICAL);
        listHeader.setTag("ai3d-apps-header");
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

        // Two columns of app rows on wide windows; the scope card above stays full width.
        rowsHost = new AppRowGrid(context);
        icons = new VisibleAppIcons(rowsHost, 40);
        rowsHost.setPadding(0, dp(8), 0, 0);
        list.addView(rowsHost, new LinearLayout.LayoutParams(-1, -2));
        PinnedHeaderScroll pinned = new PinnedHeaderScroll(context, listHeader, list, scroll);
        pinned.reserve(dp(46));
        pinned.setTag("ai3d-apps-pinned");
        addView(pinned, new LinearLayout.LayoutParams(-1, 0, 1f));
        SearchKeyboard.wrapContents(this, searchInput);
        bindClearAction();
        bindScope();
        refresh();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int nextWidth = MeasureSpec.getSize(widthSpec);
        viewportWidthPx = nextWidth;
        super.onMeasure(widthSpec, heightSpec);
    }

    void saveUiState(android.os.Bundle out){out.putString("ai3d_query",searchInput.getText().toString());out.putInt("ai3d_filter",filter);}
    /** Opened from the app drawer's menu for one app: search for that app's name. */
    void presetQuery(String text){if(text==null||text.isEmpty())return;searchInput.setText(text);searchInput.setSelection(searchInput.length());refresh();}
    void restoreUiState(android.os.Bundle state){if(state==null)return;filter=Math.max(0,Math.min(FILTER_LABELS.length-1,state.getInt("ai3d_filter",0)));searchInput.setText(state.getString("ai3d_query",""));searchInput.setSelection(searchInput.length());refresh();}

    void setScope(int next) {
        if (!Ai3dWindowScope.valid(next)) return;
        scope = next;
        bindScope();
        refresh();
    }

    private void bindScope() {
        for (int i = 0; i < SCOPES.length; i++) {
            if (SCOPES[i] == scope) scopeSelector.setSelectedIndex(i);
        }
    }

    void setRules(Map<String,Integer> next) {
        rules.clear();
        if (next != null) rules.putAll(next);
        for (Row row : orderedRows) row.bind(ruleFor(row.app.packageName()));
        bindClearAction();
        refresh();
    }

    void setApps(List<Ai3dAppsActivity.App> apps, boolean error) {
        icons.reset(rowsHost);
        rowsHost.removeAllViews();
        openRowSelector = null;
        rows.clear();
        orderedRows.clear();
        loaded = true;
        failed = error;
        if (apps != null) {
            for (Ai3dAppsActivity.App app : apps) {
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
        scopeSelector.setEnabled(!value);
        bindScope();
        for (Row row : orderedRows) row.setEnabledForEdit(!value);
    }

    /** Close transient choice overlays before this Activity loses focus or handles Back. */
    boolean closeMenus() {
        boolean wasOpen = scopeSelector.isOpen() || filterSelector.isOpen()
                || (openRowSelector != null && openRowSelector.isOpen());
        scopeSelector.close();
        filterSelector.close();
        if (openRowSelector != null) openRowSelector.close();
        return wasOpen;
    }

    private int ruleFor(String pkg) {
        Integer rule = rules.get(pkg);
        return rule != null && (rule == Ai3dRules.ENABLE || rule == Ai3dRules.DISABLE)
                ? rule : Ai3dRules.UNCHANGED;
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
        TextView title = PodUi.readingText(context, "Automatic AI 3D", 14, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        card.addView(title, new LinearLayout.LayoutParams(-1, -2));
        TextView body = PodUi.readingText(context, "", 13, PodUi.SECONDARY);
        android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(
                "Turns AI 3D on or off when an app opens or you return to it. Apps that don't support it are skipped.\n");
        int depth = text.length();
        text.append(Ai3dRules.DEPTH_LABEL);
        text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), depth, text.length(), 0);
        text.setSpan(new android.text.style.ForegroundColorSpan(PodUi.TEXT), depth, text.length(), 0);
        text.append(" ").append(Ai3dRules.DEPTH_HELP);
        body.setText(PodUi.withRequires(text, "3D display mode, " + PodUi.NEEDS_TOOLKIT));
        body.setLineSpacing(0, 1.2f);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(-1, -2);
        bodyParams.topMargin = dp(6);
        card.addView(body, bodyParams);
        LinearLayout.LayoutParams scopeParams = new LinearLayout.LayoutParams(-1, -2);
        scopeParams.topMargin = dp(10);
        card.addView(scopeBox, scopeParams);
        return card;
    }

    /** Applies the search filter and refreshes summary/status without touching scroll. */
    private void refresh() {
        int visible = 0;
        for (Row row : orderedRows) {
            boolean nameMatches = WidgetPickerSearch.matches(row.app.label(), query)
                    || (getContext().getPackageName().equals(row.app.packageName())
                            && WidgetPickerSearch.matches("Toolkit", query));
            int rowRule = ruleFor(row.app.packageName());
            boolean ruleMatches = filter == 0 || (filter == 1 && rowRule == Ai3dRules.ENABLE)
                    || (filter == 2 && rowRule == Ai3dRules.DISABLE)
                    || (filter == 3 && rowRule == Ai3dRules.UNCHANGED);
            boolean show = nameMatches && ruleMatches;
            row.setVisibility(show ? VISIBLE : GONE);
            if (show) visible++;
        }
        filterSelector.setSelectedIndex(filter);
        int count = 0;
        for (int rule : rules.values()) {
            if (rule == Ai3dRules.ENABLE || rule == Ai3dRules.DISABLE) count++;
        }
        summary.setText(count == 0 ? "No automatic AI 3D rules selected"
                : count + (count == 1 ? " app rule selected" : " app rules selected")
                    + " · " + Ai3dWindowScope.label(scope));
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
        final Ai3dAppsActivity.App app;
        private final LinearLayout head;
        private View controlGap;
        private final PodUi.Selector control;
        private int current = Ai3dRules.UNCHANGED;
        private boolean wide;

        Row(Context context, Ai3dAppsActivity.App app) {
            super(context);
            this.app = app;
            String label = app.label() == null ? "" : app.label();
            boolean available = !app.excluded() && Ai3dRules.packageName(app.packageName());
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
                String reason = app.packageName().equals(context.getPackageName())
                        ? "Excluded by INAIR AI 3D" : "Unavailable in Toolkit";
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
                setBackground(GlassSurface.panel(context, 14));
                return;
            }
            setGravity(Gravity.TOP);
            head.setMinimumHeight(dp(48));
            control = new PodUi.Selector(context, "Automatic AI 3D rule for " + label, index -> {
                if (Ai3dAppsView.this.saving || app.excluded() || RULES[index] == current) return;
                actions.change(app.packageName(), RULES[index]);
            });
            String[] choices = new String[RULES.length];
            for (int i = 0; i < RULES.length; i++) choices[i] = Ai3dRules.label(RULES[i]);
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
            boolean active = rule != Ai3dRules.UNCHANGED;
            setBackground(GlassSurface.panel(getContext(), 14, active));  // See-through app rows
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
