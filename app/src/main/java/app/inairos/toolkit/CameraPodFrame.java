package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;

/** The screenshot artwork and screen geometry, shared by camera photos, video and preview. */
final class CameraPodFrame {
    // Encoder-friendly multiples of 16, with the original artwork centered at native resolution.
    static final int VIDEO_WIDTH = 544, VIDEO_HEIGHT = 1296;
    static final int SCREEN_SIDE = 400;
    static final float VIDEO_LEFT = (VIDEO_WIDTH - PodScreenshotFrame.WIDTH) / 2f;
    static final float VIDEO_TOP = (VIDEO_HEIGHT - PodScreenshotFrame.HEIGHT) / 2f;

    private CameraPodFrame() {}

    static RectF artBounds(int width, int height) {
        float scale = Math.min(width / (float)PodScreenshotFrame.WIDTH, height / (float)PodScreenshotFrame.HEIGHT);
        float w = PodScreenshotFrame.WIDTH * scale, h = PodScreenshotFrame.HEIGHT * scale;
        return new RectF((width-w)/2f,(height-h)/2f,(width+w)/2f,(height+h)/2f);
    }
    static RectF screenBounds(int width, int height) {
        return circle(width,height,PodScreenshotFrame.DISPLAY_RADIUS);
    }
    /** The Pod's black glass: the display and the black border around it (text there stays off the Pod's body). */
    static RectF glassBounds(int width, int height) {
        return circle(width,height,PodScreenshotFrame.SCREEN_RADIUS);
    }
    private static RectF circle(int width, int height, float radius) {
        RectF art = artBounds(width,height);
        float scale = art.width()/PodScreenshotFrame.WIDTH, r = radius * scale;
        float x = art.left + PodScreenshotFrame.SCREEN_X * scale, y = art.top + PodScreenshotFrame.SCREEN_Y * scale;
        return new RectF(x-r,y-r,x+r,y+r);
    }
    /** The Pod body/bezel with a transparent screen aperture. Caller owns the bitmap. */
    static Bitmap overlay(Context context) {
        Bitmap frame = PodScreenshotFrame.load(context);
        if (frame == null) throw new IllegalStateException("Pod frame unavailable");
        try {
            Bitmap result = frame.copy(Bitmap.Config.ARGB_8888,true);
            if (result == null) throw new IllegalStateException("Pod frame unavailable");
            Canvas canvas = new Canvas(result);
            ScreenGlass.disc(canvas,PodScreenshotFrame.SCREEN_X,PodScreenshotFrame.SCREEN_Y,PodScreenshotFrame.SCREEN_RADIUS,PodScreenshotFrame.DISPLAY_RADIUS,false);
            Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
            ink.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            canvas.drawCircle(PodScreenshotFrame.SCREEN_X,PodScreenshotFrame.SCREEN_Y,PodScreenshotFrame.DISPLAY_RADIUS,ink);
            return result;
        } finally { frame.recycle(); }
    }
    /** Transparent PNG-sized composition, preserving the camera's selected zoom/crop. */
    static Bitmap photo(Context context, Bitmap camera, int[] crop) {
        Bitmap frame = PodScreenshotFrame.load(context), round = null;
        if (frame == null) throw new IllegalStateException("Pod frame unavailable");
        try {
            round = CameraStyle.roundPhoto(camera,crop);
            return PodScreenshotFrame.compose(frame,round);
        } finally {
            frame.recycle(); if (round != null) round.recycle();
        }
    }
    /** Black-backed static video artwork. Screen pixels are replaced by the video compositor. */
    static Bitmap videoTemplate(Context context) {
        Bitmap frame = overlay(context);
        try {
            Bitmap result = Bitmap.createBitmap(VIDEO_WIDTH,VIDEO_HEIGHT,Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(result); canvas.drawColor(Color.BLACK);
            canvas.drawBitmap(frame,VIDEO_LEFT,VIDEO_TOP,null);
            return result;
        } finally { frame.recycle(); }
    }
}
