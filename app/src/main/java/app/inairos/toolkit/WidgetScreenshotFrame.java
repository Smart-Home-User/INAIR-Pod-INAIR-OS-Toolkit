package app.inairos.toolkit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

/** Copies the same physical widget pixels used by PodWindowHost; owns only its copy. */
final class WidgetScreenshotFrame {
    static final int SIZE = 416;
    static final int MAX_PNG_BYTES = 800_000;

    // Carry capture permission on the actual rendered frame, outside the round screen. The
    // renderer and screenshot service run in different processes and saved settings may change.
    static final int QR_CAPTURE_ALLOWED = 0xff173951;
    static boolean captureAllowed(Bitmap sheet, Bitmap override, int page) {
        if (page != AppPreferences.WidgetPage.QR.id) return true;
        boolean live = override != null && !override.isRecycled();
        Bitmap source = live ? override : sheet;
        int y = live ? 0 : page * SIZE;
        return source != null && !source.isRecycled() && source.getHeight() > y
                && source.getPixel(0, y) == QR_CAPTURE_ALLOWED;
    }

    static Bitmap copy(Bitmap sheet, Bitmap physicalFrame, int page) {
        boolean live = physicalFrame != null && !physicalFrame.isRecycled();
        Bitmap source = live ? physicalFrame : sheet;
        if (source == null || source.isRecycled() || source.getWidth() != SIZE
                || page < 0 || page >= WidgetPages.COUNT
                || (live && source.getHeight() != SIZE)
                || (!live && source.getHeight() != WidgetPages.SHEET_HEIGHT)) return null;
        int top = live ? 0 : page * SIZE;
        Bitmap owned = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        // Draw through an alpha circle, not a color key: black QR modules stay opaque.
        android.graphics.BitmapShader shader=new android.graphics.BitmapShader(source,
                android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);
        android.graphics.Matrix matrix=new android.graphics.Matrix();matrix.setTranslate(0,-top);shader.setLocalMatrix(matrix);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);paint.setShader(shader);
        new Canvas(owned).drawCircle(SIZE/2f,SIZE/2f,SIZE/2f,paint);
        return owned;
    }

    /**
     * The Pod's own display capture as the same round 416 image. A non-square capture is
     * center-cropped; anything far from a Pod-sized screen is refused.
     */
    static Bitmap round(Bitmap screen) {
        if (screen == null || screen.isRecycled()) return null;
        int width = screen.getWidth(), height = screen.getHeight(), side = Math.min(width, height);
        if (side < 200 || Math.max(width, height) > 2048) return null;
        Bitmap owned = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        android.graphics.BitmapShader shader=new android.graphics.BitmapShader(screen,
                android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);
        float scale = SIZE / (float) side;
        android.graphics.Matrix matrix=new android.graphics.Matrix();
        matrix.setTranslate(-(width - side) / 2f, -(height - side) / 2f);
        matrix.postScale(scale, scale);
        shader.setLocalMatrix(matrix);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);paint.setShader(shader);
        new Canvas(owned).drawCircle(SIZE/2f,SIZE/2f,SIZE/2f,paint);
        return owned;
    }

    private WidgetScreenshotFrame() {}
}
