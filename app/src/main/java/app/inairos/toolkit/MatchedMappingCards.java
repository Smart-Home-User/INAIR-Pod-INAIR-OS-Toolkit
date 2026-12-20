package app.inairos.toolkit;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

/** Matches corresponding content rows, not just the outer card rectangles. */
final class MatchedMappingCards extends LinearLayout {
    private boolean adaptiveColumns;
    private int measuredColumns;
    private int measuredGap;

    MatchedMappingCards(Context context) { super(context); }

    /** Opt-in: explicit orientations and card layout params remain supported. */
    void setAdaptiveColumns(boolean enabled) {
        if (adaptiveColumns == enabled) return;
        adaptiveColumns = enabled;
        measuredColumns = 0;
        requestLayout();
    }

    @Override public void onViewAdded(View child) {
        super.onViewAdded(child);
        measuredColumns = 0;
    }

    private void reflowCards(int widthSpec) {
        // ScrollView has already removed its reserved rail/gutter from this spec.
        // Subtract only our own padding: 720 usable units fit two 354-unit cards
        // and their 12-unit gap, using the same visual units as the card content.
        int usableWidth = Math.max(0, MeasureSpec.getSize(widthSpec)
                - getPaddingLeft() - getPaddingRight());
        int next = MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED
                && usableWidth >= PodUi.dp(getContext(), 720) ? 2 : 1;
        int gap = PodUi.dp(getContext(), 12);
        int orientation = next == 2 ? HORIZONTAL : VERTICAL;
        if (next == measuredColumns && gap == measuredGap && getOrientation() == orientation) return;
        measuredColumns = next;
        measuredGap = gap;
        setOrientation(orientation);
        for (int i = 0; i < 2; i++) {
            View card = getChildAt(i);
            LayoutParams params = (LayoutParams) card.getLayoutParams();
            params.width = next == 2 ? 0 : LayoutParams.MATCH_PARENT;
            params.height = LayoutParams.WRAP_CONTENT;
            params.weight = next == 2 ? 1f : 0f;
            params.leftMargin = params.rightMargin = params.bottomMargin = 0;
            params.setMarginStart(next == 2 && i == 1 ? gap - gap / 2 : 0);
            params.setMarginEnd(next == 2 && i == 0 ? gap / 2 : 0);
            params.topMargin = next == 1 && i == 1 ? gap : 0;
            card.setLayoutParams(params);
        }
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        if (getChildCount() != 2) { super.onMeasure(widthSpec, heightSpec); return; }
        if (adaptiveColumns) reflowCards(widthSpec);
        LinearLayout left = (LinearLayout) getChildAt(0);
        LinearLayout right = (LinearLayout) getChildAt(1);
        // Always start with natural heights: a shorter selection or a wider
        // window must be able to shrink rows after a previous measurement.
        for (int column = 0; column < 2; column++) {
            LinearLayout card = column == 0 ? left : right;
            for (int i = 0; i < card.getChildCount(); i++) {
                View row = card.getChildAt(i);
                row.getLayoutParams().height = ViewGroup.LayoutParams.WRAP_CONTENT;
                row.forceLayout();
            }
            card.forceLayout();
        }
        super.onMeasure(widthSpec, heightSpec);
        int count = Math.min(left.getChildCount(), right.getChildCount());
        for (int i = 0; i < count; i++) {
            View a = left.getChildAt(i);
            View b = right.getChildAt(i);
            int height = Math.max(a.getMeasuredHeight(), b.getMeasuredHeight());
            a.getLayoutParams().height = height;
            b.getLayoutParams().height = height;
            a.forceLayout();
            b.forceLayout();
        }
        left.forceLayout();
        right.forceLayout();
        super.onMeasure(widthSpec, heightSpec);
    }
}
