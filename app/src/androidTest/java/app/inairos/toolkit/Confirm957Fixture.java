package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/**
 * While recording a drawn gesture, a tap that throws something away (re-try, or stopping before it's
 * saved) asks for a second tap within 3 seconds, like D-pad's "Tap center again for OK"; the banner and a glasses popup
 * say so. Finishing after the check and the test's taps stay one tap.
 */
final class Confirm957Fixture {
    private static final int IDLE = 0, SAMPLES = 1, CHECK = 2, READY = 3, TESTING = 4;
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Confirm957Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Confirm957Fixture fixture = new Confirm957Fixture(inst);
        fixture.model();
        fixture.page();
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // ---- Which taps ask first, and what the banner says ----

    private void model() {
        int retry = DrawGesturesActivity.ARM_RETRY, stop = DrawGesturesActivity.ARM_STOP, none = DrawGesturesActivity.ARM_NONE;
        check(DrawGesturesActivity.confirmNeeded(SAMPLES, 1, false) == retry
                        && DrawGesturesActivity.confirmNeeded(READY, 3, false) == retry,
                "Re-try asks first when it would remove a drawing or the passed check");
        check(DrawGesturesActivity.confirmNeeded(SAMPLES, 0, false) == none
                        && DrawGesturesActivity.confirmNeeded(CHECK, 3, false) == none,
                "Re-try with nothing to remove happens at once");
        check(DrawGesturesActivity.confirmNeeded(SAMPLES, 2, true) == stop
                        && DrawGesturesActivity.confirmNeeded(CHECK, 3, true) == stop,
                "Stopping with drawings not yet saved asks first");
        check(DrawGesturesActivity.confirmNeeded(SAMPLES, 0, true) == none
                        && DrawGesturesActivity.confirmNeeded(READY, 3, true) == none,
                "Stopping with nothing drawn, or finishing after the check, happens at once");
        // 969 (Test gestures "never added tap twice like you did for recording").
        check(DrawGesturesActivity.confirmNeeded(TESTING, 1, false) == retry
                        && DrawGesturesActivity.confirmNeeded(TESTING, 0, false) == none
                        && DrawGesturesActivity.confirmNeeded(TESTING, 0, true) == stop
                        && DrawGesturesActivity.confirmNeeded(TESTING, 1, true) == stop
                        && DrawGesturesActivity.confirmNeeded(IDLE, 0, true) == none,
                "969: testing asks before clearing a drawing and before stopping");
        String[] normal = DrawGesturesActivity.bannerLines(SAMPLES, none);
        check("Tap twice with one finger to re-try".equals(normal[1])
                        && normal[2].startsWith("Tap twice with two fingers to stop"),
                "The banner says to tap twice: " + normal[1] + " / " + normal[2]);
        check("Tap again to re-try".equals(DrawGesturesActivity.bannerLines(SAMPLES, retry)[1]),
                "After the first tap: Tap again to re-try");
        check("Tap again with two fingers to stop · Nothing is saved yet".equals(DrawGesturesActivity.bannerLines(CHECK, stop)[2]),
                "After the first two-finger tap: Tap again with two fingers to stop");
        check(DrawGesturesActivity.DONE_HINT.equals(DrawGesturesActivity.bannerLines(READY, none)[2].replace("All done! ", "")),
                "After the check, finishing is still one two-finger tap");
        check("Tap twice with one finger to clear".equals(DrawGesturesActivity.bannerLines(TESTING, none)[1])
                        && "Tap twice with two fingers to stop testing".equals(DrawGesturesActivity.bannerLines(TESTING, none)[2]),
                "969: testing's lines say to tap twice");
        check("Tap again to clear".equals(DrawGesturesActivity.bannerLines(TESTING, retry)[1])
                        && "Tap again with two fingers to stop testing".equals(DrawGesturesActivity.bannerLines(TESTING, stop)[2]),
                "969: after testing's first tap: Tap again to clear / to stop testing");
        check(GestureNoticePolicy.drawConfirm(GestureNoticePolicy.DRAW_CONFIRM_RETRY)
                        && GestureNoticePolicy.drawConfirm(GestureNoticePolicy.DRAW_CONFIRM_STOP)
                        && GestureNoticePolicy.drawConfirm(GestureNoticePolicy.DRAW_CONFIRM_CLEAR)
                        && GestureNoticePolicy.drawConfirm(GestureNoticePolicy.DRAW_CONFIRM_END)
                        && !GestureNoticePolicy.drawConfirm(GestureNoticePolicy.DRAW_CONFIRM_OFF)
                        && !GestureNoticePolicy.drawConfirm(GestureNoticePolicy.DRAW_RESULT),
                "Only the four confirm popups count as confirm popups");
        Map<String, byte[]>[] assets = new Map[1];
        inst.runOnMainSync(() -> assets[0] = ControllerFeedbackAssets.render(context));
        for (String key : new String[]{GestureNoticePolicy.DRAW_CONFIRM_RETRY, GestureNoticePolicy.DRAW_CONFIRM_STOP,
                GestureNoticePolicy.DRAW_CONFIRM_CLEAR, GestureNoticePolicy.DRAW_CONFIRM_END})
            check(assets[0].get(key) != null && assets[0].get(key).length > 100,
                    "The glasses popup " + key + " is drawn (the helper fits it to 2D and SBS like every gesture popup)");
    }

