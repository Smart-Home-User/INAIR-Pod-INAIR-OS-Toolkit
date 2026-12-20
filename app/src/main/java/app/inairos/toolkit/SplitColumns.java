package app.inairos.toolkit;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

/**
 * Two columns side by side when there is room ({@link #WIDE_DP} or more: landscape and widescreen), one
 * above the other otherwise (portrait). Used by the Shizuku setup guide's pairing step: the action on the left, what
 * pairing needs on the right.
 */
final class SplitColumns extends LinearLayout {
    /** A hairline divider sits in the middle of the gap, so the gap grew from 20 to 32 (16 each side). */
    static final int WIDE_DP = 600, GAP_DP = 32;
    final LinearLayout left, right;
    private boolean wide;
    private final android.graphics.Paint divider = new android.graphics.Paint();

    private final boolean pairedCards;

    SplitColumns(Context context) {
        this(context, false);
    }

    /** Paired option cards use Toolkit's control scale and share a bottom edge when side by side. */
    SplitColumns(Context context, boolean pairedCards) {
        super(context);
        this.pairedCards = pairedCards;
        setOrientation(VERTICAL);
        setWillNotDraw(false);
        divider.setColor(Callout.withAlpha(PodUi.TEXT, 22));  // the guide's horizontal hairlines' tone
        left = column(context);
        right = column(context);
        addView(left, new LayoutParams(-1, -2));
        addView(right, new LayoutParams(-1, -2));
        apply(false);
    }

    /** Pure: side by side at this width (px) for this density's {@link #WIDE_DP}. */
    static boolean wideAt(int widthPx, float density) { return widthPx >= Math.round(WIDE_DP * density); }

    boolean wide() { return wide; }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int mode = MeasureSpec.getMode(widthSpec);
        if (mode != MeasureSpec.UNSPECIFIED) {
            float scale = pairedCards ? PodUi.scale(getContext()) : getResources().getDisplayMetrics().density;
            boolean now = wideAt(MeasureSpec.getSize(widthSpec), scale);
            if (now != wide) apply(now);
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    private void apply(boolean value) {
        wide = value;
        setOrientation(value ? HORIZONTAL : VERTICAL);
        int gap = PodUi.dp(getContext(), GAP_DP);
        int height = pairedCards ? LayoutParams.MATCH_PARENT : LayoutParams.WRAP_CONTENT;
        LayoutParams first = value ? new LayoutParams(0, height, 1f) : new LayoutParams(-1, -2);
        LayoutParams second = value ? new LayoutParams(0, height, 1f) : new LayoutParams(-1, -2);
        if (value) second.setMarginStart(gap);
        else second.topMargin = gap;  // Stacked too, the hairline sits in the middle of the same 32 gap
        left.setLayoutParams(first);
        right.setLayoutParams(second);
    }

    /**
     * A very faint line between the two parts, in the middle of the gap so both sides get the same space:
     * vertical while they sit side by side, horizontal when they are stacked (portrait).
     */
    @Override protected void onDraw(android.graphics.Canvas canvas) {
        super.onDraw(canvas);
        if (left.getVisibility() != View.VISIBLE || right.getVisibility() != View.VISIBLE) return;
        float width = Math.max(1f, getResources().getDisplayMetrics().density);
        if (wide) {
            float x = (getLayoutDirection() == LAYOUT_DIRECTION_RTL ? right.getRight() + left.getLeft()
                    : left.getRight() + right.getLeft()) / 2f;
            float top = Math.min(left.getTop(), right.getTop());
            float bottom = Math.max(left.getBottom(), right.getBottom());
            canvas.drawRect(x - width / 2f, top, x + width / 2f, bottom, divider);
        } else {
            float y = (left.getBottom() + right.getTop()) / 2f;
            canvas.drawRect(left.getLeft(), y - width / 2f, left.getRight(), y + width / 2f, divider);
        }
    }

    /** Whether the right column has anything shown (it collapses when not). */
    void syncRight() {
        boolean any = false;
        for (int i = 0; i < right.getChildCount(); i++) any |= right.getChildAt(i).getVisibility() == View.VISIBLE;
        right.setVisibility(any ? View.VISIBLE : View.GONE);
    }

    private static LinearLayout column(Context context) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(VERTICAL);
        return column;
    }
}
