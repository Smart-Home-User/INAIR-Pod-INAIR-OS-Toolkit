package app.inairos.toolkit;

/** Diagnostic classification only. None of these facts grants popup/input ownership. */
final class NativePopupDiagnostics {
    enum FocusRelation { SOURCE, HOST, OUTPUT, OTHER, UNKNOWN }
    enum FocusSurface {
        NOT_QUERIED, OTHER_NATIVE_HOST, INAIR_APP, INAIR_HOME, INAIR_KEYBOARD,
        INAIR_OTHER, NON_INAIR, MISSING, UNAVAILABLE, INAIR_NAVIGATION_BAR,
        INAIR_NOTIFICATION, INAIR_SCREEN_LOCK, INAIR_PROVISION, INAIR_ASSISTANT
    }
    enum DisplayKind { UNKNOWN, BUILT_IN, HDMI, WIRELESS, OVERLAY, VIRTUAL, OTHER }
    enum CloseRequest {
        UNSPECIFIED, USER_TOGGLE, OPEN_REQUEST_CANCELED, PANEL_ACTION, HOME_FORWARDED,
        APP_HIDE_REQUEST, HOST_DISMISSED, TARGET_LOST, INPUT_NOT_READY,
        SURFACE_NOT_READY, POINTER_RECOVERY_FAILED, RAW_INPUT_STOPPED,
        SERVICE_STOPPED, CONTROLLER_DISABLED, HELPER_DESTROYED, PRIVILEGE_FALLBACK,
        PREVIOUS_PROMPT_ENDED, VOICE_QUESTION_ENDED
    }

    private NativePopupDiagnostics() {}

    static FocusRelation relation(NativePopupSession session, int focused) {
        if (session == null || focused < 0) return FocusRelation.UNKNOWN;
        if (focused == session.sourceDisplay()) return FocusRelation.SOURCE;
        if (focused == session.hostDisplay()) return FocusRelation.HOST;
        if (focused == session.outputDisplay()) return FocusRelation.OUTPUT;
        return FocusRelation.OTHER;
    }

    static FocusSurface surface(int type, String name, boolean vendorOwned) {
        if (!vendorOwned) return FocusSurface.NON_INAIR;
        if (type != 5) return FocusSurface.INAIR_OTHER;
        if (InairDisplaySurface.canonicalName(name).equals("virtual_display_system_window"))
            return FocusSurface.OTHER_NATIVE_HOST;
        if (InairDisplaySurface.isApp(name)) return FocusSurface.INAIR_APP;
        if (InairDisplaySurface.isLauncher(name)) return FocusSurface.INAIR_HOME;
        if (InairDisplaySurface.isKeyboard(name)) return FocusSurface.INAIR_KEYBOARD;
        return switch (InairDisplaySurface.canonicalName(name)) {
            case "virtual_display_navigation_bar" -> FocusSurface.INAIR_NAVIGATION_BAR;
            case "virtual_display_notification" -> FocusSurface.INAIR_NOTIFICATION;
            case "virtual_display_screen_lock" -> FocusSurface.INAIR_SCREEN_LOCK;
            case "virtual_display_provision" -> FocusSurface.INAIR_PROVISION;
            case "virtual_display_aiagent" -> FocusSurface.INAIR_ASSISTANT;
            default -> FocusSurface.INAIR_OTHER;
        };
    }

    static DisplayKind displayKind(int type) {
        return switch (type) {
            case 0 -> DisplayKind.UNKNOWN; case 1 -> DisplayKind.BUILT_IN;
            case 2 -> DisplayKind.HDMI; case 3 -> DisplayKind.WIRELESS;
            case 4 -> DisplayKind.OVERLAY; case 5 -> DisplayKind.VIRTUAL;
            default -> DisplayKind.OTHER;
        };
    }
}
