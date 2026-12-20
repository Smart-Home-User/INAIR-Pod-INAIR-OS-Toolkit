package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

/** Row-major presentation of a saved order. The owning page supplies children in that order. */
final class OrderGrid extends ColumnGrid {
    // The shared row places its 48-unit controls under the title when a tile is this narrow.
    static final int MIN_CELL_DP = 280;
    private final Paint divider = new Paint();
    private boolean separateTiles;

    OrderGrid(Context context) {
        super(context);
        setBackground(PodUi.pageCard(18, context));
        setWillNotDraw(false);
        divider.setColor(PodUi.SURFACE);
    }

    static int columnsFor(int contentWidthPx, Context context) {
        int fit = ColumnGrid.columnsFor(contentWidthPx, PodUi.dp(context, MIN_CELL_DP), PodUi.dp(context, GAP_DP));
        return switch (PodUi.windowClass(context)) {
            case PORTRAIT -> 1;
            case LANDSCAPE -> Math.min(2, fit);
            case WIDE -> fit;
        };
    }

    @Override public void onViewAdded(View child) {
        super.onViewAdded(child);
        if (child instanceof WidgetPageRow row) row.setOrderPosition(columns(), indexOfChild(child));
    }

    @Override int prepareColumns(int width, int gap) {
        int count = columnsFor(width, getContext());
        if (getChildCount() == 1 && !(getChildAt(0) instanceof WidgetPageRow)) count = 1;
        boolean tiles = count > 1;
        if (separateTiles != tiles) {
            separateTiles = tiles;
            setBackground(tiles ? null : PodUi.pageCard(18, getContext()));
        }
        int slot = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            if (child instanceof WidgetPageRow row) row.setOrderPosition(count, slot);
            slot++;
        }
        return count;
    }

    @Override int lineGap(int count, int gap) {
        return count == 1 ? PodUi.dp(getContext(), 1) : gap;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (separateTiles) return;
        int inset = PodUi.dp(getContext(), 12);
        int thickness = PodUi.dp(getContext(), 1);
        boolean first = true;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            if (!first) canvas.drawRect(getPaddingLeft() + inset, child.getTop() - thickness,
                    getWidth() - getPaddingRight() - inset, child.getTop(), divider);
            first = false;
        }
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        int visible = 0;
        for (int i = 0; i < getChildCount(); i++) if (getChildAt(i).getVisibility() != GONE) visible++;
        int cols = columns();
        info.setCollectionInfo(AccessibilityNodeInfo.CollectionInfo.obtain((visible + cols - 1) / cols, cols, false));
    }
}
