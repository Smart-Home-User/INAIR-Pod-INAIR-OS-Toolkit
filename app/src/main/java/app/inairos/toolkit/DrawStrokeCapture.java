package app.inairos.toolkit;

/**
 * Draw mode stroke capture in the helper. Pure (no Android), unit tested.
 * One stroke runs from the first finger down to the last finger up. Its path follows the centre of the fingers on the
 * Pod (0..416); when fingers are added or lifted mid-stroke the path is shifted so it stays continuous. The finger
 * count is the most fingers down at once. Two fingers held still for {@link #HOLD_MS} before drawing make a
 * hold, which shows the gesture sheet instead of drawing. Chords, volume keys and similar suppress the whole stroke.
 *
 * <p>A short still touch reports its finger count (one- and two-finger taps drive the recorder), the path so far
 * can be read while drawing (live preview), and a stroke that is not reported gives its reason (for the log).
 * A drawing that ends with the fingers held still for {@link #END_HOLD_MS} is "held at the end" (reported once
 * while still down, for the vibration, and as a flag on the stroke; The slide that could follow is retired). The
 * live preview reads only the points added since the last read ({@link #pointsFrom}), per stroke id.
 * A two- or three-finger drawing keeps only the part drawn while all its fingers were down: a finger that
 * lands or lifts a moment before the others no longer adds a one-finger lead-in or tail (which made each try a different
 * shape). Taps, one-finger drawings, and a multi-finger drawing whose all-down part is too short keep the whole path.
 * Each finger is also tracked by its touch id (up to {@link #MAX_FINGERS}); a multi-finger drawing reports
 * each finger's own path over the time all of them were down (a finger that held still is one point). A pinch or twist,
 * whose midpoint hardly moves, counts as a drawing when a finger travelled far enough, and is never a tap.
 */
final class DrawStrokeCapture {
    static final int MAX_POINTS = 512;
    static final long MAX_STROKE_MS = 6000L;
    static final long HOLD_MS = 2000L;
    /** Movement allowed while a hold is pending (Pod coordinates). */
    static final float HOLD_SLOP = 14f;
    /** Points closer than this to the previous one are skipped. */
    static final float MIN_STEP = 1.5f;
    /** Holding still this long at the end of a drawing (within END_HOLD_SLOP) counts as a hold at the end. */
    static final long END_HOLD_MS = 500L;
    static final float END_HOLD_SLOP = 10f;
    static final int FLAG_HELD_AT_END = 1;
    static final int FLAG_RECORDER_ONLY = 4;

    interface Sink {
        /** {@code tapFingers}: 0 for a drawing, otherwise the finger count of a short still tap. {@code flags}:
         *  FLAG_HELD_AT_END. */
        void stroke(float[] xy, int fingers, long durationMs, int tapFingers, int flags);
        void hold(boolean holding);
        /** A finished touch that was not reported (fixed reason words only). */
        default void dropped(String reason) { }
        /** The drawing so far, held still at its end (fingers still down). */
        default void endHold(float[] xy, int fingers) { }
        /**
         * A multi-finger drawing's timing (for the log; no coordinates): points before and after the part with all
         * fingers down, how long after the first touch all were down, how long before the end the first one lifted, and
         * whether only that part was kept.
         */
        default void fingerTiming(int fingers, int headPoints, int tailPoints, long allDownAfterMs, long liftedBeforeEndMs,
                boolean trimmed) { }
        /** As {@link #stroke(float[], int, long, int, int)} with each finger's own path (null for one finger or a
         *  tap). Sinks that only need the midpoint path keep implementing the shorter method. */
        default void stroke(float[] xy, int fingers, long durationMs, int tapFingers, int flags, float[][] fingerPaths) {
            stroke(xy, fingers, durationMs, tapFingers, flags);
        }
    }

    /** Fingers tracked one by one, and points kept per finger. */
    static final int MAX_FINGERS = 3, MAX_FINGER_POINTS = MAX_POINTS;
    /** Without touch ids, a contact continues the nearest finger within this distance (Pod coordinates). */
    static final double NEAREST_SLOP = 80d;
    private final float[][] fingerBuffer = new float[MAX_FINGERS][MAX_FINGER_POINTS * 2];
    private final long[][] fingerTimes = new long[MAX_FINGERS][MAX_FINGER_POINTS];
    private final int[] fingerPointCount = new int[MAX_FINGERS];
    private final int[] fingerIds = new int[MAX_FINGERS];
    private final long[] fingerUpAt = new long[MAX_FINGERS];
    private int fingerSlots;
    // Keep the stillness anchor with the touch id, even if the device reorders its contacts.
    private final float[] stillX = new float[MAX_FINGERS], stillY = new float[MAX_FINGERS];

