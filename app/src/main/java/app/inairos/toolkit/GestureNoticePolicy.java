package app.inairos.toolkit;

/** Fixed compact-notice content and ownership rules; never changes input state. */
final class GestureNoticePolicy {
    record Content(String action, String title, String hint, boolean held) { }
    /** A Home tap in a custom mode borrows Native Air Mouse for INAIR Home. */
    static final String HOME_NATIVE_PREFIX = "native_home_";
    static final String HOME_NATIVE_TITLE = "Switched to Native Air Mouse";
    /** Back from INAIR Home in the saved custom mode. */
    static final String HOME_RETURN_PREFIX = "home_return_";
    /** Back from Window Controls in the custom mode it was opened from. */
    static final String POPUP_RETURN_PREFIX = "popup_return_";
    /**
     * Window Controls closed on INAIR Home with no app windows: the Pod stays in Native Air Mouse instead of the
     * custom mode the popup paused. No comma: the popup font draws it raised.
     */
    static final String POPUP_HOME_NATIVE = "native_popup_home";
    static final String POPUP_HOME_NATIVE_LINE = "INAIR Home is in front.";
    /** Back from INAIR's air mouse after a Pod shake, in the custom mode that was active. */
    static final String SHAKE_RETURN_PREFIX = "shake_return_";
    /** Native Air Mouse after Trackpad: INAIR needs one real Pod touch first. */
    static final String NATIVE_TAP_FIRST = "native_tap_first";
    static final String NATIVE_TAP_FIRST_LINE = "Tap the Pod screen once to start the Air Mouse";
    /**
     * The red card that stays until the Pod screen is touched (NativeTapReminder).
     * It says why. A Toolkit gesture mode (Trackpad most of all) leaves INAIR's air mouse paused, so the
     * cursor may not move in Native Air Mouse until a real touch on the Pod screen. No comma in the compact line: the
     * popup font draws it raised.
     */
    static final String NATIVE_TAP_TITLE = "Tap the Pod screen once",
            NATIVE_TAP_HINT = "The cursor may not move after Trackpad or other modes";
    /** The full card's two lines: why the cursor may not move, then what to do. */
    static final String NATIVE_TAP_WHY = "After Trackpad or another gesture mode, the cursor may not move until the Pod "
            + "screen is touched.";
    static final String NATIVE_TAP_THEN = "Tap it once, then move the Pod to control the cursor.";
    /** Draw mode notices (pictures pushed by the app each time; shown by the helper on request or on hold). */
    static final String DRAW_RESULT = "draw_result";
    static final String DRAW_SHEET = "draw_sheet";
    /**
     * Recording asks for a second tap before a tap throws something away (like D-pad's "Tap center again
     * for OK"): these popups say so on the glasses. {@link #DRAW_CONFIRM_OFF} has no picture: it hides the one shown.
     */
    static final String DRAW_CONFIRM_RETRY = "draw_confirm_retry";
    static final String DRAW_CONFIRM_STOP = "draw_confirm_stop";
    static final String DRAW_CONFIRM_OFF = "draw_confirm_off";
    /** Test gestures asks too: clearing the test drawing, and stopping the test. */
    static final String DRAW_CONFIRM_CLEAR = "draw_confirm_clear";
    static final String DRAW_CONFIRM_END = "draw_confirm_end";

    static boolean drawConfirm(String key) {
        return DRAW_CONFIRM_RETRY.equals(key) || DRAW_CONFIRM_STOP.equals(key)
                || DRAW_CONFIRM_CLEAR.equals(key) || DRAW_CONFIRM_END.equals(key);
    }
    static final String WINDOW_DISTANCE_HINT = "Spread to bring windows closer · Pinch to move them farther away";
    /**
     * The card identifies the gesture mode, the automation that selected it and any mode-switch shortcut.
     * The app renders one picture per rule with the app label and keys it by package, mode and action.
     * {@link #AUTOMATION_CLEAR} discards previously rendered cards.
     */
    static final String AUTOMATION_PREFIX = "automation_gesture~";
    static final String AUTOMATION_CLEAR = AUTOMATION_PREFIX + "clear";
    static final long PICKER_GUIDE_MS = 5000L;
    private GestureNoticePolicy() { }

    static long pickerGuideDuration(long configured) {
        return configured > 0L ? PICKER_GUIDE_MS : configured;
    }

    /** Key for a Home visit from the custom mode named {@code action} (an enum name). */
    static String homeNativeKey(String action) { return HOME_NATIVE_PREFIX + action; }

    /** "Reader gestures resume when you leave INAIR Home." or null for an unknown mode. */
    static String homeNativeLine(String action) {
        String title = "NATIVE".equals(action) || "PROTECTED".equals(action) ? null : title(action);
        return title == null ? null : title + " gestures resume when you leave INAIR Home.";
    }

    static String homeReturnKey(String action) { return HOME_RETURN_PREFIX + action; }

