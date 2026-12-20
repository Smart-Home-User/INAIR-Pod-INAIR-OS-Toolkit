package app.inairos.toolkit;

import java.util.Arrays;
import java.util.Collection;

/**
 * Which custom gesture modes the center + Volume cycle visits, and in what order. Native Air Mouse
 * is always position 0 and is not part of this list. Modes are identified by their
 * {@code CircularGestureView.Mode} ordinal; {@link #NAMES} must match that enum's order.
 */
final class GestureModeOrder {
    static final String[] NAMES = {"TRACKPAD", "SCROLL", "SWIPE", "DPAD", "MEDIA", "VOLUME", "READER", "DRAW", "WINDOW_DISTANCE"};
    static final java.util.Set<String> OPT_IN = java.util.Set.of("DRAW");
    private static final int MEDIA = 4, WINDOW_DISTANCE = 8;
    private static final int[] DEFAULT_ORDER = {0, 1, 2, 3, MEDIA, WINDOW_DISTANCE, 5, 6, 7};
    /** Modes that no longer exist; saved orders, hidden sets and backups may still name them (Pointer test). */
    static final java.util.Set<String> RETIRED = java.util.Set.of("PORTAL_POINTER");
    static final int COUNT = NAMES.length;
    static final int NATIVE = -1;

    private final int[] shown;

    private GestureModeOrder(int[] shown) { this.shown = shown; }

    static GestureModeOrder defaults() { return new GestureModeOrder(defaultOrder()); }

    /** Used before the app has sent the saved order to the input controller. */
    static GestureModeOrder unconfigured() { return fromSaved(defaultOrder(), OPT_IN); }

    static int[] defaultOrder() {
        return DEFAULT_ORDER.clone();
    }

    /** Empty, repeated or out-of-range input falls back to the default visible modes. */
    static GestureModeOrder of(int[] shown) {
        return valid(shown) ? new GestureModeOrder(shown.clone()) : unconfigured();
    }

    /** Full saved order minus hidden modes. Recover inconsistent all-hidden data with regular modes only. */
    static GestureModeOrder fromSaved(int[] fullOrder, Collection<String> hiddenNames) {
        int[] order = completeOrder(fullOrder);
        int[] kept = Arrays.stream(order)
                .filter(mode -> hiddenNames == null || !hiddenNames.contains(NAMES[mode])).toArray();
        if (kept.length != 0) return new GestureModeOrder(kept);
        return new GestureModeOrder(Arrays.stream(order).filter(mode -> !OPT_IN.contains(NAMES[mode])).toArray());
    }

    static boolean valid(int[] shown) {
        if (shown == null || shown.length == 0 || shown.length > COUNT) return false;
        boolean[] seen = new boolean[COUNT];
        for (int mode : shown) {
            if (mode < 0 || mode >= COUNT || seen[mode]) return false;
            seen[mode] = true;
        }
        return true;
    }

    /** Preserve saved positions. An older order gains Window distance immediately after Media. */
    static int[] completeOrder(int[] order) {
        int[] full = new int[COUNT];
        boolean[] seen = new boolean[COUNT];
        int size = 0;
        if (order != null) for (int mode : order) {
            if (mode >= 0 && mode < COUNT && !seen[mode]) { seen[mode] = true; full[size++] = mode; }
        }
        for (int mode : DEFAULT_ORDER) {
            if (mode != WINDOW_DISTANCE && !seen[mode]) full[size++] = mode;
        }
        if (!seen[WINDOW_DISTANCE]) {
            for (int i = 0; i < size; i++) {
                if (full[i] == MEDIA) {
                    int after = i + 1;
                    System.arraycopy(full, after, full, after + 1, size - after);
                    full[after] = WINDOW_DISTANCE;
                    break;
                }
            }
        }
        return full;
    }

    static int ordinalOf(String name) {
        for (int i = 0; i < COUNT; i++) if (NAMES[i].equals(name)) return i;
        return NATIVE;
    }

    /** Parses "TRACKPAD,SCROLL,..." into ordinals; unknown or repeated names are skipped. */
    static int[] parseOrder(String encoded) {
        if (encoded == null || encoded.isEmpty()) return defaultOrder();
        String[] names = encoded.split(",", -1);
        int[] order = new int[names.length];
        int size = 0;
        for (String name : names) {
            int mode = ordinalOf(name.trim());
            if (mode != NATIVE) order[size++] = mode;
        }
        return completeOrder(Arrays.copyOf(order, size));
    }

    static String encodeOrder(int[] order) {
        StringBuilder text = new StringBuilder();
        for (int mode : completeOrder(order)) {
            if (text.length() > 0) text.append(',');
            text.append(NAMES[mode]);
        }
        return text.toString();
    }

    /** A saved order string is valid when every name is known and none repeats. */
    static boolean validEncodedOrder(String encoded) {
        if (encoded == null || encoded.length() > 96) return false;
        if (encoded.isEmpty()) return true;
        boolean[] seen = new boolean[COUNT];
        for (String name : encoded.split(",", -1)) {
            if (RETIRED.contains(name)) continue;
            int mode = ordinalOf(name);
            if (mode == NATIVE || seen[mode]) return false;
            seen[mode] = true;
        }
        return true;
    }

    /** A saved hidden set is valid when every entry is a known name and at least one mode stays shown. */
    static boolean validHidden(Collection<?> hidden) {
        if (hidden == null) return true;
        int known = 0;
        for (Object name : hidden) {
            if (!(name instanceof String text)) return false;
            if (RETIRED.contains(text)) continue;
            if (ordinalOf(text) == NATIVE) return false;
            known++;
        }
        return known < COUNT;
    }

    int[] shown() { return shown.clone(); }

    boolean isShown(int mode) {
        for (int candidate : shown) if (candidate == mode) return true;
        return false;
    }

    /** Temporarily skip an unavailable mode. Native remains available even if this removes the last custom mode. */
    GestureModeOrder without(int mode) {
        if (!isShown(mode)) return this;
        return new GestureModeOrder(Arrays.stream(shown).filter(candidate -> candidate != mode).toArray());
    }

    /** Native Air Mouse plus the shown modes. */
    int positions() { return shown.length + 1; }

    /** 0 for Native Air Mouse or a mode that is not shown; otherwise 1-based place in the cycle. */
    int positionOf(int mode) {
        for (int i = 0; i < shown.length; i++) if (shown[i] == mode) return i + 1;
        return 0;
    }

    /** {@link #NATIVE} for position 0. */
    int modeAt(int position) {
        int wrapped = Math.floorMod(position, positions());
        return wrapped == 0 ? NATIVE : shown[wrapped - 1];
    }

    /** One step from {@code mode} (or {@link #NATIVE}); the cycle passes through Native Air Mouse. */
    int step(int mode, int direction) {
        int from = mode == NATIVE ? 0 : positionOf(mode);
        return modeAt(from + Integer.signum(direction));
    }

    int first() { return shown.length == 0 ? NATIVE : shown[0]; }

    int last() { return shown.length == 0 ? NATIVE : shown[shown.length - 1]; }

    /** The mode itself while shown, otherwise the first shown mode. */
    int fallback(int mode) { return isShown(mode) ? mode : first(); }

    @Override public boolean equals(Object other) {
        return other instanceof GestureModeOrder order && Arrays.equals(shown, order.shown);
    }

    @Override public int hashCode() { return Arrays.hashCode(shown); }
}
