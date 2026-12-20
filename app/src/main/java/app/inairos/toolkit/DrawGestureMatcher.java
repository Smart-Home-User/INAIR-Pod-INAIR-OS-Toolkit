package app.inairos.toolkit;

import java.util.List;

/**
 * Matches a drawn stroke against saved gestures. Pure (no Android), so it is unit tested.
 * Strokes are resampled to {@link #POINTS} evenly spaced points, moved to their centre and scaled uniformly to a unit
 * box. Direction and orientation matter (a C drawn the other way, or rotated, is a different gesture). Only gestures
 * with the same finger count are compared.
 *
 * <p>A match must pass four checks, not only the average distance (830 accepted "somewhat like it"): the mean
 * point distance, the worst single point, the number of sharp corners (an L is not a curve, a V is not a U, a triangle
 * is not a circle), the overall bend (clockwise is not counter-clockwise) and how thin the shape is (a straight line
 * is not a shallow arc).
 * Each gesture is also held to how consistent its own recorded drawings were. Strict is the default.
 * <p>Two- and three-finger gestures also keep each finger's own path, compared finger by finger (fingers
 * paired the way that fits best, positions relative to each other kept), so "both draw an L", "one holds while the other
 * draws", pinch in, pinch out and twist are different gestures.
 */
final class DrawGestureMatcher {
    static final int POINTS = 48;
    /** Pod coordinates (0..416): shorter paths are taps or slips, not drawings. */
    static final float MIN_PATH = 40f;
    static final float TAP_PATH = 24f, MULTI_TAP_PATH = 36f;
    static final long TAP_MS = 300L, MULTI_TAP_MS = 450L;
    /**
     * Strictness levels as saved (Draw settings, backups): Strict 0, Normal 1, Loose 2 and 867's Very strict 3. The saved
     * number is not the tightness order; compare levels with {@link #rank} / {@link #TIGHT_TO_LOOSE}.
     */
    static final int STRICT = 0, NORMAL = 1, LOOSE = 2, VERY_STRICT = 3;
    /** The levels from the tightest to the loosest. */
    static final int[] TIGHT_TO_LOOSE = {VERY_STRICT, STRICT, NORMAL, LOOSE};
    /** Per strictness (index = saved level: Strict, Normal, Loose, Very strict): mean point distance, worst point distance
     *  (unit box), corners that may differ, and how much the overall bend may differ (degrees). Normal's bend 60 -> 45 and Loose's 90 -> 60 (a straight line ran a saved shallow arc at
     *  Normal, and at Loose 7 times in 10); Very strict added. */
    static final float[] MEAN = {0.11f, 0.14f, 0.19f, 0.085f};
    static final float[] WORST = {0.32f, 0.40f, 0.50f, 0.25f};
    static final int[] CORNERS = {0, 0, 1, 0};
    static final float[] BEND = {40f, 45f, 60f, 28f};
    /** How thin a shape is (spread across its main direction / along it): a line is near 0, a shallow arc is not.
     *  Allowed difference: THIN_ABS per strictness plus THIN_REL of the thicker one (Normal 0.08 -> 0.07, Loose
     *  0.12 -> 0.10). */
    static final float[] THIN_ABS = {0.06f, 0.07f, 0.10f, 0.045f};
    static final float THIN_REL = 0.15f;
    /**
     * Per strictness (Strict, Normal, Loose, Very strict): each gesture accepts at most this multiple of the spread of
     * its own drawings, and never less than the floor. This limit was 2.0 /
     * 0.07 at all three levels, so for a carefully recorded gesture (its drawings within ~0.055 of each other) it was
     * tighter than every level's MEAN and all three levels had the same distance limit. Strict keeps 2.0 / 0.07.
     */
    static final float[] OWN_SPREAD = {2.0f, 2.6f, 3.4f, 1.5f}, OWN_FLOOR = {0.07f, 0.095f, 0.13f, 0.055f};
    /** The best gesture must beat the next different gesture by this much. */
    static final float MARGIN = 0.035f;
    /** A new gesture this close to an existing one with the same corners is refused (too easy to confuse). */
    static final float TOO_SIMILAR = 0.16f;
    /**
     * How far a recorded drawing may be from the other drawings of the same recording. Matching keeps MEAN per strictness.
     */
    static final float RECORD_MEAN = 0.125f;
    /** Corner detection: light smoothing, a chord of CHORD points each side, a turn above CORNER_DEG degrees. */
    static final int SMOOTH = 1, CHORD = 5;
    static final float CORNER_DEG = 55f;

    private DrawGestureMatcher() { }

