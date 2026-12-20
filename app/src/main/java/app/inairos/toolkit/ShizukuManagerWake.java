package app.inairos.toolkit;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.util.Log;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;

import rikka.shizuku.Shizuku;

/**
 * Brings up the Shizuku app's process without showing it, so a new Toolkit helper can hand its
 * Binder over. INAIR refuses to start Shizuku's content provider in the background (it logs
 * "locked startProcess ... process is bad"), which leaves Toolkit waiting after every update
 * until someone opens Shizuku. Activity starts are allowed, so this starts Shizuku's invisible
 * ShellRequestHandlerActivity with no action (it only finishes) on the Pod display, using the
 * flags INAIR's own Pod activities use so it stays off the external display. Runs the one fixed
 * command through Shizuku with the server's shell identity; nothing from callers reaches it.
 */
final class ShizukuManagerWake {
    static final String MANAGER = "moe.shizuku.privileged.api";
    private static final String COMPONENT = MANAGER + "/moe.shizuku.manager.legacy.ShellRequestHandlerActivity";
    private static final String TAG = "INAIRPrivilege";

    private ShizukuManagerWake() {}

    /**
     * The Shizuku app's own server, started without root (shell, 2000) or with root (0, "Runs as: Root"): both hand
     * a new helper's Binder over through the same Shizuku app. Sui has no such app, so it's left alone.
     */
    static boolean serverUidAllowed(int uid, boolean sui) {
        return uid == 2000 || (uid == 0 && !sui);
    }

    private static boolean sui() {
        try { return rikka.sui.Sui.isSui(); } catch (RuntimeException | LinkageError unavailable) { return false; }
    }

    /** The fixed command: sh only merges am's stderr into stdout, so refusals are seen. */
    static String[] command() {
        return new String[]{"/system/bin/sh", "-c", "exec /system/bin/timeout 5 /system/bin/am start --user 0"
                + " --display 0 -f " + NativeRecoveryLaunch.FLAGS + " -n " + COMPONENT + " 2>&1"};
    }

    /** True for am's "Starting: Intent" with no error or refusal, as Android 14 prints them. */
    static boolean accepted(int exit, String output) {
        return exit == 0 && output.contains("Starting: Intent") && !output.contains("Error")
                && !output.contains("Warning: Activity not started") && !output.contains("Exception");
    }

    /**
     * Blocking, call off the main thread. True when Android accepted the start. Only for the
     * Shizuku app's own server, with or without root, and the Shizuku app installed (not Sui,
     * see {@link #serverUidAllowed}). {@code wanted} and {@code server} are checked
     * again right before the command is sent, so a Stop, Root choice or new server in the
     * meantime sends nothing; a command already sent can't be taken back.
     */
    static boolean start(Context context, IBinder server, BooleanSupplier wanted) {
        java.lang.Process process = null;
        try {
            if (server == null || !Shizuku.pingBinder() || Shizuku.getBinder() != server
                    || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED
                    || !serverUidAllowed(Shizuku.getUid(), sui())) return false;
            context.getPackageManager().getPackageInfo(MANAGER, 0);
            // Private in the 13.x client, still served by the server; avoids a helper process,
            // which is exactly what can't start yet.
            Method spawn = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            spawn.setAccessible(true);
            if (!wanted.getAsBoolean() || Shizuku.getBinder() != server) return false;
            process = (java.lang.Process) spawn.invoke(null, command(), null, null);
            if (process == null) return false;
            process.getOutputStream().close();
            StringBuilder output = new StringBuilder();
            try (InputStream in = process.getInputStream()) {
                byte[] buffer = new byte[256];
                int read;
                while ((read = in.read(buffer)) > 0 && output.length() < 600)
                    output.append(new String(buffer, 0, read, java.nio.charset.StandardCharsets.US_ASCII));
            }
            int exit = process.waitFor();
            boolean started = accepted(exit, output.toString());
            Log.i(TAG, "Shizuku app quiet start " + (started ? "accepted" : "refused exit=" + exit));
            return started;
        } catch (PackageManager.NameNotFoundException missing) {
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Throwable unavailable) {
            Throwable cause = unavailable instanceof java.lang.reflect.InvocationTargetException
                    && unavailable.getCause() != null ? unavailable.getCause() : unavailable;
            Log.w(TAG, "Shizuku app quiet start unavailable: " + cause.getClass().getSimpleName());
            return false;
        } finally {
            // The remote process proxy can throw if Shizuku died meanwhile.
            if (process != null) try { process.destroy(); } catch (Throwable ignored) {}
        }
    }
}
