package app.inairos.toolkit;

import static app.inairos.toolkit.PodServicePopup1238Probe.call;
import static app.inairos.toolkit.PodServicePopup1238Probe.checks;
import static app.inairos.toolkit.PodServicePopup1238Probe.close;
import static app.inairos.toolkit.PodServicePopup1238Probe.expect;
import static app.inairos.toolkit.PodServicePopup1238Probe.get;
import static app.inairos.toolkit.PodServicePopup1238Probe.helper;
import static app.inairos.toolkit.PodServicePopup1238Probe.homeStandIn;
import static app.inairos.toolkit.PodServicePopup1238Probe.invoke;
import static app.inairos.toolkit.PodServicePopup1238Probe.main;
import static app.inairos.toolkit.PodServicePopup1238Probe.onMain;
import static app.inairos.toolkit.PodServicePopup1238Probe.png;
import static app.inairos.toolkit.PodServicePopup1238Probe.remove;
import static app.inairos.toolkit.PodServicePopup1238Probe.require;
import static app.inairos.toolkit.PodServicePopup1238Probe.run;
import static app.inairos.toolkit.PodServicePopup1238Probe.set;
import static app.inairos.toolkit.PodServicePopup1238Probe.show;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.SurfaceControl;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Map;

/**
 * Run as shell on the disposable emulator with app_process: the Start and Stop popups on the glasses while Toolkit is
 * off. A virtual display that reports itself as a wired one stands in for the glasses, and a small stub with INAIR's
 * package name reports the picture format (bundle-1239/stub). Everything between is the helper's real code: reading the
 * log, the settings checks, choosing the place and drawing. Prints one PASS or FAIL line.
 */
public final class GlassesPopup1239Probe {
    private static final String STUB = "com.duoping.launcher/stub.Renderer";
    private static int glassesId = -1;
    private static ImageReader glasses;
    private static int lastPixel;

    private GlassesPopup1239Probe() {}

