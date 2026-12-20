package app.inairos.toolkit;

import java.util.concurrent.atomic.AtomicBoolean;

/** Queue/dispatch freshness expires before a mutation; native readback retains its own bound. */
final class Ai3dToggleRequest {
    private final long requestedAt;
    private final AtomicBoolean dispatched = new AtomicBoolean();
    Ai3dToggleRequest(long now) { requestedAt = now; }
    boolean canStart(long now) { return now >= requestedAt && now - requestedAt <= 1000L; }
    boolean fresh(long now) { return dispatched.get() || now >= requestedAt && now - requestedAt < 8000L; }
    void mayHaveDispatched() { dispatched.set(true); }
    boolean shouldReport(boolean sourceReady, boolean sameRequest) {
        return sourceReady && (sameRequest || dispatched.get());
    }
    int failure() { return dispatched.get() ? Ai3dReadPolicy.UNKNOWN : Ai3dReadPolicy.UNAVAILABLE; }
    int feedback(int observed, boolean sameRequest) {
        if (!sameRequest) return Ai3dReadPolicy.UNKNOWN;
        return observed == Ai3dReadPolicy.UNKNOWN ? failure() : observed;
    }
}
