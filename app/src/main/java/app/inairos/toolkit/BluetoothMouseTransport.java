package app.inairos.toolkit;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Ordinary app-owned BLE HOGP mouse. All Bluetooth IPC runs on one worker.
 * The approved motion-tail diagnostic supplies the report map, protected attribute
 * protocol, full read-tail correction, and fresh CCC + LE PHY readiness gates.
 * A platform notification callback is not proof the receiver consumed the report.
 * No classic HID, shell service, automatic pairing acceptance, or input replay.
 */
public final class BluetoothMouseTransport implements AutoCloseable {
    public enum State { OFF, STARTING, ADVERTISING, PAIRING, CONNECTED, READY,
        STOPPING, NEEDS_PERMISSION, UNAVAILABLE, ERROR }
    public static final class Host {
        public final String address, name;
        private Host(String address, String name) { this.address = address; this.name = cleanName(name); }
        public String displayName() { return name.isEmpty() ? "Paired receiver" : name; }
    }
    public static final class Snapshot {
        public final long epoch;
        public final State state;
        public final String reason;
        public final Host host;
        public final boolean ready, pairing;
        public final boolean earlyDisconnectRetryAllowed;
        /** The one recovery Connect is a refresh: the host's input setup stalled and its link was kept. */
        public final boolean refresh;
        private final long earlyDisconnectElapsed;
        /** Presentation only; when pairing or waiting for the device ends (elapsedRealtime), or zero. */
        public final long deadline;
        private Snapshot(long epoch, State state, String reason, Host host, boolean pairing) {
            this(epoch, state, reason, host, pairing, 0);
        }
        private Snapshot(long epoch, State state, String reason, Host host, boolean pairing, long deadline) {
            this(epoch, state, reason, host, pairing, deadline, false, -1, false);
        }
        private Snapshot(long epoch, State state, String reason, Host host, boolean pairing, long deadline,
                boolean earlyDisconnectRetryAllowed, long earlyDisconnectElapsed, boolean refresh) {
            this.epoch = epoch; this.state = state; this.reason = reason; this.host = host;
            this.ready = state == State.READY; this.pairing = pairing;
            this.deadline = deadline;
            this.earlyDisconnectRetryAllowed = earlyDisconnectRetryAllowed;
            this.refresh = earlyDisconnectRetryAllowed && refresh;
            this.earlyDisconnectElapsed = earlyDisconnectRetryAllowed ? earlyDisconnectElapsed : -1;
        }
    }
    public interface Listener {
        void onState(Snapshot snapshot);
        default void onHosts(List<Host> hosts, String reason) { }
        default void onHostRefreshChanged() { }
        default void onBondedHost(Host host) { }
        /** Current native pairing success. The owner may request a fresh connection epoch. */
        default void onPairingBonded(long epoch, Host host) { }
        /**
         * A receiver's pairing request has been pending for STRAY_PAIRING_MS while Toolkit is not in
         * Pair; nothing will answer it, so the owner should decline it (left pending, it kept the Pod's
         * Bluetooth "mid-pairing" and every later pairing request then failed).
         */
        default void onDeclinePairing(String address) { }
        /** The Pod's Bluetooth radio changed state (BluetoothAdapter.STATE_*). */
        default void onRadioState(int state) { }
        /** The connected receiver turned the key reports on or off (see {@link #keysStatus}). */
        default void onKeys(long epoch) { }
    }
    /** {@link #keysStatus}: the connection has no key reports, has them but the receiver hasn't turned them on, or can send keys. */
    public static final int KEYS_NONE = 0, KEYS_NOT_SUBSCRIBED = 1, KEYS_READY = 2;
    private enum Operation { STOP, CONNECT, PAIR, CLOSE }
    private static final long ADVERTISE_MS = 120_000, SETUP_MS = 8_000,
            CONNECT_READY_MS = 30_000, CLEANUP_MS = 750, HOST_REFRESH_ANIMATION_MS = 5_000,
            EARLY_DISCONNECT_MS = 2_000, EARLY_RETRY_ADMISSION_MS = 5_000, CLOSE_LINK_WAIT_MS = 2_000,
            BOND_SETTLE_MS = 5_000, BOND_POLL_MS = 250, REMEMBERED_GRACE_MS = 1_000, JUST_PAIRED_MS = 10_000;
    /**
     * 966 (an Android phone showed Connected on the Pod but got no input). A remembered subscription is used only
     * once the host has made no request for REMEMBERED_QUIET_MS, and never while its own input setup is visibly
     * unfinished (it read the report map but not every input report's reference): Android finishes that setup by
     * subscribing itself. A host that stops partway for SETUP_STALL_MS has not connected, and the Pod says so.
     */
    static final long REMEMBERED_QUIET_MS = 2_000, SETUP_STALL_MS = 5_000;
    static final int SETUP_INPUT_REF = 1, SETUP_KEY_REF = 2, SETUP_MEDIA_REF = 4;
    /**
     * The device Toolkit's own Pair just bonded, and when (elapsedRealtime). Windows drops the link once right
     * after pairing (finishing its driver setup) and comes back within about a second; when that drop reaches the
     * following Connect before it is ready, it counts as an early disconnect (one retry), as a drop just after Ready
     * already does. Written on the worker, read on Bluetooth callback threads.
     */
    /** The host whose last Connect stopped partway (memory only; cleared when it connects fully). */
    private volatile String stalledAddress;
    private volatile String justPairedAddress;
    private volatile long justPairedAt = -1;
    private boolean justPaired(BluetoothDevice device, long now) {
        String address = justPairedAddress; long at = justPairedAt;
        try {
            return address != null && device != null && at >= 0 && now >= at && now - at <= JUST_PAIRED_MS
                    && address.equalsIgnoreCase(device.getAddress());
        } catch (RuntimeException unavailable) { return false; }
    }
    /**
     * A session's mouse services stay registered after it ends ("parked") until the next session's
     * services are all added, or Bluetooth mouse is closed, Bluetooth turns off or permission is lost.
     * A host that is still linked (other Pod apps keep links up) then never sees the HID service vanish;
     * when it did, Windows stopped reconnecting and the Android phone switched "Input device" off.
     */
    private static final boolean KEEP_SERVICES = true;
    /**
     * The kept services of this process. The deck's and the overlay's transports share the Pod's one attribute
     * database, so there is one set: a second one would move the mouse to places its hosts never stored.
     */
    private static final AtomicReference<Session> PARKED = new AtomicReference<>();
    /** Open transports that offer their mouse while idle (see {@link #offerServices}). */
    private static final Set<BluetoothMouseTransport> OFFERING = ConcurrentHashMap.newKeySet();
    /** Every open transport (Bluetooth Input's connection setting changed: each one stops). */
    private static final Set<BluetoothMouseTransport> LIVE = ConcurrentHashMap.newKeySet();
    /**
     * Bluetooth Input's connection changed between Classic and Bluetooth LE: every open session stops, so the next
     * Connect or Pair uses the new one, and the Bluetooth LE mouse is offered again (or no longer).
     */
    static void connectionChanged() {
        for (BluetoothMouseTransport transport : LIVE) {
            transport.stop();
            if (OFFERING.contains(transport)) transport.offerSoon();
            transport.refreshHosts();
        }
    }
    /**
     * A disconnect reported for the connected receiver can belong to another connection of the same device (a refused
     * classic Bluetooth one ended a working PC mouse). When the device still looks connected, the mouse's own
     * connection gets this long to answer before the disconnect is taken as real; no input is sent meanwhile.
     */
    private static final long LINK_CHECK_MS = 600;
    private static final int OFFER_RETRIES = 2;
    private static final long OFFER_RETRY_MS = 2_000, OFFER_WAIT_MS = 100;
    /**
     * How long an advertised mouse waits for the selected host to connect by itself before the Pod asks it to. A phone
     * attaches its mouse input to a connection it made itself; on one the Pod made it waited for a tap in its settings.
     */
    private static final long OUTBOUND_DELAY_MS = 8_000;
    /** A host that has not touched the mouse this long after the Pod connected to it is let go, so it can connect itself. */
    private static final long OUTBOUND_ATTACH_MS = 5_000;
    /**
     * A paired host that is not the selected receiver keeps its connection and gets real answers
     * (never input). Turning it away with cancelConnection made Android drop every later reply to it, so it
     * waited 30 s for one answer and then left the link; chosen during that wait it could not subscribe.
     */
    private static final boolean ANSWER_PAIRED_HOSTS = true;
    /** A pairing request still pending this long while Toolkit is not in Pair is declined. */
    private static final long STRAY_PAIRING_MS = 5_000;
    /**
     * A paired device seen BONDING during Pair is taken as pairing again only if it is still BONDING this
     * much later. A reconnecting Android phone or iOS device re-secures its bond (BONDED -> BONDING -> BONDED in ~15 ms);
     * adopting that blip ended Pair as "Paired" and connected the wrong device (log 2026-11-13 17:47:26).
     * A real pairing waits for confirmation, and its Pod prompt still adopts the device at once.
     */
    private static final long CANDIDATE_BONDING_MS = 1_000;
    /**
     * After pairing completes, Pair waits until the host has been quiet for PAIR_QUIET_MS (at least
     * PAIR_SETTLE_MS, at most PAIR_SETTLE_MAX_MS) before it ends and Connect starts. Windows reads the whole mouse
     * right after bonding; switching while it did lost its request and it waited 30 s (log 2026-11-13 18:14:13).
     */
    private static final boolean PAIR_SETTLE = true;
    private static final long PAIR_SETTLE_MS = 1_500, PAIR_QUIET_MS = 750, PAIR_SETTLE_MAX_MS = 5_000;
    private static final int MAX_HOSTS = 32, MAX_CALLBACKS = 128, MAX_BYSTANDER_PENDING = 8;
    // Activity and overlay controllers may coexist, but the app owns only one radio session.
    private static final AtomicReference<Object> RADIO_OWNER = new AtomicReference<>();
    private static volatile boolean radioQuarantined;
    private static final class Request {
        final long epoch;
        final Operation operation;
        final String address, reason;
        final boolean recoveryAttempt;
        volatile BluetoothMouseTrace trace;
        final State terminalState;
        // Separate reserves keep teardown visible after a noisy setup/callback phase.
        final AtomicInteger lifecycleDiagnosticBudget = new AtomicInteger(80);
        final AtomicInteger terminalDiagnosticBudget = new AtomicInteger(24);
        final AtomicInteger ingressDiagnosticBudget = new AtomicInteger(16);
        final AtomicInteger pairingTraceBudget = new AtomicInteger(40);
        final AtomicInteger pairingBondTraceBudget = new AtomicInteger(8);
        final AtomicIntegerArray lastBondTraceValues = new AtomicIntegerArray(new int[]{-2, -2, -2});
        Request(long epoch, Operation operation, String address, State state, String reason) {
            this(epoch, operation, address, state, reason, false);
        }
        Request(long epoch, Operation operation, String address, State state, String reason, boolean recoveryAttempt) {
            this.epoch = epoch; this.operation = operation; this.address = address;
            this.terminalState = state; this.reason = reason;
            this.recoveryAttempt = recoveryAttempt;
        }
    }

