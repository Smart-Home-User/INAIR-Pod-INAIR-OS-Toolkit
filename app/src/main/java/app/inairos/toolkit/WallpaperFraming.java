package app.inairos.toolkit;

/**
 * The Wallpaper page's zoom and position during a pinch or drag (helper, main thread). Pure, unit tested.
 * A pinch zooms around its midpoint (the photo point between the fingers stays between them) and follows the
 * midpoint; a one-finger drag moves a zoomed photo. Every value is clamped by {@link PodWallpaperLayout#clamp}.
 */
final class WallpaperFraming {
    private int fit, width, height;
    private float zoom = 1f, panX, panY;
    private float startZoom, startPanX, startPanY, startMidX, startMidY, startDist, dragX, dragY;

    float zoom() { return zoom; }
    float panX() { return panX; }
    float panY() { return panY; }
    boolean zoomed() { return zoom > 1.01f; }

    /** Adopts a photo/fit and framing (clamped). */
    void set(int fit, int width, int height, float zoom, float panX, float panY) {
        this.fit = PodWallpaperLayout.sanitizeFit(fit);
        this.width = Math.max(0, width);
        this.height = Math.max(0, height);
        apply(zoom, panX, panY);
    }

    void pinchStart(float midX, float midY, float distance) {
        startZoom = zoom; startPanX = panX; startPanY = panY;
        startMidX = midX; startMidY = midY; startDist = Math.max(1f, distance);
    }

    /** True when the framing changed. */
    boolean pinch(float midX, float midY, float distance) {
        if (!Float.isFinite(midX) || !Float.isFinite(midY) || !Float.isFinite(distance) || startDist <= 0f) return false;
        float target = Math.max(PodWallpaperLayout.MIN_ZOOM, Math.min(PodWallpaperLayout.MAX_ZOOM,
                startZoom * Math.max(1f, distance) / startDist));
        float k = target / startZoom;
        // Photo centre C: the point under the start midpoint stays under the current midpoint.
        float cx = midX - (startMidX - (PodWallpaperLayout.CENTER + startPanX)) * k;
        float cy = midY - (startMidY - (PodWallpaperLayout.CENTER + startPanY)) * k;
        return apply(target, cx - PodWallpaperLayout.CENTER, cy - PodWallpaperLayout.CENTER);
    }

    void panStart(float x, float y) { dragX = x; dragY = y; }

    boolean pan(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return false;
        float dx = x - dragX, dy = y - dragY;
        dragX = x; dragY = y;
        return apply(zoom, panX + dx, panY + dy);
    }

    boolean reset() { return apply(1f, 0f, 0f); }

    private boolean apply(float z, float x, float y) {
        float[] c = PodWallpaperLayout.clamp(fit, width, height, z, x, y);
        boolean changed = c[0] != zoom || c[1] != panX || c[2] != panY;
        zoom = c[0]; panX = c[1]; panY = c[2];
        return changed;
    }
}
