package app.inairos.toolkit;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

/**
 * Runs in the helper: the privileged parts of Bluetooth Input's Classic connection. The Classic mouse itself is
 * registered by Toolkit's own process (ClassicInputLink): Android's HID Device service records the registered app by its
 * user ID and treats 0 as "none", so a root helper (Root, or Shizuku or Sui running as root) can't register or unregister
 * one. Toolkit keeps its registration while the controller runs as a foreground service or the page is on screen.
 *
 * The profile is off in the Pod's firmware. With root, Toolkit switches it on once with a fabricated resource overlay on
 * the Bluetooth app (com.android.bluetooth:bool/profile_supported_hid_device = true) and one Bluetooth restart; turning
 * it off disables the overlay and restarts Bluetooth again. A firmware that runs the profile anyway needs neither. Fixed
 * argument lists only, never a shell string. Classic Pair makes the Pod discoverable for PAIR_MS (shell or root), and
 * puts the scan mode back when Pair ends or Toolkit's process does.
 *
 * Only Toolkit's own calls reach this (PrivilegedUserService checks the caller).
 */
@SuppressLint("MissingPermission")
final class ClassicMouseHost {
    /** classicInputProfile actions. */
    static final int READ = 0, TURN_ON = 1, TURN_OFF = 2;
    /**
     * classicInputProfile flags: the profile is on (the overlaid resource, or a firmware that runs it anyway), it is
     * running now, this helper can change it (root), and Toolkit's overlay is what turns it on (Turn off undoes that).
     */
    static final int PROFILE_ON = 1, PROFILE_RUNNING = 2, PROFILE_ROOT = 4, PROFILE_OVERLAY = 8;
    /** classicInputProfile failures (negative). */
    static final int FAIL_UNAVAILABLE = -1, FAIL_NOT_ROOT = -2, FAIL_OVERLAY = -3, FAIL_RESTART = -4, FAIL_REFUSED = -5;
    /** classicInputDiscoverable results. */
    static final int OK = 0, FAILED = 3, INVALID = 4, BLUETOOTH_OFF = 6, LOCKED = 7;
    /** Report IDs, as in BluetoothMouseAttributes: mouse, keyboard, media keys. */
    static final int MOUSE = 1, KEYBOARD = 2, MEDIA = 3;

    /** An input report's size by its ID, or -1 for an ID the report map doesn't have. */
    static int size(int id) {
        return id == MOUSE ? 4 : id == KEYBOARD ? BluetoothMouseAttributes.KEYBOARD_REPORT_SIZE : id == MEDIA ? 2 : -1;
    }

    static final String OVERLAY = "ToolkitClassicMouse";
    /** The Dec 10 owner-approved test's overlay; turning Classic off disables it too should it be on. */
    private static final String TEST_OVERLAY = "ToolkitHidDeviceTest";
    private static final String BT_PACKAGE = "com.android.bluetooth",
            RESOURCE = "com.android.bluetooth:bool/profile_supported_hid_device", CMD = "/system/bin/cmd";
    private static final String TAG = "INAIRClassic";
    static final long PAIR_MS = 120_000;

    private final Context supplied;
    private final HandlerThread thread = new HandlerThread("ToolkitClassicMouse");
    private final Handler handler;
    private final Object profileLock = new Object();

    // Handler thread only: the discoverable window Toolkit asked for.
    private BluetoothPairingPlatform platform;
    private BluetoothAdapter adapter;
    private IBinder owner;
    private IBinder.DeathRecipient death;
    private long pairUntil;
    private int originalScan = -1;
    private boolean closed;
    private final Runnable pairEnd = () -> endPair("time");

