package app.inairos.toolkit;

import java.util.List;

/**
 * Actions a drawn gesture can run. The Button Remapping list itself (AppPreferences.ShortcutAction codes through
 * ShortcutActionChoices with source DRAW): the same groups, Single/Multi window choices and notes. Launch app (5)
 * runs in the app with a LaunchTarget; Nothing (6) runs nothing; the rest run in the helper.
 */
final class DrawActions {
    static final int LAUNCH_APP = AppPreferences.ShortcutAction.LAUNCH_APP.code;           // 5
    static final int NOTHING = AppPreferences.ShortcutAction.NONE.code;                    // 6
    /** Runs a saved automation (its key, an app's package or a display trigger's, is the target). */
    static final int RUN_AUTOMATION = AppPreferences.ShortcutAction.RUN_AUTOMATION.code;   // 22
    /** Sends one learned IR button (its target is "ir:3|power", IrSend). */
    static final int SEND_IR = AppPreferences.ShortcutAction.SEND_IR.code;                 // 29
    static final int WINDOW_CONTROLS = AppPreferences.ShortcutAction.WINDOW_CONTROLS.code; // 1
    static final int RECENTER_VIEW = AppPreferences.ShortcutAction.RECENTER_VIEW.code;     // 8
    static final int RECENTER_CURSOR = AppPreferences.ShortcutAction.RECENTER_CURSOR.code; // 9
    static final int APP_FULLSCREEN = AppPreferences.ShortcutAction.TOGGLE_APP_FULLSCREEN.code; // 10
    static final int MAKE_FULLSCREEN = AppPreferences.ShortcutAction.MAKE_APP_FULLSCREEN.code;  // 23
    static final int GO_TO_DESKTOP = AppPreferences.ShortcutAction.GO_TO_DESKTOP.code;          // 24
    static final int APP_DRAWER = AppPreferences.ShortcutAction.APP_DRAWER.code;           // 12
    static final int PLAY_PAUSE = AppPreferences.ShortcutAction.PLAY_PAUSE.code;           // 13
    static final int NEXT_TRACK = AppPreferences.ShortcutAction.NEXT_TRACK.code;           // 14
    static final int PREVIOUS_TRACK = AppPreferences.ShortcutAction.PREVIOUS_TRACK.code;   // 15
    static final int VOLUME_UP = AppPreferences.ShortcutAction.VOLUME_UP.code;             // 16
    static final int VOLUME_DOWN = AppPreferences.ShortcutAction.VOLUME_DOWN.code;         // 17
    static final int MUTE = AppPreferences.ShortcutAction.MUTE.code;                       // 18
    static final int NATIVE_AIR_MOUSE = AppPreferences.ShortcutAction.NATIVE_AIR_MOUSE.code; // 19
    /** Window modes, indexes into a gesture's actions/targets (ExternalShortcutPolicy values). */
    static final int MULTI = ExternalShortcutPolicy.MULTI, SINGLE = ExternalShortcutPolicy.SINGLE;

    private DrawActions() { }

    static List<AppPreferences.ShortcutAction> choices(int mode) {
        return ShortcutActionChoices.slotChoices(mode, ShortcutActionChoices.DRAW);
    }

    /** Offered for a drawn gesture in this window mode. */
    static boolean valid(int mode, int code) {
        if (!ShortcutSlots.valid(mode)) return false;
        for (var item : choices(mode)) if (item.code == code) return true;
        return false;
    }

    /** Media and one-step volume (13-18) are no longer offered for drawn gestures (the Media gesture mode covers
     *  them); gestures saved with one keep working until their action is changed. */
    static boolean retiredMedia(int code) { return code >= PLAY_PAUSE && code <= MUTE; }

    /** A stored gesture may keep this action in this mode: offered now, or a retired media action. */
    static boolean kept(int mode, int code) {
        return valid(mode, code) || (ShortcutSlots.valid(mode) && (retiredMedia(code) || code == TOGGLE_GESTURES));
    }

    /** Runnable in either window mode (what the helper accepts to run). */
    static boolean validAny(int code) { return kept(MULTI, code) || kept(SINGLE, code) || kept(2, code) || kept(3,code); }

    static final int VOICE_ASSISTANT = AppPreferences.ShortcutAction.SYSTEM_ASSISTANT.code;   // 3
    static final int TOGGLE_AI3D = AppPreferences.ShortcutAction.TOGGLE_AI3D.code;           // 11
    static final int TOGGLE_GESTURES = AppPreferences.ShortcutAction.TOGGLE_GESTURES.code;   // 2
    /** 832's slide volume (20) and slide brightness (21) are retired; stored ones become Nothing. */
    static boolean retiredSlide(int code) { return code == 20 || code == 21; }

    /** Launch app (with its target), Voice Assistant (with its assistant choice) and Run automation run in the app. */
    static boolean runsInApp(int code) {
        return code == LAUNCH_APP || code == VOICE_ASSISTANT || code == RUN_AUTOMATION || code == SEND_IR;
    }

    /** A saved automation's key: an app's package or a display trigger's key (both package-shaped). */
    static boolean validAutomationKey(String key) { return key != null && Ai3dRules.packageName(key); }

    static boolean runsInHelper(int code) {
        return validAny(code) && !runsInApp(code) && code != NOTHING;
    }

    static String label(int code) {
        return ShortcutActionChoices.label(AppPreferences.ShortcutAction.fromCode(code), ShortcutActionChoices.DRAW);
    }

    /** 830 stored Draw-only codes 101..107; they are now the shared codes 13..19. The retired slide codes become
     *  Nothing (the gesture keeps its shape). Anything else is unchanged. */
    static int migrate(int code) {
        if (retiredSlide(code)) return NOTHING;
        return code >= 101 && code <= 107 ? code - 101 + PLAY_PAUSE : code;
    }
}
