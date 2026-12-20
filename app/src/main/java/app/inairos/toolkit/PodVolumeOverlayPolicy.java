package app.inairos.toolkit;

/**
 * INAIR's own Pod screen (widgets closed) changes the media volume with the volume buttons but shows
 * nothing. Toolkit then shows the Pod Media Volume dial's ring along the screen edge (same track, cyan fill, rounded
 * ends and thumb, gap at the bottom) and the percentage under INAIR's cast button, live while the volume changes, and
 * hides it shortly after the last change. Display only: it never takes touches, so INAIR's screen keeps working.
 * Pure: geometry, text and when to show.
 */
final class PodVolumeOverlayPolicy {
    private PodVolumeOverlayPolicy() { }

    /** Android's media stream (AudioManager.STREAM_MUSIC). */
    static final int STREAM_MUSIC = 3;
    /** Hidden this long after the last change. */
    static final long HIDE_MS = 1_500L;
    /** A forwarded volume key: read the new level a moment later (also shows the ring at 0% / 100%). */
    static final long KEY_READ_DELAY_MS = 70L;

    // Ring along the 416 px round screen, the Pod Media Volume dial's shape and stroke.
    // 196 put the thumb's outer edge at 206 of the 208 px circle and the Pod clipped it; 184 keeps ~13 px clear.
    static final float CENTER = 208f, RING_RADIUS = 184f, RING_STROKE = 7f;
    static final float START = PodVolumeArc.START, SWEEP = PodVolumeArc.SWEEP;
    static final float THUMB_OUTER = 10f, THUMB_INNER = 7f;
    // Percentage under INAIR's cast button (pill about y 272..352 on the default screen), on a dark plate.
    static final float LABEL_BASELINE = 385f, LABEL_SIZE = 24f, MUTED_SIZE = 18f;
    static final float PLATE_TOP = 362f, PLATE_BOTTOM = 394f, PLATE_PAD = 14f, PLATE_RADIUS = 16f;

    /** 0..100, or -1 when Android gives no usable level. */
    static int percent(int level, int max) {
        if (max <= 0 || level < 0) return -1;
        return Math.round(100f * Math.min(level, max) / max);
    }

    static String label(int percent, boolean muted) {
        if (percent < 0) return "—";
        return muted ? "Muted" : percent + "%";
    }

    /** Ring angle (degrees, Android arc convention) of the thumb for a percentage. */
    static float thumbAngle(int percent) {
        return START + SWEEP * Math.max(0, Math.min(100, percent)) / 100f;
    }

    static float thumbX(int percent) {
        return CENTER + (float) (RING_RADIUS * Math.cos(Math.toRadians(thumbAngle(percent))));
    }

    static float thumbY(int percent) {
        return CENTER + (float) (RING_RADIUS * Math.sin(Math.toRadians(thumbAngle(percent))));
    }

    /**
     * Only on INAIR's own Pod screen: the setting on, Toolkit's controller running, widgets closed (they have the Pod
     * Media Volume page), no glasses/external display, no native Power menu, no screenshot countdown or notice, and
     * the Pod screen awake.
     */
    static boolean show(boolean enabled, boolean running, boolean widgetsOpen, boolean externalDisplay,
            boolean powerMenu, boolean screenshotFeedback, boolean awake) {
        return enabled && running && !widgetsOpen && !externalDisplay && !powerMenu && !screenshotFeedback && awake;
    }

    static boolean musicStream(int streamType) {
        return streamType == STREAM_MUSIC;
    }
}
