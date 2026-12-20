package app.inairos.toolkit;

import java.util.Locale;

/** The Sound Meter's reading with one decimal: the whole dB and the tenths (with the separator), drawn smaller. Pure. */
final class SoundReadingText {
    private SoundReadingText() {}

    /** {"65", ".3"} (the separator follows the locale), or {"—", ""} for no reading. */
    static String[] parts(float db) {
        if (!Float.isFinite(db)) return new String[]{"—", ""};
        String text = String.format(Locale.getDefault(), "%.1f", db);
        int split = text.length() - 2;  // One digit after one separator character
        if (split <= 0) return new String[]{text, ""};
        return new String[]{text.substring(0, split), text.substring(split)};
    }

    /** The whole reading in one string, "65.3". */
    static String text(float db) {
        String[] parts = parts(db);
        return parts[0] + parts[1];
    }
}