    /** "Switched back to Reader gestures" (pairs with "Switched to Native Air Mouse"), or null. */
    static String homeReturnTitle(String action) {
        if ("WINDOW_DISTANCE".equals(action)) return "Back to Window distance";
        String title = "NATIVE".equals(action) || "PROTECTED".equals(action) ? null : title(action);
        return title == null ? null : "Switched back to " + title + " gestures";
    }

    /** One plain line for every mode: a single action would misdescribe modes with many. */
    static String homeReturnLine(String action) {
        return homeReturnTitle(action) == null ? null : "You left INAIR Home.";
    }

    /** The card for {@code pkg}'s rule in one window mode that switched to {@code action} (an enum name). */
    static String automationKey(String pkg, boolean multi, String action) {
        return AUTOMATION_PREFIX + pkg + "~" + (multi ? "M" : "S") + "~" + action;
    }

    /** "Switched to Media gestures", "Switched to Native Air Mouse", or null for an unknown mode. */
    static String automationTitle(String action) {
        if ("NATIVE".equals(action)) return "Switched to Native Air Mouse";
        if ("WINDOW_DISTANCE".equals(action)) return "Switched to Window distance";
        String title = "PROTECTED".equals(action) ? null : title(action);
        return title == null ? null : "Switched to " + title + " gestures";
    }

    /** A display or 3D display mode automation without a name: "Set by the display connect automation". */
    static String triggerLine(String resultKey, String customName) {
        if (customName != null && !customName.isEmpty()) return "Set by the " + customName + " automation";
        return switch (resultKey) {
            case "toolkit.mode3d.start" -> "Set by the 3D start automation";
            case "toolkit.mode3d.end" -> "Set by the 3D end automation";
            default -> "Set by the display connect automation";
        };
    }

    /** A gesture mode from an app's group: "Set by the Video apps group". */
    static String groupLine(String groupName) {
        return "Set by the " + groupName + " group";
    }

    /** Uses the custom automation name when available and otherwise uses the app label. */
    static String automationLine(String appLabel, String customName) {
        return customName != null && !customName.isEmpty() ? "Set by the " + customName + " automation"
                : "Set by " + appLabel + " automation";
    }

    static String popupReturnKey(String action) { return POPUP_RETURN_PREFIX + action; }

    static String popupReturnLine(String action) {
        return homeReturnTitle(action) == null ? null : "You closed Window Controls.";
    }

    static String shakeReturnKey(String action) { return SHAKE_RETURN_PREFIX + action; }

    static String shakeReturnLine(String action) {
        return homeReturnTitle(action) == null ? null : "You shook the Pod.";
    }

    private static String modeHint(String action) {
        return switch (action) {
            case "NATIVE" -> "Move the Pod to control the cursor";
            case "PROTECTED" -> "Custom gestures are off";
            case "TRACKPAD" -> "One finger moves the cursor";
            case "SCROLL" -> "Drag up/down or left/right";
            case "SWIPE" -> "Drag to swipe content";
            case "DPAD" -> "Swipe to navigate";
            case "MEDIA" -> "Double-tap center to play/pause";
            case "WINDOW_DISTANCE" -> "Spread closer · Pinch farther · Multi-window only";
            case "VOLUME" -> "Swipe up/down to change volume";
            case "READER" -> "Swipe left/right to turn pages";
            case "DRAW" -> "Draw a shape · Hold 2 fingers for 2s to see the list";
            default -> throw new AssertionError();
        };
    }

    static boolean deferModeGuide(String currentKey,String nextKey,boolean physicallyHeld) {
        Content current=content(currentKey);
        if(!physicallyHeld||current==null||!current.held())return false;
        return switch(nextKey==null?"":nextKey) {
            case "native","native_tap_first","native_protected","mode_trackpad","mode_scroll","mode_swipe",
                    "mode_dpad","mode_media","mode_volume","mode_draw","mode_window_distance" -> true;
            default -> false;
        };
    }

    static boolean renewHeldSnapshot(long now,long lastStarted,boolean inFlight,long maxAge) {
        return !inFlight&&now>=0&&maxAge>0
                &&(lastStarted<0||now>=lastStarted&&now-lastStarted>=maxAge/2);
    }

    static boolean retryHeldSnapshotGap(String key,String stage,boolean physicallyHeld) {
        Content value=content(key);
        return physicallyHeld&&value!=null&&value.held()&&"SNAPSHOT_STALE".equals(stage);
    }

