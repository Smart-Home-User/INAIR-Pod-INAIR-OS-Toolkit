package app.inairos.toolkit;

import android.os.Binder;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemClock;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Run with app_process as shell, or as root, on the disposable emulator (as the privileged helper runs): offers a
 * stand-in Shizuku server to a running Toolkit exactly as the helper does (ToolkitBinderOffer) and checks that
 * Toolkit's own process received it: its Shizuku library calls the stand-in back from Toolkit's UID. Also checks that
 * a Toolkit that isn't running is never started by an offer. Prints one PASS or FAIL line.
 */
public final class BinderOffer1122Probe {
    private static final String DESCRIPTOR = "moe.shizuku.server.IShizukuService";
    private static int checks;

    private BinderOffer1122Probe() {}

    /** Stands in for Shizuku's server: counts Toolkit's calls, grants nothing (every reply reads as zero/false). */
    private static final class Server extends Binder {
        final AtomicInteger calls = new AtomicInteger();
        volatile int caller = -1;

        Server() { attachInterface(null, DESCRIPTOR); }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code == INTERFACE_TRANSACTION) return superTransact(code, data, reply, flags);
            caller = Binder.getCallingUid();
            calls.incrementAndGet();
            if (reply != null) reply.writeNoException();
            return true;
        }

        private boolean superTransact(int code, Parcel data, Parcel reply, int flags) {
            try { return super.onTransact(code, data, reply, flags); }
            catch (android.os.RemoteException failed) { return false; }
        }
    }

    public static void main(String[] args) {
        String result;
        try {
            if (Looper.getMainLooper() == null) Looper.prepareMainLooper();
            shell("am", "force-stop", ToolkitBinderOffer.PACKAGE);
            SystemClock.sleep(800);
            IBinder token = new Binder();
            Server server = new Server();
            check(!ToolkitBinderOffer.toolkitRunning(), "Toolkit stopped");
            check(ToolkitBinderOffer.NOT_RUNNING.equals(ToolkitBinderOffer.offer(server, token)), "Not offered to a stopped Toolkit");
            SystemClock.sleep(500);
            check(!ToolkitBinderOffer.toolkitRunning(), "...and Toolkit wasn't started by it");
            check(ToolkitBinderOffer.offer(null, token).contains("ended"), "No source: nothing offered");
            shell("am", "start", "-n", ToolkitBinderOffer.PACKAGE + "/.MainActivity");
            check(await(() -> ToolkitBinderOffer.toolkitRunning(), 15_000), "Toolkit runs");
            SystemClock.sleep(1500);
            String offered = ToolkitBinderOffer.offer(server, token);
            check("sent".equals(offered), "Offered: " + offered);
            int toolkitUid = uid();
            check(await(() -> server.calls.get() > 0, 8_000), "Toolkit's Shizuku library took the connection");
            check(toolkitUid > 10_000 && server.caller == toolkitUid, "...from Toolkit's own process: " + server.caller);
            result = "PASS " + checks + " checks: the helper hands a running Toolkit its Shizuku connection, never starts a stopped one";
        } catch (Throwable failure) {
            result = "FAIL " + failure;
        } finally {
            try { shell("am", "force-stop", ToolkitBinderOffer.PACKAGE); } catch (Throwable ignored) {}
        }
        System.out.println(result);
        System.out.flush();
        System.exit(result.startsWith("PASS") ? 0 : 1);
    }

    private interface Condition { boolean met(); }

    private static boolean await(Condition condition, long timeout) {
        long until = SystemClock.uptimeMillis() + timeout;
        while (SystemClock.uptimeMillis() < until) {
            if (condition.met()) return true;
            SystemClock.sleep(150);
        }
        return condition.met();
    }

    private static int uid() throws Exception {
        String line = BoundedCommand.run(3000, "/system/bin/pm", "list", "packages", "-U", ToolkitBinderOffer.PACKAGE);
        if (line == null) return -1;
        for (String entry : line.split("\\n")) {
            if (entry.trim().startsWith("package:" + ToolkitBinderOffer.PACKAGE + " uid:"))
                return Integer.parseInt(entry.substring(entry.indexOf("uid:") + 4).trim());
        }
        return -1;
    }

    private static void shell(String... command) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        process.getInputStream().transferTo(java.io.OutputStream.nullOutputStream());
        process.waitFor();
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }
}
