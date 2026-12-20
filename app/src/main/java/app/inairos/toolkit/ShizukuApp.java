package app.inairos.toolkit;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.SystemClock;

/**
 * The installed Shizuku app's own name, as the app drawer shows it: Shizuku-Next calls itself "Shizuku-Next", thedjchi's
 * build and the original "Shizuku". Every text that sends the user to that app uses it. The service Toolkit connects to
 * stays "Shizuku" in every build.
 */
final class ShizukuApp {
    static final String SERVICE = "Shizuku";
    /** The name is drawn on the round Pod screen too, so a longer one falls back to Shizuku. */
    static final int MAX_LENGTH = 20;
    private static final long RECHECK_MS = 1000L;
    private static PackageManager packages;
    private static String name = SERVICE;
    private static long readFor = -1L, checkedAt;

    private ShizukuApp() {}

    static synchronized void init(Context context) {
        packages = context.getApplicationContext().getPackageManager();
        checkedAt = 0L;
    }

    /** "Shizuku-Next" or "Shizuku". Read again after an install or update. */
    static synchronized String name() {
        if (packages == null) return SERVICE;
        long now = SystemClock.elapsedRealtime();
        if (checkedAt != 0L && now - checkedAt < RECHECK_MS) return name;
        checkedAt = now;
        try {
            PackageInfo info = packages.getPackageInfo(ShizukuBuildCatalog.PACKAGE, 0);
            if (info.lastUpdateTime != readFor) {
                name = usable(info.applicationInfo == null ? null : info.applicationInfo.loadLabel(packages));
                readFor = info.lastUpdateTime;
            }
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            name = SERVICE;
            readFor = -1L;
        }
        return name;
    }

    /** "Open Shizuku-Next": the button that opens the app. */
    static String open() { return "Open " + name(); }

    /** "the Shizuku app" or "Shizuku-Next", after "in": tells the app from the service when both are called Shizuku. */
    static String theApp() { return theApp(name()); }

    static String theApp(String name) { return SERVICE.equals(name) ? "the Shizuku app" : name; }

    /** A label Toolkit can put in its own sentences: short, plain letters, digits and simple marks. Pure. */
    static String usable(CharSequence label) {
        String text = label == null ? "" : label.toString().trim().replaceAll("\\s+", " ");
        return text.length() <= MAX_LENGTH && text.matches("[A-Za-z0-9][A-Za-z0-9 .+()_-]*") ? text : SERVICE;
    }
}
