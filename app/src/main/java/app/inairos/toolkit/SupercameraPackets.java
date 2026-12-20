package app.inairos.toolkit;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

/** Framed JPEG variants documented for related supercamera devices. No scanning unframed input. */
final class SupercameraPackets {
    interface Sink { void frame(byte[] data, int size); }
    private final byte[] image = new byte[2 * 1024 * 1024];
    private int used, counter = -1;
    private boolean collecting, finished;
    private long headers, starts, complete;

    long headers() { return headers; }
    long starts() { return starts; }
    long complete() { return complete; }

    void accept(byte[] transfer, int count, Sink sink) {
        if (count <= 0 || count > transfer.length) { discard(); return; }
        for (int offset = 0; offset < count;) {
            if (count - offset < 12 || transfer[offset] != (byte) 0xaa || transfer[offset + 1] != (byte) 0xbb
                    || transfer[offset + 2] != 7) {
                discard();
                return;
            }
            int length = (transfer[offset + 3] & 255) | ((transfer[offset + 4] & 255) << 8);
            if (length < 8 || length > 1019) { discard(); return; }
            headers++;
            int end = Math.min(count, offset + 5 + length);
            int id = transfer[offset + 5] & 255;
            int start = offset + 12;
            if (id != counter) {
                counter = id;
                collecting = false;
                finished = false;
                used = 0;
            }
            if (end - start >= 2 && transfer[start] == (byte) 0xff && transfer[start + 1] == (byte) 0xd8) {
                used = 0;
                collecting = !finished;
                if (collecting) starts++;
            }
            if (collecting) {
                for (int i = start; i < end; i++) {
                    if (used == image.length) { discard(); break; }
                    image[used++] = transfer[i];
                    if (used >= 2 && image[used - 2] == (byte) 0xff && image[used - 1] == (byte) 0xd9) {
                        finished = true;
                        collecting = false;
                        complete++;
                        sink.frame(image, used);
                        break;
                    }
                }
            }
            offset = end;
        }
    }

    private void discard() { used = 0; collecting = false; }

    static Bitmap decode(byte[] jpeg, int size) {
        if (size < 4 || size > jpeg.length || jpeg[0] != (byte) 0xff || jpeg[1] != (byte) 0xd8
                || jpeg[size - 2] != (byte) 0xff || jpeg[size - 1] != (byte) 0xd9) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(jpeg, 0, size, options);
        int width = options.outWidth, height = options.outHeight;
        if (!"image/jpeg".equals(options.outMimeType) || !safeSize(width, height)) return null;
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (Math.max(width, height) / options.inSampleSize > 1280) options.inSampleSize *= 2;
        return BitmapFactory.decodeByteArray(jpeg, 0, size, options);
    }

    static boolean safeSize(int width, int height) {
        return width >= 16 && height >= 16 && width <= 4096 && height <= 4096
                && (long) width * height <= 8_388_608L;
    }
}
