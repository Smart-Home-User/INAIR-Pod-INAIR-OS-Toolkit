package app.inairos.toolkit;

import java.util.List;
import java.util.Locale;

/**
 * The Shizuku builds the Shizuku controls offer, in recommended order, with each one's pinned
 * signing key, and what the chooser offers for the selected build. Pure: no Android calls.
 *
 * <p>All three use the same Android package name, signed with different keys, so only one can be
 * installed at a time and a different build replaces the installed one only after it is removed.
 * The installed build is recognised by its signing key, never by its name; a downloaded APK is only
 * installed when its package name and signing key match the selected build.
 */
final class ShizukuBuildCatalog {
    static final String PACKAGE = "moe.shizuku.privileged.api";
    /** Larger than any of the three release APKs (2.5 to 7 MB); their debug builds are not offered. */
    static final long MAX_APK_BYTES = 48L * 1024 * 1024;

    record Build(String id, String name, String owner, String repo, String signerSha256) {
        boolean custom() { return id.startsWith("custom-"); }
        String label() { return custom() ? owner + "/" + repo + " · Custom" : name + " · " + owner; }
        /** In sentences: "Shizuku-Next", "Shizuku (thedjchi)", "Shizuku (RikkaApps)". */
        String fullName() { return name.equals("Shizuku") ? name + " (" + owner + ")" : name; }
        String pageUrl() { return "https://github.com/" + owner + "/" + repo; }
        String releasesUrl() { return pageUrl() + "/releases"; }
        String latestApiUrl() { return "https://api.github.com/repos/" + owner + "/" + repo + "/releases/latest"; }
        /** Release assets of this repository only (GitHub then redirects to its download host). */
        String downloadPrefix() { return pageUrl() + "/releases/download/"; }
        boolean ownsDownload(String url) { return url.regionMatches(true, 0, downloadPrefix(), 0, downloadPrefix().length()); }
        boolean ownsReleasePage(String url) {
            String prefix = releasesUrl() + "/";
            return url.regionMatches(true, 0, prefix, 0, prefix.length());
        }
    }

    // Signing keys (SHA-256 of the certificate) read from each build's published APK.
    static final Build NEXT = new Build("next", "Shizuku-Next", "rushiranpise", "Shizuku-Next",
            "06360bb800d1a117c3a22c91a58e638bcd37281cb4d644fcfac5d7238c654293");
    static final Build THEDJCHI = new Build("thedjchi", "Shizuku", "thedjchi", "Shizuku",
            "947e81ed49d6cde4006bd64b94ab69e63f50074ce01451d1bf30acb14e591f37");
    static final Build RIKKA = new Build("rikka", "Shizuku", "RikkaApps", "Shizuku",
            "268b5590e868fb08bae7e0ac413564cd1ff88f5ccff74af9dbd0dc918e30db30");
    /**
     * Recommended order. Shizuku-Next supports pairing through Toolkit when it posts a pairing notification.
     */
    static final List<Build> BUILDS = List.of(NEXT, THEDJCHI, RIKKA);
    static final Build RECOMMENDED = BUILDS.get(0);

    private ShizukuBuildCatalog() {}

    /**
     * Why the build is placed where it is (grey line under the chooser; the part up to the colon in medium
     * weight). From each repository's README and the original's source: both forks add a more robust start on boot,
     * a watchdog, TCP mode and the Start/Stop intents Toolkit's key uses; Shizuku-Next is the most actively updated;
     * the original only starts on boot (root; wireless debugging on Android 13+).
     */
    static String note(Build build) { return note(build, null); }

    /**
     * {@code installed} is the installed Shizuku's start support when {@code build} is the installed one
     * (else null). The sentence about starting it then follows what that build accepts, so a later version that adds
     * (or loses) Start and Stop intents is described correctly without a Toolkit update.
     */
    static String note(Build build, ShizukuStartSupport installed) {
        boolean known = installed != null && installed.kind != ShizukuStartSupport.Kind.NONE;
        switch (build.id()) {
            // The feature list starts with "This build includes".
            // TCP mode is on by default in both forks (their settings code; their docs don't say).
            // Say first that it is updated more often than the other two (as Resources does).
            case "next": return "Updated more often than the other builds. Includes start on boot, a watchdog, TCP mode, "
                    + "and extra intents for automation apps. " + (known ? installed.sentence() : "Toolkit can start and stop it.");
            case "thedjchi": return "Includes start on boot, a watchdog, and TCP mode. "
                    + (known ? installed.sentence() : "Toolkit can start and stop it with an auth key.") + " " + DIALOG_BUILD_NOTE;
            // Emulator test of v13.6.0 (2026-11-26): no intent starts it; Toolkit connects while it runs.
            case "rikka": return "The original Shizuku includes basic start on boot. " + (known ? installed.sentence()
                    : "Its releases so far have no Start or Stop intents, so Toolkit can't start or stop it: start it in "
                            + "the Shizuku app, and Toolkit connects while it runs.") + " " + DIALOG_BUILD_NOTE;
            default: return "Follow releases from this GitHub repository. Pairing steps depend on the build. "
                    + (known ? installed.sentence() : "Toolkit uses its Start and Stop intents if it has them.");
        }
    }

