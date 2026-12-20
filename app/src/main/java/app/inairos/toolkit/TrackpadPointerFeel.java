package app.inairos.toolkit;

/**
 * PC-style pointer movement for one-finger Trackpad pointing. Two things a PC touchpad
 * does that a straight multiplier doesn't:
 *
 * <ul>
 * <li>Start slop: the first {@link #START_SLOP} units of a touch are eaten, so the wobble of a
 *     landing or tapping finger never nudges the cursor and a tap clicks where the cursor is.
 *     Motion past the slop flows on without a jump.</li>
 * <li>Precision: slow finger movement gets a smaller gain ({@link #PRECISE_GAIN}) that rises
 *     smoothly to 1 by {@link #FULL_SPEED}. Above that Android's own mouse curve (1x from 500
 *     to 3x at 3000 counts per second, Android 14 defaults) speeds fast moves up, so the
 *     combined curve runs from fine to far without a step.</li>
 * </ul>
 *
 * Speed is the finger's net travel over the last {@link #SPEED_WINDOW_MS} ms, so sensor noise
 * on a slow or resting finger does not read as speed, and the gain does not depend on the touch
 * report rate or jump between frames. Held drags never come here.
 * Units are Pod touch units (416 across); times are milliseconds. Pure; no Android calls.
 */
final class TrackpadPointerFeel {
    static final float START_SLOP = 3f;
    static final float PRECISE_GAIN = .5f;
    static final float PRECISE_SPEED = 30f, FULL_SPEED = 140f;
    static final long SPEED_WINDOW_MS = 60L;
    private static final long MIN_SPAN_MS = 8L;
    private static final int HISTORY = 16;

    /**
     * Extra acceleration. 0 (default) keeps 746–970's feel; up to {@link #MAX_EXTRA} makes fast swipes go
     * farther: the gain rises above 1 from {@link #FULL_SPEED} to {@code 1 + extra} at {@link #EXTRA_FULL_SPEED}.
     * Slow and medium movement are unchanged. The connected device's (or Android's) own curve still applies on top.
     */
    static final float MAX_EXTRA = 2f, EXTRA_FULL_SPEED = 900f;
    private float extra;
    /** False = no start slop or precision (Slow-speed precision off) while extra acceleration still applies. */
    private boolean precise = true;

    private boolean moving;
    private float heldX, heldY, speed, outX, outY;

    /** The extra acceleration strength (0–2) and whether slow-speed precision (slop and fine gain) applies. */
    void setFeel(float extraStrength, boolean precision) {
        extra = Float.isFinite(extraStrength) ? Math.max(0f, Math.min(MAX_EXTRA, extraStrength)) : 0f;
        precise = precision;
    }

    float extra() { return extra; }
    /** Recent finger positions (summed deltas) for the speed window; reused, never reallocated. */
    private final long[] times = new long[HISTORY];
    private final float[] pathX = new float[HISTORY], pathY = new float[HISTORY];
    private int newest = -1, count;
    private float sumX, sumY;

    /** A new contact: the slop applies again and the speed starts over. */
    void reset() {
        moving = false;
        heldX = heldY = speed = outX = outY = 0f;
        newest = -1; count = 0; sumX = sumY = 0f;
    }

    /** The finger is already moving on purpose (it left an armed hold): no slop. */
    void startMoving() {
        heldX = heldY = 0f;
        moving = true;
    }

    /** Finger motion in; returns false when nothing should move yet. Read {@link #x()}/{@link #y()}. */
    boolean apply(float dx, float dy, long now) {
        track(dx, dy, now);
        if (!precise) {  // Extra acceleration only
            float boost = extraGain(speed, extra);
            outX = dx * boost; outY = dy * boost;
            return outX != 0f || outY != 0f;
        }
        if (!moving) {
            heldX += dx; heldY += dy;
            float held = (float) Math.hypot(heldX, heldY);
            if (held < START_SLOP) { outX = outY = 0f; return false; }
            // Only the part past the slop moves the cursor, so leaving the slop has no jump.
            float keep = (held - START_SLOP) / held;
            dx = heldX * keep; dy = heldY * keep;
            heldX = heldY = 0f;
            moving = true;
        }
        float gain = gain(speed) * extraGain(speed, extra);
        outX = dx * gain; outY = dy * gain;
        return outX != 0f || outY != 0f;
    }

    /** Records the finger position and updates {@link #speed} from the oldest sample in the window. */
    private void track(float dx, float dy, long now) {
        sumX += dx; sumY += dy;
        newest = (newest + 1) % HISTORY;
        times[newest] = now; pathX[newest] = sumX; pathY[newest] = sumY;
        if (count < HISTORY) count++;
        int oldest = newest;
        for (int i = 1; i < count; i++) {
            int index = (newest - i + HISTORY) % HISTORY;
            if (now - times[index] > SPEED_WINDOW_MS) break;
            oldest = index;
        }
        long span = now - times[oldest];
        // Too short a span (first frames, or frames sharing a millisecond) keeps the last speed.
        if (span >= MIN_SPAN_MS) speed = (float) Math.hypot(sumX - pathX[oldest], sumY - pathY[oldest]) * 1000f / span;
    }

    float x() { return outX; }
    float y() { return outY; }

    /** {@link #PRECISE_GAIN} up to {@link #PRECISE_SPEED} units/s, a smooth rise to 1 by {@link #FULL_SPEED}. */
    static float gain(float unitsPerSecond) {
        float t = (unitsPerSecond - PRECISE_SPEED) / (FULL_SPEED - PRECISE_SPEED);
        if (!(t > 0f)) return PRECISE_GAIN;
        if (t >= 1f) return 1f;
        float eased = t * t * (3f - 2f * t);
        return PRECISE_GAIN + (1f - PRECISE_GAIN) * eased;
    }

    /** 1 up to {@link #FULL_SPEED}, a smooth rise to {@code 1 + extra} by {@link #EXTRA_FULL_SPEED}. Pure. */
    static float extraGain(float unitsPerSecond, float extraStrength) {
        if (!(extraStrength > 0f)) return 1f;
        float strength = Math.min(MAX_EXTRA, extraStrength);
        float t = (unitsPerSecond - FULL_SPEED) / (EXTRA_FULL_SPEED - FULL_SPEED);
        if (!(t > 0f)) return 1f;
        if (t >= 1f) return 1f + strength;
        return 1f + strength * t * t * (3f - 2f * t);
    }

    /** The settings label for a strength: "Off" or "Up to 1.5×" (fast swipes). Pure. */
    static String extraLabel(float strength) {
        if (!(strength > .001f)) return "Off";
        return "Up to " + multiplier(1f + Math.min(MAX_EXTRA, strength)) + "×";
    }

    /** "2", "2.25", "1.5": a multiplier without trailing zeros. Pure. */
    static String multiplier(float value) {
        String text = String.format(java.util.Locale.ROOT, "%.2f", value);
        while (text.endsWith("0")) text = text.substring(0, text.length() - 1);
        if (text.endsWith(".")) text = text.substring(0, text.length() - 1);
        return text;
    }
}
