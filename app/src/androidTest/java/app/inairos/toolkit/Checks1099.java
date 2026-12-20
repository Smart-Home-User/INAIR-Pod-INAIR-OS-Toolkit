package app.inairos.toolkit;

import android.app.Instrumentation;
import java.lang.reflect.Method;

/** 1099 emulator checks: right after Toolkit starts, its first add of Bluetooth Input's services waits for the helper. */
final class Checks1099 {
    private Checks1099() { }

    private static void check(boolean ok, String text) { if (!ok) throw new AssertionError(text); }

    /**
     * BluetoothStandbyBridge.keepWaiting, the decision the takeover's loop asks before each 100 ms wait. Times in ms; the
     * process started at 10 000. Fails on exact 1098, which had no startup wait (its restarted Toolkit added its own
     * services 0.3 s after starting, before its helper connection had begun, and both sets were up for about half a second).
     */
    static String run(Instrumentation test) {
        Method decide;
        try {
            decide = BluetoothStandbyBridge.class.getDeclaredMethod("keepWaiting", long.class, long.class, long.class,
                    boolean.class, boolean.class, boolean.class);
            decide.setAccessible(true);
        } catch (NoSuchMethodException missing) {
            throw new AssertionError("No startup wait for the helper");
        }
        long start = 10_000;
        // The watched Pod case: takeover 300 ms after the start, Shizuku not yet connecting, controller on.
        check(wait(decide, start + 300, start + 300, start, true, false, true),
                "Didn't wait for the helper right after Toolkit started");
        check(wait(decide, start + 3_800, start + 300, start, true, false, true), "Stopped waiting before 4 s from the start");
        check(!wait(decide, start + 3_950, start + 300, start, true, false, true), "Waited past 4 s from the start");
        // Without Shizuku or Root chosen there is no helper to wait for.
        check(!wait(decide, start + 300, start + 300, start, false, true, true), "Waited with no Shizuku or Root chosen");
        // No copy possible (controller stopped, or not armed in this boot): nothing to wait for.
        check(!wait(decide, start + 300, start + 300, start, true, false, false), "Waited with no copy possible");
        // A copy is possible only if a helper accepted an arm in this boot and no disarm followed.
        int none = BluetoothStandbyBridge.NOT_ARMED;
        check(BluetoothStandbyBridge.copyPossible(7, 7), "Armed in this boot, but no copy considered");
        check(!BluetoothStandbyBridge.copyPossible(6, 7), "Armed before a reboot, yet a copy considered");
        check(!BluetoothStandbyBridge.copyPossible(none, 7), "Never armed (or disarmed), yet a copy considered");
        check(!BluetoothStandbyBridge.copyPossible(none, -1), "Never armed, yet a copy considered");
        check(BluetoothStandbyBridge.copyPossible(6, -1), "Unknown boot count: a copy must count as possible");
        check(BluetoothStandbyBridge.UNKNOWN == -1 && BluetoothStandbyBridge.copyPossible(BluetoothStandbyBridge.UNKNOWN, 7),
                "No record (first start after the update from 1098) or an unreadable one: a copy must count as possible");
        // Connecting (any time): up to 3 s from the takeover, as before.
        long later = start + 60_000;
        check(wait(decide, later + 2_800, later, start, true, true, false), "Stopped waiting while Shizuku is connecting");
        check(!wait(decide, later + 2_950, later, start, true, true, false), "Waited past 3 s while connecting");
        // Long after the start and not connecting: added at once, as before.
        check(!wait(decide, later, later, start, true, false, true), "Waited long after the start with no connection under way");
        check(BluetoothStandbyBridge.STARTUP_WAIT_MS == 4_000, "Startup wait isn't 4 s");
        return "startup wait 4 s when a copy is possible (armed this boot), connecting wait 3 s, none without a helper";
    }

    private static boolean wait(Method decide, long now, long started, long processStart, boolean mode, boolean connecting,
            boolean requested) {
        try { return (Boolean) decide.invoke(null, now, started, processStart, mode, connecting, requested); }
        catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }
}
