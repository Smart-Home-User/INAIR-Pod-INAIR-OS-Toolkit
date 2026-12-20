package app.inairos.toolkit;

/** Toolkit-owned validity policy; no display rotation is applied to the Pod's axes. */
final class CompassReadings {
    static final long MAX_AGE_NS = 2_000_000_000L;
    // A field that moves this far from its settled level suggests nearby metal or a
    // magnet even when it stays inside the normal Earth range.
    static final float SHIFT_UT = 10f, SETTLE_UT = 3f;
    static final long SHIFT_CONFIRM_NS = 500_000_000L, SETTLE_NS = 10_000_000_000L;
    private long headingAt;
    private long fieldAt;
    private float heading = Float.NaN;
    private float fieldStrength = Float.NaN;
    private int accuracy = -1;
    private float referenceField = Float.NaN, settleField = Float.NaN;
    private long shiftSince, settleSince;
    private boolean shifted;

    void reset() {
        headingAt = fieldAt = 0L;
        heading = Float.NaN;
        fieldStrength = Float.NaN;
        accuracy = -1;
        referenceField = settleField = Float.NaN;
        shiftSince = settleSince = 0L;
        shifted = false;
    }

    void heading(float degrees, long timestamp) {
        if (!Float.isFinite(degrees) || timestamp <= 0 || timestamp <= headingAt) return;
        float normalized = (degrees % 360f + 360f) % 360f;
        if (!fresh(headingAt, timestamp)) heading = normalized;
        else {
            float delta = ((normalized - heading + 540f) % 360f) - 180f;
            heading = (heading + delta * .48f + 360f) % 360f;
        }
        headingAt = timestamp;
    }

    void field(float x, float y, float z, int report, long timestamp) {
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)
                || (x == 0f && y == 0f && z == 0f)
                || timestamp <= 0 || timestamp <= fieldAt) return;
        double magnitude = Math.sqrt((double) x * x + (double) y * y + (double) z * z);
        if (!Double.isFinite(magnitude) || magnitude <= 0 || magnitude > Float.MAX_VALUE) return;
        trackShift((float) magnitude, timestamp, fieldAt == 0 || timestamp - fieldAt > MAX_AGE_NS);
        fieldAt = timestamp;
        fieldStrength = (float) magnitude;
        accuracy = report;
    }

    /**
     * Compares each sample with the settled field. A jump of SHIFT_UT that lasts
     * SHIFT_CONFIRM_NS is flagged; the flag clears when the field returns, or after it
     * holds a new level for SETTLE_NS (the Pod was moved somewhere else).
     */
    private void trackShift(float magnitude, long timestamp, boolean gap) {
        if (gap || !Float.isFinite(referenceField)) {
            referenceField = magnitude;
            shifted = false;
            shiftSince = settleSince = 0L;
            settleField = Float.NaN;
            return;
        }
        if (Math.abs(magnitude - referenceField) <= SHIFT_UT) {
            shiftSince = 0L;
            if (shifted) { shifted = false; settleField = Float.NaN; }
            // Follow slow drift, so turning the Pod (small calibration ripples) never adds up.
            referenceField += (magnitude - referenceField) * .02f;
            return;
        }
        if (shiftSince == 0L) shiftSince = timestamp;
        if (!shifted && timestamp - shiftSince >= SHIFT_CONFIRM_NS) {
            shifted = true;
            settleField = magnitude;
            settleSince = timestamp;
        }
        if (!shifted) return;
        if (Math.abs(magnitude - settleField) > SETTLE_UT) {
            settleField = magnitude;
            settleSince = timestamp;
        } else if (timestamp - settleSince >= SETTLE_NS) {
            referenceField = settleField;
            shifted = false;
            shiftSince = 0L;
            settleField = Float.NaN;
        }
    }

    static boolean fresh(long sample, long now) {
        return sample > 0 && now >= sample && now - sample <= MAX_AGE_NS;
    }

    Reading snapshot(long now, boolean headingAvailable, boolean fieldAvailable) {
        float measuredField = fieldAvailable && fresh(fieldAt, now) ? fieldStrength : Float.NaN;
        if (!headingAvailable || !fieldAvailable)
            return new Reading(Float.NaN, "Compass sensor unavailable", -1, measuredField);
        if (headingAt == 0 || fieldAt == 0)
            return new Reading(Float.NaN, "Waiting for sensor readings", -1, measuredField);
        if (!fresh(headingAt, now) || !fresh(fieldAt, now))
            return new Reading(Float.NaN, "Sensor readings are stale", -1, measuredField);
        return new Reading(heading, "Magnetic accuracy: " + accuracyName(accuracy), accuracy, measuredField, shifted);
    }

    static String accuracyName(int report) {
        return switch (report) {
            case 3 -> "High";
            case 2 -> "Medium";
            case 1 -> "Low";
            case 0 -> "Unreliable";
            default -> "Unknown";
        };
    }

    record Reading(float heading, String status, int accuracy, float fieldStrength, boolean fieldShift) {
        Reading(float heading, String status, int accuracy) { this(heading, status, accuracy, Float.NaN, false); }
        Reading(float heading, String status, int accuracy, float fieldStrength) {
            this(heading, status, accuracy, fieldStrength, false);
        }
        String strengthValue() {
            if (!Float.isFinite(fieldStrength) || fieldStrength <= 0f) return "— µT";
            return String.format(java.util.Locale.US, fieldStrength < 10_000f ? "%.1f µT" : "%.2g µT", fieldStrength);
        }
        boolean possibleInterference() {
            return Float.isFinite(heading) && Float.isFinite(fieldStrength) && fieldStrength > 0
                    && (fieldShift || fieldStrength < 20f || fieldStrength > 80f);
        }
    }
}
