package app.inairos.toolkit;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The AnyMote Home IR hub over Bluetooth LE: pairing (the hub's pair button, then Toolkit's own client ID), learning and
 * sending. Toolkit's own code, written from a Bluetooth capture of the hub's own app (PROTOCOL notes kept privately):
 * service FFA0; FFA3 takes a 16-byte client ID + "AnyM" and answers 00 01 00 when allowed; FFA1 takes 04 to learn (the
 * code arrives as notifications) and 01 + a code to send (20-byte writes). It never writes the hub's firmware-update
 * service or its name. Codes are converted with {@link HubCodes}, so a remote learned on either IR device works on both.
 * One worker thread does all the Bluetooth work, one operation at a time.
 */
final class IrHub {
    private static final String TAG = "ToolkitIrHub";
    static final String STORE = "toolkit_ir_hub";
    static final String NAME_PREFIX = "AnyMote";
    static final String MODEL = "AnyMote Home hub";
    private static final UUID SERVICE = uuid16(0xFFA0), IR = uuid16(0xFFA1), AUTH = uuid16(0xFFA3),
            CCCD = uuid16(0x2902), BATTERY_SERVICE = uuid16(0x180F), BATTERY_LEVEL = uuid16(0x2A19),
            INFO_SERVICE = uuid16(0x180A), FIRMWARE = uuid16(0x2A26);
    private static final byte[] SIGNATURE = {'A', 'n', 'y', 'M'};
    private static final byte LEARN = 0x04, SEND = 0x01;
    private static final int CHUNK = 20;
    /** BluetoothStatusCodes.SUCCESS (Android 12+), also what the older calls report as success here. */
    private static final int WRITE_OK = 0;
    static final long SCAN_MS = 15_000L, LEARN_MS = 25_000L, LEARN_IDLE_MS = 1_500L, OP_MS = 3_000L,
            CONNECT_MS = 10_000L;
    /**
     * Kept connected while a remote that sends through the hub is open: the hub ends a link that's had nothing for about
     * 60 s (seen on the Pod, Dec 11), so Toolkit reads its battery level after KEEP_ALIVE_MS without use, and connects
     * again KEEP_RECONNECT_MS after a drop (doubling after each failed try, up to KEEP_RETRY_MAX_MS).
     */
    static final long KEEP_ALIVE_MS = 40_000L, KEEP_RECONNECT_MS = 1_000L, KEEP_RETRY_MAX_MS = 30_000L;

    /** IDLE: paired and not connected right now; the next send or learn connects. */
    enum State { NONE, OFF, NEEDS_PERMISSION, IDLE, CONNECTING, READY, FAILED, PAIRING }

    interface PairResult { void done(boolean paired, String line); }

    private static IrHub instance;

    static synchronized IrHub get(Context context) {
        if (instance == null) instance = new IrHub(context.getApplicationContext());
        return instance;
    }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Handler worker;
    private final AtomicInteger generation = new AtomicInteger();
    private final AtomicBoolean learning = new AtomicBoolean();
    private final PendingSends sends = new PendingSends();
    private volatile Link link = new Link();
    private final Object linkLock = new Object();
    private volatile State state = State.NONE;
    private volatile BluetoothGatt gatt;
    private volatile BluetoothGattCharacteristic irChar, authChar;
    /** Read once per connection (standard Battery and Device Information services); -1 / "" when unknown. */
    private volatile int battery = -1;
    private volatile String firmware = "";
    private Runnable changed = () -> {};
    /** An open remote sends through the hub: keep the link up (see KEEP_ALIVE_MS). */
    private volatile boolean keep;
    /** Failed reconnects in a row while kept (worker thread). */
    private int keepFailures;
    /** When the hub last had a send, learn or read (elapsedRealtime). */
    private volatile long lastUse;
    private final Runnable keepConnect = this::keepConnect, keepAlive = this::keepAlive;
    /** Successful sends not yet logged (one log line a second at most, so a held button doesn't flood the log). */
    private int sentSinceLog;
    private long lastSentLog;

