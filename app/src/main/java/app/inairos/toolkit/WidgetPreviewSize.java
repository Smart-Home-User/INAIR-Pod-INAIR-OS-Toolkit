package app.inairos.toolkit;

import java.util.Arrays;
import java.util.Comparator;

/**
 * Picker preview sizing, the way launcher widget pickers do it: each widget is laid out at its
 * default cell span (its declared target cells, else its minimum size in cells), then the whole
 * preview is scaled down together, so a wide 4 × 1 bar looks wide and a 1 × 1 widget looks small.
 * Also the picker's card grid: fixed-size columns, cards as wide as their preview needs, packed
 * into rows first-fit. Pure arithmetic; no Android types.
 */
final class WidgetPreviewSize {
    /** A typical phone home-screen cell and the gap between cells. */
    static final int CELL_WIDTH_DP = 100, CELL_HEIGHT_DP = 116, CELL_GAP_DP = 8;
    static final int MAX_SPAN = 4;
    /** Picker grid column: a comfortable 1-cell card. Narrower columns are allowed down to the minimum. */
    static final int GRID_CELL_DP = 144, GRID_MIN_CELL_DP = 130, MAX_GRID_COLUMNS = 8;
    /** Tallest preview inside a picker card, so 4-row widgets don't make huge cards. */
    static final int MAX_CARD_PREVIEW_DP = 150;
    /**
     * Preview width per home-screen cell (cell plus its gap), in picker units. Keeps previews
     * compact: 1-2 cells fit one grid column, a 4-cell widget about two.
     */
    static final int PREVIEW_CELL_DP = 60;

    /** Cells a minimum size needs (Launcher3's rule): ceil((min + gap) / (cell + gap)). */
    static int cellsFor(float minimumDp, int cellDp) {
        if (!(minimumDp > 0)) return 1;
        return clampSpan((int) Math.ceil((minimumDp + CELL_GAP_DP) / (cellDp + CELL_GAP_DP)));
    }

    /** Declared target cells win; otherwise the minimum size in cells. */
    static int[] spans(int targetCellWidth, int targetCellHeight, float minWidthDp, float minHeightDp) {
        if (targetCellWidth > 0 && targetCellHeight > 0)
            return new int[]{clampSpan(targetCellWidth), clampSpan(targetCellHeight)};
        return new int[]{cellsFor(minWidthDp, CELL_WIDTH_DP), cellsFor(minHeightDp, CELL_HEIGHT_DP)};
    }

    private static int layoutWidthDp(int cells) {
        return cells * CELL_WIDTH_DP + (cells - 1) * CELL_GAP_DP;
    }

    /** The full default size a preview is laid out at, in dp (cells plus the gaps between them). */
    static int[] layoutSizeDp(int spanX, int spanY) {
        int x = clampSpan(spanX), y = clampSpan(spanY);
        return new int[]{layoutWidthDp(x), y * CELL_HEIGHT_DP + (y - 1) * CELL_GAP_DP};
    }

    /**
     * {columns, column width} for a picker grid {@code width} wide: fixed {@code cell}-wide columns,
     * as many as fit, when at least four do (a 4-cell widget then fits); otherwise two columns
     * sharing the width if each stays at least {@code minimum}, else one.
     */
    static int[] gridPlan(int width, int gap, int cell, int minimum) {
        int[] plan = new int[2];
        gridPlan(width, gap, cell, minimum, plan);
        return plan;
    }

    static void gridPlan(int width, int gap, int cell, int minimum, int[] plan) {
        int fit = (Math.max(0, width) + gap) / Math.max(1, cell + gap);
        if (fit >= MAX_SPAN) {
            // Spread the leftover width over the columns (up to a quarter more each) so the grid
            // fills the row instead of leaving a gap at the right.
            int columns = Math.min(MAX_GRID_COLUMNS, fit);
            int stretched = (Math.max(0, width) - (columns - 1) * gap) / columns;
            plan[0] = columns;
            plan[1] = Math.max(cell, Math.min(stretched, cell + cell / 4));
        } else if (width >= 2 * minimum + gap) {
            plan[0] = 2;
            plan[1] = (width - gap) / 2;
        } else {
            plan[0] = 1;
            plan[1] = Math.max(1, width);
        }
    }