    private final float[] buffer = new float[MAX_POINTS * 2];
    /** Fingers down and time when each point was added. */
    private final byte[] counts = new byte[MAX_POINTS];
    private final long[] times = new long[MAX_POINTS];
    private int points;
    private int fingers;
    private int lastCount;
    private long downAt;
    private boolean down;
    private boolean suppressed;
    private String suppressedBy = "";
    private boolean holding;
    private long sheetDownAt;
    private boolean sheetCancelled;
    private boolean moved;
    private float anchorX, anchorY;
    private float offsetX, offsetY;
    private int strokeId;
    // Hold at the end
    private float endX, endY, lastX, lastY;
    private long endAt;
    private boolean heldAtEnd;

    boolean active() { return down; }
    boolean previewHeld() { return down && heldAtEnd && !holding && !suppressed && allContactsDown(); }
    long startedAt() { return downAt; }

    // Freeze the same all-fingers segment used on release, without emitting any stroke event.
    float[] previewPath() {
        float[] path = snapshot();
        if (fingers < 2) return path;
        // Like finish(), keep a two-point midpoint even for a perfectly centered pinch or twist.
        if (path == null && points == 1 && previewHeld())
            return new float[]{buffer[0], buffer[1], buffer[0], buffer[1]};
        return path != null && DrawGestureMatcher.isDrawing(path) ? allFingersPart(path, 0L, null) : path;
    }
    boolean holding() { return holding; }
    int fingers() { return fingers; }
    int strokeId() { return strokeId; }
    boolean heldAtEnd() { return heldAtEnd; }

    /** Both original contacts must stay put. A stationary midpoint alone could be a pinch. */
    boolean holdPending() {
        return down && !sheetCancelled && !holding && !suppressed
                && fingers == 2 && allContactsDown() && sheetDownAt >= 0L;
    }

    /** The original continuous path for recognition and end holds requires at least two points. */
    float[] snapshot() { return points < 2 ? null : copyPointsFrom(0); }

    /** The live midpoint track, including its first anchor when the fingers move in opposite directions. */
    float[] pointsFrom(int start) {
        float[] live = copyPointsFrom(start);
        if (live != null && fingers > 1) {
            // Changing contact count offsets the midpoint to keep it continuous. Only its display copy
            // needs to fit the bridge's Pod-coordinate envelope. The individual contacts are sent separately.
            for (int i = 0; i < live.length; i++) {
                if (Float.isFinite(live[i])) live[i] = Math.max(-64f, Math.min(480f, live[i]));
            }
        }
        return live;
    }

    private float[] copyPointsFrom(int start) {
        if (!down || holding || suppressed || start < 0 || start >= points) return null;
        float[] copy = new float[(points - start) * 2];
        System.arraycopy(buffer, start * 2, copy, 0, copy.length);
        return copy;
    }

    /** Number of points in the current path (changes when the live preview should be refreshed). */
    int pointCount() { return down ? points : 0; }

    /** Fingers tracked so far in this drawing (live preview), 0 when not drawing. */
    int fingerSlots() { return down && !holding && !suppressed ? fingerSlots : 0; }

    /** Points of tracked finger {@code slot} so far. */
    int fingerPointCount(int slot) { return slot >= 0 && slot < fingerSlots() ? fingerPointCount[slot] : 0; }

    /** Points of tracked finger {@code slot} added since {@code start} while drawing, otherwise null. */
    float[] fingerPointsFrom(int slot, int start) {
        int count = fingerPointCount(slot);
        if (start < 0 || start >= count) return null;
        float[] copy = new float[(count - start) * 2];
        System.arraycopy(fingerBuffer[slot], start * 2, copy, 0, copy.length);
        return copy;
    }

