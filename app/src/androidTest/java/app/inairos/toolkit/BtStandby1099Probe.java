package app.inairos.toolkit;

import android.content.Context;
import android.os.Binder;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Disposable emulator only, run with app_process as shell (how the helper runs): the helper's standby logs every arm,
 * disarm, release and skipped hold, so a Toolkit close that leaves no copy can be told apart on the Pod (an unarmed
 * helper, an owner watch already ended, a hold that didn't apply). Needs Toolkit's Nearby devices and Bluetooth on.
 * One PASS or FAIL line at the end.
 */
public final class BtStandby1099Probe {
    private BtStandby1099Probe() {}

    public static void main(String[] args) {
        BluetoothInputStandby standby = null;
        try {
            Looper.prepareMainLooper();
            Class<?> type = Class.forName("android.app.ActivityThread");
            Object thread = type.getMethod("systemMain").invoke(null);
            Context system = (Context) type.getMethod("getSystemContext").invoke(thread);
            int uid = Process.myUid();
            if (uid != 2000 && uid != 0) throw new AssertionError("Run as shell or root, not " + uid);
            standby = new BluetoothInputStandby(system);
            byte[] pnp = {2, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00};
            IBinder token = new Binder();
            check(standby.arm(token, true, pnp, new String[0], new int[0]), "arm refused");
            check(standby.arm(token, true, pnp, new String[0], new int[0]), "second arm refused");
            check(!standby.arm(token, true, pnp, new String[1], new int[0]), "a mismatched arm was accepted");
            // A release from another process (no token here) ends the first one's watch; nothing was held.
            check(standby.release(null, "probe") == BluetoothInputStandby.NOTHING, "release found a copy");
            // By name: 1099 returns whether cleanup ran, 1098's returned nothing (the previous-build run uses 1098's class).
            Object disarmed = BluetoothInputStandby.class.getDeclaredMethod("disarm").invoke(standby);
            check(disarmed == null || Boolean.TRUE.equals(disarmed), "disarm wasn't confirmed");
            standby.holdForTest(true, pnp);
            long until = SystemClock.elapsedRealtime() + 5_000;
            while (!standby.holding() && SystemClock.elapsedRealtime() < until) SystemClock.sleep(50);
            check(standby.holding(), "the copy wasn't registered within 5 s");
            check(standby.release(null, "probe") == BluetoothInputStandby.RELEASED, "release didn't release the copy");
            standby.hold(0);  // An older generation: skipped
            SystemClock.sleep(300);
            List<String> lines = traces();
            String[] expected = {
                    "stage=armed-new-owner value=0", "stage=armed value=0", "stage=arm-refused value=1",
                    "stage=release-probe value=11", "stage=disarmed value=0", "stage=held value=",
                    "stage=released-probe value=0", "stage=release-probe value=0", "stage=hold-skipped value=2"};
            int at = 0;
            for (String want : expected) {
                while (at < lines.size() && !lines.get(at).contains(want)) at++;
                check(at < lines.size(), "no trace '" + want + "' in order (" + lines.size() + " lines)");
                at++;
            }
            System.out.println("PASS uid " + uid + ": " + expected.length + " standby traces in order");
        } catch (Throwable failure) {
            Throwable cause = failure instanceof java.lang.reflect.InvocationTargetException ? failure.getCause() : failure;
            System.out.println("FAIL " + (cause instanceof AssertionError ? cause.getMessage() : String.valueOf(cause)));
        } finally {
            if (standby != null) standby.close();
        }
        System.exit(0);
    }

    private static void check(boolean ok, String text) { if (!ok) throw new AssertionError(text); }

    /** This process's INAIRBtStandby lines, oldest first. */
    private static List<String> traces() throws Exception {
        java.lang.Process p = Runtime.getRuntime().exec(new String[]{"logcat", "-d", "-v", "brief",
                "--pid=" + Process.myPid(), "-s", "INAIRBtStandby:I"});
        List<String> lines = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            for (String line; (line = r.readLine()) != null; ) if (line.contains("stage=")) lines.add(line);
        }
        p.waitFor(10, TimeUnit.SECONDS);
        return lines;
    }
}
