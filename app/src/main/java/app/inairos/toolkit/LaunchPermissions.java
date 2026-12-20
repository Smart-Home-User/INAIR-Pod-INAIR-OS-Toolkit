package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * App-side records for build 670's background-start permission. Kept in their own store, which
 * settings backup never exports: they describe another app's system setting on this device.
 *
 * "Always allow" remembers the app together with its first-install time, so a reinstalled (or a
 * different) app with the same name is asked again. It only means "don't ask again": the helper
 * still turns the exemption on just around each launch. "Pending" is the ownership journal: the
 * helper asks the app to record a package before it turns that app's exemption on, and to clear
 * it only after the reset is confirmed. Anything left (helper died, reset failed) is reset on the
 * next helper connection, or before the next launch of that app.
 */
final class LaunchPermissions {
    private static final String STORE = "launch_permissions";
    private static final String KEY_ALWAYS = "always_allow";
    private static final String KEY_PENDING = "pending_reset";
    private static final String SEPARATOR = "\u001f";

    private static SharedPreferences store(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    private static long installStamp(Context context, String pkg) {
        try {
            return context.getPackageManager().getPackageInfo(pkg, 0).firstInstallTime;
        } catch (Exception missing) {
            return -1L;
        }
    }

    static boolean alwaysAllowed(Context context, String pkg) {
        if (!LaunchTarget.validPackage(pkg)) return false;
        long stamp = installStamp(context, pkg);
        return stamp > 0 && store(context).getStringSet(KEY_ALWAYS, Set.of())
                .contains(pkg + SEPARATOR + stamp);
    }

    static void rememberAlways(Context context, String pkg) {
        long stamp = installStamp(context, pkg);
        if (!LaunchTarget.validPackage(pkg) || stamp <= 0) return;
        Set<String> next = new HashSet<>();
        for (String entry : store(context).getStringSet(KEY_ALWAYS, Set.of()))
            if (!entry.startsWith(pkg + SEPARATOR)) next.add(entry);
        next.add(pkg + SEPARATOR + stamp);
        store(context).edit().putStringSet(KEY_ALWAYS, next).apply();
    }

    static void forget(Context context, String pkg) {
        Set<String> next = new HashSet<>();
        for (String entry : store(context).getStringSet(KEY_ALWAYS, Set.of()))
            if (!entry.startsWith(pkg + SEPARATOR)) next.add(entry);
        store(context).edit().putStringSet(KEY_ALWAYS, next).apply();
    }

    /** Remembered apps that are still the same install; forgets the rest (uninstalled or reinstalled). */
    static List<String> alwaysAllowedPackages(Context context) {
        Set<String> kept = new HashSet<>();
        List<String> packages = new ArrayList<>();
        Set<String> saved = store(context).getStringSet(KEY_ALWAYS, Set.of());
        for (String entry : saved) {
            String[] parts = entry.split(SEPARATOR, -1);
            if (parts.length != 2 || !LaunchTarget.validPackage(parts[0])) continue;
            if (!String.valueOf(installStamp(context, parts[0])).equals(parts[1])) continue;
            kept.add(entry);
            packages.add(parts[0]);
        }
        if (kept.size() != saved.size()) store(context).edit().putStringSet(KEY_ALWAYS, kept).apply();
        return packages;
    }

    /**
     * Written when the helper is about to turn the exemption on, before it does (synchronously,
     * so it survives a crash right after). The helper grants only when this returns true.
     * Always commits, even when the package is already listed: a failed earlier write still
     * changed the in-memory copy, and commit() retries the disk write and reports its result.
     */
    static synchronized boolean markPending(Context context, String pkg) {
        if (!LaunchTarget.validPackage(pkg)) return false;
        Set<String> next = new HashSet<>(store(context).getStringSet(KEY_PENDING, Set.of()));
        next.add(pkg);
        return store(context).edit().putStringSet(KEY_PENDING, next).commit();
    }

    /**
     * Cleared only after a helper confirmed the exemption is back to Android's default. Always
     * commits, for the same reason; a failed clear only means a harmless repeat reset later.
     */
    static synchronized boolean clearPending(Context context, String pkg) {
        Set<String> next = new HashSet<>(store(context).getStringSet(KEY_PENDING, Set.of()));
        next.remove(pkg);
        return store(context).edit().putStringSet(KEY_PENDING, next).commit();
    }

    static Set<String> pending(Context context) {
        Set<String> valid = new HashSet<>();
        for (String pkg : store(context).getStringSet(KEY_PENDING, Set.of()))
            if (LaunchTarget.validPackage(pkg)) valid.add(pkg);
        return valid;
    }

    private LaunchPermissions() {}
}
