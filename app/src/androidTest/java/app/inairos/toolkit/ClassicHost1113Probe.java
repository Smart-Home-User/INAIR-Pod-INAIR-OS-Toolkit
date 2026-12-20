package app.inairos.toolkit;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.os.Binder;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import java.util.concurrent.atomic.AtomicReference;

/**
 * ClassicMouseHost (the helper's part of Classic Bluetooth Input) on a disposable API 34 emulator, as root with
 * app_process: the helper's own identity (system thread, Toolkit's package context), the real Bluetooth stack. Modes:
 * status · on · off · pair SECONDS (the Pair window: discoverable, owner checks, scan mode restored). Prints fixed lines.
 */
public final class ClassicHost1113Probe {
    private ClassicHost1113Probe() {}

    public static void main(String[] args) {
        String mode = args.length > 0 ? args[0] : "status";
        ClassicMouseHost host = null;
        try {
            Looper.prepareMainLooper();
            if (Process.myUid() != 0) throw new AssertionError("Not root: " + Process.myUid());
            Class<?> type = Class.forName("android.app.ActivityThread");
            Object thread = type.getMethod("systemMain").invoke(null);
            Context system = (Context) type.getMethod("getSystemContext").invoke(thread);
            Context app = system.createPackageContext("app.inairos.toolkit",
                    Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
            AtomicReference<String> last = new AtomicReference<>("");
            ClassicMouseHost made = new ClassicMouseHost(app);
            host = made;
            ClassicMouseHost probe = made;
            // The proxies' callbacks come on the main looper: the work runs on its own thread.
            Thread work = new Thread(() -> {
                int code = 0;
                try { run(probe, mode, args, last); }
                catch (Throwable failure) {
                    Throwable cause = failure instanceof java.lang.reflect.InvocationTargetException ? failure.getCause() : failure;
                    System.out.println("FAIL " + (cause instanceof AssertionError ? cause.getMessage() : String.valueOf(cause)));
                    code = 1;
                }
                try { probe.close(); } catch (RuntimeException ignored) { }
                System.exit(code);
            });
            work.start();
            Looper.loop();
        } catch (Throwable failure) {
            System.out.println("FAIL startup " + failure);
            if (host != null) try { host.close(); } catch (RuntimeException ignored) { }
            System.exit(1);
        }
    }

    private static void run(ClassicMouseHost host, String mode, String[] args, AtomicReference<String> last) throws Exception {
        IBinder owner = new Binder();
        // The helper's checks set up the Bluetooth framework in this process first (app_process has none).
        int initial = host.profile(ClassicMouseHost.READ);
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null && !mode.equals("status")) throw new AssertionError("No adapter (flags " + initial + ")");
        switch (mode) {
            case "status" -> {
                int read = host.profile(ClassicMouseHost.READ);
                if (read < 0) throw new AssertionError("Status unknown: " + read);
                System.out.println("PASS flags " + flags(read));
            }
            case "on" -> {
                int result = host.profile(ClassicMouseHost.TURN_ON);
                if (result < 0 || (result & ClassicMouseHost.PROFILE_ON) == 0 || (result & ClassicMouseHost.PROFILE_RUNNING) == 0)
                    throw new AssertionError("Turn on gave " + result);
                System.out.println("PASS on, flags " + flags(result));
            }
            case "off" -> {
                int result = host.profile(ClassicMouseHost.TURN_OFF);
                if (result < 0 || (result & ClassicMouseHost.PROFILE_OVERLAY) != 0)
                    throw new AssertionError("Turn off gave " + result);
                System.out.println("PASS off, flags " + flags(result));
            }
            case "pair" -> {
                int seconds = args.length > 1 ? Integer.parseInt(args[1]) : 3;
                int before = adapter.getScanMode();
                int result = host.discoverable(owner, true);
                if (result != ClassicMouseHost.OK) throw new AssertionError("Discoverable gave " + result);
                if (adapter.getScanMode() != 23) throw new AssertionError("Not discoverable: " + adapter.getScanMode());
                SystemClock.sleep(seconds * 1000L);
                host.discoverable(new Binder(), false);  // Another owner's Off
                if (adapter.getScanMode() != 23) throw new AssertionError("Another owner's Off ended the Pair window");
                if (host.discoverable(owner, false) != ClassicMouseHost.OK) throw new AssertionError("Off gave an error");
                SystemClock.sleep(500);
                if (adapter.getScanMode() == 23) throw new AssertionError("Still discoverable after Off");
                if (host.discoverable(owner, true) != ClassicMouseHost.OK || adapter.getScanMode() != 23)
                    throw new AssertionError("A second Pair window didn't open");
                host.discoverable(owner, false);
                SystemClock.sleep(500);
                System.out.println("PASS pair: discoverable, another owner's Off ignored, own Off restored scan mode "
                        + adapter.getScanMode() + " (was " + before + "), a second window opens");
            }
            default -> throw new AssertionError("Unknown mode " + mode);
        }
    }

    private static String flags(int value) {
        if (value < 0) return "failure " + value;
        return ((value & ClassicMouseHost.PROFILE_ON) != 0 ? "on" : "off")
                + ((value & ClassicMouseHost.PROFILE_RUNNING) != 0 ? " running" : " not-running")
                + ((value & ClassicMouseHost.PROFILE_ROOT) != 0 ? " root" : " no-root");
    }
}
