package app.inairos.toolkit;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

/** Auth choice for package-targeted lifecycle intents. A live Binder needs no automation key. */
final class ShizukuAutomationAuth {
    private static final java.util.regex.Pattern NEXT_VERSION =
            java.util.regex.Pattern.compile("(\\d{1,4})\\.(\\d{1,4})\\.(\\d{1,4})-next");

    private ShizukuAutomationAuth() {}

    static boolean supportsKeylessVersion(String version) {
        if (version == null) return false;
        var match = NEXT_VERSION.matcher(version);
        if (!match.matches()) return false;
        int major = Integer.parseInt(match.group(1));
        int minor = Integer.parseInt(match.group(2));
        return major > 14 || major == 14 && (minor > 0 || Integer.parseInt(match.group(3)) >= 9);
    }

    /** The consent belongs to this installed manager, including across ordinary upgrades. */
    static long compatibleInstall(Context context) {
        PackageManager packages = context.getPackageManager();
        PackageInfo info = ShizukuSigners.installed(packages);
        if (ShizukuBuildCatalog.bySigner(ShizukuSigners.signer(info)) != ShizukuBuildCatalog.NEXT
                || !supportsKeylessVersion(info.versionName)
                || !hasLifecycleIntents(packages)) return 0L;
        return Math.max(0L, info.firstInstallTime);
    }

    static boolean select(Context context, boolean keyless) {
        long installation = keyless ? compatibleInstall(context) : 0L;
        if (keyless && installation == 0L) return false;
        return AppPreferences.setShizukuKeylessInstall(context, installation);
    }

    /** When the installed Shizuku was first installed (an update keeps it); 0 when it's gone, -1 when Android can't say. */
    static long installTime(Context context) {
        PackageManager packages = context.getPackageManager();
        try {
            return Math.max(1L, packages.getPackageInfo(ShizukuBuildCatalog.PACKAGE, 0).firstInstallTime);
        } catch (PackageManager.NameNotFoundException missing) {
            try {
                // Removed but keeping its data, or hidden: its key is still there too.
                packages.getPackageInfo(ShizukuBuildCatalog.PACKAGE, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                return -1L;
            } catch (PackageManager.NameNotFoundException gone) {
                return 0L;
            } catch (RuntimeException unknown) {
                return -1L;
            }
        } catch (RuntimeException unknown) {
            return -1L;
        }
    }

    /**
     * Shizuku makes its auth key when it's installed. Once that installation is gone the key can't work any more, so
     * Toolkit deletes its saved copy. True when it did.
     */
    static boolean forgetRemovedKey(Context context) {
        if (!AppPreferences.hasStoredShizukuAuthKey(context)) return false;
        long installed = installTime(context), belongs = AppPreferences.getShizukuKeyInstall(context);
        switch (keyFate(installed, belongs)) {
            case KEEP -> { return false; }
            case ADOPT -> { AppPreferences.setShizukuKeyInstall(context, installed); return false; }
            default -> { }
        }
        if (!AppPreferences.setShizukuAutomationAuthKey(context, "")) return false;
        android.util.Log.i("INAIRShizukuControl", "Saved auth key deleted: the Shizuku it belonged to was "
                + (installed == 0L ? "uninstalled" : "replaced by a new installation"));
        return true;
    }

    enum KeyFate { KEEP, ADOPT, DELETE }

    /** {@code belongs}: 0 for a key from an older Toolkit, -1 for one saved without Shizuku installed. Pure. */
    static KeyFate keyFate(long installed, long belongs) {
        if (installed < 0L) return KeyFate.KEEP;
        if (installed == 0L) return belongs < 0L ? KeyFate.KEEP : KeyFate.DELETE;
        if (belongs <= 0L) return KeyFate.ADOPT;
        return installed == belongs ? KeyFate.KEEP : KeyFate.DELETE;
    }

    static boolean ready(Context context) {
        return credential(context) != null;
    }

    static Intent command(Context context, boolean start) {
        String credential = credential(context);
        if (credential == null) return null;
        Intent intent = new Intent(start ? ShizukuIntents.START : ShizukuIntents.STOP)
                .setPackage(ShizukuIntents.PACKAGE);
        if (!credential.isEmpty()) intent.putExtra("auth", credential);
        return intent;
    }

    /** Null means unavailable. Empty means a deliberate, still applicable no-key choice. */
    private static String credential(Context context) {
        forgetRemovedKey(context);
        long chosen = AppPreferences.getShizukuKeylessInstall(context);
        if (chosen > 0L) return chosen == compatibleInstall(context) ? "" : null;
        String key = AppPreferences.getShizukuAutomationAuthKey(context);
        if (key.isEmpty()) return null;
        // Any build Toolkit can start: a listed build's certificate, or the custom source's
        // certificate the user accepted, and Start and Stop receivers in the installed app. An unrecognised Shizuku
        // still gets nothing.
        if (!ShizukuStartSupport.of(context).canStart()) return null;
        // And only ever the installation the key was saved for, checked last.
        long installed = installTime(context);
        return installed > 0L && installed == AppPreferences.getShizukuKeyInstall(context) ? key : null;
    }

    private static boolean hasLifecycleIntents(PackageManager packages) {
        return ShizukuIntents.declares(packages, ShizukuIntents.START)
                && ShizukuIntents.declares(packages, ShizukuIntents.STOP);
    }
}
