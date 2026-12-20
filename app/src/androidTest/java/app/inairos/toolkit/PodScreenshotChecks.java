package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Handler;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Pod screen screenshots: Native-mode button routing with synthetic key edges,
 * the round capture helper and the optional "With Pod frame" frame. Called from the registered
 * ScreenshotCountdownInstrumentation; never opens raw devices or forwards real input.
 */
final class PodScreenshotChecks {
    private final Instrumentation test;
    private int checks;
    private RawPodInputController raw;
    private Method key;
    private final List<String> forwarded = new ArrayList<>();
    private final AtomicInteger progress = new AtomicInteger(-1);
    private final AtomicInteger captures = new AtomicInteger();
    private final AtomicInteger readyHaptics = new AtomicInteger();

    private PodScreenshotChecks(Instrumentation test) { this.test = test; }

    static String verify(Instrumentation test) throws Exception {
        PodScreenshotChecks run = new PodScreenshotChecks(test);
        try {
            run.inputChecks();
            run.frameChecks();
        } finally {
            if (run.raw != null) test.runOnMainSync(() -> {
                try {
                    set(run.raw, "running", false); set(run.raw, "keysExclusive", false);
                    ((Handler) get(run.raw, "main")).removeCallbacksAndMessages(null);
                } catch (Exception ignored) { }
            });
            WidgetScreenshotSettings.saveStyle(test.getTargetContext(), WidgetScreenshotSettings.STYLE_ROUNDED);
            test.getTargetContext().getSharedPreferences("toolkit_shortcut", Context.MODE_PRIVATE)
                    .edit().remove("screenshot_style").commit();
        }
        return run.checks + " Pod screen routing/frame checks";
    }

