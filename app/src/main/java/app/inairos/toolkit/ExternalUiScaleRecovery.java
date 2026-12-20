package app.inairos.toolkit;

/**
 * Tracks launches into Android-owned settings surfaces.
 *
 * INAIR OS may move the returning app between virtual displays without issuing a
 * density or configuration callback. Activities compare this generation when
 * they resume and rebuild their pixel-scaled UI after the compositor settles.
 */
final class ExternalUiScaleRecovery {
    private static int generation;

    private ExternalUiScaleRecovery() {}

    static synchronized int currentGeneration() {
        return generation;
    }

    static synchronized void markExternalLaunch() {
        generation++;
    }
}
