package app.inairos.toolkit;

/**
 * The only permissions the Permissions page can switch for Toolkit itself through Shizuku or Root (pure).
 * Location and Nearby devices are one switch each (granted / taken back together, in one helper call, because Android
 * stops Toolkit as soon as a runtime permission is taken away). Display over other apps is an app op: no restart.
 * Never another app's permissions.
 */
final class ToolkitPermissionSwitches {
    private ToolkitPermissionSwitches() {}

    static final String MICROPHONE = "android.permission.RECORD_AUDIO";
    static final String CAMERA = "android.permission.CAMERA";
    static final String NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS";
    static final String LOCATION = "android.permission.ACCESS_FINE_LOCATION";
    static final String NEARBY = "android.permission.BLUETOOTH_CONNECT";
    static final String SCAN = "android.permission.BLUETOOTH_SCAN";
    static final String OVERLAY = "android.permission.SYSTEM_ALERT_WINDOW";

    /** The permission key a switch sends (one per switch). */
    static boolean switchable(String key) {
        return MICROPHONE.equals(key) || CAMERA.equals(key) || NOTIFICATIONS.equals(key) || LOCATION.equals(key)
                || NEARBY.equals(key) || OVERLAY.equals(key);
    }

    /** The runtime permissions behind a switch, granted or taken back together (empty for the overlay app op). */
    static String[] runtimePermissions(String key) {
        if (LOCATION.equals(key)) return new String[]{"android.permission.ACCESS_COARSE_LOCATION", LOCATION};
        // Scan finds the AnyMote Home IR hub the first time (flagged never-for-location in the manifest).
        if (NEARBY.equals(key)) return new String[]{NEARBY, "android.permission.BLUETOOTH_ADVERTISE", SCAN};
        if (MICROPHONE.equals(key) || CAMERA.equals(key) || NOTIFICATIONS.equals(key)) return new String[]{key};
        return new String[0];
    }

    /** Android stops (and Toolkit's helper restarts) Toolkit when a runtime permission is taken away. */
    static boolean offRestartsToolkit(String key) { return runtimePermissions(key).length > 0; }
}
