package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/**
 * A gesture mode's icon in one color, fitted to its bounds: the same artwork as the Gesture
 * guides sidebar. The tilted air mouse outline is taller, so it may use a little spare height.
 */
final class GestureModeIcon extends Drawable {
    private final Context context;
    private final GestureIconRenderer.Type type;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint layer = new Paint();
    private final Path path = new Path();
    private int color;

    GestureModeIcon(Context context, GestureIconRenderer.Type type, int color) {
        this.context = context;
        this.type = type;
        this.color = color;
    }

    /** Native Air Mouse when {@code ordinal} is {@link GestureModeOrder#NATIVE}. */
    static GestureIconRenderer.Type typeFor(int ordinal) {
        return switch (ordinal) {
            case 0 -> GestureIconRenderer.Type.POINTER;
            case 7 -> GestureIconRenderer.Type.DRAW;
            case 8 -> GestureIconRenderer.Type.WINDOW_DISTANCE;
            case 1 -> GestureIconRenderer.Type.SCROLL;
            case 2 -> GestureIconRenderer.Type.SWIPE;
            case 3 -> GestureIconRenderer.Type.DPAD;
            case 4 -> GestureIconRenderer.Type.MEDIA;
            case 5 -> GestureIconRenderer.Type.VOLUME;
            case 6 -> GestureIconRenderer.Type.READER;
            default -> GestureIconRenderer.Type.AIR_MOUSE;
        };
    }

    void setColor(int value) {
        if (value == color) return;
        color = value;
        invalidateSelf();
    }

    @Override public void draw(Canvas canvas) {
        Rect box = getBounds();
        float half = Math.min(box.width(), box.height()) / 2f;
        float unit = PodUi.dp(context, 3);
        float extent = PodUi.dp(context, type == GestureIconRenderer.Type.AIR_MOUSE ? 44 : 37);
        float factor = half / extent, spare = PodUi.dp(context, 6);
        layer.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
        // Room on every side: the air mouse outline and its motion arcs run slightly past the box.
        int saved = canvas.saveLayer(box.left - spare, box.top - spare, box.right + spare,
                box.bottom + spare, layer);
        canvas.translate(box.exactCenterX(), box.exactCenterY());
        canvas.scale(factor, factor);
        GestureIconRenderer.draw(canvas, paint, path, type, 0, 0, color, unit);
        canvas.restoreToCount(saved);
    }

    @Override public void setAlpha(int alpha) { layer.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