    /**
     * Each finger's own path for two- and three-finger gestures ({@code fingerSamples}: sample -> finger ->
     * {@link #FINGER_POINTS} points, all fingers of a drawing normalized together so where they are relative to each
     * other counts). Null for one finger and for gestures recorded before 849 (matched by the midpoint path).
     */
    record Template(long id, int fingers, float[][] samples, float[][][] fingerSamples) {
        Template(long id, int fingers, float[][] samples) { this(id, fingers, samples, null); }
    }

    /** Points per finger path, and how far (unit box) a finger must move to count as moving (else it held). */
    static final int FINGER_POINTS = 32;
    static final float FINGER_STILL = 0.2f;
    /** Corner difference reported when a finger moved in one drawing and held still in the other ("fingers"). */
    static final int FINGER_MISMATCH = 9;

    /** id -1 when nothing passed. The other fields describe the closest gesture (for logs and tests). */
    record Result(long id, float distance, float runnerUp, float worst, int cornerDiff, float bendDiff, String reason) {
        boolean matched() { return id >= 0; }
    }

    /** Corners, bend and thinness of one normalized stroke. */
    record Shape(int corners, float bend, float thin) { }

    static float pathLength(float[] xy) {
        float length = 0f;
        for (int i = 2; i + 1 < xy.length; i += 2) length += (float) Math.hypot(xy[i] - xy[i - 2], xy[i + 1] - xy[i - 1]);
        return length;
    }

    static boolean isTap(float[] xy, long durationMs) { return isTap(xy, durationMs, 1); }

    /** A short still touch with this many fingers (two-finger taps get a little more time and movement). */
    static boolean isTap(float[] xy, long durationMs, int fingers) {
        boolean multi = fingers > 1;
        return xy != null && durationMs >= 0 && durationMs <= (multi ? MULTI_TAP_MS : TAP_MS)
                && pathLength(xy) <= (multi ? MULTI_TAP_PATH : TAP_PATH);
    }

    static boolean isDrawing(float[] xy) {
        return xy != null && xy.length >= 4 && pathLength(xy) >= MIN_PATH;
    }

    /** Evenly spaced points along the path (x,y pairs), or null for a path too short to resample. */
    static float[] resample(float[] xy, int count) {
        if (xy == null || xy.length < 4 || count < 2) return null;
        float total = pathLength(xy);
        if (!(total > 0f)) return null;
        float step = total / (count - 1);
        float[] out = new float[count * 2];
        out[0] = xy[0]; out[1] = xy[1];
        int written = 1;
        float carried = 0f;
        float px = xy[0], py = xy[1];
        for (int i = 2; i + 1 < xy.length && written < count; i += 2) {
            float qx = xy[i], qy = xy[i + 1];
            float segment = (float) Math.hypot(qx - px, qy - py);
            while (segment > 0f && carried + segment >= step && written < count) {
                float t = (step - carried) / segment;
                px = px + t * (qx - px); py = py + t * (qy - py);
                out[written * 2] = px; out[written * 2 + 1] = py;
                written++;
                segment = (float) Math.hypot(qx - px, qy - py);
                carried = 0f;
            }
            carried += segment;
            px = qx; py = qy;
        }
        while (written < count) { // rounding: repeat the last point
            out[written * 2] = xy[xy.length - 2]; out[written * 2 + 1] = xy[xy.length - 1];
            written++;
        }
        return out;
    }

    /** Resampled, centred and uniformly scaled to a unit box; null when the stroke cannot be normalized. */
    static float[] normalize(float[] xy) {
        float[] points = resample(xy, POINTS);
        if (points == null) return null;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        float cx = 0f, cy = 0f;
        for (int i = 0; i < POINTS; i++) {
            float x = points[i * 2], y = points[i * 2 + 1];
            cx += x; cy += y;
            minX = Math.min(minX, x); maxX = Math.max(maxX, x); minY = Math.min(minY, y); maxY = Math.max(maxY, y);
        }
        cx /= POINTS; cy /= POINTS;
        float size = Math.max(maxX - minX, maxY - minY);
        if (!(size > 0f)) return null;
        for (int i = 0; i < POINTS; i++) {
            points[i * 2] = (points[i * 2] - cx) / size;
            points[i * 2 + 1] = (points[i * 2 + 1] - cy) / size;
        }
        return points;
    }

