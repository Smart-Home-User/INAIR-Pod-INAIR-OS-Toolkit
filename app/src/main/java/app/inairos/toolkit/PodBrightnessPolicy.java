package app.inairos.toolkit;

/** Validation and conversion for the fixed Pod display's reported brightness range. */
public final class PodBrightnessPolicy {
    /** Toolkit's explicit reset target, independent of the firmware's factory setting. */
    public static final int RESET_PERCENT = 40;
    public static final long LIVE_INTERVAL_MS = 80L;
    public static final int OK = 0;
    public static final int UNSUPPORTED = 1;
    public static final int UNAVAILABLE = 2;
    public static final int DENIED = 3;
    public static final int UNCONFIRMED = 4;
    public static final int INVALID = 5;

    private PodBrightnessPolicy() {}

    public static boolean validPercent(int percent) {
        return percent >= 0 && percent <= 100;
    }

    public static boolean validRange(float minimum, float maximum) {
        return Float.isFinite(minimum) && Float.isFinite(maximum)
                && minimum >= 0f && minimum < maximum && maximum <= 1f;
    }

    public static boolean validReading(int displayId, float brightness,
            float minimum, float maximum) {
        return displayId == 0 && validRange(minimum, maximum)
                && Float.isFinite(brightness) && brightness >= minimum
                && brightness <= maximum;
    }

    public static float brightnessForPercent(int percent, float minimum, float maximum) {
        if (!validPercent(percent) || !validRange(minimum, maximum)) {
            throw new IllegalArgumentException("Invalid brightness range or percentage");
        }
        return (float) (minimum + ((double) maximum - minimum) * percent / 100d);
    }

    public static int percentForBrightness(float brightness, float minimum, float maximum) {
        if (!validReading(0, brightness, minimum, maximum)) return -1;
        return (int) Math.round(((double) brightness - minimum)
                / ((double) maximum - minimum) * 100d);
    }

    public static boolean confirms(float observed, float target, float minimum, float maximum) {
        if (!validReading(0, observed, minimum, maximum)
                || !validReading(0, target, minimum, maximum)) return false;
        // Allow half a percentage point of the actual range for hardware quantization.
        double tolerance = ((double) maximum - minimum) * 0.005d;
        return Math.abs((double) observed - target) <= tolerance;
    }
}
