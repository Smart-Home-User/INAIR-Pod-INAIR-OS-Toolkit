package app.inairos.toolkit;

import android.content.Context;

/** Read-only guide data. Viewing either profile never changes input or saved mappings. */
final class GuideAssignments {
    final boolean external;
    final String context, home, centerHome, centerVolume, volumeHint, bottomHold, topHold,
            leftHold, rightHold;
    final boolean serviceEnabled, screenshotEnabled;

    private GuideAssignments(Context owner, boolean external) {
        this.external = external;
        int mode = external ? WindowSceneControl.currentMode(owner)
                : ExternalShortcutPolicy.UNKNOWN;
        boolean knownMode = external && ExternalShortcutPolicy.validMode(mode);
        context = !external ? "Pod touchscreen only" : knownMode
                ? "External display / Miracast · "
                    + (mode == ExternalShortcutPolicy.SINGLE ? "Single-window" : "Multi-window")
                : "External display / Miracast · window mode unavailable";
        String homeBase = !external ? AppPreferences.getStandaloneHomeAction(owner).label : knownMode
                ? AppPreferences.HomeAction.fromCode(AppPreferences.getExternalActionCode(
                        owner, mode, ExternalShortcutPolicy.LONG_HOME)).label
                : "Check Button & touch remapping";
        String centerHomeBase = !external ? AppPreferences.getCenterHomeAction(owner, false).label
                : knownMode ? AppPreferences.ShortcutAction.fromCode(
                        AppPreferences.getExternalActionCode(owner, mode,
                                ExternalShortcutPolicy.CENTER_HOME)).label
                : "Check Button & touch remapping";
        AppPreferences.ShortcutAction volume = !external
                ? AppPreferences.getCenterVolumeAction(owner, false) : knownMode
                ? AppPreferences.ShortcutAction.fromCode(AppPreferences.getExternalActionCode(
                        owner, mode, ExternalShortcutPolicy.CENTER_VOLUME))
                : AppPreferences.ShortcutAction.NONE;
        String centerVolumeBase = external && !knownMode ? "Check Button & touch remapping"
                : ShortcutActionChoices.label(volume, ShortcutActionChoices.SOURCE_CENTER_VOLUME);
        String bottomHoldBase = knownMode ? AppPreferences.ShortcutAction.fromCode(
                AppPreferences.getExternalActionCode(owner, mode,
                        ExternalShortcutPolicy.BOTTOM_HOLD)).edgeHoldLabel() : "Check Button & touch remapping";
        String topHoldBase = knownMode ? AppPreferences.ShortcutAction.fromCode(
                AppPreferences.getExternalActionCode(owner, mode,
                        ExternalShortcutPolicy.TOP_HOLD)).edgeHoldLabel() : "Check Button & touch remapping";
        String leftHoldBase = knownMode ? AppPreferences.ShortcutAction.fromCode(
                AppPreferences.getExternalActionCode(owner, mode,
                        ExternalShortcutPolicy.LEFT_HOLD)).edgeHoldLabel() : "Check Button & touch remapping";
        String rightHoldBase = knownMode ? AppPreferences.ShortcutAction.fromCode(
                AppPreferences.getExternalActionCode(owner, mode,
                        ExternalShortcutPolicy.RIGHT_HOLD)).edgeHoldLabel() : "Check Button & touch remapping";
        volumeHint = external && (!knownMode || AppPreferences.getExternalActionCode(owner,mode+2,2) != volume.code)
                ? "Open Button & touch remapping to see the 2D and 3D actions for each window mode."
                : switch (volume) {
            case GESTURE_CONTROLS -> "Hold center, briefly press Volume Up for the previous mode or Volume Down for the next mode, then release both.";
            case NATIVE_DEFAULT -> "Short Volume presses use INAIR’s default button behavior.";
            case NONE -> "No custom short action is assigned. The separate service-hold shortcut can still be used when enabled.";
            default -> "This custom short action uses Volume Up. Hold center first, briefly press Volume Up, then release both.";
        };
        home = knownMode ? formats(owner, mode, ExternalShortcutPolicy.LONG_HOME, homeBase) : homeBase;
        centerHome = knownMode ? formats(owner, mode, ExternalShortcutPolicy.CENTER_HOME, centerHomeBase) : centerHomeBase;
        centerVolume = knownMode ? formats(owner, mode, ExternalShortcutPolicy.CENTER_VOLUME, centerVolumeBase) : centerVolumeBase;
        bottomHold = knownMode ? formats(owner, mode, ExternalShortcutPolicy.BOTTOM_HOLD, bottomHoldBase) : bottomHoldBase;
        topHold = knownMode ? formats(owner, mode, ExternalShortcutPolicy.TOP_HOLD, topHoldBase) : topHoldBase;
        leftHold = knownMode ? formats(owner, mode, ExternalShortcutPolicy.LEFT_HOLD, leftHoldBase) : leftHoldBase;
        rightHold = knownMode ? formats(owner, mode, ExternalShortcutPolicy.RIGHT_HOLD, rightHoldBase) : rightHoldBase;
        serviceEnabled = StandbyShortcutSettings.enabled(owner);
        screenshotEnabled = WidgetScreenshotSettings.enabled(owner);
    }

    private static String formats(Context owner, int window, int source, String base) {
        int code = AppPreferences.getExternalActionCode(owner, window + 2, source);
        if (AppPreferences.getExternalActionCode(owner,window,source) == code) return base;
        return "2D · " + base + "  /  3D · " + ShortcutActionChoices.label(
                AppPreferences.ShortcutAction.fromCode(code),source);
    }

    static boolean activeExternal(Context owner) {
        return ExternalDisplayMonitor.isExternalOrMiracastActive(owner);
    }

    static GuideAssignments read(Context owner, boolean external) {
        return new GuideAssignments(owner, external);
    }
}
