package app.inairos.toolkit;

/** Fixed mode names only. No display packing, input, commands or stored settings. */
final class GestureTextFeedbackPolicy {
    static final long RICH_GRACE_MS = 750L;
    static final long MAX_TEXT_MS = 3500L;
    // A failed native wait gets one final delivery opportunity, not another native retry.
    // Legacy callback compatibility only; current helpers no longer request text Toasts.
    static final long AFTER_NATIVE_MS = 5000L;
    static final int IGNORE = -1, CANCEL = 0, SHOW = 1;

    static String message(String key) {
        if (key == null) return null;
        return switch (key) {
            case "native" -> "Native Air Mouse active";
            case "native_protected" -> "Native controls active";
            case "mode_trackpad" -> "Trackpad active";
            case "mode_scroll" -> "Scroll gestures active";
            case "mode_dpad" -> "D-pad active";
            case "mode_swipe" -> "Swipe gestures active";
            case "mode_media" -> "Media gestures active";
            case "mode_volume" -> "Volume gestures active";
            default -> null;
        };
    }

    static boolean eligible(String key, String failure, long age, long configuredDuration) {
        return eligibleBefore(key, failure, age, configuredDuration, FeedbackNoticeRetry.WINDOW_MS);
    }

    static boolean eligibleAfterNative(String key, String failure, long age, long configuredDuration) {
        return eligibleBefore(key, failure, age, configuredDuration, AFTER_NATIVE_MS);
    }

    private static boolean eligibleBefore(String key, String failure, long age, long configuredDuration, long limit) {
        return configuredDuration != 0L && message(key) != null
                && age >= RICH_GRACE_MS && age < limit
                && ("NO_CONFIGURATION".equals(failure) || "NO_OBSERVER".equals(failure));
    }

    static long duration(long configured) {
        return configured == 0L ? 0L : configured < 0L ? MAX_TEXT_MS
                : Math.min(configured, MAX_TEXT_MS);
    }

    /** The bridge must first prove that owner is the current connection session. */
    static final class Lease {
        private Object owner;
        private long sequence = -1L;
        private boolean shown;

        int update(Object source, long request, String key, long deadline, long now, long configured) {
            if (source == null || request < 0L) return IGNORE;
            if (owner != source) { owner = source; sequence = -1L; shown = false; }
            if (request < sequence) return IGNORE;
            if (request > sequence) { sequence = request; shown = false; }
            if ("".equals(key)) return CANCEL;
            if (shown) return IGNORE;
            shown = true;
            if (message(key) == null || configured == 0L || now < 0L || deadline <= now
                    || deadline - now > MAX_TEXT_MS) return CANCEL;
            return SHOW;
        }

        void cancel() { shown = true; }
    }
}