    private void inputChecks() throws Exception {
        onMain(this::createFixture);
        // A quick single tap is still one ordinary volume step.
        onMain(() -> { press(115, 1); press(115, 0); });
        check(forwarded.equals(List.of("115:1", "115:0")) && progress.get() == -1,
                "Quick Volume tap forwards one complete press");
        forwarded.clear();
        // A held press goes native after the short hold-back, repeats and release follow.
        onMain(() -> { press(114, 1); press(114, 2); });
        check(forwarded.isEmpty(), "First press and its repeats wait for the other key");
        SystemClock.sleep(RawPodInputController.POD_CHORD_HOLD_BACK_MS + 120L);
        test.waitForIdleSync();
        check(forwarded.equals(List.of("114:1")), "Held press reaches Android after the hold-back");
        onMain(() -> { press(114, 2); press(114, 0); });
        check(forwarded.equals(List.of("114:1", "114:2", "114:0")), "Repeat and release stay balanced");
        forwarded.clear();
        // Both keys inside the hold-back: the screenshot hold, never a volume change.
        onMain(() -> { press(115, 1); press(114, 1); });
        check(forwarded.isEmpty() && progress.get() >= 0 && progress.get() < 10,
                "Two-key hold starts the countdown without any volume step");
        long deadline = SystemClock.uptimeMillis() + 3500L;
        while (progress.get() != 100 && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(30L);
        check(progress.get() == 100 && readyHaptics.get() == 1 && captures.get() == 0,
                "Ready after 2 seconds with one haptic and no capture while held");
        onMain(() -> { press(114, 2); press(114, 0); press(115, 0); });
        check(forwarded.isEmpty() && progress.get() == -1 && captures.get() == 1,
                "Releasing both captures once; no key reaches Android");
        // An early release cancels without a capture or a volume step.
        onMain(() -> { press(114, 1); press(115, 1); });
        SystemClock.sleep(300L);
        onMain(() -> { press(115, 0); press(114, 0); });
        check(forwarded.isEmpty() && captures.get() == 1 && progress.get() == -1,
                "Early release ends the hold without capture or volume");
        // With a finger on the touchscreen, Volume keeps the existing Native handling.
        onMain(() -> { set(raw, "rawPointerCount", 1); press(115, 1); set(raw, "rawPointerCount", 0); press(115, 0); });
        check(forwarded.equals(List.of("115:1", "115:0")) && captures.get() == 1,
                "Touching keeps ordinary immediate volume");
        forwarded.clear();
        // Home keeps its real timing; Power is forwarded edge by edge.
        onMain(() -> { press(582, 1); press(582, 2); press(582, 0); press(116, 1); press(116, 0); });
        check(forwarded.equals(List.of("timed582:1", "timed582:0", "116:1", "116:0")),
                "Home is replayed with real timing and Power edge by edge");
        forwarded.clear();
        // Turning the routing off flushes a held-back press and waits for released buttons.
        onMain(() -> { set(raw, "observedSystemKeys", 4); press(115, 1); });
        raw.setPodScreenKeys(false);
        test.waitForIdleSync();
        check(forwarded.equals(List.of("115:1")), "A held-back press still reaches Android once");
        check((boolean) get(raw, "podScreenIdleOwned") && (boolean) get(raw, "idleOwnershipPending"),
                "Ownership change waits while a button is down");
        onMain(() -> {
            press(115, 0);
            set(raw, "observedSystemKeys", 0);
            ((Runnable) get(raw, "retryIdleOwnership")).run();
        });
        check(forwarded.equals(List.of("115:1", "115:0")), "Its release stays balanced");
        check(!(boolean) get(raw, "podScreenIdleOwned") && !(boolean) get(raw, "idleOwnershipPending"),
                "Ownership returns once every button is up");
    }

    private void frameChecks() throws Exception {
        Context context = test.getTargetContext();
        // Round helper: square, center-cropped and refused captures.
        Bitmap screen = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        screen.eraseColor(Color.GREEN);
        Bitmap round = WidgetScreenshotFrame.round(screen);
        check(round != null && round.getWidth() == 416 && round.getPixel(208, 208) == Color.GREEN
                && Color.alpha(round.getPixel(0, 0)) == 0, "Pod screen capture becomes the same round 416 image");
        Bitmap wide = Bitmap.createBitmap(520, 416, Bitmap.Config.ARGB_8888);
        wide.eraseColor(Color.RED);
        new Canvas(wide).drawRect(0, 0, 52, 416, paint(Color.BLUE));
        Bitmap cropped = WidgetScreenshotFrame.round(wide);
        check(cropped != null && cropped.getPixel(4, 208) == Color.RED, "A wider capture is center-cropped");
        check(WidgetScreenshotFrame.round(Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)) == null,
                "A capture far from a Pod screen is refused");
        // INAIR Pod frame.
        Bitmap capture = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        capture.eraseColor(Color.MAGENTA);
        Bitmap content = WidgetScreenshotCountdown.render(context, 50);
        new Canvas(capture).drawBitmap(content, 0, 0, null);
        content.recycle();
        Bitmap circle = WidgetScreenshotFrame.copy(null, capture, 0);
        byte[] png = png(circle);
        byte[] framed = PodScreenshotFrame.apply(context, png);
        check(framed != null, "INAIR Pod frame composes");
        Bitmap out = BitmapFactory.decodeByteArray(framed, 0, framed.length);
        check(out.getWidth() == PodScreenshotFrame.WIDTH && out.getHeight() == PodScreenshotFrame.HEIGHT,
                "Framed image keeps the device frame size");
        check(Color.alpha(out.getPixel(0, 0)) == 0 && Color.alpha(out.getPixel(535, 1281)) == 0
                && Color.alpha(out.getPixel(4, 640)) == 0 && Color.alpha(out.getPixel(268, 1281)) == 0,
                "Everything outside the device is transparent");
        check(Color.alpha(out.getPixel(268, 900)) == 255 && Color.alpha(out.getPixel(10, 390)) > 0,
                "Device body and side buttons stay opaque");
        int sx = (int) PodScreenshotFrame.SCREEN_X, sy = (int) PodScreenshotFrame.SCREEN_Y;
        for (int deg = 0; deg < 360; deg += 5) {
            double cos = Math.cos(Math.toRadians(deg)), sin = Math.sin(Math.toRadians(deg));
            // The measured display (174 px) sits in black glass that reaches the frame's rim (about 200 px).
            for (int r : new int[]{180, 188, 199}) {
                int edge = out.getPixel((int) (PodScreenshotFrame.SCREEN_X + r * cos), (int) (PodScreenshotFrame.SCREEN_Y + r * sin));
                check(Color.alpha(edge) == 255 && Math.max(Color.red(edge), Color.blue(edge)) < 90,
                        "Black glass rings the picture, with no gap, at " + deg + " r " + r);
            }
            int picture = out.getPixel((int) (PodScreenshotFrame.SCREEN_X + 170 * cos), (int) (PodScreenshotFrame.SCREEN_Y + 170 * sin));
            check(Color.red(picture) > 200 && Color.blue(picture) > 200, "The picture reaches the display's edge at " + deg);
        }
        int center = out.getPixel(sx, sy);
        check(center == circle.getPixel(208, 208), "Capture centered in the Pod screen");
        int inside = out.getPixel((int) (sx - PodScreenshotFrame.DISPLAY_RADIUS + 3), sy);
        int capEdge = circle.getPixel(3 * 416 / Math.round(2 * PodScreenshotFrame.DISPLAY_RADIUS) + 1, 208);
        check(Color.alpha(inside) == 255 && inside != PodScreenshotFrame.BEZEL_COLOR
                && Math.abs(Color.red(inside) - Color.red(capEdge)) < 24,
                "Capture fills the lit panel to its edge");
        // Style setting and the save path's choice.
        check(WidgetScreenshotSettings.style(context) == WidgetScreenshotSettings.STYLE_ROUNDED,
                "Rounded is the default style");
        byte[] roundStyled = WidgetScreenshotStore.styled(context, png);
        Bitmap roundOut = BitmapFactory.decodeByteArray(roundStyled, 0, roundStyled.length);
        check(roundOut.getWidth() == 488 && roundOut.getPixel(244, 244) == circle.getPixel(208, 208)
                && Color.alpha(roundOut.getPixel(0, 0)) == 0, "Round saves the capture in its black glass, unchanged inside");
        roundOut.recycle();
        WidgetScreenshotSettings.saveStyle(context, WidgetScreenshotSettings.STYLE_POD);
        byte[] styled = WidgetScreenshotStore.styled(context, png);
        check(styled != png && BitmapFactory.decodeByteArray(styled, 0, styled.length).getHeight()
                == PodScreenshotFrame.HEIGHT, "On INAIR Pod saves the framed image");
        WidgetScreenshotSettings.saveStyle(context, 7);
        check(WidgetScreenshotSettings.style(context) == WidgetScreenshotSettings.STYLE_ROUNDED,
                "Unknown style values fall back to Rounded");
        File directory = context.getCacheDir();
        try (FileOutputStream stream = new FileOutputStream(new File(directory, "pod-frame-preview.png"))) {
            stream.write(framed);
        }
        screen.recycle(); round.recycle(); wide.recycle(); cropped.recycle();
        capture.recycle(); circle.recycle(); out.recycle();
    }