    ClassicMouseHost(Context supplied) {
        this.supplied = supplied;
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    // ---- Profile (root) ----

    /** READ: PROFILE_* flags. TURN_ON or TURN_OFF (root only, restarts Bluetooth): the new flags, or FAIL_*. Blocking. */
    int profile(int action) {
        if (action == READ) return flags();
        if (action != TURN_ON && action != TURN_OFF) return FAIL_REFUSED;
        if (Process.myUid() != 0) return FAIL_NOT_ROOT;
        synchronized (profileLock) {
            call(() -> { endPair("profile"); return OK; }, 5_000);
            BluetoothPairingPlatform p = new BluetoothPairingPlatform(supplied);
            try {
                if (p.prepareClassic(false) != BluetoothPairingEvent.NONE || p.adapter() == null) return FAIL_UNAVAILABLE;
                BluetoothAdapter a = p.adapter();
                boolean on = action == TURN_ON;
                // A firmware that runs the profile already needs no overlay and no restart; and with Toolkit's overlay
                // off there is nothing of Toolkit's to turn off.
                boolean ours = overlayEnabled();
                if (on && running(a) && !ours) return trace("profile-built-in", PROFILE_ON | PROFILE_RUNNING | PROFILE_ROOT);
                if (!on && !ours) return trace("profile-not-ours", (resourceOn() || running(a) ? PROFILE_ON : 0)
                        | (running(a) ? PROFILE_RUNNING : 0) | PROFILE_ROOT);
                if (on) {
                    if (BoundedCommand.run(10_000, CMD, "overlay", "fabricate", "--target", BT_PACKAGE, "--name",
                            OVERLAY, RESOURCE, "0x12", "0xffffffff") == null) return trace("fabricate", FAIL_OVERLAY);
                    String id = overlayId(OVERLAY);
                    if (id == null || BoundedCommand.run(10_000, CMD, "overlay", "enable", "--user", "0", id) == null)
                        return trace("enable", FAIL_OVERLAY);
                } else {
                    for (String name : new String[] {OVERLAY, TEST_OVERLAY}) {
                        String id = overlayId(name);
                        if (id != null) BoundedCommand.run(10_000, CMD, "overlay", "disable", "--user", "0", id);
                    }
                }
                if (on ? !resourceOn() || !overlayEnabled() : overlayEnabled()) return trace("lookup", FAIL_OVERLAY);
                boolean builtIn = !on && resourceOn();  // Toolkit's overlay is off, but the firmware's own value is on
                int state = a.getState();
                if (state == BluetoothAdapter.STATE_ON || state == BluetoothAdapter.STATE_TURNING_ON) {
                    if (!restart(a)) return trace("restart", FAIL_RESTART);
                    if (!waitRunning(a, on || builtIn, 8_000)) return trace("running", FAIL_RESTART);
                }
                trace(on ? "profile-on" : "profile-off", 0);
                return (on || builtIn ? PROFILE_ON : 0) | (running(a) ? PROFILE_RUNNING : 0) | PROFILE_ROOT
                        | (on ? PROFILE_OVERLAY : 0);
            } finally { p.close(); }
        }
    }

    /**
     * The profile's flags, or FAIL_UNAVAILABLE when the helper can't check Bluetooth now (the Pod locked or asleep, or
     * not Android 14): then whether the profile runs is unknown, not off, and Toolkit checks it itself.
     */
    private int flags() {
        BluetoothPairingPlatform p = new BluetoothPairingPlatform(supplied);
        try {
            if (p.prepareClassic(false) != BluetoothPairingEvent.NONE || p.adapter() == null) return FAIL_UNAVAILABLE;
            boolean running = running(p.adapter());
            return (resourceOn() || running ? PROFILE_ON : 0) | (running ? PROFILE_RUNNING : 0)
                    | (Process.myUid() == 0 ? PROFILE_ROOT : 0) | (overlayEnabled() ? PROFILE_OVERLAY : 0);
        } catch (RuntimeException unavailable) { return FAIL_UNAVAILABLE; }
        finally { p.close(); }
    }

    /** The overlaid resource's value (the overlay is on). */
    private static boolean resourceOn() {
        String value = BoundedCommand.run(5_000, CMD, "overlay", "lookup", BT_PACKAGE, RESOURCE);
        return value != null && value.trim().equals("true");
    }

    /** Toolkit's overlay (or the Dec 10 test's) is enabled: "[x] com.android.shell:NAME" in the overlay list. */
    private static boolean overlayEnabled() {
        String list = BoundedCommand.run(5_000, CMD, "overlay", "list", BT_PACKAGE);
        if (list == null) return false;
        for (String line : list.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("[x]") && (trimmed.endsWith(":" + OVERLAY) || trimmed.endsWith(":" + TEST_OVERLAY)))
                return true;
        }
        return false;
    }

    /** The full identifier of a fabricated overlay of that name on the Bluetooth app ("com.android.shell:NAME"). */
    private static String overlayId(String name) {
        String list = BoundedCommand.run(5_000, CMD, "overlay", "list", BT_PACKAGE);
        if (list == null) return null;
        for (String line : list.split("\n")) {
            String[] parts = line.trim().split("\\s+");
            String last = parts.length == 0 ? "" : parts[parts.length - 1];
            if (last.endsWith(":" + name) && last.matches("[A-Za-z0-9._]+:" + name)) return last;
        }
        return null;
    }

    /** The Bluetooth stack runs the HID Device profile now. */
    static boolean running(BluetoothAdapter a) {
        try {
            if (a.getState() != BluetoothAdapter.STATE_ON) return false;
            Object profiles = BluetoothAdapter.class.getMethod("getSupportedProfiles").invoke(a);
            return profiles instanceof List<?> list && list.contains(BluetoothProfile.HID_DEVICE);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return false; }
    }

    private static boolean waitRunning(BluetoothAdapter a, boolean on, long ms) {
        long end = SystemClock.elapsedRealtime() + ms;
        while (SystemClock.elapsedRealtime() < end) {
            if (running(a) == on) return true;
            SystemClock.sleep(250);
        }
        return running(a) == on;
    }

    @SuppressWarnings("deprecation")
    private static boolean restart(BluetoothAdapter a) {
        if (!a.disable() && a.getState() != BluetoothAdapter.STATE_OFF) return false;
        if (!waitState(a, BluetoothAdapter.STATE_OFF, 15_000)) return false;
        return a.enable() && waitState(a, BluetoothAdapter.STATE_ON, 15_000);
    }

