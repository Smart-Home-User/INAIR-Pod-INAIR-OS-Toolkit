package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Actual child artwork in a noninteractive View; never creates a Bluetooth or media input owner. */
final class RemoteControlsLivePreview extends View {
    private Bitmap bitmap;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final PreviewCircle circle = new PreviewCircle();
    RemoteControlsLivePreview(Context context) {
        super(context); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setClickable(false); setLongClickable(false);
    }
    void show(int selected, String[] media, BluetoothMouseUiState bluetooth) {
        int page = selected==2?WidgetPages.TV_REMOTE:selected == 1 ? 1 : WidgetPages.BLUETOOTH_MOUSE;
        PodWidgetDeckActivity.DeckState state = PodWidgetDeckActivity.DeckState.empty();
        if (bluetooth != null) state.withBluetooth(bluetooth);
        Bitmap next = PodWidgetDeckActivity.renderPageBitmap(getContext(), media, "", state, page);
        Bitmap old = bitmap; bitmap = next;
        if (old != null) old.recycle();
        setContentDescription(selected==2?"Read-only Remotes preview. Choose a TV on the Pod.":selected == 1 ? "Read-only Pod Media Controls preview. Use feature settings for setup."
                : "Read-only Pod Bluetooth Input preview. Host connection status is not available here.");
        invalidate();
    }
    void release() { if (bitmap != null) bitmap.recycle(); bitmap = null; invalidate(); }
    @Override protected void onMeasure(int width, int height) {
        int size = Math.min(MeasureSpec.getSize(width), PodUi.dp(getContext(), 440));
        if (MeasureSpec.getMode(height) != MeasureSpec.UNSPECIFIED) size = Math.min(size, MeasureSpec.getSize(height));
        setMeasuredDimension(size, size);
    }
    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        circle.resize(w, h, Math.max(0, Math.min(w, h) / 2f - 2));
    }
    @Override protected void onDraw(Canvas canvas) {
        circle.draw(canvas, bitmap, paint, PodUi.dp(getContext(), 1));
    }
    @Override protected void onDetachedFromWindow() { release(); super.onDetachedFromWindow(); }
}
