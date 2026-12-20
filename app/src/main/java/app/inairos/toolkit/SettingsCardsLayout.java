package app.inairos.toolkit;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Keep paired wide cards in reading order; put an unmatched card below the shorter stack. */
final class SettingsCardsLayout extends LinearLayout {
    static final int MAX_CARD_GRID_WIDTH_DP = 1440;
    private final List<View> cards = new ArrayList<>();
    private final int verticalGapDp;
    private boolean matchPairHeights;
    private int columns;
    private final int[] placement;
    private final LinearLayout[] stacks = new LinearLayout[2];
    private final LayoutParams[] slots;
    /** The shown cards' indexes in order, reused by onMeasure (the card list is fixed once built). */
    private final int[] shownOrder;
    /** Card indexes in the order they were added, and in the order two columns place them. */
    private final int[] addedOrder;
    private int[] pairedOrder;
    SettingsCardsLayout(Context context, LinearLayout source) {
        this(context, source, 11);
    }
    SettingsCardsLayout(Context context, LinearLayout source, int verticalGapDp) {
        super(context);
        this.verticalGapDp = verticalGapDp;
        setOrientation(HORIZONTAL);
        setGravity(android.view.Gravity.TOP);
        while (source.getChildCount() > 0) {
            View card = source.getChildAt(0); source.removeView(card); cards.add(card);
        }
        slots = new LayoutParams[cards.size()];
        for (int i = 0; i < slots.length; i++) slots[i] = new LayoutParams(-1, -2);
        placement = new int[cards.size()];
        shownOrder = new int[cards.size()];
        addedOrder = new int[cards.size()];
        for (int i = 0; i < addedOrder.length; i++) addedOrder[i] = i;
        pairedOrder = addedOrder;
    }
    /**
     * In two columns, place these cards first, in this order (left, right, left, ...); the others follow as added.
     * One column always keeps the added order. Call it before the first layout.
     */
    void setPairedOrder(int... first) {
        int[] order = new int[cards.size()];
        boolean[] used = new boolean[order.length];
        int next = 0;
        for (int card : first) {
            if (used[card]) throw new IllegalArgumentException("Card " + card + " is listed twice");
            used[card] = true;
            order[next++] = card;
        }
        for (int i = 0; i < order.length; i++) if (!used[i]) order[next++] = i;
        pairedOrder = order;
    }
    /** Only for a two-card row whose next section must have one consistent gap. */
    /**
     * In two columns, items side by side in the same row share the taller height (an item fills
     * it when its content is MATCH_PARENT high). One column keeps natural heights.
     */
    void setMatchRowHeights(boolean enabled) {
        if (matchRowHeights == enabled) return;
        matchRowHeights = enabled;
        requestLayout();
    }
    private boolean matchRowHeights;

    void setMatchPairHeights(boolean enabled) {
        if (matchPairHeights == enabled) return;
        matchPairHeights = enabled;
        requestLayout();
    }
    /**
     * With this on, a card shown alone takes the whole width instead of the left half (the Draw page's Test
     * or Record card while the others are hidden). Off by default: other pages keep their layout.
     */
    void setSpanLoneCard(boolean enabled) {
        if (spanLoneCard == enabled) return;
        spanLoneCard = enabled;
        requestLayout();
    }
    private boolean spanLoneCard;