    /** Grid columns a widget spans: its cells on a wide grid; on two columns 1-2 cells take one, 3-4 both. */
    static int gridColumns(int spanX, int columns) {
        int span = clampSpan(spanX);
        if (columns >= MAX_SPAN) return span;
        if (columns == 2) return span <= 2 ? 1 : 2;
        return 1;
    }

    /**
     * Scale from a preview's laid-out size to its size in the card ({@code perDp} = preview pixels per
     * laid-out dp, {@code unit} = card pixels per picker unit). Every preview shares one compact scale
     * ({@link #PREVIEW_CELL_DP} per cell); a narrow grid lowers it further so a 2-cell widget still
     * fits a column (one column: 4 cells). {@code inner} is the card's room; the box is clamped to it.
     */
    static float previewScale(int columns, float columnInner, float perDp, float unit) {
        if (!(perDp > 0) || !(unit > 0)) return 0;
        float compact = PREVIEW_CELL_DP * unit / ((CELL_WIDTH_DP + CELL_GAP_DP) * perDp);
        if (columns >= MAX_SPAN) return compact;
        int cells = columns == 2 ? 2 : MAX_SPAN;
        return Math.min(compact, Math.max(0, columnInner) / (layoutWidthDp(cells) * perDp));
    }

    /** A preview's box in its card: full size times {@code scale}, within {@code inner} and {@code maxHeight}, shape kept. */
    static void cardPreviewSize(float inner, float fullWidth, float fullHeight, float scale, float maxHeight, float[] size) {
        if (!(fullWidth > 0) || !(fullHeight > 0) || !(scale > 0)) {
            size[0] = size[1] = 0;
            return;
        }
        float width = fullWidth * scale, height = fullHeight * scale;
        if (width > inner && width > 0) {
            height *= Math.max(0, inner) / width;
            width = Math.max(0, inner);
        }
        if (height > maxHeight && height > 0) {
            width *= Math.max(0, maxHeight) / height;
            height = Math.max(0, maxHeight);
        }
        size[0] = width;
        size[1] = height;
    }

    /** Fewest columns (at most {@code maxColumns}) whose card inside is at least {@code width}, so cards hug a capped preview. */
    static int columnsToHold(float width, int maxColumns, float columnWidth, float gap, float pad) {
        int most = Math.max(1, maxColumns);
        for (int k = 1; k < most; k++) if (k * columnWidth + (k - 1) * gap - 2 * pad >= width - 0.5f) return k;
        return most;
    }

    /** Working storage for one open group. Only indices below rowCount describe active rows. */
    static final class Packing implements Comparator<Integer> {
        final int[] widths;
        final float[] heights;
        final float[] size = new float[2];
        private final Integer[] order;
        private final int[] room, last;
        final int[] first, next;
        int rowCount;

        Packing(int count) {
            widths = new int[count];
            heights = new float[count];
            order = new Integer[count];
            for (int i = 0; i < count; i++) order[i] = i;
            room = new int[count];
            first = new int[count];
            last = new int[count];
            next = new int[count];
        }

        // Wider, then taller, then provider order even after an earlier sort at another width.
        @Override public int compare(Integer a, Integer b) {
            if (widths[a] != widths[b]) return Integer.compare(widths[b], widths[a]);
            if (heights[a] != heights[b]) return Float.compare(heights[b], heights[a]);
            return Integer.compare(a, b);
        }

        /** First-fit rows. Follow first[row], then next[card] until -1. */
        void pack(int columns) {
            Arrays.sort(order, this);
            rowCount = 0;
            int capacity = Math.max(1, columns);
            for (int index : order) {
                int width = Math.max(1, Math.min(capacity, widths[index]));
                int row = 0;
                while (row < rowCount && room[row] < width) row++;
                if (row == rowCount) {
                    rowCount++;
                    room[row] = capacity;
                    first[row] = index;
                } else {
                    next[last[row]] = index;
                }
                last[row] = index;
                next[index] = -1;
                room[row] -= width;
            }
        }
    }

    private static int clampSpan(int span) {
        return Math.max(1, Math.min(MAX_SPAN, span));
    }

    private WidgetPreviewSize() { }
}