    private boolean trackFingers(int count, int[] ids, float[] xs, float[] ys, long time) {
        int used = Math.min(count, Math.min(xs.length, ys.length));
        int seen = 0;
        boolean shifted = false;
        for (int i = 0; i < used; i++) {
            int id = ids != null && i < ids.length ? ids[i] : i;
            int slot = -1;
            if (ids == null) {
                // No touch ids: the nearest finger still down (a lifted finger's neighbour moves up in the arrays).
                double nearest = NEAREST_SLOP;
                for (int s = 0; s < fingerSlots; s++) {
                    if (fingerUpAt[s] != Long.MAX_VALUE || (seen & (1 << s)) != 0 || fingerPointCount[s] == 0) continue;
                    int n = fingerPointCount[s] - 1;
                    double d = Math.hypot(xs[i] - fingerBuffer[s][n * 2], ys[i] - fingerBuffer[s][n * 2 + 1]);
                    if (d < nearest) { nearest = d; slot = s; }
                }
                if (slot >= 0) id = fingerIds[slot];
                else id = Integer.MIN_VALUE + fingerSlots; // a new finger
            } else for (int s = 0; s < fingerSlots; s++) if (fingerIds[s] == id && fingerUpAt[s] == Long.MAX_VALUE) { slot = s; break; }
            if (slot < 0) {
                if (fingerSlots >= MAX_FINGERS) continue;
                slot = fingerSlots++;
                fingerIds[slot] = id;
                fingerPointCount[slot] = 0;
                fingerUpAt[slot] = Long.MAX_VALUE;
                stillX[slot] = xs[i];
                stillY[slot] = ys[i];
                if (used > 1) shifted = true;
            } else if (used > 1 && Math.hypot(xs[i] - stillX[slot], ys[i] - stillY[slot]) > END_HOLD_SLOP) {
                stillX[slot] = xs[i];
                stillY[slot] = ys[i];
                shifted = true;
            }
            if (!sheetCancelled && fingerPointCount[slot] > 0
                    && Math.hypot(xs[i] - fingerBuffer[slot][0], ys[i] - fingerBuffer[slot][1]) > END_HOLD_SLOP)
                sheetCancelled = true;
            seen |= 1 << slot;
            addFinger(slot, xs[i], ys[i], time);
        }
        for (int s = 0; s < fingerSlots; s++) if ((seen & (1 << s)) == 0 && fingerUpAt[s] == Long.MAX_VALUE) fingerUpAt[s] = time;
        return shifted;
    }

    // A staggered lift can finish an already held gesture, but cannot start a new preview.
    private boolean allContactsDown() {
        if (fingers == 1) return true;
        if (lastCount != fingers || fingerSlots != fingers) return false;
        for (int i = 0; i < fingerSlots; i++) if (fingerUpAt[i] != Long.MAX_VALUE) return false;
        return true;
    }

    private void addFinger(int slot, float x, float y, long time) {
        int n = fingerPointCount[slot];
        float[] buffer = fingerBuffer[slot];
        if (n > 0 && Math.hypot(x - buffer[(n - 1) * 2], y - buffer[(n - 1) * 2 + 1]) < MIN_STEP) return;
        if (n >= MAX_FINGER_POINTS) return;
        buffer[n * 2] = x;
        buffer[n * 2 + 1] = y;
        fingerTimes[slot][n] = time;
        fingerPointCount[slot] = n + 1;
    }

    /**
     * Each finger's path while all {@code fingers} of them were down (from the last of them landing to the first
     * lifting): the finger's position when that began, then its movement until it ended. Null unless exactly that many
     * fingers shared the time.
     */
    float[][] fingerPaths() {
        if (fingers < 2) return null;
        long from = Long.MIN_VALUE, to = Long.MAX_VALUE;
        int together = 0;
        for (int s = 0; s < fingerSlots; s++) if (fingerPointCount[s] > 0) together++;
        if (together != fingers) return null;
        for (int s = 0; s < fingerSlots; s++) {
            from = Math.max(from, fingerTimes[s][0]);
            to = Math.min(to, fingerUpAt[s]);
        }
        if (to < from) return null;
        float[][] paths = new float[fingers][];
        for (int s = 0; s < fingerSlots; s++) {
            int n = fingerPointCount[s], a = 0, b = n - 1;
            for (int i = 0; i < n && fingerTimes[s][i] <= from; i++) a = i;
            while (b > a && fingerTimes[s][b] > to) b--;
            paths[s] = new float[(b - a + 1) * 2];
            System.arraycopy(fingerBuffer[s], a * 2, paths[s], 0, paths[s].length);
        }
        return paths;
    }

    /** The longest path any finger travelled (Pod coordinates), 0 without finger paths. */
    static float longestFinger(float[][] paths) {
        float longest = 0f;
        if (paths != null) for (float[] path : paths) if (path != null) longest = Math.max(longest, DrawGestureMatcher.pathLength(path));
        return longest;
    }

