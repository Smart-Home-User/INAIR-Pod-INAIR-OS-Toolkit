package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Stopping Toolkit from two places at once, and the Settings tabs and rows in narrow windows. The Start and Stop popups
 * on the glasses have their own shell probe, GlassesPopup1239Probe.
 */
final class Checks1239 {
    private final Instrumentation inst;
    private final Context app;
    private final int width;
    private final List<String> problems = new ArrayList<>();
    private int checked;

    private Checks1239(Instrumentation inst) {
        this.inst = inst;
        app = inst.getTargetContext();
        width = app.getResources().getDisplayMetrics().widthPixels;
    }

    static String run(Instrumentation inst, String part) throws Exception {
        Checks1116.stopControls(inst.getTargetContext());
        Checks1239 checks = new Checks1239(inst);
        String done = "tabs".equals(part) ? checks.tabs() : "key".equals(part) ? checks.key() : checks.stop();
        if (!checks.problems.isEmpty()) throw new AssertionError(checks.problems.size() + " of " + checks.checked + ": " + String.join(" | ", checks.problems));
        return done + ", " + checks.checked + " checks";
    }

    private void check(boolean ok, String problem) {
        checked++;
        if (!ok) problems.add(problem);
    }

    // ---- stopping ----

    private final AtomicInteger stopped = new AtomicInteger();

