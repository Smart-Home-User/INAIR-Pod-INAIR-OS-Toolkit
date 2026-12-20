package app.inairos.toolkit;

import android.content.Context;

import java.util.LinkedHashMap;
import java.util.Map;

/** Pre-renders all controller text in the regular app process for the shell/root helper. */
final class ControllerFeedbackAssets {
    static final String MODE_DPAD = "mode_dpad";
    static final String MODE_TRACKPAD = "mode_trackpad";
    static final String MODE_SCROLL = "mode_scroll";
    static final String SCROLL_UNAVAILABLE = "scroll_unavailable";
    static final String MODE_MEDIA = "mode_media";
    static final String MODE_WINDOW_DISTANCE = "mode_window_distance";
    static final String MODE_VOLUME = "mode_volume";
    static final String MODE_SWIPE = "mode_swipe";
    static final String MODE_READER = "mode_reader";
    /** Reader's accent: a warm page orange, apart from Volume's amber. */
    static final int READER_ACCENT = 0xFFFFA36C;
    /** Draw mode. */
    static final String MODE_DRAW = "mode_draw";
    static final int DRAW_ACCENT = 0xFF7FD4FF;
    static final String NATIVE = "native";
    static final String NATIVE_PROTECTED = "native_protected";
    static final String DPAD_ARMED = "dpad_armed";
    static final String DISPLAY_DPAD = "display_dpad";
    static final String DISPLAY_POINTER = "display_pointer";
    static final String DISPLAY_APPLIED = "display_applied";
    static final String DISPLAY_3DOF_REQUESTED = "display_3dof_requested";
    static final String DISPLAY_3DOF_UNCONFIRMED = "display_3dof_unconfirmed";
    static final String DISPLAY_APPLY_FAILED = "display_apply_failed";
    static final String DISPLAY_UNCONFIRMED = "display_unconfirmed";
    static final String WIDGETS_DISABLED = "widgets_disabled";
    static final String SERVICE_STOPPED = "service_stopped";
    static final String START_FAILED = "service_start_failed";
    static final String STARTING = "service_starting";
    static final String STARTED = "service_started";
    static final String STOP_ARMED = "service_stop_armed";
    static final String RECENTER_LIFT = "release_view_recenter_1";
    static final String RECENTER_REQUESTED = "view_recenter_requested";
    static final String RECENTER_UNAVAILABLE = "view_recenter_unavailable";

    static final String AI3D_ON = "ai3d_on";
    static final String AI3D_OFF = "ai3d_off";
    static final String AI3D_REQUIRES_3D = "ai3d_requires_3d";
    static final String AI3D_BUSY = "ai3d_busy";
    static final String AI3D_UNAVAILABLE = "ai3d_unavailable";
    static final String AI3D_UNKNOWN = "ai3d_unknown";
    // An action that needs another mode says which mode and how to switch, from every source.
    static final String AI3D_NEEDS_APP = "ai3d_needs_app";
    static final String AI3D_MODE_UNKNOWN = "ai3d_mode_unknown";
    static final String RECENTER_NEEDS_MULTI = "recenter_needs_multi";
    static final String FULLSCREEN_NEEDS_MULTI = "fullscreen_needs_multi";
    static final String FULLSCREEN_NEEDS_APP = "fullscreen_needs_app";
    // Make app fullscreen and Go to desktop say why nothing changed.
    static final String ALREADY_FULLSCREEN = "already_fullscreen";
    static final String OTHER_FULLSCREEN = "other_fullscreen";
    static final String NOT_FULLSCREEN = "not_fullscreen";
    // The window position actions say why nothing moved.
    static final String WINDOW_NEEDS_MULTI = "window_position_needs_multi";
    static final String WINDOW_NEEDS_APP = "window_position_needs_app";
    static final String WINDOW_FULLSCREEN = "window_position_fullscreen";

    private ControllerFeedbackAssets() {}

