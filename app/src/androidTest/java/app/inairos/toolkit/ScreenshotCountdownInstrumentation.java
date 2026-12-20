package app.inairos.toolkit;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Emulator-only synthetic input and app-owned bitmap checks. Never opens raw devices. */
public final class ScreenshotCountdownInstrumentation extends Instrumentation {
    private int checks;
    private RawPodInputController raw;
    private Method key;
    private Method update;
    private final AtomicInteger progress = new AtomicInteger(-1);
    private final AtomicInteger captures = new AtomicInteger();
    private final AtomicInteger readyHaptics = new AtomicInteger();
    private final AtomicInteger pages = new AtomicInteger();

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Class<?> properties = Class.forName("android.os.SystemProperties");
            String qemu = (String) properties.getMethod("get", String.class).invoke(null, "ro.kernel.qemu");
            check("1".equals(qemu) && (Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic")),
                    "Isolated emulator required; no Pod execution");
            onMain(this::renderChecks);
            onMain(this::createRawFixture);
            onMain(() -> { press(115, 1); press(114, 1); });
            check(progress.get() >= 0 && progress.get() < 10, "Both keys start feedback promptly");
            SystemClock.sleep(400);
            check(progress.get() > 0 && progress.get() < 100, "Main-thread countdown actually advances");
            onMain(() -> { press(115, 0); press(114, 0); });
            check(progress.get() == -1 && captures.get() == 0 && readyHaptics.get() == 0,
                    "Early release clears feedback without capture or ready haptic");
            onMain(() -> check(!hasPulse(), "Cancelled feedback has no scheduled pulse"));

            onMain(() -> { press(114, 1); press(115, 1); });
            long deadline = SystemClock.uptimeMillis() + 3500L;
            while (progress.get() != 100 && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(30L);
            check(progress.get() == 100 && captures.get() == 0 && readyHaptics.get() == 1,
                    "Ready appears with one haptic but never captures while held");
            onMain(() -> { check(!hasPulse(), "No animation loop after ready"); press(114, 2); press(114, 0); });
            check(progress.get() == 100 && captures.get() == 0 && readyHaptics.get() == 1,
                    "Repeat and first qualified release retain ready without duplicate haptic");
            onMain(() -> press(115, 0));
            check(progress.get() == -1 && captures.get() == 1, "Full release clears overlay and captures once");
            onMain(() -> { press(115, 0); check(!hasPulse(), "No pulse after capture"); });
            check(captures.get() == 1, "Duplicate release cannot capture again");

            onMain(() -> {
                press(115, 1); press(114, 1);
                ((WidgetScreenshotShortcut) get(raw, "widgetScreenshot")).touch(true);
                update.invoke(raw);
                check(progress.get() == -1 && !hasPulse(), "Touch cancellation clears pending countdown");
                press(115, 0); press(114, 0);
                press(115, 1); press(114, 1);
                raw.setWidgetScreenshotEnabled(true);
                check(progress.get() == -1 && !hasPulse(), "Configuration reset clears pending countdown");
                press(115, 0); press(114, 0);
                press(115, 1); press(114, 1);
                set(raw, "systemMenuSuspended", true); update.invoke(raw);
                check(progress.get() == -1 && !hasPulse(), "Native Power-menu pause clears feedback");
                set(raw, "systemMenuSuspended", false); raw.setWidgetScreenshotEnabled(true);
                press(115, 0); press(114, 0);
                press(114, 1); press(114, 0);
            });
            check(pages.get() == -1 && captures.get() == 1, "Single-key navigation and cancelled captures unchanged");
            onMain(() -> { press(115, 1); press(114, 1); });
            raw.setWidgetScreenshotEnabled(false); // Deliberately off-main.
            onMain(() -> check(progress.get() == -1 && !hasPulse(), "Off-main setting change marshals cancellation to main"));
            onMain(() -> { raw.setWidgetScreenshotEnabled(true); press(115, 0); press(114, 0); });
            onMain(() -> {
                press(115, 1); press(114, 1); set(raw, "running", false); update.invoke(raw);
                check(progress.get() == -1 && !hasPulse(), "Monitor loss clears feedback and polling");
            });
            String pod = PodScreenshotChecks.verify(this);
            result.putString("result", "PASS: " + checks + " countdown bitmap/input/lifecycle/capture-separation checks; " + pod);
            result.putString("render", "screenshot416-countdown.png in isolated target app cache");
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("result", "FAIL: " + error);
            finish(0, result);
        } finally {
            if (raw != null) runOnMainSync(() -> {
                try {
                    set(raw, "running", false); set(raw, "keysExclusive", false);
                    ((Handler) get(raw, "main")).removeCallbacksAndMessages(null);
                } catch (Exception ignored) { }
            });
        }
    }

