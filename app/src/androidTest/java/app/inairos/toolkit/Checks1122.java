package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.view.View;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1122: helper reliability. When the helper keeps ending soon after it connects, automatic reconnects pause and say
 * so until the user reconnects (HelperRestartGuard); a Stop of Shizuku is remembered across a Toolkit restart, for
 * this boot; the helper ends when Toolkit was uninstalled (ToolkitPresencePolicy). The handover of Shizuku's
 * connection to a restarted Toolkit runs as its own probe (BinderOffer1122Probe), as the helper would run it. Plus the
 * grey first temperature on By temperature, which follows the next row.
 */
final class Checks1122 {
    private Checks1122() {}

    static String run(Instrumentation test) throws Exception {
        // First, so exact 1121 fails here: it has no restart guard.
        try {
            Class.forName("app.inairos.toolkit.HelperRestartGuard");
        } catch (ClassNotFoundException older) {
            throw new AssertionError("No restart guard for the helper");
        }
        Context app = test.getTargetContext();
        try {
            int presence = presence();
            int guard = guard();
            int stop = stopped(test, app);
            int paused = paused(test, app);
            int row = fanRow(test, app);
            return presence + " helper presence checks, " + guard + " restart guard checks, " + stop + " remembered Stop checks, " + paused + " paused reconnect checks, "
                    + row + " fan row checks";
        } catch (Throwable failure) {
            Throwable cause = failure;
            while (cause instanceof java.lang.reflect.InvocationTargetException && cause.getCause() != null)
                cause = cause.getCause();
            if (cause instanceof AssertionError assertion) throw assertion;
            String trace = android.util.Log.getStackTraceString(cause).replace('\n', ' ');
            throw new AssertionError(cause + " / " + trace.substring(0, Math.min(900, trace.length())), failure);
        }
    }

    // ----- The helper ends when Toolkit is gone -----

    private static int presence() {
        int keep = ToolkitPresencePolicy.KEEP, again = ToolkitPresencePolicy.RECHECK, exit = ToolkitPresencePolicy.EXIT;
        require(ToolkitPresencePolicy.decide(10253, 10253, 0) == keep && ToolkitPresencePolicy.decide(10253, 0, 0) == keep,
                "Installed: the helper stays");
        require(ToolkitPresencePolicy.decide(-1, 10253, 0) == again && ToolkitPresencePolicy.decide(-1, 10253, 1) == again
                && ToolkitPresencePolicy.decide(-1, 10253, 2) == exit, "Missing three times in a row: the helper ends");
        require(ToolkitPresencePolicy.decide(ToolkitPresencePolicy.UNKNOWN, 10253, 2) == keep, "A failed lookup keeps it");
        require(ToolkitPresencePolicy.decide(10300, 10253, 0) == exit, "Another install's UID: the helper ends");
        require(ToolkitPresencePolicy.RECHECK_MS * ToolkitPresencePolicy.MISSES >= 10_000
                && ToolkitPresencePolicy.PERIOD_MS == 30_000, "Longer than an update takes, then every 30 s");
        return 5;
    }

    // ----- Repeated deaths pause automatic reconnects -----

