package app.inairos.toolkit;

/** Converts a directly opened evdev fd's default CLOCK_REALTIME timeval to Android uptime. */
final class RawInputTimestamp {
    private static final long MAX_AGE_MS = 60_000L;
    private static final long CLOCK_STEP_MS = 50L;
    private boolean anchored;
    private long offset;
    private long last = -1L;
    private long lastSource = -1L;

    record Sample(long uptimeMillis, boolean valid) {}

    Sample map(long seconds, long micros, long realtimeNow, long uptimeNow) {
        long nextOffset = uptimeNow - realtimeNow;
        boolean clockStep = anchored && Math.abs(nextOffset - offset) > CLOCK_STEP_MS;
        // These clocks are read separately. Keep one conversion anchor through
        // ordinary sampling jitter instead of making equal-time evdev records
        // run backwards whenever the two reads straddle a millisecond boundary.
        if (!anchored || clockStep) {
            offset = nextOffset;
            lastSource = -1L;
        }
        anchored = true;
        boolean valid = seconds >= 0L && micros >= 0L && micros < 1_000_000L
                && seconds <= (Long.MAX_VALUE - micros / 1000L) / 1000L;
        long mapped = uptimeNow;
        if (valid) {
            long source = seconds * 1000L + micros / 1000L;
            long age = realtimeNow - source;
            valid = age >= 0L && age <= MAX_AGE_MS && age <= uptimeNow && source >= lastSource;
            if (valid) {
                try {
                    mapped = Math.addExact(source, offset);
                    lastSource = source;
                } catch (ArithmeticException overflow) { valid = false; }
            }
        }
        valid &= !clockStep;
        // Bad timestamps still carry release state, but never create backwards/future time.
        mapped = Math.max(Math.max(0L, last), Math.min(uptimeNow, mapped));
        last = mapped;
        return new Sample(mapped, valid);
    }

    /** A decoded state change must win; repeated identical SYNs need not starve holds. */
    static boolean currentContact(long dispatchedState, long latestState, int contacts, boolean valid) {
        return dispatchedState == latestState && contacts == 1 && valid;
    }

    /** advance() takes this same monitor, making the check and publication atomic. */
    static boolean publishCurrent(InputSessionEpoch session, int generation, Runnable publication) {
        synchronized (session) {
            if (!session.matches(generation)) return false;
            publication.run();
            return true;
        }
    }

    /** Reader-owned state revision; even unprocessed out-and-back motion changes it. */
    static final class ContactState {
        private long revision;
        private boolean single;
        private int identity;
        private float x, y;

        long update(int contacts, int id, float px, float py, boolean valid) {
            boolean nextSingle = contacts == 1 && id >= 0 && valid
                    && Float.isFinite(px) && Float.isFinite(py);
            if (!nextSingle || !single || id != identity || px != x || py != y) revision++;
            single = nextSingle; identity = id; x = px; y = py;
            return revision;
        }
    }

    static long holdDelay(long down, long now, long threshold) {
        return Math.max(1L, threshold - Math.max(0L, now - down));
    }
}
