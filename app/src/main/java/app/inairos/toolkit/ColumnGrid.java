package app.inairos.toolkit;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import java.util.Arrays;

/**
 * Rows in 1, 2 or 3 equal columns by width, the same rule as the Draw gestures page: 3 when three ~300 dp tiles
 * fit (widescreen), 2 for two (landscape), otherwise 1 (portrait). Tiles in a line share the tallest height; reading
 * order is left to right (or each tile keeps its own height, {@link #setOwnHeights}). Hidden (GONE) rows are
 * skipped, so search and filters keep the visible rows packed.
 */
class ColumnGrid extends ViewGroup {
    static final int TILE_DP = 300, GAP_DP = 10;
    private int[] lineHeights = new int[0];
    private int columns = 1, tileWidth, verticalGap;
    /** Tiles keep their own heights (see {@link #setOwnHeights}); each visible tile's column and top. */
    private boolean ownHeights;
    private int[] ownColumn = new int[0], ownTop = new int[0];
    private int[] columnBottoms;
    private boolean[] started;

    ColumnGrid(Context context) { super(context); }

    /**
     * Each tile is only as tall as its content; the next tile goes into the shortest column, so every gap
     * between tiles is the same and no tile is stretched. Reading order then runs by column height, not strictly
     * left to right.
     */
    void setOwnHeights(boolean own) {
        if (ownHeights == own) return;
        ownHeights = own;
        requestLayout();
    }

    /** Pure: columns for a content width (px) with a tile minimum and gap (px). */
    static int columnsFor(int width, int tile, int gap) {
        return width >= 3 * tile + 2 * gap ? 3 : width >= 2 * tile + gap ? 2 : 1;
    }

    // Both grids include every entry in their measured height. Keep the exact row
    // count and clear old maxima even when only the content of a row changed.
    static int[] resetRowHeights(int[] heights, int visible, int columns) {
        int rows = (visible + columns - 1) / columns;
        if (heights.length != rows) return new int[rows];
        Arrays.fill(heights, 0);
        return heights;
    }

    int columns() { return columns; }

    int prepareColumns(int width, int gap) {
        return columnsFor(width, PodUi.dp(getContext(), TILE_DP), gap);
    }

    int lineGap(int count, int gap) { return gap; }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
        int gap = PodUi.dp(getContext(), GAP_DP);
        columns = prepareColumns(width, gap);
        verticalGap = lineGap(columns, gap);
        tileWidth = Math.max(1, (width - (columns - 1) * gap) / columns);
        if (ownHeights) {
            measureOwnHeights(widthSpec, heightSpec);
            return;
        }
        int visible = 0;
        for (int i = 0; i < getChildCount(); i++) if (getChildAt(i).getVisibility() != GONE) visible++;
        lineHeights = resetRowHeights(lineHeights, visible, columns);
        int slot = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            child.measure(MeasureSpec.makeMeasureSpec(tileWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            lineHeights[slot / columns] = Math.max(lineHeights[slot / columns], child.getMeasuredHeight());
            slot++;
        }
        slot = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            if (child.getMeasuredHeight() != lineHeights[slot / columns])
                child.measure(MeasureSpec.makeMeasureSpec(tileWidth, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(lineHeights[slot / columns], MeasureSpec.EXACTLY));
            slot++;
        }
        int height = 0;
        for (int i = 0; i < lineHeights.length; i++) height += lineHeights[i] + (i > 0 ? verticalGap : 0);
        setMeasuredDimension(MeasureSpec.getSize(widthSpec),
                resolveSize(height + getPaddingTop() + getPaddingBottom(), heightSpec));
    }

    /** Tiles at their own heights, each placed in the shortest column (the leftmost on a tie). */
    private void measureOwnHeights(int widthSpec, int heightSpec) {
        if (columnBottoms == null || columnBottoms.length != columns) {
            columnBottoms = new int[columns];
            started = new boolean[columns];
        } else {
            Arrays.fill(columnBottoms, 0);
            Arrays.fill(started, false);
        }
        // Every visible child's position is overwritten below. Layout skips hidden children.
        if (ownColumn.length != getChildCount()) {
            ownColumn = new int[getChildCount()];
            ownTop = new int[getChildCount()];
        }
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            child.measure(MeasureSpec.makeMeasureSpec(tileWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int column = 0;
            for (int c = 1; c < columns; c++) if (columnBottoms[c] < columnBottoms[column]) column = c;
            int top = columnBottoms[column] + (started[column] ? verticalGap : 0);
            ownColumn[i] = column;
            ownTop[i] = top;
            columnBottoms[column] = top + child.getMeasuredHeight();
            started[column] = true;
        }
        int height = 0;
        for (int bottom : columnBottoms) height = Math.max(height, bottom);
        setMeasuredDimension(MeasureSpec.getSize(widthSpec),
                resolveSize(height + getPaddingTop() + getPaddingBottom(), heightSpec));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int gap = PodUi.dp(getContext(), GAP_DP), y = getPaddingTop(), slot = 0;
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        if (ownHeights && ownTop.length == getChildCount()) {
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (child.getVisibility() == GONE) continue;
                int x = getPaddingLeft() + ownColumn[i] * (tileWidth + gap);
                if (rtl) x = r - l - x - tileWidth;
                child.layout(x, y + ownTop[i], x + tileWidth, y + ownTop[i] + child.getMeasuredHeight());
            }
            return;
        }
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int line = slot / columns, column = slot % columns;
            if (column == 0 && line > 0) y += lineHeights[line - 1] + verticalGap;
            int x = getPaddingLeft() + column * (tileWidth + gap);
            if (rtl) x = r - l - x - tileWidth;
            child.layout(x, y, x + tileWidth, y + lineHeights[line]);
            slot++;
        }
    }
}