    private static int guard() {
        HelperRestartGuard g = new HelperRestartGuard();
        long minute = 60_000L;
        g.attached(0);
        require(!g.died(10_000) && !g.tripped(), "One short connection: keep reconnecting");
        g.attached(30_000);
        require(!g.died(40_000), "Two: keep reconnecting");
        g.attached(70_000);
        require(g.died(75_000) && g.tripped(), "Three in a few minutes: pause");
        g.attached(80_000);
        require(!g.died(81_000) && g.tripped(), "Paused once, not announced again");
        g.reset();
        require(!g.tripped(), "Reconnecting, picking a mode or starting the service clears it");
        HelperRestartGuard longLived = new HelperRestartGuard();
        longLived.attached(0);
        longLived.died(5_000);
        longLived.attached(10_000);
        longLived.died(20_000);
        longLived.attached(30_000);
        require(!longLived.died(30_000 + HelperRestartGuard.SHORT_LIFE_MS + 1) && !longLived.tripped(),
                "A connection that lasted clears the count");
        longLived.attached(0);
        longLived.died(1_000);
        require(!longLived.tripped(), "...and the next short one starts a new count");
        HelperRestartGuard spread = new HelperRestartGuard();
        spread.attached(0);
        spread.died(2 * minute);
        spread.attached(9 * minute);
        spread.died(11 * minute);
        spread.attached(12 * minute);
        require(!spread.died(13 * minute) && !spread.tripped(), "Two in ten minutes: keep reconnecting");
        HelperRestartGuard without = new HelperRestartGuard();
        require(!without.died(1_000) && !without.died(2_000) && !without.died(3_000) && !without.tripped(),
                "Nothing attached: nothing counted");
        return 9;
    }

    // ----- Stop remembered across a Toolkit restart -----

