package app.inairos.toolkit;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.widget.Toast;

import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** App-owned PNG export: no screen recording, storage permission, or upload. */
final class WidgetScreenshotStore {
    static final String DIRECTORY = Environment.DIRECTORY_PICTURES + "/INAIR Toolkit";
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean saving = new AtomicBoolean();

    static void saveAsync(Context context, byte[] png) {
        saveAsync(context,png,null);
    }
    static void saveAsync(Context context,byte[] png,java.util.function.Consumer<Boolean> completion){
        if (!saving.compareAndSet(false, true)){if(completion!=null)new Handler(Looper.getMainLooper()).post(()->completion.accept(false));return;}
        Context app = context.getApplicationContext();
        worker.execute(() -> {
            boolean success = false;
            try {
                savePng(app, png);
                success = true;
                Log.i("INAIRWidgetShot", "Widget screenshot saved");
            } catch (IOException | RuntimeException failure) {
                // Do not log image data, QR payloads, media titles, or provider URIs.
                Log.w("INAIRWidgetShot", "Widget screenshot export failed");
            } finally {
                saving.set(false);
            }
            boolean saved = success;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (saved) HapticEngine.perform(app, HapticEngine.ACTION);
                if(completion!=null)completion.accept(saved);
                else Toast.makeText(app, saved ? "Screenshot saved" : "Couldn’t save screenshot",Toast.LENGTH_SHORT).show();
            });
        });
    }

    static Uri savePng(Context context, byte[] png) throws IOException {
        if (png == null || png.length < 8 || png.length > WidgetScreenshotFrame.MAX_PNG_BYTES
                || png[0] != (byte) 0x89 || png[1] != 'P' || png[2] != 'N' || png[3] != 'G')
            throw new IOException("Invalid widget image");
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(png, 0, png.length, bounds);
        if (bounds.outWidth != WidgetScreenshotFrame.SIZE || bounds.outHeight != WidgetScreenshotFrame.SIZE
                || !"image/png".equals(bounds.outMimeType)) throw new IOException("Invalid widget bounds");
        return writePng(context, styled(context, png));
    }

    /** The chosen style: the screen in its black glass, or in the Pod frame; a composing failure keeps the plain capture. */
    static byte[] styled(Context context, byte[] roundPng) {
        if (WidgetScreenshotSettings.style(context) != WidgetScreenshotSettings.STYLE_POD) {
            byte[] round = ScreenGlass.roundPng(roundPng);
            if (round == null) Log.w("INAIRWidgetShot", "Round style unavailable; saved without the glass");
            return round == null ? roundPng : round;
        }
        byte[] framed = PodScreenshotFrame.apply(context, roundPng);
        if (framed == null) Log.w("INAIRWidgetShot", "INAIR Pod style unavailable; saved rounded");
        return framed == null ? roundPng : framed;
    }

    /** A USB Camera photo (JPEG, or PNG for a round one), saved beside widget screenshots. */
    static Uri saveCameraPhoto(Context context, byte[] photo) throws IOException {
        if (photo != null && photo.length >= 8 && photo[0] == (byte) 0x89 && photo[1] == 'P' && photo[2] == 'N' && photo[3] == 'G')
            return write(context, photo, "USB_camera_", ".png", "image/png");
        if (photo == null || photo.length < 4 || photo[0] != (byte) 0xFF || photo[1] != (byte) 0xD8)
            throw new IOException("Invalid camera photo");
        return write(context, photo, "USB_camera_", ".jpg", "image/jpeg");
    }

    /**
     * A pending (hidden) MP4 row for a USB Camera recording, beside the photos; Movies is the
     * fallback if this Android won't keep videos in Pictures. Publish or delete it when done.
     */
    static Uri createCameraVideo(Context context) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Video.Media.DISPLAY_NAME, "USB_camera_"
                + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(new Date()) + ".mp4");
        values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        values.put(MediaStore.Video.Media.RELATIVE_PATH, DIRECTORY);
        values.put(MediaStore.Video.Media.IS_PENDING, 1);
        Uri collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri uri;
        try {
            uri = context.getContentResolver().insert(collection, values);
        } catch (IllegalArgumentException refused) {
            values.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/INAIR Toolkit");
            uri = context.getContentResolver().insert(collection, values);
        }
        if (uri == null) throw new IOException("Could not create camera video");
        return uri;
    }

    static void publishCameraVideo(Context context, Uri uri) throws IOException {
        ContentValues ready = new ContentValues();
        ready.put(MediaStore.Video.Media.IS_PENDING, 0);
        if (context.getContentResolver().update(uri, ready, null, null) != 1)
            throw new IOException("Could not publish camera video");
    }

    /** Removes an unfinished recording's own pending row. */
    static void discardCameraVideo(Context context, Uri uri) {
        try { context.getContentResolver().delete(uri, null, null); }
        catch (RuntimeException ignored) { /* Only this recording's pending row. */ }
    }

    /** A Sketchpad picture (Save as image), beside the widget screenshots. */
    static Uri saveSketch(Context context, byte[] png) throws IOException {
        if (png == null || png.length < 8 || png[0] != (byte) 0x89 || png[1] != 'P') throw new IOException("Invalid sketch image");
        return write(context, png, "Sketch_", ".png", "image/png");
    }

    private static Uri writePng(Context context, byte[] png) throws IOException {
        return write(context, png, "Screenshot_", ".png", "image/png");
    }

    private static Uri write(Context context, byte[] png, String prefix, String extension, String mime) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, prefix
                + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(new Date()) + extension);
        values.put(MediaStore.Images.Media.MIME_TYPE, mime);
        values.put(MediaStore.Images.Media.RELATIVE_PATH, DIRECTORY);
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri uri = context.getContentResolver().insert(
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
        if (uri == null) throw new IOException("Could not create widget image");
        boolean published = false;
        try {
            try (OutputStream output = context.getContentResolver().openOutputStream(uri, "w")) {
                if (output == null) throw new IOException("Could not write widget image");
                output.write(png);
            }
            ContentValues ready = new ContentValues();
            ready.put(MediaStore.Images.Media.IS_PENDING, 0);
            if (context.getContentResolver().update(uri, ready, null, null) != 1)
                throw new IOException("Could not publish widget image");
            published = true;
            return uri;
        } finally {
            if (!published) {
                try { context.getContentResolver().delete(uri, null, null); }
                catch (RuntimeException ignored) { /* Only this request's pending row. */ }
            }
        }
    }

    private WidgetScreenshotStore() {}
}