    static Map<String, byte[]> render(Context context) {
        Map<String, byte[]> assets = new LinkedHashMap<>();
        putMode(assets, context, CircularGestureView.Mode.TRACKPAD, PodUi.CYAN);
        putMode(assets, context, CircularGestureView.Mode.DPAD, PodUi.CYAN);
        putMode(assets, context, CircularGestureView.Mode.SCROLL, PodUi.SUCCESS);
        putMode(assets, context, CircularGestureView.Mode.MEDIA, PodUi.VIOLET);
        putMode(assets, context, CircularGestureView.Mode.VOLUME, PodUi.WARNING);
        putMode(assets, context, CircularGestureView.Mode.SWIPE, 0xFFFF8FD1);
        putMode(assets, context, CircularGestureView.Mode.READER, READER_ACCENT);
        putMode(assets, context, CircularGestureView.Mode.DRAW, DRAW_ACCENT);
        assets.put(NATIVE, ModeChipRenderer.renderGestureGuide(context,
                "Native Air Mouse", GestureIconRenderer.Type.AIR_MOUSE,
                new String[]{"Move the Pod to control the cursor.",
                        "If air movement doesn’t respond, tap the Pod screen once."}, PodUi.CYAN, "Active"));
        // Red, and it stays until the Pod screen is touched (NativeTapReminder). It says why.
        assets.put(GestureNoticePolicy.NATIVE_TAP_FIRST, ModeChipRenderer.renderGestureGuide(context,
                GestureNoticePolicy.NATIVE_TAP_TITLE, GestureIconRenderer.Type.AIR_MOUSE,
                new String[]{GestureNoticePolicy.NATIVE_TAP_WHY,
                        GestureNoticePolicy.NATIVE_TAP_THEN}, PodUi.ERROR, "Waiting"));
        assets.put(NATIVE_PROTECTED, ModeChipRenderer.render(context,
                "Custom gestures off · Native controls",
                "Connect an external display or start Pod Miracast", PodUi.WARNING));
        assets.put(DPAD_ARMED, ModeChipRenderer.render(context,
                "D-pad · Tap again for OK", "Tap the center of the Pod screen", PodUi.WARNING));
        assets.put(DISPLAY_DPAD, ModeChipRenderer.render(context,
                "Window controls · Touchscreen D-pad",
                "Swipe to move · double-tap center for OK", PodUi.CYAN));
        assets.put(DISPLAY_POINTER, ModeChipRenderer.render(context,
                "Window controls · Native Air Mouse",
                "Move the cursor and click the popup normally", PodUi.CYAN));
        assets.put(DISPLAY_APPLIED, ModeChipRenderer.render(context,
                "Display settings applied", "Native Air Mouse restored", PodUi.SUCCESS));
        assets.put(DISPLAY_3DOF_REQUESTED, ModeChipRenderer.render(context,
                "3DoF requested", "If head tracking is inactive, reconnect XR glasses",
                PodUi.CYAN));
        assets.put(DISPLAY_3DOF_UNCONFIRMED, ModeChipRenderer.render(context,
                "3DoF not confirmed", "Reconnect XR glasses and check head tracking",
                PodUi.WARNING));
        assets.put(DISPLAY_APPLY_FAILED, ModeChipRenderer.render(context,
                "Layout not applied", "INAIR Space did not change the stream size",
                PodUi.WARNING));
        assets.put(DISPLAY_UNCONFIRMED, ModeChipRenderer.render(context,
                "Display mode not confirmed", "Check the display mode in INAIR Settings",
                PodUi.WARNING));
        assets.put(WIDGETS_DISABLED, ModeChipRenderer.render(context,
                "Widget Deck is disabled",
                "Enable Widget Deck in INAIR OS Toolkit", PodUi.WARNING));
        assets.put(SERVICE_STOPPED, ModeChipRenderer.render(context,
                "Toolkit service stopped",
                "Native INAIR controls restored", PodUi.ERROR));
        assets.put(SERVICE_STOPPED + "_pod", ModeChipRenderer.renderPodHint(
                "Toolkit service stopped", "Native INAIR controls restored"));
        assets.put(START_FAILED, ModeChipRenderer.render(context,
                "Toolkit could not start",
                "Open Toolkit and press Start service", PodUi.WARNING));
        assets.put(STOP_ARMED, ModeChipRenderer.render(context,
                "Ready to stop Toolkit", "Release finger and Volume to stop", PodUi.WARNING));
        assets.put(RECENTER_LIFT, ModeChipRenderer.render(context,
                "Recenter view", "Lift your finger to recenter", PodUi.CYAN));
        for (int step = 0; step < 4; step++)
            assets.put(BottomRecenterFeedbackPolicy.progressKey(step),
                    ModeChipRenderer.renderRecenterProgress(context, step));
        for (int step = 0; step < 4; step++)
            putCompactRecenter(assets, context, BottomRecenterFeedbackPolicy.progressKey(step),
                    "Hold for 2 seconds to recenter");
        putCompactRecenter(assets, context, RECENTER_LIFT,
                "Lift your finger to recenter");
        for (boolean top : new boolean[] {false, true}) {
            String location = top ? "Top-center shortcut" : "Bottom-center shortcut";
            String lift = top ? EdgeHoldFeedbackPolicy.TOP_LIFT
                    : EdgeHoldFeedbackPolicy.BOTTOM_LIFT;
            assets.put(lift, ModeChipRenderer.render(context, location,
                    "Lift your finger to run the assigned action", PodUi.CYAN));
            putCompactEdge(assets, context, lift, location,
                    "Lift to run assigned action");
            for (int step = 0; step < 4; step++) {
                String key = EdgeHoldFeedbackPolicy.progressKey(top, step);
                assets.put(key, ModeChipRenderer.renderEdgeHoldProgress(context, top, step));
                putCompactEdge(assets, context, key, location,
                        "Hold for 2 seconds, then lift");
            }
        }
        for (boolean right : new boolean[] {false, true}) {
            String location = right ? "Right-center shortcut" : "Left-center shortcut";
            String lift = right ? EdgeHoldFeedbackPolicy.RIGHT_LIFT
                    : EdgeHoldFeedbackPolicy.LEFT_LIFT;
            assets.put(lift, ModeChipRenderer.render(context, location,
                    "Lift your finger to run the assigned action", PodUi.CYAN));
            putCompactEdge(assets, context, lift, location, "Lift to run assigned action");
            for (int step = 0; step < 4; step++) {
                String key = EdgeHoldFeedbackPolicy.sideProgressKey(right, step);
                assets.put(key, ModeChipRenderer.renderSideHoldProgress(context, right, step));
                putCompactEdge(assets, context, key, location, "Hold for 2 seconds, then lift");
            }
        }
        assets.put(RECENTER_REQUESTED, ModeChipRenderer.render(context,
                "Recentering view", "Your windows keep their places", PodUi.SUCCESS));
        assets.put(RECENTER_UNAVAILABLE, ModeChipRenderer.render(context,
                "Recenter unavailable", "Use XR multi-window with Toolkit active", PodUi.WARNING));
        assets.put(AI3D_ON, ModeChipRenderer.render(context,
                "AI 3D on", "This app now shows in AI 3D", PodUi.SUCCESS));
        assets.put(AI3D_OFF, ModeChipRenderer.render(context,
                "AI 3D off", "This app is back to its normal picture", PodUi.SUCCESS));
        assets.put(AI3D_REQUIRES_3D, ModeChipRenderer.render(context,
                "Toggle AI 3D needs 3D display mode", "Switch to 3D in Window / Display Controls", PodUi.WARNING));
        // The other wrong-mode notices.
        assets.put(AI3D_NEEDS_APP, ModeChipRenderer.render(context,
                "Toggle AI 3D works on app windows", "Focus an app first, not Toolkit or INAIR's own apps", PodUi.WARNING));
        assets.put(AI3D_MODE_UNKNOWN, ModeChipRenderer.render(context,
                "Display mode not confirmed", "Make sure Window / Display Controls shows 3D, then try again", PodUi.WARNING));
        assets.put(RECENTER_NEEDS_MULTI, ModeChipRenderer.render(context,
                "Recenter view needs XR multi-window", "Switch to multi-window in Window / Display Controls", PodUi.WARNING));
        assets.put(FULLSCREEN_NEEDS_MULTI, ModeChipRenderer.render(context,
                "App fullscreen needs XR multi-window", "Switch to multi-window in Window / Display Controls", PodUi.WARNING));
        assets.put(FULLSCREEN_NEEDS_APP, ModeChipRenderer.render(context,
                "App fullscreen works on app windows", "Focus an app window first", PodUi.WARNING));
        assets.put(ALREADY_FULLSCREEN, ModeChipRenderer.render(context,
                "Already fullscreen", "Go to desktop takes it back", PodUi.CYAN));
        assets.put(OTHER_FULLSCREEN, ModeChipRenderer.render(context,
                "Another app is fullscreen", "Go to desktop first, then try again", PodUi.WARNING));
        assets.put(NOT_FULLSCREEN, ModeChipRenderer.render(context,
                "No app is fullscreen", "You're already on the desktop", PodUi.CYAN));
        // Recording asks before a tap throws something away, like D-pad's "Tap center again for OK".
        assets.put(GestureNoticePolicy.DRAW_CONFIRM_RETRY, ModeChipRenderer.render(context,
                DrawGesturesActivity.RETRY_ARMED, "Your last drawing is removed", PodUi.WARNING));
        assets.put(GestureNoticePolicy.DRAW_CONFIRM_STOP, ModeChipRenderer.render(context,
                DrawGesturesActivity.STOP_ARMED_TITLE, "Nothing is saved yet", PodUi.WARNING));
        // Test gestures asks too.
        assets.put(GestureNoticePolicy.DRAW_CONFIRM_CLEAR, ModeChipRenderer.render(context,
                DrawGesturesActivity.TEST_CLEAR_ARMED, "Your test drawing is cleared", PodUi.WARNING));
        assets.put(GestureNoticePolicy.DRAW_CONFIRM_END, ModeChipRenderer.render(context,
                DrawGesturesActivity.TEST_STOP_ARMED, "Native Air Mouse comes back", PodUi.WARNING));
        assets.put(WINDOW_NEEDS_MULTI, ModeChipRenderer.render(context,
                "Window position needs XR multi-window", "Switch to multi-window in Window / Display Controls",
                PodUi.WARNING));
        assets.put(WINDOW_NEEDS_APP, ModeChipRenderer.render(context,
                "Window position works on app windows", "Focus an app window first", PodUi.WARNING));
        assets.put(WINDOW_FULLSCREEN, ModeChipRenderer.render(context,
                "An app is fullscreen", "Go to desktop first, then try again", PodUi.WARNING));
        assets.put(AI3D_BUSY, ModeChipRenderer.render(context,
                "AI 3D is busy", "Wait for the current change to finish", PodUi.WARNING));
        assets.put(AI3D_UNAVAILABLE, ModeChipRenderer.render(context,
                "AI 3D unavailable", "Focus a supported app and try again", PodUi.WARNING));
        assets.put(AI3D_UNKNOWN, ModeChipRenderer.render(context,
                "AI 3D state not confirmed", "Check the active app before trying again", PodUi.WARNING));
        assets.put(pendingKey(null), ModeChipRenderer.render(context,
                "Selected · Native Air Mouse",
                "Release finger and Volume to activate", PodUi.WARNING));
        String[] actions = {"NATIVE", "TRACKPAD", "SCROLL", "SWIPE", "DPAD", "MEDIA", "WINDOW_DISTANCE", "VOLUME", "READER", "DRAW", "STOP", "START"};
        for (String action : actions) {
            String title = action.equals("STOP") ? "Ready to stop Toolkit"
                    : action.equals("START") ? "Ready to start Toolkit"
                    : GestureNoticePolicy.title(action) + " selected";
            for (int mask = 1; mask <= 3; mask++) {
                assets.put(ShortcutReleaseHint.key(action, mask), ModeChipRenderer.render(context,
                        title, ShortcutReleaseHint.text(mask), PodUi.WARNING));
                assets.put(ShortcutReleaseHint.key(action, mask) + "_pod",
                        ModeChipRenderer.renderPodHint(title, ShortcutReleaseHint.text(mask)));
            }
        }
        for (int step = 1; step <= 3; step++) {
            assets.put("hold_progress_" + step, ModeChipRenderer.renderCountdown(context, step, false));
            assets.put("hold_progress_" + step + "_pod", ModeChipRenderer.renderCountdown(context, step, true));
        }
        // Replace pending mode-only hints with the same guide used on activation.
        // STOP/START retain their dedicated countdown and release-only feedback.
        for (CircularGestureView.Mode mode : CircularGestureView.Mode.values()) {
            int accent = switch (mode) {
                case TRACKPAD, DPAD, WINDOW_DISTANCE -> PodUi.CYAN;
                case SCROLL -> PodUi.SUCCESS;
                case MEDIA -> PodUi.VIOLET;
                case VOLUME -> PodUi.WARNING;
                case SWIPE -> 0xFFFF8FD1;
                case READER -> READER_ACCENT;
                case DRAW -> DRAW_ACCENT;
            };
            putMode(assets, context, mode, accent);
        }
        for (int mask = 1; mask <= 3; mask++) {
            assets.put(ShortcutReleaseHint.key("NATIVE", mask), ModeChipRenderer.renderGestureGuide(context,
                    "Native Air Mouse · Selected", GestureIconRenderer.Type.AIR_MOUSE,
                    new String[]{"Move the Pod to control the cursor.",
                            "If air movement doesn’t respond, tap the Pod screen once."}, PodUi.WARNING, ShortcutReleaseHint.text(mask)));
        }
        for (int step = 0; step <= 2; step++) {
            assets.put("start_progress_" + step, ModeChipRenderer.renderCountdown(context,
                    "Hold to start Toolkit", .9f - step * .3f, .9f, false));
            assets.put("start_progress_" + step + "_pod", ModeChipRenderer.renderCountdown(context,
                    "Hold to start Toolkit", .9f - step * .3f, .9f, true));
        }
        String[][] startup = {{STARTING, "Starting Toolkit…", "This can take a few seconds"},
                {STARTED, "Toolkit started", "Gestures and shortcuts are ready"},
                {START_FAILED, "Toolkit could not start", "Open Toolkit and press Start service"}};
        for (String[] item : startup) {
            assets.put(item[0], ModeChipRenderer.render(context, item[1], item[2],
                    item[0].equals(STARTED) ? PodUi.SUCCESS : PodUi.WARNING));
            assets.put(item[0] + "_pod", ModeChipRenderer.renderPodHint(item[1], item[2]));
        }
        String[][] confirmations = {
                {"DPAD_help", "D-pad · Back", "Release, then hold center again to go back"},
                {"MEDIA_help", "Media · Stop", "Release, then hold center again to stop playback"},
                {"VOLUME_help", "Volume", "Double-tap center to mute/unmute\nHolding center does not mute"},
                {"MEDIA_tap", "Media", "Tap center again to play/pause"},
                {"MEDIA_again", "Media · Stop", "Hold center again to stop playback (if supported)"},
                {"MEDIA_holding", "Media · Stop", "Keep holding center to confirm Stop"},
                {"MEDIA_mismatch", "Media", "Sequence cancelled · release and start again"},
                {"MEDIA_hold", "Media", "Release to stop playback (if supported)"},
                {"VOLUME_tap", "Volume", "Tap again to mute/unmute"},
                {"VOLUME_mismatch", "Volume", "Sequence cancelled · release and tap twice"},
                {"DPAD_tap", "D-pad", "Tap center again for OK"},
                {"DPAD_again", "D-pad · Back", "Hold center again to go back"},
                {"DPAD_holding", "D-pad · Back", "Keep holding center to confirm Back"},
                {"DPAD_mismatch", "D-pad", "Sequence cancelled · release and start again"},
                {"DPAD_hold", "D-pad", "Release to go back"},
                {"READER_help", "Reader", "Slide up/down to zoom\nOr release, then hold again for Back"},
                {"READER_tap", "Reader", "Tap center again to tap the page"},
                {"READER_again", "Reader · Back", "Hold center again to go back"},
                {"READER_holding", "Reader · Back", "Keep holding center to confirm Back"},
                {"READER_mismatch", "Reader", "Sequence cancelled · release and start again"},
                {"READER_hold", "Reader", "Release to go back"}
        };
        for (String[] item : confirmations) {
            assets.put("center_" + item[0], ModeChipRenderer.render(context, item[1], item[2], PodUi.WARNING));
            assets.put("center_" + item[0] + "_pod", ModeChipRenderer.renderPodHint(item[1], item[2]));
        }
        // One fixed key-to-content map for completed and pending modes. Do not
        // fall back to the previous active mode while a new selection is held.
        assets.put(SCROLL_UNAVAILABLE,ModeChipRenderer.render(context,
                "Scrolling unavailable","Switch modes and try again",PodUi.WARNING));
        for (String key : new String[]{NATIVE, GestureNoticePolicy.NATIVE_TAP_FIRST, NATIVE_PROTECTED, MODE_TRACKPAD, MODE_SCROLL, SCROLL_UNAVAILABLE,
                MODE_SWIPE, MODE_DPAD, MODE_MEDIA, MODE_WINDOW_DISTANCE, MODE_VOLUME, MODE_READER, MODE_DRAW}) putCompact(assets, context, key);
        for (CircularGestureView.Mode mode : CircularGestureView.Mode.values()) {
            assets.put(homeNativeKey(mode), ModeChipRenderer.renderGestureGuide(context,
                    GestureNoticePolicy.HOME_NATIVE_TITLE, GestureIconRenderer.Type.AIR_MOUSE,
                    new String[]{homeNativeLine(mode)}, PodUi.CYAN));
            putCompact(assets, context, homeNativeKey(mode));
            // Back from INAIR Home, a short card instead of the full guide.
            String back = GestureNoticePolicy.homeReturnKey(mode.name());
            assets.put(back, ModeChipRenderer.renderGestureGuide(context,
                    GestureNoticePolicy.homeReturnTitle(mode.name()), modeIcon(mode),
                    new String[]{GestureNoticePolicy.homeReturnLine(mode.name())}, modeAccent(mode)));
            putCompact(assets, context, back);
            // The same card after Window Controls closes.
            String closed = GestureNoticePolicy.popupReturnKey(mode.name());
            assets.put(closed, ModeChipRenderer.renderGestureGuide(context,
                    GestureNoticePolicy.homeReturnTitle(mode.name()), modeIcon(mode),
                    new String[]{GestureNoticePolicy.popupReturnLine(mode.name())}, modeAccent(mode)));
            putCompact(assets, context, closed);
            // The same card after a Pod shake; only Trackpad mode switches back (its mouse turns INAIR's
            // Pod-motion pointer off again).
            if (mode == CircularGestureView.Mode.TRACKPAD) {
                String shaken = GestureNoticePolicy.shakeReturnKey(mode.name());
                assets.put(shaken, ModeChipRenderer.renderGestureGuide(context,
                        GestureNoticePolicy.homeReturnTitle(mode.name()), modeIcon(mode),
                        new String[]{GestureNoticePolicy.shakeReturnLine(mode.name())}, modeAccent(mode)));
                putCompact(assets, context, shaken);
            }
        }
        // Window Controls closed on INAIR Home with no app windows: stays in Native Air Mouse.
        assets.put(GestureNoticePolicy.POPUP_HOME_NATIVE, ModeChipRenderer.renderGestureGuide(context,
                GestureNoticePolicy.HOME_NATIVE_TITLE, GestureIconRenderer.Type.AIR_MOUSE,
                new String[]{GestureNoticePolicy.POPUP_HOME_NATIVE_LINE}, PodUi.CYAN));
        putCompact(assets, context, GestureNoticePolicy.POPUP_HOME_NATIVE);
        for (String action : new String[]{"NATIVE", "TRACKPAD", "SCROLL", "SWIPE", "DPAD", "MEDIA", "WINDOW_DISTANCE", "VOLUME", "READER", "DRAW"})
            for (int mask = 1; mask <= 3; mask++) putCompact(assets, context, ShortcutReleaseHint.key(action, mask));
        return assets;
    }

