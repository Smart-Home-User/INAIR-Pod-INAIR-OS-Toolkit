package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;

import java.io.ByteArrayOutputStream;

/**
 * Optional "With Pod frame" style: places a validated round 416 capture into the screen of
 * the bundled Pod image. Everything outside the device stays transparent. App process only.
 */
final class PodScreenshotFrame {
    // The black glass reaches just past the frame's round opening (its rim is the artwork's), so no gap shows.
    static final int WIDTH = 536, HEIGHT = 1282;
    static final float SCREEN_X = 272f, SCREEN_Y = 285.2f, SCREEN_RADIUS = 200.2f;
    // The lit display, measured from a photo of the Pod: 393/577 of the body's half-width (255.5 here), so the
    // black glass (ScreenGlass.GLASS_PER_DISPLAY of it) ends at the artwork's rim.
    static final float DISPLAY_RADIUS = 174f;
    // Pictures are spread a little past the display's circle, so their own soft edge (and the filtering around it)
    // stays hidden behind the circle's: one smooth edge, not two stacked ones that wobble or leave a dark fringe.
    static final float PICTURE_RADIUS = DISPLAY_RADIUS + 3f;
    static final int BEZEL_COLOR = ScreenGlass.COLOR;
    static final int MAX_PNG_BYTES = 6_000_000;

    /** Returns the composed PNG, or null if the frame or capture can't be used. */
    static byte[] apply(Context context, byte[] roundPng) {
        Bitmap capture = null, frame = null, out = null;
        try {
            capture = BitmapFactory.decodeByteArray(roundPng, 0, roundPng.length);
            if (capture == null || capture.getWidth() != WidgetScreenshotFrame.SIZE
                    || capture.getHeight() != WidgetScreenshotFrame.SIZE) return null;
            frame = load(context);
            if (frame == null) return null;
            out = compose(frame, capture);
            ByteArrayOutputStream png = new ByteArrayOutputStream(900_000);
            if (!out.compress(Bitmap.CompressFormat.PNG, 100, png)) return null;
            return png.size() > MAX_PNG_BYTES ? null : png.toByteArray();
        } catch (RuntimeException | OutOfMemoryError failure) {
            return null;
        } finally {
            if (capture != null) capture.recycle();
            if (frame != null) frame.recycle();
            if (out != null) out.recycle();
        }
    }

    /** Shared artwork; caller owns the returned bitmap. Screenshot input validation stays in apply(). */
    static Bitmap load(Context context) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inScaled = false; options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap frame = BitmapFactory.decodeResource(context.getResources(), R.drawable.pod_screenshot_frame, options);
        if (frame != null && (frame.getWidth() != WIDTH || frame.getHeight() != HEIGHT)) {
            frame.recycle(); return null;
        }
        return frame;
    }

    static Bitmap compose(Bitmap frame, Bitmap capture) {
        Bitmap out = Bitmap.createBitmap(frame.getWidth(), frame.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.drawBitmap(frame, 0, 0, null);
        ScreenGlass.disc(canvas, SCREEN_X, SCREEN_Y, SCREEN_RADIUS, DISPLAY_RADIUS, false);
        // Scale the round capture to the lit panel (a little past it, PICTURE_RADIUS) and draw through an alpha circle.
        float reach = PICTURE_RADIUS, scale = reach * 2f / capture.getWidth();
        BitmapShader shader = new BitmapShader(capture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix matrix = new Matrix();
        matrix.setScale(scale, scale);
        matrix.postTranslate(SCREEN_X - reach, SCREEN_Y - reach);
        shader.setLocalMatrix(matrix);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setShader(shader);
        canvas.drawCircle(SCREEN_X, SCREEN_Y, DISPLAY_RADIUS, paint);
        return out;
    }

    private PodScreenshotFrame() {}
}
