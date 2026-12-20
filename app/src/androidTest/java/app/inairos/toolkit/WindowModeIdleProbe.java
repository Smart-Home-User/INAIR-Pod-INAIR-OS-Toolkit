package app.inairos.toolkit;

import android.content.Context;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.ImageReader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Measures the shipped helper's real settings reads in an isolated emulator shell process. */
public final class WindowModeIdleProbe {
    @SuppressWarnings("deprecation")
    public static void main(String[] args) {
        try {
            String emulator = (String) Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "ro.kernel.qemu");
            if (!"1".equals(emulator) || android.os.Build.VERSION.SDK_INT != 35 || android.os.Process.myUid() != 2000)
                throw new IllegalStateException("Owned shell emulator required");
            Looper.prepareMainLooper();
            Class<?> thread = Class.forName("android.app.ActivityThread");
            Object runtime = thread.getMethod("systemMain").invoke(null);
            Context system = (Context) thread.getMethod("getSystemContext").invoke(runtime);
            Context shell = system.createPackageContext("com.android.shell", 0);
            try (ImageReader image = ImageReader.newInstance(160, 120, PixelFormat.RGBA_8888, 2)) {
                VirtualDisplay display = shell.getSystemService(DisplayManager.class).createVirtualDisplay(
                        "Toolkit mode fixture", 160, 120, 160, image.getSurface(),
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
                if (display == null) throw new IllegalStateException("Missing presentation display");
                try { measure(shell); }
                finally { display.release(); }
            }
        } catch (Throwable e) {
            System.out.println("PROBE_FAILURE " + e);
            e.printStackTrace(System.out);
        } finally { System.exit(0); }
    }

    private static void measure(Context shell) throws Exception {
        PrivilegedUserService helper = new PrivilegedUserService();
        // A null constructor skips startup and unrelated input/display services. Enable only this watcher.
        field("context").set(helper, shell);
        boolean observed = true;
        try {
            Method registration = PrivilegedUserService.class.getDeclaredMethod("updateExternalModeObserver", boolean.class);
            registration.setAccessible(true);
            registration.invoke(helper, true);
        } catch (NoSuchMethodException previousBuild) { observed = false; }
        final boolean watcher = observed;
        ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());
        field("externalModeExecutor").set(helper, worker);
        field("controllerEnabled").setBoolean(helper, true);
        Runnable read = (Runnable) field("externalModeRefreshAction").get(helper);
        Field mode = field("activeExternalWindowMode");
        Handler main = new Handler(Looper.getMainLooper());
        final long start = SystemClock.elapsedRealtime();
        read.run();
        main.postDelayed(new Runnable() {
            @Override public void run() {
                try {
                    if (mode.getInt(helper) != 1 || worker.getCompletedTaskCount() == 0) {
                        if (SystemClock.elapsedRealtime() - start > 7000) throw new IllegalStateException("No confirmed Single-window read");
                        main.postDelayed(this, 50);
                        return;
                    }
                    final long baseline = worker.getCompletedTaskCount();
                    final long from = SystemClock.elapsedRealtime();
                    main.postDelayed(() -> {
                        try {
                            long reads = worker.getCompletedTaskCount() - baseline;
                            System.out.println("IDLE " + reads + " " + (SystemClock.elapsedRealtime() - from)
                                    + " " + mode.getInt(helper) + " " + watcher);
                        } catch (Exception e) { System.out.println("PROBE_FAILURE " + e); }
                        System.exit(0);
                    }, 34_000L);
                } catch (Exception e) { System.out.println("PROBE_FAILURE " + e); System.exit(0); }
            }
        }, 50L);
        Looper.loop();
    }

    private static Field field(String name) throws Exception {
        Field f = PrivilegedUserService.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
}
