package app.inairos.toolkit;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/**
 * Controls above a list stay put while only the list scrolls, with its scrollbar beside the
 * list. When pinning would leave the list too little room (short or portrait windows), the
 * header scrolls with the list instead, so the list is never squeezed into a strip. A pinned
 * header ends with a gap and a divider at the top of the list, so rows read as a separate
 * area instead of sliding behind the controls.
 */
final class PinnedHeaderScroll extends LinearLayout {
    /** Smallest list viewport worth pinning for. */
    static final int MIN_LIST_DP = 240;
    /** Largest share of the height the pinned header may take. */
    static final float MAX_HEADER_SHARE = .45f;
    /** Space between the pinned controls and the divider at the top of the list. */
    static final int DIVIDER_GAP_DP = 12;
    private final View header;
    private final LayoutParams headerParams = new LayoutParams(-1, -2);
    private final ToolkitScrollView scroll;
    private final LinearLayout content;
    private final int headerEnd;
    private final int headerBottom;
    private boolean divided;
    private Boolean pinned;
    private int reserve;

    PinnedHeaderScroll(Context c, View header, View list, ToolkitScrollView scroll) {
        super(c);
        setOrientation(VERTICAL);
        this.header = header;
        this.scroll = scroll;
        headerEnd = header.getPaddingRight();
        headerBottom = header.getPaddingBottom();
        content = new LinearLayout(c);
        content.setOrientation(VERTICAL);
        content.addView(list, new LayoutParams(-1, -2));
        // The pin decision reads the header's height, so it must not be tightened to fit.
        scroll.excludeFromSlackFit(header);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        addView(scroll, new LayoutParams(-1, 0, 1f));
    }

    /** Height left out when deciding to pin, so a tall card doesn't pin where that leaves only a few rows. */
    void reserve(int px) { reserve = px; }

    ToolkitScrollView scroll() { return scroll; }
    boolean pinned() { return Boolean.TRUE.equals(pinned); }

    /** Pin when the header leaves the list at least {@link #MIN_LIST_DP} and takes at most 45%. */
    static boolean shouldPin(int headerHeight, int height, Context c) {
        return height > 0 && headerHeight <= height * MAX_HEADER_SHARE
                && height - headerHeight >= PodUi.dp(c, MIN_LIST_DP);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        boolean bounded = MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED;
        setHeaderEnd(0);
        setHeaderBottom(0);
        header.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        boolean shown = hasVisibleContent(header);
        int gap = shown ? PodUi.dp(getContext(), DIVIDER_GAP_DP) : 0;
        boolean next = bounded && shouldPin(header.getMeasuredHeight() + gap,
                MeasureSpec.getSize(heightSpec) - reserve, getContext());
        // Never move the header while something in it has focus (for example a search field).
        if (pinned == null || (pinned != next && !header.hasFocus())) {
            pinned = next;
            if (header.getParent() instanceof ViewGroup parent) parent.removeView(header);
            (next ? this : content).addView(header, 0, headerParams);
        }
        // The divider marks where the fixed controls end. A hidden header (for example while
        // searching) leaves the list directly under the page toolbar, which needs none.
        boolean divide = pinned() && shown;
        setHeaderBottom(divide ? gap : 0);
        if (divide != divided) {
            divided = divide;
            scroll.setTopEdgeDivider(divide, header.getPaddingLeft(), headerEnd, PodUi.HEADER_EDGE);
        }
        super.onMeasure(widthSpec, heightSpec);
        if (pinned()) {
            // Keep the pinned header's right edge in line with the list when the rail appears.
            int gutter = scroll.getPaddingRight();
            if (gutter > 0) {
                setHeaderEnd(gutter);
                super.onMeasure(widthSpec, heightSpec);
            }
        }
    }

    /** True when the pinned controls draw the divider at the top of the list. */
    boolean divided() { return divided; }

    private static boolean hasVisibleContent(View view) {
        if (view.getVisibility() == GONE) return false;
        if (!(view instanceof ViewGroup group)) return true;
        for (int i = 0; i < group.getChildCount(); i++)
            if (group.getChildAt(i).getVisibility() != GONE) return true;
        return false;
    }

    private void setHeaderBottom(int extra) {
        int bottom = headerBottom + extra;
        if (header.getPaddingBottom() != bottom)
            header.setPadding(header.getPaddingLeft(), header.getPaddingTop(), header.getPaddingRight(), bottom);
    }

    private void setHeaderEnd(int extra) {
        int end = headerEnd + extra;
        if (header.getPaddingRight() != end)
            header.setPadding(header.getPaddingLeft(), header.getPaddingTop(), end, header.getPaddingBottom());
    }
}
