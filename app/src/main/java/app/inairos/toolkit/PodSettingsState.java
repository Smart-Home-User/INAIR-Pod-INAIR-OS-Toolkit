package app.inairos.toolkit;

/** Immutable observations. Rendering this state never reads or changes a display. */
final class PodSettingsState {
    final int brightnessStatus, brightnessPercent;
    final boolean busy, debuggingAwake, utilitiesAwake, remoteControlsAwake;
    /** Widget setup page choices (PageIndicator mode, WidgetScreenshotSettings mode); StatusRowMode. */
    final int indicatorMode, screenshotMode, statusMode, cameraStyle, closeMode;
    /** Android's Low Power Standby: 1 on, 0 off, -1 unknown; and whether Toolkit can change it now. */
    final int lowPowerStandby;
    final boolean standbyChangeable;

    PodSettingsState(int status, int percent, boolean busy, boolean debugging,
            boolean utilities, boolean remote) {
        this(status, percent, busy, debugging, utilities, remote, PageIndicator.ALWAYS, WidgetScreenshotSettings.MODE_ROUND);
    }

    PodSettingsState(int status, int percent, boolean busy, boolean debugging,
            boolean utilities, boolean remote, int indicator, int screenshots) {
        this(status, percent, busy, debugging, utilities, remote, indicator, screenshots, StatusRowMode.ALWAYS);
    }

    PodSettingsState(int status, int percent, boolean busy, boolean debugging,
            boolean utilities, boolean remote, int indicator, int screenshots, int statusRow) {
        this(status, percent, busy, debugging, utilities, remote, indicator, screenshots, statusRow, CameraStyle.FULL);
    }

    PodSettingsState(int status, int percent, boolean busy, boolean debugging, boolean utilities, boolean remote,
            int indicator, int screenshots, int statusRow, int camera) {
        this(status,percent,busy,debugging,utilities,remote,indicator,screenshots,statusRow,camera,WidgetCloseButton.TOUCH);
    }
    PodSettingsState(int status, int percent, boolean busy, boolean debugging, boolean utilities, boolean remote,
            int indicator, int screenshots, int statusRow, int camera, int close) {
        this(status,percent,busy,debugging,utilities,remote,indicator,screenshots,statusRow,camera,close,-1,false);
    }
    PodSettingsState(int status, int percent, boolean busy, boolean debugging, boolean utilities, boolean remote,
            int indicator, int screenshots, int statusRow, int camera, int close, int standby, boolean canChangeStandby) {
        lowPowerStandby = standby == 0 || standby == 1 ? standby : -1;
        standbyChangeable = canChangeStandby && lowPowerStandby >= 0;
        closeMode=close==WidgetCloseButton.ALWAYS ? close : WidgetCloseButton.TOUCH;
        brightnessStatus = status;
        brightnessPercent = percent >= 0 && percent <= 100 ? percent : -1;
        this.busy = busy;
        debuggingAwake = debugging;
        utilitiesAwake = utilities;
        remoteControlsAwake = remote;
        indicatorMode = PageIndicator.sanitize(indicator);
        screenshotMode = screenshots >= WidgetScreenshotSettings.MODE_OFF && screenshots <= WidgetScreenshotSettings.MODE_POD
                ? screenshots : WidgetScreenshotSettings.MODE_ROUND;
        statusMode = StatusRowMode.sanitize(statusRow);
        cameraStyle = CameraStyle.valid(camera);
    }

    PodSettingsState withCamera(int style) {
        return new PodSettingsState(brightnessStatus, brightnessPercent, busy, debuggingAwake, utilitiesAwake,
                remoteControlsAwake, indicatorMode, screenshotMode, statusMode, style,closeMode,lowPowerStandby,standbyChangeable);
    }

    PodSettingsState withClose(int mode) {
        return new PodSettingsState(brightnessStatus,brightnessPercent,busy,debuggingAwake,utilitiesAwake,
                remoteControlsAwake,indicatorMode,screenshotMode,statusMode,cameraStyle,mode,lowPowerStandby,standbyChangeable);
    }

    static PodSettingsState initial() {
        return new PodSettingsState(PodBrightnessPolicy.UNAVAILABLE, -1, false, true, true, true);
    }

    /** Same state with another brightness reading (keeps the awake and Widget setup choices). */
    PodSettingsState withBrightness(int status, int percent, boolean busy) {
        return new PodSettingsState(status, percent, busy, debuggingAwake, utilitiesAwake, remoteControlsAwake,
                indicatorMode, screenshotMode, statusMode, cameraStyle,closeMode,lowPowerStandby,standbyChangeable);
    }

    PodSettingsState withAwake(boolean debugging, boolean utilities, boolean remote) {
        return new PodSettingsState(brightnessStatus, brightnessPercent, busy, debugging, utilities, remote,
                indicatorMode, screenshotMode, statusMode, cameraStyle,closeMode,lowPowerStandby,standbyChangeable);
    }

    PodSettingsState withSetup(int indicator, int screenshots) {
        return new PodSettingsState(brightnessStatus, brightnessPercent, busy, debuggingAwake, utilitiesAwake,
                remoteControlsAwake, indicator, screenshots, statusMode, cameraStyle,closeMode,lowPowerStandby,standbyChangeable);
    }

    /** Same state with another status row mode. */
    PodSettingsState withStatusRow(int statusRow) {
        return new PodSettingsState(brightnessStatus, brightnessPercent, busy, debuggingAwake, utilitiesAwake,
                remoteControlsAwake, indicatorMode, screenshotMode, statusRow, cameraStyle,closeMode,lowPowerStandby,standbyChangeable);
    }

    /** Same state with another Low Power Standby reading. */
    PodSettingsState withStandby(int standby, boolean canChange) {
        return new PodSettingsState(brightnessStatus, brightnessPercent, busy, debuggingAwake, utilitiesAwake,
                remoteControlsAwake, indicatorMode, screenshotMode, statusMode, cameraStyle, closeMode, standby, canChange);
    }

    boolean brightnessAvailable() {
        return !busy && brightnessPercent >= 0
                && (brightnessStatus == PodBrightnessPolicy.OK || brightnessStatus == PodBrightnessPolicy.UNCONFIRMED);
    }

    boolean brightnessResetAvailable() {
        return brightnessAvailable() && brightnessPercent != PodBrightnessPolicy.RESET_PERCENT;
    }

    String brightnessMessage() {
        if (brightnessStatus == PodBrightnessPolicy.UNCONFIRMED)
            return "Change unconfirmed. Check the screen.";
        if (busy) return "Updating brightness…";
        return switch (brightnessStatus) {
            case PodBrightnessPolicy.OK -> "";
            case PodBrightnessPolicy.UNSUPPORTED -> "Brightness control unavailable on this system";
            case PodBrightnessPolicy.DENIED -> "Selected helper cannot change brightness";
            default -> "Connect Shizuku or Root for brightness";
        };
    }
}
