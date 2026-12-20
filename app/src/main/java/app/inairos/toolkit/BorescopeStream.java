package app.inairos.toolkit;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;

import java.util.Arrays;
import java.util.Locale;

/** One bounded handoff per live session. The transport reuses its JPEG assembly buffer. */
final class BorescopeStream {
    static final class Input {
        private final BitmapFactory.Options bounds = new BitmapFactory.Options();
        private long start = -1;
        private int intervals, width, height;
        private volatile String label = "Measuring input…";

        String label() { return label; }
        String measured() {
            String value = label;
            return value.equals("Measuring input…") ? "" : value;
        }

        // Called on the USB worker before either display or encoder sampling.
        boolean observe(byte[] data, int size, long now) {
            if (size < 4 || size > data.length || data[0] != -1 || data[1] != (byte) 0xd8
                    || data[size - 2] != -1 || data[size - 1] != (byte) 0xd9) return false;
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, size, bounds);
            int w = bounds.outWidth, h = bounds.outHeight;
            if (!"image/jpeg".equals(bounds.outMimeType) || !SupercameraPackets.safeSize(w, h)) return false;
            if (width != w || height != h || now < start) {
                width = w;
                height = h;
                start = now;
                intervals = 0;
                label = w + " × " + h;
            } else if (++intervals > 0 && now - start >= 1000L) {
                label = String.format(Locale.ROOT, "%d × %d · %.1f fps",
                        width, height, intervals * 1000.0 / (now - start));
                start = now;
                intervals = 0;
            }
            return true;
        }
    }

    // Worker-confined. The software surface has consumed the bitmap before the next
    // decode. The media worker only receives the independent immutable JPEG copy.
    static final class Decoder {
        private final BitmapFactory.Options options = new BitmapFactory.Options();
        private Bitmap reusable;

        Bitmap decode(byte[] jpeg, int size, int width, int height) {
            if (!SupercameraPackets.safeSize(width, height)) return null;
            options.inSampleSize = 1;
            while (Math.max(width, height) / options.inSampleSize > 1280) options.inSampleSize *= 2;
            options.inMutable = true;
            options.inBitmap = reusable;
            Bitmap decoded;
            try {
                decoded = BitmapFactory.decodeByteArray(jpeg, 0, size, options);
            } catch (IllegalArgumentException incompatible) {
                if (reusable == null) return null;
                close();
                decoded = BitmapFactory.decodeByteArray(jpeg, 0, size, options);
            } finally {
                options.inBitmap = null;
            }
            if (decoded != reusable) close();
            reusable = decoded;
            return decoded;
        }

        void close() {
            options.inBitmap = null;
            if (reusable != null) reusable.recycle();
            reusable = null;
        }
    }

    record Frame(int sequence, byte[] jpeg) {
        Bitmap decode() {
            Bitmap image = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
            if (image == null) throw new IllegalArgumentException("Invalid camera image");
            return image;
        }
    }

    final Input input = new Input();
    // Per live stream, independent of the physical lamp and of USB camera controls.
    private volatile ColorMatrixColorFilter filter;

    void brightness(int value) {
        float offset = Math.max(-50, Math.min(50, value)) * 1.28f;
        filter = offset == 0 ? null : new ColorMatrixColorFilter(new float[]{
                1, 0, 0, 0, offset,
                0, 1, 0, 0, offset,
                0, 0, 1, 0, offset,
                0, 0, 0, 1, 0});
    }

    void applyPicture(Paint paint) { paint.setColorFilter(filter); }

    private Frame latest;
    private int sequence;
    private volatile boolean closed;

    boolean offer(byte[] data, int size, long now) {
        if (closed || !input.observe(data, size, now)) return false;
        byte[] copy = Arrays.copyOf(data, size);
        synchronized (this) {
            if (closed) return false;
            latest = new Frame(++sequence, copy);
            notifyAll();
            return true;
        }
    }

    // Same synchronous offer, same worker. Bounds have already passed the JPEG size guard.
    Bitmap preview(Decoder decoder, byte[] data, int size) {
        return closed ? null : decoder.decode(data, size, input.width, input.height);
    }

    boolean closed() { return closed; }

    synchronized Frame next(int last, int timeout) {
        if (!closed && timeout > 0 && (latest == null || latest.sequence() == last)) {
            try { wait(timeout); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); return null; }
        }
        return latest != null && latest.sequence() != last ? latest : null;
    }

    synchronized void close() {
        closed = true;
        latest = null;
        notifyAll();
    }

    // Apply zoom once, then fill the requested aspect without stretching the subject.
    void draw(Bitmap source, Bitmap target, CameraZoom.View zoom) {
        int[] crop = CameraZoom.crop(source.getWidth(), source.getHeight(), zoom);
        int w = target.getWidth(), h = target.getHeight();
        int cw = Math.max(1, Math.min(crop[2], crop[3] * w / h));
        int ch = Math.max(1, Math.min(crop[3], crop[2] * h / w));
        int x = crop[0] + (crop[2] - cw) / 2, y = crop[1] + (crop[3] - ch) / 2;
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        applyPicture(paint);
        new Canvas(target).drawBitmap(source, new Rect(x, y, x + cw, y + ch),
                new Rect(0, 0, w, h), paint);
    }
}
