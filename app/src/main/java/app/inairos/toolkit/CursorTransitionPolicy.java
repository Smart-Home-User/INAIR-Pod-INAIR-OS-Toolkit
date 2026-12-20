package app.inairos.toolkit;

/** Visibility transitions only; never changes native tracking or input ownership. */
final class CursorTransitionPolicy {
    static boolean needsFullHide(boolean enteringCustom, boolean previousTrackpad,
            boolean nextTrackpad, boolean hideEnabled) {
        return hideEnabled && !nextTrackpad && (enteringCustom || previousTrackpad);
    }
}
