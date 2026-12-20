package app.inairos.toolkit;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The USB IR blaster in Toolkit's own process: finds a supported one, gets USB access (from Toolkit's Shizuku/Root
 * helper when it's connected, else Android's prompt), then learns and sends codes on one background thread.
 * Nothing here is saved; IrRemotes keeps the learned codes.
 */
final class IrBlaster {
    static final String TAG = "ToolkitIr";
    private static final String PERMISSION = "app.inairos.toolkit.IR_USB_PERMISSION";
    static final int LEARN_MS = 15000;

    enum State { NONE, NEEDS_ACCESS, ASKING, CONNECTING, READY, FAILED }

    /**
     * Which blaster a remote uses (its Send through choice): AUTO the USB IR blaster when it's plugged in and ready, else
     * the paired hub; USB only the USB IR blaster; HUB only the hub.
     */
    static final int VIA_AUTO = 0, VIA_USB = 1, VIA_HUB = 2;

    interface Listener { void irChanged(); }

    interface LearnResult {
        default void learned(int[] code) { learned(code, 0); }
        void learned(int[] code, int carrierHz);
        /** NO_SIGNAL, INCOMPLETE, CANCELLED, NOT_READY or BUSY. */
        void failed(String reason);
    }

    /** Grants Toolkit's UID access to a USB device through the helper; true when it did. */
    /** The helper's USB grant: 0 granted, -2 no Shizuku/Root helper, anything else failed. */
    interface Granter { int grant(String deviceName); }

    /** The last helper grant's answer, for the status line while Android's prompt is the only way left. */
    private volatile int grantResult = -2;

    // One per app process; it keeps only the application context.
    @android.annotation.SuppressLint("StaticFieldLeak")
    private static IrBlaster instance;

    // A settings row may observe an existing sender. Looking at shortcuts must never
    // initialize the sender, open USB, ask for access or connect a Bluetooth hub.
    static synchronized IrBlaster existing() { return instance; }

    static synchronized IrBlaster get(Context context) {
        if (instance == null) instance = new IrBlaster(context.getApplicationContext());
        return instance;
    }

