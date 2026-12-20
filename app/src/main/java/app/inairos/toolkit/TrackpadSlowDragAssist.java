package app.inairos.toolkit;

/** Bounded held-drag gains; Standard preserves build 509's drag gain. */
final class TrackpadSlowDragAssist {
    static final int OFF = 0;
    static final int LOW = 1;
    static final int STANDARD = 2;
    static final int HIGH = 3;
    static final int VERY_HIGH = 4;
    static final int EXTREME = 5;

    static int normalize(int level) {
        return level >= OFF && level <= EXTREME ? level : STANDARD;
    }

    static float boost(int level) {
        return switch (normalize(level)) {
            case OFF -> 0f;
            case LOW -> .20f;
            case HIGH -> .50f;
            case VERY_HIGH -> .75f;
            case EXTREME -> 1f;
            default -> .35f;
        };
    }

    static String label(int level) {
        return switch (normalize(level)) {
            case OFF -> "Off (0%)";
            case LOW -> "Low (+20%)";
            case HIGH -> "High (+50%)";
            case VERY_HIGH -> "Very high (+75%)";
            case EXTREME -> "Extreme (+100%)";
            default -> "Standard (+35%, default)";
        };
    }
}