    private final Context context;
    private final Listener listener;
    /** Each bonded receiver's own last input subscription (see RememberedSubscriptions). */
    private final RememberedSubscriptions subscriptions;
    private final byte[] pnpIdentity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("BluetoothMouse");
    private final Handler worker;
    private final Object control = new Object();
    private final AtomicBoolean reconcilePosted = new AtomicBoolean();
    private final AtomicBoolean hostRefreshPosted = new AtomicBoolean();
    private final AtomicBoolean hostRefreshRequested = new AtomicBoolean();
    private volatile long hostRefreshEpoch, hostRefreshAnimationDeadline;
    private final AtomicInteger pairingChecks = new AtomicInteger();
    private volatile Request requested = new Request(0, Operation.STOP, null, State.OFF, "Stopped");
    private volatile Snapshot snapshot = new Snapshot(0, State.OFF, "Stopped", null, false);
    private volatile List<Host> hosts = Collections.emptyList();
    private volatile Session active;
    /** The next session's services include the keyboard and consumer reports (Settings: D-pad and media keys). */
    private volatile boolean keysWanted;
    /** Resolves the identity address of a newly bonded peer on a separate thread. */
    private volatile java.util.function.Function<String, String> identityResolver;
    /** One identity lookup at a time; while one is still running, another counts as unknown. */
    private final java.util.concurrent.atomic.AtomicBoolean identityBusy = new java.util.concurrent.atomic.AtomicBoolean();
    /** Offer attempts left after a failure (worker thread only). */
    private int offerRetries;
    private volatile boolean closed;
    private boolean receiverRegistered;
    /** Changes when Bluetooth turns off. Services registered before that are gone. */
    private final AtomicInteger radioRestarts = new AtomicInteger();
    /** Last known BluetoothAdapter state, or -1 before the first read. */
    private volatile int radioState = -1;
    public int radioState() { return radioState; }
    private void radioChanged(int state) {
        if (radioState == state) return;
        radioState = state;
        main.post(() -> { if (!closed) listener.onRadioState(state); });
    }
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context ignored, Intent intent) {
            if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction())) {
                int radio = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
                radioChanged(radio);
                if (radio != BluetoothAdapter.STATE_ON) {
                    radioRestarts.incrementAndGet();
                    request(Operation.STOP, null, State.UNAVAILABLE, "Bluetooth is off");
                } else {
                    // Bluetooth came back (the Bluetooth button, say): leave "Bluetooth is off".
                    Snapshot current = snapshot;
                    // Also when the off-stop is still waiting for the worker (busy with a takeover, say): it would
                    // otherwise end in "Bluetooth is off" with Bluetooth already on again.
                    // Only that request is replaced: a newer one queued meanwhile (permission loss, say) stays.
                    Request pending = requested;
                    if (current.state == State.UNAVAILABLE && "Bluetooth is off".equals(current.reason)
                            || pending.operation == Operation.STOP && pending.terminalState == State.UNAVAILABLE
                            && "Bluetooth is off".equals(pending.reason))
                        request(Operation.STOP, null, State.OFF, "Bluetooth is on. Choose a device to connect.", null, pending);
                    refreshHosts();
                    if (OFFERING.contains(BluetoothMouseTransport.this)) offerServices();
                }
            } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(intent.getAction())) {
                // A removed bond takes its remembered subscription with it.
                BluetoothDevice removed = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (removed != null && intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                        == BluetoothDevice.BOND_NONE) {
                    try {
                        String address = removed.getAddress();
                        forgetDevice(address);
                        if (intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.ERROR)
                                == BluetoothDevice.BOND_BONDED && removed.getBondState() == BluetoothDevice.BOND_NONE)
                            BluetoothMouseSettings.forgetDeviceMode(context, address);
                    } catch (SecurityException denied) {
                        // Permission can change before the bond broadcast arrives.
                    } catch (RuntimeException unavailable) { /* Best effort. */ }
                }
                Session session = active;
                // Classic Pair: the device that pairs in its window (there is no GATT session to follow it).
                ClassicInputLink classicLink = classic;
                boolean classicPairing = classicMode && classicLink != null && classicLink.pairing();
                BluetoothDevice changed = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (classicPairing && changed != null) try {
                    classicLink.bondChanged(changed.getAddress(),
                            intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR),
                            intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.ERROR));
                } catch (RuntimeException unavailable) { /* Its prompt then can't be matched; Android's still can */ }
                // A known receiver starting to pair while Toolkit is not in Pair gets declined if its
                // request is still pending STRAY_PAIRING_MS later (a bond flicker settles long before).
                BluetoothDevice pairingDevice = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (pairingDevice != null && !classicPairing && (session == null || !session.pairing)
                        && intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                                == BluetoothDevice.BOND_BONDING) {
                    try {
                        String address = pairingDevice.getAddress();
                        if (knownHost(address) || session != null && samePeer(session, pairingDevice))
                            scheduleStrayPairing(address, STRAY_PAIRING_MS);
                    } catch (RuntimeException unavailable) { /* Without an address there is nothing to decline. */ }
                }
                if (session != null) {
                    BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                    int bond = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR);
                    if (samePeer(session, device)) {
                        if (!session.pairing && bond == BluetoothDevice.BOND_BONDING && !session.grant)
                            // A reconnecting receiver can re-secure its bond (BONDED -> BONDING ->
                            // BONDED) before it subscribes; recheck once it settles instead of ending.
                            postCallback(session, () -> bondResecuring(session));
                        else if (!session.pairing && bond != BluetoothDevice.BOND_BONDED)
                            failFromCallback(session, "Receiver bond was lost");
                        else postCallback(session, () -> {
                            if (!current(session)) return;
                            if (session.pairing) pairingDiagnostic(session.epoch, BluetoothPairingDiagnostics.BOND_BROADCAST,
                                    BluetoothPairingDiagnostics.bond(bond, session.awaitingPairingBond));
                            // Preserve a protected native transition even if the live state has advanced.
                            if (session.pairing && bond == BluetoothDevice.BOND_BONDING
                                    && samePeer(session, device)) session.awaitingPairingBond = false;
                            checkBond(session);
                        });
                    } else if (session.pairing && bond == BluetoothDevice.BOND_BONDING && device != null) {
                        String address = device.getAddress();
                        // A device pairing from scratch (no bond before) cannot be a re-securing blip and
                        // is adopted at once, as before. A still-paired one is looked at again after
                        // CANDIDATE_BONDING_MS; a blip is BONDED by then.
                        boolean fresh = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE,
                                BluetoothDevice.ERROR) == BluetoothDevice.BOND_NONE;
                        postCallback(session, () -> {
                            if (fresh || session.unbondedCandidates.contains(address)) adoptBondingCandidate(session, address, true);
                            else worker.postDelayed(() -> candidateBondingCheck(session, address), CANDIDATE_BONDING_MS);
                        });
                    } else if (session.pairing && bond == BluetoothDevice.BOND_NONE && device != null) {
                        String address = device.getAddress();
                        postCallback(session, () -> session.unbondedCandidates.add(address));
                    }
                }
                refreshHosts();
            }
        }
    };

    public BluetoothMouseTransport(Context context, Listener listener) {
        this(context, listener, null);
    }
    /** Identity comes from the bounded public firmware resolver, never a made-up app vendor ID. */
    public BluetoothMouseTransport(Context context, Listener listener, byte[] publicFirmwarePnpId) {
        if (context == null || listener == null) throw new IllegalArgumentException("Context and listener required");
        if (publicFirmwarePnpId != null) {
            new BluetoothMouseAttributes(-1, publicFirmwarePnpId); // Protocol shape/source/BCD validation.
            int vendor = (publicFirmwarePnpId[1] & 255) | ((publicFirmwarePnpId[2] & 255) << 8);
            if (vendor == 65535 || publicFirmwarePnpId[0] == 2 && vendor == 0)
                throw new IllegalArgumentException("PnP vendor unavailable");
        }
        this.pnpIdentity = publicFirmwarePnpId == null ? null : publicFirmwarePnpId.clone();
        Context app = context.getApplicationContext();
        this.context = app == null ? context : app;
        this.listener = listener;
        this.subscriptions = new RememberedSubscriptions(this.context);
        thread.start(); worker = new Handler(thread.getLooper());
        worker.post(this::registerObservers);
        LIVE.add(this);
    }

    /**
     * Bluetooth Input's Classic connection (ClassicInputLink, made on first use) and whether the last Connect or Pair
     * went to it. With the connection setting on Classic (ClassicInputSettings) Connect, Pair and Stop go there and come
     * back as this transport's states; the Bluetooth LE mouse below is neither offered nor kept meanwhile.
     */
    private volatile ClassicInputLink classic;
    private volatile boolean classicMode;
    public boolean classicMode() { return classicMode; }
    private synchronized ClassicInputLink classicLink() {
        if (classic == null) classic = new ClassicInputLink(context, classicSink, PrivilegeBridge.get(context));
        return classic;
    }
    private final ClassicInputLink.Sink classicSink = new ClassicInputLink.Sink() {
        @Override public void publish(long epoch, State state, String reason, String address, boolean pairing, long deadline) {
            if (requested.epoch != epoch || closed) return;
            Host host = classicHost(address);
            Snapshot next = new Snapshot(epoch, state, reason, host, pairing, deadline);
            snapshot = next;
            main.post(() -> { if (!closed && requested.epoch == epoch && snapshot == next) listener.onState(next); });
        }
        @Override public void pairingBonded(long epoch, String address) {
            main.post(() -> {
                if (closed || requested.epoch != epoch) return;
                Host host = classicHost(address);
                if (host != null) listener.onPairingBonded(epoch, host);
            });
        }
        @Override public boolean current(long epoch) { return !closed && requested.epoch == epoch; }
        @Override public boolean claim(Object owner) { return RADIO_OWNER.compareAndSet(null, owner) || RADIO_OWNER.get() == owner; }
        @Override public void release(Object owner) { RADIO_OWNER.compareAndSet(owner, null); }
    };
    private Host classicHost(String address) {
        if (address == null) return null;
        try {
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            return adapter == null ? null : host(adapter.getRemoteDevice(address));
        } catch (RuntimeException unavailable) { return null; }
    }
    /** Classic takes over: the Bluetooth LE mouse's kept services go, and the helper holds no copy of them. */
    private void leaveLowEnergy() {
        synchronized (PARKED) {
            Session kept = PARKED.getAndSet(null);
            if (kept != null) release(kept, "classic");
        }
        disarmStandby();
    }
    public Snapshot snapshot() { return snapshot; }
    boolean isCurrentBondedReceiver(Snapshot state) {
        if (state == null || state != snapshot || !state.ready || state.host == null) return false;
        try {
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            return adapter != null && pairedHost(adapter.getRemoteDevice(state.host.address)) && state == snapshot;
        } catch (RuntimeException unavailable) { return false; }
    }
    /** Cached only. refreshHosts() performs adapter access on the worker. */
    public List<Host> bondedHosts() { return hosts; }
    public long connect(String bondedAddress) {
        return request(Operation.CONNECT, bondedAddress == null ? null : bondedAddress.toUpperCase(Locale.ROOT),
                State.STARTING, "Starting receiver connection");
    }
    /** Debug-only fixed numbers, recorded against the current Pair epoch. Never sends Bluetooth input. */
    void pairingDiagnostic(long epoch, int stage, int value) {
        if (!BuildConfig.DIAGNOSTICS || !BluetoothPairingDiagnostics.valid(stage, value)) return;
        try {
            Request request = requested;
            if (request.epoch != epoch || request.operation != Operation.PAIR || request.trace == null) return;
            int bondStage = BluetoothPairingDiagnostics.bondStageIndex(stage);
            AtomicInteger budget = request.pairingTraceBudget;
            if (bondStage >= 0) {
                if (request.lastBondTraceValues.getAndSet(bondStage, value) == value) return;
                budget = request.pairingBondTraceBudget;
            }
            int remaining = budget.getAndUpdate(left -> left > 0 ? left - 1 : 0);
            if (remaining <= 0) return;
            if (remaining == 1) {
                stage = BluetoothPairingDiagnostics.BUDGET_EXHAUSTED;
                value = bondStage >= 0 ? 1 : 0;
            }
            BluetoothMouseTrace.record(request.trace, "pairing_diagnostic", epoch, stage, value,
                    SystemClock.elapsedRealtime(), false);
        } catch (RuntimeException ignored) { /* A diagnostic failure never changes admission. */ }
    }

    /** Admit one recovery epoch only while this exact, freshly failed snapshot remains current. */
    public long retryEarlyDisconnect(Snapshot expected) {
        if (classicMode) return 0;  // Classic pages a dropped device again by itself
        try {
            if (expected == null || !expected.earlyDisconnectRetryAllowed || !hasPermissions()) return 0;
        } catch (RuntimeException unavailable) { return 0; }
        return request(Operation.CONNECT, null, State.STARTING,
                expected.refresh ? "Refreshing the connection" : "Retrying Bluetooth mouse once", expected);
    }
    public long startPairing() { return request(Operation.PAIR, null, State.STARTING, "Starting pairing"); }
    /** Challenge presentation is admitted against the worker's actual GATT peer, never a UI snapshot alone. */
    void checkPairingPeer(long epoch,String address,long deadline,java.util.function.Consumer<Boolean> result) {
        if(pairingChecks.incrementAndGet()>4){pairingChecks.decrementAndGet();main.post(()->result.accept(false));return;}
        if(!worker.post(()->{
            boolean valid=false;
            try{valid=pairingPeerCurrent(active,epoch,address,deadline);}
            catch(RuntimeException unavailable){/* Fail closed without ending the radio worker. */}
            finally{pairingChecks.decrementAndGet();}
            boolean accepted=valid;main.post(()->result.accept(accepted));
        })){pairingChecks.decrementAndGet();main.post(()->result.accept(false));}
    }
    /** submit only enqueues the typed helper response; no UI/native Bluetooth call runs under control. */
    void dispatchPairingDecision(long epoch,String address,long deadline,Runnable submit,Runnable invalid) {
        if(pairingChecks.incrementAndGet()>4){pairingChecks.decrementAndGet();pairingDiagnostic(epoch,BluetoothPairingDiagnostics.DISPATCH,1);main.post(invalid);return;}
        pairingDiagnostic(epoch,BluetoothPairingDiagnostics.DISPATCH,0);
        if(!worker.post(()->{
            boolean accepted=false;
            pairingDiagnostic(epoch,BluetoothPairingDiagnostics.DISPATCH,3);
            try{
                Session s=active;
                ClassicInputLink link=classic;
                boolean viaClassic=classicMode&&link!=null;
                boolean verified=pairingPeerCurrent(s,epoch,address,deadline);
                pairingDiagnostic(epoch,BluetoothPairingDiagnostics.DISPATCH,verified?4:5);
                synchronized(control){
                    if(verified&&(viaClassic?requested.epoch==epoch&&!closed:current(s)&&s.epoch==epoch)
                            &&SystemClock.elapsedRealtime()<deadline){
                        submit.run();accepted=true;
                        pairingDiagnostic(epoch,BluetoothPairingDiagnostics.DISPATCH,6);
                    } else pairingDiagnostic(epoch,BluetoothPairingDiagnostics.DISPATCH,7);
                }
            }catch(RuntimeException unavailable){pairingDiagnostic(epoch,BluetoothPairingDiagnostics.DISPATCH,8);/* No retry of an uncertain response. */}
            finally{pairingChecks.decrementAndGet();if(!accepted)main.post(invalid);}
        })){pairingChecks.decrementAndGet();pairingDiagnostic(epoch,BluetoothPairingDiagnostics.DISPATCH,2);main.post(invalid);}
    }
    private boolean pairingPeerCurrent(Session s,long epoch,String address,long deadline) {
        ClassicInputLink link=classic;
        // Classic: the device pairing in this Pair window, still bonding (there is no GATT peer).
        if(classicMode&&link!=null)return requested.epoch==epoch&&hasPermissions()&&link.pairingPeer(epoch,address,deadline);
        if(s!=null&&s.pairing&&s.peer==null&&s.epoch==epoch)adoptBondingCandidate(s,address,false);
        if(!current(s)||!s.pairing||s.epoch!=epoch||s.peer==null||address==null
                ||!hasPermissions()||SystemClock.elapsedRealtime()>=deadline
                ||s.advertiseDeadline<=SystemClock.elapsedRealtime()
                ||s.connectionReadyDeadline<=SystemClock.elapsedRealtime())return false;
        try {
            boolean bonding = address.equals(s.peer.getAddress())
                    && s.peer.getBondState() == BluetoothDevice.BOND_BONDING;
            pairingDiagnostic(epoch,BluetoothPairingDiagnostics.PEER_BONDING,bonding?1:0);
            if (bonding) s.awaitingPairingBond = false;
            return bonding;
        }
        catch(SecurityException denied){return false;}
        catch(RuntimeException unavailable){return false;}
    }
    public void stop() { request(Operation.STOP, null, State.OFF, "Stopped"); }
    @Override public void close() { request(Operation.CLOSE, null, State.OFF, "Stopped"); }
    /** Call on permission-result/resume. Send/start also recheck; no hidden permission APIs. */
    public void refreshPermissions() {
        if (!hasPermissions()) {
            request(Operation.STOP, null, State.NEEDS_PERMISSION, "Allow Nearby devices to use Bluetooth");
            return;
        }
        if (snapshot.state == State.NEEDS_PERMISSION) request(Operation.STOP, null, State.OFF, "Choose a device to connect.");
        if (OFFERING.contains(this) && PARKED.get() == null) offerSoon();
    }

    /**
     * The helper's copy of the services while Toolkit is gone. INAIR force-stops Toolkit (when its App Drawer window closes,
     * for one) and an update replaces it; a host still linked then reads the Pod's services within about half a second,
     * finds no input service and forgets the Pod is an input device until it is paired again. The helper survives, so
     * it registers the same services the moment Toolkit's process ends and gives them back when Toolkit adds its own.
     */
    interface Standby {
        /** Toolkit's services are registered: hold a copy if this process ends. Worker thread; never blocks long. */
        void arm(boolean keys, byte[] pnp, String[] addresses, int[] flags);
        /** Toolkit's services were removed and none follow: nothing to hold. */
        void disarm();
        /** Remove the helper's copy before Toolkit adds its own (one set only). Worker thread; blocks briefly. */
        void takeOver();
        /** Takeover starts: an arm already on its way is dropped (called under the transport's standby lock). */
        default void beginTakeOver() { }
    }
    static final int STANDBY_INPUT = 1, STANDBY_KEYBOARD = 2, STANDBY_MEDIA = 4;
    private static volatile Standby standby;
    static void setStandby(Standby value) { standby = value; }
    /** Whether the helper was armed for the services registered now (a subscription change then refreshes it). */
    private static boolean standbyArmed;
    private static final Object STANDBY_LOCK = new Object();
    private static void takeOverStandby() {
        Standby current;
        // Under the lock, so a subscription refresh can't arm in between; the release itself waits outside it.
        synchronized (STANDBY_LOCK) { standbyArmed = false; current = standby; if (current != null) current.beginTakeOver(); }
        if (current != null) try { current.takeOver(); } catch (RuntimeException ignored) { /* Our own services still go in */ }
    }
    private static void disarmStandby() {
        synchronized (STANDBY_LOCK) {
            standbyArmed = false;
            Standby current = standby;
            if (current != null) try { current.disarm(); } catch (RuntimeException ignored) { }
        }
    }
    /** A receiver's subscription changed: the helper's copy answers with the new one if this process ends. */
    private void refreshStandby(Session s) {
        synchronized (STANDBY_LOCK) { if (standbyArmed && s.server != null) armStandby(s); }
    }
    /** Which bonded receivers subscribed to what, so the helper's copy answers their reads as Toolkit would. */
    private void armStandby(Session s) {
        Standby current = standby;
        if (current == null || pnpIdentity == null || s.adapter == null) return;
        if (Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) return;
        try {
            java.util.List<String> addresses = new java.util.ArrayList<>();
            java.util.List<Integer> flags = new java.util.ArrayList<>();
            for (BluetoothDevice device : s.adapter.getBondedDevices()) {
                if (addresses.size() >= 32) break;
                String address = device.getAddress();
                int value = (subscriptions.inputEnabled(address) ? STANDBY_INPUT : 0)
                        | (subscriptions.keyEnabled(address, true) ? STANDBY_KEYBOARD : 0)
                        | (subscriptions.keyEnabled(address, false) ? STANDBY_MEDIA : 0);
                if (value != 0) { addresses.add(address); flags.add(value); }
            }
            int[] values = new int[flags.size()];
            for (int i = 0; i < values.length; i++) values[i] = flags.get(i);
            synchronized (STANDBY_LOCK) {
                current.arm(s.keys, pnpIdentity.clone(), addresses.toArray(new String[0]), values);
                standbyArmed = true;
            }
        } catch (SecurityException | IllegalArgumentException unavailable) { /* No copy is held then */ }
        catch (RuntimeException unavailable) { }
    }

    /**
     * The paired receivers Bluetooth Input lists (name and address), for the app's Device groups card. Empty without
     * the Nearby devices permission or with Bluetooth off.
     */
    static java.util.List<Host> pairedReceivers(Context context) {
        java.util.List<Host> out = new java.util.ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) return out;
        try {
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null || !adapter.isEnabled()) return out;
            boolean classicHosts = ClassicInputSettings.on(context);
            for (BluetoothDevice device : adapter.getBondedDevices()) {
                if (out.size() == MAX_HOSTS) break;
                if (device.getBondState() == BluetoothDevice.BOND_BONDED && receiverCandidate(device, classicHosts))
                    out.add(new Host(device.getAddress(), device.getName()));
            }
            out.sort(Comparator.comparing(Host::displayName).thenComparing(h -> h.address));
        } catch (SecurityException | IllegalArgumentException denied) { out.clear(); }
        catch (RuntimeException unavailable) { out.clear(); }
        return out;
    }
    /** Whether a receiver paired for Bluetooth Input is remembered, so its mouse should be offered while idle. */
    static boolean remembersReceiver(Context context) {
        return new RememberedSubscriptions(context).any();
    }
    /**
     * Keep the mouse services registered from now on while a paired receiver relies on them, starting before any
     * Connect. A PC that reconnects to the Pod after Bluetooth or Toolkit restarted reads the Pod's services again; when
     * the mouse was not among them it removed the mouse and stayed without one until it was paired again.
     */
    public void offerServices() {
        if (closed || requested.operation == Operation.CLOSE) return;
        OFFERING.add(this);
        offerSoon();
    }
    private void offerSoon() {
        if (!closed) worker.post(() -> { offerRetries = OFFER_RETRIES; offer(); });
    }
    /**
     * Register the mouse without a session's other effects: no advertising, no connection, no input and nothing published.
     * The services are then kept exactly as an ended session's are, and answer paired hosts the same way.
     */
    private void offer() {
        Request request = requested;
        if (closed || active != null || PARKED.get() != null || radioQuarantined || pnpIdentity == null
                || ClassicInputSettings.on(context)  // Classic: no Bluetooth LE mouse is offered
                || !OFFERING.contains(this) || request.operation != Operation.STOP
                || request.terminalState != State.OFF || !hasPermissions()) return;
        Session s = new Session(request, true);
        if (!RADIO_OWNER.compareAndSet(null, s)) return;
        active = s;
        try {
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            s.adapter = manager == null ? null : manager.getAdapter();
            // Another transport may have kept its services since the first look.
            if (PARKED.get() != null || s.adapter == null || !s.adapter.isEnabled() || !remembersBonded(s.adapter)
                    || !context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
                offerRetries = 0; finishClose(s); return;
            }
            makeServices(s);
            s.server = openServer(s, manager);
            if (s.server == null) { fail(s, State.OFF, "offer"); return; }
            takeOverStandby(); // The helper's copy goes first, so these take its handles
            addNextService(s);
        } catch (SecurityException denied) {
            offerRetries = 0; fail(s, State.OFF, "offer"); // Offered again once Nearby devices is allowed.
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            fail(s, State.OFF, "offer");
        }
    }
    @androidx.annotation.RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private boolean remembersBonded(BluetoothAdapter adapter) {
        for (BluetoothDevice device : adapter.getBondedDevices())
            if (subscriptions.inputEnabled(device.getAddress())) return true;
        return false;
    }
    /** An offer that did not register the mouse is tried again shortly: Bluetooth may still be starting. */
    private void retryOffer() {
        if (offerRetries <= 0) return;
        offerRetries--;
        worker.postDelayed(this::offer, OFFER_RETRY_MS);
    }

    /** true means bounded local admission only, never remote delivery. */
    public boolean send(long epoch, int buttons, int dx, int dy, int wheel) {
        ClassicInputLink link = classic;
        if (classicMode && link != null) return link.send(epoch, buttons, dx, dy, wheel);
        if (!BluetoothMouseReportQueue.validReport(buttons, dx, dy, wheel)) return false;
        Session s = active;
        if (!inputCurrent(s, epoch)) return false;
        if (!hasPermissions()) {
            request(Operation.STOP, null, State.NEEDS_PERMISSION, "Allow Nearby devices to use Bluetooth");
            return false;
        }
        boolean accepted = s.reports.offer(epoch, buttons, dx, dy, wheel, SystemClock.elapsedRealtime());
        if (!accepted && s.reports.failed()) failFromCallback(s, "Input queue overflow");
        if (accepted) scheduleDrain(s);
        return accepted;
    }
    /**
     * Whether the next Connect or Pair registers the key reports. A running session keeps the layout it was set up
     * with (hosts cache it), so a change applies from the next session.
     */
    public void setKeys(boolean on) { keysWanted = on; }
    public boolean keysWanted() { return keysWanted; }
    /** KEYS_NONE, KEYS_NOT_SUBSCRIBED or KEYS_READY for this ready connection (KEYS_NONE when not ready). */
    public int keysStatus(long epoch) {
        ClassicInputLink link = classic;
        if (classicMode && link != null) return link.inputCurrent(epoch) ? KEYS_READY : KEYS_NONE;
        Session s = active;
        if (!inputCurrent(s, epoch) || !s.keys) return KEYS_NONE;
        return s.attributes.keyboardSubscribed(s.owner) && s.attributes.mediaSubscribed(s.owner) ? KEYS_READY : KEYS_NOT_SUBSCRIBED;
    }
    /** One key tap (press, then release) on the keyboard or consumer report. True means bounded local admission only. */
    public boolean sendKey(long epoch, int kind, int usage) {
        ClassicInputLink link = classic;
        if (classicMode && link != null) return link.sendKey(epoch, kind, usage);
        if (!BluetoothMouseReportQueue.validKey(kind, usage)) return false;
        Session s = active;
        if (!inputCurrent(s, epoch) || !s.keys) return false;
        boolean subscribed = kind == BluetoothMouseReportQueue.KEYBOARD
                ? s.attributes.keyboardSubscribed(s.owner) : s.attributes.mediaSubscribed(s.owner);
        if (!subscribed) return false;
        if (!hasPermissions()) {
            request(Operation.STOP, null, State.NEEDS_PERMISSION, "Allow Nearby devices to use Bluetooth");
            return false;
        }
        boolean accepted = s.reports.offerKey(epoch, kind, usage, SystemClock.elapsedRealtime());
        if (accepted) scheduleDrain(s);
        return accepted;
    }
    /** Remembers the same receiver when Android changes from its pairing address to its identity address. */
    public void setIdentityResolver(java.util.function.Function<String, String> resolver) { identityResolver = resolver; }
    /** A removed device starts with no remembered report map or subscriptions. */
    public void forgetDevice(String address) {
        try { subscriptions.forget(address); } catch (RuntimeException unavailable) { /* Storage is best effort. */ }
    }
    /** The device was paired with a keyboard that can type. */
    public boolean types(String address) { return classicMode || subscriptions.typing(address); }
    /** Text can be typed on this ready connection. */
    public boolean canType(long epoch) {
        ClassicInputLink link = classic;
        if (classicMode && link != null) return link.inputCurrent(epoch);  // A Classic host gets the whole keyboard
        Session s = active;
        if (!inputCurrent(s, epoch)) return false;
        // A legacy receiver can keep a cached report map that did not declare letters.
        int reason = !s.keys ? 1 : !s.attributes.keyboardSubscribed(s.owner) ? 2
                : s.host == null || !types(s.host.address) ? 3 : 0;
        if (reason != s.typingTrace) {
            s.typingTrace = reason;
            traceStage(s, reason == 0 ? "typing-ready" : reason == 1 ? "typing-no-keys"
                    : reason == 2 ? "typing-keyboard-unsubscribed" : "typing-no-letters", reason == 0);
        }
        return reason == 0;
    }
    /** Types {@link BluetoothTyping} strokes. True means bounded local admission only. */
    public boolean type(long epoch, int[] strokes) {
        ClassicInputLink link = classic;
        if (classicMode && link != null) return link.type(epoch, strokes);
        if (!canType(epoch) || !hasPermissions()) return false;
        Session s = active;
        if (!inputCurrent(s, epoch) || !s.reports.offerText(epoch, strokes)) return false;
        scheduleDrain(s);
        return true;
    }
    /** Everything typed before has left the queue (a slow link can't pile up held-key repeats). */
    public boolean typingIdle(long epoch) {
        ClassicInputLink link = classic;
        if (classicMode && link != null) return link.typingIdle(epoch);
        Session s = active;
        return inputCurrent(s, epoch) && s.reports.textIdle(epoch);
    }
    /** Drop queued movement and prioritize neutral after the one known in-flight report. */
    public boolean release(long epoch) {
        ClassicInputLink link = classic;
        if (classicMode && link != null) return link.release(epoch);
        Session s = active;
        if (!inputCurrent(s, epoch)) return false;
        boolean accepted = s.reports.release(epoch, SystemClock.elapsedRealtime());
        if (accepted) scheduleDrain(s);
        return accepted;
    }
    public void refreshHosts() {
        if (closed || requested.operation == Operation.CLOSE) return;
        hostRefreshRequested.set(true);
        if (!hostRefreshPosted.compareAndSet(false, true)) return;
        // Requests before this claim are covered by the upcoming read of the current epoch.
        hostRefreshRequested.set(false);
        long epoch = requested.epoch;
        hostRefreshEpoch = epoch;
        hostRefreshAnimationDeadline = SystemClock.elapsedRealtime() + HOST_REFRESH_ANIMATION_MS;
        notifyHostRefresh();
        if (!worker.post(() -> {
            try {
                if (closed || requested.operation == Operation.CLOSE || epoch != requested.epoch) return;
                List<Host> result = new ArrayList<>();
                String reason = "";
                if (!hasPermissions()) reason = "Allow Nearby devices to view paired receivers";
                else try {
                    BluetoothManager manager = context.getSystemService(BluetoothManager.class);
                    BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
                    if (adapter == null || !adapter.isEnabled()) reason = "Bluetooth is off";
                    else {
                        boolean classicHosts = ClassicInputSettings.on(context);
                        for (BluetoothDevice device : adapter.getBondedDevices()) {
                            if (result.size() == MAX_HOSTS) break;
                            if (device.getBondState() == BluetoothDevice.BOND_BONDED && receiverCandidate(device, classicHosts))
                                result.add(host(device));
                        }
                        result.sort(Comparator.comparing(Host::displayName).thenComparing(h -> h.address));
                    }
                } catch (SecurityException denied) { reason = "Allow Nearby devices to view paired receivers"; }
                catch (RuntimeException unavailable) { reason = "Paired receivers unavailable"; }
                if (epoch != requested.epoch || closed) return;
                hosts = Collections.unmodifiableList(result);
                List<Host> published = hosts; String status = reason;
                main.post(() -> { if (!closed && requested.epoch == epoch) listener.onHosts(published, status); });
            } finally {
                hostRefreshPosted.set(false);
                notifyHostRefresh();
                if (hostRefreshRequested.get()) refreshHosts();
            }
        })) {
            hostRefreshRequested.set(false);
            hostRefreshPosted.set(false);
            notifyHostRefresh();
            main.post(() -> {
                if (!closed && requested.epoch == epoch) listener.onHosts(hosts, "Paired receivers unavailable");
            });
        }
    }

    public boolean refreshingHosts() {
        return hostRefreshPosted.get() && !closed && requested.operation != Operation.CLOSE
                && requested.epoch == hostRefreshEpoch;
    }
    public long hostRefreshAnimationDeadline() {
        return refreshingHosts() ? hostRefreshAnimationDeadline : 0;
    }

    private void notifyHostRefresh() {
        main.post(() -> { if (!closed) listener.onHostRefreshChanged(); });
    }

    /**
     * Receiver filtering: Bluetooth LE hosts, or with {@code classic} Classic ones (a Classic connection needs a device
     * that does Classic Bluetooth). Unknown capabilities and uncategorized classes remain selectable.
     */
    @androidx.annotation.RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    static boolean receiverCandidate(BluetoothDevice device, boolean classic) {
        int link = device.getType();
        if (classic ? link == BluetoothDevice.DEVICE_TYPE_LE : link == BluetoothDevice.DEVICE_TYPE_CLASSIC) return false;
        BluetoothClass type = device.getBluetoothClass();
        if (type == null) return true;
        if (type.getMajorDeviceClass() == BluetoothClass.Device.Major.PERIPHERAL) return false;
        return switch (type.getDeviceClass()) {
            case BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET,
                    BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE,
                    BluetoothClass.Device.AUDIO_VIDEO_MICROPHONE,
                    BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER,
                    BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES,
                    BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO,
                    BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO,
                    BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO -> false;
            default -> true;
        };
    }

    private long request(Operation operation, String address, State state, String reason) {
        return request(operation, address, state, reason, null);
    }
    private long request(Operation operation, String address, State state, String reason, Snapshot expectedRecovery) {
        return request(operation, address, state, reason, expectedRecovery, null);
    }
    /** {@code onlyReplacing}: admitted only while that request is still the current one (0 otherwise). */
    private long request(Operation operation, String address, State state, String reason, Snapshot expectedRecovery,
            Request onlyReplacing) {
        Request next;
        long previousEpoch;
        synchronized (control) {
            if (onlyReplacing != null && requested != onlyReplacing) return 0;
            if (expectedRecovery != null) {
                if (closed || snapshot != expectedRecovery || !expectedRecovery.earlyDisconnectRetryAllowed
                        || expectedRecovery.state != State.OFF || expectedRecovery.pairing || expectedRecovery.host == null
                        || requested.operation != Operation.CONNECT || requested.recoveryAttempt
                        || requested.epoch != expectedRecovery.epoch || requested.epoch == Long.MAX_VALUE
                        || requested.address == null || !requested.address.equals(expectedRecovery.host.address)
                        || active != null || radioQuarantined || RADIO_OWNER.get() != null) return 0;
                long now = SystemClock.elapsedRealtime();
                if (expectedRecovery.earlyDisconnectElapsed < 0 || now < expectedRecovery.earlyDisconnectElapsed
                        || now - expectedRecovery.earlyDisconnectElapsed > EARLY_RETRY_ADMISSION_MS) return 0;
                address = requested.address;
            }
            if (closed || requested.operation == Operation.CLOSE) return requested.epoch;
            if (requested.epoch == Long.MAX_VALUE) operation = Operation.CLOSE;
            long epoch = requested.epoch == Long.MAX_VALUE ? Long.MAX_VALUE : requested.epoch + 1;
            next = new Request(epoch, operation, address, state, reason, expectedRecovery != null);
            next.trace = requested.trace;
            requested = next; // Synchronous admission revocation, before posting worker cleanup.
            Session s = active;
            previousEpoch = s == null ? 0 : s.epoch;
            if (s != null) { s.cancelInput = true; s.reports.cancelPending(); }
            boolean idle = s == null || s.offer;
            snapshot = new Snapshot(epoch, idle ? state : State.STOPPING,
                    idle ? reason : "Releasing receiver", null, operation == Operation.PAIR);
        }
        traceLifecycle(next, "request", state.ordinal(), previousEpoch, false);
        Snapshot changed = snapshot;
        main.post(() -> { if (!closed && requested.epoch == changed.epoch && snapshot == changed) listener.onState(changed); });
        scheduleReconcile();
        return next.epoch;
    }
    private void scheduleReconcile() {
        if (reconcilePosted.compareAndSet(false, true)) worker.post(() -> {
            reconcilePosted.set(false); reconcile();
        });
    }
    private void reconcile() {
        Request request = requested;
        Session previous = active;
        traceLifecycle(request, "reconcile", previous != null && previous.closing ? 1 : 0,
                previous == null ? 0 : previous.epoch, false);
        if (previous != null) {
            if (previous.epoch != request.epoch) beginClose(previous, true);
            return;
        }
        Session before = PARKED.get();
        if (before != null && before.transport() == this && before.radio != radioRestarts.get()) closeParked("restarted");
        ClassicInputLink link = classic;
        if (request.operation == Operation.CLOSE) {
            if (link != null) link.close();  // The Classic mouse is let go
            LIVE.remove(this);
            OFFERING.remove(this);
            closeParked("closed");
            closed = true; unregisterObservers(); thread.quitSafely();
            // The overlay's transport takes over the mouse a closing deck kept.
            for (BluetoothMouseTransport other : OFFERING) other.offerSoon();
            return;
        }
        if (request.operation == Operation.STOP) {
            // A plain Stop keeps the services for linked hosts; Bluetooth off or lost permission does not.
            if (request.terminalState != State.OFF) closeParked("unavailable");
            // A Classic session ends in its link, which publishes this state itself.
            if (link == null || !link.stop(request.epoch, request.terminalState, request.reason))
                publish(request.epoch, request.terminalState, request.reason, null, false);
            offer();
            return;
        }
        if (!hasPermissions()) {
            closeParked("permission");
            publish(request.epoch, State.NEEDS_PERMISSION, "Allow Nearby devices to use Bluetooth", null, false); return;
        }
        if (ClassicInputSettings.on(context)) {
            if (request.operation == Operation.CONNECT
                    && (request.address == null || !BluetoothAdapter.checkBluetoothAddress(request.address))) {
                publish(request.epoch, State.ERROR, "Choose a paired receiver", null, false); return;
            }
            classicMode = true;
            leaveLowEnergy();
            classicLink().start(request.epoch,
                    request.operation == Operation.PAIR ? ClassicInputLink.PAIR : ClassicInputLink.CONNECT, request.address);
            return;
        }
        if (link != null && (link.active() || RADIO_OWNER.get() == link)) {
            // Switched to Bluetooth LE while Classic still held the mouse: it lets go first.
            link.abandon();
            worker.postDelayed(this::scheduleReconcile, 300);
            return;
        }
        classicMode = false;
        if (pnpIdentity == null) {
            publish(request.epoch, State.UNAVAILABLE, "Bluetooth mouse identity unavailable", null, false); return;
        }
        if (request.operation == Operation.CONNECT
                && (request.address == null || !BluetoothAdapter.checkBluetoothAddress(request.address))) {
            publish(request.epoch, State.ERROR, "Choose a paired receiver", null, false); return;
        }
        Session session = new Session(request);
        try {
            if (BuildConfig.DIAGNOSTICS) request.trace = BluetoothMouseTrace.start(context.getFilesDir(),
                    request.epoch, session.pairing, BuildConfig.VERSION_CODE, SystemClock.elapsedRealtime());
        } catch (RuntimeException ignored) { /* Diagnostics do not decide connection admission. */ }
        boolean acquired = RADIO_OWNER.compareAndSet(null, session);
        traceLifecycle(request, "radio_owner", acquired ? 1 : 0, 0, false);
        Object holder = acquired ? null : RADIO_OWNER.get();
        if (!acquired && !radioQuarantined && (holder == null || holder instanceof Session other && other.offer)) {
            // Registering the idle mouse takes a moment and must not turn a Connect away.
            worker.postDelayed(this::scheduleReconcile, OFFER_WAIT_MS);
            return;
        }
        if (!acquired) {
            publish(request.epoch, State.ERROR, radioQuarantined
                    ? "Bluetooth cleanup uncertain; restart Toolkit before reconnecting"
                    : "Another mouse session is releasing; try connecting again", null, false);
            return;
        }
        active = session;
        String preparingReason = request.recoveryAttempt ? request.reason : "Preparing Bluetooth mouse";
        publish(session.epoch, State.STARTING, preparingReason, null, session.pairing);
        try {
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            session.adapter = manager == null ? null : manager.getAdapter();
            if (session.adapter == null || !session.adapter.isEnabled()
                    || !context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
                fail(session, State.UNAVAILABLE, "Bluetooth LE is unavailable"); return;
            }
            if (!session.pairing) {
                BluetoothDevice device = session.adapter.getRemoteDevice(request.address);
                if (device.getBondState() != BluetoothDevice.BOND_BONDED) {
                    fail(session, State.ERROR, "Receiver must be paired first"); return;
                }
                session.selectedDevice = device;
                session.host = host(device);
            }
            session.advertiser = session.adapter.getBluetoothLeAdvertiser();
            if (session.advertiser == null || !session.adapter.isMultipleAdvertisementSupported()) {
                fail(session, State.UNAVAILABLE, "Bluetooth LE advertising is unavailable"); return;
            }
            if (!current(session)) { beginClose(session, false); return; }
            if (reuseServices(session, manager)) {
                publish(session.epoch, State.STARTING, preparingReason, session.host, false);
                startReused(session);
                return;
            }
            makeServices(session);
            traceLifecycle(request, "server_open_begin", 0, 0, false);
            session.server = openServer(session, manager);
            traceLifecycle(request, "server_open_end", session.server == null ? 0 : 1, 0, false);
            if (session.server == null) { fail(session, State.ERROR, "Bluetooth server unavailable"); return; }
            publish(session.epoch, State.STARTING, preparingReason, session.host, session.pairing);
            // Release the kept services first, so this session's identical services take the same
            // attribute handles and the database stays exactly as hosts stored it. Added while the old set
            // was still there, they moved every session and Windows kept the old handles: no cursor.
            synchronized (PARKED) {
                Session kept = PARKED.getAndSet(null);
                if (kept != null) release(kept, "next-session");
            }
            takeOverStandby();
            addNextService(session);
        } catch (NoSuchMethodException | IllegalAccessException unsupported) {
            // The exact factory could not be invoked. No AUTO fallback is safe for this experiment.
            session.openAttempted = false;
            traceLifecycle(request, "le_factory_unavailable", 0, 0, true);
            fail(session, State.UNAVAILABLE, "Explicit LE mouse connection is unavailable on this firmware");
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            traceLifecycle(request, "le_factory_failed", 0, 0, true);
            if (session.openAttempted && session.server == null) session.radioUncertain = true;
            fail(session, State.ERROR, "Explicit LE mouse server could not start");
        } catch (SecurityException denied) {
            traceLifecycle(request, "setup_exception", 1, 0, true);
            if (session.openAttempted && session.server == null) session.radioUncertain = true;
            fail(session, State.NEEDS_PERMISSION, "Allow Nearby devices to use Bluetooth");
        } catch (RuntimeException unavailable) {
            traceLifecycle(request, "setup_exception", 2, 0, true);
            if (session.openAttempted && session.server == null) session.radioUncertain = true;
            fail(session, State.ERROR, "Bluetooth setup failed");
        }
    }

    /**
     * Go on with the kept services when the receiver already relies on them. Adding identical ones makes a connected
     * Windows PC read the whole mouse again: interrupted there, it stayed connected without a cursor and then left.
     * Only for a receiver that reads its own subscription back, as Windows does. A phone reads the mouse again and
     * subscribes when the services are added, and that is how it attaches its mouse input to a connection it has.
     */
    @androidx.annotation.RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private boolean reuseServices(Session s, BluetoothManager manager) {
        if (s.pairing || s.expectedAddress.equals(stalledAddress) || !subscriptions.inputEnabled(s.expectedAddress)
                || !subscriptions.readsBack(s.expectedAddress)) return false;
        synchronized (PARKED) {
            Session kept = PARKED.get();
            if (kept == null || kept.transport() != this || kept.server == null || !kept.leServer || kept.refreshing
                    || kept.keys != s.keys || kept.radio != s.radio || kept.nextService != kept.services.size()
                    // Last time they did not lead to a connection: start over.
                    || kept.reused && kept.readyElapsed < 0 && kept.connectionSeen) return false;
            boolean linked = stillLinked(s.selectedDevice);
            synchronized (kept.router) { // The receiver can't change anything between this check and the handoff
                // A connection this server was not told about, or let go of, can't be used by it.
                if (kept.router.linked(s.expectedAddress) != linked || !kept.router.reusable(s.expectedAddress)) return false;
                PARKED.set(null);
                s.reused = s.leServer = s.openAttempted = true;
                s.reusedLink = linked;
                s.characteristics.putAll(kept.characteristics);
                s.descriptors.putAll(kept.descriptors);
                s.services.addAll(kept.services);
                s.nextService = kept.nextService;
                s.report = kept.report; s.boot = kept.boot; s.keyReport = kept.keyReport; s.mediaReport = kept.mediaReport;
                s.protocolMode = kept.protocolMode; s.controlPoint = kept.controlPoint;
                s.inputCcc = kept.inputCcc; s.bootCcc = kept.bootCcc; s.keyCcc = kept.keyCcc; s.mediaCcc = kept.mediaCcc;
                s.server = kept.server; // The ended session keeps it too, for requests it still has to answer
                s.router = kept.router;
                s.router.use(s);
            }
            // Everything the kept services accepted counts before this session looks at the receiver's subscription.
            drainAnswers(kept);
        }
        traceStage(s, "services-reused", true);
        return true;
    }
    /** The receiver is connected already (Android won't say so again), or the Pod waits for it as usual. */
    @androidx.annotation.RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private void startReused(Session s) {
        if (!s.reusedLink) { advertise(s); return; }
        s.reconnect.connected();
        s.hidAccess = true; // It used the mouse on this connection (see Router.reusable)
        connected(s, s.selectedDevice, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED, -1);
        if (current(s) && !s.connectionSeen) { fail(s, State.ERROR, "Receiver must be paired first"); return; }
        rememberedGrant(s);
    }
    @androidx.annotation.RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private BluetoothGattServer openServer(Session s, BluetoothManager manager)
            throws ReflectiveOperationException {
        // SDK35 names these arguments transport/eattSupport. The Pod API34 probe
        // verified this exact shape; its runtime propagation remains experimental.
        Class<?>[] parameters = {Context.class, BluetoothGattServerCallback.class, int.class, boolean.class};
        Method factory = null;
        for (Executable member : HiddenApiBypass.getDeclaredMethods(BluetoothManager.class)) {
            if (member instanceof Method method && method.getName().equals("openGattServer")
                    && method.getDeclaringClass() == BluetoothManager.class
                    && Modifier.isPublic(method.getModifiers()) && !Modifier.isStatic(method.getModifiers())
                    && method.getReturnType() == BluetoothGattServer.class
                    && Arrays.equals(method.getParameterTypes(), parameters)) {
                if (factory != null) throw new NoSuchMethodException("Ambiguous LE GATT server factory");
                factory = method;
            }
        }
        if (factory == null) {
            if (!s.pairing) throw new NoSuchMethodException("Explicit LE GATT server factory");
            // Pair never asks the Pod to connect, so any server does; Connect then opens its own.
            s.openAttempted = true;
            return manager.openGattServer(context, s.router);
        }
        factory.setAccessible(true);
        traceLifecycle(s.request, "le_factory", BluetoothDevice.TRANSPORT_LE, 0, false);
        s.openAttempted = true;
        s.leServer = true;
        try {
            return (BluetoothGattServer) factory.invoke(manager,
                    context, s.router, BluetoothDevice.TRANSPORT_LE, false);
        } catch (InvocationTargetException unavailable) {
            // Preserve the existing permission result and uncertain-registration
            // cleanup policy. Other target exceptions must stay wrapped because
            // invocation has already occurred, including reflective exceptions.
            if (unavailable.getCause() instanceof SecurityException denied) throw denied;
            throw unavailable;
        }
    }

    private final class Session {
        final Request request;
        final long epoch;
        final boolean pairing;
        /** {@link #radioRestarts} when it opened its server. */
        final int radio = radioRestarts.get();
        /** Only registers the mouse (see offer): no peer, no advertising, nothing published. */
        final boolean offer;
        final String expectedAddress;
        final BluetoothMouseAttributes attributes;
        final BluetoothMouseReportQueue reports = new BluetoothMouseReportQueue();
        final AtomicInteger callbacks = new AtomicInteger();
        final AtomicLong policyRevision = new AtomicLong();
        final AtomicBoolean drainPosted = new AtomicBoolean();
        final AtomicBoolean failurePosted = new AtomicBoolean();
        final AtomicBoolean foreignPosted = new AtomicBoolean();
        final IdentityHashMap<BluetoothGattCharacteristic, BluetoothMouseAttributes.Attribute> characteristics = new IdentityHashMap<>();
        final IdentityHashMap<BluetoothGattDescriptor, BluetoothMouseAttributes.Attribute> descriptors = new IdentityHashMap<>();
        final List<BluetoothGattService> services = new ArrayList<>();
        BluetoothAdapter adapter;
        final BondedReconnect reconnect = new BondedReconnect();
        volatile BluetoothDevice selectedDevice;
        BluetoothLeAdvertiser advertiser;
        BluetoothGattServer server;
        volatile BluetoothDevice peer;
        Host host;
        BluetoothMouseAttributes.Owner owner;
        BluetoothGattCharacteristic report, boot;
        // Exact policy references are safely published for callback-ingress classification.
        volatile BluetoothGattCharacteristic protocolMode, controlPoint;
        volatile BluetoothGattDescriptor inputCcc, bootCcc;
        /** This session's services include the key reports (fixed for the session); their characteristics. */
        final boolean keys;
        /** Last logged reason Voice can or can't type here (canType), -1 before the first. */
        volatile int typingTrace = -1;
        BluetoothGattCharacteristic keyReport, mediaReport;
        volatile BluetoothGattDescriptor keyCcc, mediaCcc;
        volatile boolean cancelInput, revoked, ready, grant, closing;
        volatile long readyElapsed = -1;
        boolean connectionSeen, advertising, advertiseAttempted, phyPending, phyReady, releaseSent;
        boolean interestAccepted, interestAcknowledged;
        // The receiver made a successful protected request in this session (its link was encrypted).
        boolean encryptedAccess, hidAccess, linkBeforeAdvertising;
        // DEBUG counts of mouse reports handed to the stack and confirmed sent (worker thread).
        int reportsSent, reportsDelivered, reportsFailed;
        // Requests the peer made in this session (worker thread), queued answers for paired
        // bystanders, and the DEBUG log budget for those answers.
        int peerRequests;
        // Answers queued for this session's server that must run before that server is released; when
        // the peer last made a request (worker thread); Pair settle state (worker thread).
        final java.util.concurrent.ConcurrentLinkedQueue<PendingAnswer> pendingAnswers = new java.util.concurrent.ConcurrentLinkedQueue<>();
        long lastPeerRequest, pairDoneAt;
        boolean pairFinished;
        // The host's own input setup in this Connect (worker thread): it read the report map, which report
        // references it has read (SETUP_INPUT_REF | SETUP_KEY_REF | SETUP_MEDIA_REF), and the setup-wait trace.
        boolean hostSetup, setupWaitTraced;
        int setupRefs;
        // This host stopped partway in its previous Connect (it must finish its setup this time), and this
        // session's close drops its link so the next Connect starts afresh.
        boolean distrust, dropPeer;
        // One stall check is pending (it re-arms itself until the host has been quiet for SETUP_STALL_MS);
        // this session ends to refresh the host's view of the services (see setupStallCheck).
        boolean stallCheckPosted, refreshing;
        final AtomicInteger bystanderPending = new AtomicInteger();
        final AtomicInteger bystanderLogs = new AtomicInteger(6);
        boolean awaitingPairingBond;
        boolean openAttempted, radioUncertain;
        // Its server was opened for Bluetooth LE only, it took over the kept services (see reuseServices), and the
        // receiver was connected to them.
        boolean leServer, reused, reusedLink;
        // A disconnect was reported for the ready receiver and is being checked (see checkLink): no input meanwhile,
        // and what to do if it was real (worker thread).
        volatile boolean linkDoubt;
        Runnable lostLink;
        // The receiver is still there, and input goes on once the report that was on its way has arrived (worker thread).
        boolean resuming;
        // The Pod is letting go of a connection it made that the host did not use (see releaseOutbound).
        volatile boolean releasingOutbound;
        // The selected host's link is up (CONNECTED seen, DISCONNECTED not yet), and the
        // close is waiting for it to drop before removing the mouse services.
        boolean peerLinked, linkWait;
        // Already-paired receivers that connected during Pair without claiming it, by address
        // (worker thread only), and whether the Pair peer is such a receiver pairing again.
        final java.util.Map<String, BluetoothDevice> pairCandidates = new java.util.HashMap<>();
        // Candidates whose bond was removed during this Pair (worker thread only): their next BONDING is
        // a fresh pairing, never a re-securing blip.
        final java.util.Set<String> unbondedCandidates = new java.util.HashSet<>();
        boolean repairing;
        // While a setup-phase bond flicker settles (worker thread only), 0 when none.
        long bondSettleUntil;
        int nextService;
        final java.util.concurrent.atomic.AtomicInteger diagnosticBudget=new java.util.concurrent.atomic.AtomicInteger(48);
        long phyRevision, setupDeadline, advertiseDeadline, cleanupDeadline, connectionReadyDeadline;
        Session(Request request) { this(request, false); }
        Session(Request request, boolean offer) {
            this.request = request; this.offer = offer;
            epoch = request.epoch; pairing = request.operation == Operation.PAIR;
            expectedAddress = request.address;
            // A cached link can arrive while openGattServer is still setting up services.
            // Establish Pair's one window before publishing any native callback target.
            if (pairing) advertiseDeadline = SystemClock.elapsedRealtime() + ADVERTISE_MS;
            // Pair registers the same layout too, so the host stores the report map it will use.
            keys = keysWanted;
            attributes = new BluetoothMouseAttributes(batteryCapacity(), pnpIdentity, keys);
            // Hosts already linked get a kept mouse's answers from the first request of an offer.
            router = new Router(this);
        }
        BluetoothMouseTransport transport() { return BluetoothMouseTransport.this; }
        /** The callback given to the server; forwards to {@link #callback} until the services are parked. */
        Router router;
        final AdvertiseCallback advertisingCallback = new AdvertiseCallback() {
            @Override public void onStartSuccess(AdvertiseSettings settings) {
                traceLifecycle(request, "advertise_callback", 0, 0, false);
                postCallback(Session.this, () -> {
                    if (!current(Session.this)) return;
                    if (peer != null) {
                        if (linkBeforeAdvertising && !grant) {
                            advertising = true;
                            return;
                        }
                        stopAdvertising(Session.this);
                        if (radioUncertain) fail(Session.this, State.ERROR, "Bluetooth advertising cleanup uncertain");
                        return;
                    }
                    advertising = true;
                    if (!pairing && !request.recoveryAttempt)
                        worker.postDelayed(() -> requestSelectedLink(Session.this, false), OUTBOUND_DELAY_MS);
                    publish(epoch, pairing ? State.PAIRING : State.ADVERTISING,
                            pairing ? "Pair from your receiver within two minutes" : "Waiting for selected receiver",
                            host, pairing);
                });
            }
            @Override public void onStartFailure(int errorCode) {
                traceLifecycle(request, "advertise_failed", errorCode, 0, true);
                failFromCallback(Session.this, "Bluetooth advertising failed");
            }
        };
        final BluetoothGattServerCallback callback = new BluetoothGattServerCallback() {
            @Override public void onServiceAdded(int status, BluetoothGattService service) {
                traceLifecycle(request, "service_callback", status, 0, false);
                postCallback(Session.this, () -> {
                    if (!current(Session.this)) return;
                    traceLifecycle(request, "service_added", status, nextService, false);
                    if (status != BluetoothGatt.GATT_SUCCESS || nextService >= services.size()
                            || services.get(nextService) != service) { fail(Session.this, State.ERROR, "Bluetooth service setup failed"); return; }
                    nextService++; addNextService(Session.this);
                });
            }
            @Override public void onConnectionStateChange(BluetoothDevice device, int status, int state) {
                traceIngress(request, "connection_ingress", status, state);
                try {
                    traceIngress(request, "peer_match", pairing ? 2
                            : device != null && expectedAddress.equals(device.getAddress()) ? 1 : 0, state);
                } catch (RuntimeException ignored) { /* Match metadata cannot change admission. */ }
                if (!admitPeerCallback(Session.this, device, 0, 0, false)) {
                    traceIngress(request, "connection_rejected", status, state);
                    return;
                }
                if (!pairing && selectedDevice != null && selectedDevice.equals(device)) {
                    if (state == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) reconnect.connected();
                    else if (state == BluetoothProfile.STATE_DISCONNECTED && reconnect.failedBeforeLink()) {
                        retrySelectedLink(Session.this);
                        return;
                    }
                }
                long now = SystemClock.elapsedRealtime();
                boolean justAfterReady = ready && readyElapsed >= 0 && now >= readyElapsed
                        && now - readyElapsed <= EARLY_DISCONNECT_MS;
                // Or, before Ready, the device Toolkit's Pair bonded moments ago (see justPairedAddress).
                boolean justAfterPairing = justPaired(device, now);
                long earlyDisconnectElapsed = status == BluetoothGatt.GATT_SUCCESS
                        && state == BluetoothProfile.STATE_DISCONNECTED && !pairing && !request.recoveryAttempt
                        && current(Session.this) && samePeer(Session.this, device)
                        && (justAfterReady || justAfterPairing || releasingOutbound)
                        ? now : -1;
                if (justAfterPairing && earlyDisconnectElapsed >= 0) traceStage(Session.this, "post-pair-drop-retry", true);
                if (state != BluetoothProfile.STATE_CONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                    // Revoke at callback ingress so queued input cannot outrun the disconnect handler.
                    if (state == BluetoothProfile.STATE_DISCONNECTED && inputCurrent(Session.this, epoch)
                            && samePeer(Session.this, device)) {
                        linkDoubt = true; // No input from here, whatever Android answers
                        reports.dropText(); // Nor the rest of a phrase, should the link come back
                        if (stillLinked(device)) {
                            postCallback(Session.this, () -> checkLink(Session.this, device, status, earlyDisconnectElapsed));
                            return;
                        }
                    }
                    if (policyPeer(Session.this, device)) { revoked = true; ready = false; reports.fail(); }
                }
                postCallback(Session.this, () -> connected(Session.this, device, status, state, earlyDisconnectElapsed));
            }
            @Override public void onCharacteristicReadRequest(BluetoothDevice d, int id, int offset, BluetoothGattCharacteristic c) {
                if (!admitPeerCallback(Session.this, d, id, offset, true,
                        () -> answerRequest(Session.this, d, id, offset, true, characteristics.get(c), false, null, true, true))) return;
                postRequest(Session.this, () -> read(Session.this, d, id, offset, characteristics.get(c)),
                        () -> answerLate(Session.this, d, id, offset, true, characteristics.get(c), false, null, true));
            }
            @Override public void onDescriptorReadRequest(BluetoothDevice d, int id, int offset, BluetoothGattDescriptor descriptor) {
                if (!admitPeerCallback(Session.this, d, id, offset, true,
                        () -> answerRequest(Session.this, d, id, offset, true, descriptors.get(descriptor), false, null, true, true))) return;
                postRequest(Session.this, () -> read(Session.this, d, id, offset, descriptors.get(descriptor)),
                        () -> answerLate(Session.this, d, id, offset, true, descriptors.get(descriptor), false, null, true));
            }
            @Override public void onCharacteristicWriteRequest(BluetoothDevice d, int id,
                    BluetoothGattCharacteristic c, boolean prepared, boolean response, int offset, byte[] value) {
                byte[] bounded = value != null && value.length <= 512 ? value.clone() : null;
                if (!admitPeerCallback(Session.this, d, id, offset, response,
                        () -> answerRequest(Session.this, d, id, offset, response, characteristics.get(c), prepared, bounded, false, true))) return;
                long revision = admitPolicy(Session.this, d, c == protocolMode || c == controlPoint,
                        c == protocolMode ? "protocol" : "control", () -> false);
                postRequest(Session.this, () -> write(Session.this, d, id, offset,
                        characteristics.get(c), prepared, response, bounded, revision),
                        () -> answerLate(Session.this, d, id, offset, response, characteristics.get(c), prepared, bounded, false));
            }
            @Override public void onDescriptorWriteRequest(BluetoothDevice d, int id,
                    BluetoothGattDescriptor descriptor, boolean prepared, boolean response, int offset, byte[] value) {
                if (descriptor == inputCcc || descriptor == bootCcc)
                    traceIngress(request, "subscription_ingress", response ? 1 : 0, prepared ? 1 : 0);
                byte[] bounded = value != null && value.length <= 512 ? value.clone() : null;
                if (!admitPeerCallback(Session.this, d, id, offset, response,
                        () -> answerRequest(Session.this, d, id, offset, response, descriptors.get(descriptor), prepared, bounded, false, true))) return;
                boolean input = descriptor == inputCcc;
                long revision = admitPolicy(Session.this, d, input || descriptor == bootCcc,
                        subscriptionKind(input, bounded),
                        () -> subscriptionUnchanged(Session.this, input, prepared, offset, bounded));
                postRequest(Session.this, () -> write(Session.this, d, id, offset,
                        descriptors.get(descriptor), prepared, response, bounded, revision),
                        () -> answerLate(Session.this, d, id, offset, response, descriptors.get(descriptor), prepared, bounded, false));
            }
            @Override public void onExecuteWrite(BluetoothDevice d, int id, boolean execute) {
                if (!admitPeerCallback(Session.this, d, id, 0, true,
                        () -> answerRequest(Session.this, d, id, 0, true, null, false, null, false, true))) return;
                postRequest(Session.this, () -> {
                    if (!current(Session.this)) { answerLate(Session.this, d, id, 0, true, null, false, null, false); return; }
                    if (!samePeer(Session.this, d)) rejectForeign(Session.this, d, id, 0, true);
                    else respond(Session.this, d, id, 0, BluetoothMouseAttributes.REQUEST_NOT_SUPPORTED, new byte[0]);
                }, () -> answerLate(Session.this, d, id, 0, true, null, false, null, false));
            }
            @Override public void onPhyRead(BluetoothDevice d, int tx, int rx, int status) {
                traceIngress(request, "phy_ingress", status, 0);
                if (!admitPeerCallback(Session.this, d, 0, 0, false)) return;
                postCallback(Session.this, () -> phyResult(Session.this, d, tx, rx, status));
            }
            @Override public void onNotificationSent(BluetoothDevice d, int status) {
                if (!admitPeerCallback(Session.this, d, 0, 0, false)) return;
                BluetoothMouseReportQueue.Packet packet = reports.claimCallback();
                if (packet == null || !samePeer(Session.this, d)) {
                    failFromCallback(Session.this, "Bluetooth report completion uncertain"); return;
                }
                postCallback(Session.this, () -> notification(Session.this, packet, status));
            }
        };
    }

    private static boolean diagnostic(Session session) {
        return BuildConfig.DIAGNOSTICS&&session.diagnosticBudget.getAndUpdate(value->value>0?value-1:0)>0;
    }
    /** Pre-admission noise can spend at most16 of the80 ordinary phase slots. */
    private static void traceIngress(Request request, String event, int code, long value) {
        try {
            if (BuildConfig.DIAGNOSTICS
                    && request.ingressDiagnosticBudget.getAndUpdate(remaining -> remaining > 0 ? remaining - 1 : 0) > 0)
                traceLifecycle(request, event, code, value, false);
        } catch (RuntimeException ignored) { /* Diagnostics cannot change callback admission. */ }
    }
    /** Fixed event names and numeric data only. Runs on the caller before any queued work. */
    private static void traceLifecycle(Request request, String event, int code, long value, boolean terminal) {
        try {
            if (!BuildConfig.DIAGNOSTICS) return;
            BluetoothMouseTrace.record(request.trace, event, request.epoch, code, value, SystemClock.elapsedRealtime(), terminal);
            AtomicInteger budget = terminal ? request.terminalDiagnosticBudget : request.lifecycleDiagnosticBudget;
            if (budget.getAndUpdate(remaining -> remaining > 0 ? remaining - 1 : 0) <= 0) return;
            android.util.Log.i("INAIRBtMouse", "event=" + event + " epoch=" + request.epoch
                    + " operation=" + request.operation + " elapsed=" + SystemClock.elapsedRealtime()
                    + " code=" + code + " value=" + value);
        } catch (RuntimeException ignored) { /* Diagnostics cannot change connection outcomes. */ }
    }
    private static void traceStage(Session session,String stage,boolean accepted) {
        try { BluetoothMouseTrace.record(session.request.trace,stage,session.epoch,accepted?1:0,0,SystemClock.elapsedRealtime(),false); }
        catch(RuntimeException ignored) { }
        try{if(diagnostic(session))android.util.Log.i("INAIRBtMouse","stage="+stage+" accepted="+accepted+" pairing="+session.pairing+" epoch="+session.epoch+" elapsed="+SystemClock.elapsedRealtime());}
        catch(RuntimeException ignored){}
    }
    private static void traceConnection(Session session,int status,int state) {
        try {
            BluetoothMouseTrace.record(session.request.trace,"connection",session.epoch,status,state,SystemClock.elapsedRealtime(),false);
            if(diagnostic(session))android.util.Log.i("INAIRBtMouse","stage=connection accepted="
                    +(status==BluetoothGatt.GATT_SUCCESS&&state==BluetoothProfile.STATE_CONNECTED)
                    +" status="+status+" state="+state+" pairing="+session.pairing+" epoch="+session.epoch+" elapsed="+SystemClock.elapsedRealtime());
        } catch(RuntimeException ignored){}
    }
    private void traceSubscription(Session session,BluetoothMouseAttributes.Attribute attribute,
            boolean responseNeeded,boolean prepared,int offset,byte[] value,boolean bonded,
            int status,boolean responded,long revision) {
        try {
            if(!diagnostic(session))return;
            String kind=attribute==BluetoothMouseAttributes.Attribute.INPUT_CCCD?"input"
                    :attribute==BluetoothMouseAttributes.Attribute.BOOT_CCCD?"boot"
                    :attribute==BluetoothMouseAttributes.Attribute.PROTOCOL_MODE?"protocol"
                    :attribute==BluetoothMouseAttributes.Attribute.CONTROL_POINT?"control":"other";
            boolean enable=value!=null&&value.length==2&&value[0]==1&&value[1]==0;
            int protocol=session.attributes.protocolMode(session.owner);
            boolean correct=protocol==1&&attribute==BluetoothMouseAttributes.Attribute.INPUT_CCCD
                    ||protocol==0&&attribute==BluetoothMouseAttributes.Attribute.BOOT_CCCD;
            android.util.Log.i("INAIRBtMouse","write="+kind+" response="+responseNeeded+" prepared="+prepared
                    +" zeroOffset="+(offset==0)+" enable="+enable+" bonded="+bonded
                    +" success="+(status==BluetoothMouseAttributes.SUCCESS)+" responded="+responded
                    +" revision="+(revision==session.policyRevision.get())+" correct="+correct
                    +" subscribed="+session.attributes.subscriptionObserved(session.owner)
                    +" suspended="+session.attributes.suspended(session.owner)+" pairing="+session.pairing
                    +" epoch="+session.epoch+" elapsed="+SystemClock.elapsedRealtime());
        } catch(RuntimeException ignored){}
    }
    private void retrySelectedLink(Session s) {
        if (s.reconnect.scheduleRetry()) {
            worker.postDelayed(() -> requestSelectedLink(s, true), BondedReconnect.RETRY_DELAY_MS);
        }
    }

    private void requestSelectedLink(Session s, boolean retry) {
        if (!current(s) || !s.advertising || s.peer != null || s.selectedDevice == null
                || s.pairing || s.request.recoveryAttempt || s.server == null) return;
        try {
            if (s.request.operation != Operation.CONNECT || s.connectionSeen || s.radioUncertain) return;
            boolean eligible = hasPermissions() && s.selectedDevice.getBondState() == BluetoothDevice.BOND_BONDED;
            if (retry) {
                // Give Windows a chance to reconnect on its own. Never overlap another active or pending link.
                BluetoothManager manager = context.getSystemService(BluetoothManager.class);
                if (!eligible || manager == null || manager.getConnectionState(s.selectedDevice, BluetoothProfile.GATT_SERVER)
                        != BluetoothProfile.STATE_DISCONNECTED || !current(s)) return;
                if (!s.reconnect.retry(true, SystemClock.elapsedRealtime(), s.advertiseDeadline)) return;
            } else if (!s.reconnect.begin(eligible)) return;
            traceLifecycle(s.request,"reconnect_begin",retry ? 1 : 0,s.advertiseDeadline,false);
            boolean accepted = s.server.connect(s.selectedDevice, false);
            if (!accepted) {
                s.reconnect.rejected();
                retrySelectedLink(s);
            }
            traceLifecycle(s.request,"reconnect_return",accepted?1:0,0,false);
        } catch (SecurityException denied) {
            fail(s,State.NEEDS_PERMISSION,"Bluetooth permission unavailable");
        } catch (RuntimeException unavailable) {
            // A native request of uncertain outcome is cancelled with this server on session cleanup.
            traceLifecycle(s.request,"reconnect_return",2,0,false);
        }
    }
    /** Whether Android still has a Bluetooth LE connection to this device, whichever app uses it. */
    private boolean stillLinked(BluetoothDevice device) {
        if (device == null || !hasPermissions()) return false;
        try {
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            return manager != null && manager.getConnectionState(device, BluetoothProfile.GATT_SERVER) == BluetoothProfile.STATE_CONNECTED;
        } catch (SecurityException denied) { return false; }
        catch (RuntimeException unavailable) { return false; }
    }
    /** Ask the mouse's own connection whether it is there. No answer within LINK_CHECK_MS means the receiver left. */
    private void checkLink(Session s, BluetoothDevice device, int status, long earlyDisconnectElapsed) {
        if (!s.linkDoubt || s.lostLink != null) return;
        Runnable lost = () -> {
            s.lostLink = null;
            s.revoked = true; s.ready = false; s.reports.fail();
            connected(s, device, status, BluetoothProfile.STATE_DISCONNECTED, earlyDisconnectElapsed);
        };
        s.lostLink = lost;
        traceLifecycle(s.request, "link_check", 0, 0, false);
        s.router.awaited.incrementAndGet();
        try { s.server.readPhy(device); }
        catch (SecurityException denied) { lost.run(); return; }
        catch (RuntimeException unavailable) { lost.run(); return; }
        worker.postDelayed(() -> { if (active == s && s.lostLink == lost) lost.run(); }, LINK_CHECK_MS);
    }
    /** The receiver is still connected: carry on, with the buttons released. */
    private void linkConfirmed(Session s) {
        s.lostLink = null;
        s.router.linked(s.peer, true);
        traceStage(s, "link-confirmed", true);
        resumeInput(s);
    }
    /** Waits for a report still on its way: a release queued behind it could go stale and end the session. */
    private void resumeInput(Session s) {
        s.resuming = s.reports.flight() != null;
        if (s.resuming) return;
        s.linkDoubt = false;
        if (s.reports.release(s.epoch, SystemClock.elapsedRealtime())) scheduleDrain(s);
    }
    private void connected(Session s, BluetoothDevice device, int status, int state, long earlyDisconnectElapsed) {
        if (active != s) return;
        traceConnection(s,status,state);
        // A new connection while one is being checked: the old one was lost.
        if (s.lostLink != null && samePeer(s, device)) { s.lostLink.run(); return; }
        boolean peerGone = samePeer(s, device) && state == BluetoothProfile.STATE_DISCONNECTED;
        if (peerGone) s.peerLinked = false;
        if (s.closing) {
            if (peerGone) { if (s.linkWait) closeServer(s); else finishClose(s); }
            return;
        }
        if (s.pairing && device != null && state == BluetoothProfile.STATE_DISCONNECTED) forgetCandidate(s, device);
        if (status != BluetoothGatt.GATT_SUCCESS || state != BluetoothProfile.STATE_CONNECTED) {
            // The paired host leaving while Pair settles still reports its pairing.
            if (s.pairing && s.pairDoneAt != 0 && samePeer(s, device)) { finishPairing(s, true); return; }
            if (policyPeer(s, device)) fail(s, State.OFF, "Receiver disconnected", earlyDisconnectElapsed);
            else cancelConnection(s, device);
            return;
        }
        if (!current(s)) { beginClose(s, false); return; }
        try {
            if (s.connectionSeen && samePeer(s, device) && !s.pairing) {
                // A direct interest on an existing ordinary LE link may acknowledge
                // it with one CONNECTED callback. It must preserve the original
                // attribute owner, fresh CCC/PHY policy and subscription deadline.
                if ((s.interestAccepted || s.reconnect.usedOutbound()) && !s.interestAcknowledged && (!s.ready || s.reused)
                        && SystemClock.elapsedRealtime() < s.connectionReadyDeadline && bonded(s)) {
                    s.interestAcknowledged = true;
                    traceLifecycle(s.request, "interest_acknowledged", 0, s.connectionReadyDeadline, false);
                } else fail(s, State.ERROR, "Unexpected receiver connection callback");
                return;
            }
            if (device == null || s.connectionSeen || (!s.pairing && !s.expectedAddress.equals(device.getAddress()))) {
                cancelConnection(s, device); return;
            }
            int bond = device.getBondState();
            if (!s.pairing && bond != BluetoothDevice.BOND_BONDED) {
                cancelConnection(s, device); return;
            }
            if (s.pairing && bond == BluetoothDevice.BOND_BONDED) {
                // An already-paired receiver (a PC that reconnected by itself, say) must not
                // claim Pair or stop its advertising, or a new phone never sees the Pod. It becomes
                // the Pair peer only if it starts pairing again (adoptBondingCandidate).
                s.pairCandidates.put(device.getAddress(), device);
                traceStage(s, "pairing-cached-bond", true);
                return;
            }
            admitPeer(s, device, bond);
        } catch (SecurityException denied) { fail(s, State.NEEDS_PERMISSION, "Bluetooth permission unavailable"); }
        catch (RuntimeException unavailable) { fail(s, State.ERROR, "Receiver unavailable"); }
    }
    /**
     * An already-paired receiver that connected during Pair now pairs again: it becomes the
     * peer. A protected BONDING broadcast is itself the evidence (pairing may already have finished
     * by now); a confirmation check without one needs the receiver to be bonding right now.
     */
    private void adoptBondingCandidate(Session s, String address, boolean bondingBroadcast) {
        if (!current(s) || !s.pairing || s.peer != null || address == null) return;
        BluetoothDevice device = s.pairCandidates.get(address);
        if (device == null) return;
        try {
            if (!bondingBroadcast && device.getBondState() != BluetoothDevice.BOND_BONDING) return;
            s.pairCandidates.remove(address);
            s.repairing = true;
            traceStage(s, "pairing-candidate-bonding", true);
            admitPeer(s, device, BluetoothDevice.BOND_BONDING);
        } catch (SecurityException denied) { fail(s, State.NEEDS_PERMISSION, "Bluetooth permission unavailable"); }
        catch (RuntimeException unavailable) { fail(s, State.ERROR, "Receiver unavailable"); }
    }
    /** A candidate that was BONDING CANDIDATE_BONDING_MS ago is adopted only if it is BONDING still. */
    private void candidateBondingCheck(Session s, String address) {
        if (!current(s) || !s.pairing || s.peer != null || address == null) return;
        BluetoothDevice device = s.pairCandidates.get(address);
        if (device == null) return;
        boolean bonding;
        try { bonding = device.getBondState() == BluetoothDevice.BOND_BONDING; }
        catch (SecurityException denied) { return; }
        catch (RuntimeException unavailable) { return; }
        if (!bonding) { traceStage(s, "pairing-candidate-blip-ignored", false); return; }
        adoptBondingCandidate(s, address, false);
    }
    private static void forgetCandidate(Session s, BluetoothDevice device) {
        try { s.pairCandidates.remove(device.getAddress()); } catch (RuntimeException ignored) { }
    }
    /** The selected or pairing receiver is connected: claim it for this session. Callers handle SecurityException. */
    @androidx.annotation.RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private void admitPeer(Session s, BluetoothDevice device, int bond) {
        s.linkBeforeAdvertising = !s.pairing && s.advertiseDeadline == 0;
        s.connectionSeen = true; s.peer = device; s.host = host(device); s.peerLinked = true;
        s.awaitingPairingBond = s.pairing && bond == BluetoothDevice.BOND_BONDED;
        s.owner = s.attributes.begin(device.getAddress());
        if (s.owner == null) { fail(s, State.ERROR, "Receiver ownership failed"); return; }
        if (!s.linkBeforeAdvertising) stopAdvertising(s);
        if (s.radioUncertain) { fail(s, State.ERROR, "Bluetooth advertising cleanup uncertain"); return; }
        long now = SystemClock.elapsedRealtime();
        traceStage(s, "advertising-initialized", s.advertiseDeadline > 0);
        // A normal bonded peer can reconnect before service setup initializes advertising.
        // Its subscription window starts here; Pair retains its original overall deadline.
        long readyDelay = s.pairing
                ? Math.min(CONNECT_READY_MS, Math.max(1, s.advertiseDeadline - now)) : CONNECT_READY_MS;
        s.connectionReadyDeadline = now + readyDelay;
        traceLifecycle(s.request, "subscription_deadline", 0, s.connectionReadyDeadline, false);
        String waiting = s.linkBeforeAdvertising ? "Waiting for mouse input. Select the Pod in your device’s Bluetooth settings."
                : "Waiting for a fresh secure mouse subscription";
        publish(s.epoch, s.pairing ? State.PAIRING : State.CONNECTED,
                s.pairing ? "Confirm pairing on your devices" : waiting, s.host, s.pairing);
        worker.postDelayed(() -> {
            if (s.pairing && s.pairDoneAt != 0) { finishPairing(s, true); return; }
            if (current(s) && !s.ready) {
                traceStage(s,"subscription-timeout",false);
                if (forgotInput(s)) { traceStage(s, "input-lost", false); fail(s, State.ERROR, INPUT_LOST); return; }
                fail(s, State.ERROR,!s.pairing ? unfinishedMessage(s.host)
                        : s.repairing ? "Pairing timed out. Tap Pair again to replace the old pairing" : "Pairing timed out");
            }
        }, readyDelay);
        if (!s.pairing) {
            // One attempt per selected, bonded Connect epoch, after advertising
            // cleanup. A disappearing native link can turn this into establishment
            // work toward that peer. It is never an input-readiness grant.
            if (!current(s)) { beginClose(s, false); return; }
            if (!hasPermissions() || !bonded(s)) {
                fail(s, State.ERROR, "Receiver authorization lost"); return;
            }
            if (!current(s)) { beginClose(s, false); return; }
            if (!s.reconnect.usedOutbound()) {
                traceLifecycle(s.request, "interest_begin", 0, s.connectionReadyDeadline, false);
                s.interestAccepted = s.server.connect(s.peer, false);
                traceLifecycle(s.request, "interest_return", s.interestAccepted ? 1 : 0, 0, false);
                if (!current(s)) { beginClose(s, false); return; }
                if (!s.interestAccepted) {
                    fail(s, State.ERROR, "Receiver connection interest was rejected"); return;
                }
            }
            if (s.reconnect.usedOutbound()) worker.postDelayed(() -> releaseOutbound(s), OUTBOUND_ATTACH_MS);
            // A host that stopped partway last time must finish its setup (or subscribe) this time.
            String stalled = stalledAddress;
            s.distrust = stalled != null && stalled.equals(device.getAddress());
            if (s.distrust) scheduleStallCheck(s, SETUP_STALL_MS);
            // A receiver that does not subscribe now may rely on a remembered subscription.
            worker.postDelayed(() -> rememberedGrant(s), REMEMBERED_GRACE_MS);
        }
        checkBond(s);
    }
    /**
     * The Pod connected to the host, which then never touched the mouse. Let that connection go once: the retry only
     * advertises, so the host can connect itself and attach its mouse input.
     */
    private void releaseOutbound(Session s) {
        if (!current(s) || s.grant || s.hidAccess || s.request.recoveryAttempt || s.releasingOutbound) return;
        traceStage(s, "outbound-unused", false);
        s.releasingOutbound = true;
        cancelConnection(s, s.peer);
    }
    private void checkBond(Session s) {
        if (!current(s) || s.peer == null) return;
        try {
            int bond = s.peer.getBondState();
            if (s.pairing) pairingDiagnostic(s.epoch, BluetoothPairingDiagnostics.BOND_READ,
                    BluetoothPairingDiagnostics.bond(bond, s.awaitingPairingBond));
            if (s.pairing && bond == BluetoothDevice.BOND_BONDING) s.awaitingPairingBond = false;
            if (s.pairing && bond == BluetoothDevice.BOND_BONDED && !s.awaitingPairingBond) {
                if (PAIR_SETTLE) {
                    // Let the host finish its post-pairing reads before Pair ends (see PAIR_SETTLE).
                    if (s.pairDoneAt != 0) return;
                    traceLifecycle(s.request, "pair_bonded", bond, 0, true);
                    s.pairDoneAt = SystemClock.elapsedRealtime();
                    worker.postDelayed(() -> finishPairing(s, false), PAIR_SETTLE_MS);
                    return;
                }
                traceLifecycle(s.request, "pair_bonded", bond, 0, true);
                Host paired = host(s.peer);
                justPairedAddress = s.peer.getAddress(); justPairedAt = SystemClock.elapsedRealtime();
                rememberPairedTyping(s, justPairedAddress);
                // Notify the current Pair owner before its terminal state cancels that intent.
                main.post(() -> {
                    if (!closed && requested.epoch == s.epoch) listener.onPairingBonded(s.epoch, paired);
                });
                // Pairing is always no-input. A connection request starts a separate epoch.
                fail(s, State.OFF, "Paired. Select the receiver to connect");
                main.post(() -> { if (!closed && requested.epoch == s.epoch) listener.onBondedHost(paired); });
                refreshHosts();
            } else if (!s.pairing && bond != BluetoothDevice.BOND_BONDED) {
                fail(s, State.ERROR, "Receiver bond was lost");
            }
        } catch (SecurityException denied) { fail(s, State.NEEDS_PERMISSION, "Bluetooth permission unavailable"); }
        catch (RuntimeException unavailable) { fail(s, State.ERROR, "Receiver unavailable"); }
    }
    /**
     * End a Pair whose bond completed, once the host has been quiet (or at once: {@code now}), and report the
     * pairing. Revocation by the host leaving does not stop the report: the device did pair.
     */
    private void finishPairing(Session s, boolean now) {
        if (active != s || s.closing || closed || requested.epoch != s.epoch || !s.pairing
                || s.pairDoneAt == 0 || s.pairFinished || s.peer == null) return;
        long t = SystemClock.elapsedRealtime();
        if (!now && t - s.lastPeerRequest < PAIR_QUIET_MS && t - s.pairDoneAt < PAIR_SETTLE_MAX_MS) {
            worker.postDelayed(() -> finishPairing(s, false), PAIR_QUIET_MS);
            return;
        }
        s.pairFinished = true;
        try {
            if (s.peer.getBondState() != BluetoothDevice.BOND_BONDED) { fail(s, State.ERROR, "Pairing did not complete"); return; }
            Host paired = host(s.peer);
            traceStage(s, "pair-settled", true);
            justPairedAddress = s.peer.getAddress(); justPairedAt = t;
            rememberPairedTyping(s, justPairedAddress);
            // Notify the current Pair owner before its terminal state cancels that intent.
            main.post(() -> { if (!closed && requested.epoch == s.epoch) listener.onPairingBonded(s.epoch, paired); });
            fail(s, State.OFF, "Paired. Select the receiver to connect");
            main.post(() -> { if (!closed && requested.epoch == s.epoch) listener.onBondedHost(paired); });
            refreshHosts();
        } catch (SecurityException denied) { fail(s, State.NEEDS_PERMISSION, "Bluetooth permission unavailable"); }
        catch (RuntimeException unavailable) { fail(s, State.ERROR, "Receiver unavailable"); }
    }
    private void read(Session s, BluetoothDevice d, int id, int offset, BluetoothMouseAttributes.Attribute attribute) {
        if (!current(s)) { answerLate(s, d, id, offset, true, attribute, false, null, true); return; }
        if (!samePeer(s, d)) { foreignRequest(s, d, id, offset, true, attribute, false, null, true); return; }
        boolean bonded = bonded(s);
        s.peerRequests++; s.lastPeerRequest = SystemClock.elapsedRealtime();
        traceLifecycle(s.request, "attribute_read", attribute == null ? -1 : attribute.ordinal(), offset, false);
        if (!s.pairing) noteSetupRead(s, attribute);
        if (bonded && attribute == BluetoothMouseAttributes.Attribute.BATTERY_LEVEL)
            s.attributes.updateBattery(batteryCapacity());
        // Return the complete bounded tail. The Bluetooth stack applies its real negotiated MTU.
        BluetoothMouseAttributes.Reply reply = s.attributes.read(s.owner,
                attribute, offset, 512, attribute == null ? BluetoothMouseAttributes.Security.UNKNOWN
                        : BluetoothMouseAttributes.Security.ENCRYPTED_REQUEST, bonded);
        if (bonded && reply.status == BluetoothMouseAttributes.SUCCESS) {
            s.encryptedAccess = true;
            if(!s.hidAccess && attribute!=null && attribute.serviceUuid==BluetoothMouseAttributes.HID_SERVICE){
                s.hidAccess=true;
                if(s.reconnect.needsFreshHidAccess(s.linkBeforeAdvertising))
                    worker.postDelayed(()->rememberedGrant(s),REMEMBERED_QUIET_MS);
            }
        }
        boolean answered = respond(s, d, id, offset, reply.status, reply.value());
        if (answered && offset == 0 && reply.status == BluetoothMouseAttributes.SUCCESS
                && attribute == BluetoothMouseAttributes.Attribute.INPUT_CCCD) subscriptions.rememberReadsBack(d.getAddress());
        if (answered && bonded && s.keys && attribute == BluetoothMouseAttributes.Attribute.REPORT_MAP
                && reply.status == BluetoothMouseAttributes.SUCCESS) subscriptions.rememberTyping(d.getAddress());
    }

    /**
     * Asks the helper for an address's identity on its own thread, one lookup at a time; the answer, or null, runs on
     * the worker. False when no lookup could start (no helper, or one still running).
     */
    private boolean lookUpIdentity(String address, java.util.function.Consumer<String> onWorker) {
        java.util.function.Function<String, String> resolver = identityResolver;
        if (resolver == null || address == null || !identityBusy.compareAndSet(false, true)) return false;
        Thread thread = new Thread(() -> {
            String identity = null;
            try { identity = resolver.apply(address); }
            catch (RuntimeException unavailable) { identity = null; }
            finally { identityBusy.set(false); }
            String found = identity;
            worker.post(() -> onWorker.accept(found));
        }, "BluetoothIdentity");
        thread.setDaemon(true);
        try { thread.start(); }
        catch (RuntimeException | OutOfMemoryError unavailable) { identityBusy.set(false); return false; }
        return true;
    }
    /** Pair always offers a full keyboard. Keep support if Android switches to the peer's verified identity. */
    private void rememberPairedTyping(Session s, String address) {
        if (!s.keys) return;
        long revision = subscriptions.rememberPairedTyping(address);
        long deadline = SystemClock.elapsedRealtime() + PAIR_SETTLE_MAX_MS;
        lookUpIdentity(address, identity -> {
            if (closed || identity == null || identity.equalsIgnoreCase(address)
                    || SystemClock.elapsedRealtime() > deadline) return;
            try {
                if (s.adapter != null && pairedHost(s.adapter.getRemoteDevice(identity)))
                    subscriptions.rememberTypingIdentity(address, identity, revision);
            } catch (RuntimeException unavailable) { /* The receiver can still read the full map itself. */ }
        });
    }

    private long admitPolicy(Session s, BluetoothDevice device, boolean relevant, String kind,
            java.util.function.BooleanSupplier unchanged) {
        if (!current(s) || !relevant || !policyPeer(s, device)) return -1;
        // Android enables its other mouse subscription right after the first. After the grant, a
        // well-formed write that leaves the sent reports unchanged keeps the session and its revision.
        // The volatile grant read comes first, so the owner and protocol it checks are published.
        if (s.grant && unchanged.getAsBoolean()) {
            traceStage(s, "policy-unchanged-" + kind, true);
            return s.policyRevision.get();
        }
        long revision = s.policyRevision.incrementAndGet();
        if (s.grant) {
            traceStage(s, "policy-changed-" + kind, false);
            failFromCallback(s, "Receiver mouse policy changed; reconnect required");
        }
        return revision;
    }
    /** DEBUG label of a subscription write: which descriptor and whether it enables or disables. */
    private static String subscriptionKind(boolean input, byte[] value) {
        boolean wellFormed = value != null && value.length == 2 && value[1] == 0;
        return (input ? "input" : "boot") + (wellFormed && value[0] == 1 ? "-enable"
                : wellFormed && value[0] == 0 ? "-disable" : "-other");
    }
    /**
     * Whether a granted session's subscription write leaves what Toolkit sends unchanged: any
     * well-formed write to the inactive protocol's descriptor, or enabling the active one again.
     * Disabling the active subscription, a malformed or queued write, or an unknown protocol is a change.
     */
    private static boolean subscriptionUnchanged(Session s, boolean input, boolean prepared, int offset, byte[] value) {
        if (prepared || offset != 0 || value == null || value.length != 2 || value[1] != 0
                || value[0] != 0 && value[0] != 1) return false;
        int protocol = s.attributes.protocolMode(s.owner);
        if (protocol != BluetoothMouseAttributes.REPORT_PROTOCOL
                && protocol != BluetoothMouseAttributes.BOOT_PROTOCOL) return false;
        boolean active = input == (protocol == BluetoothMouseAttributes.REPORT_PROTOCOL);
        return !active || value[0] == 1;
    }
    /**
     * A selected receiver's bond showed BONDING before the grant (the Android phone does this as it
     * reconnects). Observed subscriptions are revoked, so the receiver must subscribe again on the
     * re-secured link; the session ends only if the bond does not return to BONDED within BOND_SETTLE_MS.
     * A bond change after the grant still ends the session at once.
     */
    private void bondResecuring(Session s) {
        if (!current(s)) return;
        if (s.grant) { fail(s, State.ERROR, "Receiver bond was lost"); return; }
        s.attributes.securityLost(s.owner);
        traceStage(s, "bond-resecuring", true);
        if (s.bondSettleUntil != 0) return;
        s.bondSettleUntil = SystemClock.elapsedRealtime() + BOND_SETTLE_MS;
        bondSettleCheck(s);
    }
    private void bondSettleCheck(Session s) {
        if (!current(s)) return;
        int bond;
        try { bond = s.peer != null && hasPermissions() ? s.peer.getBondState() : BluetoothDevice.BOND_NONE; }
        catch (SecurityException denied) { bond = BluetoothDevice.BOND_NONE; }
        catch (RuntimeException unavailable) { bond = BluetoothDevice.BOND_NONE; }
        if (bond == BluetoothDevice.BOND_BONDED) {
            s.bondSettleUntil = 0; traceStage(s, "bond-resecured", true); return;
        }
        if (bond != BluetoothDevice.BOND_BONDING || SystemClock.elapsedRealtime() >= s.bondSettleUntil) {
            s.bondSettleUntil = 0;
            // Still bonding after the settle time means the receiver is asking to pair again (it forgot
            // the Pod). Connect cannot answer that; the stray-pairing check declines the request.
            fail(s, State.ERROR, bond == BluetoothDevice.BOND_BONDING
                    ? "This device is asking to pair again. Tap Pair new device, then pair from the device."
                    : "Receiver bond was lost");
            return;
        }
        worker.postDelayed(() -> bondSettleCheck(s), BOND_POLL_MS);
    }
    private boolean policyPeer(Session s, BluetoothDevice device) {
        if (samePeer(s, device)) return true;
        // A selected peer's callbacks may arrive before its queued connection handler runs.
        // It may reserve a revision, but worker-side owner/bond/attribute checks still gate grant.
        if (s.pairing || s.peer != null || device == null) return false;
        try { return s.expectedAddress.equals(device.getAddress()); }
        catch (RuntimeException unavailable) { return false; }
    }
    private void write(Session s, BluetoothDevice d, int id, int offset,
            BluetoothMouseAttributes.Attribute attribute, boolean prepared, boolean responseNeeded,
            byte[] value, long revision) {
        if (!current(s)) { answerLate(s, d, id, offset, responseNeeded, attribute, prepared, value, false); return; }
        if (!samePeer(s, d)) { foreignRequest(s, d, id, offset, responseNeeded, attribute, prepared, value, false); return; }
        s.peerRequests++; s.lastPeerRequest = SystemClock.elapsedRealtime();
        boolean bonded = bonded(s);
        BluetoothMouseAttributes.Reply reply = s.attributes.write(s.owner,
                attribute, offset, value, prepared, attribute == null ? BluetoothMouseAttributes.Security.UNKNOWN
                        : BluetoothMouseAttributes.Security.ENCRYPTED_REQUEST, bonded);
        traceLifecycle(s.request, "attribute_write", attribute == null ? -1 : attribute.ordinal(), reply.status, false);
        boolean responded = !responseNeeded || respond(s, d, id, offset, reply.status, reply.value());
        traceSubscription(s,attribute,responseNeeded,prepared,offset,value,bonded,reply.status,responded,revision);
        if (bonded && reply.status == BluetoothMouseAttributes.SUCCESS) {
            s.encryptedAccess = true;
            // Remember the receiver's own input subscription for its later sessions (also from Pair).
            if (responded && attribute == BluetoothMouseAttributes.Attribute.INPUT_CCCD && wellFormedSubscription(prepared, offset, value)) {
                subscriptions.remember(d.getAddress(), value[0] == 1);
                refreshStandby(s);
            }
            // The key reports' subscriptions too (they never affect the mouse grant or policy).
            if (responded && keyCcc(attribute) && wellFormedSubscription(prepared, offset, value)) {
                subscriptions.rememberKey(d.getAddress(), attribute == BluetoothMouseAttributes.Attribute.KEY_CCCD, value[0] == 1);
                keysChanged(s);
                refreshStandby(s);
            }
        }
        if (s.pairing || !bonded || !responded || reply.status != BluetoothMouseAttributes.SUCCESS
                || prepared || offset != 0 || value == null || value.length != 2 || value[0] != 1 || value[1] != 0
                || revision != s.policyRevision.get() || s.grant || !current(s)) return;
        int protocol = s.attributes.protocolMode(s.owner);
        boolean correctCcc = protocol == 1 && attribute == BluetoothMouseAttributes.Attribute.INPUT_CCCD
                || protocol == 0 && attribute == BluetoothMouseAttributes.Attribute.BOOT_CCCD;
        if (!correctCcc || !s.attributes.subscriptionObserved(s.owner) || s.attributes.suspended(s.owner)) return;
        requestLeProof(s, revision);
    }
    private static boolean keyCcc(BluetoothMouseAttributes.Attribute attribute) {
        return attribute == BluetoothMouseAttributes.Attribute.KEY_CCCD || attribute == BluetoothMouseAttributes.Attribute.MEDIA_CCCD;
    }
    /** Tell the owner the connected receiver's key reports changed (only once input is allowed). */
    private void keysChanged(Session s) {
        if (!s.ready) return;
        long epoch = s.epoch;
        main.post(() -> { if (!closed && requested.epoch == epoch) listener.onKeys(epoch); });
    }
    /**
     * A bonded receiver subscribes to every input report once, when it pairs, and expects the Pod to remember
     * (as 804 does for the mouse report): restore its remembered key subscriptions with the grant.
     */
    private void restoreRememberedKeys(Session s) {
        if (!s.keys || s.peer == null) return;
        String address;
        try { address = s.peer.getAddress(); } catch (RuntimeException unavailable) { return; }
        boolean keyboard = subscriptions.keyEnabled(address, true), media = subscriptions.keyEnabled(address, false);
        if ((keyboard || media) && s.attributes.restoreKeySubscriptions(s.owner, keyboard, media))
            traceStage(s, "keys-remembered", true);
    }
    /** Grant: the subscription is in place; prove the LE link before input is allowed. */
    private void requestLeProof(Session s, long revision) {
        if (s.linkBeforeAdvertising) {
            stopAdvertising(s);
            if (s.radioUncertain) { fail(s, State.ERROR, "Bluetooth advertising cleanup uncertain"); return; }
        }
        restoreRememberedKeys(s);
        s.grant = true; s.phyPending = true; s.phyRevision = revision;
        traceStage(s,"phy-request",true);
        s.setupDeadline = SystemClock.elapsedRealtime() + SETUP_MS;
        s.router.awaited.incrementAndGet();
        try { if (current(s)) s.server.readPhy(s.peer); }
        catch (SecurityException denied) { fail(s, State.NEEDS_PERMISSION, "Bluetooth permission unavailable"); return; }
        catch (RuntimeException unavailable) { fail(s, State.ERROR, "Receiver LE verification unavailable"); return; }
        worker.postDelayed(() -> {
            if (current(s) && s.phyPending) fail(s, State.ERROR, "Receiver LE verification timed out");
        }, SETUP_MS);
    }
    private void phyResult(Session s, BluetoothDevice d, int tx, int rx, int status) {
        if (!current(s)) return;
        if (s.lostLink != null && samePeer(s, d)) {
            if (status == BluetoothGatt.GATT_SUCCESS && tx >= 1 && tx <= 3 && rx >= 1 && rx <= 3) linkConfirmed(s);
            else s.lostLink.run();
            return;
        }
        if (!samePeer(s, d) || !s.phyPending || !s.grant || s.phyRevision != s.policyRevision.get()
                || status != BluetoothGatt.GATT_SUCCESS || tx < 1 || tx > 3 || rx < 1 || rx > 3
                || SystemClock.elapsedRealtime() >= s.setupDeadline || !bonded(s)
                || !s.attributes.subscriptionObserved(s.owner)) {
            fail(s, State.ERROR, "Receiver LE verification failed"); return;
        }
        s.phyPending = false; s.phyReady = true;
        s.reports.activate(s.epoch, s.attributes.protocolMode(s.owner));
        s.readyElapsed = SystemClock.elapsedRealtime();
        s.ready = true;
        if (s.distrust) stalledAddress = null;  // It connected fully this time
        traceStage(s,"ready",true);
        publish(s.epoch, State.READY, "Connected", s.host, false);
    }

    private void scheduleDrain(Session s) {
        if (s.drainPosted.compareAndSet(false, true)) worker.post(() -> {
            s.drainPosted.set(false); drain(s);
        });
    }
    private void drain(Session s) {
        if (active != s || s.server == null || s.peer == null) return;
        if (s.closing) { sendFinalRelease(s); return; }
        if (!inputCurrent(s, s.epoch)) return;
        if (!hasPermissions() || !bonded(s) || !s.attributes.subscriptionObserved(s.owner)
                || s.attributes.suspended(s.owner)) {
            fail(s, State.ERROR, "Receiver authorization lost"); return;
        }
        if (!s.attributes.keyboardSubscribed(s.owner)) s.reports.dropText(); // The receiver stopped taking keys
        BluetoothMouseReportQueue.Packet packet = s.reports.begin(s.epoch, SystemClock.elapsedRealtime());
        if (packet == null) {
            if (s.reports.failed()) fail(s, State.ERROR, "Stale input was cancelled");
            return;
        }
        submit(s, packet, false);
    }
    @SuppressWarnings("deprecation")
    private void submit(Session s, BluetoothMouseReportQueue.Packet packet, boolean finalRelease) {
        if (!maySubmit(s, packet, finalRelease)) return;
        BluetoothGattCharacteristic characteristic = packet.kind == BluetoothMouseReportQueue.KEYBOARD ? s.keyReport
                : packet.kind == BluetoothMouseReportQueue.CONSUMER ? s.mediaReport
                : packet.protocol == 1 ? s.report : s.boot;
        if (characteristic == null) { s.reports.fail(); fail(s, State.ERROR, "Bluetooth key report unavailable"); return; }
        boolean accepted;
        try {
            // Recheck immediately before handoff. An already handed-off report cannot be retracted.
            if (!maySubmit(s, packet, finalRelease)) return;
            s.router.awaited.incrementAndGet();
            if (Build.VERSION.SDK_INT >= 33) accepted = s.server.notifyCharacteristicChanged(
                    s.peer, characteristic, false, packet.payload()) == BluetoothStatusCodes.SUCCESS;
            else {
                characteristic.setValue(packet.payload());
                accepted = s.server.notifyCharacteristicChanged(s.peer, characteristic, false);
            }
        } catch (SecurityException denied) {
            s.reports.fail(); fail(s, State.NEEDS_PERMISSION, "Bluetooth permission unavailable"); return;
        } catch (RuntimeException uncertain) {
            s.reports.fail(); fail(s, State.ERROR, "Bluetooth report outcome uncertain"); return;
        }
        if (!accepted) s.router.answered();
        if (!s.reports.submitted(packet, accepted)) {
            fail(s, State.ERROR, "Bluetooth report was rejected"); return;
        }
        if (accepted) s.reportsSent++;
        worker.postDelayed(() -> {
            if (active == s && s.reports.timedOut(packet, SystemClock.elapsedRealtime()))
                fail(s, State.ERROR, "Bluetooth report completion timed out");
        }, BluetoothMouseReportQueue.ACK_TIMEOUT_MS);
    }
    private boolean maySubmit(Session s, BluetoothMouseReportQueue.Packet packet, boolean finalRelease) {
        if (active != s || s.revoked || !hasPermissions()) { s.reports.fail(); return false; }
        if (!finalRelease && !inputCurrent(s, packet.epoch)) {
            // request publishes its new epoch before cancelInput. Either proves ordinary cancellation.
            // This worker has not called native notify yet: discard only its exact unclaimed packet.
            // Orderly close will recheck authorization and create a fresh neutral, never promote it.
            if (!(s.cancelInput || s.linkDoubt || requested.epoch != s.epoch) || !s.reports.discardBeforeHandoff(packet))
                s.reports.fail();
            return false;
        }
        return true;
    }
    private void notification(Session s, BluetoothMouseReportQueue.Packet packet, int status) {
        if (active != s) return;
        if (status == BluetoothGatt.GATT_SUCCESS) {
            if (++s.reportsDelivered == 1 && BuildConfig.DIAGNOSTICS) {
                try { android.util.Log.i("INAIRBtMouse", "first-report-delivered epoch=" + s.epoch); }
                catch (RuntimeException ignored) { /* Diagnostics cannot change connection outcomes. */ }
            }
        } else s.reportsFailed++;
        if (!s.reports.complete(packet, status == BluetoothGatt.GATT_SUCCESS, SystemClock.elapsedRealtime())) {
            if (s.lostLink != null) { s.lostLink.run(); return; }  // The receiver left
            fail(s, State.ERROR, "Bluetooth report completion failed"); return;
        }
        if (s.closing) {
            if (!s.releaseSent) sendFinalRelease(s);
            else if (s.reports.pendingCount() > 0) continueFinalRelease(s);  // A key's release follows the mouse's
            else finishClose(s);
        } else if (s.resuming) resumeInput(s);
        else drain(s);
    }
    /** After the final neutral mouse report, the queued key releases (only when a key was left down). */
    private void continueFinalRelease(Session s) {
        if (active != s || !s.closing || s.reports.flight() != null) return;
        if (s.revoked || !hasPermissions() || !bonded(s)
                || SystemClock.elapsedRealtime() >= s.cleanupDeadline) { finishClose(s); return; }
        BluetoothMouseReportQueue.Packet packet = s.reports.begin(s.epoch, SystemClock.elapsedRealtime());
        if (packet == null) { finishClose(s); return; }
        submit(s, packet, true);
    }
    private void beginClose(Session s, boolean voluntary) {
        if (active != s || s.closing) return;
        traceLifecycle(s.request, "close_begin", voluntary ? 1 : 0, requested.epoch, true);
        s.closing = true; s.cancelInput = true; s.ready = false;
        s.lostLink = null; // Releasing the buttons shows whether the receiver is still there
        s.reports.cancelPending(); stopAdvertising(s);
        s.cleanupDeadline = SystemClock.elapsedRealtime() + CLEANUP_MS;
        if (!voluntary || s.revoked || !s.grant || !s.phyReady || !hasPermissions()
                || !bonded(s) || !s.attributes.subscriptionObserved(s.owner) || s.reports.failed()) {
            finishClose(s); return;
        }
        worker.postDelayed(() -> {
            if (active != s || !s.closing) return;
            if (s.linkDoubt) s.dropPeer = true; // It never confirmed the release: a button could stay held there
            finishClose(s);
        }, CLEANUP_MS);
        sendFinalRelease(s);
    }
    private void sendFinalRelease(Session s) {
        if (active != s || !s.closing || s.releaseSent || s.reports.flight() != null) return;
        if (s.revoked || !hasPermissions() || !bonded(s)
                || SystemClock.elapsedRealtime() >= s.cleanupDeadline) { finishClose(s); return; }
        if (!s.reports.prepareFinalRelease(SystemClock.elapsedRealtime())) { finishClose(s); return; }
        BluetoothMouseReportQueue.Packet packet = s.reports.begin(s.epoch, SystemClock.elapsedRealtime());
        if (packet == null) { finishClose(s); return; }
        s.releaseSent = true; submit(s, packet, true);
    }
    private void finishClose(Session s) {
        if (active != s || s.linkWait) return;
        traceLifecycle(s.request, "cleanup_begin", s.closing ? 1 : 0, requested.epoch, true);
        if (BuildConfig.DIAGNOSTICS && s.reportsSent > 0) {
            try { android.util.Log.i("INAIRBtMouse", "reports sent=" + s.reportsSent
                    + " delivered=" + s.reportsDelivered + " failed=" + s.reportsFailed + " epoch=" + s.epoch); }
            catch (RuntimeException ignored) { /* Diagnostics cannot change connection outcomes. */ }
        }
        // A key whose release wasn't confirmed could still be down on the receiver (Backspace would repeat). Ending the
        // link makes the receiver let go of it.
        if (s.reports.keysMayBeHeld()) s.dropPeer = true;
        s.revoked = true; s.ready = false; s.reports.fail(); s.attributes.stop();
        stopAdvertising(s);
        if ((s.reconnect.awaitingLink() || (s.reconnect.usedOutbound() && s.peer == null))) cancelConnection(s,s.selectedDevice);
        // With the services kept, a paired peer stays connected to them so its requests can still be
        // answered (after cancelConnection Android drops them and the host waits 30 s, then leaves).
        if (s.dropPeer || !(ANSWER_PAIRED_HOSTS && keepServer(s) && pairedHost(s.peer))) cancelConnection(s, s.peer);  // A stalled host's link goes
        if (s.pairing && s.peer != null) {
            try { scheduleStrayPairing(s.peer.getAddress(), 0); } catch (RuntimeException ignored) { }
        }
        if (s.peerLinked && s.server != null && !keepServer(s)) {
            // A bonded host still on the link sees the mouse services disappear and re-reads
            // the Pod as a plain device; Windows then forgets it is a mouse and stops reconnecting
            // on its own. Remove the services once the host is gone, or after a short bound.
            s.closing = true; s.linkWait = true;
            traceLifecycle(s.request, "link_wait_begin", 0, CLOSE_LINK_WAIT_MS, true);
            worker.postDelayed(() -> closeServer(s), CLOSE_LINK_WAIT_MS);
            return;
        }
        closeServer(s);
    }
    private void closeServer(Session s) {
        if (active != s) return;
        if (s.linkWait) traceLifecycle(s.request, "link_wait_end", s.peerLinked ? 1 : 0, 0, true);
        if (s.server != null && keepServer(s)) park(s);
        else if (s.server != null) {
            drainAnswers(s);
            traceLifecycle(s.request, "server_close_begin", 0, 0, true);
            try {
                s.server.close();
                traceLifecycle(s.request, "server_close_end", 0, 0, true);
            }
            catch (SecurityException denied) {
                s.radioUncertain = true;
                traceLifecycle(s.request, "server_close_end", 1, 0, true);
            }
            catch (RuntimeException uncertain) {
                s.radioUncertain = true;
                traceLifecycle(s.request, "server_close_end", 2, 0, true);
            }
            s.server = null;
            disarmStandby(); // Closed, not kept: no services remain
        }
        if (s.radioUncertain) radioQuarantined = true;
        else RADIO_OWNER.compareAndSet(s, null); // Only after owned server.close returned.
        Request finishing = requested;
        if (finishing.operation == Operation.STOP || finishing.operation == Operation.CLOSE)
            finishing.trace = s.request.trace;
        active = null;
        traceLifecycle(s.request, "cleanup_end", s.radioUncertain ? 1 : 0, requested.epoch, true);
        if (s.radioUncertain) publish(requested.epoch, State.ERROR,
                "Bluetooth cleanup uncertain; restart Toolkit before reconnecting", null, false);
        if (requested.operation == Operation.CLOSE || !s.radioUncertain && requested.epoch != s.epoch)
            scheduleReconcile();
    }
    /** Whether an ending session's complete, healthy server can stay registered for linked hosts. */
    private boolean keepServer(Session s) {
        if (!KEEP_SERVICES || (s.reconnect.awaitingLink() || (s.reconnect.usedOutbound() && s.peer == null)) || closed || s.radioUncertain || requested.operation == Operation.CLOSE
                || s.radio != radioRestarts.get() || s.server == null || s.services.isEmpty() || s.nextService != s.services.size()
                || !hasPermissions()) return false;
        try { return s.adapter != null && s.adapter.isEnabled(); }
        catch (RuntimeException unavailable) { return false; }
    }
    /** Keep an ended session's server; its router now refuses requests and ignores everything else. */
    private void park(Session s) {
        synchronized (PARKED) {
            Session replaced = PARKED.getAndSet(s);
            if (replaced != null && replaced != s) release(replaced, "replaced");
        }
        s.router.park();
        traceStage(s, "services-kept", true);
    }
    /** Remove this transport's kept services, because they must go. Another transport's stay. */
    private void closeParked(String why) {
        synchronized (PARKED) {
            Session p = PARKED.get();
            if (p != null && p.transport() == this && PARKED.compareAndSet(p, null)) release(p, why);
        }
    }
    private void release(Session p, String why) {
        drainAnswers(p); // While its server can still answer
        BluetoothGattServer server = p.server;
        p.server = null;
        boolean released = true;
        if (server != null) try { server.close(); }
        catch (SecurityException denied) { released = false; }
        catch (RuntimeException uncertain) { released = false; }
        traceStage(p, "services-released-" + why, released);
        // The next session's set follows a "next-session" or "replaced" release; nothing follows the others.
        if (!"next-session".equals(why) && !"replaced".equals(why)) disarmStandby();
    }
    /**
     * The callback each server is opened with. While its session uses the server it forwards
     * everything to that session. Once the services are parked it answers requests with insufficient
     * authorization (a still-linked host keeps seeing the mouse but cannot use it) and ignores the rest.
     * Each callback runs whole before the services change hands.
     */
    private final class Router extends BluetoothGattServerCallback {
        /** One device's connection to this server. */
        private final class Link {
            boolean up = true, usedMouse, boot, suspended;
        }
        /** Reports and checks Android has not answered yet. An answer can even follow a disconnect. */
        final AtomicInteger awaited = new AtomicInteger();
        private Session s;
        private boolean parked;
        private final java.util.Map<String, Link> links = new java.util.HashMap<>();
        Router(Session s) { this.s = s; parked = s.offer; }
        /** A new session continues with these services. */
        synchronized void use(Session next) { s = next; parked = false; }
        synchronized void park() { parked = true; }
        private Link link(BluetoothDevice d) {
            try { return d == null ? null : links.get(d.getAddress()); }
            catch (RuntimeException unavailable) { return null; }
        }
        synchronized void linked(BluetoothDevice d, boolean up) {
            Link link = link(d);
            if (link != null) link.up = up;
            else if (up && d != null) try { links.put(d.getAddress(), new Link()); }
            catch (RuntimeException ignored) { /* An unknown link only means fresh services for the next Connect. */ }
        }
        synchronized boolean linked(String address) { Link link = links.get(address); return link != null && link.up; }
        /**
         * Whether a new session can go on with this device's connection: the device used the mouse on it, left it in
         * the normal mode, and no answer for the previous session can still arrive.
         */
        synchronized boolean reusable(String address) {
            Link link = links.get(address);
            return awaited.get() == 0 && (link == null || !link.up || link.usedMouse && !link.boot && !link.suspended);
        }
        void answered() { awaited.getAndUpdate(v -> Math.max(0, v - 1)); }
        /** A request for the mouse itself (the stack only passes these on an encrypted connection). */
        private void used(BluetoothDevice d, BluetoothMouseAttributes.Attribute attribute) {
            Link link = link(d);
            if (link != null && attribute != null && attribute.serviceUuid == BluetoothMouseAttributes.HID_SERVICE) link.usedMouse = true;
        }
        /** Kept services answer like an ended session (answerLate); nothing here grants input. */
        private void answer(BluetoothDevice d, int id, int offset, boolean responseNeeded,
                BluetoothMouseAttributes.Attribute attribute, boolean prepared, byte[] value, boolean read) {
            if (!responseNeeded || d == null) return;
            byte[] bounded = value != null && value.length <= 512 ? value.clone() : null;
            Session kept = s;
            postAnswer(kept, () -> answerLate(kept, d, id, offset, true, attribute, prepared, bounded, read));
        }
        @Override public synchronized void onServiceAdded(int status, BluetoothGattService service) {
            s.callback.onServiceAdded(status, service);  // An offer adds its services while it already answers as kept
        }
        @Override public synchronized void onConnectionStateChange(BluetoothDevice d, int status, int state) {
            boolean up = state == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS;
            Link link = link(d);
            // A new connection starts over. Only the current receiver's is kept after a disconnect (see checkLink).
            if (link != null && (up ? !link.up : parked || !samePeer(s, d))) links.remove(d.getAddress());
            linked(d, up);
            if (!parked) s.callback.onConnectionStateChange(d, status, state);
        }
        @Override public synchronized void onCharacteristicReadRequest(BluetoothDevice d, int id, int offset, BluetoothGattCharacteristic c) {
            used(d, s.characteristics.get(c));
            if (!parked) s.callback.onCharacteristicReadRequest(d, id, offset, c);
            else answer(d, id, offset, true, s.characteristics.get(c), false, null, true);
        }
        @Override public synchronized void onDescriptorReadRequest(BluetoothDevice d, int id, int offset, BluetoothGattDescriptor descriptor) {
            used(d, s.descriptors.get(descriptor));
            if (!parked) s.callback.onDescriptorReadRequest(d, id, offset, descriptor);
            else answer(d, id, offset, true, s.descriptors.get(descriptor), false, null, true);
        }
        @Override public synchronized void onCharacteristicWriteRequest(BluetoothDevice d, int id,
                BluetoothGattCharacteristic c, boolean prepared, boolean response, int offset, byte[] value) {
            BluetoothMouseAttributes.Attribute attribute = s.characteristics.get(c);
            used(d, attribute);
            Link link = link(d);
            if (link != null && !prepared && offset == 0 && value != null && value.length == 1 && (value[0] == 0 || value[0] == 1)) {
                if (attribute == BluetoothMouseAttributes.Attribute.PROTOCOL_MODE) link.boot = value[0] == 0;
                else if (attribute == BluetoothMouseAttributes.Attribute.CONTROL_POINT) link.suspended = value[0] == 0;
            }
            if (!parked) s.callback.onCharacteristicWriteRequest(d, id, c, prepared, response, offset, value);
            else answer(d, id, offset, response, attribute, prepared, value, false);
        }
        @Override public synchronized void onDescriptorWriteRequest(BluetoothDevice d, int id,
                BluetoothGattDescriptor descriptor, boolean prepared, boolean response, int offset, byte[] value) {
            used(d, s.descriptors.get(descriptor));
            if (!parked) s.callback.onDescriptorWriteRequest(d, id, descriptor, prepared, response, offset, value);
            else answer(d, id, offset, response, s.descriptors.get(descriptor), prepared, value, false);
        }
        @Override public synchronized void onExecuteWrite(BluetoothDevice d, int id, boolean execute) {
            if (!parked) s.callback.onExecuteWrite(d, id, execute); else answer(d, id, 0, true, null, false, null, false);
        }
        @Override public synchronized void onPhyRead(BluetoothDevice d, int tx, int rx, int status) {
            answered();
            if (!parked) s.callback.onPhyRead(d, tx, rx, status);
        }
        @Override public synchronized void onNotificationSent(BluetoothDevice d, int status) {
            answered();
            if (!parked) s.callback.onNotificationSent(d, status);
        }
    }
    private void failFromCallback(Session s, String reason) {
        if (active != s) return;
        s.revoked = true; s.ready = false; s.reports.fail();
        if (s.failurePosted.compareAndSet(false, true)) {
            traceLifecycle(s.request, "failure_ingress", State.ERROR.ordinal(), Objects.hashCode(reason), true);
            worker.postAtFrontOfQueue(() -> fail(s, State.ERROR, reason));
        }
    }
    private void fail(Session s, State state, String reason) {
        fail(s, state, reason, -1);
    }
    private void fail(Session s, State state, String reason, long earlyDisconnectElapsed) {
        // A session waiting for its host to leave has already published its outcome.
        if (active != s || s.linkWait) return;
        traceLifecycle(s.request, "fail", state.ordinal(), Objects.hashCode(reason), true);
        s.revoked = true; s.ready = false; s.reports.fail();
        finishClose(s);
        if (s.offer) { retryOffer(); return; }
        if (!s.radioUncertain) {
            boolean retryAllowed = earlyDisconnectElapsed >= 0 && requested == s.request
                    && !s.pairing && !s.request.recoveryAttempt && !s.cancelInput && !s.closing
                    && active == null && !radioQuarantined;
            publish(s.epoch, state, reason, s.host, false, retryAllowed, earlyDisconnectElapsed, s.refreshing);
        }
    }

    private void makeServices(Session s) {
        // The same layout the helper registers while Toolkit is gone (BluetoothInputStandby), so both take the same handles.
        BluetoothMouseServices.Layout layout = BluetoothMouseServices.build(s.keys);
        s.characteristics.putAll(layout.characteristics);
        s.descriptors.putAll(layout.descriptors);
        s.controlPoint = layout.controlPoint; s.protocolMode = layout.protocolMode;
        s.report = layout.report; s.boot = layout.boot; s.keyReport = layout.keyReport; s.mediaReport = layout.mediaReport;
        s.inputCcc = layout.inputCcc; s.bootCcc = layout.bootCcc; s.keyCcc = layout.keyCcc; s.mediaCcc = layout.mediaCcc;
        s.services.addAll(layout.services);
    }
    private void addNextService(Session s) {
        if (!current(s)) return;
        if (s.nextService == s.services.size()) {
            armStandby(s);
            if (s.offer) { offerRetries = 0; finishClose(s); } // Registered: kept from here on
            else advertise(s);
            return;
        }
        int expected = s.nextService;
        try {
            traceLifecycle(s.request, "service_add_begin", expected, SystemClock.elapsedRealtime() + SETUP_MS, false);
            boolean added = s.server.addService(s.services.get(expected));
            traceLifecycle(s.request, "service_add_end", added ? 1 : 0, expected, false);
            if (!added) { fail(s, State.ERROR, "Bluetooth service rejected"); return; }
        } catch (SecurityException denied) { fail(s, State.NEEDS_PERMISSION, "Bluetooth permission unavailable"); return; }
        catch (RuntimeException unavailable) { fail(s, State.ERROR, "Bluetooth service unavailable"); return; }
        worker.postDelayed(() -> {
            if (current(s) && s.nextService == expected) fail(s, State.ERROR, "Bluetooth service setup timed out");
        }, SETUP_MS);
    }
    private void advertise(Session s) {
        if (!current(s)) return;
        if (!s.pairing) s.advertiseDeadline = SystemClock.elapsedRealtime() + ADVERTISE_MS;
        long advertiseDuration = s.advertiseDeadline - SystemClock.elapsedRealtime();
        if (advertiseDuration <= 0) {
            fail(s, State.OFF, s.pairing ? "Pairing window ended" : "Connection window ended");
            return;
        }
        AdvertiseSettings settings = new AdvertiseSettings.Builder().setConnectable(true)
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH).setTimeout((int) advertiseDuration).build();
        AdvertiseData data = new AdvertiseData.Builder().addServiceUuid(new ParcelUuid(uuid(BluetoothMouseAttributes.HID_SERVICE))).build();
        AdvertiseData response = new AdvertiseData.Builder().setIncludeDeviceName(true).build();
        try {
            s.advertiseAttempted = true;
            traceLifecycle(s.request, "advertise_begin", 0, s.advertiseDeadline, false);
            s.advertiser.startAdvertising(settings, data, response, s.advertisingCallback);
            traceLifecycle(s.request, "advertise_return", 0, 0, false);
        }
        catch (SecurityException denied) { fail(s, State.NEEDS_PERMISSION, "Bluetooth permission unavailable"); return; }
        catch (RuntimeException unavailable) { fail(s, State.ERROR, "Bluetooth advertising unavailable"); return; }
        worker.postDelayed(() -> {
            if (s.pairing && s.pairDoneAt != 0) { finishPairing(s, true); return; }
            if (current(s) && !s.ready && (s.pairing || !s.connectionSeen))
                fail(s, State.OFF, s.pairing ? "Pairing window ended" : "Connection window ended");
        }, Math.max(1, s.advertiseDeadline - SystemClock.elapsedRealtime()));
        worker.postDelayed(() -> {
            if (current(s) && !s.advertising && s.peer == null) fail(s, State.ERROR, "Bluetooth advertising timed out");
        }, SETUP_MS);
    }
    private boolean respond(Session s, BluetoothDevice device, int id, int offset, int status, byte[] value) {
        if (!current(s) || !hasPermissions()) return false;
        try {
            if (s.server.sendResponse(device, id, status, Math.max(0, Math.min(512, offset)), value)) return true;
        } catch (SecurityException denied) {
            fail(s, State.NEEDS_PERMISSION, "Bluetooth permission unavailable"); return false;
        } catch (RuntimeException ignored) { }
        fail(s, State.ERROR, "Bluetooth response failed"); return false;
    }
    private void rejectForeign(Session s, BluetoothDevice device, int id, int offset, boolean responseNeeded) {
        if (active != s || s.server == null) return;
        if (responseNeeded && device != null && hasPermissions()) try {
            s.server.sendResponse(device, id, BluetoothMouseAttributes.INSUFFICIENT_AUTHORIZATION,
                    Math.max(0, Math.min(512, offset)), new byte[0]);
        } catch (SecurityException denied) { /* Foreign rejection never mutates the selected session. */ }
        catch (RuntimeException unavailable) { /* Peer may already have disconnected. */ }
        // An already-paired receiver waiting during Pair keeps its link: it may still pair again.
        if (s.pairing && s.peer == null && candidate(s, device)) return;
        // A paired host keeps its connection too, or Android drops every later reply to it.
        if (ANSWER_PAIRED_HOSTS && pairedHost(device)) return;
        cancelConnection(s, device);
    }
    /** Whether a device is bonded to the Pod (a paired host); unknown counts as not paired. */
    private boolean pairedHost(BluetoothDevice device) {
        if (device == null || !hasPermissions()) return false;
        try { return device.getBondState() == BluetoothDevice.BOND_BONDED; }
        catch (SecurityException denied) { return false; }
        catch (RuntimeException unavailable) { return false; }
    }
    /** A request from a paired host that is not this session's peer: real answers, never input. */
    private void foreignRequest(Session s, BluetoothDevice d, int id, int offset, boolean responseNeeded,
            BluetoothMouseAttributes.Attribute attribute, boolean prepared, byte[] value, boolean read) {
        if (ANSWER_PAIRED_HOSTS && pairedHost(d)) answerRequest(s, d, id, offset, responseNeeded, attribute, prepared, value, read, true);
        else rejectForeign(s, d, id, offset, responseNeeded);
    }
    /**
     * Run a paired bystander's answer on the worker. Each host has one request outstanding at a time,
     * so the bound only matters for misbehaving hosts; past it the request is refused at once (answered).
     */
    private void postBystander(Session s, BluetoothDevice d, int id, int offset, boolean responseNeeded, Runnable answer) {
        if (!responseNeeded || d == null) return;
        if (s.bystanderPending.incrementAndGet() > MAX_BYSTANDER_PENDING) {
            s.bystanderPending.decrementAndGet();
            BluetoothGattServer server = s.server;
            if (server != null && hasPermissions()) try {
                server.sendResponse(d, id, BluetoothMouseAttributes.INSUFFICIENT_AUTHORIZATION,
                        Math.max(0, Math.min(512, offset)), new byte[0]);
            } catch (SecurityException denied) { /* Never changes the selected session. */ }
            catch (RuntimeException unavailable) { /* The host may already have left. */ }
            return;
        }
        postAnswer(s, () -> {
            try { if (s.server != null) answer.run(); }
            catch (RuntimeException ignored) { /* A bystander's answer must not fail the selected session. */ }
            finally { s.bystanderPending.decrementAndGet(); }
        });
    }
    private boolean knownHost(String address) {
        if (address == null) return false;
        for (Host value : hosts) if (value.address.equalsIgnoreCase(address)) return true;
        return false;
    }
    /** Look again after {@code delay}; decline the request if it is still pending and nothing will answer it. */
    private void scheduleStrayPairing(String address, long delay) {
        if (address == null || closed) return;
        boolean pairEnded = delay == 0; // a Pair that just ended asks about its own peer
        worker.postDelayed(() -> strayPairingCheck(address, pairEnded), delay);
    }
    private void strayPairingCheck(String address, boolean pairEnded) {
        if (closed || !hasPermissions()) return;
        Session a = active;
        // Pair answers its own peer's request; without Toolkit's services the request is not Toolkit's.
        if (a != null && a.pairing && !a.closing && !a.revoked) return;
        Session kept = PARKED.get();
        boolean used = a != null && !a.offer || kept != null && !kept.offer;
        if (!pairEnded && !used) return;
        int bond;
        try {
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null || !BluetoothAdapter.checkBluetoothAddress(address)) return;
            bond = adapter.getRemoteDevice(address).getBondState();
        } catch (SecurityException denied) { return; }
        catch (RuntimeException unavailable) { return; }
        if (bond != BluetoothDevice.BOND_BONDING) return;
        if (BuildConfig.DIAGNOSTICS) try { android.util.Log.i("INAIRBtMouse", "stray-pairing-decline"); }
        catch (RuntimeException ignored) { /* Diagnostics cannot change the outcome. */ }
        main.post(() -> { if (!closed) listener.onDeclinePairing(address); });
    }
    private static boolean candidate(Session s, BluetoothDevice device) {
        try { return device != null && s.pairCandidates.containsKey(device.getAddress()); }
        catch (RuntimeException unavailable) { return false; }
    }
    private void stopAdvertising(Session s) {
        if (s.advertiser != null && s.advertiseAttempted) try {
            traceLifecycle(s.request, "advertise_stop_begin", 0, 0, s.closing || s.revoked);
            s.advertiser.stopAdvertising(s.advertisingCallback); s.advertiseAttempted = false;
            traceLifecycle(s.request, "advertise_stop_end", 0, 0, s.closing || s.revoked);
        }
        catch (SecurityException denied) {
            s.radioUncertain = true;
            traceLifecycle(s.request, "advertise_stop_end", 1, 0, true);
        }
        catch (RuntimeException uncertain) {
            s.radioUncertain = true;
            traceLifecycle(s.request, "advertise_stop_end", 2, 0, true);
        }
        s.advertising = false;
    }
    private void cancelConnection(Session s, BluetoothDevice device) {
        if (s.server != null && device != null) try {
            traceConnectionCancel(s, device, "connection_cancel_begin", 0);
            s.router.linked(device, false); // Android drops later replies to it on this connection
            s.server.cancelConnection(device);
            traceConnectionCancel(s, device, "connection_cancel_end", 0);
        }
        catch (SecurityException denied) { traceConnectionCancel(s, device, "connection_cancel_end", 1); }
        catch (RuntimeException ignored) { traceConnectionCancel(s, device, "connection_cancel_end", 2); }
    }
    private static void traceConnectionCancel(Session s, BluetoothDevice device, String event, int code) {
        if ((s.closing || s.revoked) && samePeer(s, device)) traceLifecycle(s.request, event, code, 0, true);
        else traceIngress(s.request, event, code, 0);
    }
    private boolean admitPeerCallback(Session s, BluetoothDevice device, int id, int offset, boolean responseNeeded) {
        return admitPeerCallback(s, device, id, offset, responseNeeded, null);
    }
    /** {@code bystander} answers a paired non-peer host's request; null when nothing needs answering. */
    private boolean admitPeerCallback(Session s, BluetoothDevice device, int id, int offset, boolean responseNeeded,
            Runnable bystander) {
        if (active != s) return false;
        // Preserve expected-address callbacks before queued normal connection admission.
        // Pairing has no input and uses the bounded primary budget until its first peer is selected.
        if (policyPeer(s, device) || s.pairing && s.peer == null && device != null) return true;
        // A paired host that is not the peer keeps its connection and gets real answers, never input.
        if (ANSWER_PAIRED_HOSTS && pairedHost(device)) {
            if (bystander != null) postBystander(s, device, id, offset, responseNeeded, bystander);
            return false;
        }
        // Foreign traffic cannot consume the selected peer's budget or claim its notification.
        // At most one pending/working best-effort rejection; excess foreign requests are dropped.
        if (s.foreignPosted.compareAndSet(false, true)) worker.post(() -> {
            try { if (active == s) rejectForeign(s, device, id, offset, responseNeeded); }
            catch (RuntimeException ignored) { /* Foreign rejection must not fail the selected session. */ }
            finally { s.foreignPosted.set(false); }
        });
        else if (responseNeeded && device != null) {
            // An unanswered request leaves the host waiting 30 s, then it drops the link.
            BluetoothGattServer server = s.server;
            if (server != null && hasPermissions()) try {
                server.sendResponse(device, id, BluetoothMouseAttributes.INSUFFICIENT_AUTHORIZATION,
                        Math.max(0, Math.min(512, offset)), new byte[0]);
            } catch (SecurityException denied) { /* Never changes the selected session. */ }
            catch (RuntimeException unavailable) { /* The host may already have left. */ }
        }
        return false;
    }
    /**
     * Like postCallback for a host request that needs an answer. If the session has ended (or ends
     * before the request runs), {@code late} answers it instead of dropping it: an unanswered request left
     * the iOS device (10:05:29) and the Android phone (09:37:52) waiting exactly 30 s before they dropped the link.
     */
    /** An answer that runs once: from the worker queue, or earlier when its server is about to be released. */
    private static final class PendingAnswer implements Runnable {
        private final Runnable action;
        private final AtomicBoolean done = new AtomicBoolean();
        PendingAnswer(Runnable action) { this.action = action; }
        @Override public void run() { if (done.compareAndSet(false, true)) action.run(); }
    }
    /** Queue an answer for {@code s}'s server on the worker, recorded so a release can run it first. */
    private void postAnswer(Session s, Runnable action) {
        PendingAnswer answer = new PendingAnswer(action);
        s.pendingAnswers.add(answer);
        worker.post(() -> { try { answer.run(); } finally { s.pendingAnswers.remove(answer); } });
    }
    /**
     * Run every answer still queued for {@code s} while its server is open. A host waits for each answer
     * before its next request; one dropped when the services were released left the PC waiting 30 s.
     */
    private void drainAnswers(Session s) {
        int answered = 0;
        for (PendingAnswer answer; (answer = s.pendingAnswers.poll()) != null; ) {
            try { answer.run(); answered++; }
            catch (RuntimeException ignored) { /* An answer must not stop the release. */ }
        }
        if (answered > 0) traceStage(s, "answers-drained", true);
    }
    private void postRequest(Session s, Runnable action, Runnable late) {
        if (active != s) { postAnswer(s, late); return; }
        if (s.callbacks.incrementAndGet() > MAX_CALLBACKS) {
            s.callbacks.decrementAndGet(); failFromCallback(s, "Bluetooth callback queue overflow");
            postAnswer(s, late); return;
        }
        postAnswer(s, () -> {
            try { if (active == s) action.run(); else late.run(); }
            catch (RuntimeException unexpected) { fail(s, State.ERROR, "Bluetooth session failed"); }
            finally { s.callbacks.decrementAndGet(); }
        });
    }
    private static boolean wellFormedSubscription(boolean prepared, int offset, byte[] value) {
        return !prepared && offset == 0 && value != null && value.length == 2 && value[1] == 0
                && (value[0] == 0 || value[0] == 1);
    }
    /**
     * Answer a request that reached an ended or ending session, or kept (parked) services. A paired
     * receiver's well-formed subscription is accepted and its input subscription remembered (the stack only
     * passes this encrypted-permission write on an encrypted link); every other request is refused. Nothing
     * here grants input to any session.
     */
    private void answerLate(Session s, BluetoothDevice d, int id, int offset, boolean responseNeeded,
            BluetoothMouseAttributes.Attribute attribute, boolean prepared, byte[] value, boolean read) {
        answerRequest(s, d, id, offset, responseNeeded, attribute, prepared, value, read, false);
    }
    /** The same answer for a paired host that is not the current peer ({@code bystander}). */
    private void answerRequest(Session s, BluetoothDevice d, int id, int offset, boolean responseNeeded,
            BluetoothMouseAttributes.Attribute attribute, boolean prepared, byte[] value, boolean read, boolean bystander) {
        if (!responseNeeded || d == null) return;
        BluetoothGattServer server = s.server;
        if (server == null || !hasPermissions()) return;
        boolean bondedDevice;
        try { bondedDevice = d.getBondState() == BluetoothDevice.BOND_BONDED; }
        catch (SecurityException denied) { bondedDevice = false; }
        catch (RuntimeException unavailable) { bondedDevice = false; }
        int status = BluetoothMouseAttributes.INSUFFICIENT_AUTHORIZATION;
        byte[] reply = new byte[0];
        if (bondedDevice && read && attribute != null) {
            // A paired device still reading the mouse's description gets the real values. The iOS device
            // was mid-setup when Pair ended; refusing its next read broke its setup.
            BluetoothMouseAttributes.Reply described = staticRead(s, d, attribute, offset);
            if (described != null) { status = described.status; reply = described.value(); }
        } else if (bondedDevice && !read && (attribute == BluetoothMouseAttributes.Attribute.INPUT_CCCD
                || attribute == BluetoothMouseAttributes.Attribute.BOOT_CCCD || s.keys && keyCcc(attribute))
                && wellFormedSubscription(prepared, offset, value)) {
            status = BluetoothMouseAttributes.SUCCESS;
        }
        boolean accepted = status == BluetoothMouseAttributes.SUCCESS;
        try {
            accepted &= server.sendResponse(d, id, status, Math.max(0, Math.min(512, offset)), reply);
        } catch (SecurityException denied) { return; }
        catch (RuntimeException unavailable) { return; }
        if (accepted && read && offset == 0 && attribute == BluetoothMouseAttributes.Attribute.INPUT_CCCD) {
            try { subscriptions.rememberReadsBack(d.getAddress()); } catch (RuntimeException ignored) { }
        }
        if (accepted && read && s.keys && attribute == BluetoothMouseAttributes.Attribute.REPORT_MAP)
            subscriptions.rememberTyping(d.getAddress());
        if (accepted && !read && attribute == BluetoothMouseAttributes.Attribute.INPUT_CCCD) {
            try { subscriptions.remember(d.getAddress(), value[0] == 1); refreshStandby(s); } catch (RuntimeException ignored) { }
        }
        if (accepted && !read && keyCcc(attribute)) {
            try {
                subscriptions.rememberKey(d.getAddress(), attribute == BluetoothMouseAttributes.Attribute.KEY_CCCD, value[0] == 1);
                refreshStandby(s);
            } catch (RuntimeException ignored) { }
        }
        String stage = !accepted ? "request-refused" : read ? "read-answered" : "subscription-accepted";
        if (!bystander) traceStage(s, "late-" + stage, accepted);
        else if (BuildConfig.DIAGNOSTICS && s.bystanderLogs.getAndUpdate(v -> v > 0 ? v - 1 : 0) > 0) {
            try { android.util.Log.i("INAIRBtMouse", "stage=bystander-" + stage + " epoch=" + s.epoch); }
            catch (RuntimeException ignored) { /* Diagnostics cannot change the answer. */ }
        }
    }
    /**
     * The mouse's fixed description (report map, HID information, report reference, PnP ID, battery,
     * report protocol, neutral reports) and the device's remembered subscription, for a late or kept read.
     * A throwaway attribute store: it never touches a session or grants anything.
     */
    private BluetoothMouseAttributes.Reply staticRead(Session s, BluetoothDevice d, BluetoothMouseAttributes.Attribute attribute, int offset) {
        try {
            String address = d.getAddress();
            // Described with the layout of the services the request came to (s.keys).
            BluetoothMouseAttributes store = new BluetoothMouseAttributes(batteryCapacity(), pnpIdentity, s.keys);
            BluetoothMouseAttributes.Owner owner = store.begin(address);
            if (owner == null) return null;
            if (attribute == BluetoothMouseAttributes.Attribute.INPUT_CCCD && subscriptions.inputEnabled(address))
                store.restoreInputSubscription(owner);
            if (keyCcc(attribute)) store.restoreKeySubscriptions(owner, subscriptions.keyEnabled(address, true),
                    subscriptions.keyEnabled(address, false));
            return store.read(owner, attribute, offset, 512, BluetoothMouseAttributes.Security.ENCRYPTED_REQUEST, true);
        } catch (RuntimeException unavailable) { return null; }
    }
    /**
     * The selected receiver did not subscribe within REMEMBERED_GRACE_MS of connecting but has a
     * remembered input subscription (iOS devices subscribe once, at the end of pairing, and expect the Pod to
     * remember it). It is restored once the link is known to be encrypted; the owner, policy revision, LE
     * check and subscription deadline then apply exactly as for a fresh subscription.
     */
    private void rememberedGrant(Session s) {
        if (!current(s) || s.pairing || s.grant || s.peer == null || s.owner == null || s.bondSettleUntil != 0) return;
        long now = SystemClock.elapsedRealtime();
        if (now >= s.connectionReadyDeadline) return;
        String address;
        try { address = s.peer.getAddress(); } catch (RuntimeException unavailable) { return; }
        // An outbound link alone cannot establish that the remote OS has attached its HID driver.
        if (s.reconnect.needsFreshHidAccess(s.linkBeforeAdvertising) && !s.hidAccess) return;
        if (!subscriptions.inputEnabled(address) || !hasPermissions() || !bonded(s)) return;
        // Not while the host is still making requests, nor while its own input setup is unfinished (the Android phone
        // stopped partway, after the key report's reference, and never listened; the Pod said Connected).
        long quiet = now - s.lastPeerRequest;
        boolean unfinished = setupUnfinished(s);
        if (s.peerRequests > 0 && quiet < REMEMBERED_QUIET_MS || unfinished) {
            if (unfinished && !s.setupWaitTraced) { s.setupWaitTraced = true; traceStage(s, "remembered-waits-for-setup", false); }
            long wait = s.peerRequests > 0 && quiet < REMEMBERED_QUIET_MS ? REMEMBERED_QUIET_MS - quiet : REMEMBERED_QUIET_MS;
            worker.postDelayed(() -> rememberedGrant(s), Math.max(1, wait));
            return;
        }
        Boolean encrypted = linkEncrypted(s.peer);
        if (!s.encryptedAccess && !Boolean.TRUE.equals(encrypted)) {
            // Not known to be encrypted yet: look again shortly, within the subscription window.
            worker.postDelayed(() -> rememberedGrant(s), BOND_POLL_MS);
            return;
        }
        if (!s.attributes.restoreInputSubscription(s.owner)) return;
        traceStage(s, Boolean.TRUE.equals(encrypted) ? "subscription-remembered" : "subscription-remembered-access", true);
        if (s.peerRequests == 0) traceStage(s, "remembered-no-host-request", false);
        requestLeProof(s, s.policyRevision.get());
    }
    /**
     * A Connect host's read during its own input setup (worker thread). Reading the PnP ID starts it too:
     * Android's HID host reads it first, then the report map (the Android phone at 00:46:10 read PnP ID and battery, never the
     * report map, and the Pod said Connected). Battery alone is not a setup (Windows reads it on reconnect).
     */
    private void noteSetupRead(Session s, BluetoothMouseAttributes.Attribute attribute) {
        if (attribute == null || s.grant) return;
        switch (attribute) {
            case REPORT_MAP, PNP_ID -> s.hostSetup = true;
            case REPORT_REFERENCE -> s.setupRefs |= SETUP_INPUT_REF;
            case KEY_REFERENCE -> s.setupRefs |= SETUP_KEY_REF;
            case MEDIA_REFERENCE -> s.setupRefs |= SETUP_MEDIA_REF;
            default -> { return; }
        }
        if (!s.hostSetup && !s.distrust) return;
        scheduleStallCheck(s, SETUP_STALL_MS);
    }
    /** At most one pending stall check per session (it re-arms itself while the host is still making requests). */
    private void scheduleStallCheck(Session s, long delay) {
        if (s.stallCheckPosted) return;
        s.stallCheckPosted = true;
        worker.postDelayed(() -> { s.stallCheckPosted = false; setupStallCheck(s); }, Math.max(1, delay));
    }
    /**
     * The host read the report map in this Connect (or stopped partway last time: {@code distrust}) but has not
     * yet read every input report's reference.
     */
    static boolean setupUnfinished(boolean hostSetup, boolean distrust, int refs, boolean keys) {
        int all = keys ? SETUP_INPUT_REF | SETUP_KEY_REF | SETUP_MEDIA_REF : SETUP_INPUT_REF;
        return (hostSetup || distrust) && (refs & all) != all;
    }
    private static boolean setupUnfinished(Session s) { return setupUnfinished(s.hostSetup, s.distrust, s.setupRefs, s.keys); }
    /**
     * The host began its input setup, stopped partway and has made no request for SETUP_STALL_MS without
     * subscribing: it is not listening, so the Pod says it didn't finish (the Android phone left 10-17 s later on its own).
     */
    private void setupStallCheck(Session s) {
        if (!current(s) || s.pairing || s.grant || s.ready || !setupUnfinished(s)) return;
        // Measured from the host's last request of any kind (966 compared request counts, so a battery read
        // after the last setup read cancelled the check: 809's "PnP ID, PnP ID, battery" never stalled).
        long quiet = SystemClock.elapsedRealtime() - s.lastPeerRequest;
        if (s.peerRequests > 0 && quiet < SETUP_STALL_MS) { scheduleStallCheck(s, SETUP_STALL_MS - quiet); return; }
        // Remember the stall: the next Connect to this host must finish its setup (or subscribe) itself.
        try { stalledAddress = s.peer == null ? null : s.peer.getAddress(); } catch (RuntimeException ignored) { }
        if (refreshAllowed(s)) {
            // Once per Connect, keep the host's link and the services and start one recovery Connect: its
            // services are added again while the host is connected, so the host's Bluetooth is told the Pod's
            // services changed and reads them again. That is how the Android phone finished its setup on the Pod (00:47:46,
            // 00:53:11) after stopping before its report map, which it did after the services had been away
            // (966's install) while it was connected.
            traceStage(s, "setup-refresh", true);
            s.refreshing = true;
            fail(s, State.OFF, unfinishedMessage(s.host), SystemClock.elapsedRealtime());
            return;
        }
        traceStage(s, "setup-stalled", false);
        // Drop its link (a link left up carried the stall into the next Connect, 22:51:27).
        s.dropPeer = true;
        fail(s, State.ERROR, stoppedMessage(s.host));
    }
    /** The stalled session may end as one refresh (see setupStallCheck); otherwise it fails as in 966. */
    private boolean refreshAllowed(Session s) {
        return !s.request.recoveryAttempt && s.peerLinked && s.peer != null && requested == s.request
                && !s.cancelInput && !s.closing && !radioQuarantined
                && ANSWER_PAIRED_HOSTS && keepServer(s) && pairedHost(s.peer);
    }
    /**
     * The reason given when a paired receiver that used the Pod's input before linked again but never touched it: no
     * request at all, its link never encrypted, for the whole Connect window. That is how a Windows PC behaves once it
     * has dropped the Pod's input part (it read the services while they were missing); only pairing again restores it.
     */
    static final String INPUT_LOST = "input-lost";
    private boolean forgotInput(Session s) {
        if (s.pairing || s.peer == null || !s.peerLinked || s.peerRequests > 0 || s.encryptedAccess || s.hidAccess) return false;
        try {
            return Boolean.FALSE.equals(linkEncrypted(s.peer)) && subscriptions.inputEnabled(s.peer.getAddress());
        } catch (RuntimeException unavailable) { return false; }
    }
    /** What the Pod says when the device stopped partway through connecting. */
    static String stoppedMessage(Host host) {
        String name = host == null ? "" : host.displayName();
        return (name == null || name.isEmpty() ? "The device" : name) + " stopped partway through connecting. Tap Connect to try again.";
    }
    /** What the Pod says when the device never turned on its input in the Connect window. */
    static String unfinishedMessage(Host host) {
        String name = host == null ? "" : host.displayName();
        return (name == null || name.isEmpty() ? "The device" : name) + " didn't finish connecting. Tap Connect to try again.";
    }
    private static volatile Method encryptedGetter;
    /** Whether the link to this device is encrypted now; null when the platform check is unavailable. */
    private Boolean linkEncrypted(BluetoothDevice device) {
        if (device == null || !hasPermissions()) return null;
        try {
            Method getter = encryptedGetter();
            if (getter == null) return null;
            Object value = getter.invoke(device);
            return value instanceof Boolean ? (Boolean) value : null;
        } catch (ReflectiveOperationException | RuntimeException unavailable) { return null; }
    }
    private static Method encryptedGetter() {
        Method cached = encryptedGetter;
        if (cached != null) return cached;
        try {
            for (Executable member : HiddenApiBypass.getDeclaredMethods(BluetoothDevice.class)) {
                if (member instanceof Method method && method.getName().equals("isEncrypted")
                        && method.getParameterCount() == 0 && method.getReturnType() == boolean.class
                        && method.getDeclaringClass() == BluetoothDevice.class
                        && Modifier.isPublic(method.getModifiers()) && !Modifier.isStatic(method.getModifiers())) {
                    method.setAccessible(true);
                    encryptedGetter = method;
                    return method;
                }
            }
        } catch (RuntimeException unavailable) { /* Only a protected request can then prove encryption. */ }
        return null;
    }
    /**
     * Each bonded receiver's own input subscription, remembered across sessions and restarts as
     * Bluetooth requires for bonded clients. Device-only data in app-private storage; automatic backup is
     * off and the settings backup is an explicit allowlist, so it is never exported. Forgotten when the
     * receiver turns it off or its bond is removed.
     */
    static final class RememberedSubscriptions {
        private static final int MAX = 32;
        private final SharedPreferences prefs;
        private final Context context;
        RememberedSubscriptions(Context context) {
            this.context = context;
            SharedPreferences opened = null;
            try { opened = context.getSharedPreferences("bluetooth_mouse_subscriptions", Context.MODE_PRIVATE); }
            catch (RuntimeException unavailable) { /* Without storage every session needs a fresh subscription. */ }
            prefs = opened;
        }
        private static String key(String address) {
            return address != null && BluetoothAdapter.checkBluetoothAddress(address) ? address : null;
        }
        synchronized boolean any() {
            try { return prefs != null && prefs.getAll().containsValue(true); }
            catch (RuntimeException unavailable) { return false; }
        }
        synchronized boolean inputEnabled(String address) {
            String key = key(address);
            try { return prefs != null && key != null && prefs.getBoolean(key, false); }
            catch (RuntimeException unavailable) { return false; }
        }
        synchronized void remember(String address, boolean enabled) {
            String key = key(address);
            if (prefs == null || key == null) return;
            try {
                if (!enabled) { prefs.edit().remove(key).apply(); return; }
                if (prefs.getBoolean(key, false)) return;
                if (prefs.getAll().size() >= MAX) return;
                prefs.edit().putBoolean(key, true).apply();
            } catch (RuntimeException unavailable) { /* Storage is best effort; a fresh subscription still works. */ }
        }
        private long typingRevision;
        synchronized void forget(String address) {
            typingRevision++;
            remember(address, false); rememberKey(address, true, false); rememberKey(address, false, false);
            store(readsName(address), false); forgetTyping(address);
        }
        private static String typingName(String address) {
            String key = key(address);
            return key == null ? null : key + "|typing";
        }
        private static String linkName(String address) {
            String key = key(address);
            return key == null ? null : key + "|typingLink";
        }
        /** The receiver paired with the full keyboard or read its map over an authenticated link. */
        void rememberTyping(String address) { store(typingName(address), true); }
        /**
         * A phone's pairing address and identity address share one typing grant: forgetting either forgets both (a
         * removed bond or an ordinary pairing under one of them).
         */
        synchronized long rememberPairedTyping(String address) {
            rememberTyping(address);
            return ++typingRevision;
        }
        synchronized void rememberTypingIdentity(String address, String identity, long revision) {
            if (revision != typingRevision || !typing(address)) return;
            rememberTyping(identity);
            linkTyping(address, identity);
        }
        private void linkTyping(String a, String b) {
            String nameA = linkName(a), nameB = linkName(b);
            SharedPreferences store = keyPrefs();
            if (store == null || nameA == null || nameB == null || a.equalsIgnoreCase(b)) return;
            try {
                if (b.equals(store.getString(nameA, null)) && a.equals(store.getString(nameB, null))) return;
                if (store.getAll().size() >= 4 * MAX) return;
                store.edit().putString(nameA, b).putString(nameB, a).apply();
            } catch (RuntimeException unavailable) { /* Storage is best effort. */ }
        }
        synchronized void forgetTyping(String address) {
            store(typingName(address), false);
            String name = linkName(address);
            SharedPreferences store = keyPrefs();
            if (store == null || name == null) return;
            try {
                String other = store.getString(name, null);
                if (other == null) return;
                SharedPreferences.Editor edit = store.edit().remove(name);
                String otherTyping = typingName(other), otherLink = linkName(other);
                if (otherTyping != null) edit.remove(otherTyping);
                if (otherLink != null && address.equals(store.getString(otherLink, null))) edit.remove(otherLink);
                edit.apply();
            } catch (RuntimeException unavailable) { /* Storage is best effort. */ }
        }
        synchronized boolean typing(String address) {
            String name = typingName(address);
            SharedPreferences store = keyPrefs();
            try { return store != null && name != null && store.getBoolean(name, false); }
            catch (RuntimeException unavailable) { return false; }
        }
        private static String readsName(String address) {
            String key = key(address);
            return key == null ? null : key + "|reads";
        }
        /** The receiver reads its own input subscription, as Windows does (see reuseServices). */
        void rememberReadsBack(String address) { store(readsName(address), true); }
        synchronized boolean readsBack(String address) {
            String name = readsName(address);
            SharedPreferences store = keyPrefs();
            try { return store != null && name != null && store.getBoolean(name, false); }
            catch (RuntimeException unavailable) { return false; }
        }
        /** The keyboard ({@code keyboard}) or consumer report's subscription, in its own store. */
        private SharedPreferences keyPrefs;
        private SharedPreferences keyPrefs() {
            if (keyPrefs == null && context != null) {
                try { keyPrefs = context.getSharedPreferences("bluetooth_input_key_subscriptions", Context.MODE_PRIVATE); }
                catch (RuntimeException unavailable) { /* Without storage the receiver subscribes again when it re-pairs. */ }
            }
            return keyPrefs;
        }
        private static String keyName(String address, boolean keyboard) {
            String key = key(address);
            return key == null ? null : key + (keyboard ? "|keys" : "|media");
        }
        synchronized boolean keyEnabled(String address, boolean keyboard) {
            String name = keyName(address, keyboard);
            SharedPreferences store = keyPrefs();
            try { return store != null && name != null && store.getBoolean(name, false); }
            catch (RuntimeException unavailable) { return false; }
        }
        synchronized void rememberKey(String address, boolean keyboard, boolean enabled) {
            store(keyName(address, keyboard), enabled);
        }
        private synchronized void store(String name, boolean enabled) {
            SharedPreferences store = keyPrefs();
            if (store == null || name == null) return;
            try {
                if (!enabled) { if (store.getBoolean(name, false)) store.edit().remove(name).apply(); return; }
                if (store.getBoolean(name, false)) return;
                if (store.getAll().size() >= 4 * MAX) return;
                store.edit().putBoolean(name, true).apply();
            } catch (RuntimeException unavailable) { /* Storage is best effort. */ }
        }
    }
    private void postCallback(Session s, Runnable action) {
        if (active != s) return;
        if (s.callbacks.incrementAndGet() > MAX_CALLBACKS) {
            s.callbacks.decrementAndGet(); failFromCallback(s, "Bluetooth callback queue overflow"); return;
        }
        worker.post(() -> {
            try { if (active == s) action.run(); }
            catch (RuntimeException unexpected) { fail(s, State.ERROR, "Bluetooth session failed"); }
            finally { s.callbacks.decrementAndGet(); }
        });
    }
    private boolean current(Session s) {
        return s != null && active == s && !s.revoked && !s.closing && !s.cancelInput
                && requested.epoch == s.epoch && !closed;
    }
    private boolean inputCurrent(Session s, long epoch) {
        return current(s) && s.epoch == epoch && s.ready && !s.linkDoubt && s.grant && s.phyReady && !s.pairing;
    }
    private static boolean samePeer(Session s, BluetoothDevice device) {
        try { return device != null && s.peer != null && s.peer.getAddress().equals(device.getAddress()); }
        catch (RuntimeException denied) { return false; }
    }
    private boolean bonded(Session s) {
        try {
            boolean bonded = s.peer != null && hasPermissions() && s.peer.getBondState() == BluetoothDevice.BOND_BONDED;
            if (!bonded) s.attributes.securityLost(s.owner);
            return bonded;
        } catch (SecurityException denied) { s.attributes.securityLost(s.owner); return false; }
        catch (RuntimeException unavailable) { s.attributes.securityLost(s.owner); return false; }
    }
    private boolean hasPermissions() {
        return Build.VERSION.SDK_INT < 31 || context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                && context.checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED;
    }
    private int batteryCapacity() {
        try {
            BatteryManager battery = context.getSystemService(BatteryManager.class);
            int capacity = battery == null ? -1 : battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            return capacity >= 0 && capacity <= 100 ? capacity : -1;
        } catch (RuntimeException unavailable) { return -1; }
    }
    private void publish(long epoch, State state, String reason, Host host, boolean pairing) {
        publish(epoch, state, reason, host, pairing, false, -1, false);
    }
    private void publish(long epoch, State state, String reason, Host host, boolean pairing,
            boolean earlyDisconnectRetryAllowed, long earlyDisconnectElapsed, boolean refresh) {
        Request request = requested;
        if (request.epoch != epoch || closed) return;
        traceLifecycle(request, "state", state.ordinal(), Objects.hashCode(reason),
                state == State.OFF || state == State.ERROR || state == State.UNAVAILABLE || state == State.NEEDS_PERMISSION);
        Session s = active;
        long deadline = s == null || s.epoch != epoch || state != State.ADVERTISING && !(pairing && state == State.PAIRING) ? 0
                : pairing && s.connectionReadyDeadline > 0 ? Math.min(s.advertiseDeadline, s.connectionReadyDeadline) : s.advertiseDeadline;
        Snapshot next = new Snapshot(epoch, state, reason, host, pairing, deadline,
                earlyDisconnectRetryAllowed, earlyDisconnectElapsed, refresh); snapshot = next;
        main.post(() -> { if (!closed && requested.epoch == epoch && snapshot == next) listener.onState(next); });
    }
    private void registerObservers() {
        if (closed) return;
        IntentFilter filter = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        try {
            // Bluetooth broadcasts originate in a separate privileged UID; actions are protected.
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
            else context.registerReceiver(receiver, filter);
            receiverRegistered = true;
        } catch (RuntimeException unavailable) { /* Per-operation permission/bond checks remain authoritative. */ }
        // The radio state the Bluetooth button starts from (no permission needed to read it).
        try {
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter != null) radioChanged(adapter.getState());
        } catch (RuntimeException unavailable) { /* Stays unknown until the next broadcast. */ }
    }
    private void unregisterObservers() {
        if (receiverRegistered) try { context.unregisterReceiver(receiver); } catch (RuntimeException ignored) { }
        receiverRegistered = false;
    }
    private Host host(BluetoothDevice device) {
        if (Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) throw new SecurityException("Bluetooth permission unavailable");
        return new Host(device.getAddress(), device.getName());
    }
    private static String cleanName(String name) {
        if (name == null) return "";
        StringBuilder clean = new StringBuilder();
        for (int at = 0; at < name.length() && clean.length() < 80; ) {
            int cp = name.codePointAt(at); at += Character.charCount(cp);
            if (!Character.isISOControl(cp) && Character.getType(cp) != Character.FORMAT
                    && clean.length() + Character.charCount(cp) <= 80) clean.appendCodePoint(cp);
        }
        return clean.toString().trim();
    }
    private static UUID uuid(int shortId) {
        return UUID.fromString(String.format(Locale.ROOT, "0000%04x-0000-1000-8000-00805f9b34fb", shortId));
    }
}
