package app.inairos.toolkit;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * The main page's settings search cards in columns: as many columns as fit at
 * {@link #MIN_COLUMN_DP} (one in portrait, two in landscape, three in widescreen), every column the
 * same width so cards don't change width while typing. Each card goes into the column that is
 * shortest so far (leftmost on a tie), so the best matches run across the top and the columns stay
 * even without the gaps a strict grid would leave under short cards.
 */
final class SearchColumns extends ViewGroup {
    static final int MIN_COLUMN_DP = 360, GAP_DP = 12;
    private int columns = 1, columnWidth;
    private int[] lefts = new int[0], tops = new int[0], bottoms = new int[1];

    SearchColumns(Context context) {
        super(context);
        setTag("main-search-columns");
    }

    /** Columns that fit in {@code width} pixels. */
    int columnsFor(int width) {
        int min = PodUi.dp(getContext(), MIN_COLUMN_DP), gap = PodUi.dp(getContext(), GAP_DP);
        return Math.max(1, (width + gap) / (min + gap));
    }

    int columns() { return columns; }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int gap = PodUi.dp(getContext(), GAP_DP);
        columns = columnsFor(width);
        columnWidth = Math.max(0, (width - gap * (columns - 1)) / columns);
        int count = getChildCount();
        reserve(count);
        java.util.Arrays.fill(bottoms, 0, columns, 0);
        int childWidth = MeasureSpec.makeMeasureSpec(columnWidth, MeasureSpec.EXACTLY);
        int childHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            child.measure(childWidth, childHeight);
            int column = 0;
            for (int c = 1; c < columns; c++) if (bottoms[c] < bottoms[column]) column = c;
            lefts[i] = column * (columnWidth + gap);
            tops[i] = bottoms[column] == 0 ? 0 : bottoms[column] + gap;
            bottoms[column] = tops[i] + child.getMeasuredHeight();
        }
        int height = 0;
        for (int c = 0; c < columns; c++) height = Math.max(height, bottoms[c]);
        setMeasuredDimension(width, resolveSize(height, heightSpec));
    }

    /** Grows the reused position arrays (outside layout, so layout passes don't allocate). */
    private void reserve(int count) {
        if (lefts.length < count) {
            lefts = new int[count];
            tops = new int[count];
        }
        if (bottoms.length < columns) bottoms = new int[columns];
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            child.layout(lefts[i], tops[i], lefts[i] + child.getMeasuredWidth(),
                    tops[i] + child.getMeasuredHeight());
        }
    }

    @Override protected LayoutParams generateDefaultLayoutParams() {
        return new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
    }
}
