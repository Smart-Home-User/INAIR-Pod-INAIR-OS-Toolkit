package app.inairos.toolkit;

/** Attempt both owned removals, even if the first fails. No other windows are touched. */
final class PopupOwnedCleanup {
    static int remove(Runnable surface, Runnable shield) {
        int failures = 0;
        try { surface.run(); } catch (RuntimeException unavailable) { failures |= 1; }
        try { shield.run(); } catch (RuntimeException unavailable) { failures |= 2; }
        return failures;
    }
    private PopupOwnedCleanup() {}
}
