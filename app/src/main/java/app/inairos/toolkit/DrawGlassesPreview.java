package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Handler;
import android.os.SystemClock;

/** A helper-local, visual-only Draw surface. Only the current stroke and its short fade live in memory. */
final class DrawGlassesPreview {
    static final String SETTING = "draw_live_preview_enabled";
    static final int WIDTH = PodScreenshotFrame.WIDTH/2, HEIGHT = PodScreenshotFrame.HEIGHT/2;
    static final long FADE_MS = 200;
    private static final long FRAME_MS = 32;
    private final Handler main;
    private final Output output;
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint opacity = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Runnable tick = this::onTick;
    private Bitmap image, fading, artwork;
    private int strokeId = -1;
    private long lastPaint, liftTime, startTime;
    // Only the current capture, never a copy of its coordinates or a completed stroke.
    private DrawStrokeCapture pending;
    private static final long FORMAT_WAIT_MS = 900L;

    interface Output {
        boolean open();
        default boolean waitingForFormat() { return false; }
        default boolean formatReady() { return false; }
        Bitmap artwork();
        boolean current();
        void show(Bitmap image);
        void close();
    }

    DrawGlassesPreview(Handler main, Output output) {
        this.main = main;
        this.output = output;
    }

    void progress(DrawStrokeCapture stroke) {
        long now = SystemClock.uptimeMillis();
        try {
            if (stroke.strokeId() != strokeId) {
                clear();
                strokeId = stroke.strokeId();
                startTime = now;
                if (!output.open()) {
                    if (output.waitingForFormat()) {
                        pending = stroke;
                        main.postDelayed(tick, FORMAT_WAIT_MS);
                    }
                    return;
                }
                prepare();
            } else if (pending != null) {
                if (stroke != pending || !stroke.active() || stroke.holding() || now - startTime >= FORMAT_WAIT_MS) {
                    clear(); return;
                }
                if (!output.formatReady()) return;
                // Exactly one full revalidation after the existing display check completes.
                pending = null;
                main.removeCallbacks(tick);
                if (!output.open()) { clear(); return; }
                prepare();
            }
            if (image == null || liftTime != 0 || now-lastPaint < FRAME_MS) return;
            if (!output.current()) { clear(); return; }
            float[] midpoint = stroke.pointsFrom(0);
            if (midpoint == null) { clear(); return; }
            float[][] paths = null;
            if (stroke.fingers() > 1 && stroke.fingerSlots() >= 2) {
                paths = new float[stroke.fingerSlots()][];
                for (int i=0; i<paths.length; i++) paths[i] = stroke.fingerPointsFrom(i,0);
            }
            render(image, artwork, pen, midpoint, paths, stroke.fingers());
            output.show(image);
            lastPaint = now;
        } catch (RuntimeException unavailable) { clear(); }
    }

    private void prepare() {
        if (artwork == null) artwork = output.artwork();
        if (artwork == null) { clear(); return; }
        image = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        lastPaint = -FRAME_MS;
        main.postDelayed(tick, 100);
    }

    /** A settings result may arrive while the finger is stationary. Never revive a retired stroke. */
    void formatChanged() {
        if (pending == null) return;
        if (pending.strokeId() != strokeId || !pending.active() || pending.holding()) { clear(); return; }
        progress(pending);
    }

    static Bitmap loadArtwork(Context context) {
        Bitmap full = PodScreenshotFrame.load(context);
        if (full == null) return null;
        try { return Bitmap.createScaledBitmap(full,WIDTH,HEIGHT,true); }
        finally { full.recycle(); }
    }

    static void render(Bitmap target, Bitmap artwork, Paint pen, float[] midpoint, float[][] fingers, int count) {
        target.eraseColor(Color.TRANSPARENT);
        Canvas canvas = new Canvas(target);
        canvas.drawBitmap(artwork,null,new Rect(0,0,target.getWidth(),target.getHeight()),null);
        canvas.scale((float)target.getWidth()/PodScreenshotFrame.WIDTH,(float)target.getHeight()/PodScreenshotFrame.HEIGHT);
        float x=PodScreenshotFrame.SCREEN_X, y=PodScreenshotFrame.SCREEN_Y, radius=PodScreenshotFrame.DISPLAY_RADIUS;
        pen.setStyle(Paint.Style.FILL);
        pen.setColor(PodScreenshotFrame.BEZEL_COLOR);
        canvas.drawCircle(x,y,PodScreenshotFrame.SCREEN_RADIUS,pen);
        Path panel=new Path();
        panel.addCircle(x,y,radius,Path.Direction.CW);
        canvas.clipPath(panel);
        pen.setColor(DrawThumbnail.WELL);
        canvas.drawCircle(x,y,radius,pen);
        if (fingers != null && fingers.length >= 2)
            DrawThumbnail.drawPodFingers(canvas,pen,fingers,x,y,radius,0xFF65E6FF,false);
        else DrawThumbnail.drawPod(canvas,pen,midpoint,count,x,y,radius,0xFF65E6FF,false);
    }

    void lift(float[] midpoint, float[][] fingers, int count) {
        if (pending != null) { clear(); return; }
        if (image == null || liftTime != 0) return;
        try {
            if (!output.current()) { clear(); return; }
            // A fast last movement may fall between two throttled live frames.
            render(image,artwork,pen,midpoint,fingers,count);
            output.show(image);
            liftTime = SystemClock.uptimeMillis();
            main.removeCallbacks(tick);
            main.postDelayed(tick,FRAME_MS);
        } catch (RuntimeException unavailable) { clear(); }
    }

    static int fadeAlpha(long elapsed) {
        return elapsed <= 0 ? 255 : elapsed >= FADE_MS ? 0 : (int)(255L*(FADE_MS-elapsed)/FADE_MS);
    }

    private void onTick() {
        if (pending != null) { clear(); return; }
        if (image == null) return;
        try {
            long now = SystemClock.uptimeMillis();
            if (!output.current() || (liftTime == 0 && now-startTime > DrawStrokeCapture.MAX_STROKE_MS+1000L)) {
                clear(); return;
            }
            if (liftTime == 0) { main.postDelayed(tick,100); return; }
            int alpha = fadeAlpha(now-liftTime);
            if (alpha == 0) { clear(); return; }
            if (fading == null) fading = Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);
            fading.eraseColor(Color.TRANSPARENT);
            opacity.setAlpha(alpha);
            new Canvas(fading).drawBitmap(image,0,0,opacity);
            output.show(fading);
            main.postDelayed(tick,FRAME_MS);
        } catch (RuntimeException unavailable) { clear(); }
    }

    void skip(DrawStrokeCapture stroke) {
        if (stroke != null) strokeId = stroke.strokeId();
        if (image != null || pending != null) clear();
    }

    void dispose() {
        clear();
        if (artwork != null) artwork.recycle();
        artwork = null;
    }

    void clear() {
        pending = null;
        main.removeCallbacks(tick);
        output.close();
        if (image != null) image.recycle();
        if (fading != null) fading.recycle();
        image = fading = null;
        liftTime = 0;
    }
}