    private void createFixture() throws Exception {
        RawPodInputController.Listener listener = (RawPodInputController.Listener) Proxy.newProxyInstance(
                RawPodInputController.Listener.class.getClassLoader(),
                new Class<?>[]{RawPodInputController.Listener.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "onPodWidgetScreenshotProgress": progress.set((int) args[0]); break;
                        case "onPodScreenScreenshotRequested": captures.incrementAndGet(); break;
                        case "onPodWidgetScreenshotRequested": throw new AssertionError("Widget capture");
                        case "onHaptic": if ((int) args[0] == HapticEngine.HOLD) readyHaptics.incrementAndGet(); break;
                    }
                    return method.getReturnType() == boolean.class ? false : null;
                });
        CircularGestureView.Input input = new CircularGestureView.Input() {
            public boolean isReady() { return true; }
            public void sendKey(int code) { throw new AssertionError("Unexpected injected key"); }
            public void swipe(float a, float b, float c, float d, long t) { throw new AssertionError("Unexpected swipe"); }
            public void scroll(float amount) { throw new AssertionError("Unexpected scroll"); }
        };
        raw = new RawPodInputController(test.getTargetContext(), listener, input,
                new RawPodInputController.KeyForwarder() {
                    @Override public void forward(int code, int value) { forwarded.add(code + ":" + value); }
                    @Override public void forwardTimed(int code, int value) { forwarded.add("timed" + code + ":" + value); }
                });
        // Synthetic Native idle state only: no start/openStreams/exclusive grabs.
        set(raw, "running", true); set(raw, "keysExclusive", true);
        set(raw, "podScreenKeysWanted", true); set(raw, "podScreenIdleOwned", true);
        key = RawPodInputController.class.getDeclaredMethod("handleHardwareKey", int.class, int.class);
        key.setAccessible(true);
    }

    private static byte[] png(Bitmap bitmap) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        return out.toByteArray();
    }

    private static Paint paint(int color) { Paint paint = new Paint(); paint.setColor(color); return paint; }
    private void press(int code, int value) throws Exception { key.invoke(raw, code, value); }
    private static Object get(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target);
    }
    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
    private interface CheckedAction { void run() throws Exception; }
    private void onMain(CheckedAction action) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        test.runOnMainSync(() -> { try { action.run(); } catch (Throwable error) { failure.set(error); } });
        if (failure.get() != null) throw new AssertionError(failure.get());
    }
    private void check(boolean value, String message) {
        checks++; if (!value) throw new AssertionError(message);
    }
}
