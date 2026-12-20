package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Real application windows on the owned emulator, with a synthetic app task and task-removal backend. */
final class CloseShield996Checks {
    private final Instrumentation runner;
    private Activity activity;
    private NativePopupHost popup;
    private DisplayModePanel panel;
    private View shield;
    private boolean list, accept;
    private volatile boolean attachedAtRemoval;
    private final AtomicInteger removals = new AtomicInteger(), dismissals = new AtomicInteger();
    private final AtomicInteger underlyingTouches = new AtomicInteger();
    private static final int SOURCE = 177, TASK = 12284;

    CloseShield996Checks(Instrumentation runner) { this.runner = runner; }

    void run() {
        Bundle result = new Bundle();
        try {
            String qemu = (String) Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "ro.kernel.qemu");
            check("1".equals(qemu) && android.os.Build.VERSION.SDK_INT == 35, "Owned emulator required");
            activity = runner.startActivitySync(new Intent(runner.getTargetContext(), SettingsHubActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            main(() -> {
                View under = new View(activity);
                under.setOnTouchListener((v, e) -> { underlyingTouches.incrementAndGet(); return true; });
                activity.setContentView(under);
                return null;
            });
            try {
                exercise(false, SOURCE, true);
                exercise(true, SOURCE, true);
                exercise(true, SOURCE + 1, true);
                exercise(false, SOURCE, false);
                check(underlyingTouches.get() == 0, "The consumed X must not reach the underlying activity");
                main(() -> {
                    NativePopupSession ambiguous = session(new int[]{TASK, TASK + 1});
                    check(!ambiguous.closingSourceTask(SOURCE, TASK), "Ambiguous task keeps its shield");
                    check(!session(new int[]{TASK}).closingSourceTask(SOURCE, TASK + 1), "Other task keeps its shield");
                    return null;
                });
            } finally {
                main(() -> { if (popup != null) popup.destroy(); if (panel != null) panel.destroy();
                    activity.finish(); return null; });
            }
            result.putString("result", "PASS: both X routes release after input and before task removal; other display protected, denial restores shield, one dismissal, no tap-through");
            runner.finish(-1, result);
        } catch (Throwable e) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(e));
            runner.finish(0, result);
        }
    }

    private void exercise(boolean fromList, int targetDisplay, boolean accepted) throws Exception {
        list = fromList;
        accept = accepted;
        int initialCount = removals.get(), initialDismissals = dismissals.get();
        main(() -> {
            popup = new NativePopupHost(activity, () -> true);
            NativePopupSession owner = session(new int[]{TASK});
            setPopupField("session", owner);
            setPopupField("dismissed", (Runnable) dismissals::incrementAndGet);
            WindowManager manager = activity.getWindowManager();
            shield = new View(activity);
            shield.setOnTouchListener((v, e) -> {
                if (e.getActionMasked() == MotionEvent.ACTION_UP) activateX();
                return true;
            });
            WindowManager.LayoutParams layout = new WindowManager.LayoutParams(220, 220,
                    WindowManager.LayoutParams.TYPE_APPLICATION_PANEL, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT);
            layout.gravity = Gravity.CENTER;
            layout.token = activity.getWindow().getDecorView().getWindowToken();
            manager.addView(shield, layout);
            setPopupField("shieldWindows", manager);
            setPopupField("shield", shield);
            panel = new DisplayModePanel(activity, makeHost());
            @SuppressWarnings("unchecked")
            List<DisplayModePanel.WindowTarget> windows =
                    (List<DisplayModePanel.WindowTarget>) Window979Fixture.field(panel, "windows");
            String pkg = list ? "test.viewer" : BuildConfig.APPLICATION_ID;
            windows.add(new DisplayModePanel.WindowTarget(targetDisplay, TASK, pkg, pkg + "/.Main",
                    "Test window", 1920, 1080, true, false));
            Window979Fixture.set(panel, "visible", true);
            Window979Fixture.set(panel, "targetPickerOpen", list);
            Window979Fixture.set(panel, "selectedWindowIndex", 0);
            return null;
        });
        runner.waitForIdleSync();
        int[] point = main(() -> { int[] xy = new int[2]; shield.getLocationOnScreen(xy);
            xy[0] += shield.getWidth() / 2; xy[1] += shield.getHeight() / 2; return xy; });
        long down = SystemClock.uptimeMillis();
        pointer(down, MotionEvent.ACTION_DOWN, point);
        check(main(() -> shield.isAttachedToWindow()) && removals.get() == initialCount, "Shield retained on down");
        pointer(down, MotionEvent.ACTION_UP, point);
        long end = SystemClock.elapsedRealtime() + 5000;
        while (main(() -> (boolean) Window979Fixture.field(panel, "closingWindow")) && SystemClock.elapsedRealtime() < end)
            SystemClock.sleep(20);
        check(removals.get() == initialCount + 1, "One close per completed input");
        boolean sameDisplay = targetDisplay == SOURCE;
        check(attachedAtRemoval != sameDisplay, "Source shield must leave before Android task removal");
        var first = new java.util.concurrent.atomic.AtomicReference<Consumer<Boolean>>();
        main(() -> {
            boolean shouldDismiss = sameDisplay && accepted;
            check(shield.isAttachedToWindow() != shouldDismiss, "Refusal restores the shield; other display retains it");
            check(dismissals.get() == initialDismissals + (shouldDismiss ? 1 : 0), "One source-popup completion");
            if (sameDisplay && !accepted) {
                Consumer<Boolean> refused = popup.releaseShieldForClose(SOURCE, TASK);
                refused.accept(false);
                refused.accept(true);
                first.set(refused);
            }
            return null;
        });
        runner.waitForIdleSync();
        main(() -> {
            if (sameDisplay && !accepted) {
                Consumer<Boolean> refused = first.get();
                check(shield.isAttachedToWindow(), "A duplicate result cannot close a restored popup");
                Consumer<Boolean> abandoned = popup.releaseShieldForClose(SOURCE, TASK);
                refused.accept(false);
                check(!shield.isAttachedToWindow(), "An earlier refusal cannot restore a later release");
                Field expiry = NativePopupHost.class.getDeclaredField("expireTransfer");
                expiry.setAccessible(true);
                ((Runnable) expiry.get(popup)).run();
                check(dismissals.get() == initialDismissals + 1, "Unanswered release expires exactly once");
                abandoned.accept(false);
                check(!shield.isAttachedToWindow(), "Expired completion cannot restore its shield");
                Consumer<Boolean> stale = abandoned;
                popup.close();
                NativePopupSession replacement = session(new int[]{TASK});
                setPopupField("session", replacement);
                stale.accept(false);
                stale.accept(true);
                check(!replacement.isClosed() && !shield.isAttachedToWindow(),
                        "A late callback cannot close a replacement popup or attach its old shield");
            }
            popup.destroy();
            popup = null;
            panel.destroy();
            panel = null;
            return null;
        });
    }

    private void pointer(long down, int action, int[] point) {
        MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, point[0], point[1], 0);
        try {
            e.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            runner.sendPointerSync(e);
        } finally { e.recycle(); }
        runner.waitForIdleSync();
    }

    private void activateX() {
        try {
            Method action = list ? DisplayModePanel.class.getDeclaredMethod("requestCloseWindow", int.class)
                    : DisplayModePanel.class.getDeclaredMethod("tapCloseTarget");
            action.setAccessible(true);
            action.invoke(panel, list ? new Object[]{0} : new Object[0]);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private DisplayModePanel.Host makeHost() {
        return (DisplayModePanel.Host) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{DisplayModePanel.Host.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "checkedClose": return (BooleanSupplier) this::remove;
                        case "closeWindow": return remove(); // Build 995's original route.
                        case "releaseCloseShield":
                            DisplayModePanel.WindowTarget target = (DisplayModePanel.WindowTarget) args[0];
                            return popup.releaseShieldForClose(target.displayId, target.taskId);
                        default:
                            if (method.getReturnType() == boolean.class) return false;
                            if (method.getReturnType() == int.class) return 0;
                            if (method.getReturnType() == int[].class) return new int[]{1, 1920, 1080};
                            return null;
                    }
                });
    }

    private boolean remove() {
        check(Looper.myLooper() != Looper.getMainLooper(), "Task removal stays off the input thread");
        try {
            attachedAtRemoval = main(() -> {
                if (!shield.isAttachedToWindow())
                    check(!popup.validateAction(), "A pending close blocks further popup input");
                return shield.isAttachedToWindow();
            });
        }
        catch (Exception e) { throw new AssertionError(e); }
        removals.incrementAndGet();
        return accept;
    }

    private void setPopupField(String name, Object value) throws Exception {
        Field field = NativePopupHost.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(popup, value);
    }

    private static NativePopupSession session(int[] children) {
        NativePopupSession.Surface host = new NativePopupSession.Surface(175, "virtual_display_system_window", 5, 1920, 1080, 2);
        NativePopupSession.Surface output = new NativePopupSession.Surface(176, "output", 2, 1920, 1080, 2);
        NativePopupSession.Surface source = new NativePopupSession.Surface(SOURCE, "virtual_display_main", 5, 1920, 1080, 2);
        return new NativePopupSession(new NativePopupSession.Snapshot(host, output, source, SOURCE, true, true, true),
                new NativePopupTask.Identity(new Object(), SOURCE, TASK, new Object(), children));
    }

    private <T> T main(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        runner.runOnMainSync(task);
        return task.get(5, TimeUnit.SECONDS);
    }

    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