    private static boolean waitState(BluetoothAdapter a, int state, long ms) {
        long end = SystemClock.elapsedRealtime() + ms;
        while (SystemClock.elapsedRealtime() < end) {
            if (a.getState() == state) return true;
            SystemClock.sleep(200);
        }
        return a.getState() == state;
    }

    // ---- Discoverable for Classic Pair ----

    /**
     * Classic Pair: the Pod is discoverable for PAIR_MS ({@code on}), or back to its scan mode. Another owner's Off can't
     * end this owner's window; the window ends when this owner's process does. OK, or a failure code. Blocking briefly.
     */
    int discoverable(IBinder token, boolean on) {
        if (token == null) return INVALID;
        Integer result = call(() -> {
            if (closed) return FAILED;
            if (!on) {
                if (owner == null || token == owner) endPair("off");
                return OK;
            }
            adopt(token);
            if (platform == null) {
                BluetoothPairingPlatform next = new BluetoothPairingPlatform(supplied);
                int prepared = next.prepareClassic(true);
                if (prepared != BluetoothPairingEvent.NONE || next.adapter() == null) {
                    next.close();
                    unlinkOwner();
                    trace("prepare", prepared);
                    return prepared == BluetoothPairingEvent.RADIO_OFF ? BLUETOOTH_OFF
                            : prepared == BluetoothPairingEvent.OWNER_LOST ? LOCKED : FAILED;
                }
                platform = next; adapter = next.adapter();
            }
            if (pairUntil == 0) originalScan = adapter.getScanMode();
            invoke("setDiscoverableTimeout", java.time.Duration.ofMillis(PAIR_MS));
            Object set = invoke("setScanMode", BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE);
            if (!(Integer.valueOf(0).equals(set) || Boolean.TRUE.equals(set))) { trace("discoverable", 1); endPair("refused"); return FAILED; }
            pairUntil = SystemClock.elapsedRealtime() + PAIR_MS;
            handler.removeCallbacks(pairEnd);
            handler.postDelayed(pairEnd, PAIR_MS);
            trace("discoverable", 0);
            return OK;
        }, 6_000);
        return result == null ? FAILED : result;
    }

    void close() {
        call(() -> { endPair("closed"); closed = true; return OK; }, 5_000);
        thread.quitSafely();
    }

    private void adopt(IBinder token) {
        if (token == owner) return;
        unlinkOwner();
        IBinder.DeathRecipient recipient = new IBinder.DeathRecipient() {
            @Override public void binderDied() { handler.post(() -> { if (death == this) endPair("owner-gone"); }); }
        };
        try { token.linkToDeath(recipient, 0); } catch (RemoteException gone) { return; }
        owner = token; death = recipient;
    }

    private void unlinkOwner() {
        if (owner != null && death != null) try { owner.unlinkToDeath(death, 0); } catch (RuntimeException ignored) { }
        owner = null; death = null;
    }

    private void endPair(String why) {
        handler.removeCallbacks(pairEnd);
        if (pairUntil != 0) {
            pairUntil = 0;
            try {
                if (adapter != null && adapter.getScanMode() == BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE)
                    invoke("setScanMode", originalScan == BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE || originalScan < 0
                            ? BluetoothAdapter.SCAN_MODE_CONNECTABLE : originalScan);
            } catch (RuntimeException ignored) { }
            trace("pair-ended-" + why, 0);
        }
        originalScan = -1;
        unlinkOwner();
        if (platform != null) platform.close();
        platform = null; adapter = null;
    }

    /** One adapter call that the public SDK hides (scan mode, discoverable timeout), or null. */
    private Object invoke(String name, Object argument) {
        try {
            for (Executable member : HiddenApiBypass.getDeclaredMethods(BluetoothAdapter.class)) {
                if (!(member instanceof Method method) || !method.getName().equals(name)
                        || method.getParameterCount() != 1) continue;
                Class<?> type = method.getParameterTypes()[0];
                if (argument instanceof Integer ? type != int.class : !type.isInstance(argument)) continue;
                method.setAccessible(true);
                return method.invoke(adapter, argument);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { /* null */ }
        return null;
    }

    /** Runs on the handler and waits at most timeoutMs; null when it didn't answer. Never call it on the handler. */
    private Integer call(Callable<Integer> work, long timeoutMs) {
        if (Thread.currentThread() == thread) throw new IllegalStateException("handler");
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Integer> result = new AtomicReference<>();
        if (!handler.post(() -> {
            try { result.set(work.call()); } catch (Exception failed) { result.set(FAILED); }
            finally { done.countDown(); }
        })) return null;
        try { return done.await(timeoutMs, TimeUnit.MILLISECONDS) ? result.get() : null; }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return null; }
    }

    /** DIAGNOSTICS builds only: fixed words and one number, never names or addresses. */
    static int trace(String stage, int value) {
        if (BuildConfig.DIAGNOSTICS) try { Log.i(TAG, stage + " " + value); } catch (RuntimeException ignored) { }
        return value;
    }
}
