package app.inairos.toolkit;

/** User-selected rendering preference; never changes the selected privilege backend. */
final class GesturePopupStylePolicy {
    static final int AUTOMATIC = 0;
    static final int FULL_GUIDE = 1;
    static final int COMPACT = 2;

    private GesturePopupStylePolicy() { }

    static int sanitize(int value) {
        return value == FULL_GUIDE || value == COMPACT ? value : AUTOMATIC;
    }

    static boolean gesture(String key) {
        return GestureNoticePolicy.content(key) != null;
    }

    static boolean styledFeedback(String key) {
        return gesture(key) || EdgeHoldFeedbackPolicy.isHeld(key);
    }

    /** Voice cards (and the voice question) follow the same style: Full guide keeps them in view like gesture popups. */
    static boolean voice(String key) {
        return "voice".equals(key);
    }

    static boolean assumeTwoD(int style, String key,
            StartupChooserMonitor.AutomaticStatus status) {
        return style == FULL_GUIDE && (styledFeedback(key) || voice(key))
                && (status == StartupChooserMonitor.AutomaticStatus.NO_CONFIGURATION
                    || status == StartupChooserMonitor.AutomaticStatus.NO_OBSERVER);
    }

    /** Compact: voice cards use the one-line banner, as compact gesture popups do (the question still tries the glasses). */
    static boolean voiceBannerFirst(int style) {
        return style == COMPACT;
    }

    static boolean preferCompact(int style, String key) {
        return style == COMPACT && styledFeedback(key);
    }

    static boolean compactEligible(int style, String key, String failure,
            long age, long configured) {
        boolean recenter = EdgeHoldFeedbackPolicy.isHeld(key);
        if (style == AUTOMATIC) return GestureNoticePolicy.eligible(key, failure, age, configured)
                || recenter && configured != 0L
                && age >= GestureTextFeedbackPolicy.RICH_GRACE_MS
                && age < FeedbackNoticeRetry.WINDOW_MS
                && switch (failure == null ? "" : failure) {
                    case "NO_CONFIGURATION", "ROOT_FORMAT_PENDING", "NO_OBSERVER",
                            "UNSUPPORTED_STEREO_GEOMETRY" -> true;
                    default -> false;
                };
        if (styledFeedback(key) && configured != 0L
                && age >= (style == COMPACT && recenter ? 0L : GestureTextFeedbackPolicy.RICH_GRACE_MS)
                && age < FeedbackNoticeRetry.WINDOW_MS
                && switch (failure == null ? "" : failure) {
                    // The native notice independently verifies its own physical output
                    // and INAIR-owned notification host before attaching.
                    case "USER_COMPACT_CHOICE", "RICH_RENDER_FAILED", "NO_VERIFIED_RENDERER",
                            "PROCESS_START_UNAVAILABLE", "METADATA_UNAVAILABLE" -> true;
                    default -> false;
                }) return true;
        return GestureNoticePolicy.eligible(key, failure, age, configured);
    }
}
