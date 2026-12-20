package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.Display;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Map;

/** Source-rendered fit evidence only; refuses hardware and never opens a window. */
public final class NativeNoticeArtworkInstrumentation extends Instrumentation {
    private int checks;
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            String qemu = (String) Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "ro.kernel.qemu");
            check("1".equals(qemu) && Build.MODEL.contains("sdk") && Build.VERSION.SDK_INT == 35,
                    "Isolated API35 emulator required");
            check(!rikka.shizuku.Shizuku.pingBinder() && !ControlOverlayService.isRunning(),
                    "No controller or backend allowed");
            Throwable[] failure = {null};
            runOnMainSync(() -> { try { render(); } catch (Throwable e) { failure[0] = e; } });
            if (failure[0] != null) throw failure[0];
            result.putString("result", "PASS: " + checks + " source-artwork/fit checks; "
                    + "readability measurements exported, not a native-host visual pass");
            finish(-1, result);
        } catch (Throwable failure) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(failure));
            finish(0, result);
        }
    }

    private void render() throws Exception {
        StringBuilder report = new StringBuilder("key,unit,width,height,png_sha256,host_width,host_height,uniform_scale,body_pixels\n");
        String[] modes = {"NATIVE", "TRACKPAD", "SCROLL", "SWIPE", "DPAD", "MEDIA", "VOLUME", "READER"};
        for (int height : new int[]{720, 1080, 1440}) {
            Context synthetic = artworkContext(height);
            float unit = PodUi.scale(synthetic);
            check(Math.abs(unit - height / 720f) < .001f, "Synthetic source scale: height="
                    + height + ", actual=" + unit + ", metrics="
                    + synthetic.getResources().getDisplayMetrics().heightPixels);
            Map<String, byte[]> assets = ControllerFeedbackAssets.render(synthetic);
            for (String mode : modes) {
                String normal = mode.equals("NATIVE") ? "native" : "mode_" + mode.toLowerCase(Locale.ROOT);
                inspect(assets, normal, unit, height, report);
                for (int mask = 1; mask <= 3; mask++)
                    inspect(assets, ShortcutReleaseHint.key(mode, mask), unit, height, report);
                // Home in a custom mode borrows Native Air Mouse for INAIR Home.
                if (mode.equals("NATIVE")) inspect(assets, GestureNoticePolicy.NATIVE_TAP_FIRST, unit, height, report);
                if (!mode.equals("NATIVE")) inspect(assets, GestureNoticePolicy.homeNativeKey(mode), unit, height, report);
                if (!mode.equals("NATIVE")) inspect(assets, GestureNoticePolicy.homeReturnKey(mode), unit, height, report);
            }
        }
        File reportFile = new File(getTargetContext().getCacheDir(), "native-notice-artwork.csv");
        try (FileOutputStream out = new FileOutputStream(reportFile)) {
            out.write(report.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    private void inspect(Map<String, byte[]> assets, String key, float unit, int height,
            StringBuilder report) throws Exception {
        byte[] png = assets.get(key);
        check(png != null && png.length > 0, "Existing artwork available");
        Bitmap image = BitmapFactory.decodeByteArray(png, 0, png.length);
        check(image != null && image.getWidth() > 0 && image.getHeight() > 0, "Existing PNG decodes");
        try {
            String digest = hex(MessageDigest.getInstance("SHA-256").digest(png));
            // Keep the pinch-bearing full guides for visual review (normal and lift-to-activate).
            if (height == 1080 && java.util.Set.of("mode_trackpad", "mode_swipe",
                    "release_TRACKPAD_3", "release_SWIPE_3", "native_home_READER",
                    "native_home_TRACKPAD", "home_return_READER", "home_return_TRACKPAD", "native_tap_first").contains(key)) save(png, "guide-" + key + ".png");
            for (int factor : new int[]{1, 2}) {
                int w = 800 * factor, h = 110 * factor;
                RectF bounds = fit(image.getWidth(), image.getHeight(), w, h);
                float sx = bounds.width() / image.getWidth(), sy = bounds.height() / image.getHeight();
                check(Math.abs(sx - sy) < .00001f, "No distortion");
                check(bounds.left >= -.001f && bounds.top >= -.001f && bounds.right <= w + .001f
                        && bounds.bottom <= h + .001f, "No clipping");
                check(Math.abs((bounds.left + bounds.right) / 2 - w / 2f) < .001f
                        && Math.abs((bounds.top + bounds.bottom) / 2 - h / 2f) < .001f, "Centered within host");
                report.append(String.format(Locale.ROOT, "%s,%.3f,%d,%d,%s,%d,%d,%.5f,%.3f%n",
                        key, unit, image.getWidth(), image.getHeight(), digest, w, h, sx, 20 * unit * sx));
                if (height == 1080 && factor == 1 && key.equals("release_DPAD_3")) {
                    save(png, "native-notice-original.png");
                    Bitmap sample = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    try {
                        Canvas canvas = new Canvas(sample);
                        canvas.drawColor(PodUi.BG);
                        canvas.drawBitmap(image, null, bounds, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
                        try (FileOutputStream out = new FileOutputStream(new File(getTargetContext().getCacheDir(),
                                "native-notice-fit800.png"))) {
                            check(sample.compress(Bitmap.CompressFormat.PNG, 100, out), "Synthetic fit saved");
                        }
                    } finally { sample.recycle(); }
                }
            }
        } finally { image.recycle(); }
    }

    private static RectF fit(int imageWidth, int imageHeight, int hostWidth, int hostHeight) {
        float scale = Math.min(hostWidth / (float) imageWidth, hostHeight / (float) imageHeight);
        float w = imageWidth * scale, h = imageHeight * scale;
        return new RectF((hostWidth - w) / 2, (hostHeight - h) / 2,
                (hostWidth + w) / 2, (hostHeight + h) / 2);
    }

    private Context artworkContext(int height) {
        Context base = getTargetContext();
        DisplayMetrics metrics = new DisplayMetrics();
        metrics.setTo(base.getResources().getDisplayMetrics());
        metrics.widthPixels = 1920; metrics.heightPixels = height;
        Resources resources = new Resources(base.getAssets(), metrics,
                new android.content.res.Configuration(base.getResources().getConfiguration())) {
            @Override public DisplayMetrics getDisplayMetrics() { return metrics; }
        };
        // Resources construction normalizes its input to the real emulator display.
        // Retain independent explicit metrics for this no-window geometry fixture.
        metrics.widthPixels = 1920; metrics.heightPixels = height;
        return new ContextWrapper(base) {
            @Override public Resources getResources() { return resources; }
            @Override public Display getDisplay() { return null; }
            @Override public Object getSystemService(String name) {
                return Context.WINDOW_SERVICE.equals(name) || Context.DISPLAY_SERVICE.equals(name)
                        ? null : super.getSystemService(name);
            }
        };
    }

    private void save(byte[] bytes, String name) throws Exception {
        try (FileOutputStream out = new FileOutputStream(new File(getTargetContext().getCacheDir(), name))) {
            out.write(bytes);
        }
    }
    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder();
        for (byte value : bytes) result.append(String.format(Locale.ROOT, "%02x", value & 255));
        return result.toString();
    }
    private void check(boolean okay, String message) {
        checks++; if (!okay) throw new AssertionError(message);
    }
}
