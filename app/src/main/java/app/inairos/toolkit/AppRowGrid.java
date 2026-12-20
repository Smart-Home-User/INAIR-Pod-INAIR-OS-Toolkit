package app.inairos.toolkit;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * App rows in 1, 2 or 3 columns (the {@link ColumnGrid} rule, ~300 dp per column: portrait one, landscape two,
 * widescreen three; was one, or two from 1100 dp). Rows go left to right in list order; each line shares the tallest
 * row's height. Hidden (GONE) rows are skipped, so search and filters keep the visible rows packed. Used by the
 * per-app Window layout, Window position and AI 3D pages.
 */
final class AppRowGrid extends ViewGroup {
    /** Width (dp) from which there are two columns ({@link ColumnGrid#TILE_DP} x 2 + gap). */
    static final int TWO_COLUMN_DP = 2 * ColumnGrid.TILE_DP + ColumnGrid.GAP_DP;
    private final int rowGap, columnGap, tile;
    private int[] lineHeights = new int[0];
    private int columns = 1, columnWidth;
    private boolean centerLone;

    AppRowGrid(Context c) {
        super(c);
        rowGap = PodUi.dp(c, 8);
        columnGap = PodUi.dp(c, ColumnGrid.GAP_DP);
        tile = PodUi.dp(c, ColumnGrid.TILE_DP);
    }

    /**
     * In 2 or 3 columns, a row holding one tile (INAIR default alone, a group's last action) sits in the
     * middle. Rows of two in three columns keep the columns lined up. Used by the action lists.
     */
    void setCenterLoneRow(boolean center) {
        if (centerLone == center) return;
        centerLone = center;
        requestLayout();
    }

    /** Pure: the x offset (from the left padding) of a row's first tile; a lone tile is centred when asked. */
    static int rowStart(boolean centerLone, int columns, int tilesInRow, int width, int columnWidth) {
        return centerLone && columns > 1 && tilesInRow == 1 ? Math.max(0, (width - columnWidth) / 2) : 0;
    }

    int columnsFor(int width) { return ColumnGrid.columnsFor(width, tile, columnGap); }

    boolean twoColumns(int width) { return columnsFor(width) >= 2; }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
        columns = columnsFor(width);
        columnWidth = Math.max(0, (width - (columns - 1) * columnGap) / columns);
        int columnSpec = MeasureSpec.makeMeasureSpec(columnWidth, MeasureSpec.EXACTLY);
        int unbounded = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        int visible = 0;
        for (int i = 0; i < getChildCount(); i++) if (getChildAt(i).getVisibility() != GONE) visible++;
        lineHeights = ColumnGrid.resetRowHeights(lineHeights, visible, columns);
        int slot = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            child.measure(columnSpec, unbounded);
            lineHeights[slot / columns] = Math.max(lineHeights[slot / columns], child.getMeasuredHeight());
            slot++;
        }
        slot = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int height = lineHeights[slot / columns];
            if (columns > 1 && child.getMeasuredHeight() != height)
                child.measure(columnSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
            slot++;
        }
        int height = 0;
        for (int i = 0; i < lineHeights.length; i++) height += (i > 0 ? rowGap : 0) + lineHeights[i];
        setMeasuredDimension(MeasureSpec.getSize(widthSpec),
                resolveSize(height + getPaddingTop() + getPaddingBottom(), heightSpec));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int y = getPaddingTop(), slot = 0, visible = 0;
        for (int i = 0; i < getChildCount(); i++) if (getChildAt(i).getVisibility() != GONE) visible++;
        int width = r - l - getPaddingLeft() - getPaddingRight();
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int line = slot / columns, column = slot % columns;
            if (column == 0 && line > 0) y += lineHeights[line - 1] + rowGap;
            int inRow = Math.min(columns, visible - line * columns);
            int x = getPaddingLeft() + rowStart(centerLone, columns, inRow, width, columnWidth)
                    + column * (columnWidth + columnGap);
            if (getLayoutDirection() == LAYOUT_DIRECTION_RTL)
                x = r - l - x - child.getMeasuredWidth();
            child.layout(x, y, x + child.getMeasuredWidth(), y + child.getMeasuredHeight());
            slot++;
        }
    }
}
