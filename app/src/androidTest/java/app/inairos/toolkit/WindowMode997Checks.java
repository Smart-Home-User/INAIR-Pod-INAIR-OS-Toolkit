package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.os.Binder;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;

final class WindowMode997Checks {
    private final Instrumentation runner;
    private static final String KEY = "dp_single_window_mode";
    private static final String OTHER = "toolkit_997_observer_fixture";
    private String idleProof = "";
    WindowMode997Checks(Instrumentation runner) { this.runner = runner; }

    void run() {
        Bundle result = new Bundle();
        try {
            String emulator = (String) Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "ro.kernel.qemu");
            check("1".equals(emulator) && android.os.Build.VERSION.SDK_INT == 35, "Owned API 35 emulator required");
            verifyBridge();
            verifySchedule();
            result.putString("result", "PASS: " + idleProof + "; real Settings notifications, exact key, detach/reconnect, closed observer, authenticated owner, stale read, Apply/settling, missing event and watchdog");
            runner.finish(-1, result);
        } catch (Throwable failure) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(failure));
            runner.finish(0, result);
        }
    }

    @SuppressWarnings("unchecked")
    private void verifyBridge() throws Exception {
        Context context = runner.getTargetContext();
        java.lang.reflect.Constructor<PrivilegeBridge> constructor = PrivilegeBridge.class.getDeclaredConstructor(Context.class);
        constructor.setAccessible(true);
        PrivilegeBridge bridge = constructor.newInstance(context);
        RemoteConnection<IPrivilegedService,PrivilegeBridge.Backend> connection =
                (RemoteConnection<IPrivilegedService,PrivilegeBridge.Backend>) field(bridge, "connection").get(bridge);
        check(connection.snapshot() == null && !ControlOverlayService.isRunning(), "Isolated helper connection required");
        Method notify = PrivilegeBridge.class.getDeclaredMethod("notifyChanged");
        notify.setAccessible(true);
        AtomicInteger ready = new AtomicInteger(), stopped = new AtomicInteger();
        IGestureEventCallback owner = (IGestureEventCallback) field(bridge, "gestureCallback").get(bridge);
        Binder liveBinder = new Binder();
        IPrivilegedService remote = (IPrivilegedService) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{IPrivilegedService.class}, (proxy, method, args) -> {
                    if (method.getName().equals("asBinder")) return liveBinder;
                    if (method.getName().equals("getRemoteUid")) return 2000;
                    if (method.getName().equals("getHelperVersion")) return (int) context.getPackageManager()
                            .getPackageInfo(context.getPackageName(), 0).getLongVersionCode();
                    if (method.getName().equals("signalWindowModeObserver") && args[0] == owner) {
                        if ((boolean) args[1]) ready.incrementAndGet();
                        else stopped.incrementAndGet();
                    }
                    if (method.getReturnType() == boolean.class) return false;
                    if (method.getReturnType() == int.class) return 0;
                    return null;
                });
        String before = shell("get global " + KEY), other = shell("get global " + OTHER);
        check(("null".equals(before) || "1".equals(before) || "0".equals(before)) && "null".equals(other),
                "Expected clean fixture setting");
        String first = "0";
        AtomicInteger witnessCount = new AtomicInteger();
        android.database.ContentObserver witness = new android.database.ContentObserver(new android.os.Handler(
                android.os.Looper.getMainLooper())) {
            @Override public void onChange(boolean self) { witnessCount.incrementAndGet(); }
        };
        boolean witnessRegistered = false;
        android.app.Activity visible = null;
        try {
            shell("put global " + KEY + " 1");
            idleProof = measureIdle();
            visible = runner.startActivitySync(new android.content.Intent(context, OpenSourceLicensesActivity.class)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            runner.waitForIdleSync();
            android.app.ActivityManager.RunningAppProcessInfo process = new android.app.ActivityManager.RunningAppProcessInfo();
            android.app.ActivityManager.getMyMemoryState(process);
            check(process.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE,
                    "Real foreground process required to test prompt Settings delivery");
            try {
                Method foreground = PrivilegeBridge.class.getDeclaredMethod("setControllerForeground", boolean.class);
                runner.runOnMainSync(() -> {
                    try { foreground.invoke(bridge, true); }
                    catch (ReflectiveOperationException e) { throw new AssertionError(e); }
                });
            } catch (NoSuchMethodException previousBuild) { }
            connection.attach(remote, PrivilegeBridge.Backend.SHIZUKU);
            notify.invoke(bridge);
            runner.waitForIdleSync();
            context.getContentResolver().registerContentObserver(android.provider.Settings.Global.getUriFor(KEY), false, witness);
            witnessRegistered = true;
            int initial = ready.get();
            check(bridge.isConnected(), "Fixture requires a live helper before the write");
            shell("put global " + KEY + " " + first);
            if (!await(ready, initial + 1)) {
                check(connection.remote() == remote && bridge.isConnected(), "Fixture lost the helper during the write");
                check(first.equals(shell("get global " + KEY)), "Fixture write did not reach Settings");
                int witnessEarly = witnessCount.get();
                long written = SystemClock.elapsedRealtime();
                long until = written + 11_000;
                while (ready.get() <= initial && SystemClock.elapsedRealtime() < until) SystemClock.sleep(25);
                boolean watching = false;
                try { watching = field(bridge, "modeObserver").get(bridge) != null; }
                catch (NoSuchFieldException previous) { }
                throw new AssertionError("External mode write must immediately notify the attached helper; " + idleProof
                        + "; ready=" + initial + "->" + ready.get() + ", witness=" + witnessEarly + "->" + witnessCount.get()
                        + ", watched=" + watching + ", extra wait ms=" + (SystemClock.elapsedRealtime()-written));
            }
            check(initial == 1, "Registration must request an initial read");
            int observed = ready.get();
            shell("put global " + OTHER + " 1");
            SystemClock.sleep(300L);
            check(ready.get() == observed, "Other global keys must stay quiet");
            ExternalWindowModeObserver old = (ExternalWindowModeObserver) field(bridge, "modeObserver").get(bridge);
            connection.detach();
            notify.invoke(bridge);
            runner.waitForIdleSync();
            check(stopped.get() == 1, "Detach disables the old watcher");
            runner.runOnMainSync(() -> old.onChange(false));
            shell("put global " + KEY + " " + ("1".equals(first) ? "0" : "1"));
            SystemClock.sleep(250L);
            check(ready.get() == observed, "Detached observers remain silent");
            connection.attach(remote, PrivilegeBridge.Backend.ROOT);
            notify.invoke(bridge);
            runner.waitForIdleSync();
            check(ready.get() == observed + 1, "Reconnect to the same Binder needs an immediate fresh read");
            shell("put global " + KEY + " " + first);
            check(await(ready, observed + 2), "External notification must survive reconnect");
            runner.runOnMainSync(() -> bridge.setControllerForeground(false));
            check(stopped.get() == 2 && connection.remote() == remote, "Foreground loss stops watching even with a live helper");
            runner.runOnMainSync(() -> bridge.setControllerForeground(true));
            check(ready.get() == observed + 3, "Foreground return registers and requests a read");
            verifyOwner(context, owner);
        } finally {
            if (witnessRegistered) context.getContentResolver().unregisterContentObserver(witness);
            if (visible != null) {
                android.app.Activity page = visible;
                runner.runOnMainSync(page::finish);
            }
            connection.detach();
            notify.invoke(bridge);
            runner.waitForIdleSync();
            shell("delete global " + OTHER);
            shell("null".equals(before) ? "delete global " + KEY : "put global " + KEY + " " + before);
        }
    }

    private void verifyOwner(Context context, IGestureEventCallback owner) throws Exception {
        PrivilegedUserService helper = new PrivilegedUserService();
        field(helper, "context").set(helper, context);
        ExternalModeReadSchedule schedule = (ExternalModeReadSchedule) field(helper, "externalModeSchedule").get(helper);
        long initial = schedule.revision();
        helper.signalWindowModeObserver(null, true);
        helper.signalWindowModeObserver(owner, true);
        check(schedule.revision() == initial, "Missing or unrelated observer owner rejected");
        field(helper, "gestureCallbackBinder").set(helper, owner.asBinder());
        helper.signalWindowModeObserver(owner, true);
        check(schedule.revision() == initial + 1, "Toolkit owner accepted");
        field(helper, "gestureCallbackBinder").set(helper, new Binder());
        helper.signalWindowModeObserver(owner, false);
        check(schedule.revision() == initial + 1, "Previous callback owner cannot stop a newer watcher");
        check(!((android.os.Handler)field(helper, "main").get(helper)).hasCallbacks(
                (Runnable)field(helper, "externalModeRefreshAction").get(helper)), "Controller off must stay asleep");
    }

    private static void verifySchedule() {
        ExternalModeReadSchedule s = new ExternalModeReadSchedule();
        check(s.nextDelay(s.revision(), 1, 1, false) == 1200L, "Registration failure must retain the fast check");
        s.observer(true);
        long reading = s.revision();
        check(s.nextDelay(reading, 1, 1, true) == 1200L, "Fast settling on attach or Apply");
        long delay = s.nextDelay(reading, 1, 1, false);
        check(delay == 30_000L && 60_000L / delay == 2, "Two watchdog checks per stable minute");
        s.invalidate();
        check(s.nextDelay(reading, 1, 0, false) == 0, "Apply during a read requires immediate retry");
        reading = s.revision();
        s.observer(true);
        s.observer(true);
        check(s.nextDelay(reading, 1, 0, false) == 0, "Notification burst makes an earlier read stale");
        check(s.nextDelay(s.revision(), 1, 0, false) == delay, "Latest observed valid mode returns to watchdog");
        check(s.nextDelay(s.revision(), 0, 1, false) == 1200L, "Unannounced mode change restores fast cadence");
        s.observer(true);
        check(s.nextDelay(s.revision(), 1, 1, false) == delay, "Observed delivery recovers quiet cadence");
        check(s.nextDelay(s.revision(), 1, -1, false) == 1200L, "Unavailable mode retries promptly");
        s.observer(false);
        check(s.nextDelay(s.revision(), 0, 0, false) == 1200L, "Loss of watcher restarts independent checks");
    }

    private String measureIdle() throws Exception {
        String apk = runner.getTargetContext().getApplicationInfo().sourceDir;
        String test = runner.getContext().getApplicationInfo().sourceDir;
        String command = "/system/bin/app_process -Djava.class.path=" + apk + ":" + test
                + " /system/bin app.inairos.toolkit.WindowModeIdleProbe";
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(
                runner.getUiAutomation().executeShellCommand(command))))) {
            String last = "";
            for (String line; (line = reader.readLine()) != null; ) {
                last = line;
                if (line.startsWith("PROBE_FAILURE")) throw new AssertionError(line);
                if (!line.startsWith("IDLE ")) continue;
                String[] data = line.split(" ");
                int reads = Integer.parseInt(data[1]);
                long ms = Long.parseLong(data[2]);
                check(ms >= 34_000 && ms < 39_000 && "1".equals(data[3]), "Measured stable Single-window mode");
                check("true".equals(data[4]) ? reads == 1 : reads >= 12, "Real idle shell read count: " + line);
                return reads + " completed settings reads in " + ms + " ms of steady display time";
            }
            throw new AssertionError("Emulator idle probe did not finish: " + last);
        }
    }

    private String shell(String operation) throws Exception {
        try (ParcelFileDescriptor fd = runner.getUiAutomation().executeShellCommand("settings " + operation);
             BufferedReader reader = new BufferedReader(new InputStreamReader(
                     new ParcelFileDescriptor.AutoCloseInputStream(fd)))) {
            String line = reader.readLine();
            return line == null ? "" : line.trim();
        }
    }
    private static boolean await(AtomicInteger count, int expected) {
        long until = SystemClock.elapsedRealtime() + 1800L;
        while (count.get() < expected && SystemClock.elapsedRealtime() < until) SystemClock.sleep(15L);
        return count.get() >= expected;
    }
    private static Field field(Object owner, String name) throws Exception {
        Field f = owner.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
}
