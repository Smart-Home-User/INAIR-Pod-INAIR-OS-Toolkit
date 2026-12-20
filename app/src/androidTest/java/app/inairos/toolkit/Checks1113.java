package app.inairos.toolkit;

import android.Manifest;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1113: Bluetooth Input's Classic connection, app side. The Classic reports are the Bluetooth LE ones byte for byte;
 * the Connection setting is device-only (searchable, listed in All settings, never backed up); with Classic chosen the
 * transport hands Connect and Pair to the Classic link, which registers the mouse in Toolkit's own process and lets it go
 * again after every refused start (Pair, without a helper here, says what it needs), and with Bluetooth LE it doesn't; the Connection view on the settings page. The helper's side runs as root on
 * an API 34 emulator (ClassicHost1113Probe).
 */
final class Checks1113 {
    private Checks1113() {}

    static String run(Instrumentation test) throws Exception {
        // First, so exact 1112 fails here: it has no Classic connection.
        try {
            Class.forName("app.inairos.toolkit.ClassicInputLink");
        } catch (ClassNotFoundException older) {
            throw new AssertionError("No Classic Bluetooth Input");
        }
        Context app = test.getTargetContext();
        boolean before = ClassicInputSettings.on(app);
        File folder = new File(app.getExternalFilesDir(null), "audit/checks1113");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        try {
            int pure = pure();
            int settings = settings(app);
            int routing = routing(test, app);
            int ui = ui(test, app, folder);
            return pure + " report checks, " + settings + " setting checks, " + routing + " routing checks, " + ui + " page checks";
        } finally {
            ClassicInputSettings.set(app, before);
            BluetoothMouseTransport.connectionChanged();
        }
    }

    // ----- Reports: the same bytes as Bluetooth LE -----

    private static int pure() {
        int n = 0;
        int[][] moves = {{0, 0, 0, 0}, {1, 5, -7, 0}, {2, -127, 127, 3}, {3, 0, 0, -1}, {7, 1, 1, 1}};
        for (int[] m : moves) {
            byte[] le = new BluetoothMouseReportQueue.Packet(1, m[0], m[1], m[2], m[3], BluetoothMouseAttributes.REPORT_PROTOCOL,
                    0, 1).payload();
            require(Arrays.equals(ClassicInputLink.mouse(m[0], m[1], m[2], m[3]), le), "Mouse report matches LE " + Arrays.toString(m));
            n++;
        }
        int[] keys = {0x28, 0x29, 0x4F, BluetoothTyping.SHIFT | 0x04, 0};
        for (int usage : keys) {
            byte[] le = new BluetoothMouseReportQueue.Packet(1, 0, 0, 0, 0, BluetoothMouseAttributes.REPORT_PROTOCOL,
                    BluetoothMouseReportQueue.KEYBOARD, usage, 0, 1).payload();
            require(Arrays.equals(ClassicInputLink.key(BluetoothMouseReportQueue.KEYBOARD, usage), le), "Key report matches LE " + usage);
            n++;
        }
        for (int usage : new int[] {0xCD, 0xE9, 0x3FF, 0}) {
            byte[] le = new BluetoothMouseReportQueue.Packet(1, 0, 0, 0, 0, BluetoothMouseAttributes.REPORT_PROTOCOL,
                    BluetoothMouseReportQueue.CONSUMER, usage, 0, 1).payload();
            require(Arrays.equals(ClassicInputLink.key(BluetoothMouseReportQueue.CONSUMER, usage), le), "Media report matches LE " + usage);
            n++;
        }
        require(ClassicInputLink.key(BluetoothMouseReportQueue.KEYBOARD, BluetoothTyping.SHIFT | 0x04)[0] == 0x02,
                "Typed capitals hold Left Shift");
        require(ClassicInputLink.reportId(BluetoothMouseReportQueue.KEYBOARD) == BluetoothMouseAttributes.KEYBOARD_REPORT_ID
                && ClassicInputLink.reportId(BluetoothMouseReportQueue.CONSUMER) == BluetoothMouseAttributes.CONSUMER_REPORT_ID
                && ClassicMouseHost.MOUSE == BluetoothMouseAttributes.REPORT_ID, "Report IDs as in the shared descriptor");
        require(ClassicMouseHost.size(ClassicMouseHost.MOUSE) == 4 && ClassicMouseHost.size(ClassicMouseHost.KEYBOARD) == 8
                && ClassicMouseHost.size(ClassicMouseHost.MEDIA) == 2 && ClassicMouseHost.size(0) < 0
                && ClassicMouseHost.size(4) < 0, "The helper takes only those three sizes");
        n += 3;
        return n;
    }