    // ---- The Draw gestures page ----

    private void page() throws Exception {
        Activity page = inst.startActivitySync(new Intent(context, DrawGesturesActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        try {
            DrawModeController.Recorder recorder = (DrawModeController.Recorder) get(page, "recorder");
            onMain(() -> {
                set(page, "phase", SAMPLES);  // without switching the Pod's controller mode
                call(page, "render");
                call(page, "updateBanner");
                addSample(page);
            });
            check(samples(page) == 1, "One drawing recorded");
            // Re-try: the first tap asks, the second removes the drawing.
            onMain(recorder::retry);
            check(armed(page) == DrawGesturesActivity.ARM_RETRY && samples(page) == 1,
                    "The first one-finger tap only asks");
            check("Tap again to re-try".equals(bannerText(page, "bannerRetry"))
                            && bannerColor(page, "bannerRetry") == PodUi.WARNING,
                    "The banner says Tap again to re-try, in amber: " + bannerText(page, "bannerRetry"));
            capture("confirm-957-retry");
            onMain(recorder::retry);
            check(armed(page) == DrawGesturesActivity.ARM_NONE && samples(page) == 0,
                    "The second tap removes the drawing");
            check("Tap twice with one finger to re-try".equals(bannerText(page, "bannerRetry"))
                            && bannerColor(page, "bannerRetry") == PodUi.TEXT,
                    "The banner is back to normal");
            // Drawing instead cancels the question (whether or not that drawing is kept).
            onMain(() -> { addSample(page); addSample(page); });
            onMain(recorder::retry);
            check(armed(page) == DrawGesturesActivity.ARM_RETRY, "Asks again");
            onMain(() -> recorder.sample(line(), null, 1));
            check(armed(page) == DrawGesturesActivity.ARM_NONE && samples(page) >= 2,
                    "Drawing instead cancels it and keeps the drawings");
            // Stop: the first two-finger tap asks, the second stops (nothing saved).
            onMain(recorder::done);
            check(armed(page) == DrawGesturesActivity.ARM_STOP && recording(phase(page)),
                    "The first two-finger tap only asks");
            check(bannerText(page, "bannerDone").startsWith("Tap again with two fingers to stop")
                            && bannerColor(page, "bannerDone") == PodUi.WARNING,
                    "The banner says Tap again with two fingers to stop: " + bannerText(page, "bannerDone"));
            capture("confirm-957-stop");
            // Waiting cancels it.
            android.os.SystemClock.sleep(DrawGesturesActivity.CONFIRM_MS + 400L);
            inst.waitForIdleSync();
            check(armed(page) == DrawGesturesActivity.ARM_NONE && recording(phase(page)),
                    "After 3 seconds the question ends and recording goes on");
            onMain(recorder::done);
            onMain(recorder::done);
            check(phase(page) == IDLE, "Two two-finger taps stop the recording");
            // Testing asks too.
            onMain(() -> {
                set(page, "phase", TESTING);
                set(page, "testDrawn", false);
                call(page, "updateBanner");
            });
            onMain(recorder::retry);
            check(armed(page) == DrawGesturesActivity.ARM_NONE && phase(page) == TESTING,
                    "969: with nothing drawn, testing's one-finger tap has nothing to clear");
            onMain(() -> set(page, "testDrawn", true));
            onMain(recorder::retry);
            check(armed(page) == DrawGesturesActivity.ARM_RETRY && (boolean) get(page, "testDrawn"),
                    "969: with a test drawing, the first one-finger tap only asks");
            check("Tap again to clear".equals(bannerText(page, "bannerRetry"))
                            && bannerColor(page, "bannerRetry") == PodUi.WARNING,
                    "969: the banner says Tap again to clear, in amber: " + bannerText(page, "bannerRetry"));
            capture("confirm-969-test-clear");
            onMain(recorder::retry);
            check(armed(page) == DrawGesturesActivity.ARM_NONE && !(boolean) get(page, "testDrawn"),
                    "969: the second tap clears the test drawing");
            onMain(recorder::done);
            check(armed(page) == DrawGesturesActivity.ARM_STOP && phase(page) == TESTING,
                    "969: the first two-finger tap only asks to stop testing");
            check("Tap again with two fingers to stop testing".equals(bannerText(page, "bannerDone"))
                            && bannerColor(page, "bannerDone") == PodUi.WARNING,
                    "969: the banner says Tap again with two fingers to stop testing: " + bannerText(page, "bannerDone"));
            capture("confirm-969-test-stop");
            onMain(recorder::done);
            check(phase(page) == IDLE, "969: the second two-finger tap stops testing");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- Helpers ----

    private static float[] line() {
        return new float[]{100, 300, 160, 240, 220, 180, 280, 120, 330, 70};
    }

    /** A recorded drawing, put in place directly (the emulator's saved gestures could refuse a drawn one). */
    @SuppressWarnings("unchecked")
    private static void addSample(Activity page) {
        ((List<float[]>) get(page, "samples")).add(DrawGestureMatcher.normalize(line()));
        set(page, "fingers", 1);  // a one-finger drawing, as recording would have noted
    }

    private void onMain(Runnable action) {
        Throwable[] failure = new Throwable[1];
        inst.runOnMainSync(() -> {
            try { action.run(); } catch (Throwable error) { failure[0] = error; }
        });
        inst.waitForIdleSync();
        if (failure[0] != null) throw new AssertionError(failure[0]);
    }

    /** Still recording (the drawing step, or the check once 3 drawings are in). */
    private static boolean recording(int phase) { return phase == SAMPLES || phase == CHECK; }

    private int samples(Activity page) {
        int[] out = new int[1];
        inst.runOnMainSync(() -> out[0] = ((List<?>) get(page, "samples")).size());
        return out[0];
    }

    private int armed(Activity page) {
        int[] out = new int[1];
        inst.runOnMainSync(() -> out[0] = (int) get(page, "armed"));
        return out[0];
    }

    private int phase(Activity page) {
        int[] out = new int[1];
        inst.runOnMainSync(() -> out[0] = (int) get(page, "phase"));
        return out[0];
    }

    private String bannerText(Activity page, String field) {
        String[] out = new String[1];
        inst.runOnMainSync(() -> out[0] = ((TextView) get(page, field)).getText().toString().replace(' ', ' '));
        return out[0];
    }

    private int bannerColor(Activity page, String field) {
        int[] out = new int[1];
        inst.runOnMainSync(() -> out[0] = ((TextView) get(page, field)).getCurrentTextColor());
        return out[0];
    }

    private static Object get(Object target, String name) {
        try {
            Field field = DrawGesturesActivity.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void set(Object target, String name, Object value) {
        try {
            Field field = DrawGesturesActivity.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void call(Object target, String name) {
        try {
            Method method = DrawGesturesActivity.class.getDeclaredMethod(name);
            method.setAccessible(true);
            method.invoke(target);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private void capture(String name) throws java.io.IOException {
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(360L);
        android.graphics.Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) return;
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }
}