    /** When a hold at the end becomes due (uptime ms), or -1 when none can be. */
    long endHoldDueAt() {
        return down && moved && !holding && !suppressed && !heldAtEnd && allContactsDown() ? endAt + END_HOLD_MS : -1L;
    }

    /**
     * One raw frame. {@code count} contacts at xs/ys; {@code time} in ms (monotonic). {@code suppress} cancels the
     * stroke (chord, volume key, edge hold, mode switch). Returns true when a hold timer should be (re)armed.
     */
    boolean frame(int count, float[] xs, float[] ys, long time, boolean suppress, Sink sink) {
        return frame(count, null, xs, ys, time, suppress, sink);
    }

    /** As above, with each contact's touch id ({@code ids[i]} for {@code xs[i]}; null = position in the arrays). */
    boolean frame(int count, int[] ids, float[] xs, float[] ys, long time, boolean suppress, Sink sink) {
        if (count <= 0) {
            if (down) {
                // A chord may claim the contact between its last movement and the lift.
                if (suppress && !suppressed) { suppressed = true; suppressedBy = "suppressed"; }
                for (int s = 0; s < fingerSlots; s++) if (fingerUpAt[s] == Long.MAX_VALUE) fingerUpAt[s] = time;
                finish(time, sink);
            }
            reset();
            return false;
        }
        // There is no fourth path to match. Do not complete a partial gesture.
        suppress |= count > MAX_FINGERS;
        if (!down) {
            fingerSlots = 0;
            sheetDownAt = -1L;
            sheetCancelled = false;
        }
        boolean shifted = trackFingers(count, ids, xs, ys, time);
        // The timer begins when the second contact lands. No rearming after a lift or a third contact.
        if (count > 2 || fingerSlots > 2 || (sheetDownAt >= 0L && count != 2)) sheetCancelled = true;
        boolean armSheet = count == 2 && sheetDownAt < 0L && !sheetCancelled;
        if (armSheet) sheetDownAt = time;
        float cx = 0f, cy = 0f;
        int used = Math.min(count, Math.min(xs.length, ys.length));
        for (int i = 0; i < used; i++) { cx += xs[i]; cy += ys[i]; }
        if (used == 0) return false;
        cx /= used; cy /= used;
        if (!down) {
            down = true;
            strokeId++;
            downAt = time;
            points = 0;
            fingers = used;
            lastCount = used;
            suppressed = suppress;
            suppressedBy = suppress ? "suppressed" : "";
            moved = false;
            holding = false;
            heldAtEnd = false;
            offsetX = 0f; offsetY = 0f;
            anchorX = cx; anchorY = cy;
            endX = cx; endY = cy; endAt = time;
            lastX = cx; lastY = cy;
            add(cx, cy, used, time);
            return armSheet && holdPending();
        }
        if (suppress && !suppressed) { suppressed = true; suppressedBy = "suppressed"; }
        if (time - downAt > MAX_STROKE_MS && !suppressed) { suppressed = true; suppressedBy = "too-long"; }
        if (used != lastCount) {
            // Keep the path continuous: the new centre continues from the last point.
            offsetX = lastX - cx;
            offsetY = lastY - cy;
            fingers = Math.max(fingers, used);
            lastCount = used;
            if (used > 1) moved = true; // The separate end-hold matcher also checks actual path length.
        }
        float x = cx + offsetX, y = cy + offsetY;
        lastX = x; lastY = y;
        if (!holding && !moved && Math.hypot(x - anchorX, y - anchorY) > HOLD_SLOP) moved = true;
        // Opposite motion can leave the midpoint stationary for the entire stroke.
        if (shifted && used == fingers) moved = true;
        if ((shifted && used == fingers) || Math.hypot(x - endX, y - endY) > END_HOLD_SLOP) {
            // Still moving: the end of the drawing is further on (a hold at the end is undone by more drawing).
            endX = x; endY = y; endAt = time;
            heldAtEnd = false;
        }
        if (!holding) add(x, y, used, time);
        return armSheet && holdPending();
    }

    /** The list owns this whole touch until both fingers lift. */
    boolean checkHold(long time, Sink sink) {
        if (!holdPending() || time - sheetDownAt < HOLD_MS || time - downAt > MAX_STROKE_MS) return false;
        holding = true;
        sink.hold(true);
        return true;
    }

