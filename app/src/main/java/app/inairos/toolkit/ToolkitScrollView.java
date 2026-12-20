package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ScrollView;

/** A reserved, draggable scroll rail shared by secondary pages and pickers. */
final class ToolkitScrollView extends ScrollView implements ScrollRailTarget {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean railGesture;
    private boolean railCancelled,railMoved;
    private int railArrow;
    private float railStartX,railStartY;
    private float dragOffset;
    private float thumbTop, thumbHeight, trackTop, trackBottom;
    private ScrollRailArtwork.Palette palette=ScrollRailArtwork.PAGE;
    private boolean railHovered;
    private int maximumHeight = Integer.MAX_VALUE;
    private boolean adaptiveRailGutter;
    private int restRailPadding;
    private final Paint edgePaint = new Paint();
    private boolean topEdge;
    private final ScrollSlackFit slackFit = new ScrollSlackFit();
    private int edgeStart, edgeEnd, edgeBaseTop;
    /** Space below the top divider; content clips there, so rows leave under a clean band. */
    static final int EDGE_GAP_DP = 8;
    /** Bottom fade: erases the content from clear (top of the band) to gone (bottom edge).
     *  A unit-height gradient, stretched to the band with a matrix, so drawing allocates nothing. */
    private final Paint fadePaint = new Paint();
    private final LinearGradient fadeShader = new LinearGradient(0, 0, 0, 1,
            new int[]{0x00000000, 0x66000000, 0xFF000000}, new float[]{0f, .55f, 1f}, Shader.TileMode.CLAMP);
    private final Matrix fadeMatrix = new Matrix();
    private int bottomFade;
    // ---- Side gap rule (ScrollRailRule): gap | content | gap | bar | gap at the window's right edge -------
    /** Whether this view's right edge is the window's right edge; a guess until the first layout confirms it. */
    private boolean atWindowEdge, edgeConfirmed;
    /** While the rule applies: the bar's centre and touch band, measured from this view's right edge. */
    private float ruleCentre = -1f;
    private int ruleHitNear, ruleHitFar;
    private int sideGap = -1, railOutside;
    private final int[] location = new int[2], extent = new int[3];
    private String railTrace;
    /**
     * The page's left gap for a scroll area whose content does not carry it itself (the right-hand column of a
     * two-column page); the page then also vouches that this view's right edge is the page's edge. Normally unset:
     * the gap is read from the content's own insets, at the window's edge only. 0 keeps the fixed gutter.
     */
    void setSideGap(int px) {
        int gap = Math.max(0, px);
        if (sideGap == gap) return;
        sideGap = gap;
        requestLayout();
    }
    /**
     * Space between this view's right edge and the window's that belongs to the gap right of the bar (a capped,
     * centred page). Used with {@link #setSideGap}.
     */
    void setRailOutside(int px) {
        int outside = Math.max(0, px);
        if (railOutside == outside) return;
        railOutside = outside;
        requestLayout();
    }
    void setPalette(int surface,int track,int accent) {
        palette=ScrollRailArtwork.palette(surface,track,accent);invalidate();
    }
    void setPalette(ScrollRailArtwork.Palette value) {
        palette = value;
        invalidate();
    }
    ToolkitScrollView(Context context) {
        super(context);
        super.setVerticalScrollBarEnabled(false);
        setPadding(0, 0, dp(ScrollRailMetrics.GUTTER), 0);
        setClipToPadding(true);
        fadePaint.setShader(fadeShader);
        fadePaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
    }
    /**
     * Fades the content out over its last {@code lengthPx} above the bottom edge while more of
     * it sits below, so a list looks like it slides under whatever is under this view (the app
     * drawer's keypad) instead of being cut off at a line. The fade shortens as the end of the
     * content comes into view, so the last row ends fully drawn. The rail and the top divider
     * are drawn over it, unfaded. 0 turns it off.
     */
    void setBottomFade(int lengthPx) {
        int length = Math.max(0, lengthPx);
        if (length == bottomFade) return;
        bottomFade = length;
        invalidate();
    }
    /** Height of the fade drawn now: 0 when off, when the content fits or at its end. */
    int bottomFadeLength() {
        if (bottomFade <= 0) return 0;
        return Math.max(0, Math.min(bottomFade, range() - getScrollY()));
    }
    /** Keeps a focused (D-pad) item clear of the bottom fade when the list scrolls to it. */
    @Override public int getVerticalFadingEdgeLength() {
        return Math.max(super.getVerticalFadingEdgeLength(), bottomFade);
    }
    /** Keeps a view's own gaps out of the small-overflow tightening (its height drives layout). */
    void excludeFromSlackFit(View view) { slackFit.exclude(view); }
    /** Restore compacted margins before cards move to a different scroll container. */
    void restoreLayoutGaps() { slackFit.restore(); }
    /** Optional popup cap; ordinary pages retain their existing measurement. */
    void setMaximumHeight(int height) {
        maximumHeight = Math.max(1, height);
        requestLayout();
    }
    /** Compact dialogs need no empty rail gutter while all their content fits. */
    void setAdaptiveRailGutter(boolean enabled) {
        adaptiveRailGutter = enabled;
        requestLayout();
    }
    /**
     * Adaptive rail for pages with their own side inset: keep {@code restPx} on the right
     * (normally the left inset) while content fits, and widen to the rail gutter on overflow.
     */
    void setAdaptiveRailPadding(int restPx) {
        int rest = Math.max(0, restPx);
        if (adaptiveRailGutter && restRailPadding == rest) return;
        restRailPadding = rest;
        adaptiveRailGutter = true;
        requestLayout();
    }
    /**
     * A divider along the top of the viewport while the content can scroll, so a list reads as
     * separate from the fixed controls above it instead of sliding behind them. Insets are
     * measured from the content edges; the rail gutter is never covered. Content that fits gets
     * neither the divider nor its gap, so compact dialogs keep their layout.
     */
    void setTopEdgeDivider(boolean enabled, int startInsetPx, int endInsetPx, int color) {
        if (enabled == topEdge && edgeStart == startInsetPx && edgeEnd == endInsetPx
                && edgePaint.getColor() == color) return;
        if (enabled && !topEdge) edgeBaseTop = getPaddingTop();
        else if (!enabled && topEdge) setEdgeTop(edgeBaseTop);
        topEdge = enabled;
        edgeStart = Math.max(0, startInsetPx);
        edgeEnd = Math.max(0, endInsetPx);
        edgePaint.setColor(color);
        requestLayout();
        invalidate();
    }
    /** True while the top divider is drawn: enabled and the content overflows. */
    boolean topEdgeDividerShown() { return topEdge && range() > 0; }
    /** This list marks its own top edge, so the page's top bar leaves its line off for it. */
    boolean drawsOwnTopEdge() { return topEdge; }
    private int viewportHeight;
    /** Visible content height from the current measure pass; 0 while unbounded. */
    int viewportHeight() { return viewportHeight; }
    private java.util.function.IntConsumer viewportListener;
    /** Told the visible height at the start of each bounded measure pass, before the content is measured. */
    void setViewportListener(java.util.function.IntConsumer listener) { viewportListener = listener; }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        if (maximumHeight != Integer.MAX_VALUE) {
            int mode = MeasureSpec.getMode(heightSpec);
            int height = mode == MeasureSpec.UNSPECIFIED ? maximumHeight
                    : Math.min(MeasureSpec.getSize(heightSpec), maximumHeight);
            heightSpec = MeasureSpec.makeMeasureSpec(height,
                    mode == MeasureSpec.EXACTLY ? MeasureSpec.EXACTLY : MeasureSpec.AT_MOST);
        }
        if (adaptiveRailGutter) setRailGutter(restRailPadding);
        if (topEdge) setEdgeTop(edgeBaseTop);
        viewportHeight = MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED ? 0
                : Math.max(0, MeasureSpec.getSize(heightSpec) - getPaddingTop() - getPaddingBottom());
        if (viewportListener != null && MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED)
            viewportListener.accept(viewportHeight);
        final int width = widthSpec, height = heightSpec;
        ruleCentre = -1f;
        // A barely-overflowing page tightens its gaps instead of showing a scroll rail.
        if (slackFit.measure(this, () -> super.onMeasure(width, height))) return;
        if (adaptiveRailGutter && getChildCount() > 0
                && getChildAt(0).getMeasuredHeight() > getMeasuredHeight()
                        - getPaddingTop() - getPaddingBottom()) {
            // Determine overflow at full width first, then reserve a separate rail.
            // Text-only dialog content can only grow taller at the narrower width.
            reserveRail(() -> super.onMeasure(width, height));
        }
        if (topEdge && overflows()) {
            // The gap only shrinks the viewport, so overflowing content still overflows.
            setEdgeTop(edgeBaseTop + dp(EDGE_GAP_DP));
            super.onMeasure(widthSpec, heightSpec);
        }
    }
    /**
     * Room for the bar beside overflowing content. At the window's right edge the gaps follow ScrollRailRule
     * (the left gap is read from the content's own insets); anywhere else the fixed gutter stays.
     */
    private void reserveRail(Runnable measure) { // measure: super.onMeasure with this pass's specs
        View child = getChildAt(0);
        int start = sideGap >= 0 ? sideGap : getPaddingLeft() + contentInset(child, true);
        int end = contentInset(child, false);
        boolean edge = sideGap > 0 || (edgeConfirmed ? atWindowEdge : guessWindowEdge());
        if (!edge || start < dp(ScrollRailRule.MIN_GAP_DP)) {
            setRailGutter(Math.max(restRailPadding, dp(ScrollRailMetrics.GUTTER)));
            measure.run();
            return;
        }
        int bar = dp(ScrollRailRule.BAR_DP);
        int outside = sideGap > 0 ? Math.min(railOutside, start) : 0;
        int gutter = Math.max(restRailPadding, Math.max(bar, ScrollRailRule.gutter(start, end, bar) - outside));
        setRailGutter(gutter);
        measure.run();
        int span = getMeasuredWidth() - getPaddingLeft();
        boolean centred = centred(child);
        if (centred && outerWidth(child) < span - gutter) {
            // Capped, centred content: the spare width is shared between the three gaps.
            gutter = Math.max(restRailPadding, ScrollRailRule.cappedGutter(span, outerWidth(child), start, end, bar));
            setRailGutter(gutter);
            measure.run();
        }
        float gap = centred ? ScrollRailRule.gap(span, outerWidth(child), gutter, start) : start;
        // The arrows (about 6.5 dp either side of the bar's centre) must stay inside this view.
        ruleCentre = Math.max(outside > 0 ? dp(7) : bar / 2f, ScrollRailRule.centre(gap, bar) - outside);
        int half = dp(ScrollRailRule.HIT_HALF_DP), centre = Math.round(ruleCentre);
        ruleHitNear = Math.max(0, centre - half);
        ruleHitFar = Math.min(Math.round(ScrollRailRule.band(gap, bar) - outside), centre + half);
    }
    /**
     * The content's own inset on one side inside the viewport, read off the layout. An unpadded wrapper passes the
     * question on: to its first shown child (a pinned header over a list), or in a row of columns to the first
     * column for the left side and the last for the right. A surface's own padding is inside the surface, so it
     * does not count.
     */
    private static int contentInset(View content, boolean left) {
        int inset = 0;
        View view = content;
        for (int depth = 0; view != null && depth < 4; depth++) {
            if (view.getLayoutParams() instanceof ViewGroup.MarginLayoutParams margins)
                inset += left ? margins.leftMargin : margins.rightMargin;
            if (view.getBackground() != null) break;
            inset += left ? view.getPaddingLeft() : view.getPaddingRight();
            if (inset > 0 || !(view instanceof ViewGroup group)) break;
            boolean lastColumn = !left && group instanceof android.widget.LinearLayout row
                    && row.getOrientation() == android.widget.LinearLayout.HORIZONTAL;
            view = null;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(lastColumn ? group.getChildCount() - 1 - i : i);
                if (child.getVisibility() != GONE) { view = child; break; }
            }
        }
        return Math.max(0, inset);
    }
    private static boolean centred(View child) {
        return child.getLayoutParams() instanceof FrameLayout.LayoutParams params
                && params.gravity != FrameLayout.LayoutParams.UNSPECIFIED_GRAVITY
                && (params.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.CENTER_HORIZONTAL;
    }
    private static int outerWidth(View child) {
        int width = child.getMeasuredWidth();
        if (child.getLayoutParams() instanceof ViewGroup.MarginLayoutParams margins)
            width += margins.leftMargin + margins.rightMargin;
        return width;
    }
    /** Before the first layout: nothing to the right of this view, as far as paddings, margins and rows tell. */
    private boolean guessWindowEdge() {
        View view = this;
        while (view.getParent() instanceof ViewGroup parent) {
            if (parent.getPaddingRight() > 0) return false;
            if (view.getLayoutParams() instanceof ViewGroup.MarginLayoutParams margins && margins.rightMargin > 0) return false;
            if (parent instanceof android.widget.LinearLayout row && row.getOrientation() == android.widget.LinearLayout.HORIZONTAL) {
                for (int i = row.indexOfChild(view) + 1; i < row.getChildCount(); i++)
                    if (row.getChildAt(i).getVisibility() != GONE) return false;
            }
            view = parent;
        }
        return true;
    }
    /** After each layout: is this view's right edge the window's? A change lays the content out once more. */
    private void confirmWindowEdge() {
        View root = getRootView();
        if (root == null || root == this || root.getWidth() <= 0) return;
        getLocationInWindow(location);
        boolean edge = Math.abs(root.getWidth() - (location[0] + getWidth())) <= 1;
        boolean guessed = edgeConfirmed ? atWindowEdge : guessWindowEdge();
        atWindowEdge = edge;
        edgeConfirmed = true;
        if (edge != guessed) post(this::requestLayout);
        if (BuildConfig.DIAGNOSTICS) traceRail(root.getWidth());
    }
    /**
     * DEBUG: one line per change of a visible bar's measured gaps, taken from the laid-out views (not from the
     * numbers the rule used), so the three gaps can be compared on any window size.
     */
    private void traceRail(int windowWidth) {
        if (range() == 0 || getChildCount() == 0) { railTrace = null; return; }
        extent[0] = Integer.MAX_VALUE;
        extent[1] = Integer.MIN_VALUE;
        extent[2] = 0;
        View child = getChildAt(0);
        extents(child, child.getLeft() - getScrollX(), extent);
        if (extent[0] > extent[1]) return;
        float bar = ScrollRailRule.BAR_DP * PodUi.scale(getContext()), centre = railCentre();
        int left = location[0] + extent[0];
        int toBar = Math.round(getWidth() - centre - bar / 2f - extent[1]);
        int toEdge = Math.round(windowWidth - (location[0] + getWidth()) + centre - bar / 2f);
        String line = "page=" + getContext().getClass().getSimpleName() + " tag=" + getTag() + " window=" + windowWidth
                + " rule=" + (ruleCentre >= 0f) + " left=" + left + " cardsToBar=" + toBar + " barToEdge=" + toEdge + " px";
        if (line.equals(railTrace)) return;
        railTrace = line;
        Log.i("INAIRScrollRail", line);
    }
    /** Left and right limits of what the content draws (surfaces and leaf views), in this view's x. */
    private static void extents(View view, int x, int[] out) {
        if (view.getVisibility() != VISIBLE || view.getWidth() <= 0 || out[2]++ > 400) return;
        boolean surface = view.getBackground() != null;
        if (surface || !(view instanceof ViewGroup)) {
            out[0] = Math.min(out[0], x);
            out[1] = Math.max(out[1], x + view.getWidth());
        }
        if (surface || !(view instanceof ViewGroup group)) return;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            extents(child, x + child.getLeft() - group.getScrollX(), out);
        }
    }
    private float railCentre() { return ruleCentre >= 0f ? ruleCentre : dp(ScrollRailMetrics.CENTER); }
    /** The bar's touch band: around the bar by the rule, else the fixed strip along the right edge. */
    private boolean onRail(float x) {
        float fromRight = getWidth() - x;
        return ruleCentre >= 0f ? fromRight >= ruleHitNear && fromRight <= ruleHitFar
                : fromRight >= 0f && fromRight <= dp(ScrollRailMetrics.HIT_WIDTH);
    }
    /** The bar's touch band (arrows and track) while the bar shows; built-in keyboards stay open on it. */
    @Override public boolean railAt(float rawX, float rawY) {
        float[] local = new float[2];
        return isEnabled() && range() > 0 && ScrollRailTarget.inside(this, rawX, rawY, local) && onRail(local[0]);
    }
    private boolean overflows() {
        return getChildCount() > 0 && getChildAt(0).getMeasuredHeight()
                > getMeasuredHeight() - getPaddingTop() - getPaddingBottom();
    }
    private void setEdgeTop(int top) {
        if (getPaddingTop() != top)
            setPadding(getPaddingLeft(), top, getPaddingRight(), getPaddingBottom());
    }
    private void setRailGutter(int right) {
        if (getPaddingRight() != right)
            setPadding(getPaddingLeft(), getPaddingTop(), right, getPaddingBottom());
    }
    private int dp(int value) { return PodUi.dp(getContext(), value); }
    @Override public void setVerticalScrollBarEnabled(boolean enabled) {
        super.setVerticalScrollBarEnabled(false);
    }
    private int range() {
        return getChildCount() == 0 ? 0 : Math.max(0,
                getChildAt(0).getHeight() - getHeight() + getPaddingTop() + getPaddingBottom());
    }
    private void geometry() {
        trackTop = dp(36); trackBottom = Math.max(trackTop + 1, getHeight() - dp(36));
        float length = trackBottom - trackTop;
        thumbHeight = Math.min(length, Math.max(dp(28), length * getHeight() / (getHeight() + (float) range())));
        thumbTop = trackTop + (length - thumbHeight) * Math.max(0, Math.min(1, getScrollY() / (float) Math.max(1, range())));
    }
    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        confirmWindowEdge();
        // Popup status/actions can change the child's height without resizing this view.
        // Rebuild the rail when content crosses the overflow boundary, not on a timer.
        invalidate();
    }
    @Override protected void onScrollChanged(int left, int top, int oldLeft, int oldTop) {
        super.onScrollChanged(left, top, oldLeft, oldTop);
        invalidate();
    }
    @Override protected void dispatchDraw(Canvas canvas) {
        int fade = bottomFadeLength();
        if (fade <= 0) {
            super.dispatchDraw(canvas);
        } else {
            // The children go into a layer, the fade erases its bottom band, then the layer is
            // put back: the content shows through to whatever is behind this view.
            float left = getScrollX(), right = left + getWidth();
            float bottom = getScrollY() + getHeight() - getPaddingBottom();
            int layer = canvas.saveLayer(left, getScrollY(), right, getScrollY() + getHeight(), null);
            super.dispatchDraw(canvas);
            fadeMatrix.setScale(1, fade);
            fadeMatrix.postTranslate(0, bottom - fade);
            fadeShader.setLocalMatrix(fadeMatrix);
            canvas.drawRect(left, bottom - fade, right, bottom, fadePaint);
            canvas.restoreToCount(layer);
        }
        // Draw with the children so a transparent/native-scrollbar-free ScrollView
        // cannot skip our rail through ViewGroup's foreground drawing optimization.
        if (range() == 0) return;
        if (topEdge && getScrollY() > 0) {
            // Like the top bar's line, this one appears only once the list has moved,
            // fading in over the first 12 dp of scrolling.
            int left = getScrollX() + getPaddingLeft() + edgeStart;
            int right = getScrollX() + getWidth() - getPaddingRight() - edgeEnd;
            int base = edgePaint.getAlpha();
            edgePaint.setAlpha(Math.round(base * Math.min(1f, getScrollY() / (float) dp(12))));
            if (right > left) canvas.drawRect(left, getScrollY(), right,
                    getScrollY() + Math.max(1, dp(1)), edgePaint);
            edgePaint.setAlpha(base);
        }
        geometry();
        int save = canvas.save();
        canvas.translate(getScrollX(), getScrollY());
        float x = getWidth() - railCentre();
        float scale=PodUi.scale(getContext());
        boolean active=railGesture&&!railCancelled||railHovered||isFocused();
        ScrollRailArtwork.track(canvas,paint,x,trackTop,trackBottom,thumbTop,thumbHeight,scale,palette,active);
        ScrollRailArtwork.arrows(canvas,paint,x,dp(18),getHeight()-dp(18),scale,palette,
                canScrollVertically(-1),canScrollVertically(1),active);
        canvas.restoreToCount(save);
    }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_HOVER_ENTER||action==MotionEvent.ACTION_HOVER_MOVE
                ||action==MotionEvent.ACTION_HOVER_EXIT){
            boolean hovered=action!=MotionEvent.ACTION_HOVER_EXIT&&range()>0&&onRail(event.getX());
            if(railHovered!=hovered){railHovered=hovered;invalidate();}
        }
        return super.dispatchGenericMotionEvent(event);
    }
    @Override protected void drawableStateChanged(){super.drawableStateChanged();invalidate();}
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if(railGesture)cancelRailGesture();
            railCancelled=false;railMoved=false;
            railGesture=isEnabled()&&range()>0&&event.getPointerCount()==1
                    &&Float.isFinite(event.getX())&&Float.isFinite(event.getY())
                    &&onRail(event.getX())
                    &&event.getY()>=0&&event.getY()<=getHeight();
            if (railGesture) {
                geometry();
                railStartX=event.getX();railStartY=event.getY();
                railArrow=railDirection(event.getY());
                dragOffset = event.getY() >= thumbTop && event.getY() <= thumbTop+thumbHeight
                        ? event.getY()-thumbTop : thumbHeight/2;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            }
        }
        if (!railGesture) return super.dispatchTouchEvent(event);
        if(!isEnabled()||range()==0||event.getPointerCount()!=1||!Float.isFinite(event.getX())
                ||!Float.isFinite(event.getY())||action==MotionEvent.ACTION_CANCEL
                ||action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_POINTER_UP
                ||action!=MotionEvent.ACTION_DOWN&&action!=MotionEvent.ACTION_MOVE&&action!=MotionEvent.ACTION_UP)
            railCancelled=true;
        if(!railCancelled){
            if(Math.hypot(event.getX()-railStartX,event.getY()-railStartY)>dp(12))railMoved=true;
            if(action==MotionEvent.ACTION_MOVE&&(railArrow==0||railMoved))scrollRailTo(event.getY());
            else if(action==MotionEvent.ACTION_UP){
                if(railMoved)scrollRailTo(event.getY());
                else if(railArrow!=0&&railDirection(event.getY())==railArrow
                        &&onRail(event.getX())
                        &&event.getY()>=0&&event.getY()<=getHeight())
                    smoothScrollBy(0,railArrow*getHeight()*2/3);
            }
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            railGesture = false;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
        }
        invalidate(); return true;
    }
    private int railDirection(float y){return y<thumbTop?-1:y>thumbTop+thumbHeight?1:0;}
    private void scrollRailTo(float y){
        float progress=(y-trackTop-dragOffset)/Math.max(1,trackBottom-trackTop-thumbHeight);
        scrollTo(0,Math.round(Math.max(0,Math.min(1,progress))*range()));
    }
    private void cancelRailGesture(){
        railCancelled=true;
        if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
    }
    @Override protected void onWindowVisibilityChanged(int visibility){
        super.onWindowVisibilityChanged(visibility);
        if(visibility!=View.VISIBLE)cancelRailGesture();
    }
    @Override protected void onDetachedFromWindow(){cancelRailGesture();super.onDetachedFromWindow();}
    @Override public boolean performClick() { super.performClick(); return true; }
}
