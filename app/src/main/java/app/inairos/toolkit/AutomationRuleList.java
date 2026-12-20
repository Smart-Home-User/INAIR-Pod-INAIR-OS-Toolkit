package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** A recycled rule library. Keep the leading app and its partial-row offset as the window changes. */
final class AutomationRuleList extends GridView implements ScrollRailTarget {
    /** {@code on} is the card's switch; {@code status} its "Last triggered" / "Turned off" line. */
    /**
     * {@code alias}: the automation's own name ("" when none). A named card shows it as the title, then the
     * app name, a dot and the actions.
     */
    /** {@code dim}: set only for the other window mode (a mode tab shows it dimmed, saying so). */
    /** {@code lists}: with action details off, a cyan count per tab that opens its actions (empty: show the summary). */
    record Item(String pkg, String name, String summary, boolean on, String status, boolean warning, String alias,
            boolean dim, java.util.List<ActionList> lists) {
        Item {
            lists = lists == null ? java.util.List.of() : java.util.List.copyOf(lists);
        }
        Item(String pkg, String name, String summary, boolean on, String status, boolean warning, String alias,
                boolean dim) {
            this(pkg, name, summary, on, status, warning, alias, dim, java.util.List.of());
        }
        Item(String pkg, String name, String summary, boolean on, String status, boolean warning, String alias) {
            this(pkg, name, summary, on, status, warning, alias, false);
        }
        Item(String pkg, String name, String summary) { this(pkg, name, summary, true, ""); }
        Item(String pkg, String name, String summary, boolean on, String status) {
            this(pkg, name, summary, on, status, false);
        }
        Item(String pkg, String name, String summary, boolean on, String status, boolean warning) {
            this(pkg, name, summary, on, status, warning, "");
        }
    }
    private record Anchor(String pkg, int rank, int offset) {}
    private static final Anchor TOP = new Anchor(null, 0, 0);
    private final RuleAdapter rows = new RuleAdapter();
    private List<Item> items = List.of();
    private String activePackage, emptyText = "";
    private BiConsumer<ImageView, String> bindIcon;
    private Consumer<String> open;
    private BiConsumer<String, Boolean> toggle;
    private BiConsumer<View, String> menu;
    private Anchor pending;
    private int columns = 1;
    private boolean railVisible, railHover, railGesture;
    private final Paint railPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ScrollRailArtwork.Palette railPalette =
            ScrollRailArtwork.palette(PodUi.SURFACE_RAISED, PodUi.BORDER, PodUi.BLUE);
    private final ScrollRailInput railInput = new ScrollRailInput(this::seek,
            direction -> smoothScrollBy(direction * getHeight() * 2 / 3, 180));
    /**
     * The display cards' height. While set, the list's first row is one empty cell per column of that
     * height; the cards sit over it and scroll away with it. Positions below that row are rule ranks + spacers().
     */
    private int spacerHeight;
    private Runnable scrolled;

    AutomationRuleList(Context context) {
        super(context);
        setTag("automation-rule-list");
        setCacheColorHint(Color.TRANSPARENT);
        setVerticalScrollBarEnabled(false);
        setVerticalFadingEdgeEnabled(false);
        setNumColumns(1);
        setStretchMode(STRETCH_COLUMN_WIDTH);
        setHorizontalSpacing(dp(8));
        setVerticalSpacing(dp(4));
        StateListDrawable focus = new StateListDrawable();
        focus.addState(new int[]{android.R.attr.state_focused},
                PodUi.roundRect(Color.TRANSPARENT, PodUi.SELECTED_FOCUS, 12, context, 2));
        focus.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        setSelector(focus);
        setDrawSelectorOnTop(true);
        setPadding(dp(16), dp(5), dp(16), dp(10));
    }

    void configure(BiConsumer<ImageView, String> bindIcon, Consumer<String> open) {
        this.bindIcon = bindIcon;
        this.open = open;
        setAdapter(rows);
        setOnItemClickListener((parent, view, position, id) -> {
            int rank = position - spacers();
            if (rank >= 0 && rank < items.size()) open.accept(items.get(rank).pkg());
        });
    }

    /** The cards' on/off switches report here (package, on). */
    void configureToggle(BiConsumer<String, Boolean> toggle) { this.toggle = toggle; }

    /** Room for the display cards above the first rule (0: none). Keeps whatever is at the top in place. */
    void setHeaderSpace(int height) {
        if (height == spacerHeight) return;
        Anchor keep = currentAnchor();
        spacerHeight = height;
        rows.notifyDataSetChanged();
        pending = keep;
        requestLayout();
    }

