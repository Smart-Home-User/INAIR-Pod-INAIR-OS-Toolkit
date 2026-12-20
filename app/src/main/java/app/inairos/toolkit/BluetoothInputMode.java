package app.inairos.toolkit;

/**
 * Bluetooth Input's modes, chosen from the mode name at the top of the trackpad screen. Trackpad and Air
 * mouse send the mouse report, so no device needs to re-pair for them. D-pad, Media, Volume and Reader send keys
 * (keyboard and consumer reports), with the Pod's own gestures for those modes. The keys are always offered; a
 * device paired before then re-pairs once. Voice types text, which needs its own one re-pair. The mode list's order and which modes it shows are saved separately from the Pod's gesture modes.
 * Pure.
 */
final class BluetoothInputMode {
    static final int TRACKPAD = 0, AIR_MOUSE = 1, DPAD = 2, MEDIA = 3, VOLUME = 4, READER = 5, VOICE = 6;
    static final int COUNT = 7;
    private static final String[] LABELS = {"Trackpad", "Air mouse", "D-pad", "Media", "Volume", "Reader", "Voice"};
    /** One short line under each name in the mode list. */
    private static final String[] NOTES = {"Slide to move", "Move the Pod", "Arrows, OK, Back", "Play and skip",
            "Up, down, mute", "Turn pages", "Speak to type"};
    /** The mode list's note for a key mode while keys can't be sent on this connection (until one re-pair). */
    static final String NEEDS_KEYS_NOTE = "Re-pair once";

    private BluetoothInputMode() {}

    static int normalize(int mode) { return mode >= 0 && mode < COUNT ? mode : TRACKPAD; }

    static String label(int mode) { return LABELS[normalize(mode)]; }

    static String[] labels() { return LABELS.clone(); }

    static String note(int mode) { return NOTES[normalize(mode)]; }

    /** D-pad, Media, Volume, Reader and Voice send keys, so they need the key reports (and a re-pair once). */
    static boolean needsKeys(int mode) { return normalize(mode) >= DPAD; }

    /** "Trackpad gestures": the Pod guide's title for the mode shown. */
    static String guideTitle(int mode) { return label(mode) + " gestures"; }

    /** "Trackpad settings": the Pod settings' title for the mode shown. */
    static String settingsTitle(int mode) { return label(mode) + " settings"; }

    /** The first guide line on the Pod: how to change modes (the guide's own title now picks which guide to show). */
    static final String SWITCH_LINE = "Switch modes: Tap the mode name on the controls screen";

    /** The mode's icon: the Pod's own gesture-mode icons. */
    static GestureIconRenderer.Type icon(int mode) {
        return switch (normalize(mode)) {
            case AIR_MOUSE -> GestureIconRenderer.Type.AIR_MOUSE;
            case DPAD -> GestureIconRenderer.Type.DPAD;
            case MEDIA -> GestureIconRenderer.Type.MEDIA;
            case VOLUME -> GestureIconRenderer.Type.VOLUME;
            case READER -> GestureIconRenderer.Type.READER;
            case VOICE -> GestureIconRenderer.Type.VOICE;
            default -> GestureIconRenderer.Type.POINTER;
        };
    }

    /** The device page's button that opens the controls screen. */
    static String useLabel(int mode) {
        return switch (normalize(mode)) {
            case AIR_MOUSE -> "Use air mouse";
            case DPAD -> "Use D-pad";
            case MEDIA -> "Use Media";
            case VOLUME -> "Use Volume";
            case READER -> "Use Reader";
            case VOICE -> "Use Voice";
            default -> "Use trackpad";
        };
    }

    /** The hint under that button. */
    static String useHint(int mode, boolean touchOnly) {
        return switch (normalize(mode)) {
            case AIR_MOUSE -> touchOnly ? "Touch and move the Pod · tap to click" : "Move the Pod to point · tap to click";
            case DPAD -> "Swipe to move · tap the center for OK";  // One tap
            case MEDIA -> "Tap the center to play or pause";
            case VOLUME -> "Swipe up or down to change the volume";
            case READER -> "Swipe left or right to turn pages";
            case VOICE -> "Speak and your words are typed";
            default -> "Tap to click · two fingers to scroll";
        };
    }