    /** Mean distance between corresponding points of two normalized strokes. */
    static float distance(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) return Float.MAX_VALUE;
        float sum = 0f;
        for (int i = 0; i + 1 < a.length; i += 2) sum += (float) Math.hypot(a[i] - b[i], a[i + 1] - b[i + 1]);
        return sum / (a.length / 2);
    }

    /** Largest distance between corresponding points. */
    static float worst(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) return Float.MAX_VALUE;
        float worst = 0f;
        for (int i = 0; i + 1 < a.length; i += 2) worst = Math.max(worst, (float) Math.hypot(a[i] - b[i], a[i + 1] - b[i + 1]));
        return worst;
    }

    private static double wrap(double angle) {
        while (angle > Math.PI) angle -= 2 * Math.PI;
        while (angle < -Math.PI) angle += 2 * Math.PI;
        return angle;
    }

    /** Sharp corners and signed total bend (degrees; positive = clockwise on screen) of a normalized stroke. */
    static Shape shape(float[] p) {
        if (p == null || p.length != POINTS * 2) return new Shape(0, 0f, 0f);
        float[] q = new float[p.length];
        for (int i = 0; i < POINTS; i++) {
            int a = Math.max(0, i - SMOOTH), b = Math.min(POINTS - 1, i + SMOOTH);
            float sx = 0f, sy = 0f;
            for (int j = a; j <= b; j++) { sx += p[j * 2]; sy += p[j * 2 + 1]; }
            q[i * 2] = sx / (b - a + 1); q[i * 2 + 1] = sy / (b - a + 1);
        }
        double limit = Math.toRadians(CORNER_DEG);
        int corners = 0;
        boolean inCorner = false;
        for (int i = CHORD; i < POINTS - CHORD; i++) {
            double before = Math.atan2(q[i * 2 + 1] - q[(i - CHORD) * 2 + 1], q[i * 2] - q[(i - CHORD) * 2]);
            double after = Math.atan2(q[(i + CHORD) * 2 + 1] - q[i * 2 + 1], q[(i + CHORD) * 2] - q[i * 2]);
            boolean sharp = Math.abs(wrap(after - before)) > limit;
            if (sharp && !inCorner) corners++;
            inCorner = sharp;
        }
        double bend = 0;
        double previous = Double.NaN;
        for (int i = 0; i + CHORD < POINTS; i += CHORD) {
            double heading = Math.atan2(q[(i + CHORD) * 2 + 1] - q[i * 2 + 1], q[(i + CHORD) * 2] - q[i * 2]);
            if (!Double.isNaN(previous)) bend += wrap(heading - previous);
            previous = heading;
        }
        return new Shape(corners, (float) Math.toDegrees(bend), thinness(p));
    }

    /** Square root of the ratio of the two principal spreads of the points (0 = a straight line, 1 = round). */
    static float thinness(float[] p) {
        int n = p.length / 2;
        double mx = 0, my = 0;
        for (int i = 0; i < n; i++) { mx += p[i * 2]; my += p[i * 2 + 1]; }
        mx /= n; my /= n;
        double sxx = 0, syy = 0, sxy = 0;
        for (int i = 0; i < n; i++) {
            double dx = p[i * 2] - mx, dy = p[i * 2 + 1] - my;
            sxx += dx * dx; syy += dy * dy; sxy += dx * dy;
        }
        double trace = sxx + syy, det = sxx * syy - sxy * sxy;
        double root = Math.sqrt(Math.max(0, trace * trace / 4 - det));
        double big = trace / 2 + root, small = Math.max(0, trace / 2 - root);
        return big > 0 ? (float) Math.sqrt(small / big) : 0f;
    }

    static boolean thinClose(float a, float b, int strictness) {
        return Math.abs(a - b) <= THIN_ABS[clampStrictness(strictness)] + THIN_REL * Math.max(a, b);
    }

    /** A saved level (Very strict is 3); a number below them is Strict and above them Loose, as before 867. */
    static int clampStrictness(int strictness) {
        return strictness < STRICT ? STRICT : strictness > VERY_STRICT ? LOOSE : strictness;
    }

    /** A level's place from the tightest (0, Very strict) to the loosest (3, Loose). */
    static int rank(int strictness) {
        int s = clampStrictness(strictness);
        for (int i = 0; i < TIGHT_TO_LOOSE.length; i++) if (TIGHT_TO_LOOSE[i] == s) return i;
        return 1;
    }

    /** The spread of a gesture's own drawings: the largest mean distance between two of them (0 for one). */
    static float ownSpread(Template template) {
        float spread = 0f;
        float[][] s = template.samples();
        if (s == null) return 0f;
        for (int i = 0; i < s.length; i++)
            for (int j = i + 1; j < s.length; j++) spread = Math.max(spread, distance(sample(s[i]), sample(s[j])));
        return spread;
    }

    /** The spread of a gesture's own drawings finger by finger. */
    static float ownFingerSpread(Template template) {
        float spread = 0f;
        float[][][] s = template.fingerSamples();
        if (s == null) return 0f;
        for (int i = 0; i < s.length; i++)
            for (int j = i + 1; j < s.length; j++) {
                Fit pair = fingerPair(s[i], s[j]);
                if (pair != null) spread = Math.max(spread, pair.distance());
            }
        return spread;
    }

    private static float[] sample(float[] value) {
        return value != null && value.length == POINTS * 2 ? value : normalize(value);
    }

    // ---- Each finger's own path -------------------------------------------------------------------------

    /**
     * Raw finger paths (Pod coordinates, one array per finger) resampled to {@link #FINGER_POINTS} points each and
     * normalized together: one box around every finger, centred and scaled to unit size, so the fingers keep their
     * positions and sizes relative to each other. A finger that never moved becomes one repeated point. Null for fewer
     * than two fingers, an empty path, or when all fingers stayed on one spot.
     */
    static float[][] normalizeFingers(float[][] paths) {
        if (paths == null || paths.length < 2) return null;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (float[] path : paths) {
            if (path == null || path.length < 2) return null;
            for (int i = 0; i + 1 < path.length; i += 2) {
                if (!Float.isFinite(path[i]) || !Float.isFinite(path[i + 1])) return null;
                minX = Math.min(minX, path[i]); maxX = Math.max(maxX, path[i]);
                minY = Math.min(minY, path[i + 1]); maxY = Math.max(maxY, path[i + 1]);
            }
        }
        float size = Math.max(maxX - minX, maxY - minY);
        if (!(size > 0f)) return null;
        float cx = (minX + maxX) / 2f, cy = (minY + maxY) / 2f;
        float[][] out = new float[paths.length][];
        for (int f = 0; f < paths.length; f++) {
            float[] path = paths[f];
            float[] points = path.length >= 4 && pathLength(path) > 0f ? resample(path, FINGER_POINTS) : null;
            if (points == null) {
                points = new float[FINGER_POINTS * 2];
                for (int i = 0; i < FINGER_POINTS; i++) { points[i * 2] = path[0]; points[i * 2 + 1] = path[1]; }
            }
            for (int i = 0; i < FINGER_POINTS; i++) {
                points[i * 2] = (points[i * 2] - cx) / size;
                points[i * 2 + 1] = (points[i * 2 + 1] - cy) / size;
            }
            out[f] = points;
        }
        return out;
    }

    /** Orders in which the fingers of two drawings can be paired (which finger came first does not matter). */
    private static int[][] pairings(int fingers) {
        if (fingers == 2) return new int[][]{{0, 1}, {1, 0}};
        if (fingers == 3) return new int[][]{{0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0}};
        int[] same = new int[Math.max(0, fingers)];
        for (int i = 0; i < same.length; i++) same[i] = i;
        return new int[][]{same};
    }

    private static boolean validFingers(float[][] fingers) {
        if (fingers == null || fingers.length < 2) return false;
        for (float[] f : fingers) if (f == null || f.length != FINGER_POINTS * 2) return false;
        return true;
    }

    /**
     * Two normalized finger sets compared finger by finger, with the fingers paired the way that fits best: mean point
     * distance over all fingers, the worst point, and the largest difference in corners, bend and thinness of fingers
     * that moved in both. A finger that moved in one drawing and held still in the other counts as a corner difference
     * (and its distance is large anyway). Null when the sets cannot be compared.
     */
    private static Fit fingerPair(float[][] a, float[][] b) {
        if (!validFingers(a) || !validFingers(b) || a.length != b.length) return null;
        int[] best = null;
        float bestDistance = Float.MAX_VALUE;
        for (int[] order : pairings(a.length)) {
            float sum = 0f;
            for (int f = 0; f < a.length; f++) sum += distance(a[f], b[order[f]]);
            float mean = sum / a.length;
            if (mean < bestDistance) { bestDistance = mean; best = order; }
        }
        float worstPoint = 0f, bend = 0f, thin = 0f, otherThin = 0f, thinGap = -1f;
        int corners = 0;
        for (int f = 0; f < a.length; f++) {
            float[] x = a[f], y = b[best[f]];
            worstPoint = Math.max(worstPoint, worst(x, y));
            boolean movedX = pathLength(x) >= FINGER_STILL, movedY = pathLength(y) >= FINGER_STILL;
            if (movedX != movedY) { corners = Math.max(corners, FINGER_MISMATCH); continue; }
            if (!movedX) continue;
            // Corners, bend and thinness only for fingers that travelled far enough for them to be read reliably.
            if (pathLength(x) >= FINGER_SHAPE_MIN && pathLength(y) >= FINGER_SHAPE_MIN) {
                Shape sx = fingerShape(x), sy = fingerShape(y);
                corners = Math.max(corners, Math.abs(sx.corners() - sy.corners()));
                bend = Math.max(bend, Math.abs(sx.bend() - sy.bend()));
                float gap = Math.abs(sx.thin() - sy.thin());
                if (gap > thinGap) { thinGap = gap; thin = sx.thin(); otherThin = sy.thin(); }
            }
            // Which way the finger went overall (start to end), when it went somewhere: a pinch in is a pinch out
            // drawn backwards, and short straight paths are close enough point by point to need this.
            float nx = x[x.length - 2] - x[0], ny = x[x.length - 1] - x[1];
            float mx = y[y.length - 2] - y[0], my = y[y.length - 1] - y[1];
            if (Math.hypot(nx, ny) >= FINGER_STILL && Math.hypot(mx, my) >= FINGER_STILL)
                bend = Math.max(bend, (float) Math.toDegrees(Math.abs(wrap(Math.atan2(ny, nx) - Math.atan2(my, mx)))));
        }
        return new Fit(bestDistance, worstPoint, corners, bend, thin, otherThin, true);
    }

    /** How many times a finger path is smoothed (5-point average) before its corners and bend are read, and how
     *  far (unit box) a finger must travel for them to be read at all (shorter moves: distance and direction only). */
    static final int FINGER_SMOOTHING = 2;
    static final float FINGER_SHAPE_MIN = 0.45f;

    /**
     * Corners, bend and thinness of one finger's path. A finger often moves only a short way (a pinch), so touch jitter
     * is large next to its length; the path is smoothed more than a whole drawing before corners are counted.
     */
    static Shape fingerShape(float[] finger) {
        float[] p = resample(finger, POINTS);
        if (p == null) return new Shape(0, 0f, 0f);
        for (int round = 0; round < FINGER_SMOOTHING; round++) {
            float[] q = new float[p.length];
            for (int i = 0; i < POINTS; i++) {
                int a = Math.max(0, i - 2), b = Math.min(POINTS - 1, i + 2);
                float sx = 0f, sy = 0f;
                for (int j = a; j <= b; j++) { sx += p[j * 2]; sy += p[j * 2 + 1]; }
                q[i * 2] = sx / (b - a + 1); q[i * 2 + 1] = sy / (b - a + 1);
            }
            p = q;
        }
        return shape(p);
    }

    /** Mean finger-by-finger distance between two normalized finger sets (best pairing), or MAX_VALUE. */
    static float fingerDistance(float[][] a, float[][] b) {
        Fit pair = fingerPair(a, b);
        return pair == null ? Float.MAX_VALUE : pair.distance();
    }

    /** How a normalized stroke compares with one template (its closest sample). {@code fingersUsed} when the
     *  fingers' own paths were compared. */
    private record Fit(float distance, float worst, int cornerDiff, float bendDiff, float thin, float otherThin,
                       boolean fingersUsed) {
        Fit(float distance, float worst, int cornerDiff, float bendDiff, float thin, float otherThin) {
            this(distance, worst, cornerDiff, bendDiff, thin, otherThin, false);
        }
    }

    /** The fingers' own paths when both the drawing and the gesture have them, otherwise the midpoint path. */
    private static Fit fit(float[] normalized, Shape shape, float[][] fingers, Template template) {
        if (fingers != null && template.fingerSamples() != null) {
            Fit best = null;
            for (float[][] candidate : template.fingerSamples()) {
                Fit pair = fingerPair(fingers, candidate);
                if (pair != null && (best == null || pair.distance() < best.distance())) best = pair;
            }
            return best;
        }
        if (normalized == null || shape == null) return null;
        return fit(normalized, shape, template);
    }

    private static Fit fit(float[] normalized, Shape shape, Template template) {
        Fit best = null;
        if (template.samples() != null) for (float[] raw : template.samples()) {
            float[] candidate = sample(raw);
            if (candidate == null) continue;
            float d = distance(normalized, candidate);
            if (best == null || d < best.distance()) {
                Shape other = shape(candidate);
                best = new Fit(d, worst(normalized, candidate), Math.abs(shape.corners() - other.corners()),
                        Math.abs(shape.bend() - other.bend()), shape.thin(), other.thin());
            }
        }
        return best;
    }

    /** Which check failed ("" when all passed). */
    private static String failure(Fit fit, Template template, int strictness) {
        int s = clampStrictness(strictness);
        if (fit == null) return "no-samples";
        float own = ownLimit(fit, template, s);
        if (fit.fingersUsed() && fit.cornerDiff() >= FINGER_MISMATCH) return "fingers";
        if (fit.distance() > MEAN[s]) return "distance";
        if (fit.distance() > own) return "own-spread";
        if (fit.worst() > WORST[s]) return "worst-point";
        if (fit.cornerDiff() > CORNERS[s]) return "corners";
        if (fit.bendDiff() > BEND[s]) return "bend";
        if (!thinClose(fit.thin(), fit.otherThin(), s)) return "thinness";
        return "";
    }

    /** One gesture's scores against each limit (Test gesture screen). {@code failure} "" when all pass. */
    record Evaluation(String failure, float distance, float meanLimit, float ownLimit, float worst, float worstLimit,
                      int cornerDiff, int cornerLimit, float bendDiff, float bendLimit, float thin, float otherThin,
                      boolean thinOk) {
        boolean passed() { return failure.isEmpty(); }
    }

    /** The "like your own drawings" limit for the kind of comparison that was made (at this strictness). */
    private static float ownLimit(Fit fit, Template template, int strictness) {
        int s = clampStrictness(strictness);
        float spread = fit != null && fit.fingersUsed() ? ownFingerSpread(template) : ownSpread(template);
        return Math.max(OWN_FLOOR[s], spread * OWN_SPREAD[s]);
    }

    /** How a drawing compares with one gesture, or null when the drawing or gesture cannot be read. */
    static Evaluation evaluate(float[] stroke, int fingers, Template template, int strictness) {
        return evaluate(stroke, null, fingers, template, strictness);
    }

    /** As above with the fingers' own paths (raw Pod coordinates; null for one finger). */
    static Evaluation evaluate(float[] stroke, float[][] fingerPaths, int fingers, Template template, int strictness) {
        if (template == null || template.fingers() != fingers) return null;
        float[] normalized = normalize(stroke);
        float[][] fingerNormalized = fingersFor(fingerPaths, fingers);
        if (normalized == null && fingerNormalized == null) return null;
        Fit fit = fit(normalized, normalized == null ? null : shape(normalized), fingerNormalized, template);
        if (fit == null) return null;
        int s = clampStrictness(strictness);
        return new Evaluation(failure(fit, template, s), fit.distance(), MEAN[s], ownLimit(fit, template, s), fit.worst(),
                WORST[s], fit.cornerDiff(), CORNERS[s], fit.bendDiff(), BEND[s], fit.thin(), fit.otherThin(),
                thinClose(fit.thin(), fit.otherThin(), s));
    }

    /** Normalized finger paths when there are exactly {@code fingers} of them (2 or more), otherwise null. */
    static float[][] fingersFor(float[][] fingerPaths, int fingers) {
        if (fingers < 2 || fingerPaths == null || fingerPaths.length != fingers) return null;
        return normalizeFingers(fingerPaths);
    }

    /** The matching gesture, or id -1 when nothing passes every check or two gestures are too close to call. */
    static Result match(float[] stroke, int fingers, List<Template> templates, int strictness) {
        return match(stroke, null, fingers, templates, strictness);
    }

    /**
     * As above with the fingers' own paths (raw Pod coordinates, one array per finger; null for one finger). A
     * two- or three-finger drawing is compared finger by finger with gestures recorded with finger paths, and by its
     * midpoint path with older gestures.
     */
    static Result match(float[] stroke, float[][] fingerPaths, int fingers, List<Template> templates, int strictness) {
        float[] normalized = normalize(stroke);
        float[][] fingerNormalized = fingersFor(fingerPaths, fingers);
        if ((normalized == null && fingerNormalized == null) || templates == null)
            return new Result(-1, Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, 0, 0f, "unreadable");
        Shape shape = normalized == null ? null : shape(normalized);
        long bestId = -1;
        Fit bestFit = null;
        String bestFailure = "no-gestures";
        float second = Float.MAX_VALUE;
        for (Template template : templates) {
            if (template == null || template.fingers() != fingers) continue;
            Fit fit = fit(normalized, shape, fingerNormalized, template);
            if (fit == null) continue;
            if (bestFit == null || fit.distance() < bestFit.distance()) {
                if (bestFit != null) second = bestFit.distance();
                bestFit = fit;
                bestId = template.id();
                bestFailure = failure(fit, template, strictness);
            } else if (fit.distance() < second) second = fit.distance();
        }
        if (bestFit == null)
            return new Result(-1, Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, 0, 0f, bestFailure);
        String reason = bestFailure;
        if (reason.isEmpty() && second != Float.MAX_VALUE && second - bestFit.distance() < MARGIN) reason = "too-close-to-call";
        return new Result(reason.isEmpty() ? bestId : -1, bestFit.distance(), second, bestFit.worst(),
                bestFit.cornerDiff(), bestFit.bendDiff(), reason.isEmpty() ? "matched" : reason);
    }

    /** Closest existing gesture to a new set of samples (same fingers), or id -1; used to refuse look-alikes. */
    static Result closest(float[][] samples, int fingers, List<Template> templates, long ignoreId) {
        return closest(samples, null, fingers, templates, ignoreId);
    }

    /** As above with each sample's normalized finger paths ({@code fingerSamples[i]} for {@code samples[i]}). */
    static Result closest(float[][] samples, float[][][] fingerSamples, int fingers, List<Template> templates, long ignoreId) {
        long bestId = -1;
        Fit bestFit = null;
        if (samples != null && templates != null) for (Template template : templates) {
            if (template == null || template.fingers() != fingers || template.id() == ignoreId) continue;
            for (int i = 0; i < samples.length; i++) {
                float[] normalized = sample(samples[i]);
                float[][] fingerSet = fingerSamples != null && i < fingerSamples.length && validFingers(fingerSamples[i])
                        ? fingerSamples[i] : null;
                if (normalized == null && fingerSet == null) continue;
                Fit fit = fit(normalized, normalized == null ? null : shape(normalized), fingerSet, template);
                if (fit != null && (bestFit == null || fit.distance() < bestFit.distance())) { bestFit = fit; bestId = template.id(); }
            }
        }
        return bestFit == null ? new Result(-1, Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, 0, 0f, "none")
                : new Result(bestId, bestFit.distance(), Float.MAX_VALUE, bestFit.worst(), bestFit.cornerDiff(),
                        bestFit.bendDiff(), "closest");
    }

    /** True when the new samples would be confused with that existing gesture. */
    static boolean tooSimilar(Result closest) {
        return closest != null && closest.id() >= 0 && closest.distance() < TOO_SIMILAR && closest.cornerDiff() == 0;
    }

    /** The recorded drawings agree with each other under the Strict checks. */
    static boolean consistent(float[][] samples) {
        return inconsistency(samples).isEmpty();
    }

    /**
     * "" when the recorded drawings agree under the Strict checks, otherwise the first failing check and its
     * numbers ("distance 0.142>0.110 1-2", "corners 1/0 1-2", ...; drawings counted from 1). Logged by the recorder.
     */
    static String inconsistency(float[][] samples) {
        if (samples == null || samples.length < 2) return "too-few";
        float[][] normalized = new float[samples.length][];
        Shape[] shapes = new Shape[samples.length];
        for (int i = 0; i < samples.length; i++) {
            normalized[i] = sample(samples[i]);
            if (normalized[i] == null) return "unreadable " + (i + 1);
            shapes[i] = shape(normalized[i]);
        }
        for (int i = 0; i < normalized.length; i++)
            for (int j = i + 1; j < normalized.length; j++) {
                String pair = " " + (i + 1) + "-" + (j + 1);
                float d = distance(normalized[i], normalized[j]), w = worst(normalized[i], normalized[j]);
                float bend = Math.abs(shapes[i].bend() - shapes[j].bend());
                if (d > RECORD_MEAN) return String.format(java.util.Locale.US, "distance %.3f>%.3f%s", d, RECORD_MEAN, pair);
                if (w > WORST[STRICT]) return String.format(java.util.Locale.US, "worst %.3f>%.3f%s", w, WORST[STRICT], pair);
                if (shapes[i].corners() != shapes[j].corners())
                    return "corners " + shapes[i].corners() + "/" + shapes[j].corners() + pair;
                if (bend > BEND[STRICT]) return String.format(java.util.Locale.US, "bend %.0f>%.0f%s", bend, BEND[STRICT], pair);
                if (!thinClose(shapes[i].thin(), shapes[j].thin(), STRICT))
                    return String.format(java.util.Locale.US, "thinness %.2f/%.2f%s", shapes[i].thin(), shapes[j].thin(), pair);
            }
        return "";
    }

    /**
     * "" when the recorded drawings agree finger by finger under the Strict checks, otherwise the first failing
     * check ("fingers 1-2" when a finger moved in one drawing and held still in another, then distance, worst, corners,
     * bend, thinness as {@link #inconsistency}). {@code fingerSamples}: one normalized finger set per drawing.
     */
    static String fingerInconsistency(float[][][] fingerSamples) {
        if (fingerSamples == null || fingerSamples.length < 2) return "too-few";
        for (int i = 0; i < fingerSamples.length; i++)
            if (!validFingers(fingerSamples[i])) return "unreadable " + (i + 1);
        for (int i = 0; i < fingerSamples.length; i++)
            for (int j = i + 1; j < fingerSamples.length; j++) {
                String pair = " " + (i + 1) + "-" + (j + 1);
                Fit fit = fingerPair(fingerSamples[i], fingerSamples[j]);
                if (fit == null) return "unreadable" + pair;
                if (fit.cornerDiff() >= FINGER_MISMATCH) return "fingers" + pair;
                if (fit.distance() > RECORD_MEAN)
                    return String.format(java.util.Locale.US, "distance %.3f>%.3f%s", fit.distance(), RECORD_MEAN, pair);
                if (fit.worst() > WORST[STRICT])
                    return String.format(java.util.Locale.US, "worst %.3f>%.3f%s", fit.worst(), WORST[STRICT], pair);
                if (fit.cornerDiff() > CORNERS[STRICT]) return "corners " + fit.cornerDiff() + pair;
                if (fit.bendDiff() > BEND[STRICT])
                    return String.format(java.util.Locale.US, "bend %.0f>%.0f%s", fit.bendDiff(), BEND[STRICT], pair);
                if (!thinClose(fit.thin(), fit.otherThin(), STRICT))
                    return String.format(java.util.Locale.US, "thinness %.2f/%.2f%s", fit.thin(), fit.otherThin(), pair);
            }
        return "";
    }

    /**
     * The recorder's set after a second refused drawing in a row: if the two refused drawings agree with each other
     * the earlier set was the odd one out, so they become the new set (2 of 3); otherwise start again from the newest.
     */
    static float[][] afterRefusals(float[] previousRefused, float[] refused) {
        if (previousRefused != null && refused != null && consistent(new float[][]{previousRefused, refused}))
            return new float[][]{previousRefused, refused};
        return refused == null ? new float[0][] : new float[][]{refused};
    }

    static String strictnessName(int strictness) {
        int s = clampStrictness(strictness);
        return s == STRICT ? "Strict" : s == NORMAL ? "Normal" : s == LOOSE ? "Loose" : "Very strict";
    }

    /**
     * Test gestures' line for one drawing at every strictness, Loose to Strict: "Would match: Loose ✓ ·
     * Normal ✓ · Strict ✗ (yours: Strict)". A level that matches a different gesture than {@code target} names it
     * ("Loose ✓ “Circle”"). When yours refuses the target but a looser level accepts it, the strictest such level is
     * named with "change it in Matching" (the test itself never changes the setting). 865 replaced this line with the
     * checklist below; kept for the three original levels only (Strict, Normal, Loose).
     *
     * @param matchedIds per strictness level (index STRICT, NORMAL, LOOSE): the matched gesture's id, or -1
     * @param target     the gesture the card is about (the matched or closest one), or -1
     * @param names      a gesture's name by id
     */
    static String levelsLine(long[] matchedIds, int yours, long target, java.util.function.LongFunction<String> names) {
        int mine = clampStrictness(yours);
        StringBuilder line = new StringBuilder("Would match:");
        String accepts = null;
        for (int level = LOOSE; level >= STRICT; level--) {
            long id = matchedIds[level];
            String mark = id < 0 ? "✗" : (target < 0 || id == target) ? "✓" : "✓ “" + names.apply(id) + "”";
            line.append(level == LOOSE ? " " : " · ").append(strictnessName(level)).append(' ').append(mark);
            if (level > mine && target >= 0 && id == target && matchedIds[mine] != target) accepts = strictnessName(level);
        }
        line.append(" (yours: ").append(strictnessName(mine)).append(')');
        if (accepts != null) line.append("\n").append(accepts).append(" would accept this drawing: change it in Matching.");
        return line.toString();
    }

    // ---- Test gestures' levels as a checklist (one row per level, yours tagged) --------------------------
    /** A level's row: it matches the gesture the card is about, matches a different one, or matches nothing. */
    static final int LEVEL_MATCH = 0, LEVEL_OTHER = 1, LEVEL_NONE = 2;

    /** The row's state at {@code level} (arguments as in {@link #levelsLine}). */
    static int levelState(long[] matchedIds, int level, long target) {
        long id = matchedIds[clampStrictness(level)];
        return id < 0 ? LEVEL_NONE : (target < 0 || id == target) ? LEVEL_MATCH : LEVEL_OTHER;
    }

    /** The row's words: "Matches “Circle”", "Matches “Zigzag” instead" or "No match". */
    static String levelDetail(long[] matchedIds, int level, long target, java.util.function.LongFunction<String> names) {
        long id = matchedIds[clampStrictness(level)];
        if (id < 0) return "No match";
        String name = "Matches “" + names.apply(id) + "”";
        return target < 0 || id == target ? name : name + " instead";
    }

    /**
     * Under the checklist when yours refuses the target but a looser level accepts it: the strictest such level, and
     * where Strictness is set (Draw settings, the gear at the top of the page). Null otherwise.
     */
    static String acceptsHint(long[] matchedIds, int yours, long target) {
        int mine = clampStrictness(yours);
        if (target < 0 || matchedIds[mine] == target) return null;
        // The looser levels in tightness order (saved numbers aren't that order since Very strict).
        for (int r = rank(mine) + 1; r < TIGHT_TO_LOOSE.length; r++) {
            int level = TIGHT_TO_LOOSE[r];
            if (level < matchedIds.length && matchedIds[level] == target) {
                return strictnessName(level) + " would accept this drawing. Strictness is in Draw settings (the gear).";
            }
        }
        return null;
    }
}
