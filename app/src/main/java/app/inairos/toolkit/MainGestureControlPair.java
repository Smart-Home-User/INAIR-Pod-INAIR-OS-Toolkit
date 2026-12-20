package app.inairos.toolkit;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Responsive two-control row used on the main page and Custom gestures page. */
@android.annotation.SuppressLint("ViewConstructor") // Programmatic only: both existing action views are required.
final class MainGestureControlPair extends ViewGroup {
    private final boolean portrait;
    private final int gap, popupMinimum, guideMinimum, minimumHeight;
    private boolean stacked;
    private int tileHeight, firstHeight, secondHeight;
    /**
     * Optional preview slot (Custom gestures). Stacked, it sits between the two controls; side by
     * side it sits under the first control, or spans both columns in its own row when
     * {@link #setSlotSpans} asks for it (Automatic shows two previews side by side there).
     */
    private View slot;
    private boolean slotSpans;
    private int slotGap, slotHeight;

    MainGestureControlPair(Context context, View popup, View guide, boolean portrait) {
        this(context, popup, guide, portrait, 400, 350);
    }

    MainGestureControlPair(Context context, View popup, View guide, boolean portrait,
                           int firstMinimumDp, int secondMinimumDp) {
        super(context);
        setTag("main-gesture-controls");
        this.portrait = portrait;
        gap = PodUi.dp(context, 8);
        popupMinimum = PodUi.dp(context, firstMinimumDp);
        guideMinimum = PodUi.dp(context, secondMinimumDp);
        minimumHeight = PodUi.dp(context, 64);
        addView(popup, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(guide, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    void setSlot(View view) {
        slot = view;
        slotGap = PodUi.dp(getContext(), 16);
        addView(view, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    void setSlotSpans(boolean spans) {
        if (slotSpans == spans) return;
        slotSpans = spans;
        requestLayout();
    }

    private boolean slotShown() { return slot != null && slot.getVisibility() != GONE; }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        if (slotShown()) { measureWithSlot(widthSpec, heightSpec); return; }
        int width = resolveSize(popupMinimum + guideMinimum + gap, widthSpec);
        int available = Math.max(0, width - getPaddingLeft() - getPaddingRight());
        stacked = portrait || available < popupMinimum + guideMinimum + gap;
        int popupWidth = stacked ? available : Math.max(popupMinimum,
                Math.min(available - gap - guideMinimum,
                        Math.round((available - gap) * .54f)));
        int guideWidth = stacked ? available : available - gap - popupWidth;
        tileHeight = minimumHeight;
        for (int i = 0; i < 2; i++) {
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(i == 0 ? popupWidth : guideWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            tileHeight = Math.max(tileHeight, getChildAt(i).getMeasuredHeight());
        }
        // Stacked, each control keeps its own height so a tall first one (for example Style with
        // its popup preview) leaves no blank space under the second. Side by side they match.
        firstHeight = stacked ? Math.max(minimumHeight, getChildAt(0).getMeasuredHeight()) : tileHeight;
        secondHeight = stacked ? Math.max(minimumHeight, getChildAt(1).getMeasuredHeight()) : tileHeight;
        for (int i = 0; i < 2; i++) getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(i == 0 ? popupWidth : guideWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(i == 0 ? firstHeight : secondHeight, MeasureSpec.EXACTLY));
        setMeasuredDimension(width, resolveSize(getPaddingTop() + getPaddingBottom()
                + (stacked ? firstHeight + secondHeight + gap : tileHeight), heightSpec));
    }

    private void measureWithSlot(int widthSpec, int heightSpec) {
        int width = resolveSize(popupMinimum + guideMinimum + gap, widthSpec);
        int available = Math.max(0, width - getPaddingLeft() - getPaddingRight());
        stacked = portrait || available < popupMinimum + guideMinimum + gap;
        int popupWidth = stacked ? available : Math.max(popupMinimum,
                Math.min(available - gap - guideMinimum,
                        Math.round((available - gap) * .54f)));
        int guideWidth = stacked ? available : available - gap - popupWidth;
        int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        View popup = getChildAt(0), guide = getChildAt(1);
        popup.measure(MeasureSpec.makeMeasureSpec(popupWidth, MeasureSpec.EXACTLY), unspecified);
        guide.measure(MeasureSpec.makeMeasureSpec(guideWidth, MeasureSpec.EXACTLY), unspecified);
        boolean spans = !stacked && slotSpans;
        slot.measure(MeasureSpec.makeMeasureSpec(stacked || spans ? available : popupWidth,
                MeasureSpec.EXACTLY), unspecified);
        firstHeight = Math.max(minimumHeight, popup.getMeasuredHeight());
        secondHeight = Math.max(minimumHeight, guide.getMeasuredHeight());
        slotHeight = slot.getMeasuredHeight();
        int height;
        if (stacked) {
            height = firstHeight + slotGap + slotHeight + gap + secondHeight;
        } else if (spans) {
            tileHeight = Math.max(firstHeight, secondHeight);
            height = tileHeight + slotGap + slotHeight;
        } else {
            tileHeight = Math.max(firstHeight + slotGap + slotHeight, secondHeight);
            height = tileHeight;
        }
        for (int i = 0; i < 2; i++) getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(i == 0 ? popupWidth : guideWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(i == 0 ? firstHeight : secondHeight, MeasureSpec.EXACTLY));
        setMeasuredDimension(width, resolveSize(getPaddingTop() + getPaddingBottom() + height, heightSpec));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        View popup = getChildAt(0), guide = getChildAt(1);
        int x = getPaddingLeft(), y = getPaddingTop();
        if (slotShown()) {
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            if (stacked) {
                popup.layout(x, y, x + popup.getMeasuredWidth(), y + firstHeight);
                int slotTop = y + firstHeight + slotGap;
                slot.layout(x, slotTop, x + slot.getMeasuredWidth(), slotTop + slotHeight);
                int guideTop = slotTop + slotHeight + gap;
                guide.layout(x, guideTop, x + guide.getMeasuredWidth(), guideTop + secondHeight);
                return;
            }
            int popupX = rtl ? x + guide.getMeasuredWidth() + gap : x;
            int guideX = rtl ? x : x + popup.getMeasuredWidth() + gap;
            popup.layout(popupX, y, popupX + popup.getMeasuredWidth(), y + firstHeight);
            guide.layout(guideX, y, guideX + guide.getMeasuredWidth(), y + secondHeight);
            if (slotSpans) {
                int slotTop = y + tileHeight + slotGap;
                slot.layout(x, slotTop, x + slot.getMeasuredWidth(), slotTop + slotHeight);
            } else {
                int slotTop = y + firstHeight + slotGap;
                slot.layout(popupX, slotTop, popupX + slot.getMeasuredWidth(), slotTop + slotHeight);
            }
            return;
        }
        if (stacked) {
            popup.layout(x, y, x + popup.getMeasuredWidth(), y + firstHeight);
            guide.layout(x, y + firstHeight + gap, x + guide.getMeasuredWidth(), y + firstHeight + gap + secondHeight);
        } else {
            int popupX = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? x + guide.getMeasuredWidth() + gap : x;
            int guideX = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? x : x + popup.getMeasuredWidth() + gap;
            popup.layout(popupX, y, popupX + popup.getMeasuredWidth(), y + tileHeight);
            guide.layout(guideX, y, guideX + guide.getMeasuredWidth(), y + tileHeight);
        }
    }

    boolean stacked() { return stacked; }
}