    /**
     * Where a build Toolkit can start shows its auth token, as one grey line under the key box. The menu path is
     * known for Shizuku-Next and thedjchi's build; another build that accepts Start and Stop gets a general line. Pure.
     */
    static String tokenHint(Build build) {
        String id = build == null ? "" : build.id();
        if (id.equals("next") || id.equals("thedjchi")) return keySteps(build);
        return "Find the auth token in " + ShizukuApp.theApp()
                + ", usually under Intents or Automation. Copy it, then paste and save it here.";
    }

    private static final String DIALOG_BUILD_NOTE =
            "On INAIR OS, you’ll usually enter the pairing code in Shizuku’s own dialog.";

    /**
     * The page explaining start on boot, TCP mode, the watchdog and intents. It is thedjchi's wiki; Shizuku-Next
     * continues that fork and its own README sends readers there for setup and troubleshooting. TCP_MODE_URL is that
     * page's section, with its warning about Android's debugging prompt.
     */
    static final String FEATURES_URL = "https://github.com/thedjchi/Shizuku/wiki/features";
    static final String TCP_MODE_URL = FEATURES_URL + "#tcp-mode";

    /** The builds that page describes (the original has none of those features). */
    static boolean hasFeaturesPage(Build build) {
        return build != null && (build.id().equals("next") || build.id().equals("thedjchi"));
    }

    /** Guidance for the build that typically requests the pairing code by notification on INAIR OS. */
    static String notificationPairingNote(Build build) {
        if (!build.id().equals("next")) return "";
        return "To pair, see Pairing instructions in Manage Shizuku help. "
                + "If Shizuku-Next posts a pairing notification, return to INAIR OS Toolkit and enter the code when its field appears.";
    }

    /** Shared by the setup guide and Help. The other builds have different onboarding. */
    static String optionalPairingNote(Build build) {
        if (build == null || !"next".equals(build.id())) return "";
        return "On first launch, continue to **Optional permissions** (step 3 of 3). Allow **Notifications**. "
                + "Under **Battery optimization**, let Shizuku-Next run without battery optimization. "
                + "Leave **Pairing service** off and tap **Done**. Manual pairing works without this accessibility "
                + "service, which Android may restrict for apps installed outside Google Play.";
    }

    // The setup page and Manage Shizuku help share the two-window route.
    static final String DIALOG_SETUP = "In Toolkit, tap **Developer options** to open Android Settings. "
            + "Turn on **USB debugging** and **Wireless debugging**, then tap the **Wireless debugging** row. "
            + "Keep Shizuku and Android Settings open side by side in multi-window mode.";
    static final String DIALOG_SEARCH = "Leave **Searching for pairing service** open if it appears. "
            + "In Settings, tap **Pair device with pairing code**.";
    static final String DIALOG_PAIRING = "Keep the code dialog open in Settings until pairing finishes. "
            + "When Shizuku’s search popup changes to **Pair with device**, enter the six digits from Settings "
            + "in Shizuku’s **Pairing code** field and tap **OK**.";
    static final String NOTIFICATION_PAIRING = "**If you only get a notification**, allow notifications for "
            + "Shizuku and INAIR OS Toolkit and give Toolkit **Notification access**. When the code field "
            + "appears in Toolkit, enter the six digits from Settings there and tap **Pair**.";
    static final String DEBUGGING_PAIRING = "In Developer options, scroll to the debugging settings and turn on "
            + "**USB debugging** and **Wireless debugging**. Tap the **Wireless debugging** row to open its "
            + "page, then tap **Pair device with pairing code**.";