    // ----- The setting: device-only, searchable, in All settings, never backed up -----

    private static int settings(Context app) throws Exception {
        int n = 0;
        app.getSharedPreferences(ClassicInputSettings.STORE, Context.MODE_PRIVATE).edit().clear().commit();
        require(!ClassicInputSettings.on(app), "Bluetooth LE by default");
        ClassicInputSettings.set(app, true);
        SystemClock.sleep(100);
        require(ClassicInputSettings.on(app), "Classic saved");
        n += 2;
        for (String query : new String[] {"classic", "bluetooth le", "classic bluetooth", "connection"}) {
            List<SettingsSearch.Entry> found = SettingsSearch.search(query);
            require(found.stream().anyMatch(e -> "Bluetooth Input connection".equals(e.title())),
                    "Search finds the connection setting: " + query);
            n++;
        }
        AllSettingsCatalog.Row row = AllSettingsCatalog.rows().stream()
                .filter(r -> "Bluetooth Input connection".equals(r.name())).findFirst().orElse(null);
        require(row != null && row.description() != null && row.description().contains("root"), "All settings row and description");
        require("Classic".equals(row.current(app)) && row.changed(app), "All settings shows Classic as changed");
        ClassicInputSettings.set(app, false);
        SystemClock.sleep(100);
        require("Bluetooth LE".equals(row.current(app)) && !row.changed(app), "All settings default: Bluetooth LE");
        n += 3;
        ClassicInputSettings.set(app, true);
        SystemClock.sleep(100);
        String exported = new String(SettingsBackup.encode(SettingsBackup.capture(app)), java.nio.charset.StandardCharsets.UTF_8);
        require(!exported.contains(ClassicInputSettings.STORE) && !exported.contains("bluetooth_classic"),
                "Backups leave the Classic choice out");
        n++;
        ClassicInputSettings.set(app, false);
        return n;
    }

    // ----- The transport hands Connect and Pair to Classic only when chosen -----

    private static final String NOT_PAIRED = "Receiver must be paired first";

