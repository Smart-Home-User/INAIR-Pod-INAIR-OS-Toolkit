package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Save as image: the Sketchpad as a flat PNG in Pictures/INAIR Toolkit. The canvas circle at twice its size, with its
 * background or transparent around the drawing, the shapes under the ink. App-owned; no storage permission.
 */
final class SketchImageExport {
    /** Widget actions from the Pod's Sketchpad. */
    static final int SAVE_WITH_BACKGROUND = 2301, SAVE_TRANSPARENT = 2302;
    /** The saved picture's width and height: the 352 px canvas circle at twice its size. */
    static final int SIZE = 704;
    private static final float CENTER = SketchNavigation.CENTER, RADIUS = SketchNavigation.CANVAS_RADIUS;
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean saving = new AtomicBoolean();

    private SketchImageExport() {}

    static boolean action(int action) { return action == SAVE_WITH_BACKGROUND || action == SAVE_TRANSPARENT; }

    /** The drawing (ink PNG with its shapes) as a flat picture; never null. */
    static Bitmap render(byte[] document, int background, boolean transparent) {
        Bitmap out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        float scale = SIZE / (2f * RADIUS);
        canvas.scale(scale, scale);
        canvas.translate(RADIUS - CENTER, RADIUS - CENTER);
        Path circle = new Path();
        circle.addCircle(CENTER, CENTER, RADIUS, Path.Direction.CW);
        canvas.clipPath(circle);
        if (!transparent) canvas.drawColor(background | 0xFF000000);
        List<SketchShape> shapes = document == null ? null : SketchShape.fromPng(document);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        // Shapes under the ink, the ink, then shapes brought in front of it.
        if (shapes != null) for (SketchShape shape : shapes) if (!shape.aboveInk) shape.draw(canvas, paint);
        Bitmap ink = document == null ? null : BitmapFactory.decodeByteArray(document, 0, document.length);
        if (ink != null) {
            if (ink.getWidth() == 416 && ink.getHeight() == 416) {
                canvas.drawBitmap(ink, 0f, 0f, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
            }
            ink.recycle();
        }
        if (shapes != null) for (SketchShape shape : shapes) if (shape.aboveInk) shape.draw(canvas, paint);
        return out;
    }

    static byte[] png(byte[] document, int background, boolean transparent) {
        Bitmap picture = render(document, background, transparent);
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream(256 * 1024);
            return picture.compress(Bitmap.CompressFormat.PNG, 100, output) ? output.toByteArray() : null;
        } finally {
            picture.recycle();
        }
    }

    /** Saves the current drawing (the app's copy, kept up to date by the Pod) in Pictures; a buzz when saved. */
    static void saveAsync(Context context, boolean transparent) {
        saveAsync(context, transparent, null, false);
    }

    /**
     * From the app's Sketchpad page: its unsaved background choice, and a note when saved (the Pod buzzes instead).
     * A null background uses the saved one.
     */
    static void saveAsync(Context context, boolean transparent, Integer pageBackground, boolean announce) {
        Context app = context.getApplicationContext();
        if (!saving.compareAndSet(false, true)) return;
        worker.execute(() -> {
            boolean saved = false;
            try {
                byte[] document = SketchDocumentStore.load(app);
                int background = pageBackground != null ? pageBackground : AppPreferences.getSketchSettings(app)[3];
                byte[] image = png(document, background, transparent);
                if (image != null) {
                    WidgetScreenshotStore.saveSketch(app, image);
                    saved = true;
                    Log.i("INAIRSketch", "Sketch saved as an image transparent=" + transparent);
                }
            } catch (java.io.IOException | RuntimeException failure) {
                Log.w("INAIRSketch", "Sketch image export failed");
            } finally {
                saving.set(false);
            }
            boolean done = saved;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (done && announce) Toast.makeText(app, "Saved to Pictures › INAIR Toolkit", Toast.LENGTH_SHORT).show();
                else if (done) HapticEngine.perform(app, HapticEngine.ACTION);
                else Toast.makeText(app, "Couldn’t save the sketch", Toast.LENGTH_SHORT).show();
            });
        });
    }
}
