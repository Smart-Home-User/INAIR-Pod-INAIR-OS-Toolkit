package app.inairos.toolkit;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Starts the installed Shizuku app's server as root, the way the Shizuku app's own "Start (root)" does: its starter
 * ({@code libshizuku.so} in the app's native library folder) run through su. The starter stops a running Shizuku server
 * first, so this also switches a server started with wireless debugging to root. Toolkit's connection then comes back
 * through the new server (ShizukuKind.ROOT).
 *
 * <p>Runs only a starter from a Shizuku app signed with a key Toolkit pins (ShizukuSigners.buildOf), from the folders
 * Android installed it to, and hands the starter that install's own APK ({@code --apk=}) so it can't load a different
 * one. The install is read again inside the root shell's thread right before the starter runs; any change (update,
 * reinstall, other signer) stops it. A separate root shell is used and closed afterwards (Root mode's own connection is
 * untouched), the starter is killed after {@link #COMMAND_SECONDS}, and Started is reported only once a Shizuku server
 * answers as root. Without an external display su may only be used when libsu already holds a root grant this process
 * (a prompt the Pod screen can't show would only time out).
 *
 * <p>Only delegate Toolkit's grant after confirming Magisk also allows this Shizuku installation.
 */
final class ShizukuRootStart {
    private ShizukuRootStart() {}

    private static final String TAG = "INAIRShizukuRoot";
    static final String STARTER = "libshizuku.so";
    private static final long SHELL_SECONDS = 30L;
    /** The starter normally returns within a few seconds; it is killed after this. */
    static final int COMMAND_SECONDS = 30;
    /** How long Toolkit waits for the new server to answer as root. */
    private static final long CONFIRM_MS = 15_000L;
    private static volatile boolean running;

    static final String STARTING = "Starting Shizuku with root…",
            STARTED = "Shizuku answered with root access.",
            BUSY = "Shizuku is already starting with root.",
            BUSY_OTHER = "Wait for the current Shizuku or root change to finish, then try again.",
            NOT_PINNED = "This Shizuku build isn't one Toolkit knows, so Toolkit won't run its starter as root.",
            NO_STARTER = "This Shizuku build has no root starter.",
            CHANGED = "Shizuku changed while starting (an update or reinstall). Try again.",
            NOT_ROOTED = "This Pod has no root manager.",
            NEEDS_DISPLAY = "Connect a display first: the root manager asks there.",
            DENIED = "Root wasn't allowed for Toolkit. Allow it in your root manager, then try again.",
            FAILED = "Shizuku's root starter didn't start it.",
            SHIZUKU_DENIED = "Your root manager denies Shizuku root, so Toolkit won't start it as root. Allow Shizuku there, "
                    + "or keep it without root.";
    static String policyUnverified() {
        return "Couldn't confirm root access for Shizuku. " + ShizukuApp.open() + " and start it with root there.";
    }

    static String timedOut() {
        return "Shizuku's root starter didn't finish. Try again, or start it in " + ShizukuApp.theApp() + ".";
    }
    static String notConfirmed() {
        return "The root starter ran, but Shizuku didn't come back as root. Check " + ShizukuApp.theApp() + ".";
    }

    static boolean busy() { return running; }

    /** One verified install: its signer's build, APK and starter paths, and when it was last installed. Pure value. */
    record Install(ShizukuBuildCatalog.Build build, String apk, String starter, long updated, long version, int uid) {}

    /** The installed, pinned Shizuku with safe paths, or null (with the reason in {@code why[0]}). */
    static Install read(Context context, String[] why) {
        PackageInfo info = ShizukuSigners.installed(context.getPackageManager());
        ShizukuBuildCatalog.Build build = ShizukuSigners.buildOf(info);
        if (info == null || build == null) { why[0] = NOT_PINNED; return null; }
        ApplicationInfo app = info.applicationInfo;
        if (app == null || app.nativeLibraryDir == null || app.sourceDir == null) { why[0] = NO_STARTER; return null; }
        File starter = new File(app.nativeLibraryDir, STARTER), apk = new File(app.sourceDir);
        String starterPath = starter.getAbsolutePath(), apkPath = apk.getAbsolutePath();
        if (!starter.isFile() || !apk.isFile() || !safePath(starterPath) || !safeApk(apkPath)) {
            why[0] = NO_STARTER;
            return null;
        }
        return new Install(build, apkPath, starterPath, info.lastUpdateTime, info.getLongVersionCode(), app.uid);
    }

    /** Only the characters Android uses in app folders, so the path can't break out of its quotes. Pure. */
    static boolean safePath(String path) {
        return safe(path) && path.endsWith("/" + STARTER);
    }

    /** The install's own APK, under the same rules. Pure. */
    static boolean safeApk(String path) {
        return safe(path) && path.endsWith("/base.apk");
    }

    private static boolean safe(String path) {
        return path != null && path.startsWith("/data/app/") && path.matches("[A-Za-z0-9/._~=+-]+")
                && !path.contains("/../") && !path.contains("//");
    }

    /** The command the root shell runs: the starter, killed after COMMAND_SECONDS, given its own APK. Pure. */
    static String command(Install install) {
        return "/system/bin/timeout -s KILL " + COMMAND_SECONDS + " '" + install.starter() + "' '--apk="
                + install.apk() + "'";
    }

    /** Reads the Shizuku app's own row in Magisk's grants: only an app UID (a plain number). Null otherwise. Pure. */
    static String policyStatement(int uid) {
        return uid >= MagiskGrant.FIRST_APPLICATION_UID && MagiskGrant.supportedUser(uid)
                ? "SELECT policy, until FROM policies WHERE uid=" + uid : null;
    }

    /** A successful command alone says nothing about the decision. Never delegate on ambiguous output. */
    static String policyError(boolean success, java.util.List<String> rows, long nowSeconds) {
        if (!success || rows == null || rows.size() != 1 || nowSeconds <= 0) return policyUnverified();
        String line = rows.get(0);
        if (line == null || line.length() > 80) return policyUnverified();
        String[] fields = line.trim().split("\\s*\\|\\s*", -1);
        if (fields.length != 2) return policyUnverified();
        String policy = fields[0], until = fields[1];
        if (policy.startsWith("until=")) { policy = fields[1]; until = fields[0]; }
        if (!until.matches("until=(0|[1-9][0-9]{0,18})")) return policyUnverified();
        long end;
        try { end = Long.parseLong(until.substring(6)); }
        catch (NumberFormatException invalid) { return policyUnverified(); }
        if (end != 0 && end <= nowSeconds) return policyUnverified();
        if ("policy=1".equals(policy)) return SHIZUKU_DENIED;
        return "policy=2".equals(policy) ? null : policyUnverified();
    }

    /** The first Magisk binary Android shows Toolkit (as Remove root access looks for it), or null without Magisk. */
    private static String magisk() {
        for (String path : MagiskGrant.BINARIES) {
            java.nio.file.Path file = java.nio.file.Paths.get(path);
            try {
                if (java.nio.file.Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                        && java.nio.file.Files.isExecutable(file)) return path;
            } catch (SecurityException hidden) { /* Not visible to Toolkit: try the next */ }
        }
        return null;
    }

    /**
     * Starts Shizuku with root on a worker thread; {@code done} gets null on success or a message, on the main
     * thread. Call on the main thread. One start at a time: a second call gets BUSY. The start holds Toolkit's shared
     * Shizuku lifecycle lease (the main app's and the Pod page's Start, Stop and Restart take the same one), and
     * Remove root access refuses while it runs and is checked again right before the starter runs.
     */
    static void start(Context context, PrivilegeBridge bridge, Consumer<String> done) {
        Handler main = new Handler(Looper.getMainLooper());
        if (running) { done.accept(BUSY); return; }
        if (RootTurnOff.running() || bridge == null) { done.accept(BUSY_OTHER); return; }
        if (!PrivilegeBridge.suPresent()) { done.accept(NOT_ROOTED); return; }
        if (!ExternalDisplayMonitor.isExternalOrMiracastActive(context)
                && !Boolean.TRUE.equals(com.topjohnwu.superuser.Shell.isAppGrantedRoot())) {
            done.accept(NEEDS_DISPLAY);
            return;
        }
        String[] why = new String[1];
        Install install = read(context, why);
        if (install == null) { done.accept(why[0]); return; }
        Context app = context.getApplicationContext();
        Object owner = new Object();
        if (!bridge.beginShizukuLifecycle(owner)) { done.accept(BUSY_OTHER); return; }
        running = true;
        // Renews the lease right before the starter runs (the root prompt can take most of it).
        Runnable renew = () -> main.post(() -> bridge.shizukuLifecycleDispatched(owner));
        Thread worker = new Thread(() -> {
            String result = run(app, install, renew);
            main.post(() -> {
                running = false;
                bridge.endShizukuLifecycle(owner);
                done.accept(result);
            });
        }, "ToolkitShizukuRootStart");
        worker.setDaemon(true);
        worker.start();
    }

    private static String run(Context app, Install install, Runnable renew) {
        com.topjohnwu.superuser.Shell shell = null;
        try {
            shell = com.topjohnwu.superuser.Shell.Builder.create().setTimeout(SHELL_SECONDS).build();
            if (!shell.isRoot()) return DENIED;
            // The install as it is now, right before the starter runs: the same build, APK, starter and install time.
            String[] why = new String[1];
            Install now = read(app, why);
            if (now == null || !now.equals(install)) return CHANGED;
            if (RootTurnOff.running()) return BUSY_OTHER;
            String magisk = magisk(), statement = policyStatement(install.uid());
            if (magisk == null || statement == null) return policyUnverified();
            java.util.List<String> rows = new java.util.ArrayList<>();
            try {
                var result = shell.newJob().add("'" + magisk + "' --sqlite '" + statement + "'").to(rows)
                        .enqueue().get(10L, TimeUnit.SECONDS);
                String error = policyError(result.isSuccess(), rows, System.currentTimeMillis() / 1000L);
                if (error != null) return error;
            } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException failed) {
                return policyUnverified();
            }
            // The manager query can take seconds. Check the install again before launching.
            if (!install.equals(read(app, why))) return CHANGED;
            if (RootTurnOff.running()) return BUSY_OTHER;
            renew.run();
            Future<com.topjohnwu.superuser.Shell.Result> job = shell.newJob().add(command(install)).enqueue();
            com.topjohnwu.superuser.Shell.Result out;
            try {
                out = job.get(COMMAND_SECONDS + 10L, TimeUnit.SECONDS);
            } catch (java.util.concurrent.TimeoutException late) {
                Log.w(TAG, "Root start timed out");
                return timedOut();
            }
            Log.i(TAG, "Root start exit=" + out.getCode());
            if (!out.isSuccess()) return FAILED;
            return answersAsRoot() ? null : notConfirmed();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return FAILED;
        } catch (Exception | LinkageError failed) {
            Log.w(TAG, "Root start failed: " + failed.getClass().getSimpleName());
            return FAILED;
        } finally {
            if (shell != null) {
                try { shell.close(); } catch (java.io.IOException | RuntimeException ignored) { }
            }
        }
    }

    /** A Shizuku server answers in this process as root (the starter returns once it has forked the server). */
    private static boolean answersAsRoot() throws InterruptedException {
        long end = SystemClock.elapsedRealtime() + CONFIRM_MS;
        while (SystemClock.elapsedRealtime() < end) {
            try {
                if (rikka.shizuku.Shizuku.pingBinder() && rikka.shizuku.Shizuku.getUid() == 0) return true;
            } catch (RuntimeException notYet) {
                // The old server's Binder died and the new one hasn't been received yet.
            }
            Thread.sleep(300L);
        }
        return false;
    }
}
