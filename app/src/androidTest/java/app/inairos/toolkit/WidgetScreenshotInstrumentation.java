package app.inairos.toolkit;

import android.app.Instrumentation;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Switch;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Synthetic keys and images only; never starts raw readers or modifies a live Pod. */
public final class WidgetScreenshotInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Class<?> properties = Class.forName("android.os.SystemProperties");
            String qemu = (String) properties.getMethod("get", String.class).invoke(null, "ro.kernel.qemu");
            check("1".equals(qemu) && (Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic")),
                    "Screenshot tests require an isolated emulator");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            runOnMainSync(() -> {
                try { rawKeys(); frameCopies(); }
                catch (Throwable error) { failure.set(error); }
            });
            if (failure.get() != null) throw new AssertionError(failure.get());
            mediaExport();
            wakeFallback();
            wakeEvents();
            settingsPages();
            result.putString("result", "PASS: two-second screenshot hold/short-press rejection/full-release arbitration/export/settings, real display wake events, missed-event reconciliation, dismissal/lock/stop/external/missing-display/bounded-readiness gates");
            finish(-1, result);
        } catch (Throwable failure) {
            result.putString("result", "FAIL: " + failure);
            finish(0, result);
        }
    }

    private void rawKeys() throws Exception {
        ArrayList<String> actions = new ArrayList<>();
        RawPodInputController.Listener listener = (RawPodInputController.Listener) Proxy.newProxyInstance(
                RawPodInputController.Listener.class.getClassLoader(),
                new Class<?>[]{RawPodInputController.Listener.class}, (proxy, method, args) -> {
                    if (method.getName().equals("onPodWidgetScreenshotRequested")) actions.add("shot");
                    if (method.getName().equals("onPodWidgetDeckPage")) actions.add("page:" + args[0]);
                    return method.getReturnType() == boolean.class ? false : null;
                });
        CircularGestureView.Input input = new CircularGestureView.Input() {
            public boolean isReady() { return true; }
            public void sendKey(int key) { throw new AssertionError("Unexpected injected key"); }
            public void swipe(float a, float b, float c, float d, long duration) { throw new AssertionError("Unexpected injected swipe"); }
            public void scroll(float amount) { throw new AssertionError("Unexpected injected scroll"); }
        };
        RawPodInputController raw = new RawPodInputController(getTargetContext(), listener, input,
                (code, value) -> actions.add("native:" + code + ":" + value));
        // Bypass activation; no openStreams/start/setState or device grabs are called.
        set(raw, "running", true); set(raw, "keysExclusive", true); set(raw, "podWidgetDeckActive", true);
        Method key = RawPodInputController.class.getDeclaredMethod("handleHardwareKey", int.class, int.class);
        key.setAccessible(true);
        try {
            key.invoke(raw, 115, 1); key.invoke(raw, 114, 1);
            check(actions.isEmpty(), "Chord downs must not move page or change volume");
            key.invoke(raw, 115, 2); key.invoke(raw, 115, 0);
            check(actions.isEmpty(), "Repeat/first release cannot capture");
            key.invoke(raw, 114, 0);
            check(actions.isEmpty(), "Accidental simultaneous short press cannot capture or navigate");
            key.invoke(raw,114,1);key.invoke(raw,115,1);
            SystemClock.sleep(WidgetScreenshotShortcut.HOLD_MS+20);
            key.invoke(raw,114,2);check(actions.isEmpty(),"Hold/repeat never captures before release");
            key.invoke(raw,114,0);check(actions.isEmpty(),"Qualified first release waits for other button");
            key.invoke(raw,115,0);
            check(actions.size() == 1 && actions.get(0).equals("shot"), "Real uninterrupted hold captures once after full release");
            key.invoke(raw,115,0);check(actions.size()==1,"Duplicate release cannot capture twice");
            actions.clear();key.invoke(raw,115,1);key.invoke(raw,114,1);key.invoke(raw,115,0);
            SystemClock.sleep(WidgetScreenshotShortcut.HOLD_MS+20);key.invoke(raw,114,0);
            check(actions.isEmpty(),"Holding only the final key cannot complete an interrupted hold");
            key.invoke(raw,115,1);key.invoke(raw,114,1);raw.setWidgetScreenshotEnabled(true);
            SystemClock.sleep(WidgetScreenshotShortcut.HOLD_MS+20);key.invoke(raw,114,0);key.invoke(raw,115,0);
            check(actions.isEmpty(),"Sleep/lifecycle/setting reset cancels held keys until full release");
            actions.clear();
            key.invoke(raw, 114, 1); key.invoke(raw, 114, 0);
            check(actions.size() == 1 && actions.get(0).equals("page:-1"), "Single-key page behavior");
            actions.clear(); raw.setWidgetScreenshotEnabled(false);
            key.invoke(raw, 115, 1);
            check(actions.size() == 1 && actions.get(0).equals("page:1"), "Disabled shortcut keeps legacy down behavior");
            key.invoke(raw, 115, 0);
            actions.clear(); set(raw, "podWidgetDeckActive", false);
            key.invoke(raw, 114, 1); key.invoke(raw, 114, 0);
            check(actions.size() == 2 && actions.get(0).equals("native:114:1")
                    && actions.get(1).equals("native:114:0"), "Outside widgets stays native");
        } finally {
            set(raw, "running", false); set(raw, "keysExclusive", false);
            ((android.os.Handler)get(raw,"main")).removeCallbacksAndMessages(null);
        }
    }

    private void frameCopies() throws Exception {
        Bitmap sheet = Bitmap.createBitmap(416, WidgetPages.SHEET_HEIGHT, Bitmap.Config.ARGB_8888);
        Bitmap live = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        Canvas pages = new Canvas(sheet);
        Paint paint = new Paint();
        for (int page = 0; page < WidgetPages.COUNT; page++) {
            paint.setColor(Color.rgb(page * 28, 100, 190));
            pages.drawRect(0, page * 416, 416, (page + 1) * 416, paint);
        }
        live.eraseColor(Color.MAGENTA);
        try {
            for (int page = 0; page < WidgetPages.COUNT; page++) {
                Bitmap copy = WidgetScreenshotFrame.copy(sheet, null, page);
                check(copy != null && copy.getPixel(208, 208) == sheet.getPixel(208, page * 416 + 208), "Exact sheet page");
                copy.recycle();
            }
            Bitmap override = WidgetScreenshotFrame.copy(sheet, live, 3);
            check(override != live && override.getPixel(208,208)==live.getPixel(208,208)&&override.getPixel(0,0)==Color.TRANSPARENT, "Live copy preserves the circle and clears outside");
            override.recycle();
            check(!live.isRecycled() && !sheet.isRecycled(), "Borrowed bitmaps remain alive");
            check(WidgetScreenshotFrame.copy(sheet, null, -1) == null, "Reject invalid page");
            check(WidgetScreenshotFrame.copy(null, null, 0) == null, "Missing frame is not fabricated");
            PodWidgetDeckWindowView.Host host = (PodWidgetDeckWindowView.Host) Proxy.newProxyInstance(
                    PodWidgetDeckWindowView.Host.class.getClassLoader(), new Class<?>[]{PodWidgetDeckWindowView.Host.class},
                    (proxy, method, args) -> method.getReturnType() == boolean.class ? false : null);
            PodWidgetDeckWindowView view = new PodWidgetDeckWindowView(getTargetContext(), host);
            try {
                view.setSheet(sheet); view.setEnabledPages(new int[]{5});
                view.setSketchSettings(8, 20, Color.BLACK, Color.WHITE, 0, false);
                Bitmap document = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
                paint.setColor(Color.GREEN);
                new Canvas(document).drawRect(175, 175, 242, 242, paint);
                ByteArrayOutputStream png = new ByteArrayOutputStream();
                document.compress(Bitmap.CompressFormat.PNG, 100, png); document.recycle();
                view.setSketchDocument(png.toByteArray());
                Bitmap physical = view.borrowPhysicalFrame(null);
                Bitmap sketch = WidgetScreenshotFrame.copy(sheet, physical, 5);
                check(sketch != physical && sketch.getPixel(208,208)==physical.getPixel(208,208)&&sketch.getPixel(0,0)==Color.TRANSPARENT, "Sketch captures actual circle, not placeholder");
                check(sketch.getPixel(208, 208) == Color.GREEN, "Visible sketch pixels preserved");
                sketch.recycle();
                check(!physical.isRecycled(), "Capture does not recycle the sketch display frame");
            } finally { view.release(); }
        } finally { sheet.recycle(); live.recycle(); }
    }

    private void mediaExport() throws Exception {
        Context context = getTargetContext();
        check(WidgetScreenshotSettings.enabled(context), "Screenshots default enabled");
        WidgetScreenshotSettings.save(context, false);
        check(!WidgetScreenshotSettings.enabled(context), "User can disable shortcut");
        context.getSharedPreferences("toolkit_shortcut", Context.MODE_PRIVATE).edit().remove("widget_screenshot").commit();
        Bitmap image = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        image.eraseColor(Color.CYAN);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        image.compress(Bitmap.CompressFormat.PNG, 100, output); image.recycle();
        Uri own = null;
        try {
            own = WidgetScreenshotStore.savePng(context, output.toByteArray());
            try (Cursor row = context.getContentResolver().query(own,
                    new String[]{MediaStore.Images.Media.IS_PENDING, MediaStore.Images.Media.RELATIVE_PATH,
                            MediaStore.Images.Media.MIME_TYPE}, null, null, null)) {
                check(row != null && row.moveToFirst(), "Saved image is queryable");
                check(row.getInt(0) == 0 && row.getString(1).startsWith(WidgetScreenshotStore.DIRECTORY)
                        && "image/png".equals(row.getString(2)), "Published PNG in the intended local Pictures folder");
            }
            try (InputStream input = context.getContentResolver().openInputStream(own)) {
                Bitmap saved = BitmapFactory.decodeStream(input);
                int inset = ScreenGlass.margin(416) + 1;
                int side = 416 + 2 * inset;
                check(saved != null && saved.getWidth() == side && saved.getHeight() == side
                        && saved.getPixel(side / 2, side / 2) == Color.CYAN
                        && Color.alpha(saved.getPixel(0, 0)) == 0, "Native pixels inside Round style with clear corners");
                saved.recycle();
            }
            boolean rejected = false;
            try { WidgetScreenshotStore.savePng(context, new byte[]{1, 2, 3}); }
            catch (java.io.IOException expected) { rejected = true; }
            check(rejected, "Invalid payload rejected before insertion");
        } finally {
            if (own != null) context.getContentResolver().delete(own, null, null);
        }
    }

    private void wakeFallback() throws Exception {
        class FakeState implements PodWidgetWakeMonitor.State {
            int pod = android.view.Display.STATE_ON;
            boolean interactive = true, unlocked = true;
            public int podState() { return pod; }
            public boolean interactive() { return interactive; }
            public boolean unlocked() { return unlocked; }
        }
        FakeState state = new FakeState();
        AtomicInteger restored = new AtomicInteger();
        AtomicBoolean running = new AtomicBoolean(true), allowed = new AtomicBoolean(true), ready = new AtomicBoolean(true);
        PodWidgetWakeMonitor monitor = new PodWidgetWakeMonitor(getTargetContext(),
                new android.os.Handler(android.os.Looper.getMainLooper()), new PodWidgetWakeMonitor.Host() {
                    public boolean running() { return running.get(); }
                    public boolean allowed() { return allowed.get(); }
                    public boolean inputReady() { return ready.get(); }
                    public boolean restore() { restored.incrementAndGet(); return true; }
                }, state);
        Runnable sleep = () -> { state.pod = android.view.Display.STATE_OFF; state.interactive = false; monitor.reconcile(); };
        Runnable wake = () -> { state.pod = android.view.Display.STATE_ON; state.interactive = true; monitor.reconcile(); };
        try {
            runOnMainSync(monitor::start);
            runOnMainSync(monitor::reconcile); SystemClock.sleep(350L);
            check(restored.get() == 0, "Health check while initially awake cannot open widgets");
            runOnMainSync(sleep); runOnMainSync(wake);
            await(() -> restored.get() == 1, "Missing callbacks still restore from health check");
            runOnMainSync(monitor::reconcile); SystemClock.sleep(350L);
            check(restored.get() == 1, "Duplicate health checks cannot reopen widgets");

            runOnMainSync(sleep);
            runOnMainSync(() -> { state.unlocked = false; wake.run(); });
            SystemClock.sleep(350L);
            check(restored.get() == 1, "Never restore over a lock screen");
            runOnMainSync(() -> { state.unlocked = true; monitor.reconcile(); });
            await(() -> restored.get() == 2, "Missing unlock broadcast is reconciled");

            runOnMainSync(sleep);
            runOnMainSync(() -> { allowed.set(false); wake.run(); });
            SystemClock.sleep(350L);
            runOnMainSync(() -> { allowed.set(true); monitor.reconcile(); }); SystemClock.sleep(350L);
            check(restored.get() == 2, "Disconnecting after an external-display wake cannot defer an open");

            runOnMainSync(sleep);
            runOnMainSync(() -> { state.pod = android.view.Display.STATE_ON; state.interactive = true;
                monitor.cancelPending(); monitor.reconcile(); }); SystemClock.sleep(350L);
            check(restored.get() == 2, "Manual dismissal consumes a wake before the fallback tick");
            runOnMainSync(sleep);
            runOnMainSync(() -> { wake.run(); monitor.cancelPending(); }); SystemClock.sleep(350L);
            check(restored.get() == 2, "Manual dismissal cancels an already scheduled restore");

            runOnMainSync(sleep);
            runOnMainSync(() -> { state.pod = PodWidgetWakeState.DISPLAY_MISSING;
                state.interactive = true; monitor.reconcile(); }); SystemClock.sleep(350L);
            check(restored.get() == 2, "Missing display/query failure does not authorize wake");
            runOnMainSync(wake);
            await(() -> restored.get() == 3, "Fresh primary display can complete the genuine wake");

            runOnMainSync(sleep);
            runOnMainSync(() -> { ready.set(false); wake.run(); });
            SystemClock.sleep(4500L);
            runOnMainSync(() -> { ready.set(true); monitor.reconcile(); }); SystemClock.sleep(350L);
            check(restored.get() == 3, "Health tick cannot restart exhausted readiness retries");

            runOnMainSync(sleep);
            runOnMainSync(() -> { wake.run(); running.set(false); }); SystemClock.sleep(350L);
            check(restored.get() == 3, "Queued restore cannot reactivate a stopped controller");
            runOnMainSync(monitor::stop);
            runOnMainSync(() -> { running.set(true); monitor.start(); monitor.reconcile(); });
            SystemClock.sleep(350L);
            check(restored.get() == 3, "Controller restart while awake cannot invent a wake");
            runOnMainSync(() -> monitor.setEnabled(false));
            runOnMainSync(sleep); runOnMainSync(wake); SystemClock.sleep(350L);
            check(restored.get() == 3, "Disabled fallback remains inert");
            runOnMainSync(() -> monitor.setEnabled(true));
            runOnMainSync(() -> { state.pod = android.view.Display.STATE_UNKNOWN; state.interactive = false; monitor.reconcile(); });
            runOnMainSync(() -> { state.interactive = true; monitor.reconcile(); });
            await(() -> restored.get() == 4, "Unavailable private API uses genuine system power edges");
        } finally { runOnMainSync(monitor::stop); }
    }

    private void wakeEvents() throws Exception {
        Context context = getTargetContext();
        check(WidgetWakeSettings.enabled(context), "Wake widgets defaults enabled");
        WidgetWakeSettings.save(context, false);
        check(!WidgetWakeSettings.enabled(context), "Wake setting can be disabled");
        context.getSharedPreferences("toolkit_shortcut", Context.MODE_PRIVATE).edit().remove("widget_wake").commit();
        PowerManager power = context.getSystemService(PowerManager.class);
        AtomicInteger restored = new AtomicInteger();
        AtomicBoolean allowed = new AtomicBoolean(true), ready = new AtomicBoolean(true);
        PodWidgetWakeMonitor monitor = new PodWidgetWakeMonitor(context,
                new android.os.Handler(android.os.Looper.getMainLooper()), new PodWidgetWakeMonitor.Host() {
                    public boolean running() { return true; }
                    public boolean allowed() { return allowed.get(); }
                    public boolean inputReady() { return ready.get(); }
                    public boolean restore() { restored.incrementAndGet(); return true; }
                });
        shell("input keyevent 224"); shell("wm dismiss-keyguard");
        await(power::isInteractive, "Emulator awake before registration");
        PodWidgetWakeState fresh = new PodWidgetWakeState(context);
        await(() -> fresh.podState() == android.view.Display.STATE_ON,
                "Fresh primary-display Binder query works independently of callbacks");
        WidgetWakeRelay relay = new WidgetWakeRelay(context, () -> true, monitor::signal);
        android.os.Handler healthHandler = new android.os.Handler(android.os.Looper.getMainLooper());
        Runnable health = new Runnable() {
            @Override public void run() {
                monitor.reconcile();
                healthHandler.postDelayed(this, 2500L);
            }
        };
        try {
            runOnMainSync(relay::start);
            runOnMainSync(monitor::start);
            runOnMainSync(() -> healthHandler.postDelayed(health, 2500L));
            SystemClock.sleep(350L);
            check(restored.get() == 0, "Registration on an awake display cannot reopen widgets");
            sleepWake(power);
            await(() -> restored.get() == 1, "Real system wake restores once");
            SystemClock.sleep(500L);
            check(restored.get() == 1, "No duplicate restore after unlock");
            allowed.set(false);
            sleepWake(power); SystemClock.sleep(700L);
            check(restored.get() == 1, "External/disabled/stopped eligibility gates block wake");
            allowed.set(true); ready.set(false);
            sleepWake(power); SystemClock.sleep(350L);
            check(restored.get() == 1, "No restore before helper input readiness");
            ready.set(true);
            await(() -> restored.get() == 2, "Bounded readiness retry restores the pending wake");
            runOnMainSync(() -> monitor.setEnabled(false));
            sleepWake(power); SystemClock.sleep(600L);
            check(restored.get() == 2, "Disabled monitor remains inert");
            runOnMainSync(() -> monitor.setEnabled(true));
            SystemClock.sleep(350L);
            check(restored.get() == 2, "Re-enabling while awake is not a wake");
            runOnMainSync(monitor::stop);
            sleepWake(power); SystemClock.sleep(600L);
            check(restored.get() == 2, "Stopped monitor cannot reactivate on wake");
        } finally {
            runOnMainSync(() -> healthHandler.removeCallbacks(health));
            runOnMainSync(monitor::stop);
            runOnMainSync(relay::close);
            shell("input keyevent 224"); shell("wm dismiss-keyguard");
        }
    }

    private void settingsPages() throws Exception {
        for (Class<? extends Activity> type : new Class[]{ButtonRemappingActivity.class, WidgetDeckSettingsActivity.class}) {
            Activity page = startActivitySync(new Intent(getTargetContext(), type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                waitForIdleSync();
                AtomicReference<Throwable> failure = new AtomicReference<>();
                runOnMainSync(() -> {
                    try {
                        View root = ((ViewGroup) page.findViewById(android.R.id.content)).getChildAt(0);
                        String tag = type == ButtonRemappingActivity.class ? "widget-screenshot-switch" : "widget-wake-switch";
                        Switch option = root.findViewWithTag(tag);
                        check(option != null && option.isChecked(), "Visible default-enabled feature option");
                        for (int[] size : new int[][]{{320, 480}, {420, 720}, {840, 480}, {1280, 480}}) {
                            int width = PodUi.dp(page, size[0]), height = PodUi.dp(page, size[1]);
                            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
                            root.layout(0, 0, width, height);
                            View content = type == ButtonRemappingActivity.class
                                    ? root.findViewWithTag("remapping-widget-screenshots") : option;
                            checkFeatureText(content);
                            check(option.getWidth() > PodUi.dp(page, 150), "Option stays clear of the scrollbar");
                        }
                        option.toggle();
                        check(type == ButtonRemappingActivity.class ? !WidgetScreenshotSettings.enabled(page)
                                : !WidgetWakeSettings.enabled(page), "Switch persists off");
                        option.toggle();
                        check(type == ButtonRemappingActivity.class ? WidgetScreenshotSettings.enabled(page)
                                : WidgetWakeSettings.enabled(page), "Switch persists on");
                    } catch (Throwable error) { failure.set(error); }
                });
                if (failure.get() != null) throw new AssertionError(failure.get());
            } finally { runOnMainSync(page::finish); }
        }
    }

    private static void checkFeatureText(View view) {
        if (view instanceof TextView text && text.getLayout() != null) {
            check(text.getLayout().getHeight() <= text.getHeight() - text.getTotalPaddingTop() - text.getTotalPaddingBottom() + 2,
                    "New feature text cannot be clipped");
            for (int line = 0; line < text.getLayout().getLineCount(); line++)
                check(text.getLayout().getEllipsisCount(line) == 0, "New feature text cannot be ellipsized");
        }
        if (view instanceof ViewGroup group)
            for (int index = 0; index < group.getChildCount(); index++) checkFeatureText(group.getChildAt(index));
    }

    private void sleepWake(PowerManager power) throws Exception {
        PodWidgetWakeState screen = new PodWidgetWakeState(getTargetContext());
        shell("input keyevent 223");
        await(() -> !power.isInteractive(), "Emulator sleep edge");
        await(() -> {
            int state = screen.podState();
            return state == android.view.Display.STATE_OFF || state == android.view.Display.STATE_DOZE
                    || state == android.view.Display.STATE_DOZE_SUSPEND;
        }, "Physical primary display actually sleeps, not only the earlier power flag");
        // Also allow the existing health cadence to observe this genuine sleep.
        SystemClock.sleep(2600L);
        shell("input keyevent 224"); shell("wm dismiss-keyguard");
        await(power::isInteractive, "Emulator wake edge");
        await(() -> screen.podState() == android.view.Display.STATE_ON, "Physical primary display wakes");
    }

    private void shell(String command) throws Exception {
        // onStart's emulator guard must run before reaching any simulated power action.
        try (InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(
                getUiAutomation().executeShellCommand(command))) {
            byte[] buffer = new byte[1024];
            while (input.read(buffer) >= 0) { /* Drain command completion, do not log data. */ }
        }
    }

    private static void await(BooleanSupplier condition, String message) {
        long deadline = SystemClock.uptimeMillis() + 6000L;
        while (!condition.getAsBoolean() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(30L);
        check(condition.getAsBoolean(), message);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true); field.set(target, value);
    }
    private static Object get(Object target,String name)throws Exception{
        Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);
    }
    private static void check(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
