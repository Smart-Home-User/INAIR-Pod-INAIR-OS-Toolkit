package app.inairos.toolkit;

/**
 * Which Android recording path the Sound Meter tries first. Every choice uses the
 * same built-in microphone; they differ only in the processing Android applies.
 * The chosen path is tried first and the others remain recovery fallbacks.
 */
final class SoundInputChoice {
    static final int VOICE = 0;
    static final int MIC = 1;
    static final int RAW = 2;
    static final int CAMERA = 3;
    static final int UNKNOWN = -1;

    // Indices into SoundMeter's input table, which lists VOICE, MIC, RAW, CAMERA in order.
    private static final int CONFIG_COUNT = 4;

    private SoundInputChoice() {}

    static int clampPreferred(int value) {
        return value == MIC || value == RAW ? value : VOICE;
    }

    /** Preferred configuration first, then the original order for recovery. */
    static int[] order(int preferred) {
        int first = clampPreferred(preferred);
        int[] order = new int[CONFIG_COUNT];
        order[0] = first;
        int next = 1;
        for (int index = 0; index < CONFIG_COUNT; index++) {
            if (index != first) order[next++] = index;
        }
        return order;
    }

    /** Cycles Voice -> Microphone -> Unprocessed (only when reported) -> Voice. */
    static int next(int current, boolean rawSupported) {
        int value = clampPreferred(current);
        if (value == VOICE) return MIC;
        if (value == MIC) return rawSupported ? RAW : VOICE;
        return VOICE;
    }

    /** Pod button label. Named by sample rate, because "Voice" and "Mic" read as two
     *  different microphones; Raw keeps its name since 48 kHz alone matches Mic. */
    static String shortName(int code) {
        switch (code) {
            case VOICE: return "16 kHz";
            case MIC: return "48 kHz";
            case RAW: return "RAW 48 kHz";
            case CAMERA: return "CAMERA";
            default: return "…";
        }
    }

    /** Utilities page label: the rate plus the processing Android applies. */
    static String longName(int code) {
        switch (code) {
            case VOICE: return "16 kHz, voice processing";
            case MIC: return "48 kHz, standard";
            case RAW: return "48 kHz raw, no processing";
            case CAMERA: return "Camera input";
            default: return "Checking input";
        }
    }
}