    /**
     * The card identifies the gesture mode, the automation that selected it and any mode-switch shortcut.
     * The compact notice uses key + "_notice". Returns null if rendering fails.
     */
    static Map<String, byte[]> automationCard(Context context, String key, String action, String setBy,
            String shortcut) {
        String title = GestureNoticePolicy.automationTitle(action);
        if (title == null) return null;
        CircularGestureView.Mode mode = null;
        for (CircularGestureView.Mode candidate : CircularGestureView.Mode.values())
            if (candidate.name().equals(action)) mode = candidate;
        if (mode == null && !"NATIVE".equals(action)) return null;
        GestureIconRenderer.Type icon = mode == null ? GestureIconRenderer.Type.AIR_MOUSE : modeIcon(mode);
        int accent = mode == null ? PodUi.CYAN : modeAccent(mode);
        String[] lines = shortcut == null || shortcut.isEmpty() ? new String[]{setBy} : new String[]{setBy, shortcut};
        Map<String, byte[]> out = new LinkedHashMap<>();
        try {
            out.put(key, ModeChipRenderer.renderGestureGuide(context, title, icon, lines, accent));
            out.put(key + "_notice", CompactGestureNoticeRenderer.render(context, title, setBy, icon, accent));
        } catch (RuntimeException unavailable) {
            return out.isEmpty() ? null : out;  // the rich card alone still works; without it, the plain mode card shows
        }
        return out;
    }