    public static void main(String[] args) throws Exception {
        if (!"1".equals(run("/system/bin/getprop", "ro.kernel.qemu").trim()) || android.os.Process.myUid() != 2000)
            throw new IllegalStateException("Owned shell emulator required");
        Looper.prepareMainLooper();
        Class<?> thread = Class.forName("android.app.ActivityThread");
        Object runtime = thread.getMethod("systemMain").invoke(null);
        Context system = (Context) thread.getMethod("getSystemContext").invoke(runtime);
        Context shell = system.createPackageContext("com.android.shell", 0);
        PodServicePopup1238Probe.main = new Handler(Looper.getMainLooper());
        PodServicePopup1238Probe.helper = new PrivilegedUserService(null);
        set("context", shell);
        java.lang.reflect.InvocationHandler nothing = (proxy, method, values) -> {
            Class<?> type = method.getReturnType();
            if (type == boolean.class) return false;
            if (type == int.class) return 0;
            if (type == long.class) return 0L;
            return type == float.class ? (Object) 0f : null;
        };
        ClassLoader loader = GlassesPopup1239Probe.class.getClassLoader();
        set("rawInput", new RawPodInputController(shell,
                (RawPodInputController.Listener) Proxy.newProxyInstance(loader, new Class<?>[]{RawPodInputController.Listener.class}, nothing),
                (CircularGestureView.Input) Proxy.newProxyInstance(loader, new Class<?>[]{CircularGestureView.Input.class}, nothing),
                (code, value) -> { }));
        new Thread(() -> {
            String verdict;
            SurfaceControl home = null, picture = null;
            VirtualDisplay display = null;
            try {
                PodServicePopup1238Probe.scale = PodServicePopup1238Probe.screenScale();
                home = homeStandIn(0, 416, 416);
                wiredDisplay();
                glasses = ImageReader.newInstance(1920, 1080, PixelFormat.RGBA_8888, 3);
                display = shell.getSystemService(DisplayManager.class).createVirtualDisplay("Toolkit 1239 glasses", 1920, 1080, 160,
                        glasses.getSurface(), DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
                if (display == null) throw new IllegalStateException("Missing stand-in display");
                glassesId = display.getDisplay().getDisplayId();
                picture = homeStandIn(layerStack(display), 1920, 1080);  // what INAIR draws there
                check(display);
                verdict = "PASS " + checks + " checks: Start and Stop popups on the glasses while Toolkit is off, nothing else there, "
                        + "nothing on the Pod screen, and the format reader back in standby afterwards";
            } catch (Throwable failure) {
                if (!(failure instanceof AssertionError)) failure.printStackTrace(System.out);
                verdict = "FAIL " + (failure instanceof AssertionError ? failure.getMessage() : failure.toString());
            } finally {
                try { onMain(() -> call("hideModeChipInternal", new Class<?>[]{String.class}, "probe done")); } catch (Throwable ignored) { }
                if (picture != null) remove(picture);
                if (display != null) display.release();
                if (home != null) remove(home);
                for (String key : new String[]{"dp_preferred_3d_guidance_phase", "dp_preferred_3d_mode", "display_identify"})
                    try { run("/system/bin/settings", "delete", "global", key); } catch (Throwable ignored) { }
                new File("/data/local/tmp/service1238.png").delete();
            }
            System.out.println(verdict);
            System.out.flush();
            Runtime.getRuntime().halt(verdict.startsWith("PASS") ? 0 : 1);
        }, "probe").start();
        Looper.loop();
    }

    /** The stand-in display reports Android's HDMI type, as the glasses do. Only this process sees that. */
    private static void wiredDisplay() throws Exception {
        Object global = Class.forName("android.hardware.display.DisplayManagerGlobal").getMethod("getInstance").invoke(null);
        Field service = global.getClass().getDeclaredField("mDm");
        service.setAccessible(true);
        Object real = service.get(global);
        service.set(global, Proxy.newProxyInstance(GlassesPopup1239Probe.class.getClassLoader(),
                new Class<?>[]{Class.forName("android.hardware.display.IDisplayManager")}, (proxy, method, values) -> {
            Object answer;
            try {
                answer = method.invoke(real, values);
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
            if (answer != null && "getDisplayInfo".equals(method.getName()) && (int) values[0] != 0) answer.getClass().getField("type").setInt(answer, 2);
            return answer;
        }));
    }

    private static int layerStack(VirtualDisplay display) throws Exception {
        Object info = Class.forName("android.view.DisplayInfo").getConstructor().newInstance();
        display.getDisplay().getClass().getMethod("getDisplayInfo", info.getClass()).invoke(display.getDisplay(), info);
        return info.getClass().getField("layerStack").getInt(info);
    }

    private static void format(boolean stereo) throws Exception {
        run("/system/bin/settings", "put", "global", "dp_preferred_3d_mode", stereo ? "1" : "0");
        run("/system/bin/am", "start", "-n", STUB, "--ez", "stereo", String.valueOf(stereo), "--activity-single-top");
        SystemClock.sleep(1_500L);
    }

    private static boolean reading() { return flag("active"); }

    private static boolean flag(String name) {
        Object monitor = get("startupChooserMonitor");
        try {
            Field active = monitor.getClass().getDeclaredField(name);
            active.setAccessible(true);
            return active.getBoolean(monitor);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    @SuppressWarnings("unchecked")
    private static void check(VirtualDisplay display) throws Exception {
        Map<String, byte[]> art = (Map<String, byte[]>) get("feedbackAssets");
        for (String key : new String[]{"start_progress_0", "release_START_3", "service_starting", "service_started", "service_stopped", "service_start_failed", "hold_progress_1", "mode_trackpad"}) {
            art.put(key, png(496, 120, Color.BLUE));
            art.put(key + "_pod", png(300, 210, Color.GREEN));
        }
        run("/system/bin/settings", "put", "global", "dp_preferred_3d_guidance_phase", "259");
        run("/system/bin/settings", "put", "global", "display_identify", "1");
        // Toolkit is off and waits for the buttons, as after a stop.
        onMain(() -> {
            set("gesturePopupStyle", GesturePopupStylePolicy.AUTOMATIC);
            set("controllerEnabled", false);
            set("standbyShortcutEnabled", true);
            call("reconcileFormatObserver", new Class<?>[0]);
        });
        require((boolean) call("hasUsableExternalDisplay", new Class<?>[0]), "The stand-in glasses don't count as connected");
        SystemClock.sleep(1_500L);
        format(false);
        require(!reading(), "The format reader isn't in standby while Toolkit is off");

        // Holding the buttons to start.
        show("start_progress_0", -2L);
        onGlasses(true, "The start countdown isn't on the glasses");
        expect(208, 208, Color.RED, "The countdown is also on the Pod screen");
        show("release_START_3", -2L);
        onGlasses(true, "The release hint isn't on the glasses");
        onMain(() -> call("hideModeChipInternal", new Class<?>[]{String.class}, "cancelled"));
        onGlasses(false, "Cancelling doesn't remove the hint");
        show("mode_trackpad", 1_500L);
        SystemClock.sleep(900L);
        onGlasses(false, "A gesture mode popup shows while Toolkit is off");
        show("service_starting", 1_500L);
        onGlasses(true, "Starting isn't on the glasses");
        onGlasses(false, "Starting stays after its time");
        require(reading(), "The format reader stopped in the middle of a start");
        SystemClock.sleep(8_500L);
        require(!reading(), "The format reader stays on after a start that didn't happen");
        show("service_start_failed", 1_500L);
        onGlasses(true, "The failed start isn't on the glasses");
        onGlasses(false, "The failed start stays after its time");

        // With Gesture popup duration Off, nothing shows and nothing is read.
        onMain(() -> set("feedbackPopupDurationMs", 0L));
        SystemClock.sleep(1_500L);
        show("start_progress_0", -2L);
        SystemClock.sleep(600L);
        onGlasses(false, "A popup shows although popups are off");
        require(!reading(), "The format reader is on although popups are off");
        onMain(() -> set("feedbackPopupDurationMs", 2_500L));

        // Stopping with the buttons, through the input controller's own callback.
        onMain(() -> {
            set("desiredRawState", RawPodInputController.STATE_NATIVE);
            call("setControllerEnabled", new Class<?>[]{boolean.class}, true);
        });
        SystemClock.sleep(500L);
        show("hold_progress_1", -2L);
        onGlasses(true, "The stop countdown isn't on the glasses");
        RawPodInputController.Listener listener = listener();
        onMain(listener::onStopRequested);
        long stopped = SystemClock.uptimeMillis();
        SystemClock.sleep(250L);
        require("service_stopped".equals(get("modeChipFeedbackKey")) && get("modeChipLayer") != null, "Stopped isn't on the glasses");
        onGlasses(true, "Stopped isn't drawn on the glasses");
        Object layer = get("modeChipLayer");
        onMain(() -> call("closeWindows", new Class<?>[0]));  // Toolkit's own cleanup
        SystemClock.sleep(200L);
        require(get("modeChipLayer") == layer, "Toolkit's cleanup makes the stopped popup blink");
        onGlasses(true, "Toolkit's cleanup removes the stopped popup");
        expect(208, 208, Color.RED, "Stopped is also on the Pod screen");
        SystemClock.sleep(Math.max(0L, stopped + 4_300L - SystemClock.uptimeMillis()));
        onGlasses(false, "The stopped popup outlasts its time");
        SystemClock.sleep(800L);
        require(!reading(), "The format reader stays on after a stop");

        // INAIR's startup screen isn't noted while Toolkit is off, also not while a popup reads the format.
        show("start_progress_0", -2L);
        require(reading() && !flag("chooser"), "The startup screen is watched while Toolkit is off");
        onMain(() -> call("hideModeChipInternal", new Class<?>[]{String.class}, "done"));

        // INAIR's saved choice and its picture disagree: nothing is drawn rather than something wrong.
        run("/system/bin/settings", "put", "global", "dp_preferred_3d_mode", "1");
        show("start_progress_0", -2L);
        SystemClock.sleep(2_600L);
        onGlasses(false, "A popup is drawn although the picture format is uncertain");
        expect(208, 208, Color.RED, "An uncertain format sends the popup to the Pod screen");
    }

    /** The helper's own listener for the Pod's buttons, as its input controller gets it. */
    private static RawPodInputController.Listener listener() throws Exception {
        for (int i = 1; i < 400; i++) {
            Class<?> type;
            try {
                type = Class.forName("app.inairos.toolkit.PrivilegedUserService$" + i);
            } catch (ClassNotFoundException none) {
                continue;
            }
            if (!RawPodInputController.Listener.class.isAssignableFrom(type)) continue;
            Constructor<?> made = type.getDeclaredConstructors()[0];
            made.setAccessible(true);
            Object[] values = new Object[made.getParameterCount()];
            for (int at = 0; at < values.length; at++) {
                Class<?> wanted = made.getParameterTypes()[at];
                values[at] = wanted == PrivilegedUserService.class ? helper : wanted == Context.class ? get("context") : null;
            }
            return (RawPodInputController.Listener) made.newInstance(values);
        }
        throw new IllegalStateException("No button listener");
    }

    /** Waits up to 2.5 s for the popup in the middle of the glasses' picture to come or go. */
    private static void onGlasses(boolean shown, String failure) throws Exception {
        long end = SystemClock.uptimeMillis() + 2_500L;
        do {
            Image image = glasses.acquireLatestImage();
            if (image != null) try {
                Image.Plane plane = image.getPlanes()[0];
                int at = 540 * plane.getRowStride() + 960 * plane.getPixelStride();
                java.nio.ByteBuffer bytes = plane.getBuffer();
                lastPixel = Color.argb(bytes.get(at + 3) & 255, bytes.get(at) & 255, bytes.get(at + 1) & 255, bytes.get(at + 2) & 255);
            } finally {
                image.close();
            }
            if (close(lastPixel, Color.BLUE) == shown) { checks++; return; }
            SystemClock.sleep(50L);
        } while (SystemClock.uptimeMillis() < end);
        throw new AssertionError(failure + String.format(" (#%08X, %s)", lastPixel, get("feedbackDestinationStatus")));
    }
}
