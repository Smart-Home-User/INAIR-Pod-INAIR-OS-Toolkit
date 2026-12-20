package app.inairos.toolkit;

/**
 * Only Toolkit's own helpers: the Shizuku helper (shell without root; root when Shizuku was started with root or
 * through Sui) or the explicitly constructed direct-root helper (Root mode). Any other UID is refused.
 */
final class DockRefreshIdentityPolicy {
    private static final int ROOT_UID = 0;
    private static final int SHELL_UID = 2000;

    private DockRefreshIdentityPolicy() { }

    static boolean accepts(int uid, boolean directRootHelper) {
        return directRootHelper ? uid == ROOT_UID : uid == SHELL_UID || uid == ROOT_UID;
    }
}
