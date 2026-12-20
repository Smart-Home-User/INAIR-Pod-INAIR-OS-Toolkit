package app.inairos.toolkit;

/**
 * The black layer under the USB Camera page on the Pod screen. The page is see-through in the middle while the
 * camera is live, and its video layer can be missing for a moment (going back to the page, a replaced layer, a
 * reopen); the black layer keeps INAIR Home from showing through then. It is only there while the Widget Deck
 * shows the camera page: added before such a frame is shown, removed once a frame of another page is up, and
 * removed with the Widget Deck layer. Main thread only.
 */
final class PodCameraBacking {
    /** Shows or removes the real layer; replaced in tests. */
    interface Layers {
        /** Returns the shown layer (the same one if it is still up); throws when it can't be shown. */
        Object show(Object existing);
        /** Removes {@code deck} (may be null) and {@code backing} (may be null) in one step. */
        void release(Object deck, Object backing);
    }

    /** After a black layer couldn't be shown, the camera page's redraws don't try again for this long. */
    static final long RETRY_MS = 5000L;
    private final Layers layers;
    private final java.util.function.LongSupplier clock;
    private Object layer;
    private long retryAt;

    PodCameraBacking(Layers layers, java.util.function.LongSupplier clock) {
        this.layers = layers;
        this.clock = clock;
    }

    /** The real layer, on the Pod screen just under the camera video. */
    static PodCameraBacking onPodScreen() {
        return new PodCameraBacking(new Layers() {
            @Override public Object show(Object existing) { return PodWindowHost.showPodCameraBacking(existing); }
            @Override public void release(Object deck, Object backing) { PodWindowHost.releaseBitmapLayers(deck, backing); }
        }, android.os.SystemClock::uptimeMillis);
    }

    /** Before a Widget Deck frame is shown: the camera page gets its black layer first. */
    void beforeFrame(boolean cameraPage) {
        if (!cameraPage || layer == null && clock.getAsLong() < retryAt) return;
        try {
            layer = layers.show(layer);
        } catch (RuntimeException | Error unavailable) {
            layer = null;
            retryAt = clock.getAsLong() + RETRY_MS;
            android.util.Log.w("INAIRPodCamera", "Camera backing unavailable: " + unavailable.getClass().getSimpleName());
        }
    }

    /** After it: any other page, or a frame that didn't show, leaves no black layer behind. */
    void afterFrame(boolean cameraPage, boolean shown) {
        if (!cameraPage) release();
        else if (!shown) drop();  // A wait after a black layer failed stays: the page is still the camera page
    }

    boolean shown() { return layer != null; }

    /** When the frame couldn't be shown, or another page's frame is up (it may be tried again then). */
    void release() {
        retryAt = 0L;
        drop();
    }

    private void drop() {
        Object old = layer;
        layer = null;
        if (old != null) try { layers.release(null, old); } catch (RuntimeException ignored) {}
    }

    /** With the Widget Deck layer, in one step, so neither black nor INAIR Home shows between them. */
    void releaseWith(Object deck) {
        retryAt = 0L;
        Object old = layer;
        layer = null;
        try { layers.release(deck, old); } catch (RuntimeException ignored) {}
    }
}
