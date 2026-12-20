package app.inairos.toolkit;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Bluetooth Input's Classic connection: the Pod as a Classic Bluetooth mouse and keyboard (Android's HID Device profile),
 * which the Pod pages itself and which connects in about a second. BluetoothMouseTransport hands it Connect, Pair and
 * Stop when the connection setting is Classic (ClassicInputSettings) and gets the same states back, so the page, the
 * pairing prompt and the gesture modes work unchanged.
 *
 * Toolkit's own process registers the mouse: Android's HID Device service records the registered app by user ID and
 * treats 0 as "none", so a root helper can't. It keeps an app's registration while the app is on screen or runs a
 * foreground service (Toolkit's controller). The helper does only what needs privilege (ClassicMouseHost): the profile,
 * and making the Pod discoverable for Pair.
 *
 * Only while in use: Connect or Pair registers the mouse, Stop (Disconnect, leaving the page, a window that ends)
 * unregisters it. While it is registered Android switches the Pod's own HID host off, so its Bluetooth keyboards and
 * controllers work again afterwards.
 */
@SuppressLint("MissingPermission")
final class ClassicInputLink {
    /** What the transport gives it: publishing a state for an epoch, a finished pairing, whether an epoch is current. */
    interface Sink {
        void publish(long epoch, BluetoothMouseTransport.State state, String reason, String address, boolean pairing,
                long deadline);
        void pairingBonded(long epoch, String address);
        boolean current(long epoch);
        /** The one radio session of this process (shared with Bluetooth LE). */
        boolean claim(Object owner);
        void release(Object owner);
    }

    static final int STOP = 0, CONNECT = 1, PAIR = 2;
    /** How long Connect pages the device, a dropped device is paged again, and how often. */
    static final long CONNECT_MS = 30_000, RECONNECT_MS = 30_000, RETRY_MS = 4_000;
    /** Between a key's press and its release, and between typed keys. */
    static final long KEY_GAP_MS = 8;
    static final String CONNECTING = "Connecting to ", RECONNECTING = "Reconnecting to ";
    static final String PAIR_NEEDS_HELPER = "Pairing in Classic needs Shizuku or Root: it makes the Pod visible to nearby devices.",
            PROFILE_OFF = "Classic Bluetooth is off on this Pod. Turn it on in Bluetooth Input settings.",
            LOCKED_PAD = "Unlock the Pod, then try again.",
            START_FAILED = "The Classic mouse couldn't start. Try again.",
            STOPPED = "The Classic mouse stopped. Connect again.",
            BUSY = "Another mouse session is releasing; try connecting again";
    private static final int OK = 0, NO_PROFILE = 2, FAILED = 3, NOT_PAIRED = 5, BLUETOOTH_OFF = 6, LOCKED = 7, NO_HELPER = -1;

    private final Context context;
    private final Sink sink;
    private final PrivilegeBridge bridge;
    private final IBinder owner = new Binder();
    private final HandlerThread thread = new HandlerThread("ClassicInput"), sender = new HandlerThread("ClassicReports");
    private final Handler handler, reports;
    /** The profile's callbacks: never the handler, which waits for the registration answer. */
    private final ExecutorService callbacks = Executors.newSingleThreadExecutor(r -> new Thread(r, "ClassicInputCb"));
    private final AtomicReference<CountDownLatch> registering = new AtomicReference<>(), unregistering = new AtomicReference<>();
    private final AtomicBoolean registeredAnswer = new AtomicBoolean();
    private final AtomicInteger typing = new AtomicInteger();
    private final Object keyToken = new Object();

    // Written on the handler; read by the input and report threads (volatile).
    private volatile long epoch;
    private volatile int op = STOP;
    private volatile String address;
    private volatile boolean ready;
    private volatile BluetoothHidDevice hid;
    private volatile BluetoothDevice connected;
    // Handler thread only.
    private BluetoothAdapter adapter;
    private boolean registered, discoverable, closed;
    private String pairingPeer;
    private long deadline;
    private long nextKeyAt;  // Report thread only
    private final Runnable timeout = this::timeout, retry = this::retryConnect;

    ClassicInputLink(Context context, Sink sink, PrivilegeBridge bridge) {
        this.context = context;
        this.sink = sink;
        this.bridge = bridge;
        thread.start();
        sender.start();
        handler = new Handler(thread.getLooper());
        reports = new Handler(sender.getLooper());
    }

    /** Connect or Pair for this epoch (the transport's worker). Earlier ones end. */
    void start(long requestEpoch, int operation, String bonded) {
        epoch = requestEpoch; op = operation; address = bonded; ready = false;
        clearKeys();
        handler.post(() -> run(requestEpoch, operation, bonded));
    }

    /**
     * Stop (the transport's worker): true when this had a Classic session, which it ends; the transport then publishes
     * nothing itself.
     */
    boolean stop(long requestEpoch, BluetoothMouseTransport.State terminal, String reason) {
        boolean had = op != STOP;
        epoch = requestEpoch; op = STOP; address = null; ready = false;
        clearKeys();
        if (!had) { handler.post(this::endSession); return false; }
        handler.post(() -> {
            endSession();
            sink.publish(requestEpoch, terminal, reason, null, false, 0);
        });
        return true;
    }

    /** Bluetooth LE takes over: the session ends without a state of its own (the next request publishes). */
    void abandon() {
        op = STOP; ready = false; address = null;
        clearKeys();
        handler.post(this::endSession);
    }

    boolean active() { return op != STOP; }
    boolean pairing() { return op == PAIR; }

    void close() {
        op = STOP; ready = false;
        clearKeys();
        handler.post(() -> { endSession(); closed = true; callbacks.shutdownNow(); thread.quitSafely(); sender.quitSafely(); });
    }

    // ---- Input (any thread) ----

    boolean inputCurrent(long expected) { return ready && op == CONNECT && epoch == expected; }

    /** One mouse report: buttons, movement and wheel as in BluetoothMouseReportQueue. True means queued to send. */
    boolean send(long expected, int buttons, int dx, int dy, int wheel) {
        if (!inputCurrent(expected) || !BluetoothMouseReportQueue.validReport(buttons, dx, dy, wheel)) return false;
        byte[] report = mouse(buttons, dx, dy, wheel);
        return reports.post(() -> deliver(expected, ClassicMouseHost.MOUSE, report));
    }

    /** One key tap: press, then release KEY_GAP_MS later. kind as in BluetoothMouseReportQueue (KEYBOARD, CONSUMER). */
    boolean sendKey(long expected, int kind, int usage) {
        if (!inputCurrent(expected) || !BluetoothMouseReportQueue.validKey(kind, usage)) return false;
        queueKey(expected, kind, usage);
        return true;
    }

    /** Typed text (BluetoothTyping strokes), one key at a time. */
    boolean type(long expected, int[] strokes) {
        if (!inputCurrent(expected) || strokes == null) return false;
        for (int stroke : strokes) if (!BluetoothTyping.valid(stroke)) return false;
        for (int stroke : strokes) queueKey(expected, BluetoothMouseReportQueue.KEYBOARD, stroke);
        return true;
    }

    boolean typingIdle(long expected) { return inputCurrent(expected) && typing.get() == 0; }

    /** Everything up: buttons, keys and media keys, and nothing typed is still waiting. */
    boolean release(long expected) {
        if (!inputCurrent(expected)) return false;
        clearKeys();
        reports.post(() -> {
            deliver(expected, ClassicMouseHost.MOUSE, mouse(0, 0, 0, 0));
            deliver(expected, ClassicMouseHost.KEYBOARD, key(BluetoothMouseReportQueue.KEYBOARD, 0));
            deliver(expected, ClassicMouseHost.MEDIA, key(BluetoothMouseReportQueue.CONSUMER, 0));
        });
        return true;
    }

    static byte[] mouse(int buttons, int dx, int dy, int wheel) {
        return new byte[] {(byte) buttons, (byte) dx, (byte) dy, (byte) wheel};
    }

    /** A key report as BluetoothMouseReportQueue.Packet builds it (usage 0: all up). */
    static byte[] key(int kind, int usage) {
        if (kind == BluetoothMouseReportQueue.CONSUMER) return new byte[] {(byte) usage, (byte) (usage >> 8)};
        byte[] report = new byte[BluetoothMouseAttributes.KEYBOARD_REPORT_SIZE];
        report[0] = (byte) (usage >> 8);  // Modifiers (Shift while typing), reserved, then the first key slot
        report[2] = (byte) usage;
        return report;
    }

    static int reportId(int kind) {
        return kind == BluetoothMouseReportQueue.CONSUMER ? ClassicMouseHost.MEDIA : ClassicMouseHost.KEYBOARD;
    }

    private void clearKeys() {
        reports.removeCallbacksAndMessages(keyToken);
        typing.set(0);
    }

    private void queueKey(long expected, int kind, int usage) {
        typing.addAndGet(2);
        reports.post(() -> {
            long now = SystemClock.uptimeMillis();
            long at = Math.max(now, nextKeyAt);
            nextKeyAt = at + 2 * KEY_GAP_MS;
            int id = reportId(kind);
            reports.postAtTime(() -> keyReport(expected, id, key(kind, usage)), keyToken, at);
            reports.postAtTime(() -> keyReport(expected, id, key(kind, 0)), keyToken, at + KEY_GAP_MS);
        });
    }

    private void keyReport(long expected, int id, byte[] report) {
        if (typing.get() > 0) typing.decrementAndGet();
        deliver(expected, id, report);
    }

    /** Report thread: one report to the connected device, if this is still the connection it was meant for. */
    private void deliver(long expected, int id, byte[] report) {
        BluetoothHidDevice h = hid;
        BluetoothDevice device = connected;
        if (!inputCurrent(expected) || h == null || device == null) return;
        try { h.sendReport(device, id, report); } catch (RuntimeException unavailable) { /* The next one may go */ }
    }

    // ---- Pairing (the transport's receiver and worker) ----

    /** A bond changed while Classic Pair may be running (main thread). */
    void bondChanged(String device, int bond, int previous) {
        long expected = epoch;
        handler.post(() -> {
            if (op != PAIR || epoch != expected || !sink.current(expected) || device == null) return;
            if (bond == BluetoothDevice.BOND_BONDING) {
                pairingPeer = device;
                sink.publish(expected, BluetoothMouseTransport.State.PAIRING, "Pairing", device, true, deadline);
            } else if (bond == BluetoothDevice.BOND_BONDED && previous == BluetoothDevice.BOND_BONDING
                    && (pairingPeer == null || pairingPeer.equals(device))) {
                sink.pairingBonded(expected, device);
            } else if (bond == BluetoothDevice.BOND_NONE && device.equals(pairingPeer)) {
                pairingPeer = null;
                sink.publish(expected, BluetoothMouseTransport.State.PAIRING, "Ready to pair", null, true, deadline);
            }
        });
    }

    /** The Pod's pairing prompt may answer this device: it is the one pairing in this Pair window, now. */
    boolean pairingPeer(long expected, String device, long until) {
        String peer = pairingPeer;
        long now = SystemClock.elapsedRealtime();
        if (op != PAIR || epoch != expected || device == null || !device.equals(peer) || now >= until || now >= deadline)
            return false;
        try {
            BluetoothAdapter a = adapter();
            return a != null && a.getRemoteDevice(device).getBondState() == BluetoothDevice.BOND_BONDING;
        } catch (RuntimeException unavailable) { return false; }
    }

    // ---- Handler thread ----

    private void run(long expected, int operation, String bonded) {
        if (closed || epoch != expected || !sink.current(expected)) return;
        handler.removeCallbacks(timeout);
        handler.removeCallbacks(retry);
        if (!sink.claim(this)) {
            op = STOP;
            sink.publish(expected, BluetoothMouseTransport.State.ERROR, BUSY, null, false, 0);
            return;
        }
        boolean pair = operation == PAIR;
        sink.publish(expected, BluetoothMouseTransport.State.STARTING,
                pair ? "Preparing pairing" : "Preparing the Classic mouse", pair ? null : bonded, pair, 0);
        int result = ensureRegistered();
        if (epoch != expected || !sink.current(expected)) return;  // A newer request took over; it ends this one
        if (result != OK) { failed(expected, result); return; }
        if (pair) {
            BluetoothDevice current = connected;
            if (current != null) disconnect(current);  // Pairing a new device: the connected one lets go
            int shown = bridge.classicInputDiscoverable(owner, true);
            if (epoch != expected || !sink.current(expected)) return;
            if (shown != OK) { failed(expected, shown < 0 ? NO_HELPER : shown); return; }
            discoverable = true;
            pairingPeer = null;
            deadline = SystemClock.elapsedRealtime() + ClassicMouseHost.PAIR_MS;
            sink.publish(expected, BluetoothMouseTransport.State.PAIRING, "Ready to pair", null, true, deadline);
            handler.postDelayed(timeout, ClassicMouseHost.PAIR_MS);
            return;
        }
        if (discoverable) { bridge.classicInputDiscoverable(owner, false); discoverable = false; }
        BluetoothDevice device;
        try { device = adapter.getRemoteDevice(bonded); } catch (RuntimeException invalid) { failed(expected, NOT_PAIRED); return; }
        if (device.getBondState() != BluetoothDevice.BOND_BONDED) { failed(expected, NOT_PAIRED); return; }
        BluetoothDevice current = connected;
        if (current != null && !current.equals(device)) { disconnect(current); connected = null; }
        if (connected == null && hid.getConnectionState(device) == BluetoothProfile.STATE_CONNECTED) connected = device;
        if (device.equals(connected)) { connectedNow(expected, device); return; }
        boolean asked = hid.connect(device);
        ClassicMouseHost.trace("connect", asked ? 1 : 0);
        deadline = SystemClock.elapsedRealtime() + CONNECT_MS;
        sink.publish(expected, BluetoothMouseTransport.State.ADVERTISING, CONNECTING + name(bonded), bonded, false, deadline);
        handler.postDelayed(timeout, CONNECT_MS);
        handler.postDelayed(retry, RETRY_MS);
    }

    private int ensureRegistered() {
        if (registered && hid != null) return OK;
        BluetoothAdapter a = adapter();
        if (a == null) return FAILED;
        if (!a.isEnabled()) return BLUETOOTH_OFF;
        adapter = a;
        BluetoothHidDevice proxy = proxy(a);
        if (proxy == null) return NO_PROFILE;  // The profile isn't running: Classic is off on this Pod
        hid = proxy;
        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings("Bluetooth Input",
                "Mouse and keyboard", "INAIR OS Toolkit", BluetoothHidDevice.SUBCLASS1_COMBO,
                BluetoothMouseAttributes.reportMap(true));
        for (int attempt = 0; ; attempt++) {
            CountDownLatch answer = new CountDownLatch(1);
            registering.set(answer);
            registeredAnswer.set(false);
            try {
                if (!proxy.registerApp(sdp, null, null, callbacks, callback)) {
                    registering.set(null);
                    // Android may still hold Toolkit's own registration from a Toolkit process that ended before the
                    // answer (it watches the process only after answering): Toolkit's UID can let it go, then try again.
                    if (attempt == 0) { ClassicMouseHost.trace("register-held", 0); letGo(proxy); continue; }
                    ClassicMouseHost.trace("register-refused", 0); releaseProfile(); return FAILED;
                }
                if (!answer.await(4, TimeUnit.SECONDS) || !registeredAnswer.get()) {
                    ClassicMouseHost.trace("register-unanswered", 0);
                    registered = true;  // Asked to let go anyway: a late registration would otherwise block the next one
                    releaseProfile();
                    return FAILED;
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt(); releaseProfile(); return FAILED;
            } catch (RuntimeException unavailable) {
                ClassicMouseHost.trace("register-failed", 0); releaseProfile(); return FAILED;
            } finally { registering.set(null); }
            registered = true;
            ClassicMouseHost.trace("registered", attempt);
            return OK;
        }
    }

    /**
     * Unregisters and waits (at most 2 s) for the stack's own "unregistered": Android forgets the app at once, but the
     * stack lets it go a moment later, and a registration before then loses its answer.
     */
    private void letGo(BluetoothHidDevice proxy) {
        CountDownLatch gone = new CountDownLatch(1);
        unregistering.set(gone);
        boolean asked = false;
        try { asked = proxy.unregisterApp(); } catch (RuntimeException ignored) { }
        ClassicMouseHost.trace("unregister", asked ? 0 : 1);
        try {
            if (asked && !gone.await(2, TimeUnit.SECONDS)) ClassicMouseHost.trace("unregister-unanswered", 0);
        } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        unregistering.set(null);
    }

    private BluetoothHidDevice proxy(BluetoothAdapter a) {
        CountDownLatch ready = new CountDownLatch(1);
        AtomicReference<BluetoothProfile> got = new AtomicReference<>();
        BluetoothProfile.ServiceListener listener = new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int which, BluetoothProfile given) { got.set(given); ready.countDown(); }
            @Override public void onServiceDisconnected(int which) {
                handler.post(() -> {
                    if (hid == null) return;
                    ClassicMouseHost.trace("profile-lost", 0);
                    lost(STOPPED);
                });
            }
        };
        try {
            if (!a.getProfileProxy(context, listener, BluetoothProfile.HID_DEVICE)) return null;
            if (!ready.await(3, TimeUnit.SECONDS)) {
                BluetoothProfile late = got.get();
                if (late != null) a.closeProfileProxy(BluetoothProfile.HID_DEVICE, late);
                return null;
            }
            return got.get() instanceof BluetoothHidDevice device ? device : null;
        } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return null; }
        catch (RuntimeException unavailable) { return null; }
    }

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @Override public void onAppStatusChanged(BluetoothDevice plugged, boolean isRegistered) {
            CountDownLatch answer = registering.get();
            if (answer != null) { registeredAnswer.set(isRegistered); answer.countDown(); return; }
            CountDownLatch gone = unregistering.get();
            if (!isRegistered && gone != null) { gone.countDown(); return; }
            if (!isRegistered) handler.post(() -> {
                // Android let the mouse go by itself (Bluetooth restarted, or Toolkit left the foreground).
                if (!registered) return;
                registered = false;
                ClassicMouseHost.trace("unregistered-by-android", 0);
                lost(STOPPED);
            });
        }
        @Override public void onConnectionStateChanged(BluetoothDevice device, int state) {
            handler.post(() -> connection(device, state));
        }
        @Override public void onGetReport(BluetoothDevice device, byte type, byte id, int bufferSize) {
            BluetoothHidDevice h = hid;
            if (h == null) return;
            int size = ClassicMouseHost.size(id);
            try {
                if (type == BluetoothHidDevice.REPORT_TYPE_INPUT && size > 0) h.replyReport(device, type, id, new byte[size]);
                else h.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID);
            } catch (RuntimeException ignored) { }
        }
        @Override public void onSetReport(BluetoothDevice device, byte type, byte id, byte[] data) {
            BluetoothHidDevice h = hid;
            if (h != null) try { h.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS); } catch (RuntimeException ignored) { }
        }
        @Override public void onSetProtocol(BluetoothDevice device, byte protocol) { ClassicMouseHost.trace("protocol", protocol); }
        @Override public void onVirtualCableUnplug(BluetoothDevice device) {
            handler.post(() -> {
                String which = address(device);
                ClassicMouseHost.trace("unplugged", 0);
                long expected = epoch;
                if (op == CONNECT && which != null && which.equals(address) && sink.current(expected))
                    end(expected, BluetoothMouseTransport.State.OFF, name(which) + " removed the Pod. Pair it again.");
            });
        }
    };

    private void connection(BluetoothDevice device, int state) {
        String which = address(device);
        long expected = epoch;
        if (hid == null || which == null || closed) return;
        if (state == BluetoothProfile.STATE_CONNECTED) {
            if (op == CONNECT && which.equals(address) && sink.current(expected)) {
                BluetoothDevice current = connected;
                if (current != null && !current.equals(device)) disconnect(current);
                connected = device;
                connectedNow(expected, device);
            } else if (op == PAIR) {
                connected = device;  // The newly paired device connects by itself; Connect then chooses it
            } else {
                ClassicMouseHost.trace("unasked", 0);
                disconnect(device);  // A device nobody chose gets no mouse
            }
        } else if (state == BluetoothProfile.STATE_DISCONNECTED && device.equals(connected)) {
            connected = null;
            ClassicMouseHost.trace("disconnected", 0);
            if (op != CONNECT || !ready || !which.equals(address) || !sink.current(expected)) return;
            ready = false;
            clearKeys();
            deadline = SystemClock.elapsedRealtime() + RECONNECT_MS;
            sink.publish(expected, BluetoothMouseTransport.State.ADVERTISING, RECONNECTING + name(which), which, false, deadline);
            handler.removeCallbacks(timeout);
            handler.removeCallbacks(retry);
            handler.postDelayed(timeout, RECONNECT_MS);
            handler.postDelayed(retry, 1_000);
        }
    }

    private void connectedNow(long expected, BluetoothDevice device) {
        handler.removeCallbacks(timeout);
        handler.removeCallbacks(retry);
        ready = true;
        ClassicMouseHost.trace("connected", 0);
        sink.publish(expected, BluetoothMouseTransport.State.READY, "Connected", address(device), false, 0);
    }

    /** The chosen device is paged again until it connects (it may be asleep, or its Bluetooth just came on). */
    private void retryConnect() {
        BluetoothHidDevice h = hid;
        String target = address;
        if (closed || h == null || op != CONNECT || ready || target == null || SystemClock.elapsedRealtime() > deadline) return;
        try {
            BluetoothDevice device = adapter.getRemoteDevice(target);
            if (device.getBondState() == BluetoothDevice.BOND_BONDED
                    && h.getConnectionState(device) == BluetoothProfile.STATE_DISCONNECTED) h.connect(device);
        } catch (RuntimeException unavailable) { /* Tried again shortly */ }
        handler.postDelayed(retry, RETRY_MS);
    }

    private void timeout() {
        long expected = epoch;
        if (closed || !sink.current(expected)) return;
        if (op == PAIR) end(expected, BluetoothMouseTransport.State.OFF, "Pairing window ended");
        else if (op == CONNECT && !ready)
            end(expected, BluetoothMouseTransport.State.OFF, BluetoothMouseController.CONNECT_WINDOW_ENDED);
    }

    /** The mouse went away under a running session. */
    private void lost(String reason) {
        long expected = epoch;
        if (op == STOP || !sink.current(expected)) { endSession(); return; }
        end(expected, BluetoothMouseTransport.State.OFF, reason);
    }

    private void failed(long expected, int result) {
        String reason = result == NO_HELPER ? PAIR_NEEDS_HELPER
                : result == NO_PROFILE ? PROFILE_OFF
                : result == BLUETOOTH_OFF ? "Bluetooth is off"
                : result == NOT_PAIRED ? "Receiver must be paired first"
                : result == LOCKED ? LOCKED_PAD : START_FAILED;
        BluetoothMouseTransport.State state = result == NO_HELPER || result == NO_PROFILE || result == BLUETOOTH_OFF
                ? BluetoothMouseTransport.State.UNAVAILABLE : BluetoothMouseTransport.State.ERROR;
        end(expected, state, reason);
    }

    /** This epoch's session ends with a state; the mouse is let go. */
    private void end(long expected, BluetoothMouseTransport.State state, String reason) {
        op = STOP; ready = false; address = null;
        clearKeys();
        endSession();
        sink.publish(expected, state, reason, null, false, 0);
    }

    private void endSession() {
        handler.removeCallbacks(timeout);
        handler.removeCallbacks(retry);
        pairingPeer = null;
        if (discoverable) { bridge.classicInputDiscoverable(owner, false); discoverable = false; }
        BluetoothDevice current = connected;
        if (current != null) disconnect(current);
        connected = null;
        releaseProfile();
        sink.release(this);
    }

    private void releaseProfile() {
        BluetoothHidDevice current = hid;
        hid = null;
        if (current != null) {
            if (registered) letGo(current);  // The next registration waits for the stack to let go

            try { if (adapter != null) adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, current); }
            catch (RuntimeException ignored) { }
        }
        registered = false;
    }

    private void disconnect(BluetoothDevice device) {
        BluetoothHidDevice h = hid;
        try { if (h != null) h.disconnect(device); } catch (RuntimeException ignored) { }
    }

    private BluetoothAdapter adapter() {
        try {
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            return manager == null ? null : manager.getAdapter();
        } catch (RuntimeException unavailable) { return null; }
    }

    /** profileState: the Classic profile runs on this Pod, Bluetooth is on without it, or unknown (Bluetooth off). */
    static final int PROFILE_RUNS = 1, PROFILE_ABSENT = 0, PROFILE_UNKNOWN = -1;

    /**
     * Whether the Classic mouse profile runs, checked from Toolkit's own process: its proxy connects only while the
     * Bluetooth app runs the profile. Blocking for up to 2 s: never on the main thread (the answer comes there).
     */
    static int profileState(Context context) {
        BluetoothAdapter a;
        try {
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            a = manager == null ? null : manager.getAdapter();
            if (a == null || !a.isEnabled()) return PROFILE_UNKNOWN;
        } catch (RuntimeException unavailable) { return PROFILE_UNKNOWN; }
        CountDownLatch ready = new CountDownLatch(1);
        AtomicReference<BluetoothProfile> got = new AtomicReference<>();
        AtomicBoolean done = new AtomicBoolean(), released = new AtomicBoolean();
        BluetoothAdapter adapter = a;
        Runnable release = () -> {  // Closed once, whether the answer came in time or late
            BluetoothProfile proxy = got.get();
            if (proxy != null && released.compareAndSet(false, true))
                try { adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, proxy); } catch (RuntimeException ignored) { }
        };
        BluetoothProfile.ServiceListener listener = new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int which, BluetoothProfile given) {
                got.set(given);
                ready.countDown();
                if (done.get()) release.run();
            }
            @Override public void onServiceDisconnected(int which) { }
        };
        try {
            if (!a.getProfileProxy(context, listener, BluetoothProfile.HID_DEVICE)) return PROFILE_ABSENT;
            return ready.await(2, TimeUnit.SECONDS) ? PROFILE_RUNS : PROFILE_ABSENT;
        } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return PROFILE_UNKNOWN; }
        catch (RuntimeException unavailable) { return PROFILE_UNKNOWN; }
        finally { done.set(true); release.run(); }
    }

    private static String address(BluetoothDevice device) {
        try {
            String value = device == null ? null : device.getAddress();
            return BluetoothPairingEvent.validAddress(value) ? value : null;
        } catch (RuntimeException unavailable) { return null; }
    }

    private String name(String device) {
        try {
            BluetoothAdapter a = adapter();
            String name = a == null || device == null ? null : a.getRemoteDevice(device).getName();
            return name == null || name.trim().isEmpty() ? "the device" : name.trim();
        } catch (RuntimeException unavailable) { return "the device"; }
    }
}