    private static void putCompact(Map<String, byte[]> assets, Context context, String key) {
        byte[] notice = compactNotice(context, key);
        if (notice != null) assets.put(key + "_notice", notice);
    }

    /** Compact notice artwork for {@code key}, or null; also drives the app-side style preview. */
    static byte[] compactNotice(Context context, String key) {
        GestureNoticePolicy.Content content = GestureNoticePolicy.content(key);
        if (content == null) return null;
        GestureIconRenderer.Type icon = switch (content.action()) {
            case "TRACKPAD" -> GestureIconRenderer.Type.POINTER;
            case "SCROLL" -> GestureIconRenderer.Type.SCROLL;
            case "SWIPE" -> GestureIconRenderer.Type.SWIPE;
            case "DPAD" -> GestureIconRenderer.Type.DPAD;
            case "MEDIA" -> GestureIconRenderer.Type.MEDIA;
            case "WINDOW_DISTANCE" -> GestureIconRenderer.Type.WINDOW_DISTANCE;
            case "VOLUME" -> GestureIconRenderer.Type.VOLUME;
            case "READER" -> GestureIconRenderer.Type.READER;
            case "DRAW" -> GestureIconRenderer.Type.DRAW;
            default -> GestureIconRenderer.Type.AIR_MOUSE;
        };
        int accent = GestureNoticePolicy.NATIVE_TAP_FIRST.equals(key) ? PodUi.ERROR  // Red until tapped
                : content.held()||SCROLL_UNAVAILABLE.equals(key) ? PodUi.WARNING : switch (content.action()) {
            case "SCROLL" -> PodUi.SUCCESS;
            case "SWIPE" -> 0xFFFF8FD1;
            case "MEDIA" -> PodUi.VIOLET;
            case "READER" -> READER_ACCENT;
            case "DRAW" -> DRAW_ACCENT;
            case "VOLUME", "PROTECTED" -> PodUi.WARNING;
            default -> PodUi.CYAN;
        };
        try { return CompactGestureNoticeRenderer.render(context, content.title(), content.hint(), icon, accent); }
        catch (RuntimeException unavailable) { return null; /* Keep all original rich/Pod assets when the fallback cannot render. */ }
    }

