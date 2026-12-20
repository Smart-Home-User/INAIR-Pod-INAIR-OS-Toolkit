package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;

/**
 * Camera photo/video output: whole picture, round screen crop, or that crop in the screenshot's
 * Pod artwork. Styled photos are transparent PNGs; the current H.264 recorder uses a black background.
 */
final class CameraStyle {
    static final int FULL = 0, ROUND = 1, POD = 2;
    static final String[] LABELS = {"Full camera view", "Round", "With Pod frame"};
    static final String KEY = "usb_camera_style";
    private static final String STORE = "inair_os_toolkit";

    private CameraStyle() {}

    static int get(Context context) {
        return valid(context.getSharedPreferences(STORE, Context.MODE_PRIVATE).getInt(KEY, FULL));
    }

    static void set(Context context, int style) {
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit()
                .putInt(KEY, valid(style)).apply();
    }
    static int valid(int style) { return style == ROUND || style == POD ? style : FULL; }
    static String description(int style) {
        return switch (valid(style)) {
            case ROUND -> "Saves the part of the camera picture inside the circle, in the Pod's black glass. Photos have transparent corners; videos have black corners.";
            case POD -> "Places the round camera picture inside an image of the Pod. Photos have a transparent background; videos have a black background.";
            default -> "Saves the full camera picture as a rectangle.";
        };
    }
    static String previewHint(int style) {
        return switch (valid(style)) {
            case ROUND -> "Saves the part of the camera picture inside the circle.";
            case POD -> "The camera feed is cropped to the Pod's circle.";
            default -> "The full camera picture is saved.";
        };
    }

    /**
     * Side of a round video: the frame's shorter side, rounded down to a multiple of 16 for the
     * encoder; 0 if the frame is too small.
     */
    static int roundSide(int width, int height) {
        int side = Math.min(width, height) & ~15;
        return side >= 16 ? side : 0;
    }

    /**
     * The square a round picture keeps: the middle of the zoom crop {x, y, width, height}. The
     * round screen covers the crop with the picture, so it shows this square.
     */
    static int[] square(int[] crop) {
        int side = Math.min(crop[2], crop[3]);
        return new int[]{crop[0] + (crop[2] - side) / 2, crop[1] + (crop[3] - side) / 2, side, side};
    }

    /** A round photo: the screen's square at its full size, clear outside the circle. */
    static Bitmap roundPhoto(Bitmap frame, int[] crop) {
        int[] square = square(crop);
        int side = Math.max(1, square[2]);
        Bitmap out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        BitmapShader shader = new BitmapShader(frame, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix place = new Matrix();
        place.setTranslate(-square[0], -square[1]);
        shader.setLocalMatrix(place);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setShader(shader);
        new Canvas(out).drawCircle(side / 2f, side / 2f, side / 2f, paint);
        return out;
    }
}
