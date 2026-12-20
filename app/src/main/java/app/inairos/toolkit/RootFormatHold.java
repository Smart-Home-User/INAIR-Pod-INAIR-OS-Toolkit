package app.inairos.toolkit;

/**
 * A card already on the glasses, placed from a root format reading, keeps its place while the next reading is on its
 * way. A new card still needs a reading at most 1.2 s old; a visible one is checked again every second, which is
 * usually after that reading has gone stale, so without this it was removed about a second after it appeared.
 * The kept card must still match: same output, same renderer process and evidence (checked by the caller before
 * {@code readingPacking} is worked out), and the old reading's own packing equal to the card's. The hold ends when
 * the last reading is older than {@link #HOLD_MS} (the reader's own timeout drops the reading before that).
 */
final class RootFormatHold {
    static final long HOLD_MS = 4_000L;
    static final int NONE = 0, TWO_D = 1, FULL_SBS = 2, HALF_SBS = 3;

    private RootFormatHold() { }

    static boolean keep(boolean sameOutput, int shownPacking, int readingPacking, long sampledAt, long now) {
        return sameOutput && shownPacking != NONE && shownPacking == readingPacking
                && sampledAt >= 0L && now >= sampledAt && now - sampledAt <= HOLD_MS;
    }

    /** The packing a root reading describes, mapped the way a fresh one is (HDMI/XR category 2 only), or NONE. */
    static int packing(boolean stereo, int width, int height, int physicalType, int category,
            int outputWidth, int outputHeight, int outputType) {
        if (physicalType != 2 || outputType != 2 || category != 2 || width != outputWidth || height != outputHeight)
            return NONE;
        if (!stereo) return TWO_D;
        if (width == 1920 && height == 1080) return HALF_SBS;
        if (width == 3840 && height == 1080) return FULL_SBS;
        if (width == 3840 && height == 2160) return HALF_SBS;
        return NONE;
    }
}
