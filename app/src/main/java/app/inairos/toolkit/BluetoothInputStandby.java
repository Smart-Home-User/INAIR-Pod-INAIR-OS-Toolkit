package app.inairos.toolkit;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Runs in the helper. While Toolkit's process is gone it holds the same Bluetooth Input services Toolkit had
 * (BluetoothMouseServices), so a host still linked to the Pod keeps finding the input service when it reads the Pod's
 * services again. INAIR force-stops Toolkit when one of its windows closes (the App Drawer on the glasses, for one) and an
 * update replaces it; within about half a second a linked Windows PC re-read the services, found no input service and
 * forgot the Pod was a mouse and keyboard until it was paired again.
 *
 * Toolkit arms it once its own services are registered (with a token that dies with Toolkit's process) and disarms it when
 * they are removed for good. When the token dies the copy is registered; Toolkit releases it right before adding its own,
 * and arming releases one still held (a Toolkit that started before its helper answered). A helper from an older build
 * still holding a copy after an update releases it when it is retired. The helper can't receive broadcasts (it runs from
 * app_process, without an app record), so all of this goes through its Binder calls. The copy answers paired hosts' reads with the fixed description and accepts their subscriptions, exactly
 * as Toolkit's kept services do; it sends no input and advertises nothing.
 *
 * Bluetooth calls: the helper runs as shell or root, which hold Bluetooth's privileged permissions; each call still
 * catches SecurityException and gives the copy up. The copy is only held, and only answers, while Toolkit itself still
 * has Nearby devices (revoking it ends Toolkit's process, which would otherwise look like a reason to hold).
 */
@android.annotation.SuppressLint("MissingPermission")
final class BluetoothInputStandby {
    private static final String TAG = "INAIRBtStandby";
    /** Lets Bluetooth remove Toolkit's own services first, so the copy takes their attribute handles. */
    private static final long HOLD_DELAY_MS = 40;
    private static final long SETUP_MS = 4_000;
    /** While a copy is held: how often Toolkit's Nearby devices permission is checked again. */
    private static final long PERMISSION_RECHECK_MS = 30_000;
    private static final int MAX_ADDRESSES = 32;
    private static final String TOOLKIT = "app.inairos.toolkit", BLUETOOTH_CONNECT = "android.permission.BLUETOOTH_CONNECT";
    /** The standby's own record of a boot-protocol subscription (Toolkit's flags use 1, 2 and 4). */
    private static final int BOOT = 8;
    static final int RELEASED = 0, NOTHING = 1, FAILED = 2;

    private final Context supplied;
    private final HandlerThread thread = new HandlerThread("ToolkitBtStandby");
    private final Handler handler;
    private boolean closed;

    // Armed state (handler thread).
    private IBinder owner;
    private IBinder.DeathRecipient death;
    private boolean keys;
    private byte[] pnp;
    private final Map<String, Integer> remembered = new HashMap<>();
    // The held copy (handler thread; callbacks read under this object's lock).
    private BluetoothGattServer server;
    /** A copy whose close failed, closed again on the next release. */
    private BluetoothGattServer stale;
    private BluetoothMouseServices.Layout layout;
    private int nextService;
    private long generation, holdStarted;
    private boolean holdKeys;
    private byte[] holdPnp;
    private final Map<String, Integer> holdRemembered = new HashMap<>();

    BluetoothInputStandby(Context supplied) {
        this.supplied = supplied;
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    /** Toolkit's services are registered. Validated here: up to 32 bonded addresses with their subscription flags. */
    boolean arm(IBinder token, boolean keys, byte[] pnp, String[] addresses, int[] flags) {
        if (token == null || addresses == null || flags == null || addresses.length != flags.length
                || addresses.length > MAX_ADDRESSES) { trace("arm-refused", 1); return false; }
        try { new BluetoothMouseAttributes(-1, pnp, keys); } catch (RuntimeException invalid) { trace("arm-refused", 2); return false; }
        Map<String, Integer> values = new HashMap<>();
        for (int i = 0; i < addresses.length; i++) {
            if (!BluetoothPairingEvent.validAddress(addresses[i]) || flags[i] < 0 || flags[i] > 7) {
                trace("arm-refused", 3); return false;
            }
            values.put(addresses[i], flags[i]);
        }
        byte[] identity = pnp.clone();
        return run(() -> {
            if (closed) { trace("arm-refused", 4); return false; }
            generation++;  // A hold scheduled before this arm no longer applies
            // Toolkit's own set is there now: a copy still held would be a second one.
            releaseNow("armed");
            boolean newOwner = owner != token;
            if (newOwner) {
                unlinkOwner();
                IBinder.DeathRecipient recipient = new IBinder.DeathRecipient() {
                    @Override public void binderDied() { handler.post(() -> ownerDied(this)); }
                };
                try { token.linkToDeath(recipient, 0); }
                catch (RemoteException gone) { trace("arm-refused", 5); return false; }
                owner = token; death = recipient;
            }
            this.keys = keys; this.pnp = identity;
            remembered.clear(); remembered.putAll(values);
            // value: how many paired receivers' subscriptions the copy would answer with.
            trace(newOwner ? "armed-new-owner" : "armed", values.size());
            return true;
        });
    }

    /**
     * Toolkit's services were removed for good: nothing to hold. Also releases a held copy. True only once that ran and no
     * copy is left (Toolkit then knows none can come up).
     */
    boolean disarm() {
        return run(() -> {
            boolean wasArmed = owner != null;
            generation++; unlinkOwner();
            boolean clean = releaseNow("disarmed") != FAILED;
            trace(clean ? "disarmed" : "disarm-release-failed", wasArmed ? 1 : 0);
            return clean;
        });
    }

    /**
     * Release a held copy before Toolkit adds its own set: RELEASED, NOTHING or FAILED. {@code caller}: the releasing
     * process's token. An older process's watch ends here, so its late death can't bring a copy back over the new set.
     */
    int release(IBinder caller, String why) {
        Integer result = runInt(() -> {
            generation++;
            boolean endedWatch = owner != null && owner != caller;
            if (endedWatch) unlinkOwner();
            int released = releaseNow(why);
            // value: RELEASED 0, NOTHING 1 (no copy was held), FAILED 2; +10 when an older process's watch ended here.
            trace("release-" + why, released + (endedWatch ? 10 : 0));
            return released;
        });
        if (result == null) trace("release-unanswered", 0);
        return result == null ? FAILED : result;
    }

    /** For the emulator probe. */
    boolean release(String why) { return release(null, why) == RELEASED; }

    void close() {
        run(() -> {
            closed = true; generation++; unlinkOwner(); releaseNow("closed");
            return true;
        });
        thread.quitSafely();
    }

    private void ownerDied(IBinder.DeathRecipient which) {
        if (closed) { trace("owner-died-closed", 0); return; }
        if (which != death) { trace("owner-died-stale", 0); return; }
        // Armed by a process that has now ended: hold its services until the next Toolkit takes over.
        holdKeys = keys; holdPnp = pnp == null ? null : pnp.clone();
        holdRemembered.clear(); holdRemembered.putAll(remembered);
        trace("owner-died", holdRemembered.size());
        unlinkOwner();
        long next = ++generation;
        handler.postDelayed(() -> hold(next), HOLD_DELAY_MS);
    }

    /** Register the copy (handler thread). Package-private for the emulator probe. */
    void hold(long expected) {
        // value: 1 helper closing, 2 an arm or release came first, 3 a copy is already held, 4 nothing armed to copy.
        if (closed || expected != generation) { trace("hold-skipped", closed ? 1 : 2); return; }
        if (server != null) { trace("hold-skipped", 3); return; }
        if (holdPnp == null) { trace("hold-skipped", 4); return; }
        if (!toolkitAllowed()) { trace("no-permission", 0); return; }
        // A copy whose close failed earlier is closed now, before another server opens.
        if (stale != null && releaseNow("stale") == FAILED) { trace("stale-kept", 0); return; }
        holdStarted = SystemClock.elapsedRealtime();
        try {
            // The context the manager came from: Bluetooth checks that its package belongs to this UID.
            Context[] identity = new Context[1];
            BluetoothManager manager = manager(identity);
            if (manager == null || identity[0] == null || manager.getAdapter() == null || !manager.getAdapter().isEnabled()) {
                trace("unavailable", 0); return;
            }
            BluetoothMouseServices.Layout built = BluetoothMouseServices.build(holdKeys);
            java.lang.reflect.Method open = BluetoothManager.class.getMethod("openGattServer", Context.class,
                    BluetoothGattServerCallback.class, int.class, boolean.class);
            BluetoothGattServer opened = (BluetoothGattServer) open.invoke(manager, identity[0], new Answers(expected),
                    BluetoothDevice.TRANSPORT_LE, false);
            if (opened == null) { trace("open-failed", 0); return; }
            synchronized (this) { server = opened; layout = built; nextService = 0; }
            addNext(expected);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            trace("hold-failed", 0);
            releaseNow("failed");
        }
    }

    private void addNext(long expected) {
        BluetoothGattServer current;
        BluetoothGattService service;
        synchronized (this) {
            if (expected != generation || server == null || layout == null) return;
            if (nextService >= layout.services.size()) {
                trace("held", (int) (SystemClock.elapsedRealtime() - holdStarted));
                handler.postDelayed(() -> recheckPermission(expected), PERMISSION_RECHECK_MS);
                return;
            }
            current = server; service = layout.services.get(nextService);
        }
        try {
            if (!current.addService(service)) { trace("add-refused", nextService); releaseNow("failed"); return; }
        } catch (RuntimeException failure) { trace("add-failed", nextService); releaseNow("failed"); return; }
        int index = nextService;
        handler.postDelayed(() -> {
            synchronized (this) { if (expected != generation || server != current || nextService != index) return; }
            trace("add-timeout", index);
            releaseNow("failed");
        }, SETUP_MS);
    }

    /** RELEASED, NOTHING or FAILED (handler thread); the held copy and one whose close failed earlier. */
    private int releaseNow(String why) {
        BluetoothGattServer held, old;
        synchronized (this) {
            held = server; old = stale;
            server = null; stale = null; layout = null; nextService = 0;
        }
        if (held == null && old == null) return NOTHING;
        boolean released = true;
        for (BluetoothGattServer one : new BluetoothGattServer[]{held, old}) {
            if (one == null) continue;
            boolean cleared, closedServer;
            try { one.clearServices(); cleared = true; } catch (RuntimeException failure) { cleared = false; }
            try { one.close(); closedServer = true; } catch (RuntimeException failure) { closedServer = false; }
            if (!closedServer) synchronized (this) { stale = one; }  // Closed again next time (at most one is kept)
            released &= cleared || closedServer;
        }
        trace(released ? "released-" + why : "release-failed-" + why, 0);
        return released ? RELEASED : FAILED;
    }

    /** While this copy is held: give it up once Toolkit no longer has Nearby devices (handler thread). */
    private void recheckPermission(long expected) {
        synchronized (this) { if (expected != generation || server == null) return; }
        if (!toolkitAllowed()) { releaseNow("no-permission"); return; }
        handler.postDelayed(() -> recheckPermission(expected), PERMISSION_RECHECK_MS);
    }

    /** Whether Toolkit still has Nearby devices (Bluetooth connect). */
    private boolean toolkitAllowed() {
        if (android.os.Build.VERSION.SDK_INT < 31) return true;  // Bluetooth was an install-time permission before
        try {
            return supplied.getPackageManager().checkPermission(BLUETOOTH_CONNECT, TOOLKIT) == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException unavailable) { return false; }
    }

    private void unlinkOwner() {
        if (owner != null && death != null) try { owner.unlinkToDeath(death, 0); } catch (RuntimeException ignored) { }
        owner = null; death = null;
    }

    // Root reads ActivityThread's system context (hidden API, as BluetoothPairingPlatform's shell context does): the
    // helper's own context carries Toolkit's package, which Bluetooth refuses for the root UID.
    @android.annotation.SuppressLint("PrivateApi")
    private BluetoothManager manager(Context[] identity) throws ReflectiveOperationException {
        BluetoothPairingPlatform platform = new BluetoothPairingPlatform(supplied);
        if (!platform.ensureFrameworkManager()) return null;
        int uid = Process.myUid();
        if (uid == 2000) {
            Context shell;
            try { shell = platform.createShellContext(); }
            catch (android.content.pm.PackageManager.NameNotFoundException missing) { return null; }
            identity[0] = shell;
            return shell == null ? null : shell.getSystemService(BluetoothManager.class);
        }
        if (uid != 0) return null;
        // Root: the system context's identity (root may act for any package; Bluetooth checks the root UID).
        Class<?> type = Class.forName("android.app.ActivityThread", true, null);
        Object current = type.getMethod("currentActivityThread").invoke(null);
        Context system = current == null ? null : (Context) type.getMethod("getSystemContext").invoke(current);
        identity[0] = system;
        return system == null ? null : system.getSystemService(BluetoothManager.class);
    }

    /** The held copy's answers: Toolkit's kept-services rules. Nothing here sends input. */
    private final class Answers extends BluetoothGattServerCallback {
        private final long expected;
        Answers(long expected) { this.expected = expected; }
        @Override public void onServiceAdded(int status, BluetoothGattService service) {
            handler.post(() -> {
                synchronized (BluetoothInputStandby.this) {
                    if (expected != generation || layout == null || nextService >= layout.services.size()
                            || layout.services.get(nextService) != service) return;
                    if (status != 0) { trace("add-status", status); }
                    else nextService++;
                }
                if (status != 0) { releaseNow("failed"); return; }
                addNext(expected);
            });
        }
        @Override public void onCharacteristicReadRequest(BluetoothDevice d, int id, int offset, BluetoothGattCharacteristic c) {
            BluetoothMouseAttributes.Attribute a;
            synchronized (BluetoothInputStandby.this) { a = layout == null ? null : layout.characteristics.get(c); }
            answer(d, id, offset, a, null, true, false);
        }
        @Override public void onDescriptorReadRequest(BluetoothDevice d, int id, int offset, BluetoothGattDescriptor x) {
            BluetoothMouseAttributes.Attribute a;
            synchronized (BluetoothInputStandby.this) { a = layout == null ? null : layout.descriptors.get(x); }
            answer(d, id, offset, a, null, true, false);
        }
        @Override public void onCharacteristicWriteRequest(BluetoothDevice d, int id, BluetoothGattCharacteristic c,
                boolean prepared, boolean response, int offset, byte[] value) {
            if (!response) return;
            BluetoothMouseAttributes.Attribute a;
            synchronized (BluetoothInputStandby.this) { a = layout == null ? null : layout.characteristics.get(c); }
            answer(d, id, offset, a, value, false, prepared);
        }
        @Override public void onDescriptorWriteRequest(BluetoothDevice d, int id, BluetoothGattDescriptor x,
                boolean prepared, boolean response, int offset, byte[] value) {
            if (!response) return;
            BluetoothMouseAttributes.Attribute a;
            synchronized (BluetoothInputStandby.this) { a = layout == null ? null : layout.descriptors.get(x); }
            answer(d, id, offset, a, value, false, prepared);
        }
        @Override public void onExecuteWrite(BluetoothDevice d, int id, boolean execute) {
            answer(d, id, 0, null, null, false, false);
        }
        private void answer(BluetoothDevice d, int id, int offset, BluetoothMouseAttributes.Attribute attribute,
                byte[] value, boolean read, boolean prepared) {
            BluetoothGattServer current;
            boolean keyLayout;
            int flags;
            byte[] identity;
            String address;
            try { address = d == null ? null : d.getAddress(); } catch (RuntimeException unavailable) { return; }
            synchronized (BluetoothInputStandby.this) {
                if (expected != generation || server == null || address == null || holdPnp == null) return;
                current = server; keyLayout = holdKeys; identity = holdPnp.clone();
                Integer saved = holdRemembered.get(address);
                flags = saved == null ? 0 : saved;
            }
            if (!toolkitAllowed()) {
                handler.post(() -> { synchronized (BluetoothInputStandby.this) { if (expected != generation) return; }
                    releaseNow("no-permission"); });
                return;
            }
            boolean bonded;
            try { bonded = d.getBondState() == BluetoothDevice.BOND_BONDED; } catch (RuntimeException unavailable) { bonded = false; }
            int status = BluetoothMouseAttributes.INSUFFICIENT_AUTHORIZATION;
            byte[] reply = new byte[0];
            if (bonded && read && attribute == BluetoothMouseAttributes.Attribute.BOOT_CCCD && offset == 0) {
                status = BluetoothMouseAttributes.SUCCESS;
                reply = new byte[]{(byte) ((flags & BOOT) != 0 ? 1 : 0), 0};
            } else if (bonded && read && attribute != null) {
                try {
                    BluetoothMouseAttributes store = new BluetoothMouseAttributes(battery(), identity, keyLayout);
                    BluetoothMouseAttributes.Owner owner = store.begin(address);
                    if (owner != null) {
                        if ((flags & BluetoothMouseTransport.STANDBY_INPUT) != 0) store.restoreInputSubscription(owner);
                        store.restoreKeySubscriptions(owner, (flags & BluetoothMouseTransport.STANDBY_KEYBOARD) != 0,
                                (flags & BluetoothMouseTransport.STANDBY_MEDIA) != 0);
                        BluetoothMouseAttributes.Reply described = store.read(owner, attribute, offset, 512,
                                BluetoothMouseAttributes.Security.ENCRYPTED_REQUEST, true);
                        status = described.status; reply = described.value();
                    }
                } catch (RuntimeException unavailable) { status = BluetoothMouseAttributes.UNLIKELY_ERROR; }
            } else if (bonded && !read && subscription(attribute, keyLayout) && !prepared && offset == 0
                    && value != null && value.length == 2 && value[1] == 0 && (value[0] == 0 || value[0] == 1)) {
                status = BluetoothMouseAttributes.SUCCESS;
                int bit = attribute == BluetoothMouseAttributes.Attribute.INPUT_CCCD ? BluetoothMouseTransport.STANDBY_INPUT
                        : attribute == BluetoothMouseAttributes.Attribute.KEY_CCCD ? BluetoothMouseTransport.STANDBY_KEYBOARD
                        : attribute == BluetoothMouseAttributes.Attribute.MEDIA_CCCD ? BluetoothMouseTransport.STANDBY_MEDIA
                        : attribute == BluetoothMouseAttributes.Attribute.BOOT_CCCD ? BOOT : 0;
                if (bit != 0) synchronized (BluetoothInputStandby.this) {
                    if (expected == generation) holdRemembered.put(address, value[0] == 1 ? flags | bit : flags & ~bit);
                }
            }
            try { current.sendResponse(d, id, status, Math.max(0, Math.min(512, offset)), reply); }
            catch (RuntimeException ignored) { /* The host asks again or gives up */ }
        }
    }

    private static boolean subscription(BluetoothMouseAttributes.Attribute a, boolean keys) {
        return a == BluetoothMouseAttributes.Attribute.INPUT_CCCD || a == BluetoothMouseAttributes.Attribute.BOOT_CCCD
                || keys && (a == BluetoothMouseAttributes.Attribute.KEY_CCCD || a == BluetoothMouseAttributes.Attribute.MEDIA_CCCD);
    }

    private int battery() {
        try {
            BatteryManager manager = supplied.getSystemService(BatteryManager.class);
            int value = manager == null ? -1 : manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            return value >= 0 && value <= 100 ? value : -1;
        } catch (RuntimeException unavailable) { return -1; }
    }

    private boolean run(java.util.concurrent.Callable<Boolean> work) {
        return Boolean.TRUE.equals(runResult(work));
    }

    private Integer runInt(java.util.concurrent.Callable<Integer> work) {
        if (Thread.currentThread() == thread) {
            try { return work.call(); } catch (Exception failure) { return null; }
        }
        Integer[] result = {null};
        CountDownLatch done = new CountDownLatch(1);
        if (!handler.post(() -> { try { result[0] = work.call(); } catch (Exception ignored) { } finally { done.countDown(); } }))
            return null;
        try { if (!done.await(2, TimeUnit.SECONDS)) return null; }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return null; }
        return result[0];
    }

    private Boolean runResult(java.util.concurrent.Callable<Boolean> work) {
        if (Thread.currentThread() == thread) {
            try { return work.call(); } catch (Exception failure) { return false; }
        }
        Boolean[] result = {false};
        CountDownLatch done = new CountDownLatch(1);
        if (!handler.post(() -> { try { result[0] = work.call(); } catch (Exception ignored) { } finally { done.countDown(); } }))
            return false;
        try { if (!done.await(2, TimeUnit.SECONDS)) return false; }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return false; }
        return result[0];
    }

    /** Fixed stage names and small numbers only, never addresses or names. Also the helper's calls with no copy yet. */
    static void trace(String stage, int value) {
        if (BuildConfig.DIAGNOSTICS) try { android.util.Log.i(TAG, "stage=" + stage + " value=" + value); }
        catch (RuntimeException ignored) { }
    }

    /** For the emulator probe: hold now, as if the armed owner had ended. */
    void holdForTest(boolean keys, byte[] pnp) {
        run(() -> {
            holdKeys = keys; holdPnp = pnp.clone(); holdRemembered.clear();
            long next = ++generation;
            hold(next);
            return true;
        });
    }

    /** For the emulator probe: whether a complete copy is registered. */
    boolean holding() {
        synchronized (this) { return server != null && layout != null && nextService == layout.services.size(); }
    }
}
