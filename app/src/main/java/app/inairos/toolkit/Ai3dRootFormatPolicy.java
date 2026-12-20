package app.inairos.toolkit;

/** Fail-closed reuse of a fresh, independently verified Root renderer format. */
final class Ai3dRootFormatPolicy {
    static boolean usable(int packing, long expectedRevision, long currentRevision,
            long sampledAt, long now, boolean sameOutput, boolean sameGeometry) {
        return (packing == 2 || packing == 3)
                && expectedRevision == currentRevision
                && sampledAt >= 0 && now >= sampledAt && now - sampledAt <= 1_200L
                && sameOutput && sameGeometry;
    }

    private Ai3dRootFormatPolicy() { }
}
