package app.inairos.toolkit;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * Places the Start on boot card and the battery/accessibility stack side by side only when both
 * retain readable widths; otherwise stacks them in that order.
 */
@android.annotation.SuppressLint("ViewConstructor")
final class MainStartupControlPair extends ViewGroup {
    private final boolean portrait;
    private final int gap;
    private final int firstMinimum;
    private final int secondMinimum;
    private final int minimumHeight;
    private boolean stacked;
    private boolean independent;
    private int tileHeight;
    private int bootHeight;
    private int batteryHeight;

    MainStartupControlPair(Context context, View boot, View battery, boolean portrait) {
        this(context, boot, battery, portrait, 76);
    }

    MainStartupControlPair(Context context, View boot, View battery, boolean portrait,
                           int minimumHeightDp) {
        super(context);
        setTag("main-startup-controls");
        this.portrait = portrait;
        gap = PodUi.dp(context, 8);
        // Equal halves (same 758 threshold) so the split lines up with the Pod Experience rows.
        firstMinimum = PodUi.dp(context, 375);
        secondMinimum = PodUi.dp(context, 375);
        minimumHeight = PodUi.dp(context, minimumHeightDp);
        addView(boot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(battery, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = resolveSize(firstMinimum + secondMinimum + gap, widthSpec);
        int available = Math.max(0, width - getPaddingLeft() - getPaddingRight());
        stacked = portrait || available < firstMinimum + secondMinimum + gap;
        int firstWidth = stacked ? available : (available - gap) / 2;
        int secondWidth = stacked ? available : available - gap - firstWidth;
        tileHeight = minimumHeight;
        for (int i = 0; i < 2; i++) {
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(
                            i == 0 ? firstWidth : secondWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            tileHeight = Math.max(tileHeight, getChildAt(i).getMeasuredHeight());
        }
        // Stacked portrait rows keep their own heights; side-by-side and widescreen rows match.
        boolean own = stacked && independent;
        bootHeight = own ? Math.max(minimumHeight, getChildAt(0).getMeasuredHeight()) : tileHeight;
        batteryHeight = own ? Math.max(minimumHeight, getChildAt(1).getMeasuredHeight()) : tileHeight;
        for (int i = 0; i < 2; i++) getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(i == 0 ? firstWidth : secondWidth,
                        MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(i == 0 ? bootHeight : batteryHeight, MeasureSpec.EXACTLY));
        setMeasuredDimension(width, resolveSize(getPaddingTop() + getPaddingBottom()
                + (stacked ? bootHeight + batteryHeight + gap : tileHeight), heightSpec));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        View boot = getChildAt(0), battery = getChildAt(1);
        int x = getPaddingLeft(), y = getPaddingTop();
        if (stacked) {
            boot.layout(x, y, x + boot.getMeasuredWidth(), y + bootHeight);
            battery.layout(x, y + bootHeight + gap,
                    x + battery.getMeasuredWidth(), y + bootHeight + gap + batteryHeight);
        } else {
            int bootX = getLayoutDirection() == LAYOUT_DIRECTION_RTL
                    ? x + battery.getMeasuredWidth() + gap : x;
            int batteryX = getLayoutDirection() == LAYOUT_DIRECTION_RTL
                    ? x : x + boot.getMeasuredWidth() + gap;
            boot.layout(bootX, y, bootX + boot.getMeasuredWidth(), y + tileHeight);
            battery.layout(batteryX, y, batteryX + battery.getMeasuredWidth(), y + tileHeight);
        }
    }

    boolean stacked() { return stacked; }

    /** Portrait only: stacked rows size to their own content instead of the taller row. */
    void setIndependentHeights(boolean value) {
        independent = value;
        requestLayout();
    }
}
