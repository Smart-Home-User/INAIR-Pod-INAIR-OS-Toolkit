package app.inairos.toolkit;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

/**
 * What Toolkit can do with the installed Shizuku, decided by what that build accepts and who signed it,
 * never by its name. A build that accepts Start and Stop gets the auth key guidance (Shizuku-Next, thedjchi's build, a
 * later original that adds them, or a custom build the user trusted); one that doesn't says plainly that Toolkit can't
 * start or stop it and only connects while Shizuku runs. Emulator test of the original v13.6.0 (2026-11-26): nothing
 * another app can send starts it.
 */
final class ShizukuStartSupport {
    enum Kind {
        /** No Shizuku is installed. */
        NONE,
        /** A trusted build that accepts Start and Stop: Toolkit can start it (with its key, or none on Shizuku-Next). */
        KEY,
        /** A trusted build without Start or Stop intents (the original Shizuku today). */
        NO_INTENTS,
        /** Signed by neither a listed build's certificate nor the custom source's: Toolkit sends it nothing. */
        UNTRUSTED
    }

    final Kind kind;
    /** The listed build, or the trusted custom source, that the installed Shizuku is; null otherwise. */
    final ShizukuBuildCatalog.Build build;

    ShizukuStartSupport(Kind kind, ShizukuBuildCatalog.Build build) {
        this.kind = kind;
        this.build = build;
    }

    /** Pure. */
    static Kind kind(boolean installed, boolean trusted, boolean startAndStop) {
        if (!installed) return Kind.NONE;
        if (!trusted) return Kind.UNTRUSTED;
        return startAndStop ? Kind.KEY : Kind.NO_INTENTS;
    }

    /**
     * Reads the installed Shizuku. Trusted: one of the three listed builds' certificates, or the certificate the user
     * accepted for their custom source (option B, 974). Start and Stop: Android says the installed app has a receiver
     * for both actions.
     */
    static ShizukuStartSupport of(Context context) {
        PackageManager packages = context.getPackageManager();
        PackageInfo info = ShizukuSigners.installed(packages);
        if (info == null) return new ShizukuStartSupport(Kind.NONE, null);
        ShizukuBuildCatalog.Build listed = ShizukuSigners.buildOf(info);
        boolean startAndStop = ShizukuIntents.declares(packages, ShizukuIntents.START)
                && ShizukuIntents.declares(packages, ShizukuIntents.STOP);
        // The custom source is read only for an unlisted certificate. If its storage can't be read (before the first
        // unlock after a restart), nothing is trusted.
        ShizukuBuildCatalog.Build custom = null;
        if (listed == null) {
            try {
                custom = CustomShizukuSource.load(context);
            } catch (RuntimeException unreadable) {
                custom = null;
            }
        }
        return decide(listed, custom, ShizukuSigners.signer(info), startAndStop);
    }

    /**
     * For an installed Shizuku: {@code listed} is the listed build its certificate (or one it rotated from) belongs
     * to, {@code custom} the saved custom source, {@code signer} the SHA-256 of its one current signing certificate
     * (null with several signers). A custom source counts only with a saved fingerprint equal to that signer. Pure.
     */
    static ShizukuStartSupport decide(ShizukuBuildCatalog.Build listed, ShizukuBuildCatalog.Build custom,
            String signer, boolean startAndStop) {
        ShizukuBuildCatalog.Build build = listed;
        if (build == null && custom != null && custom.custom() && signer != null
                && !custom.signerSha256().isEmpty() && custom.signerSha256().equals(signer)) build = custom;
        return new ShizukuStartSupport(kind(true, build != null, startAndStop), build);
    }

    boolean canStart() { return kind == Kind.KEY; }

    /** Installed, but Toolkit can't start or stop it. */
    boolean cannotStart() { return kind == Kind.NO_INTENTS || kind == Kind.UNTRUSTED; }

    boolean custom() { return build != null && build.custom(); }

    // ---- the Recommended box (builds Toolkit can start) ------------------------------------------------------------
    static final String BOX_TITLE = "Recommended: let Toolkit start Shizuku for you";
    static String boxIntro() {
        return "Toolkit needs Shizuku's auth key for this. You copy it from " + ShizukuApp.theApp() + ":";
    }
    static final String BOX_AFTER = "After that, Toolkit can start, stop and restart Shizuku, including when Shizuku "
            + "stops by itself.";
    static final String SAVED_LINE = "✓ Auth key saved. Toolkit uses it to start and stop Shizuku.";
    static final String LIMIT_CHECK = "Toolkit checks the key when you save it, if Shizuku is running and Notification access is on.";
    static final String LIMIT_WINDOW = "On INAIR, Toolkit may open Shizuku's window for a moment when it starts it.";
    static final String UNTESTED = "Toolkit hasn't been tested with this build.";

    /**
     * Where the auth token is, as numbered steps ("1. …\n2. …"; "**…**" marks a name shown bold). The menu path is
     * known for Shizuku-Next and thedjchi's build; any other build that accepts Start and Stop gets general steps. Pure.
     */
    static String steps(ShizukuBuildCatalog.Build build) {
        String id = build == null ? "" : build.id();
        String first = switch (id) {
            case "next" -> ShizukuApp.open() + " and go to **Settings → Tools → Intents**.";
            case "thedjchi" -> ShizukuApp.open() + " and go to **Automation → View intents**.";
            default -> ShizukuApp.open() + " and find its auth token, usually under **Intents** or **Automation**.";
        };
        return "1. " + first + "\n2. Copy the **Auth token** shown there.\n3. Paste it in the box below and tap **Save key**.";
    }

    // ---- the note (builds Toolkit can't start) ---------------------------------------------------------------------
    static final String NOTE_TITLE = "Toolkit can't start or stop this Shizuku build";
    static String noteBody() {
        return "Toolkit connects only while Shizuku is running. Start it in " + ShizukuApp.theApp() + ". When it stops, "
                + "open " + ShizukuApp.name() + " and tap Start again.";
    }
    static final String NOTE_LINK = "See builds";

    /** The note's grey last line. */
    String noteLast() {
        return kind == Kind.UNTRUSTED
                ? "Toolkit doesn't recognise this build's signing certificate. Add it as a custom source, or use a "
                        + "listed build."
                : "Shizuku-Next and thedjchi's build can be started from Toolkit.";
    }

    // ---- short texts used elsewhere --------------------------------------------------------------------------------
    static String statusStartInApp() {
        return "No service connection · Start it in " + ShizukuApp.theApp();
    }
    static final String TOAST_ADD_KEY = "Add Shizuku's auth key in Manage Shizuku first";
    static String toastCannotStart() {
        return "Toolkit can't start this Shizuku build. " + ShizukuApp.open() + " and tap Start.";
    }
    static String toastCannotStop() {
        return "Toolkit can't stop this Shizuku build. Stop it in " + ShizukuApp.theApp() + ".";
    }

    /** Why Start, Stop or Restart can't be sent right now (no key yet, or a build Toolkit can't start). */
    String blocked(boolean stopping) {
        if (kind == Kind.NONE) return "Install Shizuku first";
        if (canStart()) return TOAST_ADD_KEY;
        return stopping ? toastCannotStop() : toastCannotStart();
    }

    /** One sentence for the build list and Help: what Toolkit can do with the installed build. */
    String sentence() {
        return switch (kind) {
            case KEY -> "Toolkit can start and stop it.";
            case NO_INTENTS, UNTRUSTED -> "Toolkit can't start or stop it: start it in " + ShizukuApp.theApp()
                    + ", and Toolkit connects while it runs.";
            default -> "";
        };
    }
}
