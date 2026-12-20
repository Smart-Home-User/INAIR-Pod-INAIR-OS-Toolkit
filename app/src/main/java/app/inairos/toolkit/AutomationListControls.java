package app.inairos.toolkit;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

/** Search takes the spare width. Each selector reserves enough room for its longest single choice. */
@android.annotation.SuppressLint("ViewConstructor") // Built around the existing live controls, never inflated from XML.
final class AutomationListControls extends ViewGroup {
    private final EditText search;
    private final PodUi.Selector filter, sort;
    private final int gap;
    private boolean inline, paired;

    AutomationListControls(Context context, EditText search, PodUi.Selector filter, PodUi.Selector sort) {
        super(context);
        this.search = search;
        this.filter = filter;
        this.sort = sort;
        gap = PodUi.dp(context, 8);
        addView(search);
        for (PodUi.Selector selector : new PodUi.Selector[]{filter, sort}) {
            selector.useCompactHeaderStyle();
            selector.useClosedFace(() -> PodUi.blendedHeaderField(context));
            addView(selector);
        }
    }

    int minimumInlineWidth() {
        return PodUi.dp(getContext(), 200) + filter.preferredWidthPx() + sort.preferredWidthPx() + 2 * gap;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int fw = filter.preferredWidthPx(), sw = sort.preferredWidthPx();
        inline = width >= minimumInlineWidth();
        paired = width >= fw + gap + sw;
        search.measure(exact(inline ? width - fw - sw - 2 * gap : width), exact(PodUi.dp(getContext(), 48)));
        filter.measure(exact(inline ? fw : paired ? width - sw - gap : width), MeasureSpec.UNSPECIFIED);
        sort.measure(exact(paired ? sw : width), MeasureSpec.UNSPECIFIED);
        int selectors = Math.max(filter.getMeasuredHeight(), sort.getMeasuredHeight());
        int height = inline ? Math.max(search.getMeasuredHeight(), selectors)
                : search.getMeasuredHeight() + gap + (paired ? selectors
                : filter.getMeasuredHeight() + gap + sort.getMeasuredHeight());
        setMeasuredDimension(width, resolveSize(height, heightSpec));
    }

    private static int exact(int value) { return MeasureSpec.makeMeasureSpec(value, MeasureSpec.EXACTLY); }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        place(search, 0, 0);
        int y = inline ? 0 : search.getMeasuredHeight() + gap;
        int x = inline ? search.getMeasuredWidth() + gap : 0;
        place(filter, x, y);
        place(sort, paired ? x + filter.getMeasuredWidth() + gap : 0,
                paired ? y : y + filter.getMeasuredHeight() + gap);
    }

    private void place(View view, int start, int y) {
        int w = view.getMeasuredWidth();
        int x = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? getWidth() - start - w : start;
        view.layout(x, y, x + w, y + view.getMeasuredHeight());
    }
}