    private static int routing(Instrumentation test, Context app) throws Exception {
        int n = 0;
        test.getUiAutomation().grantRuntimePermission(app.getPackageName(), Manifest.permission.BLUETOOTH_CONNECT);
        test.getUiAutomation().grantRuntimePermission(app.getPackageName(), Manifest.permission.BLUETOOTH_ADVERTISE);
        AtomicReference<BluetoothMouseTransport.Snapshot> state = new AtomicReference<>();
        BluetoothMouseTransport.Listener listener = state::set;
        ClassicInputSettings.set(app, true);
        BluetoothMouseTransport transport = new BluetoothMouseTransport(app, listener);
        try {
            // Toolkit registers the Classic mouse itself, then refuses a device that isn't paired and lets the mouse go.
            transport.connect("00:11:22:33:44:55");
            BluetoothMouseTransport.Snapshot first = await(state, s -> s.state == BluetoothMouseTransport.State.ERROR
                    || s.state == BluetoothMouseTransport.State.UNAVAILABLE, 8000);
            require(first != null && NOT_PAIRED.equals(first.reason),
                    "Classic Connect registers the mouse and refuses an unpaired device: " + describe(state.get()));
            require(transport.classicMode(), "The transport is in Classic mode");
            require(!transport.send(first.epoch, 0, 1, 1, 0) && transport.keysStatus(first.epoch) == BluetoothMouseTransport.KEYS_NONE,
                    "No input while not connected");
            // Android refuses a second registration while one is held: the same answer again shows the first was let go.
            for (int round = 0; round < 3; round++) {
                long after = state.get().epoch;
                transport.connect("00:11:22:33:44:56");
                BluetoothMouseTransport.Snapshot again = await(state, s -> s.epoch > after
                        && (s.state == BluetoothMouseTransport.State.ERROR || s.state == BluetoothMouseTransport.State.UNAVAILABLE), 8000);
                require(again != null && NOT_PAIRED.equals(again.reason),
                        "Connect " + (round + 2) + " registers again (the last one was let go): " + describe(state.get()));
                n++;
            }
            // Pair also needs the helper (to make the Pod discoverable); without one it says so and lets the mouse go.
            long beforePair = state.get().epoch;
            transport.startPairing();
            BluetoothMouseTransport.Snapshot pair = await(state, s -> s.epoch > beforePair
                    && ClassicInputLink.PAIR_NEEDS_HELPER.equals(s.reason), 8000);
            require(pair != null && pair.state == BluetoothMouseTransport.State.UNAVAILABLE,
                    "Classic Pair without a helper says what it needs: " + describe(state.get()));
            require(transport.retryEarlyDisconnect(pair) == 0, "No Bluetooth LE early retry in Classic");
            long afterPair = pair.epoch;
            transport.connect("00:11:22:33:44:55");
            BluetoothMouseTransport.Snapshot afterPairConnect = await(state, s -> s.epoch > afterPair
                    && (s.state == BluetoothMouseTransport.State.ERROR || s.state == BluetoothMouseTransport.State.UNAVAILABLE), 8000);
            require(afterPairConnect != null && NOT_PAIRED.equals(afterPairConnect.reason),
                    "After a refused Pair the mouse registers again: " + describe(state.get()));
            // Stop after a session ended publishes Stop's own state.
            long beforeStop = state.get().epoch;
            transport.stop();
            BluetoothMouseTransport.Snapshot stopped = await(state, s -> s.epoch > beforeStop, 8000);
            require(stopped != null && stopped.state == BluetoothMouseTransport.State.OFF, "Stop: " + describe(stopped));
            n += 7;
        } finally { transport.close(); }
        ClassicInputSettings.set(app, false);
        state.set(null);
        BluetoothMouseTransport le = new BluetoothMouseTransport(app, listener);
        try {
            le.connect("00:11:22:33:44:55");
            BluetoothMouseTransport.Snapshot settled = await(state, s -> s.state == BluetoothMouseTransport.State.ERROR
                    || s.state == BluetoothMouseTransport.State.UNAVAILABLE || s.state == BluetoothMouseTransport.State.OFF
                    || s.state == BluetoothMouseTransport.State.ADVERTISING, 8000);
            require(settled != null && !le.classicMode(), "Bluetooth LE keeps its own path: " + describe(settled));
            n++;
        } finally { le.close(); }
        return n;
    }
    private static BluetoothMouseTransport.Snapshot await(AtomicReference<BluetoothMouseTransport.Snapshot> state,
            java.util.function.Predicate<BluetoothMouseTransport.Snapshot> done, long ms) {
        long end = SystemClock.elapsedRealtime() + ms;
        while (SystemClock.elapsedRealtime() < end) {
            BluetoothMouseTransport.Snapshot s = state.get();
            if (s != null && done.test(s)) return s;
            SystemClock.sleep(50);
        }
        BluetoothMouseTransport.Snapshot s = state.get();
        return s != null && done.test(s) ? s : null;
    }

    private static String describe(BluetoothMouseTransport.Snapshot s) {
        return s == null ? "none" : s.state + " / " + s.reason;
    }

    // ----- The Connection view -----

