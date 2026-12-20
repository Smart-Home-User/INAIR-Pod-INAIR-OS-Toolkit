package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Existing picker menu on a disposable emulator. No Bluetooth radio changes, root calls or real pairing. */
final class Checks1124 {
    private static void check(boolean ok, String reason) { if (!ok) throw new AssertionError(reason); }

    static String run(Instrumentation test) throws Exception {
        try { BluetoothMouseController.class.getDeclaredField("inputChoice"); }
        catch (NoSuchFieldException old) { throw new AssertionError("No widget connection choice"); }
        Context app = test.getTargetContext();
        var shots = new ArrayList<Bitmap>();
        var failure = new AtomicReference<Throwable>();
        test.runOnMainSync(() -> {
            try { picker(app, shots); }
            catch (Throwable problem) { failure.set(problem); }
        });
        if (failure.get() != null) throw new AssertionError(failure.get());
        File dir = new File(app.getExternalFilesDir(null), "audit/checks1124");
        check(dir.mkdirs() || dir.isDirectory(), "Preview folder");
        int i = 0;
        for (String name : List.of("advanced", "le", "classic", "setup", "root-needed")) {
            try (var stream = new FileOutputStream(new File(dir, name + ".png"))) {
                Bitmap image = shots.get(i++);
                check(image.compress(Bitmap.CompressFormat.PNG, 100, stream), "Preview saved");
                image.recycle();
            }
        }
        return "Paired device menu, both directions, Classic setup consent, helper availability, stale taps, saved choice and searches";
    }

    private static void picker(Context app, List<Bitmap> shots) throws Exception {
        var le = BluetoothInputChoice.Step.LOW_ENERGY;
        var classic = BluetoothInputChoice.Step.CLASSIC;
        var setup = BluetoothInputChoice.Step.SETUP;
        var denied = BluetoothInputChoice.Step.ROOT_NEEDED;
        check(BluetoothInputChoice.forProfile(ClassicMouseHost.PROFILE_ON) == classic, "Enabled without root");
        check(BluetoothInputChoice.forProfile(ClassicMouseHost.PROFILE_ROOT) == setup, "Explicit restart confirmation");
        check(BluetoothInputChoice.forProfile(0) == denied, "No activation on plain Shizuku");
        check(BluetoothInputChoice.forProfile(ClassicMouseHost.FAIL_UNAVAILABLE) == denied, "Unavailable helper");
        check(BluetoothInputChoice.forProfile(ClassicInputSettings.BLUETOOTH_UNKNOWN) == BluetoothInputChoice.Step.UNAVAILABLE,
                "Bluetooth off");
        for (var step : BluetoothInputChoice.Step.values()) {
            check(step.rows.length <= BluetoothMouseLayout.MAX_ROWS, "Fits the Pod");
            for (int r = 0; r < step.rows.length; r++) {
                check((step.confirm == r ? 1 : 0) + (step.back(r) ? 1 : 0) + (BluetoothInputChoice.note(step.rows[r]) ? 1 : 0) == 1,
                        "Every row has exactly one job");
            }
        }
        boolean prior = ClassicInputSettings.on(app);
        var controller = new BluetoothMouseController(app, new BluetoothMouseController.Host() {
            public void changed() {}
            public void settings(boolean guide) { throw new AssertionError("Unexpected settings"); }
            public boolean prepareConnection() { throw new AssertionError("Unexpected Connect"); }
        });
        try {
            var type = BluetoothMouseController.class;
            var picker = type.getDeclaredField("picker"); picker.setAccessible(true);
            var hosts = type.getDeclaredField("hosts"); hosts.setAccessible(true);
            var choice = type.getDeclaredField("inputChoice"); choice.setAccessible(true);
            var open = type.getDeclaredMethod("openMenu", String.class); open.setAccessible(true);
            var tap = type.getDeclaredMethod("menuAction", int.class); tap.setAccessible(true);
            var step = BluetoothInputChoice.class.getDeclaredField("step"); step.setAccessible(true);
            String address = "00:11:22:33:44:55";
            var constructor = BluetoothMouseTransport.Host.class.getDeclaredConstructor(String.class, String.class);
            constructor.setAccessible(true);
            hosts.set(controller, List.of(constructor.newInstance(address, "Desk PC")));
            picker.setBoolean(controller, true);
            ClassicInputSettings.set(app, true);
            open.invoke(controller, address);
            check(controller.uiState().rows.length == 5, "Original menu preserved");
            int base = BluetoothMouseLayout.ROW_BASE;
            tap.invoke(controller, base + 1);
            check(controller.uiState().rows[1].contains("Classic"), "Advanced shows the mode");
            capture(app, controller, shots);
            tap.invoke(controller, base + 1);
            check(choice.get(controller) != null && controller.uiState().menuTitle.equals(BluetoothInputChoice.TITLE), "Pod scope");
            capture(app, controller, shots);
            tap.invoke(controller, base);
            check(ClassicInputSettings.on(app), "Info does nothing");
            tap.invoke(controller, base + 1);
            check(choice.get(controller) == null && ClassicInputSettings.on(app), "Cancel");
            tap.invoke(controller, base + 1);
            tap.invoke(controller, base + le.confirm);
            check(!ClassicInputSettings.on(app), "Switch to LE with no profile read or restart");
            open.invoke(controller, address);
            tap.invoke(controller, base + 1);
            check(controller.uiState().rows[1].contains("Bluetooth LE"), "LE label");
            var menu = new BluetoothInputChoice(app, new Handler(Looper.getMainLooper()), () -> {});
            choice.set(controller, menu);
            for (var screen : List.of(classic, setup, denied)) {
                step.set(menu, screen);
                capture(app, controller, shots);
            }
            check(!menu.confirm(0) && !ClassicInputSettings.on(app), "Unavailable remains LE");
            step.set(menu, setup);
            check(!menu.confirm(0) && !menu.confirm(1) && !menu.confirm(2) && !menu.confirm(3), "No implicit restart");
            tap.invoke(controller, BluetoothMouseLayout.PICKER_BACK);
            check(!menu.confirm(setup.confirm) && !ClassicInputSettings.on(app), "Closed menu rejects stale confirmation");
            menu = new BluetoothInputChoice(app, new Handler(Looper.getMainLooper()), () -> {});
            step.set(menu, classic);
            check(menu.confirm(classic.confirm) && ClassicInputSettings.on(app), "Already enabled profile selectable");
            check(!menu.confirm(classic.confirm), "Old mode cannot override a new choice");
            check(SettingsSearch.search("bluetooth widget advanced").stream().anyMatch(r -> r.title().equals("Bluetooth Input connection")),
                    "Search finds widget connection");
            check(AllSettingsCatalog.rows().stream().anyMatch(r -> r.name().equals("Bluetooth Input connection")
                    && r.description().contains("Advanced") && r.current(app).equals("Classic")), "All settings");
        } finally {
            controller.close();
            ClassicInputSettings.set(app, prior);
        }
    }

    private static void capture(Context app, BluetoothMouseController controller, List<Bitmap> shots) {
        Bitmap b = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        canvas.drawColor(android.graphics.Color.BLACK);
        BluetoothMouseArtwork.draw(app, canvas, controller.uiState());
        shots.add(b);
    }
}
