package app.inairos.toolkit;

import android.content.AttributionSource;
import android.content.Context;
import android.os.Looper;
import android.os.Process;

/**
 * Root-mode Bluetooth pairing, on the disposable emulator with app_process as root (adb shell su 0). Builds the root
 * helper's context the way libsu's root service does (the system thread, then Toolkit's package context) and runs
 * the same readiness check Remove device, Re-pair and the pairing prompt use. Prints one PASS or FAIL line and the
 * identities involved (uid and package only).
 */
public final class BtPairingRoot1112Probe {
    private BtPairingRoot1112Probe() {}

    public static void main(String[] args) {
        BluetoothPairingPlatform platform = null;
        try {
            Looper.prepareMainLooper();
            if (Process.myUid() != 0) throw new AssertionError("Not root: " + Process.myUid());
            Class<?> type = Class.forName("android.app.ActivityThread");
            Object thread = type.getMethod("systemMain").invoke(null);
            Context system = (Context) type.getMethod("getSystemContext").invoke(thread);
            Context app = system.createPackageContext("app.inairos.toolkit",
                    Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
            System.out.println("framework " + describe(AttributionSource.myAttributionSource()));
            System.out.println("system " + describe(system.getAttributionSource()));
            System.out.println("helper " + describe(app.getAttributionSource()));
            // The identity check itself, with the identities this root process really has (the Pod runs API 34 only,
            // so the full readiness check below only runs there).
            java.lang.reflect.Method valid = BluetoothPairingPlatform.class.getDeclaredMethod("validSource",
                    Context.class, AttributionSource.class, int.class, AttributionSource.class);
            valid.setAccessible(true);
            AttributionSource framework = AttributionSource.myAttributionSource();
            if (!(Boolean) valid.invoke(null, app, framework, 0, framework))
                throw new AssertionError("Root helper refused its own framework identity " + describe(framework));
            AttributionSource asSystem = new AttributionSource.Builder(1000).setPackageName("android").build();
            if (!(Boolean) valid.invoke(null, app, asSystem, 0, asSystem)) throw new AssertionError("Root fallback (system) refused");
            AttributionSource asToolkit = new AttributionSource.Builder(0).setPackageName("app.inairos.toolkit").build();
            if ((Boolean) valid.invoke(null, app, asToolkit, 0, asToolkit)) throw new AssertionError("Root accepted under Toolkit's package");
            AttributionSource asShell = new AttributionSource.Builder(2000).setPackageName("com.android.shell").build();
            if ((Boolean) valid.invoke(null, app, asShell, 0, asShell)) throw new AssertionError("Root accepted a shell identity");
            if ((Boolean) valid.invoke(null, app, asSystem, 0, framework)) throw new AssertionError("Root accepted a source unlike the framework's");
            if (!(Boolean) valid.invoke(null, app, asShell, 2000, asShell)) throw new AssertionError("Shell helper refused its identity");
            AttributionSource shellAsToolkit = new AttributionSource.Builder(2000).setPackageName("app.inairos.toolkit").build();
            if ((Boolean) valid.invoke(null, app, shellAsToolkit, 2000, shellAsToolkit)) throw new AssertionError("Shell accepted under Toolkit's package");
            if (android.os.Build.VERSION.SDK_INT == 34) {
                platform = new BluetoothPairingPlatform(app);
                int result = platform.prepare(new BluetoothPairingHelper.Observer() {
                    @Override public void request(String address, String label, int variant, int key) {}
                    @Override public void ended(String address, int reason) {}
                });
                if (result != BluetoothPairingEvent.NONE) throw new AssertionError("Root helper refused Bluetooth pairing, reason " + result);
            }
            System.out.println("PASS uid 0: the root helper's identity passes (" + describe(framework)
                    + "), Toolkit's package and shell under root are refused, shell unchanged");
        } catch (Throwable failure) {
            Throwable cause = failure instanceof java.lang.reflect.InvocationTargetException ? failure.getCause() : failure;
            System.out.println("FAIL " + (cause instanceof AssertionError ? cause.getMessage() : String.valueOf(cause)));
        } finally {
            if (platform != null) try { platform.close(); } catch (RuntimeException ignored) { }
        }
        System.exit(0);
    }

    private static String describe(AttributionSource source) {
        return source == null ? "none" : "uid=" + source.getUid() + " package=" + source.getPackageName();
    }
}
