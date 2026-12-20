package app.inairos.toolkit;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Private, atomic persistence for the transparent 416px Sketchpad drawing layer. */
final class SketchDocumentStore {
    private static final String TAG = "INAIRSketch";
    static final String FILE_NAME = "pod_sketch.png";
    private static final int MAX_BYTES = 900_000;
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "inair-sketch-save");
        thread.setDaemon(true);
        return thread;
    });
    private static Snapshot current;

    static final class Snapshot {
        private final byte[] image;
        private Snapshot(byte[] image) { this.image = image == null ? null : image.clone(); }
        byte[] image() { return image == null ? null : image.clone(); }
    }

    private SketchDocumentStore() {}

    static byte[] load(Context context) {
        return context == null ? null : snapshot(context).image();
    }

    static synchronized Snapshot snapshot(Context context) {
        if (current == null) current = new Snapshot(readFile(context));
        return current;
    }

    private static byte[] readFile(Context context) {
        AtomicFile file = new AtomicFile(new File(context.getFilesDir(), FILE_NAME));
        try (FileInputStream input = file.openRead();
                ByteArrayOutputStream output = new ByteArrayOutputStream(64 * 1024)) {
            byte[] buffer = new byte[16 * 1024];
            int total = 0;
            int count;
            while ((count = input.read(buffer)) >= 0) {
                total += count;
                if (total > MAX_BYTES) throw new IOException("Sketch document is too large");
                output.write(buffer, 0, count);
            }
            byte[] image = output.toByteArray();
            Log.i(TAG, "Loaded private Sketchpad document bytes=" + image.length);
            return image.length == 0 ? null : image;
        } catch (IOException exception) {
            return null;
        }
    }

    static synchronized void saveAsync(Context context, byte[] imagePng) {
        if (context == null || !valid(imagePng)) return;
        snapshot(context);
        publish(context, imagePng);
    }

    /** A settings edit can update only the sketch it was drawn against. */
    static synchronized Snapshot saveEdit(Context context, Snapshot expected, byte[] imagePng) {
        if (!valid(imagePng) || snapshot(context) != expected) return null;
        return publish(context, imagePng);
    }

    private static boolean valid(byte[] imagePng) {
        return imagePng != null && imagePng.length > 0 && imagePng.length <= MAX_BYTES;
    }

    private static Snapshot publish(Context context, byte[] imagePng) {
        if (Arrays.equals(current.image, imagePng)) return current;
        Context app = context.getApplicationContext();
        Snapshot saved = new Snapshot(imagePng);
        current = saved;
        WRITER.execute(() -> save(app, saved.image));
        return saved;
    }

    private static void save(Context context, byte[] imagePng) {
        AtomicFile file = new AtomicFile(new File(context.getFilesDir(), FILE_NAME));
        FileOutputStream output = null;
        try {
            output = file.startWrite();
            output.write(imagePng);
            file.finishWrite(output);
            Log.i(TAG, "Saved private Sketchpad document bytes=" + imagePng.length);
        } catch (IOException exception) {
            if (output != null) file.failWrite(output);
            Log.w(TAG, "Could not save Sketchpad document", exception);
        }
    }
}
