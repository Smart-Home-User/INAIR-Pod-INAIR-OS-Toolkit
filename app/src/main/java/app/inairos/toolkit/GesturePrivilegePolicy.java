package app.inairos.toolkit;

/** A Manager window is not authority; an authenticated, live source is. */
final class GesturePrivilegePolicy {
    private GesturePrivilegePolicy() { }
    static boolean sourceReady(int uid, boolean configured, boolean shizuku, boolean sourceAlive) {
        return configured && (uid == 0 || uid == 2000)
                && (shizuku ? sourceAlive : uid == 0);
    }
    static boolean mayActivate(boolean sourceReady, boolean controller, boolean running,
            boolean destroying, boolean fallback) {
        return sourceReady && controller && running && !destroying && !fallback;
    }
}
