package app.inairos.toolkit;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import java.io.File;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Whether an installed app is built with Flutter: it ships Flutter's engine, {@code lib/<abi>/libflutter.so}, in
 * its APK (or its split APKs), or has it among its extracted native libraries. Cached per package and install time,
 * so a reinstall or update is checked again. Reads only the app's own APK file listing.
 */
final class FlutterApps {
    private record Known(long installed, boolean flutter) {}

    private static final int MAX_CACHED = 64;
    private static final Map<String, Known> cache = new LinkedHashMap<>(16, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Known> eldest) { return size() > MAX_CACHED; }
    };

    private FlutterApps() {}

    /** True when one of these APK entry names is Flutter's engine library. */
    static boolean shipsFlutter(Iterable<String> entryNames) {
        for (String name : entryNames)
            if (name != null && name.startsWith("lib/") && name.endsWith("/libflutter.so")) return true;
        return false;
    }

    static synchronized boolean isFlutter(Context context, String packageName) {
        if (context == null || packageName == null || packageName.isEmpty()) return false;
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(packageName, 0);
            long installed = info.lastUpdateTime;
            Known known = cache.get(packageName);
            if (known != null && known.installed == installed) return known.flutter;
            boolean flutter = check(info.applicationInfo);
            cache.put(packageName, new Known(installed, flutter));
            return flutter;
        } catch (Exception unavailable) {
            return false;
        }
    }

    private static boolean check(ApplicationInfo app) {
        if (app == null) return false;
        if (app.nativeLibraryDir != null && new File(app.nativeLibraryDir, "libflutter.so").isFile()) return true;
        List<String> apks = new ArrayList<>();
        if (app.sourceDir != null) apks.add(app.sourceDir);
        if (app.splitSourceDirs != null) for (String split : app.splitSourceDirs) if (split != null) apks.add(split);
        for (String apk : apks) {
            try (ZipFile zip = new ZipFile(apk)) {
                List<String> names = new ArrayList<>();
                for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                    String name = e.nextElement().getName();
                    if (name.startsWith("lib/")) names.add(name);
                }
                if (shipsFlutter(names)) return true;
            } catch (Exception unreadable) {
                // An APK the helper can't read counts as not Flutter; the click then goes as it always did.
            }
        }
        return false;
    }
}