    private static void putCompactRecenter(Map<String, byte[]> assets, Context context,
            String key, String hint) {
        try {
            assets.put(key + "_notice", CompactGestureNoticeRenderer.render(context,
                    "Recenter view", hint, GestureIconRenderer.Type.POINTER, PodUi.CYAN));
        } catch (RuntimeException unavailable) {
            // The rich image and the recenter action remain available.
        }
    }

    private static void putCompactEdge(Map<String, byte[]> assets, Context context,
            String key, String title, String hint) {
        try {
            assets.put(key + "_notice", CompactGestureNoticeRenderer.render(context,
                    title, hint, GestureIconRenderer.Type.POINTER, PodUi.CYAN));
        } catch (RuntimeException unavailable) {
            // Rich artwork remains available if compact rendering fails.
        }
    }

    /** A Home tap in a custom mode borrows Native Air Mouse for INAIR Home. */
    static String homeNativeKey(CircularGestureView.Mode mode) {
        return GestureNoticePolicy.homeNativeKey(mode.name());
    }

    /** "Reader gestures resume when you leave INAIR Home." */
    static String homeNativeLine(CircularGestureView.Mode mode) {
        return GestureNoticePolicy.homeNativeLine(mode.name());
    }

    static String pendingKey(CircularGestureView.Mode mode) {
        return "pending_" + (mode == null ? NATIVE : modeKey(mode));
    }