    private IrHub(Context context) {
        this.context = context;
        HandlerThread thread = new HandlerThread("ToolkitIrHub");
        thread.start();
        worker = new Handler(thread.getLooper());
        if (paired()) state = State.IDLE;
    }

    /** Called (main thread) whenever the hub's state changes: IrBlaster redraws its pages. */
    void onChanged(Runnable r) { changed = r == null ? () -> {} : r; }

    private SharedPreferences prefs() { return context.getSharedPreferences(STORE, Context.MODE_PRIVATE); }

    boolean paired() { return BluetoothAdapter.checkBluetoothAddress(prefs().getString("address", "")); }
    String name() { return prefs().getString("name", MODEL); }
    State state() { return state; }
    /** Paired and usable: connected, or connecting on the next send or learn. */
    boolean ready() { return state == State.READY || state == State.IDLE; }
    boolean isLearning() { return learning.get(); }
    String pairedAddress() { return prefs().getString("address", ""); }
    int battery() { return battery; }
    String firmware() { return firmware; }

    /** "Battery 100% · firmware RemoteIr89_5", or "" before the first connection. */
    String details() {
        String b = battery < 0 ? "" : "Battery " + battery + "%";
        String f = firmware.isEmpty() ? "" : "firmware " + firmware;
        return b.isEmpty() ? f : f.isEmpty() ? b : b + " · " + f;
    }

    /** One line for the pages: what the hub needs, or nothing when it's ready. */
    String status() {
        return switch (state) {
            case NONE, IDLE -> "";
            case OFF -> "Turn on Bluetooth for the IR hub";
            case NEEDS_PERMISSION -> "Allow Nearby devices for the IR hub";
            case CONNECTING -> "Connecting to the IR hub…";
            case PAIRING -> "Pairing with the IR hub…";
            case FAILED -> "The IR hub didn’t answer · check it’s plugged in and nearby";
            case READY -> "";
        };
    }

    private void set(State s) {
        if (state == s) return;
        state = s;
        Log.i(TAG, "Hub " + s);
        main.post(changed);
    }