    private static int stopped(Instrumentation test, Context app) throws Exception {
        SharedPreferences store = app.getSharedPreferences(PrivilegeBridge.SHIZUKU_STOP_STORE, Context.MODE_PRIVATE);
        int boot = Settings.Global.getInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, 0);
        PrivilegeBridge bridge = PrivilegeBridge.get(app);
        Method saved = PrivilegeBridge.class.getDeclaredMethod("savedShizukuStop");
        Method set = PrivilegeBridge.class.getDeclaredMethod("setShizukuStoppedByUser", boolean.class);
        saved.setAccessible(true);
        set.setAccessible(true);
        AtomicReference<Object> before = new AtomicReference<>();
        int n = 0;
        try {
            test.runOnMainSync(() -> {
                try {
                    before.set(saved.invoke(bridge));
                    bridge.noteShizukuStoppedByUser();
                } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            });
            SystemClockWait.until(() -> store.getInt(PrivilegeBridge.SHIZUKU_STOP_BOOT, 0) == boot, 3_000);
            require(boot > 0 && store.getInt(PrivilegeBridge.SHIZUKU_STOP_BOOT, 0) == boot
                    && Boolean.TRUE.equals(saved.invoke(bridge)), "Stop saved for this boot: " + store.getAll());
            store.edit().putInt(PrivilegeBridge.SHIZUKU_STOP_BOOT, boot - 1).commit();
            require(Boolean.FALSE.equals(saved.invoke(bridge)), "A Stop from before a restart of the Pod is over");
            store.edit().putInt(PrivilegeBridge.SHIZUKU_STOP_BOOT, boot).commit();
            test.runOnMainSync(() -> {
                try {
                    set.invoke(bridge, true);
                    set.invoke(bridge, false);
                } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            });
            SystemClockWait.until(() -> !store.contains(PrivilegeBridge.SHIZUKU_STOP_BOOT), 3_000);
            require(!store.contains(PrivilegeBridge.SHIZUKU_STOP_BOOT), "Connecting or Shizuku starting again clears it");
            n += 3;
        } finally {
            test.runOnMainSync(() -> {
                try { set.invoke(bridge, Boolean.TRUE.equals(before.get())); }
                catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            });
        }
        require(!PortableCheck.listed(app, PrivilegeBridge.SHIZUKU_STOP_STORE), "It stays on this Pod (not in backups)");
        return n + 1;
    }

    // ----- Paused reconnects: the status says so, automatic ones wait, the user's resets it -----

    private static int paused(Instrumentation test, Context app) throws Exception {
        PrivilegeBridge bridge = PrivilegeBridge.get(app);
        Field field = PrivilegeBridge.class.getDeclaredField("restartGuard");
        field.setAccessible(true);
        HelperRestartGuard guard = (HelperRestartGuard) field.get(bridge);
        AppPreferences.PrivilegeMode mode = AppPreferences.getPrivilegeMode(app);
        AtomicReference<String> root = new AtomicReference<>(), state = new AtomicReference<>();
        AtomicReference<Boolean> tripped = new AtomicReference<>(), after = new AtomicReference<>();
        try {
            AppPreferences.setPrivilegeMode(app, AppPreferences.PrivilegeMode.ROOT);
            test.runOnMainSync(() -> {
                guard.reset();
                for (long t = 0; t < 3; t++) { guard.attached(t * 10_000); guard.died(t * 10_000 + 2_000); }
                tripped.set(bridge.reconnectPausedByGuard());
                root.set(bridge.describeModeStatus(AppPreferences.PrivilegeMode.ROOT));
                state.set(bridge.describeState());
                bridge.connectSelected(false);  // Automatic: waits
                after.set(bridge.reconnectPausedByGuard());
                guard.reset();
            });
            require(Boolean.TRUE.equals(tripped.get()) && PrivilegeBridge.GUARD_STATUS.equals(root.get())
                    && PrivilegeBridge.GUARD_STATUS.equals(state.get()), "Root's status says it: " + root.get() + " / " + state.get());
            require(Boolean.TRUE.equals(after.get()), "An automatic reconnect doesn't clear it");
            require(!PrivilegeBridge.GUARD_STATUS.contains("helper"), "In plain words");
        } finally {
            AppPreferences.setPrivilegeMode(app, mode);
            test.runOnMainSync(guard::reset);
        }
        return 3;
    }

    // ----- The first row's temperature -----

    private static int fanRow(Instrumentation test, Context app) throws Exception {
        Activity settings = test.startActivitySync(new Intent(app, SettingsHubActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicReference<AlertDialog> dialog = new AtomicReference<>();
        try {
            test.waitForIdleSync();
            test.runOnMainSync(() -> {
                try {
                    int[] s = new int[FanCurve.LOADS_LENGTH];
                    Arrays.fill(s, -1);
                    System.arraycopy(new int[]{1, 0, 30, 21000, 1}, 0, s, 0, 5);
                    s[FanCurve.AT_TEMP] = 520;
                    System.arraycopy(new int[]{45, 55, 65, 10, 30, 50, 65, 1}, 0, s, FanCurve.AT_CURVE, 8);
                    Field status = SettingsHubActivity.class.getDeclaredField("fanStatus");
                    status.setAccessible(true);
                    status.set(settings, s);
                    dialog.set(((SettingsHubActivity) settings).showFanSpeed(null));
                    View root = dialog.get().getWindow().getDecorView();
                    TextView first = root.findViewWithTag("fan-curve-temp-0"), second = root.findViewWithTag("fan-curve-temp-1");
                    require(first != null && second != null && first.getCurrentTextColor() == PodUi.SECONDARY
                            && second.getCurrentTextColor() == PodUi.TEXT, "The first row's temperature is grey, the others white");
                } catch (Throwable t) { failure.set(t); }
            });
            if (failure.get() != null) throw new AssertionError(failure.get().getMessage(), failure.get());
        } finally {
            test.runOnMainSync(() -> {
                if (dialog.get() != null && dialog.get().isShowing()) dialog.get().dismiss();
                settings.finish();
            });
        }
        return 1;
    }

    // ----- Helpers -----

    /** Whether a settings backup would carry this store. */
    private static final class PortableCheck {
        static boolean listed(Context app, String store) throws Exception {
            String exported = new String(SettingsBackup.encode(SettingsBackup.capture(app)), java.nio.charset.StandardCharsets.UTF_8);
            return exported.contains(store) || exported.contains(PrivilegeBridge.SHIZUKU_STOP_BOOT);
        }
    }

    private static final class SystemClockWait {
        static void until(java.util.function.BooleanSupplier met, long timeout) throws InterruptedException {
            long end = android.os.SystemClock.uptimeMillis() + timeout;
            while (!met.getAsBoolean() && android.os.SystemClock.uptimeMillis() < end) Thread.sleep(50);
        }
    }

    private static void require(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
