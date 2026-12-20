package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Emulator-only renders of Gesture guides navigation at external-display window sizes
 * (1280x720 widescreen, 960x720 landscape, 540x720 portrait units), saved at 1.5x like a
 * 1920x1080 output. Pass -e label NAME.
 */
public final class GuideNavMockupInstrumentation extends Instrumentation {
    private Bundle arguments;

    @Override public void onCreate(Bundle arguments) {
        this.arguments = arguments;
        super.onCreate(arguments);
        start();
    }

    @Override public void onStart() {
        Bundle out = new Bundle();
        Activity activity = null;
        try {
            if (!(Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic")))
                throw new AssertionError("Isolated emulator required");
            String label = arguments == null ? "draft" : arguments.getString("label", "draft");
            activity = startActivitySync(new Intent(getTargetContext(), GuideActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            Activity guideActivity = activity;
            Throwable[] error = {null};
            runOnMainSync(() -> {
                try { render(guideActivity, label); } catch (Throwable t) { error[0] = t; }
            });
            if (error[0] != null) throw error[0];
            out.putString("result", "PASS: rendered " + label);
            finish(-1, out);
        } catch (Throwable t) {
            out.putString("result", "FAIL: " + android.util.Log.getStackTraceString(t));
            finish(0, out);
        } finally {
            Activity opened = activity;
            if (opened != null) runOnMainSync(opened::finish);
        }
    }

    private static Object get(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private void render(Activity activity, String label) throws Exception {
        View guide = (View) get(activity, "guide");
        Method move = guide.getClass().getDeclaredMethod("moveSelection", int.class);
        move.setAccessible(true);
        int page = (Integer) get(guide, "page");
        move.invoke(guide, 2 - page); // Native Air Mouse, as on the Pod screenshot.
        Button[] buttons = (Button[]) get(guide, "navButtons");
        for (int[] size : new int[][]{{1280, 720}, {960, 720}, {540, 720}}) {
            for (boolean hover : new boolean[]{false, true}) {
                buttons[4].setHovered(hover);
                int w = PodUi.dp(activity, size[0]), h = PodUi.dp(activity, size[1]);
                guide.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                guide.layout(0, 0, w, h);
                float density = activity.getResources().getDisplayMetrics().density;
                float out = 1.5f / density;
                // Draw at full size, then shrink the finished image. Scaling the canvas instead
                // leaves faint seams where two same-colored views meet between pixels.
                Bitmap full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                Bitmap image = null;
                try {
                    Canvas canvas = new Canvas(full);
                    canvas.drawColor(PodUi.BG);
                    guide.draw(canvas);
                    image = Bitmap.createScaledBitmap(full, Math.round(w * out),
                            Math.round(h * out), true);
                    File file = new File(activity.getCacheDir(), "guidenav-" + label + "-"
                            + size[0] + "x" + size[1] + (hover ? "-hover" : "") + ".png");
                    try (FileOutputStream stream = new FileOutputStream(file)) {
                        if (!image.compress(Bitmap.CompressFormat.PNG, 100, stream))
                            throw new AssertionError("PNG");
                    }
                } finally {
                    full.recycle();
                    if (image != null && image != full) image.recycle();
                }
            }
        }
        buttons[4].setHovered(false);
    }
}
