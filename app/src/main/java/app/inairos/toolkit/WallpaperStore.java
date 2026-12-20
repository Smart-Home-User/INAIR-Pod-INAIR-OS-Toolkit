package app.inairos.toolkit;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * The Wallpaper page's photo and settings (app process). The photo is Toolkit's own copy, downscaled to at most
 * {@link #MAX_SIDE} px and stored as JPEG in private storage, so the original can be deleted and Toolkit never keeps
 * gallery access (it is chosen with Android's photo picker). Settings live in store toolkit_wallpaper and are backed
 * up; the photo itself is not. The menu state is transient. The helper gets the photo and settings over the appended
 * setPodWallpaper / configurePodWallpaper calls and draws the page itself (smooth pinch zoom).
 */
final class WallpaperStore {
    static final String TAG = "INAIRWallpaper";
    static final String PREFS = "toolkit_wallpaper";
    static final int MAX_SIDE = 1024;
    static final int MAX_BYTES = 900_000;
    private static WallpaperStore instance;

    private final Context context;
    private final AtomicFile file;
    // Transient Pod page state (never saved).
    boolean menuOpen, removeArmed;
    /**
     * Change photo shows the choose-photo page (with its hint and Keep current photo) until a new photo is saved, the picker is
     * closed, Keep current photo is tapped, or the 3-minute request ends. The current photo stays saved meanwhile.
     * SystemClock.elapsedRealtime() deadline (the setup request's); 0 = not changing.
     */
    volatile long changeUntil;

    static synchronized WallpaperStore get(Context context) {
        if (instance == null) instance = new WallpaperStore(context.getApplicationContext());
        return instance;
    }

    private WallpaperStore(Context context) {
        this.context = context;
        File dir = new File(context.getFilesDir(), "wallpaper");
        file = new AtomicFile(new File(dir, "photo.jpg"));
    }

    private SharedPreferences prefs() { return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    boolean hasPhoto() { return file.getBaseFile().isFile() && photoWidth() > 0 && photoHeight() > 0; }
    int photoWidth() { return prefs().getInt("photo_w", 0); }
    int photoHeight() { return prefs().getInt("photo_h", 0); }
    int fit() { return PodWallpaperLayout.sanitizeFit(prefs().getInt("fit", PodWallpaperLayout.FIT_FILL)); }
    int surround() { return PodWallpaperLayout.sanitizeSurround(prefs().getInt("surround", PodWallpaperLayout.SURROUND_BLUR)); }
    int dim() { return PodWallpaperLayout.sanitizeDim(prefs().getInt("dim", 0)); }
    boolean timeDate() { return prefs().getBoolean("time_date", false); }
    float zoom() { return prefs().getFloat("zoom", 1f); }
    float panX() { return prefs().getFloat("pan_x", 0f); }
    float panY() { return prefs().getFloat("pan_y", 0f); }

    void setFit(int fit) { prefs().edit().putInt("fit", PodWallpaperLayout.sanitizeFit(fit)).apply(); resetFraming(); }
    void setSurround(int surround) { prefs().edit().putInt("surround", PodWallpaperLayout.sanitizeSurround(surround)).apply(); }
    void setDim(int dim) { prefs().edit().putInt("dim", PodWallpaperLayout.sanitizeDim(dim)).apply(); }
    void setTimeDate(boolean on) { prefs().edit().putBoolean("time_date", on).apply(); }

    /** Framing the helper settled on after a pinch or drag (clamped again for this photo and fit). */
    void saveFraming(float zoom, float panX, float panY) {
        float[] clamped = PodWallpaperLayout.clamp(fit(), photoWidth(), photoHeight(), zoom, panX, panY);
        prefs().edit().putFloat("zoom", clamped[0]).putFloat("pan_x", clamped[1]).putFloat("pan_y", clamped[2]).apply();
    }

    void resetFraming() { prefs().edit().putFloat("zoom", 1f).putFloat("pan_x", 0f).putFloat("pan_y", 0f).apply(); }

    /**
     * Settings for the helper: {fit, surround, dim, menuOpen, removeArmed, applyFraming, hasPhoto, changing}. While
     * changing, hasPhoto is 0 so the helper shows the choose-photo page; the photo itself stays loaded and saved.
     */
    int[] config(boolean applyFraming) {
        boolean changing = changing();
        return new int[]{fit(), surround(), dim(), menuOpen ? 1 : 0, removeArmed ? 1 : 0, applyFraming ? 1 : 0,
                hasPhoto() && !changing ? 1 : 0, changing ? 1 : 0};
    }

    /** A new photo is being chosen (Change photo); the Pod shows the choose-photo page meanwhile. */
    boolean changing() { return changeUntil > SystemClock.elapsedRealtime() && hasPhoto(); }

    /** The Pod page shows the photo (a photo is saved and no new one is being chosen). */
    boolean showsPhoto() { return hasPhoto() && !changing(); }

    /** Change photo tapped; {@code deadline} is the setup request's elapsedRealtime deadline. */
    void beginChange(long deadline) {
        changeUntil = deadline;
        menuOpen = false;
        removeArmed = false;
        Log.i(TAG, "Wallpaper change started; current photo kept until a new one is chosen");
    }

    /** Keep current photo, picker closed, or a new photo saved. */
    void endChange(String reason) {
        if (changeUntil == 0L) return;
        changeUntil = 0L;
        Log.i(TAG, "Wallpaper change ended reason=" + reason);
    }

    /** True once when a change ran out (the request's 3 minutes ended): the helper needs the photo back. */
    boolean consumeChangeExpired() {
        if (changeUntil == 0L || changeUntil > SystemClock.elapsedRealtime()) return false;
        endChange("expired");
        return true;
    }

    float[] framing() { return new float[]{zoom(), panX(), panY()}; }

    /** The stored JPEG for the helper, or null. */
    byte[] photoBytes() {
        if (!file.getBaseFile().isFile()) return null;
        try (FileInputStream in = file.openRead()) {
            long length = file.getBaseFile().length();
            if (length <= 0 || length > MAX_BYTES) return null;
            byte[] data = new byte[(int) length];
            int read = 0;
            while (read < data.length) {
                int n = in.read(data, read, data.length - read);
                if (n < 0) break;
                read += n;
            }
            return read == data.length ? data : null;
        } catch (IOException unreadable) {
            return null;
        }
    }

    /** The stored photo decoded (app preview), or null. Caller recycles. */
    Bitmap decodePhoto() {
        byte[] data = photoBytes();
        return data == null ? null : BitmapFactory.decodeByteArray(data, 0, data.length);
    }

    /**
     * Copies a picked photo (worker thread): decoded with its orientation applied, downscaled to MAX_SIDE, saved as
     * JPEG. Resets the framing and turns the Wallpaper page on. False when it cannot be read.
     */
    boolean importPhoto(Uri uri) {
        if (uri == null || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) return false;
        Bitmap decoded = null;
        try {
            ImageDecoder.Source source = ImageDecoder.createSource(context.getContentResolver(), uri);
            decoded = ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
                int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                int[] target = PodWallpaperLayout.targetSize(w, h, MAX_SIDE);
                decoder.setTargetSize(target[0], target[1]);
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
            if (decoded == null || decoded.getWidth() <= 0 || decoded.getHeight() <= 0) return false;
            byte[] jpeg = null;
            for (int quality : new int[]{88, 80, 70}) {
                ByteArrayOutputStream out = new ByteArrayOutputStream(256 * 1024);
                if (!decoded.compress(Bitmap.CompressFormat.JPEG, quality, out)) return false;
                if (out.size() <= MAX_BYTES) { jpeg = out.toByteArray(); break; }
            }
            if (jpeg == null) return false;
            File dir = file.getBaseFile().getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return false;
            FileOutputStream stream = null;
            try {
                stream = file.startWrite();
                stream.write(jpeg);
                file.finishWrite(stream);
            } catch (IOException failed) {
                if (stream != null) file.failWrite(stream);
                return false;
            }
            prefs().edit().putInt("photo_w", decoded.getWidth()).putInt("photo_h", decoded.getHeight())
                    .putFloat("zoom", 1f).putFloat("pan_x", 0f).putFloat("pan_y", 0f).apply();
            menuOpen = false; removeArmed = false;
            endChange("new photo");
            if (!AppPreferences.isWidgetPageEnabled(context, AppPreferences.WidgetPage.WALLPAPER))
                AppPreferences.setWidgetPageEnabled(context, AppPreferences.WidgetPage.WALLPAPER, true);
            Log.i(TAG, "Wallpaper photo saved " + decoded.getWidth() + "x" + decoded.getHeight() + " bytes=" + jpeg.length);
            return true;
        } catch (IOException | RuntimeException unreadable) {
            Log.w(TAG, "Wallpaper photo could not be read: " + unreadable.getClass().getSimpleName());
            return false;
        } finally {
            if (decoded != null) decoded.recycle();
        }
    }

    /** Removes the photo (the page stays on and shows + to choose another). */
    void removePhoto() {
        file.delete();
        prefs().edit().remove("photo_w").remove("photo_h").putFloat("zoom", 1f).putFloat("pan_x", 0f)
                .putFloat("pan_y", 0f).apply();
        menuOpen = false; removeArmed = false;
        endChange("photo removed");
        Log.i(TAG, "Wallpaper photo removed");
    }

    /** Sends the photo (when asked) and the settings to the helper. */
    void push(PrivilegeBridge bridge, boolean photo, boolean applyFraming) {
        if (bridge == null || !bridge.isConnected()) return;
        if (photo) {
            byte[] data = hasPhoto() ? photoBytes() : null;
            bridge.setPodWallpaper(data == null ? new byte[0] : data);
        }
        bridge.configurePodWallpaper(config(applyFraming), framing());
    }
}
