package app.inairos.toolkit;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import java.security.MessageDigest;

/**
 * Which of the three Shizuku builds an installed or downloaded Shizuku is, from its signing
 * key. Used by Toolkit and by its helper (which checks a downloaded APK again before installing it).
 */
final class ShizukuSigners {
    private ShizukuSigners() {}

    /** The installed Shizuku with its signing keys, or null when it is not installed or cannot be read. */
    static PackageInfo installed(PackageManager pm) {
        try {
            return pm.getPackageInfo(ShizukuBuildCatalog.PACKAGE, PackageManager.GET_SIGNING_CERTIFICATES);
        } catch (Exception notInstalled) {
            return null;
        }
    }

    /** A downloaded APK's package name, version and signing keys, or null when it cannot be read. */
    static PackageInfo archive(PackageManager pm, String path) {
        try {
            return pm.getPackageArchiveInfo(path, PackageManager.GET_SIGNING_CERTIFICATES);
        } catch (Exception unreadable) {
            return null;
        }
    }

    /**
     * The SHA-256 (lowercase hex) of the one current signing certificate, or null when there is
     * none or several signers (never matched to a build).
     */
    static String signer(PackageInfo info) {
        SigningInfo signing = info == null ? null : info.signingInfo;
        if (signing == null || signing.hasMultipleSigners()) return null;
        Signature[] current = signing.getApkContentsSigners();
        return current == null || current.length != 1 ? null : sha256(current[0].toByteArray());
    }

    /** The build this package is, from its current key or one it rotated from; null for any other key. */
    static ShizukuBuildCatalog.Build buildOf(PackageInfo info) {
        ShizukuBuildCatalog.Build current = ShizukuBuildCatalog.bySigner(signer(info));
        if (current != null) return current;
        SigningInfo signing = info == null ? null : info.signingInfo;
        if (signing == null || signing.hasMultipleSigners()) return null;
        Signature[] history = signing.getSigningCertificateHistory();
        if (history == null) return null;
        for (Signature signature : history) {
            ShizukuBuildCatalog.Build build = ShizukuBuildCatalog.bySigner(sha256(signature.toByteArray()));
            if (build != null) return build;
        }
        return null;
    }

    /**
     * Whether the installed (or downloaded) Shizuku is {@code build}. A custom source matches only its own accepted
     * fingerprint and one current signer; it never counts as a listed build. Toolkit sends
     * Start and Stop to a custom build that matches here and declares both intents (ShizukuStartSupport); No Auth Key
     * stays for Shizuku-Next (ShizukuAutomationAuth.compatibleInstall).
     */
    static boolean matches(ShizukuBuildCatalog.Build build, PackageInfo info) {
        return info != null && ShizukuBuildCatalog.PACKAGE.equals(info.packageName)
                && (build.custom() ? build.signerSha256().equals(signer(info)) : build.equals(buildOf(info)));
    }

    static String sha256(byte[] bytes) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception unavailable) {
            return null;
        }
    }

    static String hex(byte[] digest) {
        StringBuilder text = new StringBuilder(digest.length * 2);
        for (byte value : digest) text.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
        return text.toString();
    }
}
