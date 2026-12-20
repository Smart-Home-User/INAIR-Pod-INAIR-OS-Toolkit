package app.inairos.toolkit;

/**
 * Pinch zoom (1–4x) and pan for the USB Camera page. Works in Pod screen units (0–416): the
 * centre is the point of the unzoomed picture that sits in the middle of the screen. Zooming
 * stays inside what the unzoomed page shows. The helper owns one of these while the page is
 * live and moves its video layer with {@link #layer}; the app gets the same {@link View} so
 * photos, videos and screenshots match the screen ({@link #crop}). Pure; no Android.
 */
final class CameraZoom {
    static final float MAX = 4f;
    /** A gesture that ends this close to 1x snaps back to it. */
    private static final float SNAP = 1.05f, MIN_SPREAD = 24f, MID = 208f, SCREEN = 416f;

    record View(float zoom, float centerX, float centerY) {
        static final View NONE = new View(1f, MID, MID);
        boolean zoomed() { return zoom > 1.001f; }
    }

    private View view = View.NONE;
    private boolean pinching, panning;
    private float startZoom, anchorX, anchorY, startSpread, startX, startY, startCenterX, startCenterY;

    View view() { return view; }
    boolean zoomed() { return view.zoomed(); }
    boolean active() { return pinching || panning; }

    /** Back to 1x; true if that changed anything. */
    boolean reset() {
        pinching = panning = false;
        if (view.equals(View.NONE)) return false;
        view = View.NONE;
        return true;
    }

    /** Two fingers went down (or the pinch restarted): {@code gx, gy} is their midpoint. */
    void pinchStart(float gx, float gy, float spread) {
        panning = false;
        pinching = true;
        startZoom = view.zoom;
        startSpread = Math.max(MIN_SPREAD, spread);
        anchorX = (gx - MID) / view.zoom + view.centerX;
        anchorY = (gy - MID) / view.zoom + view.centerY;
    }

    /** Zooms by how far the fingers spread and keeps the point under them there; true if it moved. */
    boolean pinch(float gx, float gy, float spread) {
        if (!pinching || !finite(gx, gy, spread)) return false;
        float zoom = startZoom * Math.max(MIN_SPREAD, spread) / startSpread;
        return set(zoom, anchorX - (gx - MID) / clampZoom(zoom), anchorY - (gy - MID) / clampZoom(zoom));
    }

    /** One finger starts dragging the zoomed picture. */
    void panStart(float x, float y) {
        pinching = false;
        panning = view.zoomed();
        startX = x;
        startY = y;
        startCenterX = view.centerX;
        startCenterY = view.centerY;
    }

    boolean pan(float x, float y) {
        if (!panning || !finite(x, y, 1f)) return false;
        return set(view.zoom, startCenterX - (x - startX) / view.zoom, startCenterY - (y - startY) / view.zoom);
    }

    /** The fingers are up; a nearly-1x result snaps to 1x. True if that changed anything. */
    boolean finish() {
        pinching = panning = false;
        if (view.zoom < SNAP && !view.equals(View.NONE)) { view = View.NONE; return true; }
        return false;
    }

    boolean adjust(float x, boolean step) {
        if (!Float.isFinite(x)) return false;
        int tenths = step ? Math.round(view.zoom * 10f) + (x < 208f ? -1 : 1)
                : Math.round(10f + (x-128f)*30f/160f);
        float level = tenths / 10f;
        return set(level, view.centerX, view.centerY);
    }

    static boolean railHit(float x, float y) {
        return x >= 78f && x <= 338f && y >= 207f && y <= 251f;
    }

    /** Display coordinates to the original sensor crop, before counterclockwise rotation. */
    static View source(View v, int turns) {
        if (!v.zoomed()) return v;
        return switch (turns & 3) {
            case 1 -> new View(v.zoom, SCREEN-v.centerY, v.centerX);
            case 2 -> new View(v.zoom, SCREEN-v.centerX, SCREEN-v.centerY);
            case 3 -> new View(v.zoom, v.centerY, SCREEN-v.centerX);
            default -> v;
        };
    }

    /** Row-major affine matrix. Rotate the image around the screen, never the Pod controls. */
    static float[] transform(int width, int height, View view, int turns) {
        float[] a = layer(width, height, source(view, turns));
        float s=a[0], x=a[1], y=a[2];
        return switch (turns & 3) {
            case 1 -> new float[]{0,s,y,-s,0,SCREEN-x,0,0,1};
            case 2 -> new float[]{-s,0,SCREEN-x,0,-s,SCREEN-y,0,0,1};
            case 3 -> new float[]{0,-s,SCREEN-y,s,0,x,0,0,1};
            default -> new float[]{s,0,x,0,s,y,0,0,1};
        };
    }

    private boolean set(float zoom, float centerX, float centerY) {
        View next = clamp(zoom, centerX, centerY);
        if (next.equals(view)) return false;
        view = next;
        return true;
    }

    /** A valid view: 1–4x, the visible area kept inside the unzoomed screen. */
    static View clamp(float zoom, float centerX, float centerY) {
        if (!finite(zoom, centerX, centerY)) return View.NONE;
        float z = clampZoom(zoom), half = MID / z;
        if (z <= 1.001f) return View.NONE;
        return new View(z, Math.max(half, Math.min(SCREEN - half, centerX)),
                Math.max(half, Math.min(SCREEN - half, centerY)));
    }

    private static float clampZoom(float zoom) { return Math.max(1f, Math.min(MAX, zoom)); }

    /**
     * The video layer's scale and position for a {@code width} x {@code height} frame: the
     * unzoomed cover placement ({@link PodCameraHost#placement}) zoomed around the view's centre.
     */
    static float[] layer(int width, int height, View view) {
        float[] base = PodCameraHost.placement(width, height);
        float z = view.zoom;
        return new float[]{base[0] * z, (base[1] - view.centerX) * z + MID, (base[2] - view.centerY) * z + MID};
    }

    /**
     * The part of a {@code width} x {@code height} frame to keep for a photo or video: the frame's
     * own shape, 1/zoom of its size, centred where the screen is looking. {x, y, width, height}.
     */
    static int[] crop(int width, int height, View view) {
        if (width <= 0 || height <= 0 || !view.zoomed()) return new int[]{0, 0, Math.max(0, width), Math.max(0, height)};
        float[] base = PodCameraHost.placement(width, height);
        int w = Math.max(2, Math.min(width, Math.round(width / view.zoom)));
        int h = Math.max(2, Math.min(height, Math.round(height / view.zoom)));
        float cx = (view.centerX - base[1]) / base[0], cy = (view.centerY - base[2]) / base[0];
        int x = Math.max(0, Math.min(width - w, Math.round(cx - w / 2f)));
        int y = Math.max(0, Math.min(height - h, Math.round(cy - h / 2f)));
        return new int[]{x, y, w, h};
    }

    /** "2.5×" for the zoom label. */
    static String label(float zoom) {
        float rounded = Math.round(zoom * 10f) / 10f;
        return (rounded == Math.rint(rounded) ? String.valueOf((int) rounded) : String.valueOf(rounded)) + "×";
    }

    private static boolean finite(float a, float b, float c) {
        return Float.isFinite(a) && Float.isFinite(b) && Float.isFinite(c);
    }
}