    private final Context context;
    private final UsbManager manager;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService usb = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ToolkitIrBlaster");
        t.setDaemon(true);
        return t;
    });
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final AtomicReference<State> state = new AtomicReference<>(State.NONE);
    private final AtomicBoolean learning = new AtomicBoolean(), cancelLearn = new AtomicBoolean();
    private final AtomicBoolean sendQueued = new AtomicBoolean();
    private final AtomicInteger generation = new AtomicInteger();
    private volatile Granter granter;
    /** The AnyMote Home IR hub: used when no USB blaster is plugged in (or it isn't ready) and a hub is paired. */
    private final IrHub hub;
    private volatile String model = "";
    // Owned by the usb thread.
    private UsbDevice device;
    private volatile UsbDeviceConnection connection;
    private UsbInterface claimed;
    private UsbEndpoint out, in;
    private int variant = IrCodec.D552;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            String action = intent.getAction();
            if (PERMISSION.equals(action)) {
                boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                Log.i(TAG, "USB access " + (granted ? "allowed" : "not allowed"));
                if (granted) usb.execute(IrBlaster.this::openFound);
                else set(State.NEEDS_ACCESS);
            } else if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)
                    || UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                usb.execute(IrBlaster.this::refreshOnUsb);
            }
        }
    };

    private IrBlaster(Context context) {
        this.context = context;
        manager = context.getSystemService(UsbManager.class);
        IntentFilter filter = new IntentFilter(PERMISSION);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        try {
            androidx.core.content.ContextCompat.registerReceiver(context, receiver, filter,
                    androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        } catch (RuntimeException e) {
            Log.i(TAG, "USB receiver not registered", e);
        }
        usb.execute(this::refreshOnUsb);
        hub = IrHub.get(context);
        hub.onChanged(() -> { for (Listener l : listeners) l.irChanged(); });
    }

    void setGranter(Granter g) {
        granter = g;
        State now = state.get();
        if ((now == State.NEEDS_ACCESS || now == State.ASKING) && g != null) usb.execute(this::connectFound);
    }

    void addListener(Listener l) { if (l != null && !listeners.contains(l)) listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }
    State state() { return state.get(); }
    private volatile boolean scanned;
    State observedState() { return scanned ? state() : null; }
    /** A USB blaster is plugged in. */
    boolean usbPresent() { return state.get() != State.NONE; }
    /** A USB blaster is plugged in or a hub is paired. */
    boolean present() { return usbPresent() || hub.paired(); }
    boolean usbReady() { return state.get() == State.READY; }
    boolean hubPaired() { return hub.paired(); }
    IrHub hub() { return hub; }
    boolean ready() { return ready(VIA_AUTO); }
    boolean ready(int via) {
        return switch (via) {
            case VIA_USB -> usbReady();
            case VIA_HUB -> hub.ready();
            default -> usbReady() || hub.ready();
        };
    }
    /** Whether this route goes to the hub right now. */
    private boolean toHub(int via) { return via == VIA_HUB || via != VIA_USB && !usbReady() && hub.paired(); }
    /** This route sends through the paired hub right now. */
    boolean usesHub(int via) { return toHub(via) && hub.paired(); }
    /** Keeps the hub connected while a remote that sends through it is open (see IrHub.keep). */
    void keepHub(boolean on) { hub.keep(on); }

    /**
     * The hub link for a remote's page: IrFace.HUB_CONNECTED, HUB_CONNECTING or HUB_DISCONNECTED when the route goes
     * through the hub, else HUB_NONE (also when the hub needs something, which the page's note says).
     */
    int hubLink(int via) {
        if (!usesHub(via)) return IrFace.HUB_NONE;
        return switch (hub.state()) {
            case READY -> IrFace.HUB_CONNECTED;
            case CONNECTING -> IrFace.HUB_CONNECTING;
            case IDLE -> IrFace.HUB_DISCONNECTED;
            default -> IrFace.HUB_NONE;
        };
    }
    boolean isLearning() { return learning.get() || hub.isLearning(); }
    String model() { return usbReady() || !hub.paired() ? model : hub.name(); }

    /** No blaster plugged in (the Pod's IR tab shows it as a link to the compatible blasters). */
    static final String NEEDS = "Needs a compatible USB IR blaster";
    /** The blaster tested with Toolkit, as it names itself over USB, and its store page. */
    static final String TESTED = "ELKSMART Smart IR Blaster", TESTED_URL = "https://www.amazon.com/dp/B0C37RLL3L";
    /** Brands that sell other blasters of the same family (same USB vendor, same commands); not tested. */
    static final String FAMILY = "ELKSMART or Ocrustar";

    /** One line for the pages: what the blaster needs, or nothing when it's ready. */
    String status() { return status(VIA_AUTO); }
    /** The same for a remote's route. */
    String status(int via) {
        if (ready(via)) return "";
        if (via == VIA_HUB) return hub.paired() ? hub.status() : "Pair an IR hub first";
        if (via == VIA_AUTO && !usbPresent() && hub.paired()) return hub.status();
        if (via == VIA_USB && state.get() == State.NONE) return "Plug in the USB IR blaster";
        return switch (state.get()) {
            case NONE -> NEEDS;
            case NEEDS_ACCESS -> "Allow USB access for the IR blaster";
            case ASKING -> grantResult == -2 ? "Needs Shizuku or Root · or Android’s USB prompt on a display"
                    : grantResult != 0 ? "Couldn’t get USB access · unplug the blaster and plug it in again"
                    : "Answer Android’s USB prompt";
            case CONNECTING -> "Connecting to the IR blaster…";
            case FAILED -> "The IR blaster didn’t answer · unplug it and plug it in again";
            case READY -> "";
        };
    }

    /** Connects when a blaster is plugged in; asks for USB access the first time. */
    void connect() { connect(VIA_AUTO); }
    void connect(int via) {
        if (via != VIA_HUB) usb.execute(this::connectFound);
        if (via != VIA_USB) hub.connect();
    }

    private void set(State s) {
        State before = state.getAndSet(s);
        scanned = true;
        if (before != s) {
            Log.i(TAG, "Blaster " + s);
            main.post(() -> { for (Listener l : listeners) l.irChanged(); });
        }
    }

    // ----- USB (usb thread only) -----

    private UsbDevice find() {
        try {
            for (UsbDevice d : manager.getDeviceList().values())
                if (IrCodec.supported(d.getVendorId(), d.getProductId())) return d;
        } catch (RuntimeException e) {
            Log.i(TAG, "USB list failed", e);
        }
        return null;
    }

    private void refreshOnUsb() {
        UsbDevice found = find();
        if (found == null) {
            close();
            device = null;
            model = "";
            set(State.NONE);
            return;
        }
        if (device != null && connection != null && device.getDeviceName().equals(found.getDeviceName())) return;
        close();
        device = found;
        model = String.format("%04X:%04X", found.getVendorId(), found.getProductId());
        connectFound();
    }

    private void connectFound() {
        if (connection != null) return;
        if (device == null) device = find();
        if (device == null) {
            set(State.NONE);
            return;
        }
        if (!manager.hasPermission(device)) {
            Granter g = granter;
            if (g != null) {
                boolean granted = false;
                try {
                    grantResult = g.grant(device.getDeviceName());
                    granted = grantResult == 0;
                } catch (RuntimeException e) {
                    Log.i(TAG, "Helper grant failed", e);
                }
                if (granted && manager.hasPermission(device)) {
                    openFound();
                    return;
                }
            } else grantResult = -2;
            set(State.ASKING);
            try {
                Intent intent = new Intent(PERMISSION).setPackage(context.getPackageName());
                manager.requestPermission(device, PendingIntent.getBroadcast(context, 1116, intent,
                        PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            } catch (RuntimeException e) {
                Log.i(TAG, "USB prompt failed", e);
                set(State.NEEDS_ACCESS);
            }
            return;
        }
        openFound();
    }

    private void openFound() {
        if (connection != null) {
            set(State.READY);
            return;
        }
        if (device == null || !manager.hasPermission(device)) {
            set(device == null ? State.NONE : State.NEEDS_ACCESS);
            return;
        }
        set(State.CONNECTING);
        UsbDeviceConnection c = null;
        try {
            c = manager.openDevice(device);
            if (c == null || device.getInterfaceCount() < 1) throw new IllegalStateException("open");
            UsbInterface intf = device.getInterface(0);
            if (!c.claimInterface(intf, true)) throw new IllegalStateException("claim");
            UsbEndpoint o = null, i = null;
            for (int k = 0; k < intf.getEndpointCount(); k++) {
                UsbEndpoint e = intf.getEndpoint(k);
                if (e.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
                if (e.getDirection() == UsbConstants.USB_DIR_OUT && o == null) o = e;
                if (e.getDirection() == UsbConstants.USB_DIR_IN && i == null) i = e;
            }
            if (o == null || i == null) {
                c.releaseInterface(intf);
                throw new IllegalStateException("endpoints");
            }
            connection = c;
            claimed = intf;
            out = o;
            in = i;
            if (!handshake()) {
                close();
                set(State.FAILED);
                return;
            }
            set(State.READY);
        } catch (RuntimeException e) {
            Log.i(TAG, "Blaster open failed: " + e.getMessage());
            if (c != null && connection == null) c.close();
            close();
            set(State.FAILED);
        }
    }

    private boolean handshake() {
        flush();
        byte[] buf = new byte[4096];
        for (int attempt = 0; attempt < 3; attempt++) {
            write(IrCodec.HELLO, 500);
            for (int r = 0; r < 5; r++) {
                int n = read(buf, 200);
                if (n >= 6 && IrCodec.startsWith(buf, n, IrCodec.HELLO)) {
                    variant = IrCodec.variant(buf, n, device.getProductId());
                    write(IrCodec.ACK, 500);
                    SystemClock.sleep(50);
                    flush();
                    Log.i(TAG, "Blaster ready " + model + (variant == IrCodec.D226 ? " D226" : " D552"));
                    return true;
                }
            }
        }
        Log.i(TAG, "No handshake reply from " + model);
        return false;
    }

    /** Learns one button: the result comes on the main thread. Sending or another learn cancels it. */
    void learn(LearnResult result) { learn(result, VIA_AUTO); }
    void learn(LearnResult result, int via) {
        if (toHub(via)) {
            if (hub.paired()) hub.learn(result);
            else post(result, null, "NOT_READY");
            return;
        }
        int mine = generation.incrementAndGet();
        cancelLearn.set(false);
        usb.execute(() -> {
            if (mine != generation.get()) {
                post(result, null, "CANCELLED");
                return;
            }
            if (connection == null) {
                post(result, null, "NOT_READY");
                return;
            }
            learning.set(true);
            main.post(() -> { for (Listener l : listeners) l.irChanged(); });
            try {
                int[] code = capture(mine, result);
                if (code == null) return;
                post(result, code, null);
            } finally {
                learning.set(false);
                main.post(() -> { for (Listener l : listeners) l.irChanged(); });
            }
        });
    }

    /** Stops a learn that's waiting for the remote. */
    void cancelLearn() {
        generation.incrementAndGet();
        cancelLearn.set(true);
        hub.cancelLearn();
    }

    /** One deliberate test. Arm USB before asking the hub to emit. No saved data or automatic retries. */
    void checkHub(IrCapture signal, java.util.function.BooleanSupplier active,
                  java.util.function.Consumer<String> done) {
        if (!usbReady() || !hubPaired() || isLearning() || sendQueued.get()) {
            main.post(() -> done.accept("Check both devices"));
            return;
        }
        int mine = generation.get();
        UsbDeviceConnection owner = connection;
        String address = hub.pairedAddress();
        long queued = SystemClock.elapsedRealtime();
        usb.execute(() -> {
            if (!active.getAsBoolean() || mine != generation.get() || !RemoteTap.fresh(queued)
                    || owner == null || connection != owner || !usbReady() || hub.isLearning()
                    || !learning.compareAndSet(false, true)) {
                main.post(() -> done.accept("Check both devices"));
                return;
            }
            cancelLearn.set(false);
            AtomicBoolean waiting = new AtomicBoolean(true);
            java.util.function.BooleanSupplier valid = () -> waiting.get() && active.getAsBoolean()
                    && mine == generation.get() && owner == connection && !cancelLearn.get()
                    && !address.isEmpty() && address.equals(hub.pairedAddress());
            var sent = new java.util.concurrent.CompletableFuture<String>();
            String status = "Check interrupted";
            try {
                Runnable armed = () -> {
                    SystemClock.sleep(120);
                    if (valid.getAsBoolean() && RemoteTap.fresh(queued)) {
                        hub.dispatch(signal.pulses(), signal.frequency(), valid, sent::complete);
                    } else sent.complete("Request expired");
                };
                int[] received = capture(mine, null, armed, valid);
                waiting.set(false);
                String failure = sent.get(800, java.util.concurrent.TimeUnit.MILLISECONDS);
                if (failure != null) status = failure;
                else if (received == null) status = "No complete signal";
                else status = signal.matchesOutput(received) ? "IR timings match" : "IR timings differ";
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } catch (Exception failed) {
                status = "Check incomplete";
            } finally {
                waiting.set(false);
                learning.set(false);
            }
            String outcome = status;
            main.post(() -> done.accept(outcome));
        });
    }

    private int[] capture(int mine, LearnResult result) {
        return capture(mine, result, null, () -> true);
    }

    private int[] capture(int mine, LearnResult result, Runnable armed, java.util.function.BooleanSupplier active) {
        flush();
        if (!active.getAsBoolean()) return null;
        int written = write(IrCodec.LEARN, 500);
        if (armed != null) {
            if (written != IrCodec.LEARN.length) {
                write(IrCodec.STOP, 500);
                return null;
            }
            try { armed.run(); }
            catch (RuntimeException failed) {
                write(IrCodec.STOP, 500);
                throw failed;
            }
        }
        byte[] buf = new byte[4096];
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int expected = -1;
        long deadline = SystemClock.elapsedRealtime() + (armed == null ? LEARN_MS : 5000L);
        String reason = null;
        while (true) {
            if (cancelLearn.get() || mine != generation.get() || !active.getAsBoolean()) {
                reason = "CANCELLED";
                break;
            }
            if (SystemClock.elapsedRealtime() >= deadline) {
                reason = expected < 0 ? "NO_SIGNAL" : "INCOMPLETE";
                break;
            }
            int n = read(buf, 250);
            if (n < 0 && connection == null) {
                reason = "NOT_READY";
                break;
            }
            if (n <= 0) continue;
            if (expected < 0) {
                if (n > 7 && IrCodec.startsWith(buf, n, IrCodec.LEARN)) {
                    expected = ((buf[4] & 0xFF) << 8) | (buf[5] & 0xFF);
                    data.write(buf, 6, n - 6);
                }
            } else {
                data.write(buf, 0, n);
            }
            if (expected >= 0 && data.size() >= expected) break;
        }
        write(IrCodec.STOP, 500);
        SystemClock.sleep(30);
        flush();
        if (reason != null) {
            post(result, null, reason);
            return null;
        }
        int[] code = IrCodec.parseLearn(data.toByteArray(), expected);
        if (code.length < 4) {
            post(result, null, "INCOMPLETE");
            return null;
        }
        if (armed == null) Log.i(TAG, "Learned " + code.length + " durations, " + IrCodec.length(code) / 1000 + " ms");
        return code;
    }

    private void post(LearnResult result, int[] code, String reason) {
        if (result == null) return;
        main.post(() -> {
            if (code != null) result.learned(code);
            else result.failed(reason);
        });
    }

    /**
     * Sends a code once. A send already waiting to go out stands for this one, so holding a button can't build a queue.
     * Stops a learn first.
     */
    void send(int[] code) { send(code, VIA_AUTO); }
    void send(int[] code, int via) { send(new IrCapture(code, 0), via); }
    void send(IrCapture capture, int via) { dispatch(capture, via, () -> true, ignored -> {}); }

    static final String USB_NO_REPLY = "USB sent · no reply";

    /** Completion reports the transport only. Neither emitter can confirm what the TV did. */
    void dispatch(IrCapture capture, int via, java.util.function.BooleanSupplier valid,
                  java.util.function.Consumer<String> done) {
        int[] code = capture == null ? null : capture.pulses();
        if (code == null || code.length < 2 || !valid.getAsBoolean()) { done.accept("No active IR request"); return; }
        if (toHub(via)) {
            if (hub.paired()) hub.dispatch(code, capture.frequency(), valid, done);
            else done.accept("Pair an IR hub first");
            return;
        }
        if (learning.get()) cancelLearn();
        if (!sendQueued.compareAndSet(false, true)) { done.accept("IR blaster busy"); return; }
        long queued = SystemClock.elapsedRealtime();
        UsbDeviceConnection owner = connection;
        usb.execute(() -> {
            sendQueued.set(false);
            String problem = "USB delivery unconfirmed";
            try {
                if (owner == null || owner != connection || !valid.getAsBoolean()
                        || !RemoteTap.fresh(queued, SystemClock.elapsedRealtime())) {
                    problem = "IR request expired or disconnected";
                    return;
                }
                // Ignore late replies from an earlier transfer.
                flush();
                if (!valid.getAsBoolean() || connection != owner) return;
                byte[] message = IrCodec.message(code, capture.frequency(), variant);
                for (byte[] frame : IrCodec.frames(message)) {
                    if (connection != owner || write(frame, 500) != frame.length) return;
                    SystemClock.sleep(2);
                }
                byte[] buf = new byte[256];
                int n = read(buf, 150);
                if (acknowledged(buf, n)) problem = null;
                else if (n <= 0 && connection == owner) problem = USB_NO_REPLY;
            } catch (RuntimeException unavailable) {
                problem = "USB delivery unconfirmed";
            } finally {
                if (problem != null) Log.i(TAG, problem);
                done.accept(problem);
            }
        });
    }

    static boolean acknowledged(byte[] reply, int n) {
        return reply != null && n >= 4 && n <= reply.length && IrCodec.startsWith(reply, n, IrCodec.fill(0xff));
    }

    private void flush() {
        byte[] buf = new byte[4096];
        for (int i = 0; i < 50 && read(buf, 10) > 0; i++) { /* drain */ }
    }

    private int write(byte[] data, int timeout) {
        UsbDeviceConnection c = connection;
        return c == null ? -1 : c.bulkTransfer(out, data, data.length, timeout);
    }

    private int read(byte[] buf, int timeout) {
        UsbDeviceConnection c = connection;
        return c == null ? -1 : c.bulkTransfer(in, buf, buf.length, timeout);
    }

    private void close() {
        UsbDeviceConnection c = connection;
        connection = null;
        if (c != null) {
            try {
                if (claimed != null) c.releaseInterface(claimed);
            } catch (RuntimeException ignored) { }
            c.close();
        }
        claimed = null;
        out = null;
        in = null;
    }
}
