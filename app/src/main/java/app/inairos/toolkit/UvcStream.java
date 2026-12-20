package app.inairos.toolkit;

import android.graphics.Bitmap;
import android.view.Surface;

/** JNI side of the USB Camera page (native_uvc.c). App process only. */
final class UvcStream {
    static final int ERROR_NONE = 0, ERROR_GONE = -1;
    private static boolean loaded;

    static synchronized boolean load() {
        if (loaded) return true;
        try { System.loadLibrary("inair_uvc"); loaded = true; }
        catch (UnsatisfiedLinkError unavailable) { loaded = false; }
        return loaded;
    }

    /** Starts streaming on an open, claimed connection; 0 if it couldn't start. */
    static native long start(int fd, int endpoint, int packetBytes, int width, int height, Surface surface);
    static native void setSurface(long handle, Surface surface);
    /** The part of each frame recordings keep {x, y, width, height}; the full frame when out of range. */
    static native void zoom(long handle, int x, int y, int width, int height);
    /** {frames delivered, error, video layer failed}. */
    static native int[] stats(long handle);
    static native boolean snapshot(long handle, Bitmap bitmap);
    static native void stop(long handle);
    /** Why the last {@link #start} returned 0: 1 bad arguments, 2 no memory, 3 no reader thread. */
    static native int lastStartProblem();
    static native void reattach(int fd, int interfaceNumber);
    /** Resets the USB device (like replugging it, without power); 0 or the errno. Stop the stream first. */
    static native int resetDevice(int fd);

    /**
     * Starts copying frames for a recording (a tap); 0 if one is already recording or the size is
     * wrong. Without {@code round} the size is the camera's frame size; with it, an even square no
     * bigger than the frame's shorter side: the middle of the zoom crop, black outside the circle.
     */
    static native long tapAttach(long handle, int width, int height, boolean round);
    /**
     * Waits up to {@code timeoutMs} for a frame newer than {@code last} and writes it into the
     * encoder's 4:2:0 planes, at the tap's size: the new frame number, 0 on timeout, -1 once the stream has ended,
     * -2 for bad arguments. Only the recorder thread that owns the tap may call this.
     */
    static native int tapCopy(long tap, int last, int timeoutMs, java.nio.ByteBuffer y, int yRow,
            java.nio.ByteBuffer u, java.nio.ByteBuffer v, int uvRow, int uvPixel);
    /** The recorder is done with the tap; call once, last. */
    static native void tapRelease(long tap);

    private UvcStream() {}
}
