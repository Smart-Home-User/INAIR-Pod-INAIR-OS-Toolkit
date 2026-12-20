package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * "All settings": every setting in one place. Rows come from {@link AllSettingsCatalog} (the main page's
 * settings search index plus a one-line description, and the current value and default where a setting is one
 * value). Search uses the same matching as the main page's search; the filter shows all settings, the ones changed
 * from their default, the ones hidden by default, or every reset. One see-through card per page (in the order the pages are reached
 * from the main page), its name in a tinted strip, its settings in 1, 2 or 3 columns by window width. A row opens its
 * setting's page, as a search result does; nothing changes a setting here.
 */
public final class AllSettingsActivity extends ToolkitActivity {
    /** Resets lists every reset (they open their page; nothing is reset from here). */
    static final String[] FILTERS = {"All settings", "Changed from default", "Hidden by default", "Resets"};

    private final List<AllSettingsCatalog.Row> rows = AllSettingsCatalog.rows();
    private EditText search;
    private PodUi.Selector filterSelector;
    private TextView summary, empty;
    private LinearLayout sectionsHost;
    private String query = "";
    private int filterIndex;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(PodUi.BG);
        getWindow().setNavigationBarColor(PodUi.BG);
        SearchImeSupport.resizeActivity(getWindow());
        if (state != null) {
            query = state.getString("query", "");
            filterIndex = Math.max(0, Math.min(FILTERS.length - 1, state.getInt("filter", 0)));
        }
        setContentView(buildContent());
        PodUi.immersive(getWindow().getDecorView());
        search.setText(query);
        search.setSelection(search.length());
        filterSelector.setSelectedIndex(filterIndex);
        refresh();
    }

    @Override protected void onResume() {
        super.onResume();
        PodUi.immersive(getWindow().getDecorView());
        refresh();  // a setting may have changed on its own page
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("query", query);
        out.putInt("filter", filterIndex);
        super.onSaveInstanceState(out);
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
        back.setContentDescription("Back");
        back.setOnClickListener(view -> onBackPressed());
        header.addView(back, PodUi.backLayout(this));
        TextView title = PodUi.readingText(this, AllSettingsCatalog.TITLE, 20, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setMinHeight(dp(46));
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(PodUi.pageHeader(this, header, back, title, "Every setting in one place"),
                new LinearLayout.LayoutParams(-1, -2));

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.VERTICAL);
        tools.setPadding(dp(inset), dp(2), dp(inset), dp(4));  // The list starts close below the search
        // No band; the search sits on the page like the Clear top bar above it.
        summary = PodUi.text(this, "", 12, PodUi.SECONDARY);
        summary.setTag("all-settings-summary");
        summary.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        summary.setMinHeight(dp(28));
        summary.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        tools.addView(summary, new LinearLayout.LayoutParams(-1, -2));
        search = new EditText(this);
        search.setTag("all-settings-search");
        search.setSingleLine(true);
        PodUi.fitHint(search, "Search settings & voice commands...", "Search settings...", "Search");
        search.setHintTextColor(PodUi.SECONDARY);
        search.setTextColor(PodUi.TEXT);
        search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(this));
        search.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 14, this));
        search.setPadding(dp(14), 0, dp(14), 0);
        SearchImeSupport.configure(search, EditorInfo.IME_ACTION_DONE);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = s == null ? "" : s.toString();
                refresh();
            }
            @Override public void afterTextChanged(Editable value) {}
        });
        filterSelector = new PodUi.Selector(this, "Show", index -> {
            filterIndex = index;
            filterSelector.setSelectedIndex(index);  // the selector doesn't relabel itself
            refresh();
        });
        filterSelector.setOptions(FILTERS);
        LinearLayout.LayoutParams searchRowParams = new LinearLayout.LayoutParams(-1, -2);
        tools.addView(new PodUi.SearchFilterRow(this, search, filterSelector), searchRowParams);
        root.addView(tools, new LinearLayout.LayoutParams(-1, -2));

        ToolkitScrollView scroll = new ToolkitScrollView(this);
        scroll.setTag("all-settings-scroll");
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.BG, PodUi.BORDER, PodUi.BLUE);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(inset), 0, dp(inset), dp(28));
        empty = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
        empty.setTag("all-settings-empty");
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0, dp(24), 0, dp(24));
        content.addView(empty, new LinearLayout.LayoutParams(-1, -2));
        sectionsHost = new LinearLayout(this);
        sectionsHost.setOrientation(LinearLayout.VERTICAL);
        content.addView(sectionsHost, new LinearLayout.LayoutParams(-1, -2));
        scroll.addView(content, new android.widget.ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        SearchKeyboard.wrapContents(root, search);
        return root;
    }

    /** Rebuilds the sections for the query and filter (and the current values). */
    private void refresh() {
        if (sectionsHost == null) return;
        Set<SettingsSearch.Entry> found = query.trim().isEmpty() ? null : new HashSet<>(SettingsSearch.search(query));
        int changedCount = 0;
        for (AllSettingsCatalog.Row row : rows) if (row.changed(this)) changedCount++;
        String counts = rows.size() + " settings · " + changedCount + " changed from default";
        summary.setText(counts);
        sectionsHost.removeAllViews();
        int shown = 0;
        for (AllSettingsCatalog.Section section : AllSettingsCatalog.sections(rows)) {
            List<AllSettingsCatalog.Row> visible = new ArrayList<>();
            for (AllSettingsCatalog.Row row : section.rows()) {
                if (found != null && !row.foundIn(found)) continue;
                if (filterIndex == 1 && !row.changed(this)) continue;
                if (filterIndex == 2 && !row.hiddenByDefault()) continue;
                if (filterIndex == 3 && !AllSettingsCatalog.isReset(row.entry().title())) continue;
                visible.add(row);
            }
            if (visible.isEmpty()) continue;
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
            cardParams.topMargin = dp(sectionsHost.getChildCount() == 0 ? 4 : 14);
            sectionsHost.addView(sectionCard(section, visible), cardParams);
            shown += visible.size();
        }
        empty.setVisibility(shown == 0 ? View.VISIBLE : View.GONE);
        empty.setText(filterIndex == 1 && query.trim().isEmpty() ? "Nothing changed from its default."
                : "No settings match. Try one word, like trackpad, widget or backup.");
    }

    /**
     * A page's settings in one see-through card, as the main page's search cards: the page's name (after
     * the pages leading to it) in a tinted strip across the top, its settings below in 1, 2 or 3 columns.
     */
    private View sectionCard(AllSettingsCatalog.Section section, List<AllSettingsCatalog.Row> visible) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setTag("all-settings-section:" + section.page());
        card.setBackground(PodUi.roundRect(CARD_FILL, CARD_EDGE, 18, this, 1));
        card.setClipToOutline(true);  // the strip and the rows' highlights follow the rounded corners
        // 3 + the highlight's 3-unit inset: a last row's highlight sits 6 from the bottom edge, as from the sides.
        card.setPadding(0, 0, 0, dp(3));

        LinearLayout strip = new LinearLayout(this);
        strip.setTag("all-settings-strip:" + section.page());
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setMinimumHeight(dp(40));
        strip.setPadding(dp(14), dp(8), dp(14), dp(8));
        strip.setBackgroundColor(STRIP_FILL);
        SpannableStringBuilder label = new SpannableStringBuilder();
        if (!section.path().isEmpty()) {
            label.append(section.path()).append(" › ");
            label.setSpan(new ForegroundColorSpan(PodUi.SECONDARY), 0, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        int pageStart = label.length();
        label.append(section.page());
        label.setSpan(new StyleSpan(Typeface.BOLD), pageStart, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView name = PodUi.readingText(this, "", 14, PodUi.TEXT);
        name.setText(label);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.START);  // the page's own name stays whole
        name.setAccessibilityHeading(true);
        name.setContentDescription(section.path().isEmpty() ? section.page() : section.page() + ", in " + section.path());
        strip.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        int changed = 0;
        for (AllSettingsCatalog.Row row : visible) if (row.changed(this)) changed++;
        TextView count = PodUi.text(this, (visible.size() == 1 ? "1 setting" : visible.size() + " settings")
                + (changed == 0 ? "" : " · " + changed + " changed"), 12, PodUi.SECONDARY);
        count.setSingleLine(true);
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(-2, -2);
        countParams.setMarginStart(dp(10));
        strip.addView(count, countParams);
        card.addView(strip, new LinearLayout.LayoutParams(-1, -2));

        RowGrid grid = new RowGrid(this);
        grid.setPadding(0, dp(3), 0, 0);
        for (AllSettingsCatalog.Row row : visible) grid.addView(row(row));
        card.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        return card;
    }

    /** One setting: name, what it does, its value and whether that's the default; tapping opens its page. */
    private View row(AllSettingsCatalog.Row row) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setTag("all-settings-row:" + row.entry().title());
        item.setClickable(true);
        item.setFocusable(true);
        item.setDefaultFocusHighlightEnabled(false);
        // The main page's search rows: an inset rounded highlight on hover, focus and press.
        StateListDrawable look = new StateListDrawable();
        look.addState(new int[]{android.R.attr.state_pressed},
                PodUi.roundRect(Color.argb(80, 47, 125, 244), Color.TRANSPARENT, 10, this, 0));
        look.addState(new int[]{android.R.attr.state_focused},
                PodUi.roundRect(Color.argb(56, 47, 125, 244), PodUi.SELECTED_FOCUS, 10, this, 2));
        look.addState(new int[]{android.R.attr.state_hovered},
                PodUi.roundRect(AppDrawerActivity.HOVER_FILL, Color.TRANSPARENT, 10, this, 0));
        look.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        item.setBackground(new InsetDrawable(look, dp(MainActivity.RESULT_HIGHLIGHT_INSET_X_DP),
                dp(MainActivity.RESULT_HIGHLIGHT_INSET_Y_DP), dp(MainActivity.RESULT_HIGHLIGHT_INSET_X_DP),
                dp(MainActivity.RESULT_HIGHLIGHT_INSET_Y_DP)));
        // After the background: an inset drawable would otherwise replace the padding.
        item.setPadding(dp(14), dp(10), dp(14), dp(10));
        TextView name = PodUi.readingText(this, row.name(), 15, PodUi.TEXT);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        item.addView(name, new LinearLayout.LayoutParams(-1, -2));
        if (!row.description().isEmpty()) {
            TextView what = PodUi.readingText(this, row.description(), 12.5f, PodUi.SECONDARY);
            LinearLayout.LayoutParams whatParams = new LinearLayout.LayoutParams(-1, -2);
            whatParams.topMargin = dp(2);
            item.addView(what, whatParams);
        }
        StringBuilder spoken = new StringBuilder(row.name()).append(". ").append(row.description());
        String current = row.current(this);
        if (current != null) {
            boolean changed = row.changed(this);
            SpannableStringBuilder value = new SpannableStringBuilder(current);
            value.setSpan(new TypefaceSpan("sans-serif-medium"), 0, value.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            int noteStart = value.length();
            value.append("  ·  ").append(changed ? "Changed from " + row.value().defaultLabel() : "Default");
            value.setSpan(new ForegroundColorSpan(changed ? PodUi.TEXT : PodUi.SECONDARY), noteStart, value.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            TextView valueView = PodUi.readingText(this, "", 13, PodUi.TEXT);
            valueView.setText(value);
            LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(-1, -2);
            valueParams.topMargin = dp(6);
            item.addView(valueView, valueParams);
            spoken.append(" Now ").append(current).append(changed ? ". Changed from the default, "
                    + row.value().defaultLabel() + "." : ". Default.");
        } else if (row.hiddenByDefault()) {  // a value already says Hidden or Shown
            TextView hidden = PodUi.readingText(this, "Hidden by default", 12.5f, PodUi.WARNING);
            LinearLayout.LayoutParams hiddenParams = new LinearLayout.LayoutParams(-1, -2);
            hiddenParams.topMargin = dp(6);
            item.addView(hidden, hiddenParams);
        }
        if (row.hiddenByDefault()) spoken.append(" Hidden by default.");
        item.setContentDescription(spoken.toString());
        item.setOnClickListener(view -> {
            if (!SettingsSearch.openAccessPage(this, row.entry()))
                startActivity(SettingsSearch.intent(this, row.entry()));
        });
        return item;
    }

    /** The main page's search cards: a see-through fill and edge. */
    static final int CARD_FILL = GlassSurface.PAGE_FILL, CARD_EDGE = Color.argb(34, 255, 255, 255),
            // Softer than a search card's lines (38): a grid of rows draws many more of them.
            LINE = Color.argb(22, 255, 255, 255);
    /**
     * The title strip: a translucent slate blue (cyan stays for links).
     * Shared by All settings, the Settings tabs, Draw gestures, Widget Deck options and App Drawer folders.
     */
    static final int STRIP_FILL = Color.argb(61, 120, 154, 181);

    /**
     * A card's rows in 1, 2 or 3 columns ({@link ColumnGrid}'s rule), each row its own height, with a thin line between
     * rows (as between the rows of a search card), starting where the names start. Rows don't share a
     * line's tallest height, so every line sits the same distance below the text above it: each row goes into the
     * column that is shortest so far (leftmost on a tie), as the main page's search cards do, so the reading order
     * stays left to right and the columns stay even.
     */
    static final class RowGrid extends ViewGroup {
        private final Paint line = new Paint();
        private int columns = 1, cell;
        private int[] lefts = new int[0], tops = new int[0], bottoms = new int[3];
        private boolean[] firstInColumn = new boolean[0];

        RowGrid(Context context) {
            super(context);
            line.setColor(LINE);
            setWillNotDraw(false);
        }

        int columns() { return columns; }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
            columns = ColumnGrid.columnsFor(width, PodUi.dp(getContext(), ColumnGrid.TILE_DP),
                    PodUi.dp(getContext(), ColumnGrid.GAP_DP));
            cell = Math.max(1, width / columns);
            int count = getChildCount();
            reserve(count);
            java.util.Arrays.fill(bottoms, 0, columns, 0);
            for (int i = 0; i < count; i++) {
                View child = getChildAt(i);
                child.measure(MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                int column = 0;
                for (int c = 1; c < columns; c++) if (bottoms[c] < bottoms[column]) column = c;
                firstInColumn[i] = bottoms[column] == 0;
                lefts[i] = column * cell;
                tops[i] = bottoms[column];
                bottoms[column] += child.getMeasuredHeight();
            }
            int height = 0;
            for (int c = 0; c < columns; c++) height = Math.max(height, bottoms[c]);
            setMeasuredDimension(MeasureSpec.getSize(widthSpec),
                    resolveSize(height + getPaddingTop() + getPaddingBottom(), heightSpec));
        }

        /** Grows the reused position arrays (outside measuring, so layout passes don't allocate). */
        private void reserve(int count) {
            if (lefts.length < count) {
                lefts = new int[count];
                tops = new int[count];
                firstInColumn = new boolean[count];
            }
            if (bottoms.length < columns) bottoms = new int[columns];
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                int x = getPaddingLeft() + lefts[i];
                if (rtl) x = r - l - x - cell;
                int y = getPaddingTop() + tops[i];
                child.layout(x, y, x + cell, y + child.getMeasuredHeight());
            }
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            int inset = PodUi.dp(getContext(), 14), thickness = PodUi.dp(getContext(), 1);
            for (int i = 0; i < getChildCount(); i++) {  // above every row but a column's first
                if (firstInColumn[i]) continue;
                View child = getChildAt(i);
                canvas.drawRect(child.getLeft() + inset, child.getTop(), child.getRight() - inset,
                        child.getTop() + thickness, line);
            }
        }
    }

    private int dp(float value) { return PodUi.dp(this, value); }
}
