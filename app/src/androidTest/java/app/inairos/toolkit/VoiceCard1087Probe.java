package app.inairos.toolkit;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceControl;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Run as shell on the disposable emulator with app_process (the helper's own way of running): a Voice commands card
 * on the Pod's own screen, on the real notice layer on display 0, with a red layer below standing in for INAIR Home.
 * The card is narrower than the screen; the notice layer takes only whole 416 px frames, so the card must go in the
 * middle of a clear frame: Home shows around it, the Widget Deck under it, and it goes when released. Prints one PASS
 * or FAIL line. Owns and removes only its layers.
 */
public final class VoiceCard1087Probe {
    private static final int HOME_Z = Integer.MAX_VALUE - 50;
    private static int checks;
    private static float scale = 1f;

    private VoiceCard1087Probe() {}

    public static void main(String[] args) {
        SurfaceControl home = null;
        Object card = null, deck = null;
        try {
            scale = screenScale();
            home = homeStandIn();
            Bitmap small = filled(316, 140, Color.GREEN), tall = filled(316, 300, Color.BLUE);
            // The notice layer refuses a card-sized bitmap (the reason a card needs a whole frame).
            boolean refused = false;
            try {
                Object raw = PodWindowHost.showPodWidgetNotice(null, small);
                PodWindowHost.releaseBitmapLayer(raw);
            } catch (IllegalArgumentException expected) {
                refused = true;
            }
            require(refused, "The notice layer took a 316 px bitmap");
            card = PodWindowHost.showPodCard(null, small);
            expect(208, 208, Color.GREEN, "The card isn't in the middle of the Pod screen");
            expect(208, 40, Color.RED, "Above the card isn't clear");
            expect(30, 208, Color.RED, "Beside the card isn't clear");
            require(layers().contains("INAIR OS Widget Notice"), "No notice layer");
            card = PodWindowHost.showPodCard(card, tall);
            expect(208, 70, Color.BLUE, "A taller card on the same layer doesn't show");
            expect(208, 40, Color.RED, "Above the taller card isn't clear");
            // Over the Widget Deck: the card above, the deck around it.
            deck = PodWindowHost.showPodWidgetBitmap(null, filled(416, 416, Color.GRAY));
            card = PodWindowHost.showPodCard(card, small);
            expect(208, 208, Color.GREEN, "The card isn't above the Widget Deck");
            expect(208, 40, Color.GRAY, "The Widget Deck doesn't show around the card");
            PodWindowHost.releaseBitmapLayer(card);
            card = null;
            expect(208, 208, Color.GRAY, "The card is still there after it's released");
            require(!layers().contains("INAIR OS Widget Notice"), "The notice layer is still there");
            System.out.println("PASS " + checks + " checks: a voice card in the middle of a clear 416 px frame on the "
                    + "Pod screen's notice layer, above the Widget Deck, gone when released");
        } catch (Throwable failure) {
            String why = failure instanceof AssertionError ? failure.getMessage() : failure.toString();
            System.out.println("FAIL " + why);
        } finally {
            if (card != null) PodWindowHost.releaseBitmapLayer(card);
            if (deck != null) PodWindowHost.releaseBitmapLayer(deck);
            if (home != null) remove(home);
            new File("/data/local/tmp/voice1087.png").delete();
        }
    }

    private static Bitmap filled(int width, int height, int color) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        return bitmap;
    }

    private static void require(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        checks++;
    }

    /** Red, under everything of ours, filling the Pod screen's square. */
    private static SurfaceControl homeStandIn() throws ReflectiveOperationException {
        SurfaceControl control = new SurfaceControl.Builder().setName("Probe1087 Home").setBufferSize(416, 416)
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
        File file = new File("/data/local/tmp/voice1087.png");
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
        File file = new File("/data/local/tmp/voice1087.png");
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