    // INAIR OS centers the most recently opened app. The launch order differs from the layout.
    static final String NEXT_OPEN = "In multi-window mode, open **INAIR OS Toolkit**, then **Settings** "
            + "using Toolkit’s **Developer options** button. Turn on **USB debugging** and **Wireless debugging**. "
            + "Tap the **Wireless debugging** row. Open **Shizuku-Next** last so it appears in the center.";
    static final String NEXT_PAIR = "In Shizuku-Next, if **Default** shows **Wireless**, tap **Pair** "
            + "(labeled **Start** on older versions). Otherwise, expand **Other start methods** and tap "
            + "**Start via Wireless debugging**. "
            + "In **Pair with device**, choose **Manual**. In Settings, tap **Pair device with pairing code**.";
    static final String NEXT_ACCESS = "Allow notifications for Shizuku-Next and Toolkit. Give Toolkit "
            + "**Notification access** to enter the code manually. If you installed Toolkit from a GitHub APK, "
            + "Android may restrict this permission.";
    static final String NEXT_TIMEOUT = "Pairing times out after about 3 minutes.";
    static final String NEXT_CODE = "Keep Android’s code dialog open. When Shizuku-Next requests the code "
            + "by notification, a six-digit field appears in Toolkit. Enter the code from Settings in Toolkit "
            + "and tap **Pair**. " + NEXT_TIMEOUT + " If the field disappears, restart pairing in Shizuku-Next "
            + "and choose **Manual** again. Tap **Pair device with pairing code** in Settings for a new code. "
            + "If the field never appears, check Notification access and use **Reconnect** in Manage Shizuku "
            + "if disconnected.";

    /**
     * How to start pairing the installed build and where to enter the code.
     */
    static String pairingSteps(Build build) {
        String open = "1. If " + ShizukuApp.name() + " is closed, tap **" + ShizukuApp.open() + "**. Allow Android notifications for Shizuku. "
                + "Turn off battery "
                + "optimization for Shizuku to help it run in the background.";
        if (build == null || !"next".equals(build.id())) open += "\n";
        if (build != null && build.custom()) {
            return open + "2. Keep Shizuku and Android Settings open side by side in multi-window mode. "
                    + "Start wireless pairing in " + ShizukuApp.name() + ". Tap **Developer options** in Toolkit to open Android Settings."
                    + " " + DEBUGGING_PAIRING + "\n3. Enter the code using the method Shizuku shows. When it confirms pairing, "
                    + "return to Toolkit and tap **" + ShizukuSetupGuide.pairedLabel() + "**.";
        }
        switch (build == null ? "" : build.id()) {
            case "next": return "1. " + NEXT_OPEN + " Use **" + ShizukuApp.open() + "** in Toolkit if needed. "
                    + optionalPairingNote(build)
                    + "\n2. " + NEXT_ACCESS + " " + NEXT_PAIR + "\n3. " + NEXT_CODE;
            case "thedjchi":
            case "rikka":
                String button = build.id().equals("thedjchi") ? "**Pair**" : "**Pairing**";
                return open + "2. " + DIALOG_SETUP + " In Shizuku, tap " + button
                        + " under **Start via Wireless debugging**. " + DIALOG_SEARCH
                        + "\n3. " + DIALOG_PAIRING + " " + NOTIFICATION_PAIRING;
            default: return "Install Shizuku first: Manage Shizuku → the list at the top.";
        }
    }

    /** Instructions for the installed build, or generic guidance when no manager is installed. */
    static String keySteps(Build build) {
        if (build == null) return "Check Intents or Automation in your Shizuku app for its auth token.";
        return switch (build.id()) {
            case "thedjchi" -> "In Shizuku (thedjchi), open Automation → View intents. Copy the auth token, then paste and save it here.";
            case "next" -> "In Shizuku-Next, open Settings → Tools → Intents → Auth token. Copy the token, then paste and save it here.";
            default -> "This build has no Start or Stop intents. " + ShizukuApp.open() + " to manage its service.";
        };
    }

    static Build byId(String id) {
        for (Build build : BUILDS) if (build.id().equals(id)) return build;
        return null;
    }

    /** The build signed with this key (lowercase hex SHA-256), or null for any other key. */
    static Build bySigner(String sha256) {
        if (sha256 == null) return null;
        String key = sha256.toLowerCase(Locale.ROOT);
        for (Build build : BUILDS) if (build.signerSha256().equals(key)) return build;
        return null;
    }

    /**
     * The release APK among a release's assets: a .apk within the size limit and never a debug
     * build; one naming the release's version is preferred. -1 when there is none.
     */
    static int chooseAsset(String tag, String[] names, long[] sizes) {
        String version = versionText(tag);
        int fallback = -1;
        for (int i = 0; i < names.length; i++) {
            String name = names[i] == null ? "" : names[i].toLowerCase(Locale.ROOT);
            if (!name.endsWith(".apk") || name.contains("debug")) continue;
            if (sizes[i] <= 0 || sizes[i] > MAX_APK_BYTES) continue;
            if (!version.isEmpty() && name.contains(version)) return i;
            if (fallback < 0) fallback = i;
        }
        return fallback;
    }

