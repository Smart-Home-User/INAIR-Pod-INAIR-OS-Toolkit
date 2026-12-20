package app.inairos.toolkit;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.os.Looper;
import android.os.Process;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Feasibility only, on the disposable emulator with app_process (the helper's way of running), as shell or root: can
 * this process open a Bluetooth LE GATT server and add an HID service? Prints one PASS or FAIL line. Closes its server.
 */
public final class BtGatt1098Probe {
    private BtGatt1098Probe() {}

    public static void main(String[] args) {
        BluetoothGattServer server = null;
        try {
            Looper.prepareMainLooper();
            Class<?> type = Class.forName("android.app.ActivityThread");
            Object thread = type.getMethod("systemMain").invoke(null);
            Context system = (Context) type.getMethod("getSystemContext").invoke(thread);
            int uid = Process.myUid();
            Context context;
            BluetoothManager manager;
            BluetoothPairingPlatform platform = new BluetoothPairingPlatform(system);
            java.lang.reflect.Method framework = BluetoothPairingPlatform.class.getDeclaredMethod("ensureFrameworkManager");
            framework.setAccessible(true);
            if (!(Boolean) framework.invoke(platform)) throw new AssertionError("No Bluetooth framework manager");
            if (uid == 2000) {
                java.lang.reflect.Method shell = BluetoothPairingPlatform.class.getDeclaredMethod("createShellContext");
                shell.setAccessible(true);
                context = (Context) shell.invoke(platform);
                if (context == null) throw new AssertionError("No shell context");
                manager = context.getSystemService(BluetoothManager.class);
            } else if (uid == 0) {
                context = system;
                manager = system.getSystemService(BluetoothManager.class);
            } else throw new AssertionError("Not shell or root: " + uid);
            if (manager == null) throw new AssertionError("No BluetoothManager");
            CountDownLatch added = new CountDownLatch(1);
            AtomicInteger status = new AtomicInteger(-1);
            BluetoothGattServerCallback callback = new BluetoothGattServerCallback() {
                @Override public void onServiceAdded(int result, BluetoothGattService service) {
                    status.set(result); added.countDown();
                }
            };
            java.lang.reflect.Method open = BluetoothManager.class.getMethod("openGattServer", Context.class,
                    BluetoothGattServerCallback.class, int.class, boolean.class);
            server = (BluetoothGattServer) open.invoke(manager, context, callback, BluetoothDevice.TRANSPORT_LE, false);
            if (server == null) throw new AssertionError("openGattServer returned null");
            BluetoothGattService hid = new BluetoothGattService(UUID.fromString("00001812-0000-1000-8000-00805f9b34fb"),
                    BluetoothGattService.SERVICE_TYPE_PRIMARY);
            hid.addCharacteristic(new BluetoothGattCharacteristic(UUID.fromString("00002a4b-0000-1000-8000-00805f9b34fb"),
                    BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED));
            if (!server.addService(hid)) throw new AssertionError("addService returned false");
            if (!added.await(5, TimeUnit.SECONDS)) throw new AssertionError("No onServiceAdded within 5 s");
            if (status.get() != 0) throw new AssertionError("onServiceAdded status " + status.get());
            String map = shell("dumpsys bluetooth_manager");
            int at = map.indexOf("GATT Handle Map");
            boolean listed = at >= 0 && map.indexOf("00001812-0000-1000-8000-00805f9b34fb", at) > at;
            if (!listed) throw new AssertionError("HID service not in the GATT handle map");
            System.out.println("PASS uid " + uid + ": GATT server opened, HID service added and listed");
        } catch (Throwable failure) {
            Throwable cause = failure instanceof java.lang.reflect.InvocationTargetException ? failure.getCause() : failure;
            System.out.println("FAIL " + (cause instanceof AssertionError ? cause.getMessage() : String.valueOf(cause)));
        } finally {
            if (server != null) try { server.close(); } catch (RuntimeException ignored) { }
        }
        System.exit(0);
    }

    private static String shell(String command) throws Exception {
        java.lang.Process p = Runtime.getRuntime().exec(command);
        StringBuilder out = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            for (String line; (line = r.readLine()) != null; ) out.append(line).append('\n');
        }
        p.waitFor(10, TimeUnit.SECONDS);
        return out.toString();
    }
}
