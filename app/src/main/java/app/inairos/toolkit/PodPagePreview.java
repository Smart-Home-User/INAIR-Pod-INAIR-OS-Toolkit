package app.inairos.toolkit;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Saved QR card rendered by the actual Pod renderer, without starting widgets. */
final class PodPagePreview extends View {
    private Bitmap frame;
    private boolean sensitiveFrame;
    private boolean prepared;
    private final android.view.Window window;
    private final CredentialDisplay capture = new CredentialDisplay();
    private final PodWifiStatus.Monitor wifiStatusMonitor;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final PreviewCircle circle = new PreviewCircle();
    PodPagePreview(Context context) {
        this(context, context instanceof android.app.Activity activity ? activity.getWindow() : null);
    }
    PodPagePreview(Context context, android.view.Window window) { super(context);this.window=window;wifiStatusMonitor=new PodWifiStatus.Monitor(context,this::refresh);setContentDescription("Saved QR Card on the Pod screen. Preview only."); }
    void refresh() {
        if(frame!=null)frame.recycle();
        frame=null;
        sensitiveFrame=QrCard.savedContainsWifiPassword(getContext());
        prepared=sensitiveFrame && capture.protect(window);
        if (!sensitiveFrame) capture.release();
        invalidate();
    }

    @Override protected void onMeasure(int w,int h) {
        int size=Math.min(MeasureSpec.getSize(w),PodUi.dp(getContext(),480)); setMeasuredDimension(size,size);
    }
    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        circle.resize(w, h, w / 2f - 2);
    }
    @Override protected void onDraw(Canvas canvas) {
        if (sensitiveFrame && (!prepared || !capture.protect(window))) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(PodUi.SECONDARY);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(PodUi.dp(getContext(),16));
            canvas.drawText("Scan Wi-Fi QR on Pod", getWidth()/2f, getHeight()/2f, paint);
            return;
        }
        if (frame == null) {
            synchronized (AppPreferences.class) {
                if (sensitiveFrame != QrCard.savedContainsWifiPassword(getContext())) {
                    post(this::refresh);
                    return;
                }
                frame=PodWidgetDeckActivity.renderPageBitmap(getContext(),null,"",PodWidgetDeckActivity.DeckState.empty(),4);
            }
        }
        paint.setStyle(Paint.Style.FILL);
        circle.draw(canvas, frame, paint, 2);
    }
    @Override protected void onWindowVisibilityChanged(int visibility) { super.onWindowVisibilityChanged(visibility);if(wifiStatusMonitor!=null)wifiStatusMonitor.setVisible(isAttachedToWindow() && visibility==VISIBLE); }
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow();wifiStatusMonitor.setVisible(getWindowVisibility()==VISIBLE);refresh(); }
    @Override protected void onDetachedFromWindow() { wifiStatusMonitor.stop();if(frame!=null)frame.recycle();frame=null;prepared=false;capture.release();super.onDetachedFromWindow(); }
}
