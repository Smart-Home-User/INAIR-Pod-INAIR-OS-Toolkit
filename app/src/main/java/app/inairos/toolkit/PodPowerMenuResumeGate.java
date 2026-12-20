package app.inairos.toolkit;

/** Null is an unavailable read, not proof that shutdown has not begun. */
final class PodPowerMenuResumeGate {
    static boolean allowed(boolean awakeUnlocked, String shutdownRequest) {
        return awakeUnlocked && "".equals(shutdownRequest);
    }
    private PodPowerMenuResumeGate() {}
}
