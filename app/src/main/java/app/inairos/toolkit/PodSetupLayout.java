package app.inairos.toolkit;

import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;

/**
 * Shared centered setup layout; only its app-side preview grows on wide windows. Side by side,
 * the preview stays in place while the settings column scrolls on its own, as long as the
 * preview fits the page; otherwise (very short windows) the whole page scrolls as before.
 */
final class PodSetupLayout extends LinearLayout {
    static final int MAX_WIDTH_DP = 1224;
    static final int WIDE_PREVIEW_DP = 480;
    private final android.view.View preview;
    private final android.view.View controls;
    private final LayoutParams[] previewLayouts = new LayoutParams[3];
    private final LayoutParams stackedControls;
    private final LayoutParams sideControls;
    private int measuredKind = -1;
    private boolean controlsFirstWhenStacked;
    private android.view.ViewGroup stackedSlot;
    private final LayoutParams previewBelowControls;
    private ToolkitScrollView controlsScroll;
    private android.view.ViewGroup.LayoutParams slotParams;
    private android.widget.FrameLayout.LayoutParams scrollingControls;
    private boolean pinned;
    private int explicitViewport;
    private int edgeInset;
    /** Where this layout sits in the window (left gap, space right of it), read after layout; -1 unknown. */
    private int pageLeft = -1, pageOutside = -1;
    private final int[] location = new int[2];
    /**
     * The page's right inset, handed to this layout instead of being the page's own right padding. Stacked, or
     * scrolling with the page, it is this layout's right padding (the same look). With the controls pinned in their
     * own scroll area, that area reaches the page's edge and carries the inset, so its bar follows the side gap
     * rule (gap | controls | gap | bar | gap).
     */
    void setEdgeInset(int px) {
        int inset = Math.max(0, px);
        if (edgeInset == inset) return;
        edgeInset = inset;
        requestLayout();
    }
    static LayoutParams previewMargins(Context context) {
        LayoutParams params=new LayoutParams(-1,-2);
        params.topMargin=PodUi.dp(context,20);
        params.bottomMargin=PodUi.dp(context,20);
        params.gravity=Gravity.CENTER_HORIZONTAL;
        return params;
    }
    PodSetupLayout(Context context, android.view.View preview, android.view.View controls) {
        super(context);
        this.preview = preview;
        this.controls = controls;
        previewLayouts[0] = new LayoutParams(-1,-2);
        previewLayouts[0].bottomMargin = PodUi.dp(context,20);
        previewLayouts[1] = new LayoutParams(PodUi.dp(context,360),-2);
        previewLayouts[1].setMarginEnd(PodUi.dp(context,24));
        previewLayouts[2] = new LayoutParams(PodUi.dp(context,WIDE_PREVIEW_DP),-2);
        previewLayouts[2].setMarginEnd(PodUi.dp(context,24));
        stackedControls = new LayoutParams(-1,-2);
        previewBelowControls = new LayoutParams(-1,-2);
        previewBelowControls.topMargin = PodUi.dp(context,24);
        sideControls = new LayoutParams(0,-2,1);
        setPadding(0,0,0,PodUi.dp(context,16));
        setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        addView(preview);
        addView(controls);
    }
    /** Narrow windows put the editable form above the preview (default keeps preview first). */
    void setControlsFirstWhenStacked(boolean enabled) {
        if (controlsFirstWhenStacked == enabled) return;
        controlsFirstWhenStacked = enabled;
        measuredKind = -1;
        requestLayout();
    }
    /**
     * When stacked, show the preview inside the form (for example under the choice it previews)
     * instead of above or below the whole form. Wider layouts keep it in its own column.
     */
    /** Told whether the layout is stacked each time it reflows; lets a preview adapt itself. */
    interface StackListener { void onStacked(boolean stacked); }
    private StackListener stackListener;
    void setStackListener(StackListener listener) {
        stackListener = listener;
        measuredKind = -1;
        requestLayout();
    }
    void setStackedSlot(android.view.ViewGroup slot) {
        stackedSlot = slot;
        slotParams = slot == null ? null : new LayoutParams(-1, -2);
        measuredKind = -1;
        requestLayout();
    }
    private int sideBySideFromDp = 720, previewMinimumDp = 0;

    /** Narrowest preview column (units) when side by side, for previews with wide controls. */
    void setPreviewMinimum(int dp) {
        previewMinimumDp = Math.max(0, Math.min(360, dp));
        requestLayout();
    }

    /**
     * Width (units) from which the preview sits beside the controls. Below 720 the preview
     * column narrows to 42% of the width (at most 360 units).
     */
    void setSideBySideFrom(int dp) {
        sideBySideFromDp = Math.min(720, Math.max(480, dp));
        measuredKind = -1;
        requestLayout();
    }

