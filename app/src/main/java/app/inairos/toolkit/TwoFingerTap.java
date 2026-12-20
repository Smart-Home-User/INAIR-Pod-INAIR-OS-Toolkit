package app.inairos.toolkit;

/** Entire contact must be short and stationary, including staggered landing/lift. */
final class TwoFingerTap {
    private long start = -1;
    private long last;
    private boolean two, invalid;
    private int seen, activeMask;
    private final int[] identities = new int[2];
    private final float[] startX = new float[2], startY = new float[2];
    void cancel() { invalid = true; }

    /** Compatibility for callers without identities; real input uses the array overload. */
    boolean frame(int count, float cx, float cy, long now, boolean suppressed) {
        int size = Math.max(0, Math.min(3, count));
        int[] ids = new int[size];
        float[] xs = new float[size], ys = new float[size];
        for (int i = 0; i < size; i++) { ids[i] = i; xs[i] = cx; ys[i] = cy; }
        return frame(ids, xs, ys, now, suppressed || count < 0);
    }

    boolean frame(int[] ids, float[] xs, float[] ys, long now, boolean suppressed) {
        if (ids == null || xs == null || ys == null || ids.length != xs.length || ids.length != ys.length) {
            invalid = true; return false;
        }
        int count = ids.length;
        if (start < 0 && count > 0) {
            start = Math.max(0L, now); last = now;
            two = false; invalid = false; seen = activeMask = 0;
        }
        if (suppressed || count > 2 || now < 0 || start >= 0 && now < last) invalid = true;
        last = now;
        if (count == 2) two = true;
        int present = 0;
        for (int i = 0; i < count && !invalid; i++) {
            if (!Float.isFinite(xs[i]) || !Float.isFinite(ys[i]) || ids[i] < 0
                    || i > 0 && ids[i] == ids[0]) { invalid = true; break; }
            int index = 0;
            while (index < seen && identities[index] != ids[i]) index++;
            if (index == seen) {
                if (seen == 2) { invalid = true; break; }
                identities[seen] = ids[i]; startX[seen] = xs[i]; startY[seen] = ys[i]; seen++;
            } else if ((activeMask & (1 << index)) == 0) { invalid = true; break; }
            present |= 1 << index;
            // Maximum excursion avoids turning harmless sample-rate-dependent jitter
            // into accumulated travel, while checking every finger for its full lifetime.
            if (Math.hypot(xs[i] - startX[index], ys[i] - startY[index]) > 24f) invalid = true;
        }
        activeMask = present;
        if (count != 0) return false;
        boolean tap = start >= 0 && two && !invalid && now - start <= 300;
        start = -1; two = false; invalid = false; seen = activeMask = 0;
        return tap;
    }
}
