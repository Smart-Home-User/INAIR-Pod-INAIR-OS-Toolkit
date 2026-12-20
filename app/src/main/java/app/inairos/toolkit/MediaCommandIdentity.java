package app.inairos.toolkit;

/** Rendered media ownership, independent of changing position and playback state. */
final class MediaCommandIdentity {
    private MediaCommandIdentity() {}
    static String token(String[] state) {
        return state != null && state.length > 8 && state[8] != null ? state[8] : "";
    }
    static String source(String[] state) {
        if (state == null || state.length < 7) return "";
        StringBuilder value = new StringBuilder();
        for (int index : new int[]{0, 1, 2, 6, 7}) {
            if (index == 2 && MediaWidgetLayout.remoteButtonsOnly(state)) continue; // The last button's result, not what is playing.
            String field = index < state.length && state[index] != null ? state[index] : "";
            value.append(field.length()).append(':').append(field);
        }
        return value.toString();
    }
    static boolean valid(String value) {
        return value != null && !value.isEmpty() && value.length() <= 32768;
    }
}
