package app.inairos.toolkit;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceControl;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Run as shell on the disposable emulator with app_process (the helper's own way of running): the real camera page
 * layers on display 0, with a red layer below them standing in for INAIR Home. The page is see-through in the middle;
 * with no video layer the middle must be black, not red; the video draws over the black layer and the page over the
 * video; another page's frame removes the black layer. Prints one PASS or FAIL line. Owns and removes only its layers.
 */
public final class CameraBacking1086Probe {
    private static final int HOME_Z = Integer.MAX_VALUE - 50;
    private static int checks;
    private static float scale = 1f;

    private CameraBacking1086Probe() {}

    public static void main(String[] args) {
        SurfaceControl home = null;
        Object deck = null;
        PodCameraHost video = new PodCameraHost();
        Object backing = null;
        try {
            scale = screenScale();
            home = homeStandIn();
            backing = backing();
            Bitmap camera = pageFrame(true), other = pageFrame(false);
            // The camera page as the helper shows it: the black layer first, then the frame.
            step(backing, "beforeFrame", true);
            deck = PodWindowHost.showPodWidgetBitmap(null, camera);
            step(backing, "afterFrame", true, true);
            expect(208, 208, Color.BLACK, "INAIR Home shows through the camera page's middle while the video is missing");
            expect(208, 12, 0xFF303030, "The page's own ring shows");
            Surface surface = video.open(64, 48);
            if (surface == null) throw new AssertionError("The camera video layer couldn't be made");
            Canvas canvas = surface.lockCanvas(null);
            canvas.drawColor(Color.GREEN);
            surface.unlockCanvasAndPost(canvas);
            expect(208, 208, Color.GREEN, "The video draws over the black layer");
            expect(208, 12, 0xFF303030, "...and the page over the video");
            video.release();
            expect(208, 208, Color.BLACK, "INAIR Home shows through once the video layer goes (going back to the page)");
            // Another page: its frame is up first, then the black layer goes.
            step(backing, "beforeFrame", false);
            deck = PodWindowHost.showPodWidgetBitmap(deck, other);
            step(backing, "afterFrame", false, true);
            expect(208, 208, Color.BLUE, "Another page shows");
            require(!layers().contains("INAIR OS USB Camera Backing"), "Another page leaves no black layer");
            // Back to the camera page, then the Widget Deck closes.
            step(backing, "beforeFrame", true);
            deck = PodWindowHost.showPodWidgetBitmap(deck, camera);
            step(backing, "afterFrame", true, true);
            expect(208, 208, Color.BLACK, "INAIR Home shows through when the camera page opens again");
            // As the helper closes the widgets: the Widget Deck and the black layer in one step.
            if (backing == null) PodWindowHost.releaseBitmapLayer(deck);
            else {
                Method together = backing.getClass().getDeclaredMethod("releaseWith", Object.class);
                together.setAccessible(true);
                together.invoke(backing, deck);
            }
            deck = null;
            expect(208, 208, Color.RED, "INAIR Home isn't back after the Widget Deck closes");
            require(!layers().contains("INAIR OS Pod Widgets"), "The Widget Deck layer is gone");
            require(!layers().contains("INAIR OS USB Camera Backing"), "The black layer goes with the Widget Deck");
            System.out.println("PASS " + checks + " checks: black layer under the camera video and the page, "
                    + "gone with another page and the Widget Deck");
        } catch (Throwable failure) {
            String why = failure instanceof AssertionError ? failure.getMessage() : failure.toString();
            System.out.println("FAIL " + why);
        } finally {
            video.release();
            if (deck != null) PodWindowHost.releaseBitmapLayer(deck);
            try { step(backing, "release"); } catch (Throwable ignored) {}
            if (home != null) remove(home);
            new File("/data/local/tmp/camera1086.png").delete();
        }
    }

    private static void require(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        checks++;
    }

    /** The build's black layer, or null when the build has none (earlier builds, for comparison). */
    private static Object backing() throws ReflectiveOperationException {
        try {
            Method make = Class.forName("app.inairos.toolkit.PodCameraBacking").getDeclaredMethod("onPodScreen");
            make.setAccessible(true);
            return make.invoke(null);
        } catch (ClassNotFoundException none) {
            return null;
        }
    }

    private static void step(Object backing, String name, Object... args) throws ReflectiveOperationException {
        if (backing == null) return;
        Class<?>[] types = new Class<?>[args.length];
        for (int i = 0; i < args.length; i++) types[i] = boolean.class;
        Method method = backing.getClass().getDeclaredMethod(name, types);
        method.setAccessible(true);
        method.invoke(backing, args);
    }

    /** A 416px page: dark ring, see-through in the middle (camera) or blue (another page). */
    private static Bitmap pageFrame(boolean camera) {
        Bitmap frame = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(frame);
        canvas.drawColor(0xFF303030);
        Paint middle = new Paint();
        if (camera) {
            middle.setXfermode(new android.graphics.PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        } else {
            middle.setColor(Color.BLUE);
        }
        canvas.drawCircle(208f, 208f, 150f, middle);
        return frame;
    }

    /** Red, under everything of ours, filling the Pod screen's square. */
    private static SurfaceControl homeStandIn() throws ReflectiveOperationException {
        SurfaceControl control = new SurfaceControl.Builder().setName("Probe1086 Home").setBufferSize(416, 416)
                .setFormat(PixelFormat.RGBA_8888).build();
        Surface surface = new Surface(control);
        Canvas canvas = surface.lockCanvas(null);
        canvas.drawColor(Color.RED);
        surface.unlockCanvasAndPost(canvas);
        surface.release();
        try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
            Method stack = SurfaceControl.Transaction.class.getDeclaredMethod("setLayerStack", SurfaceControl.class, int.class);
            stack.setAccessible(true);
            stack.invoke(transaction, control, Display.DEFAULT_DISPLAY);
            transaction.setLayer(control, HOME_Z);
            transaction.setPosition(control, 0f, 0f);
            SurfaceControl.Transaction.class.getMethod("show", SurfaceControl.class).invoke(transaction, control);
            transaction.apply();
        }
        return control;
    }

    private static void remove(SurfaceControl control) {
        try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
            SurfaceControl.Transaction.class.getMethod("remove", SurfaceControl.class).invoke(transaction, control);
            transaction.apply();
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        } finally {
            control.release();
        }
    }

    /** Waits up to 3 s for the screen to show {@code color} at the layer point (x, y). */
    private static void expect(int x, int y, int color, String failure) throws Exception {
        int seen = 0;
        for (int attempt = 0; attempt < 15; attempt++) {
            Thread.sleep(200L);
            seen = pixel(x, y);
            if (close(seen, color)) { checks++; return; }
        }
        throw new AssertionError(failure + String.format(" (#%08X)", seen));
    }

    private static boolean close(int a, int b) {
        return Math.abs(Color.red(a) - Color.red(b)) <= 24 && Math.abs(Color.green(a) - Color.green(b)) <= 24
                && Math.abs(Color.blue(a) - Color.blue(b)) <= 24;
    }

    private static int pixel(int x, int y) throws Exception {
        File file = new File("/data/local/tmp/camera1086.png");
        run("/system/bin/screencap", "-p", file.getPath());
        Bitmap shot = BitmapFactory.decodeFile(file.getPath());
        if (shot == null) throw new IllegalStateException("No screenshot");
        try {
            return shot.getPixel(Math.round(x * scale), Math.round(y * scale));
        } finally {
            shot.recycle();
        }
    }

    /** Screenshot pixels per layer pixel (the emulator's logical size may differ from its physical one). */
    private static float screenScale() throws Exception {
        String size = run("/system/bin/wm", "size");
        Matcher override = Pattern.compile("Override size: (\\d+)x(\\d+)").matcher(size);
        Matcher physical = Pattern.compile("Physical size: (\\d+)x(\\d+)").matcher(size);
        if (!physical.find()) throw new IllegalStateException("No display size");
        int physicalWidth = Integer.parseInt(physical.group(1));
        File file = new File("/data/local/tmp/camera1086.png");
        run("/system/bin/screencap", "-p", file.getPath());
        Bitmap shot = BitmapFactory.decodeFile(file.getPath());
        if (shot == null) throw new IllegalStateException("No screenshot");
        int shotWidth = shot.getWidth();
        shot.recycle();
        int logicalWidth = override.find() ? Integer.parseInt(override.group(1)) : physicalWidth;
        return shotWidth / (float) logicalWidth;
    }

    private static String layers() throws Exception {
        return run("/system/bin/dumpsys", "SurfaceFlinger", "--list");
    }

    private static String run(String... command) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        byte[] output = process.getInputStream().readAllBytes();
        if (!process.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException(command[0] + " timed out");
        }
        return new String(output, StandardCharsets.UTF_8);
    }
}
