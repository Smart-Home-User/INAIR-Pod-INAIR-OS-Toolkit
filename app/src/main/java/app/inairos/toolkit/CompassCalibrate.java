package app.inairos.toolkit;

/**
 * The compass page's Calibrate button, so people notice the calibration guide (it used to be a grey
 * "Tap compass for calibration guide" line). It is fixed in the lower-right corner between the dial and the round
 * screen edge and never turns with the dial: that corner stays clear of the heading, status and Strength text in all
 * four turns, the close X (320,54), the north dropdown and the page footer (touches below y 350 change pages).
 * Pure: shared by the app's Pod renderer and the helper's touch handling. Tapping the dial still opens the guide.
 */
final class CompassCalibrate {
    private CompassCalibrate() { }

    /** Figure-8 icon centre; the label's baseline sits under it. */
    static final float ICON_X = 332f, ICON_Y = 311f, ICON_HALF_WIDTH = 12f;
    static final float LABEL_Y = 333f, LABEL_SIZE = 11f;
    static final String LABEL = "Calibrate";
    /** Drawn area (icon, attention dot and label): the rendering test keeps everything else out of it. */
    static final float LEFT = 306f, TOP = 302f, RIGHT = 358f, BOTTOM = 336f;
    /** Touch area: a circle around the icon and label, ending above the footer strip. */
    static final float HIT_X = 332f, HIT_Y = 320f, HIT_RADIUS = 26f, FOOTER_TOP = 350f;

    static boolean hit(float x, float y) {
        return y <= FOOTER_TOP && Math.hypot(x - HIT_X, y - HIT_Y) < HIT_RADIUS;
    }

    /** Amber with a dot when Android rates the magnetic reading Low (1) or Unreliable (0); cyan otherwise. */
    static boolean needsAttention(int accuracy) {
        return accuracy == 0 || accuracy == 1;
    }
}
