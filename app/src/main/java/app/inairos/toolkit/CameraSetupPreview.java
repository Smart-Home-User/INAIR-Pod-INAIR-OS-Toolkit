package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.graphics.Outline;
import android.util.TypedValue;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * The USB Camera settings page's live preview: the whole camera picture, fitted into a square,
 * with the part a Round photo or video keeps outlined, and the page's status when there's no video.
 * Read-only; it takes no taps. Main thread only.
 */
final class CameraSetupPreview extends FrameLayout {
    final CameraLivePreview live;
    private final Overlay overlay;
    private final TextView status;
    private int style = CameraStyle.FULL;
    private Bitmap podOverlay;
    private Runnable statusChanged = () -> {};
    private String lastDetail = "";

    CameraSetupPreview(Context context) {
        super(context);
        setTag("camera-settings-preview");
        setBackground(PodUi.roundRect(Color.BLACK, Color.BLACK, 14, context));
        // The border is a foreground, so it is drawn over the video and the overlay in every style.
        setForeground(PodUi.roundRect(Color.TRANSPARENT, PodUi.BORDER, 14, context));
        setClipToOutline(true);
        setContentDescription("Live USB camera preview. Settings are beside the preview.");
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        live = new CameraLivePreview(context, this::refresh, true);
        live.video.setTag("camera-settings-video");
        addView(live.video, new LayoutParams(-1, -1));
        overlay = new Overlay(context);
        addView(overlay, new LayoutParams(-1, -1));
        status = PodUi.readingText(context, "", 13, PodUi.SECONDARY);
        status.setGravity(Gravity.CENTER);
        status.setTag("camera-settings-preview-status");
        int pad = PodUi.dp(context, 2);
        status.setPadding(pad, pad, pad, pad);
        status.setMaxLines(3);
        status.setAutoSizeTextTypeUniformWithConfiguration(Math.max(1, Math.round(11 * PodUi.scale(context))),
                Math.max(2, Math.round(13 * PodUi.scale(context))), 1, TypedValue.COMPLEX_UNIT_PX);
        status.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                if (style == CameraStyle.FULL) outline.setRect(0, 0, view.getWidth(), view.getHeight());
                else outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        status.setClipToOutline(true);
        addView(status, new LayoutParams(-1, -1, Gravity.CENTER));
        live.onResized(() -> { overlay.invalidate(); requestLayout(); });
        refresh();
    }

    /** Compatibility wrapper: Round or Full. */
    void setRound(boolean value) { setStyle(value ? CameraStyle.ROUND : CameraStyle.FULL); }

    /** Shows what the chosen {@link CameraStyle} keeps; updates the video placement in place. */
    void setStyle(int value) {
        value = CameraStyle.valid(value);
        if (style == value) return;
        style = value;
        applyViewport();
        overlay.invalidate();
        status.invalidateOutline();
        requestLayout();
    }

    private void applyViewport() {
        int w = getWidth(), h = getHeight();
        live.setViewport(style == CameraStyle.POD && w > 0 && h > 0 ? CameraPodFrame.screenBounds(w, h) : null);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        applyViewport();
    }

    @Override protected void onDetachedFromWindow() {
        releaseOverlay();
        super.onDetachedFromWindow();
    }

    private void releaseOverlay() {
        Bitmap old = podOverlay;
        podOverlay = null;
        if (old != null) old.recycle();
    }

    /** Shows the page's status when there's no video; called when the camera state changes. */
    void refresh() {
        PodCameraWidget.State state = live.state();
        boolean video = state.live();
        live.video.setAlpha(video ? 1f : 0f);
        String text = "";
        if (!video) {
            text = PodCameraWidget.title(state);
            // Keep the two words readable even in the smallest Pod screen; an ellipsis
            // would take a third line at the minimum readable text size.
            if (state.mode == PodCameraWidget.STARTING) text = "Starting camera";
            if (state.mode == PodCameraWidget.CONSENT || state.mode == PodCameraWidget.DECLINED) {
                text = "Camera access off";
            }
        }
        String detail = statusDetail();
        boolean changed = !text.contentEquals(status.getText()) || !detail.equals(lastDetail);
        status.setMaxLines(state.mode == PodCameraWidget.STARTING ? 2 : 3);
        if (!text.contentEquals(status.getText())) status.setText(text);
        status.setVisibility(video ? GONE : VISIBLE);
        lastDetail = detail;
        overlay.invalidate();
        if (changed) statusChanged.run();
    }

    void onStatusChanged(Runnable changed) { statusChanged = changed == null ? () -> {} : changed; }

