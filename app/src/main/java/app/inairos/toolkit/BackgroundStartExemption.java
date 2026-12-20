package app.inairos.toolkit;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Helper-side (shell/root) switch for one app's background-start exemption app-op. INAIR
 * re-launches every new app window with fresh launch options, so a start that runs as another
 * app (an app shortcut, a PendingIntent) only passes Android's background-start rule when that
 * app itself may start from the background. Toolkit turns the exemption on just around one
 * launch and back to default right after, and only ever undoes an exemption it turned on.
 * The app-op is fixed; packages are validated; nothing else can be changed through this class.
 */
final class BackgroundStartExemption {
    static final String OP = "SYSTEM_EXEMPT_FROM_ACTIVITY_BG_START_RESTRICTION";
    private static final String OVERLAY_OP = "SYSTEM_ALERT_WINDOW";

    /**
     * Turns the exemption on or back to default, reading the prior state first so an exemption
     * Toolkit didn't set is never claimed or undone. Returns:
     * "allow" (Toolkit turned it on), "already" (it was already on), "default" (it is off),
     * "uncertain" (the change ran but couldn't be confirmed), "missing" (no such app) or "failed".
     */
    static String apply(Context context, String packageName, boolean allow) {
        String user = user(context, packageName);
        if (user == null) return "missing";
        Boolean before = isAllowed(user, packageName, OP);
        if (before == null) return "failed";
        if (allow && before) return "already";
        if (!allow && !before) return "default"; // Nothing to undo (or someone else changed it).
        String[] set = {"/system/bin/cmd", "appops", "set", "--user", user,
                packageName, OP, allow ? "allow" : "default"};
        if (run(set) == null) return "uncertain";
        Boolean after = isAllowed(user, packageName, OP);
        if (after == null) return "uncertain";
        if (allow) return after ? "allow" : "failed";
        return after ? "failed" : "default";
    }

    /** True when the app holds the exemption now, false when not, null when it couldn't be read. */
    static Boolean isExempt(Context context, String packageName) {
        String user = user(context, packageName);
        return user == null ? null : isAllowed(user, packageName, OP);
    }

    /**
     * True when the app can already start from the background without Toolkit's help: it holds
     * the exemption or "Display over other apps". Null when the state couldn't be read.
     */
    static Boolean canStartOnItsOwn(Context context, String packageName) {
        String user = user(context, packageName);
        if (user == null) return null;
        Boolean exempt = isAllowed(user, packageName, OP);
        if (exempt == null) return null;
        if (exempt) return true;
        return isAllowed(user, packageName, OVERLAY_OP);
    }

    private static String user(Context context, String packageName) {
        if (!LaunchTarget.validPackage(packageName)) return null;
        try {
            int uid = context.getPackageManager().getApplicationInfo(packageName, 0).uid;
            return Integer.toString(uid / 100_000); // Android allocates 100000 UIDs per user.
        } catch (Exception missing) {
            return null;
        }
    }

    /** True/false for the current mode, or null when it couldn't be read. */
    private static Boolean isAllowed(String user, String packageName, String op) {
        String state = run(new String[]{"/system/bin/cmd", "appops", "get", "--user", user,
                packageName, op});
        return state == null ? null : state.contains(op + ": allow");
    }

    /**
     * Runs a short fixed command; returns its output, or null on a non-zero exit or timeout. The
     * deadline is enforced before reading: these commands print well under the pipe buffer, so a
     * finished command's output is still readable and a hung one can't block the caller.
     */
    private static String run(String[] command) {
        java.lang.Process process = null;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
            if (!process.waitFor(5L, TimeUnit.SECONDS)) return null;
            if (process.exitValue() != 0) return null;
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            try (InputStream in = process.getInputStream()) {
                byte[] buffer = new byte[512];
                int read;
                while (output.size() < 4096 && (read = in.read(buffer)) > 0) output.write(buffer, 0, read);
            }
            return output.toString(StandardCharsets.UTF_8.name());
        } catch (IOException failure) {
            return null;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            if (process != null) process.destroyForcibly();
        }
    }

    private BackgroundStartExemption() {}
}