    /** Called by the end-hold timer: the drawing has been held still at its end long enough. */
    boolean checkEndHold(long time, Sink sink) {
        long due = endHoldDueAt();
        if (due < 0 || time < due || time - downAt > MAX_STROKE_MS) return false;
        float[] mid = snapshot();
        if ((mid == null || !DrawGestureMatcher.isDrawing(mid))
                && (fingers < 2 || longestFinger(fingerPaths()) < DrawGestureMatcher.MIN_PATH)) return false;
        heldAtEnd = true;
        sink.endHold(mid != null ? mid : previewPath(), fingers);
        return true;
    }

    /** Abandons the current stroke without reporting it (mode change, stop). */
    void cancel(Sink sink) {
        if (holding && sink != null) sink.hold(false);
        reset();
    }

    private void finish(long time, Sink sink) {
        if (holding) { sink.hold(false); return; }
        if (suppressed) { sink.dropped(suppressedBy.isEmpty() ? "suppressed" : suppressedBy); return; }
        if (points == 0) { sink.dropped("empty"); return; }
        // A pinch can leave the midpoint on one spot; the path still gets two points.
        float[] xy = new float[Math.max(2, points) * 2];
        System.arraycopy(buffer, 0, xy, 0, points * 2);
        if (points == 1) { xy[2] = xy[0]; xy[3] = xy[1]; }
        long duration = Math.max(0L, time - downAt);
        int flags = heldAtEnd ? FLAG_HELD_AT_END : 0;
        float[][] fingerPaths = fingers > 1 ? fingerPaths() : null;
        float travelled = longestFinger(fingerPaths);
        // A short touch whose fingers moved apart or together (a quick pinch) is not a tap.
        boolean tap = DrawGestureMatcher.isTap(xy, duration, fingers)
                && (fingers == 1 || travelled <= DrawGestureMatcher.MULTI_TAP_PATH);
        if (tap) { sink.stroke(xy, fingers, duration, fingers, 0); return; }
        boolean drawing = DrawGestureMatcher.isDrawing(xy) || (fingers > 1 && travelled >= DrawGestureMatcher.MIN_PATH);
        if (drawing && fingers > 1 && DrawGestureMatcher.isDrawing(xy)) xy = allFingersPart(xy, time, sink);
        if (drawing) sink.stroke(xy, fingers, duration, 0, flags, fingerPaths);
        else sink.dropped(duration > (fingers > 1 ? DrawGestureMatcher.MULTI_TAP_MS : DrawGestureMatcher.TAP_MS)
                ? "too-short-slow" : "too-short");
    }

    /** The part drawn with all {@link #fingers} down, when it is a drawing by itself; otherwise {@code whole}. */
    private float[] allFingersPart(float[] whole, long endTime, Sink sink) {
        int first = -1, last = -1;
        for (int i = 0; i < points; i++) {
            if (counts[i] != fingers) continue;
            if (first < 0) first = i;
            last = i;
        }
        if (first < 0) { if (sink!=null) sink.fingerTiming(fingers, points, 0, -1L, -1L, false); return whole; }
        float[] part = new float[(last - first + 1) * 2];
        System.arraycopy(buffer, first * 2, part, 0, part.length);
        boolean use = last > first && DrawGestureMatcher.isDrawing(part);
        if (sink!=null) sink.fingerTiming(fingers, first, points - 1 - last, Math.max(0L, times[first] - downAt),
                Math.max(0L, endTime - times[last]), use);
        return use ? part : whole;
    }

    private void add(float x, float y, int count, long time) {
        if (points > 0) {
            float px = buffer[(points - 1) * 2], py = buffer[(points - 1) * 2 + 1];
            if (Math.hypot(x - px, y - py) < MIN_STEP) return;
        }
        if (points >= MAX_POINTS) {
            if (!suppressed) { suppressed = true; suppressedBy = "too-many-points"; }
            return;
        }
        buffer[points * 2] = x;
        buffer[points * 2 + 1] = y;
        counts[points] = (byte) Math.min(count, Byte.MAX_VALUE);
        times[points] = time;
        points++;
    }

    private void reset() {
        fingerSlots = 0;
        down = false;
        suppressed = false;
        suppressedBy = "";
        holding = false;
        moved = false;
        heldAtEnd = false;
        points = 0;
        fingers = 0;
        lastCount = 0;
    }
}
