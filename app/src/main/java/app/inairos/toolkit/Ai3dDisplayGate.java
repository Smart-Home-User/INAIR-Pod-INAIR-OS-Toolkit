package app.inairos.toolkit;

import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** One operation's live 3D permission. Never infers stereo from resolution alone. */
final class Ai3dDisplayGate implements BooleanSupplier {
    record Evidence(long revision, long sampledAt, PhysicalFeedbackSession.Snapshot snapshot) { }
    private final long revision;
    private final Supplier<Evidence> read;
    private final LongSupplier clock;
    private PhysicalFeedbackSession session;
    private boolean revoked;
    /** The last check had no fresh display evidence (so "not 3D" is not confirmed; the notice says so). */
    private boolean unknown;

    boolean unknown() { return unknown; }

    Ai3dDisplayGate(long revision, Supplier<Evidence> read, LongSupplier clock) {
        this.revision = revision;
        this.read = read;
        this.clock = clock;
    }

    static boolean allows(boolean enabling, BooleanSupplier verified3d) {
        // Turning OFF must not require stereo, and never queries the format.
        return !enabling || verified3d != null && verified3d.getAsBoolean();
    }

    static boolean currentRevision(boolean enabling, long expected, long current) {
        return !enabling || expected == current;
    }

    @Override public boolean getAsBoolean() {
        if (revoked) return false;
        Evidence evidence = read.get();
        long now = clock.getAsLong();
        unknown = evidence == null || evidence.revision() != revision || evidence.sampledAt() < 0
                || now < evidence.sampledAt() || now - evidence.sampledAt() >= 2000L
                || !PhysicalFeedbackSession.canOpen(evidence.snapshot());  // e.g. the layout (2D/SBS) isn't known
        if (unknown || !stereo(evidence.snapshot())) {
            revoked = true;
            return false;
        }
        if (session == null) session = new PhysicalFeedbackSession(evidence.snapshot());
        if (!session.current(evidence.snapshot())) revoked = true;
        return !revoked;
    }

    private static boolean stereo(PhysicalFeedbackSession.Snapshot snapshot) {
        if (!PhysicalFeedbackSession.canOpen(snapshot)) return false;
        PhysicalFeedbackSession.Output output = snapshot.output();
        return snapshot.layout() == PhysicalFeedbackPlacement.Layout.FULL_SBS
                    && output.width() == 3840 && output.height() == 1080
                || snapshot.layout() == PhysicalFeedbackPlacement.Layout.HALF_SBS
                    && (output.width() == 1920 && output.height() == 1080
                        || output.width() == 3840 && output.height() == 2160);
    }
}