    /** The Pod guide's rows for a mode: "Name: action" lines (requirements in amber below their row). */
    static String gestures(int mode) {
        return switch (normalize(mode)) {
            case AIR_MOUSE -> BluetoothMouseHelp.AIR_GESTURES;
            case DPAD -> BluetoothMouseHelp.DPAD_GESTURES;
            case MEDIA -> BluetoothMouseHelp.MEDIA_GESTURES;
            case VOLUME -> BluetoothMouseHelp.VOLUME_GESTURES;
            case READER -> BluetoothMouseHelp.READER_GESTURES;
            case VOICE -> BluetoothMouseHelp.VOICE_GESTURES;
            default -> BluetoothMouseHelp.GESTURES;
        };
    }

    // ---- The mode list's order and which modes it shows ----

    /** The saved order ("2,0,1,..."): valid modes once each, then any missing ones in the default order. */
    static int[] order(String saved) {
        boolean[] seen = new boolean[COUNT];
        int[] out = new int[COUNT];
        int n = 0;
        if (saved != null) for (String part : saved.split(",")) {
            int mode;
            try { mode = Integer.parseInt(part.trim()); } catch (NumberFormatException skip) { continue; }
            if (mode < 0 || mode >= COUNT || seen[mode]) continue;
            seen[mode] = true; out[n++] = mode;
        }
        for (int mode = 0; mode < COUNT; mode++) if (!seen[mode]) out[n++] = mode;
        return out;
    }

    static String encode(int[] order) {
        StringBuilder out = new StringBuilder();
        for (int mode : order(join(order))) { if (out.length() > 0) out.append(','); out.append(mode); }
        return out.toString();
    }

    private static String join(int[] order) {
        StringBuilder out = new StringBuilder();
        if (order != null) for (int mode : order) { if (out.length() > 0) out.append(','); out.append(mode); }
        return out.toString();
    }

    /** The saved hidden set ("3,5"); never every mode (Trackpad comes back then). */
    static boolean[] hidden(String saved) {
        boolean[] out = new boolean[COUNT];
        if (saved != null) for (String part : saved.split(",")) {
            try {
                int mode = Integer.parseInt(part.trim());
                if (mode >= 0 && mode < COUNT) out[mode] = true;
            } catch (NumberFormatException skip) { /* ignored */ }
        }
        boolean any = false;
        for (boolean hide : out) any |= !hide;
        if (!any) out[TRACKPAD] = false;
        return out;
    }

    static String encodeHidden(boolean[] hidden) {
        StringBuilder out = new StringBuilder();
        for (int mode = 0; mode < COUNT; mode++) if (hidden != null && mode < hidden.length && hidden[mode]) {
            if (out.length() > 0) out.append(','); out.append(mode);
        }
        return out.toString();
    }

    /** The modes the list shows, in order; the current mode stays listed even when hidden, so it can be seen. */
    static int[] shown(int[] order, boolean[] hidden, int current) {
        int[] all = order(join(order));
        int n = 0;
        int[] out = new int[COUNT];
        for (int mode : all) if (!hidden[mode] || mode == normalize(current)) out[n++] = mode;
        return java.util.Arrays.copyOf(out, n);
    }

    /**
     * A saved order or hidden set from a backup: empty, or distinct modes separated by commas, at most
     * {@code maxCount} of them (the hidden set can't hold every mode).
     */
    static boolean validList(String value, int maxCount) {
        if (value == null || value.length() > 32) return false;
        if (value.isEmpty()) return true;
        boolean[] seen = new boolean[COUNT];
        String[] parts = value.split(",", -1);
        if (parts.length > maxCount) return false;
        for (String part : parts) {
            if (part.length() != 1 || part.charAt(0) < '0' || part.charAt(0) >= '0' + COUNT) return false;
            int mode = part.charAt(0) - '0';
            if (seen[mode]) return false;
            seen[mode] = true;
        }
        return true;
    }

    /** What the trackpad screen opens in: the last used mode ({@code start} -1) or a chosen one. */
    static int opening(int start, int lastUsed) { return start >= 0 && start < COUNT ? start : normalize(lastUsed); }
}