    /** An input controller that reads (nothing, from /dev/null) and holds the touchscreen, as while Toolkit runs. */
    private RawPodInputController running() throws Exception {
        RawPodInputController.Listener listener = (RawPodInputController.Listener) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{RawPodInputController.Listener.class}, (proxy, method, args) -> {
            if (method.getName().equals("onStopped")) stopped.incrementAndGet();
            Class<?> type = method.getReturnType();  // no mixed ?: here, it would unbox a null
            if (type == boolean.class) return false;
            if (type == int.class) return 0;
            if (type == long.class) return 0L;
            return type == float.class ? (Object) 0f : null;
        });
        CircularGestureView.Input input = (CircularGestureView.Input) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{CircularGestureView.Input.class}, (proxy, method, args) -> method.getReturnType() == boolean.class ? Boolean.FALSE : null);
        RawPodInputController[] made = new RawPodInputController[1];
        inst.runOnMainSync(() -> made[0] = new RawPodInputController(app, listener, input, (code, value) -> { }));
        for (String stream : new String[]{"touchStream", "keyStream", "volumeDownStream"}) set(made[0], stream, new FileInputStream("/dev/null"));
        set(made[0], "running", true);
        set(made[0], "touchExclusive", true);
        stopped.set(0);
        return made[0];
    }

    private static Field field(String name) throws Exception {
        Field field = RawPodInputController.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static int session(RawPodInputController on) throws Exception { return ((InputSessionEpoch) field("streamSession").get(on)).current(); }

    private static void set(Object on, String name, Object value) throws Exception { field(name).set(on, value); }

    private void released(RawPodInputController input, String when) throws Exception {
        check(!input.isRunning() && field("touchStream").get(input) == null && field("keyStream").get(input) == null
                && field("volumeDownStream").get(input) == null && !field("touchExclusive").getBoolean(input), when + ": the input isn't released");
    }

    private String stop() throws Exception {
        Handler main = new Handler(Looper.getMainLooper());

        // The helper's main thread and a request from the app both stop it. The app's request gets there first.
        long worst = 0;
        for (int round = 0; round < 8; round++) {
            RawPodInputController input = running();
            AtomicLong mainTook = new AtomicLong(-1), appTook = new AtomicLong(-1);
            CountDownLatch both = new CountDownLatch(2), appIn = new CountDownLatch(1);
            main.post(() -> {
                try {
                    appIn.await(2, TimeUnit.SECONDS);
                    SystemClock.sleep(60L);  // the app's request now waits for this thread
                } catch (InterruptedException ignored) { }
                long from = SystemClock.uptimeMillis();
                input.setState(RawPodInputController.STATE_STOPPED);
                mainTook.set(SystemClock.uptimeMillis() - from);
                both.countDown();
            });
            Thread request = new Thread(() -> {
                appIn.countDown();
                long from = SystemClock.uptimeMillis();
                input.setState(RawPodInputController.STATE_STOPPED);
                appTook.set(SystemClock.uptimeMillis() - from);
                both.countDown();
            });
            request.start();
            check(both.await(6, TimeUnit.SECONDS), "Two stops never end");
            inst.waitForIdleSync();
            worst = Math.max(worst, Math.max(mainTook.get(), appTook.get()));
            released(input, "Two stops");
            check(stopped.get() == 1, "Two stops report " + stopped.get() + " times");
        }
        check(worst < 500L, "Two stops at once hold the input for " + worst + " ms");

        // Two requests from the app, with the main thread free.
        RawPodInputController twice = running();
        CountDownLatch ended = new CountDownLatch(2);
        for (int i = 0; i < 2; i++) new Thread(() -> { twice.stop(); ended.countDown(); }).start();
        check(ended.await(3, TimeUnit.SECONDS), "Two requests from the app never end");
        inst.waitForIdleSync();
        released(twice, "Two requests from the app");
        check(stopped.get() == 1, "Two requests from the app report " + stopped.get() + " times");

        // The main thread is busy: the input is released after the wait at the latest, and the cleanup still runs once.
        RawPodInputController busy = running();
        set(busy, "podWidgetDeckActive", true);
        CountDownLatch free = new CountDownLatch(1);
        main.post(() -> { try { free.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) { } });
        long from = SystemClock.uptimeMillis();
        busy.stop();
        long took = SystemClock.uptimeMillis() - from;
        check(took >= 1_000L && took < 2_000L, "With a busy main thread the stop takes " + took + " ms");
        released(busy, "A busy main thread");
        check(field("podWidgetDeckActive").getBoolean(busy), "The cleanup ran on the wrong thread");
        free.countDown();
        inst.waitForIdleSync();
        check(!field("podWidgetDeckActive").getBoolean(busy) && stopped.get() == 1, "The late cleanup didn't run, or reported " + stopped.get() + " times");

        // A new state asked for right behind a stop waits for it. (This app may not open the Pod's buttons, so it then fails.)
        RawPodInputController next = running();
        CountDownLatch done = new CountDownLatch(2);
        boolean[] accepted = {true};
        Thread stopping = new Thread(() -> { next.stop(); done.countDown(); });
        stopping.start();
        new Thread(() -> {
            SystemClock.sleep(5L);
            accepted[0] = next.setState(RawPodInputController.STATE_NATIVE);
            done.countDown();
        }).start();
        check(done.await(4, TimeUnit.SECONDS), "A new state after a stop never ends");
        inst.waitForIdleSync();
        check(!accepted[0], "Reading the Pod's buttons worked on this device");
        released(next, "A new state after a stop");

        // The main thread finishes a stop and goes straight on to a start that fails: one report, not two.
        RawPodInputController once = running();
        CountDownLatch asked = new CountDownLatch(1), over = new CountDownLatch(2);
        main.post(() -> {
            try { asked.await(2, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
            SystemClock.sleep(60L);
            once.setState(RawPodInputController.STATE_NATIVE);
            over.countDown();
        });
        new Thread(() -> { asked.countDown(); once.stop(); over.countDown(); }).start();
        check(over.await(4, TimeUnit.SECONDS), "A stop followed by a failing start never ends");
        inst.waitForIdleSync();
        released(once, "A stop followed by a failing start");
        check(stopped.get() == 1, "A stop followed by a failing start reports " + stopped.get() + " times");

        // Still no new state while an earlier stop's cleanup is due: otherwise that cleanup would be skipped.
        RawPodInputController late = running();
        set(late, "podWidgetDeckActive", true);
        CountDownLatch go = new CountDownLatch(1);
        main.post(() -> { try { go.await(8, TimeUnit.SECONDS); } catch (InterruptedException ignored) { } });
        late.stop();
        int session = session(late);
        check(!late.setState(RawPodInputController.STATE_NATIVE) && !late.prepareNativeMonitor() && session(late) == session,
                "A new state starts before the stop's cleanup");
        go.countDown();
        inst.waitForIdleSync();
        check(!field("podWidgetDeckActive").getBoolean(late) && stopped.get() == 1, "That cleanup was skipped, or reported " + stopped.get() + " times");
        inst.runOnMainSync(() -> late.setState(RawPodInputController.STATE_NATIVE));
        check(session(late) != session, "No new state after the cleanup either");

        // Asked for on the main thread alone, it's done when the call returns.
        RawPodInputController plain = running();
        inst.runOnMainSync(() -> {
            plain.stop();
            check(stopped.get() == 1, "A stop on the main thread reports later");
        });
        released(plain, "A stop on the main thread");
        plain.stop();
        check(stopped.get() == 1, "Stopping what is stopped reports again");
        return "Stopping from two places at once, at most " + worst + " ms";
    }

    // ---- Shizuku's saved auth key ----

    private static final String KEY = "synthetic-1239-key";

    /** The package and its uninstall are real ones made by the test script; the key is made up. */
    private String key() throws Exception {
        String step = ((DisplayApplyInstrumentation) inst).step;
        boolean stored = AppPreferences.hasStoredShizukuAuthKey(app);
        if ("save".equals(step)) {
            check(AppPreferences.setShizukuAutomationAuthKey(app, KEY), "The key can't be saved");
            return "Key saved";
        }
        Activity page = inst.startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        SystemClock.sleep(600L);
        boolean now = AppPreferences.hasStoredShizukuAuthKey(app);
        switch (step == null ? "" : step) {
            case "kept" -> check(stored && now && KEY.equals(AppPreferences.getShizukuAutomationAuthKey(app)), "The key is gone although its Shizuku is still there");
            case "gone" -> {
                check(stored, "There was no key to begin with");
                check(!now, "The key is still saved after Shizuku was uninstalled");
            }
            case "replaced" -> {
                check(stored, "There was no key to begin with");
                check(!now, "The key is still saved after Shizuku was installed again");
            }
            default -> throw new IllegalArgumentException(step);
        }
        // Without Shizuku, a key saved anyway can still be cleared by hand in Manage Shizuku.
        if ("gone".equals(step)) {
            check(AppPreferences.setShizukuAutomationAuthKey(app, KEY), "The key can't be saved again");
            java.lang.reflect.Method open = MainActivity.class.getDeclaredMethod("showShizukuControls");
            open.setAccessible(true);
            inst.runOnMainSync(() -> {
                try { open.invoke(page); } catch (ReflectiveOperationException failure) { throw new AssertionError(failure.getCause()); }
            });
            inst.waitForIdleSync();
            SystemClock.sleep(500L);
            Field dialog = MainActivity.class.getDeclaredField("shizukuControlDialog");
            dialog.setAccessible(true);
            View root = ((android.app.AlertDialog) dialog.get(page)).getWindow().getDecorView();
            List<TextView> texts = new ArrayList<>();
            inst.runOnMainSync(() -> all(root, texts));
            TextView clear = null;
            for (TextView text : texts) if ("Clear key".contentEquals(text.getText())) clear = text;
            check(clear != null && clear.isEnabled() && clear.hasOnClickListeners(), "Clear key can't be used without Shizuku");
            AppPreferences.setShizukuAutomationAuthKey(app, "");
        }
        if ("replaced".equals(step) && problems.isEmpty()) fates();  // the previous build has no such rule
        inst.runOnMainSync(page::finish);
        return "Saved auth key, " + step;
    }

    private static void all(View from, List<TextView> into) {
        if (from instanceof TextView text) into.add(text);
        if (from instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) all(group.getChildAt(i), into);
    }

    private void fates() {
        check(ShizukuAutomationAuth.keyFate(-1L, 5L) == ShizukuAutomationAuth.KeyFate.KEEP, "Unknown keeps the key");
        check(ShizukuAutomationAuth.keyFate(0L, 5L) == ShizukuAutomationAuth.KeyFate.DELETE && ShizukuAutomationAuth.keyFate(0L, 0L) == ShizukuAutomationAuth.KeyFate.DELETE, "Uninstalled deletes it");
        check(ShizukuAutomationAuth.keyFate(0L, -1L) == ShizukuAutomationAuth.KeyFate.KEEP, "Saved without Shizuku keeps it");
        check(ShizukuAutomationAuth.keyFate(7L, 0L) == ShizukuAutomationAuth.KeyFate.ADOPT && ShizukuAutomationAuth.keyFate(7L, -1L) == ShizukuAutomationAuth.KeyFate.ADOPT, "An older key joins the installed Shizuku");
        check(ShizukuAutomationAuth.keyFate(7L, 7L) == ShizukuAutomationAuth.KeyFate.KEEP && ShizukuAutomationAuth.keyFate(8L, 7L) == ShizukuAutomationAuth.KeyFate.DELETE, "Same and new installation");
    }

    // ---- the tabs and rows ----

    private String tabs() throws Exception {
        Activity page = inst.startActivitySync(new Intent(app, SettingsHubActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        SystemClock.sleep(700L);
        View root = page.getWindow().getDecorView();
        ViewGroup strip = root.findViewWithTag("settings-tab-track");
        check(strip != null && strip.getChildCount() == 3, "The Settings tabs are missing");
        if (strip == null) return "Settings tabs";
        for (int open = 0; open < 3; open++) {
            View tab = strip.getChildAt(open);
            inst.runOnMainSync(tab::performClick);
            inst.waitForIdleSync();
            SystemClock.sleep(350L);
            float size = ((TextView) strip.getChildAt(0)).getTextSize();
            for (int i = 0; i < 3; i++) {
                TextView label = (TextView) strip.getChildAt(i);
                Layout drawn = label.getLayout();
                float room = label.getWidth() - label.getPaddingLeft() - label.getPaddingRight();
                check(label.getLineCount() == 1 && drawn.getEllipsisCount(0) == 0 && drawn.getLineWidth(0) <= room,
                        label.getText() + " doesn't fit on one line (" + label.getLineCount() + " lines, " + drawn.getLineWidth(0) + " of " + room + ")");
                check(label.getTextSize() == size, label.getText() + " has its own text size");
            }
            check(size >= 10f * PodUi.scale(page) && (width < 600 || size == 14f * PodUi.scale(page)), "Tab text size " + size);
            if (open == 0) { broken(root); save(page, "tabs"); }
        }
        inst.runOnMainSync(page::finish);
        return "Settings tabs and rows at " + width + " px";
    }

    /** No row title on the first page breaks inside a word. */
    private void broken(View root) {
        List<TextView> texts = new ArrayList<>();
        inst.runOnMainSync(() -> collect(root, texts));
        int rows = 0;
        for (TextView text : texts) {
            Layout drawn = text.getLayout();
            if (drawn == null || text.length() == 0) continue;
            rows++;
            CharSequence shown = drawn.getText();
            for (int line = 1; line < drawn.getLineCount(); line++) {
                int at = drawn.getLineStart(line);
                check(at <= 0 || at >= shown.length() || !Character.isLetter(shown.charAt(at - 1)) || !Character.isLetter(shown.charAt(at)),
                        "Broken word: " + shown.subSequence(Math.max(0, at - 12), Math.min(shown.length(), at + 6)).toString().replace('\n', ' ') + " (" + text.getWidth() + " px wide, text " + text.getTextSize() + ", scale " + PodUi.scale(text.getContext()) + ")");
            }
        }
        check(rows > 20, "Only " + rows + " texts on the page");
    }

    private static void collect(View from, List<TextView> into) {
        if (from.getVisibility() != View.VISIBLE) return;
        if (from instanceof TextView text) into.add(text);
        if (from instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), into);
    }

    private void save(Activity page, String name) throws Exception {
        Bitmap shot = inst.getUiAutomation().takeScreenshot();
        if (shot == null) return;
        File file = new File(app.getExternalFilesDir(null), "new39-" + name + "-" + width + ".png");
        try (FileOutputStream out = new FileOutputStream(file)) { shot.compress(Bitmap.CompressFormat.PNG, 100, out); }
        shot.recycle();
    }
}
