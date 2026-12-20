package app.inairos.toolkit;

/**
 * Shizuku or Root connected while Toolkit's service is stopped looked ready (green "Connected"), yet no
 * button remap, gesture mode or Window Controls worked. The selected backend's button then reads amber
 * "Connected · Service off" and the service card says to start the service.
 */
final class ServiceStatus {
    static final String BUTTON_LINE = "Connected · Service off";
    static final String CARD_DETAIL = "Tap Start service to use Toolkit controls";

    /** Right after a first setup, for a few seconds. */
    static final String READY = "TOOLKIT IS READY";

    private ServiceStatus() {}

    static String readyDetail(AppPreferences.PrivilegeMode mode) {
        return (mode == AppPreferences.PrivilegeMode.ROOT ? "Root" : "Shizuku") + " connected · Service started";
    }

    /** The selected, connected backend while the service is stopped. */
    static boolean serviceOff(boolean ready, boolean selected, AppPreferences.ControllerState controller) {
        return ready && selected && controller == AppPreferences.ControllerState.STOPPED;
    }
}
