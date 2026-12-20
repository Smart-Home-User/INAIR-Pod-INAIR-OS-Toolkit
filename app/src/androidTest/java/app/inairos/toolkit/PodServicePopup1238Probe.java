package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.ImageReader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceControl;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Run as shell on the disposable emulator with app_process (the helper's own way of running): the Start and Stop
 * popups on the Pod's own screen without an external display. Uses the helper's real popup path with plain colored
 * pictures, a red layer standing in for INAIR Home and a virtual presentation display standing in for the glasses, and
 * reads the result from screenshots. Prints one PASS or FAIL line. Owns and removes only its own layers and display.
 */
public final class PodServicePopup1238Probe {
    private static final String SHOT = "/data/local/tmp/service1238.png";
    private static final int HOME_Z = Integer.MAX_VALUE - 50;
    static int checks;
    static float scale = 1f;
    static Handler main;
    static PrivilegedUserService helper;

    private PodServicePopup1238Probe() {}

    public static void main(String[] args) throws Exception {
        if (!"1".equals(run("/system/bin/getprop", "ro.kernel.qemu").trim()) || android.os.Process.myUid() != 2000)
            throw new IllegalStateException("Owned shell emulator required");
        Looper.prepareMainLooper();
        Class<?> thread = Class.forName("android.app.ActivityThread");
        Object runtime = thread.getMethod("systemMain").invoke(null);
        Context system = (Context) thread.getMethod("getSystemContext").invoke(runtime);
        Context shell = system.createPackageContext("com.android.shell", 0);
        main = new Handler(Looper.getMainLooper());
        helper = new PrivilegedUserService(null);
        set("context", shell);
        // Toolkit's input controller as it is after a stop: there, but not reading the buttons.
        ClassLoader loader = PodServicePopup1238Probe.class.getClassLoader();
        java.lang.reflect.InvocationHandler nothing = (proxy, method, values) -> {
            Class<?> type = method.getReturnType();
            if (type == boolean.class) return false;
            if (type == int.class) return 0;
            if (type == long.class) return 0L;
            return type == float.class ? (Object) 0f : null;
        };
        set("rawInput", new RawPodInputController(shell,
                (RawPodInputController.Listener) java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[]{RawPodInputController.Listener.class}, nothing),
                (CircularGestureView.Input) java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[]{CircularGestureView.Input.class}, nothing),
                (code, value) -> { }));
        new Thread(() -> {
            String verdict;
            SurfaceControl home = null;
            try {
                scale = screenScale();
                home = homeStandIn();
                check(shell);
                verdict = "PASS " + checks + " checks: Start and Stop popups in the middle of the Pod screen without an external "
                        + "display, through Toolkit's own cleanup after a stop, never left behind, and no other popup there";
            } catch (Throwable failure) {
                if (!(failure instanceof AssertionError)) failure.printStackTrace(System.out);
                verdict = "FAIL " + (failure instanceof AssertionError ? failure.getMessage() : failure.toString());
            } finally {
                try { onMain(() -> call("hideModeChipInternal", new Class<?>[]{String.class}, "probe done")); } catch (Throwable ignored) { }
                if (home != null) remove(home);
                new File(SHOT).delete();
            }
            System.out.println(verdict);
            System.out.flush();
            Runtime.getRuntime().halt(verdict.startsWith("PASS") ? 0 : 1);
        }, "probe").start();
        Looper.loop();
    }

    @SuppressWarnings("unchecked")
    private static void check(Context shell) throws Exception {
        Map<String, byte[]> art = (Map<String, byte[]>) get("feedbackAssets");
        for (String key : new String[]{"start_progress_0", "release_START_3", "service_starting", "service_started", "service_stopped", "hold_progress_1", "mode_trackpad", "native"}) {
            art.put(key, png(496, 120, Color.BLUE));
            art.put(key + "_pod", png(300, 210, Color.GREEN));
        }
        set("gesturePopupStyle", GesturePopupStylePolicy.AUTOMATIC);
        onMain(() -> set("controllerEnabled", false));

        // Holding center + Volume to start: countdown, then the release hint, then Starting.
        show("start_progress_0", -2L);
        expect(208, 208, Color.GREEN, "The start countdown isn't on the Pod screen");
        expect(208, 60, Color.RED, "Around the card isn't clear");
        show("release_START_3", -2L);
        expect(208, 208, Color.GREEN, "The release hint isn't on the Pod screen");
        onMain(() -> call("hideModeChipInternal", new Class<?>[]{String.class}, "cancelled"));
        expect(208, 208, Color.RED, "Cancelling doesn't remove the card");
        show("service_starting", 1_500L);
        expect(208, 208, Color.GREEN, "Starting isn't on the Pod screen");
        expect(208, 208, Color.RED, "Starting stays after its time");

        // A countdown whose input reader ends without a word never stays behind.
        show("start_progress_0", -2L);
        expect(208, 208, Color.GREEN, "The countdown doesn't show again");
        long shown = SystemClock.uptimeMillis();
        SystemClock.sleep(5_000L);
        expect(208, 208, Color.GREEN, "The countdown went too early");
        SystemClock.sleep(Math.max(0L, shown + 8_600L - SystemClock.uptimeMillis()));
        expect(208, 208, Color.RED, "A countdown without an end stays on the Pod screen");

        // Other popups belong to the external display.
        show("mode_trackpad", 2_000L);
        SystemClock.sleep(1_200L);
        expect(208, 208, Color.RED, "A gesture mode popup shows on the Pod screen");

        // Stopped: Toolkit's own cleanup right after it must not take the card away early, or make it last longer.
        Object receipt = get("physicalStopFeedback");
        onMain(() -> {
            invoke(receipt, "requested", new Class<?>[]{long.class}, SystemClock.uptimeMillis());
            call("showPhysicalStopFeedback", new Class<?>[0]);
        });
        long stopped = SystemClock.uptimeMillis();
        SystemClock.sleep(300L);
        onMain(() -> call("closeWindows", new Class<?>[0]));
        SystemClock.sleep(250L);
        expect(208, 208, Color.GREEN, "Toolkit's cleanup removes the stopped card");
        SystemClock.sleep(Math.max(0L, stopped + 4_200L - SystemClock.uptimeMillis()));
        expect(208, 208, Color.RED, "The stopped card outlasts its time");
        onMain(() -> call("closeWindows", new Class<?>[0]));
        SystemClock.sleep(400L);
        expect(208, 208, Color.RED, "A later cleanup brings the stopped card back");

        // Holding to start again right after a stop: the late cleanup may not put the stopped card over the countdown.
        onMain(() -> {
            invoke(receipt, "requested", new Class<?>[]{long.class}, SystemClock.uptimeMillis());
            invoke(receipt, "clear", new Class<?>[0]);
            call("closeWindows", new Class<?>[0]);
        });
        SystemClock.sleep(400L);
        expect(208, 208, Color.RED, "A new start doesn't end the stopped card");

        // That cleanup leaves the new start's countdown, and takes it once Toolkit runs.
        show("start_progress_0", -2L);
        expect(208, 208, Color.GREEN, "No countdown before the late cleanup");
        onMain(() -> call("closeWindows", new Class<?>[0]));
        SystemClock.sleep(500L);
        expect(208, 208, Color.GREEN, "A late cleanup removes the new start's countdown");
        onMain(() -> {
            set("controllerEnabled", true);
            call("closeWindows", new Class<?>[0]);
            set("controllerEnabled", false);
        });
        expect(208, 208, Color.RED, "The countdown stays once Toolkit runs");

        // A screen change removes the old picture without cancelling a newer popup that is still on its way.
        show("start_progress_0", -2L);
        expect(208, 208, Color.GREEN, "No countdown before the screen change");
        onMain(() -> {
            var requests = (java.util.concurrent.atomic.AtomicLong) get("feedbackRequest");
            long newer = requests.incrementAndGet();
            set("modeChipDisplayId", 7);
            set("modeChipTarget", new int[]{7, 1, 1, 7, 1, 1});
            call("refreshFeedbackTarget", new Class<?>[0]);
            require(requests.get() == newer, "A screen change cancels the next popup");
        });
        expect(208, 208, Color.RED, "A screen change leaves the old picture");

        // A stop also ends the earlier start's pending result.
        onMain(() -> {
            set("lastShortcutStart", 12_345L);
            set("controllerEnabled", true);
            call("setControllerEnabled", new Class<?>[]{boolean.class}, false);
        });
        SystemClock.sleep(300L);
        require((long) get("lastShortcutStart") == 0L, "A start's result popup can still show after a stop");

        // The popup being shown keeps its request when the picture before it was on another screen.
        show("start_progress_0", -2L);
        expect(208, 208, Color.GREEN, "No countdown before changing screens");
        onMain(() -> set("modeChipDisplayId", 7));  // as if that picture had been on the glasses
        show("release_START_3", -2L);
        expect(208, 208, Color.GREEN, "The hint after changing screens doesn't show");
        onMain(() -> {
            Object owner = get("helperFeedbackOwner");
            require(((java.util.concurrent.atomic.AtomicLong) get("feedbackRequest")).get() == (long) invoke(owner, "request", new Class<?>[0]), "The shown popup lost its request");
            call("hideShortcutFeedback", new Class<?>[0]);
        });
        expect(208, 208, Color.RED, "Releasing the buttons doesn't remove the hint after changing screens");

        // With an external display the Pod's screen stays clear, also when it connects while a card shows.
        show("start_progress_0", -2L);
        expect(208, 208, Color.GREEN, "No countdown before the display connects");
        try (ImageReader image = ImageReader.newInstance(160, 120, PixelFormat.RGBA_8888, 2)) {
            VirtualDisplay glasses = shell.getSystemService(DisplayManager.class).createVirtualDisplay("Toolkit 1238 fixture",
                    160, 120, 160, image.getSurface(), DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
            if (glasses == null) throw new IllegalStateException("Missing presentation display");
            try {
                SystemClock.sleep(1_700L);
                require((boolean) call("hasUsableExternalDisplay", new Class<?>[0]), "The stand-in display doesn't count as external");
                expect(208, 208, Color.RED, "The card stays on the Pod screen after a display connects");
                show("service_starting", 1_500L);
                SystemClock.sleep(900L);
                expect(208, 208, Color.RED, "Starting shows on the Pod screen with a display connected");
            } finally {
                glasses.release();
            }
        }
        SystemClock.sleep(800L);

        // A sleeping Pod isn't woken or drawn on.
        run("/system/bin/input", "keyevent", "223");
        SystemClock.sleep(1_500L);
        show("service_starting", 3_000L);
        SystemClock.sleep(600L);
        boolean[] shows = new boolean[1];
        onMain(() -> shows[0] = get("modeChipLayer") != null);
        require(!shows[0], "A card was drawn while the Pod sleeps");
        run("/system/bin/input", "keyevent", "224");
        run("/system/bin/wm", "dismiss-keyguard");
    }

    static void show(String key, long duration) throws Exception {
        call("showHelperFeedback", new Class<?>[]{String.class, String.class, long.class}, key, key, duration);
        SystemClock.sleep(150L);
    }

    // ---- the helper's private members ----

    private static Field field(String name) throws Exception {
        Field field = PrivilegedUserService.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    static Object get(String name) {
        try {
            return field(name).get(helper);
        } catch (Exception failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    static void set(String name, Object value) {
        try {
            field(name).set(helper, value);
        } catch (Exception failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    static Object call(String name, Class<?>[] types, Object... args) {
        return invoke(helper, name, types, args);
    }

    static Object invoke(Object on, String name, Class<?>[] types, Object... args) {
        try {
            Method method = on.getClass().getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(on, args);
        } catch (java.lang.reflect.InvocationTargetException failure) {
            throw new IllegalStateException(name + ": " + failure.getCause(), failure.getCause());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    static void onMain(Runnable work) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        Throwable[] failure = new Throwable[1];
        main.post(() -> {
            try {
                work.run();
            } catch (Throwable thrown) {
                failure[0] = thrown;
            } finally {
                done.countDown();
            }
        });
        if (!done.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("The helper's main thread is stuck");
        if (failure[0] != null) throw new IllegalStateException(failure[0]);
    }

    // ---- the screen ----

    static byte[] png(int width, int height, int color) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        bitmap.recycle();
        return out.toByteArray();
    }

    static void require(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        checks++;
    }

    /** Waits up to 2 s for {@code color} at the layer point (x, y). */
    static void expect(int x, int y, int color, String failure) throws Exception {
        int seen = 0;
        long end = SystemClock.uptimeMillis() + 2_000L;
        do {
            seen = pixel(x, y);
            if (close(seen, color)) { checks++; return; }
            SystemClock.sleep(100L);
        } while (SystemClock.uptimeMillis() < end);
        throw new AssertionError(failure + String.format(" (#%08X)", seen));
    }

    static boolean close(int a, int b) {
        return Math.abs(Color.red(a) - Color.red(b)) <= 24 && Math.abs(Color.green(a) - Color.green(b)) <= 24
                && Math.abs(Color.blue(a) - Color.blue(b)) <= 24;
    }

    static SurfaceControl homeStandIn() throws ReflectiveOperationException { return homeStandIn(Display.DEFAULT_DISPLAY, 416, 416); }

    static SurfaceControl homeStandIn(int layerStack, int width, int height) throws ReflectiveOperationException {
        SurfaceControl control = new SurfaceControl.Builder().setName("Probe1238 Home").setBufferSize(width, height)
                .setFormat(PixelFormat.RGBA_8888).build();
        Surface surface = new Surface(control);
        Canvas canvas = surface.lockCanvas(null);
        canvas.drawColor(Color.RED);
        surface.unlockCanvasAndPost(canvas);
        surface.release();
        try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
            Method stack = SurfaceControl.Transaction.class.getDeclaredMethod("setLayerStack", SurfaceControl.class, int.class);
            stack.setAccessible(true);
            stack.invoke(transaction, control, layerStack);
            transaction.setLayer(control, HOME_Z);
            transaction.setPosition(control, 0f, 0f);
            SurfaceControl.Transaction.class.getMethod("show", SurfaceControl.class).invoke(transaction, control);
            transaction.apply();
        }
        return control;
    }

    static void remove(SurfaceControl control) {
        try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
            SurfaceControl.Transaction.class.getMethod("remove", SurfaceControl.class).invoke(transaction, control);
            transaction.apply();
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        } finally {
            control.release();
        }
    }

    private static int pixel(int x, int y) throws Exception {
        run("/system/bin/screencap", "-p", SHOT);
        Bitmap shot = BitmapFactory.decodeFile(SHOT);
        if (shot == null) throw new IllegalStateException("No screenshot");
        try {
            return shot.getPixel(Math.round(x * scale), Math.round(y * scale));
        } finally {
            shot.recycle();
        }
    }

    static float screenScale() throws Exception {
        String size = run("/system/bin/wm", "size");
        java.util.regex.Matcher override = java.util.regex.Pattern.compile("Override size: (\\d+)x(\\d+)").matcher(size);
        java.util.regex.Matcher physical = java.util.regex.Pattern.compile("Physical size: (\\d+)x(\\d+)").matcher(size);
        if (!physical.find()) throw new IllegalStateException("No display size");
        run("/system/bin/screencap", "-p", SHOT);
        Bitmap shot = BitmapFactory.decodeFile(SHOT);
        if (shot == null) throw new IllegalStateException("No screenshot");
        int shotWidth = shot.getWidth();
        shot.recycle();
        return shotWidth / (float) Integer.parseInt((override.find() ? override : physical).group(1));
    }

    static String run(String... command) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        byte[] output = process.getInputStream().readAllBytes();
        if (!process.waitFor(10, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException(command[0] + " timed out");
        }
        return new String(output, StandardCharsets.UTF_8);
    }
}