    /** "v14.0.36-next" -> "14.0.36"; "13.6.0.r1086.2650830c" -> "13.6.0"; "" when there is no number. */
    static String versionText(String text) {
        if (text == null) return "";
        int start = 0;
        while (start < text.length() && !Character.isDigit(text.charAt(start))) start++;
        int end = start;
        while (end < text.length()) {
            char c = text.charAt(end);
            if (Character.isDigit(c)) { end++; continue; }
            if (c == '.' && end + 1 < text.length() && Character.isDigit(text.charAt(end + 1))) { end++; continue; }
            break;
        }
        return text.substring(start, end);
    }

    /** Compares the leading version numbers ("14.0.36" > "14.0.35"; "13.6" == "13.6.0"). */
    static int compareVersions(String a, String b) {
        String[] left = versionText(a).split("\\."), right = versionText(b).split("\\.");
        for (int i = 0; i < Math.max(left.length, right.length); i++) {
            long l = i < left.length ? number(left[i]) : 0, r = i < right.length ? number(right[i]) : 0;
            if (l != r) return l < r ? -1 : 1;
        }
        return 0;
    }

    private static long number(String part) {
        try { return part.isEmpty() ? 0 : Long.parseLong(part.length() > 9 ? part.substring(0, 9) : part); }
        catch (NumberFormatException invalid) { return 0; }
    }

    /** What the action link offers for the selected build. */
    enum Offer {
        /** Nothing installed. */ INSTALL,
        /** The selected build is installed and its release is newer. */ UPDATE,
        /** The selected build is installed at the release's version or newer. */ UP_TO_DATE,
        /** Another of the three builds is installed. */ SWITCH,
        /** A Shizuku signed by none of the three keys is installed. */ REPLACE,
        /** The release is not known yet (not checked, or the check failed). */ UNKNOWN
    }

    /**
     * @param installed      whether any Shizuku is installed
     * @param installedBuild the build matching the installed signing key, or null for another key
     * @param installedVersion the installed versionName
     * @param latestTag      the selected build's latest release tag, or null when not known
     */
    static Offer offer(Build selected, boolean installed, Build installedBuild, String installedVersion,
            String latestTag) {
        if (latestTag == null || versionText(latestTag).isEmpty()) return Offer.UNKNOWN;
        if (!installed) return Offer.INSTALL;
        if (installedBuild == null) return Offer.REPLACE;
        if (!installedBuild.equals(selected)) return Offer.SWITCH;
        return compareVersions(latestTag, installedVersion) > 0 ? Offer.UPDATE : Offer.UP_TO_DATE;
    }

    /** How an offer is carried out. */
    enum Route {
        /** Toolkit's Shizuku or Root helper installs it (no prompt). */ HELPER,
        /** Toolkit's own Root helper removes the installed build, then installs (no prompt). */ HELPER_REPLACE,
        /** Android's install prompt. */ ANDROID_INSTALL,
        /** Android's uninstall prompt first; the install follows once it is removed. */ ANDROID_UNINSTALL_FIRST,
        NONE
    }

    /**
     * @param helperReady      Toolkit's helper (Shizuku or Root) is connected
     * @param directRootHelper that helper is Toolkit's own Root helper, which outlives a removed Shizuku
     */
    static Route route(Offer offer, boolean helperReady, boolean directRootHelper) {
        switch (offer) {
            case INSTALL:
            case UPDATE:
                return helperReady ? Route.HELPER : Route.ANDROID_INSTALL;
            case SWITCH:
            case REPLACE:
                // Removing Shizuku ends a Shizuku-hosted helper mid-way; only Toolkit's own Root helper can do both.
                return helperReady && directRootHelper ? Route.HELPER_REPLACE : Route.ANDROID_UNINSTALL_FIRST;
            default:
                return Route.NONE;
        }
    }

    /**
     * Checks a downloaded APK before it is installed: null when it may be installed, else the reason.
     *
     * @param signedBy the build whose pinned key signed the APK (current key or one it rotated from), or null
     * @param installedVersionCode the installed versionCode of the same build, or -1 when the same build is not installed
     */
    static String verify(Build expected, String packageName, Build signedBy, long apkVersionCode,
            long installedVersionCode) {
        if (!PACKAGE.equals(packageName)) return "wrong-package";
        if (signedBy == null || !signedBy.equals(expected)) return "wrong-signer";
        if (installedVersionCode >= 0 && apkVersionCode <= installedVersionCode) return "not-newer";
        return null;
    }

    /** GitHub's asset digest ("sha256:<hex>") as lowercase hex, or "" when absent or another algorithm. */
    static String digestHex(String digest) {
        if (digest == null || !digest.startsWith("sha256:")) return "";
        String hex = digest.substring(7).toLowerCase(Locale.ROOT);
        return hex.matches("[0-9a-f]{64}") ? hex : "";
    }
}