    static Content content(String key) {
        if (key == null) return null;
        if("scroll_unavailable".equals(key))return new Content("SCROLL","Scrolling unavailable",
                "Switch modes and try again",false);
        // Draw mode result card and gesture sheet; their pictures are rendered per use by the app.
        if (DRAW_RESULT.equals(key)) return new Content("DRAW", "Drawn gesture", "Draw mode", false);
        // The paged sheet's pictures count as the sheet (same compact fallback, draw_sheet_notice).
        // The sheet stays open after lifting; a swipe up or down closes it.
        if (DRAW_SHEET.equals(key) || DrawSheetPaging.isPage(key)) return new Content("DRAW", "Your gestures", "Swipe up or down to close", false);
        if (NATIVE_TAP_FIRST.equals(key)) return new Content("NATIVE", NATIVE_TAP_TITLE, NATIVE_TAP_HINT, false);
        if (POPUP_HOME_NATIVE.equals(key)) return new Content("NATIVE", HOME_NATIVE_TITLE, POPUP_HOME_NATIVE_LINE, false);
        if (key.startsWith(HOME_NATIVE_PREFIX)) {
            String line = homeNativeLine(key.substring(HOME_NATIVE_PREFIX.length()));
            return line == null ? null : new Content("NATIVE", HOME_NATIVE_TITLE, line, false);
        }
        if (key.startsWith(HOME_RETURN_PREFIX)) {
            String action = key.substring(HOME_RETURN_PREFIX.length());
            String title = homeReturnTitle(action);
            return title == null ? null : new Content(action, title, homeReturnLine(action), false);
        }
        if (key.startsWith(POPUP_RETURN_PREFIX)) {
            String action = key.substring(POPUP_RETURN_PREFIX.length());
            String title = homeReturnTitle(action);
            return title == null ? null : new Content(action, title, popupReturnLine(action), false);
        }
        if (key.startsWith(AUTOMATION_PREFIX)) {
            // automation_gesture~<package>~<S|M>~<ACTION>; the picture holds the app's name, so the text here
            // only has to name the mode (it decides which notices count as this mode's).
            String[] parts = key.substring(AUTOMATION_PREFIX.length()).split("~", -1);
            if (parts.length != 3 || parts[0].isEmpty() || !("S".equals(parts[1]) || "M".equals(parts[1]))) return null;
            String title = automationTitle(parts[2]);
            return title == null ? null : new Content(parts[2], title, "Set by an automation", false);
        }
        if (key.startsWith(SHAKE_RETURN_PREFIX)) {
            String action = key.substring(SHAKE_RETURN_PREFIX.length());
            String title = homeReturnTitle(action);
            return title == null ? null : new Content(action, title, shakeReturnLine(action), false);
        }
        String action = switch (key) {
            case "native" -> "NATIVE";
            case "native_protected" -> "PROTECTED";
            case "mode_trackpad" -> "TRACKPAD";
            case "mode_scroll" -> "SCROLL";
            case "mode_swipe" -> "SWIPE";
            case "mode_dpad" -> "DPAD";
            case "mode_media" -> "MEDIA";
            case "mode_window_distance" -> "WINDOW_DISTANCE";
            case "mode_volume" -> "VOLUME";
            case "mode_reader" -> "READER";
            case "mode_draw" -> "DRAW";
            default -> null;
        };
        boolean held = false;
        int mask = 0;
        if (action == null && key.startsWith("release_")) {
            int end = key.lastIndexOf('_');
            if (end <= 8 || end != key.length() - 2) return null;
            mask = key.charAt(end + 1) - '0';
            action = key.substring(8, end);
            if (mask < 1 || mask > 3 || title(action) == null || "PROTECTED".equals(action)) return null;
            held = true;
        }
        String title = title(action);
        if (title == null) return null;
        String hint = held ? ShortcutReleaseHint.text(mask) : modeHint(action);
        return new Content(action, title + (held ? " · Selected" : ""), hint, held);
    }

    static String title(String action) {
        if (action == null) return null;
        return switch (action) {
            case "NATIVE" -> "Native Air Mouse";
            case "PROTECTED" -> "Native controls";
            case "TRACKPAD" -> "Trackpad";
            case "SCROLL" -> "Scroll";
            case "SWIPE" -> "Swipe";
            case "DPAD" -> "D-pad";
            case "MEDIA" -> "Media";
            case "WINDOW_DISTANCE" -> "Window distance";
            case "VOLUME" -> "Volume";
            case "READER" -> "Reader";
            case "DRAW" -> "Draw";
            default -> null;
        };
    }

    static boolean eligible(String key, String failure, long age, long configured) {
        Content content = content(key);
        return content != null && configured != 0L
                && age >= (content.held() ? FeedbackNoticeRetry.RETRY_DELAY_MS : GestureTextFeedbackPolicy.RICH_GRACE_MS)
                && age < FeedbackNoticeRetry.WINDOW_MS
                && ("NO_CONFIGURATION".equals(failure) || "ROOT_FORMAT_PENDING".equals(failure)
                    || "NO_OBSERVER".equals(failure)
                    || "UNSUPPORTED_STEREO_GEOMETRY".equals(failure));
    }

    /** Caller separately fences the live helper session, callback and request sequence. */
    static boolean current(String key, String latestKey, boolean customActive, String activeMode) {
        Content content = content(key);
        if (content == null || !key.equals(latestKey)) return false;
        if (content.held()) return true; // The current release request owns the pending, not active, mode.
        if ("NATIVE".equals(content.action()) || "PROTECTED".equals(content.action())) return !customActive;
        return customActive && content.action().equals(activeMode);
    }
}
