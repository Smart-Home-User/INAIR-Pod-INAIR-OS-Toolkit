package app.inairos.toolkit;

import android.content.Context;
import android.os.Binder;
import android.os.Process;
import android.system.Os;
import android.system.StructStat;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Called only through the selected root Binder; no arbitrary path/command API. */
final class RootBootHelperInstaller {
    private static final Path DIRECTORY = Paths.get("/data/adb/service.d");
    private static final Path SCRIPT = DIRECTORY.resolve(RootBootScript.NAME);

    private RootBootHelperInstaller() {}

    private static void enforceAppCaller(Context context) {
        try {
            int appUid = context.getPackageManager().getApplicationInfo("app.inairos.toolkit", 0).uid;
            if (Binder.getCallingUid() != appUid) throw new SecurityException("Toolkit caller required");
        } catch (android.content.pm.PackageManager.NameNotFoundException missing) {
            throw new SecurityException("Toolkit package required");
        }
    }

    private static boolean supported() throws Exception {
        boolean magisk = Files.isExecutable(Paths.get("/product/bin/magisk"))
                || Files.isExecutable(Paths.get("/system/bin/magisk"))
                || Files.isExecutable(Paths.get("/sbin/magisk"))
                || Files.isExecutable(Paths.get("/debug_ramdisk/magisk"));
        if (!magisk) return false;
        for (Path directory : new Path[]{Paths.get("/data/adb"), DIRECTORY}) {
            if (Files.isSymbolicLink(directory)
                    || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) return false;
            StructStat stat = Os.stat(directory.toString());
            if (stat.st_uid != 0 || (stat.st_mode & 0022) != 0) return false;
        }
        return true;
    }

    static synchronized String status(Context context) {
        enforceAppCaller(context);
        if (Process.myUid() != 0) return "root_required";
        try {
            if (!supported()) return "unsupported";
            if (!Files.exists(SCRIPT, LinkOption.NOFOLLOW_LINKS)) return "missing";
            if (!OwnedBootScriptFile.owned(SCRIPT) || Os.stat(SCRIPT.toString()).st_uid != 0) return "conflict";
            StructStat stat = Os.stat(SCRIPT.toString());
            return Files.isExecutable(SCRIPT) && stat.st_gid == 0 && (stat.st_mode & 0777) == 0700
                    ? "installed" : "disabled";
        } catch (Exception failure) { return "unavailable"; }
    }

    static synchronized String configure(Context context, boolean enable) {
        enforceAppCaller(context);
        if (Process.myUid() != 0) return "root_required";
        try {
            if (!supported()) return "unsupported";
            if (Files.exists(SCRIPT, LinkOption.NOFOLLOW_LINKS)
                    && (!OwnedBootScriptFile.owned(SCRIPT) || Os.stat(SCRIPT.toString()).st_uid != 0)) return "conflict";
            if (enable) {
                if (Files.exists(SCRIPT, LinkOption.NOFOLLOW_LINKS)
                        && Files.isExecutable(SCRIPT)
                        && Os.stat(SCRIPT.toString()).st_gid == 0
                        && (Os.stat(SCRIPT.toString()).st_mode & 0777) == 0700
                        && java.util.Arrays.equals(Files.readAllBytes(SCRIPT),
                            RootBootScript.content().getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
                    return "installed"; // No disk rewrite on an ordinary root reconnect.
                }
                OwnedBootScriptFile.replace(SCRIPT, RootBootScript.content(), temporary -> {
                    try { Os.chown(temporary.toString(), 0, 0); Os.chmod(temporary.toString(), 0700); }
                    catch (Exception failure) { throw new IllegalStateException("Permissions unavailable"); }
                });
                return "installed";
            }
            OwnedBootScriptFile.remove(SCRIPT);
            return "removed";
        } catch (Exception failure) { return "unavailable"; }
    }
}