    private static int ui(Instrumentation test, Context app, File folder) throws Exception {
        int n = 0;
        ClassicInputSettings.set(app, false);
        Activity activity = test.startActivitySync(new Intent(app, BluetoothMouseSettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            test.waitForIdleSync();
            java.lang.reflect.Field field = BluetoothMouseSettingsActivity.class.getDeclaredField("connection");
            field.setAccessible(true);
            BluetoothConnectionView view = (BluetoothConnectionView) field.get(activity);
            require(view != null, "Connection view on the settings page");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            // No helper here, but this emulator runs the Classic profile: Toolkit sees that itself (up to 2 s).
            require(ClassicInputLink.profileState(app) == ClassicInputLink.PROFILE_RUNS, "Toolkit sees the Classic profile run");
            test.runOnMainSync(() -> {
                try {
                    View le = view.findViewWithTag("bluetooth-connection-le"), classic = view.findViewWithTag("bluetooth-connection-classic");
                    TextView note = view.findViewWithTag("bluetooth-connection-note");
                    require(le.isSelected() && !classic.isSelected(), "Bluetooth LE selected by default");
                    require(BluetoothConnectionView.LE_NOTE.equals(plain(note)), "LE note");
                    require(view.findViewWithTag("bluetooth-connection-turn-off").getVisibility() == View.GONE, "No Turn off with nothing to turn off");
                    classic.performClick();  // Checks the profile again if the page's first read hasn't answered
                } catch (Throwable t) { failure.set(t); }
            });
            if (failure.get() != null) throw new AssertionError(failure.get().getMessage());
            long until = SystemClock.elapsedRealtime() + 6000;
            while (!ClassicInputSettings.on(app) && SystemClock.elapsedRealtime() < until) SystemClock.sleep(100);
            test.runOnMainSync(() -> {
                try {
                    View le = view.findViewWithTag("bluetooth-connection-le"), classic = view.findViewWithTag("bluetooth-connection-classic");
                    TextView note = view.findViewWithTag("bluetooth-connection-note");
                    require(classic.isSelected() && !le.isSelected() && ClassicInputSettings.on(app),
                            "With the profile running Classic is chosen without a helper: " + plain(note) + " flags " + flagsOf(view));
                    require(BluetoothConnectionView.CLASSIC_NOTE.equals(plain(note)), "Classic note");
                    require(view.findViewWithTag("bluetooth-connection-turn-off").getVisibility() == View.GONE,
                            "Still no Turn off: Toolkit's overlay didn't turn this profile on");
                } catch (Throwable t) { failure.set(t); }
            });
            if (failure.get() != null) throw new AssertionError(failure.get().getMessage());
            n += 7;
            save(test, view, folder, "connection-classic");
            test.runOnMainSync(() -> {
                try {
                    View le = view.findViewWithTag("bluetooth-connection-le");
                    le.performClick();  // Back to LE: the saved choice follows
                    require(!ClassicInputSettings.on(app), "Choosing Bluetooth LE saves it");
                } catch (Throwable t) { failure.set(t); }
            });
            if (failure.get() != null) throw new AssertionError(failure.get().getMessage());
            n++;
        } finally { activity.finish(); }
        return n;
    }

    private static void save(Instrumentation test, View view, File folder, String name) throws Exception {
        AtomicReference<Bitmap> image = new AtomicReference<>();
        test.runOnMainSync(() -> {
            Bitmap bitmap = Bitmap.createBitmap(Math.max(1, view.getWidth()), Math.max(1, view.getHeight()), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(Color.rgb(12, 14, 18));
            view.draw(canvas);
            image.set(bitmap);
        });
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            image.get().compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    /** The shown text with the page's no-break spaces (kept from a lone last word) as plain spaces. */
    private static String plain(TextView view) { return view.getText().toString().replace('\u00A0', ' '); }

    private static int flagsOf(BluetoothConnectionView view) {
        try {
            java.lang.reflect.Field f = BluetoothConnectionView.class.getDeclaredField("flags");
            f.setAccessible(true);
            return f.getInt(view);
        } catch (ReflectiveOperationException e) { return Integer.MIN_VALUE; }
    }

    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
