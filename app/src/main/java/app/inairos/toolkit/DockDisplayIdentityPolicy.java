package app.inairos.toolkit;

/** Exact vendor virtual-display identity for the firmware-locked Dock refresh. */
final class DockDisplayIdentityPolicy {
    static final String DOCK_NAME = "vitual_display_navigation_bar";
    static final String HOME_NAME = "vitual_display_launcher";
    private static final String OWNER = "com.duoping.launcher";
    private static final int OWNER_UID = 1000;
    private static final String DOCK_UNIQUE =
            "virtual:com.duoping.launcher,1000,vitual_display_navigation_bar,0";
    private static final String HOME_UNIQUE =
            "virtual:com.duoping.launcher,1000,vitual_display_launcher,0";

    private DockDisplayIdentityPolicy() { }

    static boolean matches(String name, String uniqueId, String ownerPackage,
            int ownerUid, int displayId, boolean dock) {
        return displayId > 0 && OWNER_UID == ownerUid && OWNER.equals(ownerPackage)
                && (dock ? DOCK_NAME.equals(name) && DOCK_UNIQUE.equals(uniqueId)
                        : HOME_NAME.equals(name) && HOME_UNIQUE.equals(uniqueId));
    }

    static boolean distinct(int dockId, int homeId) {
        return dockId > 0 && homeId > 0 && dockId != homeId;
    }
}