    /** Longer help belongs below the preview, not over the Pod body or squeezed into its screen. */
    String statusDetail() {
        PodCameraWidget.State state = live.state();
        if (state.live()) return "";
        if (state.mode == PodCameraWidget.CONSENT || state.mode == PodCameraWidget.DECLINED)
            return "Allow it on the Pod's USB Camera page.";
        String detail = PodCameraWidget.detail(state);
        return detail.isEmpty() && state.mode == PodCameraWidget.UNSUPPORTED ? PodCameraWidget.title(state) : detail;
    }

    private RectF statusBounds(int width, int height) {
        // The whole black glass, as the smallest preview's display alone is too small for "Starting camera".
        if (style == CameraStyle.POD) return CameraPodFrame.glassBounds(width, height);
        int[] frame = live.frameSize();
        RectF area = picture(frame[0], frame[1], width, height);
        if (style == CameraStyle.ROUND) {
            float r = Math.min(area.width(), area.height()) / 2f;
            return new RectF(area.centerX()-r, area.centerY()-r, area.centerX()+r, area.centerY()+r);
        }
        return area;
    }

    @Override protected void onMeasure(int w, int h) {
        int size = Math.min(MeasureSpec.getSize(w), MeasureSpec.getSize(h));
        int exact = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY);
        RectF area = statusBounds(size, size);
        LayoutParams position = (LayoutParams) status.getLayoutParams();
        position.width = Math.max(1, Math.round(area.width()));
        position.height = Math.max(1, Math.round(area.height()));
        super.onMeasure(exact, exact);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        RectF area = statusBounds(getWidth(), getHeight());
        int x = Math.round(area.left), y = Math.round(area.top);
        status.layout(x, y, x+status.getMeasuredWidth(), y+status.getMeasuredHeight());
    }

    /** Where the fitted picture sits inside the square, for the Round outline. */
    static RectF picture(int frameW, int frameH, int viewW, int viewH) {
        if (frameW <= 0 || frameH <= 0) return new RectF(0, 0, viewW, viewH);
        float scale = Math.min(viewW / (float) frameW, viewH / (float) frameH);
        float w = frameW * scale, h = frameH * scale;
        return new RectF((viewW - w) / 2f, (viewH - h) / 2f, (viewW + w) / 2f, (viewH + h) / 2f);
    }

    private final class Overlay extends View {
        private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint art = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Path outside = new Path();
        private RectF artRect = new RectF(), screenRect = new RectF();
        private int boundsW, boundsH;

        Overlay(Context context) {
            super(context);
            shade.setColor(Color.BLACK);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(PodUi.dp(context, 1f));
            line.setColor(Color.argb(96, 255, 255, 255));
        }

        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (style == CameraStyle.POD) {
                if (w <= 0 || h <= 0) return;
                if (w != boundsW || h != boundsH) {
                    boundsW = w;
                    boundsH = h;
                    artRect = CameraPodFrame.artBounds(w, h);
                    screenRect = CameraPodFrame.screenBounds(w, h);
                    podOverlay = null;
                }
                mask(canvas, w, h, screenRect.centerX(), screenRect.centerY(), screenRect.width() / 2f);
                if (podOverlay == null) {
                    try {
                        podOverlay = CameraPodFrame.overlay(getContext());
                        // Halving keeps thin highlights smooth in a small preview.
                        while (podOverlay.getWidth() >= artRect.width() * 2)
                            podOverlay = Bitmap.createScaledBitmap(podOverlay, podOverlay.getWidth() / 2, podOverlay.getHeight() / 2, true);
                    }
                    catch (RuntimeException unavailable) { podOverlay = null; }
                }
                if (podOverlay != null) canvas.drawBitmap(podOverlay, null, artRect, art);
                return;
            }
            if (style != CameraStyle.ROUND || !live.state().live()) return;
            int[] frame = live.frameSize();
            RectF shown = picture(frame[0], frame[1], w, h);
            float radius = Math.min(shown.width(), shown.height()) / 2f;
            mask(canvas, w, h, shown.centerX(), shown.centerY(), radius);
            canvas.drawCircle(shown.centerX(), shown.centerY(), radius, line);
        }

        /** Opaque black over the whole view except the circle. */
        private void mask(Canvas canvas, int w, int h, float cx, float cy, float radius) {
            outside.reset();
            outside.setFillType(Path.FillType.EVEN_ODD);
            outside.addRect(0, 0, w, h, Path.Direction.CW);
            outside.addCircle(cx, cy, radius, Path.Direction.CW);
            canvas.drawPath(outside, shade);
        }
    }
}
