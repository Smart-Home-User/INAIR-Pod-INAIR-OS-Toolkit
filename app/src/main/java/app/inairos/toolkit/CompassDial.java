package app.inairos.toolkit;

/** A magnetic compass rose rotates with its north needle, not the device's forward marker. */
final class CompassDial {
    static final float CENTER_X=208f,CENTER_Y=206f,RADIUS=92f,LABEL_RADIUS=70f;
    private CompassDial() { }
    static double angle(float bearing, float heading) {
        return Math.toRadians(bearing - (Float.isFinite(heading) ? heading : 0f) - 90f);
    }
    static float x(float bearing,float heading,float radius) { return CENTER_X+(float)Math.cos(angle(bearing,heading))*radius; }
    static float y(float bearing,float heading,float radius) { return CENTER_Y+(float)Math.sin(angle(bearing,heading))*radius; }
}
