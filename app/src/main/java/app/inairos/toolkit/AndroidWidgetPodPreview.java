package app.inairos.toolkit;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.appwidget.AppWidgetProviderInfo;

/** Logical 416px Pod geometry; drawing and touch use the same transform. */
final class AndroidWidgetPodPreview extends ViewGroup {
    private final AndroidWidgetStore store;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private boolean resizeMode, dragging;
    private int width, height;
    private int dragX, dragY;
    private float dragScale = 1f;
    private final Path circle = previewCircle();
    private final Rect content = new Rect();
    private final RectF visible = new RectF();
    private boolean trimmed;

    private static Path previewCircle() {
        Path path = new Path();
        path.addCircle(208, 208, 208, Path.Direction.CW);
        return path;
    }

    /** Read fresh settings once for this layout, draw or touch. Only the scratch objects are reused. */
    private float updateGeometry() {
        trimmed = store.readContentBounds(width, height, content);
        float fit = AndroidWidgetStore.fitScale(content.width(), content.height(), store.scalePercent());
        float halfWidth = content.width() * fit / 2f, halfHeight = content.height() * fit / 2f;
        visible.set(208 - halfWidth, 208 - halfHeight, 208 + halfWidth, 208 + halfHeight);
        return fit;
    }

    private final Runnable changed;
    private Bitmap chrome;
    private final PodWifiStatus.Monitor wifiStatusMonitor;
    private final int widgetId;
    AndroidWidgetPodPreview(Context context, AndroidWidgetStore store, boolean resize, Runnable changed) {
        this(context, store, resize, changed, store.id(), store.info());
    }
    AndroidWidgetPodPreview(Context context, AndroidWidgetStore store, boolean resize, Runnable changed,
                            int widgetId, AppWidgetProviderInfo provider) {
        super(context);
        this.widgetId = widgetId;
        this.store = store; resizeMode = resize; this.changed = changed;
        wifiStatusMonitor=new PodWifiStatus.Monitor(context,this::refreshChrome);
        width = store.width(); height = store.height();
        setWillNotDraw(false);
        setClipChildren(false);
        View widget = store.createSetupView(context, widgetId, provider);
        if (widget != null) addView(widget);
        setContentDescription(resize ? "Pod preview. Drag a side midpoint for width, a top or bottom midpoint for height, or a corner for both. Size sliders are also available below."
                : "Pod preview. Widget buttons are interactive; screen decorations are preview only.");
    }
    private float scale() { return Math.max(1f, getWidth()) / 416f; }
    @Override protected void onMeasure(int w, int h) {
        int size = Math.min(MeasureSpec.getSize(w), PodUi.dp(getContext(), 480));
        setMeasuredDimension(size, size);
        if (getChildCount() > 0) getChildAt(0).measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }
    @Override protected void onLayout(boolean c, int l, int t, int r, int b) {
        if (getChildCount() > 0) {
            View child = getChildAt(0);
            float fit = updateGeometry();
            int left = Math.round(visible.left - content.left * fit);
            int top = Math.round(visible.top - content.top * fit);
            child.layout(left, top, left + width, top + height);
            child.setPivotX(0); child.setPivotY(0); child.setScaleX(fit); child.setScaleY(fit);
        }
    }
    @Override protected void dispatchDraw(Canvas canvas) {
        canvas.save(); canvas.scale(scale(), scale());
        canvas.clipPath(circle);
        // No widget: the Pod's own empty page (icon, "No widget yet", "+ Add widget" and its note), from the Pod's page code.
        if(chrome==null) chrome=getChildCount()==0&&store.id()<0
                ?PodWidgetDeckActivity.renderPageBitmap(getContext(),null,"",PodWidgetDeckActivity.DeckState.empty(),AndroidWidgetStore.PAGE)
                : PodWidgetDeckActivity.renderAndroidPreviewChrome(getContext());
        paint.setStyle(Paint.Style.FILL); canvas.drawBitmap(chrome,0,0,paint);
        updateGeometry();
        // A child can trigger another pass. Keep the outline and handles on this frame's clip.
        float left = visible.left, top = visible.top, right = visible.right, bottom = visible.bottom;
        boolean allowHandles = !trimmed;
        canvas.save(); canvas.clipRect(left, top, right, bottom);
        super.dispatchDraw(canvas);
        canvas.restore();
        if (resizeMode && getChildCount() > 0) {
            paint.setColor(PodUi.BLUE); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2);
            canvas.drawRect(left, top, right, bottom, paint);
            AppWidgetProviderInfo info = allowHandles && widgetId == store.id() ? store.info() : null;
            if (info != null) {
                paint.setStyle(Paint.Style.FILL);
                boolean horizontal = (info.resizeMode & AppWidgetProviderInfo.RESIZE_HORIZONTAL) != 0;
                boolean vertical = (info.resizeMode & AppWidgetProviderInfo.RESIZE_VERTICAL) != 0;
                if (horizontal) {
                    canvas.drawCircle(left, 208, 7, paint);
                    canvas.drawCircle(right, 208, 7, paint);
                }
                if (vertical) {
                    canvas.drawCircle(208, top, 7, paint);
                    canvas.drawCircle(208, bottom, 7, paint);
                }
                if (horizontal && vertical) {
                    canvas.drawCircle(left, top, 7, paint);
                    canvas.drawCircle(left, bottom, 7, paint);
                    canvas.drawCircle(right, top, 7, paint);
                    canvas.drawCircle(right, bottom, 7, paint);
                }
            }
        }
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2); paint.setColor(PodUi.BORDER);
        canvas.drawCircle(208,208,207,paint);
        canvas.restore();
    }
    @Override protected void onDetachedFromWindow() {
        cancelResize();
        wifiStatusMonitor.stop();
        if(chrome!=null) { chrome.recycle(); chrome=null; }
        super.onDetachedFromWindow();
    }
    private void refreshChrome(){if(chrome!=null){chrome.recycle();chrome=null;}invalidate();}
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();wifiStatusMonitor.setVisible(getWindowVisibility()==VISIBLE);refreshChrome();}
    @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);if(visibility!=VISIBLE&&store!=null)cancelResize();if(wifiStatusMonitor!=null)wifiStatusMonitor.setVisible(isAttachedToWindow() && visibility==VISIBLE);}
    private void cancelResize() {
        if (!dragging) return;
        dragging = false; store.cancelHandleResize(this);
        width = store.width(); height = store.height(); requestLayout(); invalidate();
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
    }
    @Override public boolean dispatchTouchEvent(MotionEvent original) {
        MotionEvent event = MotionEvent.obtain(original);
        Matrix transform = new Matrix(); transform.setScale(1f/scale(), 1f/scale()); event.transform(transform);
        try {
            if (!resizeMode) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    updateGeometry();
                    if (!visible.contains(event.getX(), event.getY())) return false;
                }
                return super.dispatchTouchEvent(event);
            }
            if (event.getPointerCount() > 1 || event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN
                    || event.getActionMasked() == MotionEvent.ACTION_POINTER_UP) { cancelResize(); return true; }
            AppWidgetProviderInfo info = widgetId == store.id() ? store.info() : null;
            if (info == null) { cancelResize(); return true; }
            float x = event.getX(), y = event.getY();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    cancelResize();
                    dragScale = updateGeometry();
                    int[] handle=trimmed?null:handleAt(width,height,dragScale,info.resizeMode,x,y);
                    dragging=handle!=null && store.beginHandleResize(this, info);
                    if(dragging){dragX=handle[0];dragY=handle[1];}
                    if (dragging && getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                }
                case MotionEvent.ACTION_MOVE -> {
                    if (dragging) {
                        if (dragX != 0)
                            width = dragSize(dragX, x, dragScale, AndroidWidgetStore.layoutMinimumWidth(info), AndroidWidgetStore.maximumWidth(info));
                        if (dragY != 0)
                            height = dragSize(dragY, y, dragScale, AndroidWidgetStore.layoutMinimumHeight(info), AndroidWidgetStore.maximumHeight(info));
                        if (!store.updateHandleResize(this, info, width, height)) {
                            cancelResize();
                            return true;
                        }
                        width = store.width(); height = store.height();
                        requestLayout(); invalidate();
                    }
                }
                case MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        if (dragX != 0) width = dragSize(dragX, x, dragScale, AndroidWidgetStore.layoutMinimumWidth(info), AndroidWidgetStore.maximumWidth(info));
                        if (dragY != 0) height = dragSize(dragY, y, dragScale, AndroidWidgetStore.layoutMinimumHeight(info), AndroidWidgetStore.maximumHeight(info));
                        if (!store.finishHandleResize(this, info, width, height)) {
                            cancelResize();
                            return true;
                        }
                        width = store.width(); height = store.height();
                        dragging = false; changed.run(); requestLayout(); invalidate();
                    }
                    dragging = false;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                }
                case MotionEvent.ACTION_CANCEL -> {
                    cancelResize();
                }
            }
            return true;
        } finally { event.recycle(); }
    }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent original) {
        if (resizeMode) return true;
        MotionEvent event = MotionEvent.obtain(original);
        Matrix transform = new Matrix(); transform.setScale(1f/scale(), 1f/scale()); event.transform(transform);
        try { return super.dispatchGenericMotionEvent(event); } finally { event.recycle(); }
    }
    static int clamp(int value, int minimum, int maximum) { return Math.max(minimum, Math.min(maximum, value)); }

    /** The widget stays centred: a handle at distance d from the centre means a size of 2d (unscaled). */
    static int dragSize(int side, float position, float dragScale, int minimum, int maximum) {
        return clamp(Math.round(2*side*(position-208)/dragScale), minimum, maximum);
    }

    /** Return the closest visible handle; midpoint handles resize one axis, corners resize both. */
    static int[] handleAt(int width,int height,float fit,int resizeMode,float x,float y){
        return handleAt(width,height,fit,resizeMode,x,y,26f);
    }

    /** As above, with the grab distance (the Pod's finger-sized handles use a larger one). */
    static int[] handleAt(int width,int height,float fit,int resizeMode,float x,float y,float radius){
        boolean horizontal=(resizeMode & AppWidgetProviderInfo.RESIZE_HORIZONTAL)!=0;
        boolean vertical=(resizeMode & AppWidgetProviderInfo.RESIZE_VERTICAL)!=0;
        if(!horizontal&&!vertical)return null;
        int bestX=0,bestY=0;
        float bestDistance=radius*radius;
        for(int sx=-1;sx<=1;sx++)for(int sy=-1;sy<=1;sy++){
            if(sx==0&&sy==0 || sx!=0&&!horizontal || sy!=0&&!vertical)continue;
            float dx=x-(208+sx*width*fit/2f),dy=y-(208+sy*height*fit/2f);
            float distance=dx*dx+dy*dy;
            if(distance<=bestDistance){bestDistance=distance;bestX=sx;bestY=sy;}
        }
        return bestX==0&&bestY==0?null:new int[]{bestX,bestY};
    }
}
