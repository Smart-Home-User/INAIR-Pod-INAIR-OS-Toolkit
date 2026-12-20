package app.inairos.toolkit;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.RadialGradient;
import android.graphics.Paint;
import android.graphics.Shader;

import java.io.ByteArrayOutputStream;

/**
 * The Pod's black cover glass around its round display, for captures. Measured from a photo of the Pod: the black
 * glass reaches 460/393 of the lit display's radius. Glossy like the real glass: a soft sheen all the way round,
 * brightest toward the outer edge, and, where nothing else draws the glass's rim, a thin lit outer edge. The picture
 * itself is never covered.
 */
final class ScreenGlass {
    static final float GLASS_PER_DISPLAY = 460f / 393f;
    static final int COLOR = 0xFF050505;

    private ScreenGlass() {}

    /** How much wider than the display's radius the glass is, in whole pixels (so the picture isn't resampled). */
    static int margin(int displaySide) {
        return Math.round(displaySide / 2f * (GLASS_PER_DISPLAY - 1f));
    }

    /**
     * The glass as a full disc, drawn under the picture (a ring with a hole would leave a seam at the picture's edge).
     * {@code display}: the radius where the picture ends. {@code edge}: also the thin lit rim (the Pod frame artwork
     * has its own).
     */
    static void disc(Canvas canvas, float cx, float cy, float radius, float display, boolean edge) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        paint.setColor(COLOR);
        canvas.drawCircle(cx, cy, radius, paint);
        // Room light on glossy black, the same all the way round: near black at the display's edge, a little lighter
        // toward the glass's outer edge.
        float inner = Math.max(0f, Math.min(1f, display / radius));
        paint.setShader(new RadialGradient(cx, cy, radius,
                new int[]{0x00FFFFFF, 0x00FFFFFF, SHEEN_INNER, SHEEN_OUTER}, new float[]{0f, inner * .98f, inner, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, radius, paint);
        if (!edge) return;
        paint.setShader(null);
        float width = Math.max(1f, radius / 200f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setColor(RIM);
        canvas.drawCircle(cx, cy, radius - width / 2f, paint);
    }

    /** The sheen at the display's edge and at the glass's outer edge, and the thin lit outer rim, even all the way round. */
    static final int SHEEN_INNER = 0x06FFFFFF, SHEEN_OUTER = 0x0CFFFFFF, RIM = 0x50FFFFFF;

    /** A round picture (transparent outside its circle) inside the glass; caller owns the result. */
    static Bitmap round(Bitmap picture) {
        // One clear pixel outside the glass, so its smooth edge isn't cut off by the image's border.
        int side = picture.getWidth(), margin = margin(side), inset = margin + 1, size = side + 2 * inset;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        disc(canvas, size / 2f, size / 2f, side / 2f + margin, side / 2f, true);
        canvas.drawBitmap(picture, inset, inset, null);
        return out;
    }

    /** The Round capture style for a 416 round screenshot PNG, or null if it can't be made. */
    static byte[] roundPng(byte[] png) {
        Bitmap picture = null, out = null;
        try {
            picture = BitmapFactory.decodeByteArray(png, 0, png.length);
            if (picture == null || picture.getWidth() != WidgetScreenshotFrame.SIZE
                    || picture.getHeight() != WidgetScreenshotFrame.SIZE) return null;
            out = round(picture);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(400_000);
            if (!out.compress(Bitmap.CompressFormat.PNG, 100, bytes)) return null;
            return bytes.size() > WidgetScreenshotFrame.MAX_PNG_BYTES ? null : bytes.toByteArray();
        } catch (RuntimeException | OutOfMemoryError failure) {
            return null;
        } finally {
            if (picture != null) picture.recycle();
            if (out != null) out.recycle();
        }
    }
}
