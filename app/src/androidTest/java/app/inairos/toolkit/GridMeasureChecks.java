package app.inairos.toolkit;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import java.lang.reflect.Field;

/** Compare real layout passes and array identity on the guarded QA emulator. */
final class GridMeasureChecks {
    private static final int WIDE = 1230;
    private final StringBuilder results = new StringBuilder();
    private int changes;

    private static final class Tile extends View {
        int desired, measures;
        Tile(Context context, int height) { super(context); desired = height; }
        @Override protected void onMeasure(int width, int height) {
            measures++;
            setMeasuredDimension(MeasureSpec.getSize(width), resolveSize(desired, height));
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static int layout(ViewGroup grid, int width) {
        // Force a real measurement instead of hitting Android's same-spec cache.
        grid.forceLayout();
        for (int i=0; i<grid.getChildCount(); i++) grid.getChildAt(i).forceLayout();
        grid.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        grid.layout(0, 0, width, grid.getMeasuredHeight());
        int hash = grid.getMeasuredHeight();
        for (int i=0; i<grid.getChildCount(); i++) {
            View tile = grid.getChildAt(i);
            hash = 31*hash + tile.getVisibility();
            if (tile.getVisibility() == View.GONE) continue;
            check(tile.getTop()>=0 && tile.getBottom()<=grid.getHeight()
                    && tile.getLeft()>=0 && tile.getRight()<=width, "Outside grid");
            hash = 31*hash + tile.getLeft();
            hash = 31*hash + tile.getTop();
            hash = 31*hash + tile.getRight();
            hash = 31*hash + tile.getBottom();
        }
        return hash;
    }

    private void exercise(String name, ViewGroup grid, boolean own) throws Exception {
        boolean app = grid instanceof AppRowGrid;
        if (app) ((AppRowGrid)grid).setCenterLoneRow(true);
        if (own) ((ColumnGrid)grid).setOwnHeights(true);
        grid.setPadding(7, 4, 7, 6);
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        for (int h : new int[]{100, 40, 60, 25, 30, 20, 50}) grid.addView(new Tile(grid.getContext(), h));
        Tile first = (Tile)grid.getChildAt(0);
        View second = grid.getChildAt(1), last = grid.getChildAt(6);
        int initial = layout(grid, WIDE);
        check(first.getHeight()==100 && second.getHeight()==(own?40:100), "Tile sizing "+name);
        if (app) check(last.getLeft()+last.getRight()==WIDE, "Centered lone tile");
        Class<?> type = app ? AppRowGrid.class : ColumnGrid.class;
        Field primary = type.getDeclaredField(own?"ownTop":"lineHeights");
        Field secondary = own ? type.getDeclaredField("ownColumn") : null;
        primary.setAccessible(true);
        if (own) secondary.setAccessible(true);
        Object a = primary.get(grid), b = own ? secondary.get(grid) : null;
        int start = first.measures;
        results.append(name).append(':');
        for (int batch=0; batch<7; batch++) {
            int count=0;
            for (int i=0; i<16; i++) {
                check(layout(grid,WIDE)==initial, "Steady grid changed");
                Object next = primary.get(grid);
                if (next!=a) count++;
                a=next;
                if (own) {
                    next=secondary.get(grid);
                    if (next!=b) count++;
                    b=next;
                }
            }
            changes+=count;
            if (batch>0) results.append(',');
            results.append(count);
        }
        check(first.measures-start>=112, "Measurement skipped");
        results.append('|').append(initial);
        first.desired=10;
        results.append(',').append(layout(grid,WIDE));
        check(first.getHeight()==(own?10:60), "Stale row after shrink "+name);
        first.desired=100;
        first.setVisibility(View.GONE);
        results.append(',').append(layout(grid,WIDE));
        check(second.getLeft()==grid.getPaddingLeft() && second.getTop()==grid.getPaddingTop(), "Pack hidden");
        first.setVisibility(View.VISIBLE);
        second.setVisibility(View.INVISIBLE);
        results.append(',').append(layout(grid,WIDE));
        check(second.getLeft()>first.getLeft(), "Invisible tile still occupies space");
        second.setVisibility(View.VISIBLE);
        for (int width : new int[]{400, 800, 623, 624, 933, 934, WIDE}) {
            results.append(',').append(layout(grid,width));
            if (width==400) check(first.getRight()==width-grid.getPaddingRight(), "Single column");
        }
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        results.append(',').append(layout(grid,WIDE));
        check(first.getRight()==WIDE-grid.getPaddingRight(), "RTL "+name);
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        if (own) {
            ColumnGrid variable=(ColumnGrid)grid;
            variable.setOwnHeights(false);
            layout(grid,WIDE);
            check(second.getHeight()==100, "Equal heights after switch");
            variable.setOwnHeights(true);
        }
        for (int i=0; i<grid.getChildCount(); i++) grid.getChildAt(i).setVisibility(View.GONE);
        results.append(',').append(layout(grid,WIDE));
        check(grid.getHeight()==grid.getPaddingTop()+grid.getPaddingBottom(), "Hidden rows");
        for (int i=0; i<grid.getChildCount(); i++) grid.getChildAt(i).setVisibility(View.VISIBLE);
        check(layout(grid,WIDE)==initial, "Original layout restored "+name);
        grid.removeAllViews();
        results.append(',').append(layout(grid,WIDE));
        check(grid.getHeight()==grid.getPaddingTop()+grid.getPaddingBottom(), "Empty rows");
        grid.addView(first);
        results.append(',').append(layout(grid,WIDE)).append(';');
        check(first.getHeight()==100, "Repopulate");
    }

    void run(Context base, Bundle report) throws Exception {
        Context context=PodUi.podBitmapContext(base);
        exercise("apps", new AppRowGrid(context), false);
        exercise("cards", new ColumnGrid(context), false);
        exercise("licenses", new ColumnGrid(context), true);
        exercise("order", new OrderGrid(context), false);
        Class<?> group=Class.forName(PerAppAutomationsActivity.class.getName()+"$GroupGrid");
        var ctor=group.getDeclaredConstructor(Context.class);
        ctor.setAccessible(true);
        exercise("groups", (ViewGroup)ctor.newInstance(context), false);
        report.putString("grids",results.toString());
        check(changes==0, "repeated grid arrays "+changes);
    }
}