    @Override protected void onMeasure(int width,int height) {
        // The room for the two columns is what it was before the page's right inset moved in here.
        int capped=Math.min(Math.max(0,MeasureSpec.getSize(width)-edgeInset),PodUi.dp(getContext(),MAX_WIDTH_DP));
        int kind = capped < PodUi.dp(getContext(),sideBySideFromDp) ? 0
                : capped < PodUi.dp(getContext(),1100) ? 1 : 2;
        previewLayouts[1].width = capped < PodUi.dp(getContext(),720)
                ? Math.max(PodUi.dp(getContext(),previewMinimumDp),
                        Math.min(PodUi.dp(getContext(),360), Math.round(capped * .42f)))
                : PodUi.dp(getContext(),360);
        if (kind != measuredKind) {
            measuredKind = kind;
            boolean stacked = kind == 0;
            setOrientation(stacked ? VERTICAL : HORIZONTAL);
            boolean inSlot = stacked && stackedSlot != null;
            boolean controlsFirst = stacked && controlsFirstWhenStacked;
            unpinControls();
            controls.setLayoutParams(stacked ? stackedControls : sideControls);
            if (preview.getParent() instanceof android.view.ViewGroup parent) parent.removeView(preview);
            removeAllViews();
            if (stackedSlot != null) stackedSlot.setVisibility(inSlot ? VISIBLE : GONE);
            if (inSlot) {
                stackedSlot.addView(preview, slotParams);
                // A FrameLayout slot, for example, converts the initial params to its own type.
                slotParams = preview.getLayoutParams();
                addView(controls);
            } else {
                preview.setLayoutParams(controlsFirst ? previewBelowControls : previewLayouts[kind]);
                addView(controlsFirst ? controls : preview);
                addView(controlsFirst ? preview : controls);
            }
            if (stackListener != null) stackListener.onStacked(stacked);
        }
        int widthSpec = MeasureSpec.makeMeasureSpec(capped+edgeInset,MeasureSpec.EXACTLY);
        int room = measuredKind == 0 ? 0 : availableHeight();
        boolean pin = room > 0 && previewFits(widthSpec, room);
        if (pin != pinned) {
            if (pin) pinControls(); else unpinControls();
        }
        int end = pinned ? 0 : edgeInset;
        if (getPaddingRight() != end) setPadding(getPaddingLeft(), getPaddingTop(), end, getPaddingBottom());
        if (pinned && edgeInset > 0) {
            controlsScroll.setAdaptiveRailPadding(edgeInset);
            controlsScroll.setSideGap(pageLeft > 0 ? pageLeft : edgeInset);
            controlsScroll.setRailOutside(pageOutside > 0 ? pageOutside : 0);
        }
        if (pinned) {
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(room, MeasureSpec.EXACTLY));
            return;
        }
        super.onMeasure(widthSpec,height);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (edgeInset <= 0) return;
        android.view.View root = getRootView();
        if (root == null || root == this || root.getWidth() <= 0) return;
        getLocationInWindow(location);
        int left = Math.max(0, location[0] + getPaddingLeft());
        int outside = Math.max(0, root.getWidth() - location[0] - getWidth());
        if (left == pageLeft && outside == pageOutside) return;
        pageLeft = left;
        pageOutside = outside;
        // Measured from the laid-out page: the pinned controls' bar uses the page's real left gap (a capped,
        // centred page in widescreen has more than its inset). One more layout pass when it changes.
        if (pinned) post(this::requestLayout);
    }

    /** Pages whose scroller is not a {@link ToolkitScrollView} supply its visible height here. */
    void setViewport(int height) { explicitViewport = Math.max(0, height); }

    /** Height left for this layout inside the enclosing scroller's viewport, or 0 if unknown. */
    private int availableHeight() {
        int offset = 0;
        android.view.View child = this;
        android.view.ViewParent parent = getParent();
        while (parent instanceof android.view.ViewGroup group) {
            if (child.getLayoutParams() instanceof MarginLayoutParams margins)
                offset += margins.topMargin + margins.bottomMargin;
            if (group instanceof android.widget.ScrollView scroll) {
                int viewport = scroll instanceof ToolkitScrollView toolkit
                        ? toolkit.viewportHeight() : 0;
                if (viewport <= 0) viewport = explicitViewport;
                return viewport > offset ? viewport - offset : 0;
            }
            offset += group.getPaddingTop() + group.getPaddingBottom();
            child = group;
            parent = group.getParent();
        }
        return 0;
    }

    private boolean previewFits(int widthSpec, int room) {
        if (preview.getParent() != this) return false;
        LayoutParams params = (LayoutParams) preview.getLayoutParams();
        int width = params.width > 0 ? params.width : MeasureSpec.getSize(widthSpec) / 2;
        preview.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        return preview.getMeasuredHeight() + params.topMargin + params.bottomMargin
                + getPaddingTop() + getPaddingBottom() <= room;
    }

    private void pinControls() {
        if (controls.getParent() != this) return;
        if (controlsScroll == null) {
            controlsScroll = new ToolkitScrollView(getContext());
            controlsScroll.setTag("setup-controls-scroll");
            controlsScroll.setAdaptiveRailGutter(true);
            controlsScroll.setFillViewport(false);
            controlsScroll.setLayoutParams(new LayoutParams(0, -1, 1));
            scrollingControls = new android.widget.FrameLayout.LayoutParams(-1, -2);
        }
        int index = indexOfChild(controls);
        removeView(controls);
        controlsScroll.addView(controls, scrollingControls);
        addView(controlsScroll, index);
        pinned = true;
    }

    private void unpinControls() {
        if (!pinned) return;
        pinned = false;
        int index = indexOfChild(controlsScroll);
        controlsScroll.restoreLayoutGaps();
        controlsScroll.removeView(controls);
        if (index >= 0) removeViewAt(index);
        controls.setLayoutParams(sideControls);
        if (index >= 0) addView(controls, index);
    }
}
