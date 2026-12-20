package app.inairos.toolkit;

/**
 * How the Shizuku interface Toolkit is connected through runs: the Shizuku app without root (shell, started with
 * wireless debugging), the Shizuku app started with root, or the Sui Magisk module (always root). Toolkit keeps one
 * "Shizuku" choice next to Root and names the kind in its status lines.
 */
enum ShizukuKind {
    NO_ROOT("no root", "Runs without root", "Shizuku"),
    ROOT("root", "Runs as root", "Shizuku"),
    SUI("Sui", "Through Sui", "Sui");

    /** After "Connected · " on the main page's Shizuku button. */
    final String label;
    /** The Pod's Shizuku & Root page: the small grey line. */
    final String podLine;
    /** Who Toolkit is connected through, for "… and Toolkit connected". */
    final String name;

    ShizukuKind(String label, String podLine, String name) {
        this.label = label;
        this.podLine = podLine;
        this.name = name;
    }

    /** {@code uid} is the helper's own UID (0 or 2000); {@code sui} whether the Shizuku interface is Sui's. */
    static ShizukuKind of(int uid, boolean sui) {
        if (uid == 0) return sui ? SUI : ROOT;
        return NO_ROOT;
    }

    /** Root kinds run Toolkit's helper as root, so the root extras work. */
    boolean root() { return this != NO_ROOT; }

    /**
     * The live helper determines access. The manager's separate restart line describes its own boot setting.
     */
    String rootFeatures(boolean podRooted, boolean bootOn) {
        if (this == SUI || this == ROOT && bootOn) return ROOT_FEATURES;
        return root() ? ROOT_FEATURES_NO_BOOT : podRooted ? NO_ROOT_HINT : "";
    }

    static final String ROOT_FEATURES = "Root lets Toolkit read the display’s 2D/3D format for popups.",
            ROOT_FEATURES_NO_BOOT = "This root session lets Toolkit read the display’s 2D/3D format for popups.",
            NO_ROOT_HINT = "Shell access is active. Reading the display’s 2D/3D format for popups requires root.";
}