    private boolean permitted(String permission) {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private BluetoothAdapter adapter() {
        BluetoothManager m = context.getSystemService(BluetoothManager.class);
        return m == null ? null : m.getAdapter();
    }

    /** Connects to the paired hub if it isn't already. */
    void connect() {
        if (!paired()) return;
        worker.post(this::connectNow);
    }

    /**
     * While on, keeps the hub connected: connects now, connects again after a drop, and reads its battery level when the
     * link has been unused for KEEP_ALIVE_MS. Off lets the link end on its own (the hub drops it after about a minute).
     */
    void keep(boolean on) {
        if (keep == on) return;
        keep = on;
        Log.i(TAG, on ? "Keeping the hub connected" : "No longer keeping the hub connected");
        worker.post(() -> {
            worker.removeCallbacks(keepConnect);
            worker.removeCallbacks(keepAlive);
            keepFailures = 0;
            if (keep) keepConnect();
        });
    }

    boolean kept() { return keep; }

    private void keepConnect() {
        worker.removeCallbacks(keepConnect);
        if (!keep || !paired()) return;
        if (connectNow()) {
            keepFailures = 0;
            worker.removeCallbacks(keepAlive);
            if (keep) worker.postDelayed(keepAlive, keepAliveDelay(lastUse, SystemClock.elapsedRealtime()));
            return;
        }
        long wait = retryDelay(++keepFailures);
        Log.i(TAG, "Hub reconnect " + keepFailures + " failed, next in " + wait / 1000 + " s");
        worker.postDelayed(keepConnect, wait);
    }

    /** Reads the battery level (or the firmware revision) when the link has been unused for KEEP_ALIVE_MS. */
    private void keepAlive() {
        worker.removeCallbacks(keepAlive);
        if (!keep) return;
        BluetoothGatt g = gatt;
        if (g == null || irChar == null) {
            keepConnect();
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - lastUse >= KEEP_ALIVE_MS - 1_000L) {
            BluetoothGattService bs = g.getService(BATTERY_SERVICE), is = g.getService(INFO_SERVICE);
            BluetoothGattCharacteristic c = bs != null ? bs.getCharacteristic(BATTERY_LEVEL)
                    : is != null ? is.getCharacteristic(FIRMWARE) : null;
            byte[] value = c == null ? null : read(c);
            // Even an unsupported read waits a full interval before trying again.
            lastUse = SystemClock.elapsedRealtime();
            if (value != null && bs != null && value.length > 0) battery = Math.max(0, Math.min(100, value[0] & 0xFF));
            Log.i(TAG, "Hub keep-alive read " + (c == null ? "skipped (nothing to read)"
                    : value != null ? "answered" : "not answered"));
            if (gatt == null) {  // An unanswered read ends this connection: start a fresh one
                if (state == State.READY) set(State.IDLE);
                keepConnect();
                return;
            }
        }
        worker.postDelayed(keepAlive, keepAliveDelay(lastUse, SystemClock.elapsedRealtime()));
    }

    /** How long until the next keep-alive check: KEEP_ALIVE_MS after the last use, at least a second away. Pure. */
    static long keepAliveDelay(long lastUse, long now) {
        return Math.max(1_000L, KEEP_ALIVE_MS - Math.max(0L, now - lastUse));
    }

    /** The wait before reconnect try {@code failures} (1, 2, ...): 2 s, 4 s, 8 s, ... up to KEEP_RETRY_MAX_MS. Pure. */
    static long retryDelay(int failures) {
        int n = Math.max(1, Math.min(failures, 15));
        return Math.min(KEEP_RETRY_MAX_MS, KEEP_RECONNECT_MS << n);
    }

    @SuppressLint("MissingPermission")
    private boolean connectNow() {
        if (markReady()) return true;
        BluetoothAdapter a = adapter();
        if (a == null || !a.isEnabled()) { set(State.OFF); return false; }
        if (!permitted(Manifest.permission.BLUETOOTH_CONNECT)) { set(State.NEEDS_PERMISSION); return false; }
        String address = prefs().getString("address", "");
        if (!BluetoothAdapter.checkBluetoothAddress(address)) { set(State.NONE); return false; }
        set(State.CONNECTING);
        // The hub often drops the first connection after a pause (status 8); the second try works. No registration
        // here: the hub learns and sends for any connected client, and a register write it doesn't answer would hold
        // Android's one pending request on this connection (so every send after it fails).
        BluetoothDevice device = a.getRemoteDevice(address);
        boolean ok = false;
        for (int attempt = 0; attempt < 2 && !ok; attempt++) {
            ok = open(device);
            if (!ok) close();
        }
        if (ok) {
            readInfo();
            // A read the hub didn't answer closed the connection (see read): one fresh one, without the reads.
            if (gatt == null) ok = open(device);
        }
        if (!ok) {
            close();
            set(State.FAILED);
            return false;
        }
        lastUse = SystemClock.elapsedRealtime();  // The hub's idle timer starts with the connection
        return markReady();
    }

    private boolean markReady() {
        synchronized (linkLock) {
            if (gatt == null || irChar == null || link.ended) return false;
            set(State.READY);
            return true;
        }
    }

    /** Battery level and firmware revision, read-only; missing ones stay unknown. */
    private void readInfo() {
        BluetoothGatt g = gatt;
        if (g == null) return;
        BluetoothGattService bs = g.getService(BATTERY_SERVICE), is = g.getService(INFO_SERVICE);
        byte[] level = bs == null ? null : read(bs.getCharacteristic(BATTERY_LEVEL));
        if (level != null && level.length > 0) battery = Math.max(0, Math.min(100, level[0] & 0xFF));
        byte[] fw = is == null ? null : read(is.getCharacteristic(FIRMWARE));
        if (fw != null) {
            String s = new String(fw, java.nio.charset.StandardCharsets.US_ASCII).replaceAll("[^ -~]", "").trim();
            if (s.length() <= 32) firmware = s;
        }
    }

    @SuppressLint("MissingPermission")
    private boolean open(BluetoothDevice device) {
        close();
        Link owner = new Link();
        link = owner;
        BluetoothGatt g = device.connectGatt(context, false, new HubCallback(owner), BluetoothDevice.TRANSPORT_LE);
        if (g == null) return false;
        synchronized (linkLock) {
            if (owner.ended) return false;
            gatt = g;
        }
        if (!await(owner.connected, CONNECT_MS) || owner.ended || gatt != g) return false;
        // No connection-priority request: the hub fails Android's switch to a faster connection and the link drops a few
        // seconds later (seen on the Pod: "conn_update ... status 8", then reason 0x08).
        if (!g.discoverServices() || !await(owner.discovered, CONNECT_MS)
                || !owner.servicesReady || owner.ended || gatt != g) return false;
        BluetoothGattService service = g.getService(SERVICE);
        if (service == null) return false;
        irChar = service.getCharacteristic(IR);
        authChar = service.getCharacteristic(AUTH);
        if (irChar == null || authChar == null) return false;
        g.setCharacteristicNotification(irChar, true);
        // The hub notifies without a descriptor write; write one only where it exists.
        var d = irChar.getDescriptor(CCCD);
        if (d != null) {
            Operation op = owner.begin(Kind.DESCRIPTOR, d.getUuid());
            if (op == null || (writeDescriptor(g, d) && !await(op.done, OP_MS))) return false;
        }
        return !owner.ended && gatt == g;
    }

    /**
     * Registers Toolkit's own client ID while pairing, best effort. The hub's own app does this (write with response,
     * then reads 00 01 00 back), but the hub learns and sends for any connected client: on the Pod a test app that never
     * registered learned and sent. True when the connection is still usable: an unanswered write keeps Android's one
     * pending request busy, so the caller connects again before using it.
     */
    private boolean register() {
        byte[] message = Arrays.copyOf(clientId(), 20);
        System.arraycopy(SIGNATURE, 0, message, 16, 4);
        int written = write(authChar, message, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        byte[] answer = written == BluetoothGatt.GATT_SUCCESS ? read(authChar) : null;
        boolean allowed = answer != null && answer.length >= 2 && answer[1] == 1;
        Log.i(TAG, "Register write " + written + ", " + (answer == null ? "no answer"
                : allowed ? "allowed" : "answer " + answer.length + " bytes, not allowed") + "; continuing either way");
        return written == BluetoothGatt.GATT_SUCCESS && answer != null;
    }
    private byte[] clientId() {
        String saved = prefs().getString("client", "");
        if (saved.matches("[0-9a-f]{32}")) {
            byte[] id = new byte[16];
            for (int i = 0; i < 16; i++) id[i] = (byte) Integer.parseInt(saved.substring(i * 2, i * 2 + 2), 16);
            return id;
        }
        byte[] id = new byte[16];
        new SecureRandom().nextBytes(id);
        StringBuilder hex = new StringBuilder();
        for (byte b : id) hex.append(String.format(Locale.US, "%02x", b & 0xFF));
        prefs().edit().putString("client", hex.toString()).apply();
        return id;
    }

    /** Finds a hub (its pair button pressed less than a minute ago), registers and remembers it. Result on main. */
    @SuppressLint("MissingPermission")
    void pair(PairResult result) {
        sends.invalidate();
        int mine = generation.incrementAndGet();
        worker.post(() -> {
            BluetoothAdapter a = adapter();
            if (a == null || !a.isEnabled()) { finishPair(result, false, "Turn on Bluetooth first"); return; }
            if (!permitted(Manifest.permission.BLUETOOTH_SCAN) || !permitted(Manifest.permission.BLUETOOTH_CONNECT)) {
                set(State.NEEDS_PERMISSION);
                finishPair(result, false, "Allow Nearby devices first");
                return;
            }
            set(State.PAIRING);
            BluetoothDevice found = scan(a, mine);
            if (mine != generation.get()) {  // Cancelled: no result
                set(paired() ? State.CONNECTING : State.NONE);
                if (paired()) connectNow();
                return;
            }
            if (found == null) {
                set(paired() ? State.FAILED : State.NONE);
                finishPair(result, false, "No IR hub found");
                return;
            }
            boolean opened = open(found);
            if (!opened && mine == generation.get()) {
                close();
                opened = open(found);  // The hub often drops the first connection (status 8)
            }
            // Register (best effort); if the hub didn't answer, start over on a fresh connection so nothing is pending.
            if (opened && mine == generation.get() && (!register() || gatt == null)) {
                close();
                opened = open(found);
            }
            if (!opened || mine != generation.get() || !markReady()) {
                close();
                set(paired() ? State.FAILED : State.NONE);
                finishPair(result, false, "Couldn't connect to the hub");
                return;
            }
            String name = found.getName() == null ? MODEL : found.getName();
            prefs().edit().putString("address", found.getAddress()).putString("name", name).apply();
            finishPair(result, true, name + " paired");
        });
    }

    private void finishPair(PairResult result, boolean paired, String line) {
        Log.i(TAG, "Pair " + (paired ? "done" : "failed: " + line));
        if (result != null) main.post(() -> result.done(paired, line));
    }

    @SuppressLint("MissingPermission")
    private BluetoothDevice scan(BluetoothAdapter a, int mine) {
        BluetoothLeScanner scanner = a.getBluetoothLeScanner();
        if (scanner == null) return null;
        LinkedBlockingQueue<BluetoothDevice> hits = new LinkedBlockingQueue<>();
        ScanCallback cb = new ScanCallback() {
            @Override public void onScanResult(int type, ScanResult r) {
                String name = r.getScanRecord() == null ? null : r.getScanRecord().getDeviceName();
                if (name == null) name = r.getDevice().getName();
                if (name != null && name.startsWith(NAME_PREFIX)) hits.offer(r.getDevice());
            }
        };
        scanner.startScan(cb);
        try {
            long end = SystemClock.elapsedRealtime() + SCAN_MS;
            while (mine == generation.get()) {
                long left = end - SystemClock.elapsedRealtime();
                if (left <= 0) return null;
                BluetoothDevice d = hits.poll(Math.min(left, 250L), TimeUnit.MILLISECONDS);
                if (d != null) return d;
            }
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            try { scanner.stopScan(cb); } catch (RuntimeException ignored) {}
        }
    }

    /** Forgets the hub (Toolkit's side only). */
    void forget() {
        sends.invalidate();
        generation.incrementAndGet();
        worker.post(() -> {
            close();
            prefs().edit().remove("address").remove("name").apply();
            set(State.NONE);
        });
    }

    /** Learns one button at the hub. The durations come back on the main thread, or a reason. */
    void learn(IrBlaster.LearnResult result) {
        sends.invalidate();
        int mine = generation.incrementAndGet();
        worker.post(() -> {
            if (mine != generation.get()) { post(result, null, "CANCELLED"); return; }
            if (!connectNow()) { post(result, null, "NOT_READY"); return; }
            Link owner = link;
            if (!owner.startLearning()) { post(result, null, "NOT_READY"); return; }
            learning.set(true);
            main.post(changed);
            try {
                if (write(irChar, new byte[]{LEARN}, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
                        != BluetoothGatt.GATT_SUCCESS) { post(result, null, "NOT_READY"); return; }
                ByteArrayOutputStream code = new ByteArrayOutputStream();
                long end = SystemClock.elapsedRealtime() + LEARN_MS;
                byte[] note = null;
                while (note == null && !owner.ended && mine == generation.get() && SystemClock.elapsedRealtime() < end)
                    note = owner.poll(250L);
                while (note != null && !owner.ended && mine == generation.get()) {
                    if (note.length == 0 || code.size() + note.length > Link.MAX_CODE_BYTES
                            || SystemClock.elapsedRealtime() >= end + LEARN_IDLE_MS) {
                        post(result, null, "DAMAGED");
                        return;
                    }
                    code.write(note, 0, note.length);
                    note = owner.poll(LEARN_IDLE_MS);
                }
                if (mine != generation.get()) { post(result, null, "CANCELLED"); return; }
                if (owner.ended) {
                    Log.i(TAG, "Recording stopped after hub link loss");
                    post(result, null, "HUB_LOST");
                    return;
                }
                if (code.size() == 0) { post(result, null, "NO_SIGNAL"); return; }
                byte[] bytes = code.toByteArray();
                HubCodes.Parsed parsed = HubCodes.parse(bytes);
                String damage = HubCodes.damage(parsed);
                int[] micros = damage == null ? HubCodes.toMicros(bytes) : null;
                Log.i(TAG, "Learned " + bytes.length + " bytes" + (damage == null ? "" : ", damaged: " + damage));
                if (micros == null) post(result, null, "DAMAGED");
                else {
                    int hz = parsed.carrier() * 250;
                    main.post(() -> {
                        if (mine == generation.get()) result.learned(micros, hz);
                        else result.failed("CANCELLED");
                    });
                }
            } finally {
                learning.set(false);
                main.post(changed);
            }
        });
    }

    void cancelLearn() { generation.incrementAndGet(); }

    /** Stops a pairing that's still looking for the hub. */
    void cancelPair() { generation.incrementAndGet(); }

    /** Keep short sequences of different buttons, without letting a hold flood the worker. */
    static final class PendingSends {
        record Entry(byte[] code, String hub, long queued, long generation) {}
        private final java.util.ArrayDeque<Entry> waiting = new java.util.ArrayDeque<>();
        private long generation;

        synchronized Entry offer(byte[] code, String hub, long now) {
            Entry last = waiting.peekLast();
            if (waiting.size() >= 3 || (last != null && last.hub().equals(hub)
                    && Arrays.equals(last.code(), code))) return null;
            Entry item = new Entry(code, hub, now, generation);
            waiting.addLast(item);
            return item;
        }
        synchronized boolean begin(Entry item, long now) {
            return waiting.remove(item) && item.generation() == generation && RemoteTap.fresh(item.queued(), now);
        }
        synchronized boolean ready(Entry item, String hub, long now) {
            // The first tap may need to reconnect. Never play it back after a long outage.
            return item.generation() == generation && item.hub().equals(hub)
                    && now >= item.queued() && now - item.queued() <= 8_000L;
        }
        synchronized void failed(Entry item) {
            if (item.generation() == generation) invalidate();
        }
        synchronized void invalidate() {
            generation++;
            waiting.clear();
        }
    }

    void send(int[] micros) { dispatch(micros, IrCodec.CARRIER, () -> true, ignored -> {}); }

    void dispatch(int[] micros, int hz, java.util.function.BooleanSupplier valid, java.util.function.Consumer<String> done) {
        byte[] code = HubCodes.fromMicros(micros, hz);
        if (code == null) { done.accept("Invalid IR recording"); return; }
        if (learning.get()) cancelLearn();
        String hub = prefs().getString("address", "");
        if (!BluetoothAdapter.checkBluetoothAddress(hub)) { done.accept("IR hub unavailable"); return; }
        PendingSends.Entry item = sends.offer(code, hub, SystemClock.elapsedRealtime());
        if (item == null) { done.accept("IR hub busy"); return; }
        worker.post(() -> {
            String problem = "IR hub delivery unconfirmed";
            try {
                if (!sends.begin(item, SystemClock.elapsedRealtime()) || !valid.getAsBoolean()) {
                    problem = "IR request expired";
                    return;
                }
                if (!connectNow()) {
                    sends.failed(item);
                    problem = "No hub link before send";
                    return;
                }
                if (!sends.ready(item, prefs().getString("address", ""), SystemClock.elapsedRealtime())
                        || !valid.getAsBoolean()) { problem = "IR request expired"; return; }
                Link owner = link;
                if (owner == null || owner.ended) { sends.failed(item); return; }
                byte[] payload = new byte[code.length + 1];
                payload[0] = SEND;
                System.arraycopy(code, 0, payload, 1, code.length);
                for (int i = 0; i < payload.length; i += CHUNK) {
                    if (owner != link || owner.ended) { sends.failed(item); return; }
                    int written = write(irChar, Arrays.copyOfRange(payload, i, Math.min(payload.length, i + CHUNK)),
                            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
                    if (written != BluetoothGatt.GATT_SUCCESS) {
                        sends.failed(item);
                        Log.i(TAG, "Send failed " + written + " at byte " + i);
                        close();
                        set(State.FAILED);
                        if (keep) worker.postDelayed(keepConnect, retryDelay(1));
                        return;
                    }
                    SystemClock.sleep(3);
                }
                if (owner == link && !owner.ended) {
                    logSent(payload.length);
                    problem = null;
                } else sends.failed(item);
            } catch (RuntimeException unavailable) {
                sends.failed(item);
            } finally {
                if (problem != null) Log.i(TAG, problem);
                done.accept(problem);
            }
        });
    }

    /** One log line a second at most for successful sends (worker thread). */
    private void logSent(int bytes) {
        sentSinceLog++;
        long now = SystemClock.elapsedRealtime();
        if (now - lastSentLog < 1_000L) return;
        Log.i(TAG, "Sent " + bytes + " bytes to Bluetooth, IR unconfirmed" + (sentSinceLog > 1 ? " (" + sentSinceLog + " sends since the last line)" : ""));
        sentSinceLog = 0;
        lastSentLog = now;
    }

    private void post(IrBlaster.LearnResult result, int[] code, String reason) {
        if (result == null) return;
        main.post(() -> {
            if (code != null) result.learned(code);
            else result.failed(reason);
        });
    }

    enum Kind { READ, WRITE, DESCRIPTOR }

    static final class Operation {
        final Kind kind;
        final UUID id;
        final CountDownLatch done = new CountDownLatch(1);
        int status = -1;
        byte[] value;
        Operation(Kind kind, UUID id) { this.kind = kind; this.id = id; }
    }

    /** A callback can only complete waits on the link that created it. Never wait out a dead link's learn timer. */
    static final class Link {
        static final int MAX_CODE_BYTES = 2 * (IrCodec.MAX_DURATIONS + 2) + 3;
        private final LinkedBlockingQueue<byte[]> notes = new LinkedBlockingQueue<>(MAX_CODE_BYTES);
        final CountDownLatch connected = new CountDownLatch(1), discovered = new CountDownLatch(1);
        volatile boolean ended, servicesReady;
        private Operation op;
        private int received;

        synchronized Operation begin(Kind kind, UUID id) {
            if (ended) return null;
            return op = new Operation(kind, id);
        }

        synchronized void complete(Kind kind, UUID id, int status, byte[] value) {
            if (ended || op == null || op.kind != kind || !op.id.equals(id)) return;
            op.status = status;
            op.value = value;
            op.done.countDown();
            op = null;
        }

        synchronized boolean startLearning() {
            if (ended) return false;
            received = 0;
            notes.clear();
            return true;
        }

        synchronized void note(byte[] value) {
            if (ended || value == null || value.length == 0 || received > MAX_CODE_BYTES) return;
            if (value.length > MAX_CODE_BYTES - received) {
                received = MAX_CODE_BYTES + 1;
                notes.clear();
                notes.offer(new byte[0]);
                return;
            }
            received += value.length;
            notes.offer(value.clone());
        }

        byte[] poll(long ms) {
            try { return notes.poll(ms, TimeUnit.MILLISECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); return null; }
        }

        synchronized void end() {
            if (ended) return;
            ended = true;
            connected.countDown();
            discovered.countDown();
            if (op != null) op.done.countDown();
            notes.clear();
            notes.offer(new byte[0]);
        }
    }

    @SuppressLint("MissingPermission")
    private int write(BluetoothGattCharacteristic c, byte[] value, int type) {
        BluetoothGatt g = gatt;
        if (g == null || c == null) return -1;
        lastUse = SystemClock.elapsedRealtime();
        Link owner = link;
        Operation op = owner.begin(Kind.WRITE, c.getUuid());
        if (op == null) return -1;
        int r;
        try { r = writeCharacteristic(g, c, value, type); } catch (RuntimeException e) { return -1; }
        if (r != WRITE_OK) return 1000 + r;
        if (await(op.done, OP_MS)) return owner.ended ? -1 : op.status;
        // Unanswered: Android keeps this request pending and refuses the next one, so this connection is done.
        close();
        return -2;
    }

    /** Android 13's write calls, or the older ones before it. */
    @SuppressLint("MissingPermission")
    @SuppressWarnings("deprecation")
    private static int writeCharacteristic(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value, int type) {
        if (android.os.Build.VERSION.SDK_INT >= 33) return g.writeCharacteristic(c, value, type);
        c.setWriteType(type);
        c.setValue(value);
        return g.writeCharacteristic(c) ? WRITE_OK : -1;
    }

    @SuppressLint("MissingPermission")
    @SuppressWarnings("deprecation")
    private static boolean writeDescriptor(BluetoothGatt g, android.bluetooth.BluetoothGattDescriptor d) {
        byte[] on = android.bluetooth.BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
        if (android.os.Build.VERSION.SDK_INT >= 33) return g.writeDescriptor(d, on) == android.bluetooth.BluetoothStatusCodes.SUCCESS;
        d.setValue(on);
        return g.writeDescriptor(d);
    }

    @SuppressLint("MissingPermission")
    private byte[] read(BluetoothGattCharacteristic c) {
        BluetoothGatt g = gatt;
        if (g == null || c == null) return null;
        lastUse = SystemClock.elapsedRealtime();
        Link owner = link;
        Operation op = owner.begin(Kind.READ, c.getUuid());
        if (op == null) return null;
        try { if (!g.readCharacteristic(c)) return null; } catch (RuntimeException e) { return null; }
        if (!await(op.done, OP_MS)) {
            close();  // As for an unanswered write: nothing more can go through this connection
            return null;
        }
        return !owner.ended && op.status == BluetoothGatt.GATT_SUCCESS ? op.value : null;
    }

    @SuppressLint("MissingPermission")
    private void close() {
        BluetoothGatt g;
        synchronized (linkLock) {
            g = gatt;
            gatt = null;
            irChar = authChar = null;
            link.end();
        }
        if (g != null) {
            try { g.disconnect(); g.close(); } catch (RuntimeException ignored) {}
        }
    }

    private final class HubCallback extends BluetoothGattCallback {
        private final Link owner;
        HubCallback(Link owner) { this.owner = owner; }

        @SuppressLint("MissingPermission")
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                owner.connected.countDown();
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                synchronized (linkLock) {
                    if (link == owner && !owner.ended) {
                        gatt = null;
                        irChar = authChar = null;
                        Log.i(TAG, "Hub link ended, reason " + status + (keep ? ", reconnecting" : ""));
                        if (state == State.READY) {
                            sends.invalidate();
                            set(State.IDLE);
                        }
                        if (keep) worker.postDelayed(keepConnect, KEEP_RECONNECT_MS);
                    }
                    owner.end();
                }
                try { g.close(); } catch (RuntimeException ignored) {}
            }
        }
        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            owner.servicesReady = status == BluetoothGatt.GATT_SUCCESS;
            owner.discovered.countDown();
        }
        @Override public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value,
                int status) {
            owner.complete(Kind.READ, c.getUuid(), status, value);
        }
        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            owner.complete(Kind.WRITE, c.getUuid(), status, null);
        }
        @Override public void onDescriptorWrite(BluetoothGatt g, android.bluetooth.BluetoothGattDescriptor d,
                int status) {
            owner.complete(Kind.DESCRIPTOR, d.getUuid(), status, null);
        }
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
            if (IR.equals(c.getUuid()) && learning.get()) owner.note(value);
        }
        // Before Android 13 only these are called (from 13 on, the ones above replace them).
        @SuppressWarnings("deprecation")
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            onCharacteristicChanged(g, c, c.getValue());
        }
        @SuppressWarnings("deprecation")
        @Override public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            onCharacteristicRead(g, c, c.getValue(), status);
        }
    }

    private static boolean await(CountDownLatch latch, long ms) {
        try { return latch != null && latch.await(ms, TimeUnit.MILLISECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
    }

    private static UUID uuid16(int v) {
        return UUID.fromString(String.format(Locale.US, "0000%04x-0000-1000-8000-00805f9b34fb", v));
    }
}
