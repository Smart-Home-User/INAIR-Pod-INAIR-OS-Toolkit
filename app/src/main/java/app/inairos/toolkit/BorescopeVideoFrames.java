package app.inairos.toolkit;

import android.graphics.Bitmap;

import java.nio.ByteBuffer;
import java.util.function.Supplier;

/** Sample only the latest full JPEG, on CameraRecorder's encoder thread. */
final class BorescopeVideoFrames implements CameraRecorder.Frames {
    private final BorescopeStream source;
    private final Supplier<CameraZoom.View> zoom;
    private final int width, height;
    private final boolean round;
    private final int[] pixels;
    private final byte[] luma;
    private Bitmap target;
    private boolean released;

    BorescopeVideoFrames(BorescopeStream source, int width, int height, boolean round,
                         Supplier<CameraZoom.View> zoom) {
        if (width < 2 || height < 2 || width > 2560 || height > 1440 || ((width | height) & 1) != 0
                || (round && width != height)) throw new IllegalArgumentException("Invalid output size");
        this.source = source;
        this.zoom = zoom;
        this.width = width;
        this.height = height;
        this.round = round;
        pixels = new int[width * 2];
        luma = new byte[width * 2];
    }

    @Override public int copy(int last, int timeoutMs, ByteBuffer y, int yRow, ByteBuffer u, ByteBuffer v,
                              int uvRow, int uvPixel) {
        if (released || source.closed()) return -1;
        if (!CameraPodVideoFrames.fits(y, width, height, yRow, 1)
                || !CameraPodVideoFrames.fits(u, width / 2, height / 2, uvRow, uvPixel)
                || !CameraPodVideoFrames.fits(v, width / 2, height / 2, uvRow, uvPixel)) return -2;
        BorescopeStream.Frame frame = source.next(last, timeoutMs);
        if (frame == null) return source.closed() ? -1 : 0;
        if (target == null) target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Bitmap image = frame.decode();
        try { source.draw(image, target, zoom.get()); }
        finally { image.recycle(); }

        ByteBuffer out = y.duplicate();
        for (int row = 0; row < height; row += 2) {
            if (source.closed()) return -1;
            target.getPixels(pixels, 0, width, 0, row, width, 2);
            if (round) {
                mask(0, row);
                mask(width, row + 1);
            }
            for (int i = 0; i < pixels.length; i++) {
                int c = pixels[i];
                luma[i] = (byte) (16 + ((66 * ((c >> 16) & 255) + 129 * ((c >> 8) & 255)
                        + 25 * (c & 255) + 128) >> 8));
            }
            out.position(y.position() + row * yRow);
            out.put(luma, 0, width);
            out.position(y.position() + (row + 1) * yRow);
            out.put(luma, width, width);
            for (int x = 0; x < width; x += 2) {
                int a = pixels[x], b = pixels[x + 1], c = pixels[width + x], d = pixels[width + x + 1];
                int r = ((a >> 16) & 255) + ((b >> 16) & 255) + ((c >> 16) & 255) + ((d >> 16) & 255);
                int g = ((a >> 8) & 255) + ((b >> 8) & 255) + ((c >> 8) & 255) + ((d >> 8) & 255);
                int blue = (a & 255) + (b & 255) + (c & 255) + (d & 255);
                int offset = (row / 2) * uvRow + (x / 2) * uvPixel;
                u.put(u.position() + offset, (byte) (128 + ((-38 * r - 74 * g + 112 * blue + 512) >> 10)));
                v.put(v.position() + offset, (byte) (128 + ((112 * r - 94 * g - 18 * blue + 512) >> 10)));
            }
        }
        return frame.sequence();
    }

    private void mask(int offset, int row) {
        double delta = row + .5 - width / 2.0;
        int edge = (int) Math.round(width / 2.0 - Math.sqrt(width * width / 4.0 - delta * delta));
        java.util.Arrays.fill(pixels, offset, offset + edge, 0);
        java.util.Arrays.fill(pixels, offset + width - edge, offset + width, 0);
    }

    @Override public void release() {
        released = true;
        if (target != null) target.recycle();
        target = null;
    }
}