    static String modeKey(CircularGestureView.Mode mode) {
        return switch (mode) {
            case TRACKPAD -> MODE_TRACKPAD;
            case SCROLL -> MODE_SCROLL;
            case MEDIA -> MODE_MEDIA;
            case WINDOW_DISTANCE -> MODE_WINDOW_DISTANCE;
            case VOLUME -> MODE_VOLUME;
            case SWIPE -> MODE_SWIPE;
            case READER -> MODE_READER;
            case DRAW -> MODE_DRAW;
            default -> MODE_DPAD;
        };
    }

    /** Full guide artwork for one mode, as the Pod shows it; also drives the app-side style preview. */
    static byte[] modeGuide(Context context, CircularGestureView.Mode mode, int accent) {
        return ModeChipRenderer.renderGestureGuide(context, modeTitle(mode), modeIcon(mode), modeRows(mode), accent);
    }

    private static String modeTitle(CircularGestureView.Mode mode) {
        return GestureNoticePolicy.title(mode.name());
    }

    private static String[] modeRows(CircularGestureView.Mode mode) {
        return switch (mode) {
            case TRACKPAD -> new String[]{"One finger — Move cursor", "Tap — Click",
                    "Hold, then lift — Right-click", "Hold, then move — Drag",
                    "Two-finger swipe — Swipe content", "Two-finger pinch in or out — Zoom at the window center"};
            case SCROLL -> new String[]{"Swipe up/down — Scroll the area you start in: left, center or right", "Swipe left/right — Scroll the focused window", "Hold near an edge — Continue scrolling",
                    "Move inward or lift — Stop repeating"};
            case SWIPE -> new String[]{"Drag — Swipe content as you move", "Flick and lift — Keep scrolling after you lift",
                    "Two-finger pinch in or out — Zoom at the window center"};
            case DPAD -> new String[]{"Swipe and hold — Navigate and repeat", "Tap center twice — OK",
                    "Hold, release, hold center again — Back", "Two-finger tap — More options (long-press OK)"};
            case MEDIA -> new String[]{"Double-tap center — Play or pause",
                    "Hold, release, hold again — Stop (if supported)", "Swipe up/down — Change track"};
            case WINDOW_DISTANCE -> new String[]{"Spread two fingers to bring windows closer", "Pinch two fingers to move windows farther away",
                    "Hold to keep moving. Lift either finger to stop."};
            case VOLUME -> new String[]{"Swipe or hold up — Raise volume", "Swipe or hold down — Lower volume",
                    "Double-tap center — Mute or unmute"};
            case READER -> new String[]{"Swipe left / right — Next / previous page",
                    "Swipe and hold — Keep turning pages", "Swipe up or down — Scroll",
                    "Hold center, then slide up/down — Zoom", "Double-tap center — Tap the page",
                    "Hold, release, hold center again — Back"};
            case DRAW -> new String[]{"Draw a shape, then lift — Run its action",
                    "One or more fingers — The finger count is part of the shape",
                    "Hold 2 fingers for 2s — Show your gestures",
                    "Record shapes in Toolkit > Custom gestures > Draw"};  // The modes page's title
        };
    }

