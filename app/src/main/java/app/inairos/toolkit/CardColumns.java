package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

/**
 * A card's parts in columns, with a faint line in the middle of each 32-unit gap (the setup guide's
 * SplitColumns look). When the card is wide enough ({@link #WIDE_DP}: landscape and widescreen) every shown part gets
 * an equal column; narrower (portrait) the first part spans the top and the others share the row under it. A part with
 * nothing shown takes no room. Used by the Draw page's Test card: the drawing and its verdict, the strictness
 * checklist, the scores.
 */
@android.annotation.SuppressLint("ViewConstructor")  // made in code with its part count, never from XML
final class CardColumns extends ViewGroup {
    static final int WIDE_DP = 720, GAP_DP = 32;
    /** Narrow: the gap under the top part (smaller, so a portrait window fits more). */
    static final int ROW_GAP_DP = 20;
    private final LinearLayout[] parts;
    private final Paint divider = new Paint();
    private boolean wide;
    /** Each part's share of a row (equal unless set): the Test card gives its scores a little more room. */
    private float[] weights;

    CardColumns(Context context, int count) {
        super(context);
        setWillNotDraw(false);
        divider.setColor(Callout.withAlpha(PodUi.TEXT, 22));
        parts = new LinearLayout[count];
        for (int i = 0; i < count; i++) {
            LinearLayout part = new LinearLayout(context);
            part.setOrientation(LinearLayout.VERTICAL);
            addView(part, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            parts[i] = part;
        }
    }

    LinearLayout part(int index) { return parts[index]; }

    /** The parts' shares of a row's width (one per part; parts on the same row split it by their shares). */
    void setWeights(float... shares) {
        if (shares.length != parts.length) throw new IllegalArgumentException("one share per part");
        weights = shares.clone();
        requestLayout();
    }

    private float weight(View part) {
        if (weights == null) return 1f;
        for (int i = 0; i < parts.length; i++) if (parts[i] == part) return weights[i];
        return 1f;
    }

    boolean wide() { return wide; }

    /** Pure: equal columns at this width (px) for this density's {@link #WIDE_DP}. */
    static boolean wideAt(int widthPx, float density) { return widthPx >= Math.round(WIDE_DP * density); }

    /** Each part shows only when one of its children does (call after changing them). */
    void sync() {
        for (LinearLayout part : parts) {
            boolean any = false;
            for (int i = 0; i < part.getChildCount(); i++) any |= part.getChildAt(i).getVisibility() == VISIBLE;
            part.setVisibility(any ? VISIBLE : GONE);
        }
    }

    private int gap() { return PodUi.dp(getContext(), GAP_DP); }
    private int rowGap() { return PodUi.dp(getContext(), ROW_GAP_DP); }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        wide = MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED
                && wideAt(width, getResources().getDisplayMetrics().density);
        java.util.List<View> shown = shownParts();
        int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        int height = 0;
        if (wide) {
            for (int i = 0; i < shown.size(); i++) {
                View part = shown.get(i);
                part.measure(MeasureSpec.makeMeasureSpec(columnWidth(width, shown, i), MeasureSpec.EXACTLY), unspecified);
                height = Math.max(height, part.getMeasuredHeight());
            }
        } else if (!shown.isEmpty()) {
            View top = shown.get(0);
            top.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), unspecified);
            height = top.getMeasuredHeight();
            java.util.List<View> rest = shown.subList(1, shown.size());
            int row = 0;
            for (int i = 0; i < rest.size(); i++) {
                rest.get(i).measure(MeasureSpec.makeMeasureSpec(columnWidth(width, rest, i), MeasureSpec.EXACTLY), unspecified);
                row = Math.max(row, rest.get(i).getMeasuredHeight());
            }
            if (!rest.isEmpty()) height += rowGap() + row;
        }
        setMeasuredDimension(width, resolveSize(height, heightSpec));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        java.util.List<View> shown = shownParts();
        int width = r - l;
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        if (wide) {
            place(shown, 0, width, 0, rtl);
        } else if (!shown.isEmpty()) {
            View top = shown.get(0);
            top.layout(0, 0, width, top.getMeasuredHeight());
            place(shown.subList(1, shown.size()), 0, width, top.getMeasuredHeight() + rowGap(), rtl);
        }
    }

    /** Lays {@code views} out as columns across {@code width} by their shares, starting at {@code top}. */
    private void place(java.util.List<View> views, int left, int width, int top, boolean rtl) {
        int x = left;
        for (int i = 0; i < views.size(); i++) {
            View v = views.get(i);
            int column = columnWidth(width, views, i);
            int at = rtl ? left + width - (x - left) - column : x;
            v.layout(at, top, at + column, top + v.getMeasuredHeight());
            x += column + gap();
        }
    }

    /** The width of {@code views.get(index)} when {@code views} share {@code width} (gaps between them) by their shares. */
    private int columnWidth(int width, java.util.List<View> views, int index) {
        int count = views.size();
        if (count <= 0) return width;
        float total = 0f;
        for (View v : views) total += weight(v);
        float room = Math.max(0, width - gap() * (count - 1));
        return Math.max(0, Math.round(room * weight(views.get(index)) / total));
    }

    private java.util.List<View> shownParts() {
        java.util.List<View> shown = new java.util.ArrayList<>();
        for (View part : parts) if (part.getVisibility() != GONE) shown.add(part);
        return shown;
    }

    /** A faint line in the middle of each gap: between columns, and (narrow) under the top part. */
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        java.util.List<View> shown = shownParts();
        if (shown.size() < 2) return;
        float line = Math.max(1f, getResources().getDisplayMetrics().density);
        int start = 0;
        float rowTop = 0f;
        if (!wide) {
            View top = shown.get(0);
            float y = top.getBottom() + rowGap() / 2f;
            canvas.drawRect(0, y - line / 2f, getWidth(), y + line / 2f, divider);
            start = 1;
            rowTop = top.getBottom() + rowGap();
        }
        // Every line between columns runs the whole row's height (from the row's top to its tallest part),
        // so the lines match instead of following the two parts beside each.
        for (int i = start + 1; i < shown.size(); i++) {
            View before = shown.get(i - 1), after = shown.get(i);
            float x = (Math.min(before.getRight(), after.getRight()) + Math.max(before.getLeft(), after.getLeft())) / 2f;
            canvas.drawRect(x - line / 2f, rowTop, x + line / 2f, getHeight(), divider);
        }
    }
}