    private LinearLayout stackFor(int column) {
        if (stacks[column] == null) {
            LinearLayout stack = new LinearLayout(getContext());
            stack.setOrientation(VERTICAL);
            stack.setLayoutParams(new LayoutParams(0, -2, 1f));
            stacks[column] = stack;
        }
        return stacks[column];
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = Math.min(MeasureSpec.getSize(widthSpec),
                PodUi.dp(getContext(), MAX_CARD_GRID_WIDTH_DP));
        int next = width >= PodUi.dp(getContext(), 720) ? 2 : 1;
        int shownCount = 0;
        for (int i = 0; i < cards.size(); i++) if (cards.get(i).getVisibility() != GONE) shownCount++;
        if (spanLoneCard && shownCount <= 1) next = 1;
        int[] order = next == 2 ? pairedOrder : addedOrder;
        for (int k = 0, shown = 0; k < order.length; k++)
            if (cards.get(order[k]).getVisibility() != GONE) shownOrder[shown++] = order[k];
        boolean rearrange = next != columns;
        if (next == 1 && rearrange) Arrays.fill(placement, 0);
        if (next == 1 && matchPairHeights && cards.size() == 2)
            for (View card : cards) if (card.getMinimumHeight() != 0)
                card.setMinimumHeight(0);
        if (next == 2) {
            int gap = PodUi.dp(getContext(), 12);
            int cardGap = PodUi.dp(getContext(), verticalGapDp);
            int cardWidth = Math.max(1, (width - gap) / 2);
            int left = 0, right = 0, seen = 0;
            // Hidden cards stay attached to the first stack but take no slot.
            // Compare each assignment before overwriting it. Only move views if an assignment changed.
            for (int i : order) {
                View card = cards.get(i);
                int column = 0;
                if (card.getVisibility() != GONE) {
                    card.measure(MeasureSpec.makeMeasureSpec(cardWidth, MeasureSpec.EXACTLY),
                            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                    column = seen == shownCount - 1 && (shownCount & 1) != 0
                            ? (left <= right ? 0 : 1) : seen % 2;
                    // Each complete pair adds one card to each stack.
                    int height = card.getMeasuredHeight() + (seen < 2 ? 0 : cardGap);
                    if (column == 0) left += height;
                    else right += height;
                    seen++;
                }
                if (placement[i] != column) rearrange = true;
                placement[i] = column;
            }
            if (matchPairHeights && cards.size() == 2) {
                // Measure the vertical content, not a previous equalized
                // minimum, so a resized window can shrink the pair again.
                int sharedHeight = Math.max(naturalHeight(cards.get(0)),
                        naturalHeight(cards.get(1)));
                for (View card : cards) if (card.getMinimumHeight() != sharedHeight)
                    card.setMinimumHeight(sharedHeight);
            }
        }
        if (rearrange) {
            for (int i = 0; i < columns; i++) stacks[i].removeAllViews();
            if (columns != next) removeAllViews();
            for (int column = 0; column < next; column++) {
                LinearLayout stack = stackFor(column);
                int cardCount = 0;
                for (int i : order) {
                    if (placement[i] != column) continue;
                    LayoutParams card = slots[i];
                    card.height = LayoutParams.WRAP_CONTENT;
                    card.topMargin = cardCount++ == 0 ? 0 : PodUi.dp(getContext(), verticalGapDp);
                    stack.addView(cards.get(i), card);
                }
                if (column > 0) ((LayoutParams) stack.getLayoutParams()).setMarginStart(PodUi.dp(getContext(), 12));
                if (columns != next) addView(stack);
            }
            columns = next;
        }
        // The first shown card of each column starts at the top (a hidden card above it gave it the gap between
        // cards: Matching sat lower than Test gestures beside it); every later shown card keeps that gap.
        for (int s = 0; s < getChildCount(); s++) {
            if (!(getChildAt(s) instanceof LinearLayout stack)) continue;
            boolean first = true;
            for (int c = 0; c < stack.getChildCount(); c++) {
                View card = stack.getChildAt(c);
                if (card.getVisibility() == GONE) continue;
                if (card.getLayoutParams() instanceof LayoutParams params) {
                    int want = first ? 0 : PodUi.dp(getContext(), verticalGapDp);
                    if (params.topMargin != want) params.topMargin = want;
                }
                first = false;
            }
        }
        if (matchRowHeights) {
            // Cards were measured at their natural height above (UNSPECIFIED), so a shorter
            // selection or a wider window can shrink a row again.
            // Partners are neighbours among the shown cards (a hidden card takes no slot).
            int ordinal = 0;
            for (int i : order) {
                View card = cards.get(i);
                int height = ViewGroup.LayoutParams.WRAP_CONTENT;
                boolean shown = card.getVisibility() != GONE;
                if (columns == 2 && shown) {
                    int partnerOrdinal = ordinal % 2 == 0 ? ordinal + 1 : ordinal - 1;
                    int partner = partnerOrdinal < shownCount ? shownOrder[partnerOrdinal] : cards.size();
                    if (partner < cards.size() && placement[partner] != placement[i])
                        height = Math.max(card.getMeasuredHeight(), cards.get(partner).getMeasuredHeight());
                }
                if (shown) ordinal++;
                if (card.getLayoutParams().height != height) {
                    card.getLayoutParams().height = height;
                    card.forceLayout();
                }
            }
        }
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightSpec);
    }

    private static int naturalHeight(View card) {
        if (!(card instanceof LinearLayout column)) return card.getMeasuredHeight();
        int height = card.getPaddingTop() + card.getPaddingBottom();
        for (int i = 0; i < column.getChildCount(); i++) {
            View child = column.getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            height += child.getMeasuredHeight();
            if (child.getLayoutParams() instanceof ViewGroup.MarginLayoutParams margins)
                height += margins.topMargin + margins.bottomMargin;
        }
        return height;
    }
}