    private static int modeAccent(CircularGestureView.Mode mode) {
        return switch (mode) {
            case TRACKPAD, DPAD, WINDOW_DISTANCE -> PodUi.CYAN;
            case SCROLL -> PodUi.SUCCESS;
            case MEDIA -> PodUi.VIOLET;
            case VOLUME -> PodUi.WARNING;
            case SWIPE -> 0xFFFF8FD1;
            case READER -> READER_ACCENT;
            case DRAW -> DRAW_ACCENT;
        };
    }

    private static GestureIconRenderer.Type modeIcon(CircularGestureView.Mode mode) {
        return switch (mode) {
            case TRACKPAD -> GestureIconRenderer.Type.POINTER;
            case SCROLL -> GestureIconRenderer.Type.SCROLL;
            case SWIPE -> GestureIconRenderer.Type.SWIPE;
            case DPAD -> GestureIconRenderer.Type.DPAD;
            case MEDIA -> GestureIconRenderer.Type.MEDIA;
            case WINDOW_DISTANCE -> GestureIconRenderer.Type.WINDOW_DISTANCE;
            case VOLUME -> GestureIconRenderer.Type.VOLUME;
            case READER -> GestureIconRenderer.Type.READER;
            case DRAW -> GestureIconRenderer.Type.DRAW;
        };
    }

    private static void putMode(Map<String, byte[]> assets, Context context,
            CircularGestureView.Mode mode, int accent) {
        String[] rows = modeRows(mode);
        GestureIconRenderer.Type icon = modeIcon(mode);
        String title = modeTitle(mode);
        assets.put(modeKey(mode), modeGuide(context, mode, accent));
        for (int mask = 1; mask <= 3; mask++) {
            assets.put(ShortcutReleaseHint.key(mode.name(), mask), ModeChipRenderer.renderGestureGuide(context,
                    title + " · Selected", icon, rows, PodUi.WARNING, ShortcutReleaseHint.text(mask)));
        }
        assets.put(pendingKey(mode), ModeChipRenderer.render(context,
                "SELECTED · " + mode.label,
                "Release finger and Volume to activate", PodUi.WARNING));
    }
}
