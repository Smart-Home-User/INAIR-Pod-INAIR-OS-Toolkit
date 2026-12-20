package app.inairos.toolkit;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Disposable emulator only, run with app_process as shell (how the helper runs): registers Toolkit's Bluetooth Input
 * services, removes them as Toolkit's death would, lets BluetoothInputStandby hold its copy, compares the attribute
 * handles and releases it as Toolkit's return does. One PASS or FAIL line at the end.
 */
public final class BtStandby1098Probe {
    private BtStandby1098Probe() {}

    public static void main(String[] args) {
        BluetoothGattServer server = null;
        BluetoothInputStandby standby = null;
        try {
            Looper.prepareMainLooper();
            Class<?> type = Class.forName("android.app.ActivityThread");
            Object thread = type.getMethod("systemMain").invoke(null);
            Context system = (Context) type.getMethod("getSystemContext").invoke(thread);
            int uid = Process.myUid();
            if (uid != 2000 && uid != 0) throw new AssertionError("Run as shell or root, not " + uid);
            BluetoothPairingPlatform platform = new BluetoothPairingPlatform(system);
            if (!platform.ensureFrameworkManager()) throw new AssertionError("No Bluetooth framework manager");
            Context shell = uid == 2000 ? platform.createShellContext() : system;  // Root: the system context
            if (shell == null) throw new AssertionError("No shell context");
            BluetoothManager manager = shell.getSystemService(BluetoothManager.class);
            LinkedBlockingQueue<Integer> added = new LinkedBlockingQueue<>();
            BluetoothGattServerCallback callback = new BluetoothGattServerCallback() {
                @Override public void onServiceAdded(int status, BluetoothGattService service) { added.add(status); }
            };
            java.lang.reflect.Method open = BluetoothManager.class.getMethod("openGattServer", Context.class,
                    BluetoothGattServerCallback.class, int.class, boolean.class);
            // Toolkit's own set.
            server = (BluetoothGattServer) open.invoke(manager, shell, callback, BluetoothDevice.TRANSPORT_LE, false);
            if (server == null) throw new AssertionError("openGattServer returned null");
            for (BluetoothGattService service : BluetoothMouseServices.build(true).services) {
                if (!server.addService(service)) throw new AssertionError("addService returned false");
                Integer status = added.poll(5, TimeUnit.SECONDS);
                if (status == null || status != 0) throw new AssertionError("onServiceAdded " + status);
            }
            List<String> before = ourEntries();
            if (before.isEmpty()) throw new AssertionError("Toolkit's services not in the handle map");
            // Toolkit's process ends: its server goes, the helper's copy comes.
            server.close(); server = null;
            standby = new BluetoothInputStandby(system);
            byte[] pnp = {2, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00};  // Source, vendor, product, version (little endian)
            standby.holdForTest(true, pnp);
            if (args.length > 0 && args[0].equals("refused")) {
                // Toolkit without Nearby devices (revoked by the caller): the helper must not hold the services for it.
                SystemClock.sleep(1_500);
                if (standby.holding() || !ourEntries().isEmpty()) throw new AssertionError("Held without Toolkit's Nearby devices");
                System.out.println("PASS uid " + uid + ": refused without Toolkit's Nearby devices");
                standby.close();
                System.exit(0);
            }
            long until = SystemClock.elapsedRealtime() + 5_000;
            while (!standby.holding() && SystemClock.elapsedRealtime() < until) SystemClock.sleep(50);
            if (!standby.holding()) throw new AssertionError("The copy wasn't registered within 5 s");
            List<String> held = ourEntries();
            if (!held.equals(before)) throw new AssertionError("Handles moved: " + before + " -> " + held);
            // Toolkit coming back releases it (the helper's releaseBluetoothInputStandby).
            if (!standby.release("test")) throw new AssertionError("release() found no copy");
            if (standby.holding() || !ourEntries().isEmpty()) throw new AssertionError("Released, but its services are still listed");
            System.out.println("PASS uid " + uid + ": same " + held.size() + " handles held, then released");
        } catch (Throwable failure) {
            Throwable cause = failure instanceof java.lang.reflect.InvocationTargetException ? failure.getCause() : failure;
            System.out.println("FAIL " + (cause instanceof AssertionError ? cause.getMessage() : String.valueOf(cause)));
        } finally {
            if (server != null) try { server.close(); } catch (RuntimeException ignored) { }
            if (standby != null) standby.close();
        }
        System.exit(0);
    }

    /** The handle map entries ("[handle] Kind uuid") of the server holding the input service (0x1812). */
    private static List<String> ourEntries() throws Exception {
        String map = shell("dumpsys bluetooth_manager");
        int at = map.indexOf("GATT Handle Map");
        List<String> rows = new ArrayList<>();
        if (at < 0) return rows;
        String serverId = null;
        List<String[]> parsed = new ArrayList<>();
        for (String line : map.substring(at).split("\n")) {
            String t = line.trim();
            int colon = t.indexOf(": [");
            if (colon <= 0 || !t.substring(0, colon).chars().allMatch(Character::isDigit)) continue;
            String id = t.substring(0, colon), rest = t.substring(colon + 2).replaceAll("\\s+", " ").replace(", started true", "");
            parsed.add(new String[]{id, rest});
            if (rest.contains("Service 00001812-0000-1000-8000-00805f9b34fb")) serverId = id;
        }
        if (serverId == null) return rows;
        for (String[] row : parsed) if (row[0].equals(serverId)) rows.add(row[1]);
        return rows;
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