    private void createRawFixture() throws Exception {
        RawPodInputController.Listener listener = (RawPodInputController.Listener) Proxy.newProxyInstance(
                RawPodInputController.Listener.class.getClassLoader(),
                new Class<?>[]{RawPodInputController.Listener.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "onPodWidgetScreenshotProgress": progress.set((int) args[0]); break;
                        case "onPodWidgetScreenshotRequested": captures.incrementAndGet(); break;
                        case "onHaptic": if ((int) args[0] == HapticEngine.HOLD) readyHaptics.incrementAndGet(); break;
                        case "onPodWidgetDeckPage": pages.addAndGet((int) args[0]); break;
                    }
                    return method.getReturnType() == boolean.class ? false : null;
                });
        CircularGestureView.Input input = new CircularGestureView.Input() {
            public boolean isReady() { return true; }
            public void sendKey(int code) { throw new AssertionError("Unexpected injected key"); }
            public void swipe(float a, float b, float c, float d, long t) { throw new AssertionError("Unexpected swipe"); }
            public void scroll(float amount) { throw new AssertionError("Unexpected scroll"); }
        };
        raw = new RawPodInputController(getTargetContext(), listener, input,
                (code, value) -> { throw new AssertionError("Unexpected native forwarding"); });
        // Synthetic state only: no start/setState/openStreams/exclusive grabs.
        set(raw, "running", true); set(raw, "keysExclusive", true); set(raw, "podWidgetDeckActive", true);
        key = RawPodInputController.class.getDeclaredMethod("handleHardwareKey", int.class, int.class);
        key.setAccessible(true);
        update = RawPodInputController.class.getDeclaredMethod("updateWidgetScreenshotProgress");
        update.setAccessible(true);
    }

    private void renderChecks() throws Exception {
        Bitmap composite = Bitmap.createBitmap(416 * 3, 416, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(composite);
        for (int step : new int[]{-50, 0, 1, 49, 50, 99, 100, 250}) {
            Bitmap frame = WidgetScreenshotCountdown.render(getTargetContext(), step);
            check(frame.getWidth() == 416 && frame.getHeight() == 416
                    && frame.getConfig() == Bitmap.Config.ARGB_8888, "Exact owned frame contract");
            int[] pixels = new int[416 * 416]; frame.getPixels(pixels, 0, 416, 0, 0, 416, 416);
            boolean safe = true;
            for (int y = 0; y < 416; y++) for (int x = 0; x < 416; x++) {
                if ((x - 208L) * (x - 208L) + (y - 208L) * (y - 208L) > 194L * 194L
                        && Color.alpha(pixels[y * 416 + x]) != 0) safe = false;
            }
            check(safe, "All artwork remains safely inside circular screen");
            check(frame.getPixel(40, 208) == PodUi.SURFACE_RAISED, "Opaque legible countdown surface");
            if (step == 0) {
                check(androidx.core.graphics.ColorUtils.calculateContrast(frame.getPixel(58, 208),
                        PodUi.SURFACE_RAISED) >= 3d, "Actual track pixels have >=3:1 contrast");
                canvas.drawBitmap(frame, 0, 0, null);
            }
            if (step == 50) canvas.drawBitmap(frame, 416, 0, null);
            if (step == 100) canvas.drawBitmap(frame, 832, 0, null);
            frame.recycle();
        }
        Bitmap widget = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        widget.eraseColor(Color.BLACK);
        new Canvas(widget).drawColor(Color.MAGENTA);
        Bitmap captured = WidgetScreenshotFrame.copy(null, widget, 0);
        check(captured.getPixel(208, 208) == Color.MAGENTA && captured.getPixel(0, 0) == Color.TRANSPARENT,
                "Capture copies only widget frame with outside-circle transparency, not countdown composite");
        check(!widget.isRecycled(), "Borrowed widget frame remains owned by renderer");
        captured.recycle(); widget.recycle();
        File directory = getTargetContext().getCacheDir();
        check(directory != null, "Isolated fixture output directory");
        try (FileOutputStream stream = new FileOutputStream(new File(directory, "screenshot416-countdown.png"))) {
            check(composite.compress(Bitmap.CompressFormat.PNG, 100, stream), "Synthetic rendered preview export");
        } finally { composite.recycle(); }
    }

    private void press(int code, int value) throws Exception { key.invoke(raw, code, value); }
    private boolean hasPulse() throws Exception {
        return ((Handler) get(raw, "main")).hasCallbacks((Runnable) get(raw, "widgetScreenshotPulse"));
    }
    private static Object get(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target);
    }
    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
    private interface CheckedAction { void run() throws Exception; }
    private void onMain(CheckedAction action) throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        runOnMainSync(() -> { try { action.run(); } catch (Throwable error) { failure.set(error); } });
        if (failure.get() != null) throw new AssertionError(failure.get());
    }
    private void check(boolean value, String message) {
        checks++; if (!value) throw new AssertionError(message);
    }
}
