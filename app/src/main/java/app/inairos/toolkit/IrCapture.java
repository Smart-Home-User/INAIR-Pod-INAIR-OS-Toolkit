package app.inairos.toolkit;

/** Pulse times in microseconds. A zero carrier means the emitter must use the legacy default. */
record IrCapture(int[] pulses, int carrierHz) {
    static boolean measured(int hz) {
        // The hub measures in 250 Hz steps. Use only supported consumer IR frequencies.
        return hz >= 30_000 && hz <= 60_000 && hz % 250 == 0;
    }

    int frequency() { return measured(carrierHz) ? carrierHz : IrCodec.CARRIER; }

    /** Test exactly the values that will come back from storage. Refuse data that would be clipped. */
    static IrCapture recorded(int[] values, int hz) {
        if (values == null || values.length < 4 || values.length > IrCodec.MAX_DURATIONS) return null;
        for (int value : values) if (value <= 0 || value > 320_000) return null;
        int[] saved = IrCodec.load(IrCodec.store(values));
        return saved == null ? null : new IrCapture(saved, measured(hz) ? hz : 0);
    }

    /**
     * An optional test of one interior burst as received. Require two similar full neighbours so we
     * don't offer a random fragment, an isolated signal or a short repeat marker. Some remotes vary a
     * space between repeats. Keep the actual captured values, including the gap. Never stitch bursts.
     */
    IrCapture oneBurst() {
        int[] d = pulses;
        if (d == null || d.length < 36 || d.length > IrCodec.MAX_DURATIONS) return null;
        int left = 0, mid = end(d, left), right = end(d, mid);
        while (right < d.length) {
            int stop = end(d, right);
            int n = right - mid;
            if (n >= 12 && mid - left == n && stop - right == n && d[stop - 1] >= 8000
                    && d[mid] >= 160 && near(d[mid], d[right])
                    && similar(d, mid, left, n) && similar(d, mid, right, n)) {
                return new IrCapture(java.util.Arrays.copyOfRange(d, mid, right), carrierHz);
            }
            left = mid;
            mid = right;
            right = stop;
        }
        return null;
    }

    private static boolean similar(int[] d, int mid, int other, int size) {
        int differentSpaces = 0;
        for (int k = 1; k < size - 1; k++) {
            if (near(d[mid + k], d[other + k])) continue;
            if (k % 2 == 0 || ++differentSpaces > 1) return false;
        }
        return true;
    }

    /** A warning, not an assertion about an unknown protocol. Never patch or invent a missing burst. */
    boolean questionable() {
        int[] d = pulses;
        int first = end(d, 0);
        if (first < 67 && first >= 8 && (near(d[0], 4500) || near(d[0], 9000)) && near(d[1], 4500)) {
            boolean looksLikeBits = true;
            for (int i = 2; i + 1 < first - 1; i += 2) {
                if (!near(d[i], 560) || (!near(d[i + 1], 560) && !near(d[i + 1], 1690))) {
                    looksLikeBits = false;
                    break;
                }
            }
            if (looksLikeBits) return true;
        }
        // The hub can miss part of the first mark even when the interval count looks right.
        if (first < d.length && d[0] * 3L < d[first] * 2L && oneBurst() != null) return true;
        // A shorter leading fragment before two similar, longer bursts can be a late start.
        if (first >= d.length) return false;
        int next = end(d, first);
        int second = next - first;
        if (next >= d.length || second < 12 || first + 4 > second) return false;
        int third = end(d, next) - next;
        if (Math.abs(second - third) > 1) return false;
        for (int i = 0; i < Math.min(second, third) - 1; i++) {
            if (!near(d[first + i], d[next + i])) return false;
        }
        return true;
    }

    /** Compare timing only. The USB receiver does not measure carrier or the appliance response.
     * Ignore a final silence or hub stop mark, but never accept a missing data burst as a match. */
    boolean matchesOutput(int[] observed) {
        if (observed == null || pulses == null || pulses.length < 8) return false;
        int n = pulses.length % 2 == 0 ? pulses.length - 1 : pulses.length;
        if (observed.length < n || observed.length > n + 3) return false;
        if (observed.length > n + 1 && (observed[n] < 8000 || observed[n + 1] > 1000)) return false;
        for (int i = 0; i < n; i++) {
            if (!near(observed[i], pulses[i])) return false;
        }
        return true;
    }

    private static int end(int[] d, int start) {
        for (int i = start + 1; i < d.length; i += 2) if (d[i] >= 8000) return i + 1;
        return d.length;
    }

    private static boolean near(int v, int target) {
        return Math.abs(v - target) <= Math.max(140, target / 4);
    }
}