    int headerSpace() { return spacerHeight; }

    /**
     * The empty cells in the first row (one per column) while there is header space. Also over an empty
     * list (a window-mode tab with no automations), so its message sits below the display cards and they scroll.
     */
    int spacers() { return spacerHeight > 0 ? columns : 0; }

    /** How far the header row has scrolled up (Integer.MAX_VALUE once it is gone; 0 without one). */
    int headerScroll() {
        if (spacers() == 0 || getChildCount() == 0) return 0;
        if (getFirstVisiblePosition() >= spacers()) return Integer.MAX_VALUE;
        return Math.max(0, getPaddingTop() - getChildAt(0).getTop());
    }

    /** D-pad Up from the first rule row leaves the list (the header row has nothing to select). */
    @Override public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
        int selected = getSelectedItemPosition();
        if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP && spacers() > 0 && selected >= 0
                && selected < 2 * spacers()) {
            View next = focusSearch(FOCUS_UP);
            return next != null && next.requestFocus(FOCUS_UP);
        }
        boolean handled = super.onKeyDown(keyCode, event);
        skipHeaderSelection();
        return handled;
    }

    @Override protected void onFocusChanged(boolean gainFocus, int direction, android.graphics.Rect previous) {
        super.onFocusChanged(gainFocus, direction, previous);
        if (gainFocus) post(this::skipHeaderSelection);
    }

    /** Keyboard selection never rests on an empty header cell. */
    private void skipHeaderSelection() {
        int selected = getSelectedItemPosition();
        if (!isInTouchMode() && spacers() > 0 && selected >= 0 && selected < spacers())
            setSelection(Math.min(getCount() - 1, spacers() + selected % columns));
    }

    void onScrolled(Runnable listener) { scrolled = listener; }

    @Override protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        super.onScrollChanged(l, t, oldl, oldt);
        if (scrolled != null) scrolled.run();  // The display cards follow first
        ActionListPopup.anchorMoved();  // An action list closes once its card has moved
    }

    /** Each card's ⋮ button, long press and the Menu key open the card's menu (anchor, package). */
    void configureMenu(BiConsumer<View, String> menu) { this.menu = menu; }

    /** What a card's kept-open action list does (Edit automation, Run now). */
    private ActionListPopup.Host actions;
    void configureActions(ActionListPopup.Host actions) { this.actions = actions; }

    /** Space turns the focused card's automation off or on (its switch isn't focusable inside the grid). */
    @Override public boolean onKeyUp(int keyCode, android.view.KeyEvent event) {
        if (keyCode == android.view.KeyEvent.KEYCODE_SPACE && toggle != null && !items.isEmpty()) {
            View selected = getSelectedView();
            if (selected instanceof PerAppAutomationsView.SavedRuleRow row && row.toggleFromKeyboard()) return true;
        }
        if (keyCode == android.view.KeyEvent.KEYCODE_MENU && menu != null && !items.isEmpty()) {
            View selected = getSelectedView();
            if (selected instanceof PerAppAutomationsView.SavedRuleRow row && row.openMenuFromKeyboard()) return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    void useColumns(int count) {
        if (columns == count) return;
        pending = currentAnchor();
        columns = count;
        setNumColumns(count);
        rows.notifyDataSetChanged();
    }

    void submit(List<Item> next, String selected, String empty, boolean resetToTop) {
        Anchor anchor = resetToTop ? TOP : currentAnchor();
        boolean changed = !items.equals(next) || !Objects.equals(emptyText, empty);
        boolean activeChanged = !Objects.equals(activePackage, selected);
        activePackage = selected;
        emptyText = empty;
        if (changed) {
            items = List.copyOf(next);
            pending = anchor;
            rows.notifyDataSetChanged();
        } else if (activeChanged) {
            for (int i = 0; i < getChildCount(); i++) {
                if (getChildAt(i) instanceof PerAppAutomationsView.SavedRuleRow row) {
                    int rank = getFirstVisiblePosition() + i - spacers();
                    if (rank >= 0 && rank < items.size() && items.get(rank).pkg().equals(row.boundPackage))
                        row.bind(items.get(rank), row.boundPackage.equals(selected));
                }
            }
        }
        if (resetToTop) {
            pending = TOP;
            requestLayout();
        }
    }

    void showList(boolean show) {
        if (show == (getVisibility() == VISIBLE)) return;
        if (!show) pending = currentAnchor();
        setVisibility(show ? VISIBLE : GONE);
    }

    void saveAnchor(Bundle state) {
        Anchor anchor = currentAnchor();
        state.putString("automation_anchor_app", anchor.pkg());
        state.putInt("automation_anchor_rank", anchor.rank());
        state.putInt("automation_anchor_offset", anchor.offset());
    }

    void restoreAnchor(Bundle state) {
        if (state == null || !state.containsKey("automation_anchor_rank")) return;
        pending = new Anchor(state.getString("automation_anchor_app"), state.getInt("automation_anchor_rank"),
                state.getInt("automation_anchor_offset"));
        requestLayout();
    }

    void scrollToRule(int rank, int offset) {
        if (items.isEmpty()) return;
        int index = Math.min(Math.max(0, rank), items.size() - 1);
        pending = new Anchor(items.get(index).pkg(), index, offset);
        requestLayout();
    }

    private Anchor currentAnchor() {
        if (pending != null) return pending;
        View first = getChildAt(0);
        if (first == null) return TOP;
        // Rank -1 is the header row (the display cards over the list), at its own offset.
        if (getFirstVisiblePosition() < spacers()) return new Anchor(null, -1, first.getTop() - getPaddingTop());
        String pkg = first instanceof PerAppAutomationsView.SavedRuleRow row ? row.boundPackage : null;
        return new Anchor(pkg, getFirstVisiblePosition() - spacers(), first.getTop() - getPaddingTop());
    }

    private int rankOf(Anchor anchor) {
        int nearest = Math.min(Math.max(0, anchor.rank()), Math.max(0, items.size() - 1));
        if (anchor.pkg() == null || items.isEmpty() || items.get(nearest).pkg().equals(anchor.pkg())) return nearest;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).pkg().equals(anchor.pkg())) return i;
        }
        return nearest;
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        Anchor anchor = pending != null ? pending : changed && getChildCount() > 0 ? currentAnchor() : null;
        pending = null;
        super.onLayout(changed, left, top, right, bottom);
        if (anchor != null && !items.isEmpty() && getChildCount() == 0) {
            pending = anchor;
        } else if (anchor != null && !items.isEmpty()) {
            // The top (or a header-row anchor) shows the header row when there is one.
            boolean header = anchor.rank() < 0 || TOP.equals(anchor) && spacers() > 0;
            int index = header ? 0 : rankOf(anchor);
            int leading = header ? 0 : spacers() + index - index % columns;
            int anchorOffset = anchor.rank() < 0 && spacers() == 0 ? 0 : anchor.offset();
            View target = getChildAt(leading - getFirstVisiblePosition());
            int offset = target == null ? anchorOffset : Math.max(1 - target.getHeight(), anchorOffset);
            if (getFirstVisiblePosition() != leading || getChildAt(0).getTop() - getPaddingTop() != offset) {
                if (isInTouchMode()) {
                    // GridView's setSelectionFromTop uses its keyboard selection even in touch mode.
                    if (target == null) {
                        setSelection(leading);
                        super.onLayout(false, left, top, right, bottom);
                        target = getChildAt(leading - getFirstVisiblePosition());
                    }
                    if (target != null) {
                        int desiredTop = getPaddingTop() + Math.max(1 - target.getHeight(), anchorOffset);
                        scrollListBy(target.getTop() - desiredTop);
                    }
                } else {
                    setSelectionFromTop(leading, offset);
                    super.onLayout(false, left, top, right, bottom);
                }
            }
        }
        if (scrolled != null) scrolled.run();
        boolean overflow = canScrollVertically(-1) || canScrollVertically(1);
        if (overflow != railVisible) {
            railVisible = overflow;
            pending = currentAnchor();
            setPadding(dp(16), getPaddingTop(), dp(16) + (overflow ? dp(ScrollRailMetrics.GUTTER) : 0), getPaddingBottom());
            post(this::requestLayout);
        }
    }

    private final class RuleAdapter extends BaseAdapter {
        @Override public int getCount() { return (items.isEmpty() ? 1 : items.size()) + spacers(); }
        @Override public Item getItem(int position) {
            return items.isEmpty() || position < spacers() ? null : items.get(position - spacers());
        }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int position) { return !items.isEmpty() && position >= spacers(); }
        @Override public int getViewTypeCount() { return 3; }
        @Override public int getItemViewType(int position) {
            return position < spacers() ? 2 : items.isEmpty() ? 1 : 0;
        }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            if (position < spacers()) {
                // An empty cell under the display cards.
                View space = recycled != null && "automation-display-space".equals(recycled.getTag()) ? recycled
                        : new View(getContext());
                space.setTag("automation-display-space");
                space.setFocusable(false);
                space.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                space.setLayoutParams(new AbsListView.LayoutParams(LayoutParams.MATCH_PARENT, spacerHeight));
                return space;
            }
            if (items.isEmpty()) {
                TextView message = recycled instanceof TextView text ? text
                        : PodUi.readingText(getContext(), "", 13, PodUi.SECONDARY);
                message.setPadding(0, dp(4), 0, 0);
                message.setText(emptyText);
                return message;
            }
            PerAppAutomationsView.SavedRuleRow row;
            if (recycled instanceof PerAppAutomationsView.SavedRuleRow reused) row = reused;
            else {
                row = new PerAppAutomationsView.SavedRuleRow(getContext());
                row.setOnClickListener(view -> open.accept(row.boundPackage));
            }
            Item item = items.get(position - spacers());
            row.setToggle(toggle);
            row.setMenu(menu);
            row.setActions(actions);
            row.useGridCard(columns > 1);
            row.bind(item, item.pkg().equals(activePackage));
            bindIcon.accept(row.icon, item.pkg());
            return row;
        }
    }

    private void seek(double progress) {
        scrollToRule((int) Math.round(progress * Math.max(0, items.size() - 1)), 0);
    }

    private ScrollRailInput.Geometry railGeometry() {
        float top = dp(36), bottom = getHeight() - dp(36);
        float length = bottom - top;
        int extent = computeVerticalScrollExtent();
        int range = computeVerticalScrollRange();
        float fraction = Math.min(1f, extent / (float) Math.max(1, range));
        float thumb = Math.min(length, Math.max(dp(28), length * fraction));
        float progress = computeVerticalScrollOffset() / (float) Math.max(1, range - extent);
        float y = top + (length - thumb) * Math.max(0, Math.min(1f, progress));
        return new ScrollRailInput.Geometry(dp(ScrollRailMetrics.HIT_WIDTH), getHeight(), top, bottom,
                y, thumb, railVisible);
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (!railVisible) return;
        ScrollRailInput.Geometry g = railGeometry();
        if (!g.valid()) return;
        float x = getWidth() - dp(ScrollRailMetrics.CENTER);
        float scale = PodUi.scale(getContext());
        boolean active = railHover || railInput.active();
        ScrollRailArtwork.track(canvas, railPaint, x, g.trackTop(), g.trackBottom(), g.thumbTop(),
                g.thumbHeight(), scale, railPalette, active);
        ScrollRailArtwork.arrows(canvas, railPaint, x, dp(18), getHeight() - dp(18), scale, railPalette,
                canScrollVertically(-1), canScrollVertically(1), active);
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_HOVER_ENTER || action == MotionEvent.ACTION_HOVER_MOVE
                || action == MotionEvent.ACTION_HOVER_EXIT) {
            boolean hover = railVisible && action != MotionEvent.ACTION_HOVER_EXIT
                    && event.getX() >= getWidth() - dp(ScrollRailMetrics.HIT_WIDTH);
            if (hover != railHover) { railHover = hover; invalidate(); }
        }
        return super.dispatchGenericMotionEvent(event);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        float x = event.getX() - (getWidth() - dp(ScrollRailMetrics.HIT_WIDTH));
        if (action == MotionEvent.ACTION_DOWN) railGesture = railVisible && x >= 0 && railGeometry().valid();
        if (!railGesture) return super.dispatchTouchEvent(event);
        railInput.event(action, event.getPointerCount(), x, event.getY(), railGeometry(),
                ViewConfiguration.get(getContext()).getScaledTouchSlop());
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) railGesture = false;
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(railGesture);
        invalidate();
        return true;
    }

    /** The rail's touch strip along the right edge, while the rail shows (built-in keyboards keep open on it). */
    @Override public boolean railAt(float rawX, float rawY) {
        float[] local = new float[2];
        return railVisible && ScrollRailTarget.inside(this, rawX, rawY, local)
                && local[0] >= getWidth() - dp(ScrollRailMetrics.HIT_WIDTH) && railGeometry().valid();
    }

    private int dp(int value) { return PodUi.dp(getContext(), value); }
}
