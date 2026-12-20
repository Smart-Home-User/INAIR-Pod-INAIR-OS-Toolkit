package app.inairos.toolkit;

/** Epoch records are usable only within one wall/elapsed relationship. Main thread only. */
final class RendererClockEpoch {
    enum Sample { STABLE, REBASED, UNAVAILABLE }
    private long bootEpochMillis;
    private boolean rebased, awaitingBarrier;
    private long barrierMicros = -1;

    RendererClockEpoch(long wall, long elapsed) {
        if (elapsed < 0 || wall < elapsed) throw new IllegalArgumentException("Invalid clock sample");
        bootEpochMillis = wall - elapsed;
    }

    Sample sample(long wall, long before, long after) {
        // A descheduled sampling thread supplies no evidence of a wall-clock jump.
        if (before < 0 || after < before || after - before > 100 || wall < after)
            return Sample.UNAVAILABLE;
        long earliest = wall - after, latest = wall - before;
        if (bootEpochMillis >= earliest - 1000 && bootEpochMillis <= latest + 1000)
            return Sample.STABLE;
        bootEpochMillis = earliest + (latest - earliest) / 2;
        rebased = awaitingBarrier = true;
        barrierMicros = -1;
        return Sample.REBASED;
    }

    long bootEpochMillis() { return bootEpochMillis; }
    boolean ready() { return !awaitingBarrier; }
    boolean allowsHandoffImport() { return !rebased; }
    void streamRestarted() { if (rebased) { awaitingBarrier = true; barrierMicros = -1; } }
    boolean barrierProcessed(long atMicros) {
        if (!awaitingBarrier) return true;
        if (atMicros < 0 || atMicros / 1000 < bootEpochMillis) return false;
        barrierMicros = atMicros;
        awaitingBarrier = false;
        return true;
    }
    boolean acceptsRecord(long atMicros) {
        return ready() && (!rebased || atMicros > barrierMicros);
    }
}
