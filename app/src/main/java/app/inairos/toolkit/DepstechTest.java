package app.inairos.toolkit;

import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.hardware.usb.UsbRequest;
import android.os.SystemClock;

import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** One manual preview for the exact 3301:200A profile. No forced driver detach. */
final class DepstechTest {
    static final String STOPPED = "Preview stopped";
    static final String DISPLAY_DELAY = "Image decoded too late for preview";
    static final String NO_ACCESS = "Check camera and USB access, then try again.";
    static final String CHANGED = "Camera changed. Reconnect and try again.";
    static final String FAILED = "Preview unavailable. Reconnect or use DEPSTECHCAM.";
    static final String COMPLETE = "Preview finished";
    private static final int TIMEOUT_MS = 250;
    private static final long DURATION_MS = 20_000L;
    private static final long RESUME_WINDOW_MS = 60_000L;
    // Renew only on a full validated device-information reply, never on a direct start.
    private static final long MODEL_WINDOW_MS = 300_000L;
    private static final long RESUME_BUDGET_MS = 1_400L;
    private static final long OPEN_INFO_MS = 4_000L;
    private static final long RESET_INFO_MS = 4_000L;

    // Both entry points hold the shared preview lock. Only a completed
    // manual preview with a full stop write and clean release can arm a
    // manual repeat. One short, write-free probe may defer it once.
    // Each page keeps its own Device until the owner or selection changes.
    // Never retain a page, device or raw descriptor through this hint.
    private record RecentStream(WeakReference<Device> selection, byte[] profile, long finished, boolean deferred, long modelUntil) {}
    private static RecentStream recent;
    // Both Pod and Settings take BUSY. Even a failed intervening attempt
    // invalidates the separate, one-use hint from a confirmed Pod release.
    private static final AtomicReference<Object> RUN = new AtomicReference<>();

    record Device(UsbDevice device, UsbInterface accessory, UsbEndpoint helloIn, UsbEndpoint helloOut,
                  UsbInterface idle, UsbInterface video, UsbEndpoint input, UsbEndpoint output) {
        boolean matches(Device now) {
            return now != null && device.getDeviceId() == now.device.getDeviceId()
                    && device.getDeviceName().equals(now.device.getDeviceName());
        }
    }

    /** The status hint uses fewer checks. Only the observed configuration can offer a test. */
    static Device find(UsbManager usb) {
        if (usb == null) return null;
        Device match = null;
        for (UsbDevice d : usb.getDeviceList().values()) {
            if (PodCameraHost.videoDevice(d)) return null;
            if (d.getVendorId() != 0x3301 || d.getProductId() != 0x200a) continue;
            if (match != null) return null;
            match = identify(d);
            if (match == null) return null;
        }
        return match;
    }

    // Also checked independently by the USB grant child against the current OS device.
    static Device identify(UsbDevice d) {
        if (d == null || d.getVendorId() != 0x3301 || d.getProductId() != 0x200a
            || d.getDeviceClass() != 239 || d.getDeviceSubclass() != 2 || d.getDeviceProtocol() != 1
                || d.getConfigurationCount() != 1 || d.getConfiguration(0).getId() != 1
                || d.getInterfaceCount() != 3) return null;
        UsbInterface idle = null, video = null;
        UsbInterface accessory = null;
        UsbEndpoint helloIn = null, helloOut = null;
        for (int i = 0; i < 3; i++) {
            UsbInterface face = d.getInterface(i);
            if (face.getId() == 0 && face.getAlternateSetting() == 0
                    && face.getInterfaceClass() == 255 && face.getInterfaceSubclass() == 240
                    && face.getInterfaceProtocol() == 0 && "iAP Interface".equals(face.getName())) {
                if (face.getEndpointCount() != 2) return null;
                for (int ep = 0; ep < 2; ep++) {
                    UsbEndpoint end = face.getEndpoint(ep);
                    if (end.getType() != 2 || end.getMaxPacketSize() != 512) return null;
                    if (end.getAddress() == 0x81) helloIn = end;
                    if (end.getAddress() == 0x01) helloOut = end;
                }
                accessory = face;
            } else if (face.getId() == 1 && "com.depstech.protocol".equals(face.getName())
                    && PodCameraController.matchesSupercamera(d.getVendorId(), d.getProductId(),
                    face.getInterfaceClass(), face.getInterfaceSubclass(), face.getInterfaceProtocol())) {
                if (face.getAlternateSetting() == 0 && face.getEndpointCount() == 0) idle = face;
                if (face.getAlternateSetting() == 1 && face.getEndpointCount() == 2) video = face;
            }
        }
        if (accessory == null || helloIn == null || helloOut == null || idle == null || video == null) return null;
        UsbEndpoint input = null, output = null;
        for (int i = 0; i < 2; i++) {
            UsbEndpoint ep = video.getEndpoint(i);
            if (ep.getType() != 2 || ep.getMaxPacketSize() != 512) return null;
            if (ep.getAddress() == 0x82) input = ep;
            if (ep.getAddress() == 0x02) output = ep;
        }
        if (input == null || output == null) return null;
        return new Device(d, accessory, helloIn, helloOut, idle, video, input, output);
    }

    // One screen owns this slot. Only the pending tap or the expiry task can
    // take its connection. Never keep a preview, surface, frame or activity here.
    private record Held(Device selection, UsbDeviceConnection connection, byte[] profile,
                        long modelUntil, long until, int lens, boolean uncertainLens) {
        boolean release() {
            try {
                // A persistent Pod hold can end because access was revoked.
                // Relinquish the claim without sending a new SET_INTERFACE.
                if (until != Long.MAX_VALUE) connection.setInterface(selection.idle);
                return connection.releaseInterface(selection.idle);
            } finally {
                connection.close();
            }
        }
    }

    static final class Standby {
        // BUSY serializes active trials. Keep the other page out while the
        // inactive owner is waiting or closing, even after the worker exits.
        private static final AtomicReference<Standby> OWNER = new AtomicReference<>();
        private final boolean pod;
        private Held waiting;
        private String releaseReason;
        private RecentStream recovery;
        private Object stoppedRun;
        private boolean resetOnly;

        // Keep only a single short-lived hint. A new manual preview on this
        // exact page must identify the camera again on the new connection.
        // The two settings taps must refer to the very same parked connection.
        // No binder or USB I/O while the standby lock is held.
        static Object releaseTarget(Device device) {
            Standby owner = OWNER.get();
            if (owner == null) return null;
            synchronized (owner) {
                return owner.held() && SystemClock.elapsedRealtime() < owner.waiting.until
                        && owner.waiting.selection.matches(device) ? owner.waiting : null;
            }
        }

        static boolean releaseTarget(Device device, Object expected) {
            Standby owner = OWNER.get();
            if (owner == null || expected == null) return false;
            synchronized (owner) {
                if (!owner.held() || owner.waiting != expected
                        || SystemClock.elapsedRealtime() >= owner.waiting.until
                        || !owner.waiting.selection.matches(device)) return false;
                if (owner.pod) return owner.confirmRelease();
                owner.clear("Confirmed");
                return true;
            }
        }

        synchronized boolean confirmRelease() {
            if (!pod || !held()) return false;
            Held item = waiting;
            clear("Confirmed");
            resetOnly = false;
            recovery = new RecentStream(new WeakReference<>(item.selection), item.profile,
                    SystemClock.elapsedRealtime(), true, 0);
            return true;
        }

        private synchronized RecentStream takeRecovery(Object previousRun, boolean reset) {
            RecentStream hint = previousRun != null && stoppedRun == previousRun
                    && resetOnly == reset ? recovery : null;
            recovery = null;
            return hint;
        }

        // Only the very next explicit Reset & test may use this evidence.
        // Carry the release's original expiry, never a cached model approval.
        private synchronized void allowResetProbe(Object run, RecentStream hint) {
            if (!pod || cancelled || run != RUN.get() || hint == null) return;
            stoppedRun = run;
            resetOnly = true;
            recovery = hint;
        }

        Standby() { this(false); }
        Standby(boolean pod) { this.pod = pod; }

        synchronized boolean held() {
            return !cancelled && waiting != null && OWNER.get() == this;
        }

        synchronized void monitor(BooleanSupplier access) {
            if (pod && held() && away == null) away = access;
        }

        private synchronized String takeReason() {
            String reason = releaseReason;
            releaseReason = null;
            return reason;
        }
        private boolean cancelled;
        // The page can go away after STOP. The guard contains application
        // services and the original selection, never a view or a trial.
        private BooleanSupplier away;
        private boolean settingsBack;
        private WeakReference<Object> podOwner;

        synchronized void leave(BooleanSupplier access, boolean settings) {
            if (cancelled) return;
            away = access;
            settingsBack = settings;
            notifyAll();
        }

        synchronized void leavePod(BooleanSupplier access, Object owner) {
            recovery = null;
            if (cancelled) return;
            podOwner = new WeakReference<>(owner);
            leave(access, false);
        }

        synchronized Device podReturn(Object owner, Device current) {
            if (podOwner == null || podOwner.get() != owner || cancelled || waiting == null
                    || OWNER.get() != this || SystemClock.elapsedRealtime() >= waiting.until
                    || !waiting.selection.matches(current)) return null;
            // Keep checking access even if the display sleeps on this page.
            podOwner = null;
            return waiting.selection;
        }

        private synchronized void returned() {
            away = null;
            podOwner = null;
            settingsBack = false;
        }

        // Only Settings Back can hand off an idle Settings lease. A Pod
        // hold stays with its own controller and exact helper identity.
        record Return(Standby standby, Device selection) {}

        static Return settingsReturn(Device device) {
            Standby owner = OWNER.get();
            if (owner == null) return null;
            synchronized (owner) {
                if (OWNER.get() != owner || !owner.settingsBack || owner.cancelled
                        || owner.waiting == null) return null;
                Held item = owner.waiting;
                if (SystemClock.elapsedRealtime() >= item.until || !item.selection.matches(device)) {
                    owner.clear();
                    return null;
                }
                owner.returned();
                return new Return(owner, item.selection);
            }
        }

        // Main thread. USB cleanup belongs to the waiting worker.
        void clear() { clear("Cancelled"); }

        synchronized void clear(String reason) {
            recovery = null;
            if (pod && held()) releaseReason = reason;
            cancelled = true;
            returned();
            notifyAll();
        }

        // A new user tap may arrive just as an old page relinquishes USB.
        // Wait only for a closing owner, never for a live hold. The caller
        // holds BUSY and rechecks page, device and access before opening.
        private synchronized void awaitRelease() throws End {
            if (OWNER.get() != this) return;
            if (!cancelled && waiting != null && SystemClock.elapsedRealtime() < waiting.until) return;
            notifyAll();
            long start = System.nanoTime();
            while (OWNER.get() == this) {
                long left = 250L - (System.nanoTime() - start) / 1_000_000L;
                if (left <= 0) return;
                try { wait(left); }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new End(BUSY);
                }
            }
        }

        private Held take() throws End {
            Standby owner = OWNER.get();
            if (owner != null) owner.awaitRelease();
            return claim();
        }

        private synchronized Held claim() throws End {
            Standby owner = OWNER.get();
            if (owner == null) {
                cancelled = false;
                return null;
            }
            if (owner != this && owner.pod)
                throw new End("USB held for the Pod. Use Diagnostics to release it for another app.");
            if (owner != this || cancelled || waiting == null) throw new End(BUSY);
            returned();
            Held current = waiting;
            waiting = null;
            OWNER.compareAndSet(this, null);
            notifyAll();
            return current;
        }

        private synchronized boolean offer(Held next) {
            if (cancelled || !OWNER.compareAndSet(null, this)) return false;
            recovery = null;
            stoppedRun = RUN.get();
            waiting = next;
            try {
                new Thread(() -> expire(next), "USB preview expiry").start();
                return true;
            } catch (RuntimeException | OutOfMemoryError unavailable) {
                waiting = null;
                OWNER.compareAndSet(this, null);
                return false;
            }
        }

        private void expire(Held item) {
            while (true) {
                BooleanSupplier guard;
                synchronized (this) {
                    if (waiting != item) return;
                    long left = item.until - SystemClock.elapsedRealtime();
                    if (cancelled || left <= 0) {
                        waiting = null;
                        returned();
                        break;
                    }
                    try {
                        wait(Math.min(1_000L, left));
                    } catch (InterruptedException stopped) {
                        // Pod shutdown uses clear() and notifyAll(). A stray
                        // interrupt is only an early wake for the access check.
                        if (!pod) {
                            Thread.currentThread().interrupt();
                            clear("Interrupted");
                        }
                    }
                    if (waiting != item) return;
                    guard = cancelled ? null : away;
                }
                // Never hold the page lock during Android service calls.
                if (guard != null) {
                    boolean ok;
                    try { ok = guard.getAsBoolean(); }
                    catch (RuntimeException unavailable) { ok = false; }
                    if (!ok) synchronized (this) {
                        if (waiting == item && away == guard) clear("Access lost");
                    }
                }
            }
            boolean released = false;
            try { released = item.release(); }
            catch (RuntimeException disconnected) { /* close() was still attempted */ }
            finally {
                synchronized (this) {
                    if (!released && recovery != null) {
                        recovery = null;
                        releaseReason = "Close failed";
                    }
                    OWNER.compareAndSet(this, null);
                    notifyAll();
                }
            }
        }
    }

    interface Frames extends SupercameraPackets.Sink {
        int decoded();
        int displayed();
        long displayedAt();
        // Explicit stop of a displayed preview. Page and permission loss
        // still invalidate the active supplier and abort all further writes.
        default void startingVideo() {}
        default boolean supportsLens() { return continuous(); }
        default void lensAvailable() {}
        default boolean takeLensRequest() { return false; }
        default void lensResult(boolean confirmed, boolean available) {}
        default boolean continuous() { return false; }
        default boolean stopRequested() { return false; }
    }

    static final String NO_GREETING = "No camera greeting";
    static final String RESTART_TIMEOUT = "Restart reply timed out";
    private static final String DIRECT_TIMEOUT = "Direct start timed out";
    private static final String BUSY = "Camera in use. Close other camera apps.";
    private static final byte[] HELLO = {(byte) 0xff, 0x55, 2, 0, (byte) 0xee, 0x10};
    private static final byte[] ANSWER = {(byte) 0xff, 0x55, (byte) 0xff, 0x55, (byte) 0xee, 0x10};
    private static final byte[] INFO = {(byte) 0xbb, (byte) 0xaa, 5, 0, 0};
    private static final byte[] START = {(byte) 0xbb, (byte) 0xaa, 6, 0, 0};
    private static final byte[] STARTED = {(byte) 0xbb, (byte) 0xaa, 6, 0, 0, 0};
    private static final byte[] STOP = {(byte) 0xbb, (byte) 0xaa, 8, 0, 0};
    private static final byte[] MODEL_HEADER = {(byte) 0xbb, (byte) 0xaa, 5, 0, 2, 0, 1};
    private static final byte[] MODEL_VENDOR = "DEPSTECH".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] MODEL_NAME = "UE130D".getBytes(StandardCharsets.US_ASCII);
    private static final int MODEL_PACKET = 512;
    private static final int MODEL_REPLY = 518;
    private static final int CONTROL_BYTES = 17_408;
    private static final int VIDEO_BYTES = 66_048;
    private final UsbManager usb;
    private final Device chosen;
    private final BooleanSupplier active;
    private final UsbDeviceConnection connection;
    private final Frames sink;
    private final PreviewHistory.Trial trial;
    private final ByteBuffer buffer = ByteBuffer.allocateDirect(VIDEO_BYTES);
    private final byte[] data = new byte[VIDEO_BYTES];
    private final long start = SystemClock.elapsedRealtime();
    private long deadline = start + 4_000L;
    private boolean greetingClaim, vendorClaim, streaming, pending;
    private boolean drainAttempted, resuming, resumed, dataOnClose;
    private byte[] profile;
    private boolean restarting, stopSent, released, shortProbe, tailFailed;
    private int passiveReads;
    // Observations only. Neither silence nor a matching record proves an acknowledgment.
    private enum StopCheck {
        NO_WAIT("No wait"), BRIEF("Brief"), OTHER("Other"), LATE("Late"), CANCEL("Cancel"),
        QUIET("Quiet"), MATCH("08"), SETTLED("Settled");

        final String label;
        StopCheck(String label) { this.label = label; }
    }
    private StopCheck stopCheck = StopCheck.NO_WAIT;
    private boolean direct, reused, kept, earlyStop, revalidate, recovering;
    private boolean cancelledEmpty;
    private boolean readingTimedInfo;
    private int modelPrefixBytes;
    private long releaseUntil = Long.MAX_VALUE;
    private long resetInfoUntil;
    private String releaseReason;
    private long modelUntil, stopDeadline;
    private long firstComplete = -1, lastShownAt;
    private UsbRequest request;
    private String stage = "Camera setup";

    static String run(UsbManager usb, Device chosen, BooleanSupplier active, Frames sink,
                      PreviewHistory.Trial trial, Standby standby) {
        Object run = new Object();
        Object previousRun = RUN.getAndSet(run);
        RecentStream previous = recent;
        recent = null;
        Held held = null;
        UsbDeviceConnection connection = null;
        DepstechTest session = null;
        String result = null;
        try {
            RecentStream recovery = null;
            if (standby != null) {
                held = standby.take();
                recovery = standby.takeRecovery(previousRun, trial.reset);
                if (trial.reset || recovery != null) previous = recovery;
            }
            if (!active.getAsBoolean() || !chosen.matches(find(usb))) return CHANGED;
            if (!usb.hasPermission(chosen.device)) return NO_ACCESS;
            if (held != null && (trial.reset || held.selection != chosen
                    || SystemClock.elapsedRealtime() >= held.until)) {
                Held old = held;
                held = null;
                old.release();
                previous = null;
            }
            connection = held == null ? usb.openDevice(chosen.device) : held.connection;
            if (connection == null) return NO_ACCESS;
            session = new DepstechTest(usb, chosen, active, sink, connection, trial);
            if (standby != null) session.releaseReason = standby.takeReason();
            session.recovering = held == null && recovery != null;
            result = held == null ? session.preview(trial.reset, previous) : session.restartHeld(held);
        } catch (End ended) {
            return ended.getMessage();
        } finally {
            if (session != null) session.close(COMPLETE.equals(result) ? standby : null);
            else if (held != null) held.release();
            else if (connection != null) connection.close();
        }
        if (session.stalled && COMPLETE.equals(result)) return "Video stalled";
        if (session.kept) return session.earlyStop ? STOPPED : result;
        if (RESTART_TIMEOUT.equals(result) || (trial.openInfoAt >= 0 && "Camera info timed out".equals(result))) {
            boolean measured = trial.reset || trial.openInfoAt >= 0;
            if (session.pending) return measured ? "Model cancel unconfirmed" : "Restart cancel unconfirmed";
            if (session.dataOnClose) {
                if (measured) return trial.infoCancelAccepted ? "Model read cancelled" : "Model read finished late";
                return "Restart info arrived late";
            }
            if (session.modelPrefixBytes != 0) return "Model tail timed out";
        }
        if (RESTART_TIMEOUT.equals(result)) {
            if (!trial.reset && trial.pod && session.recovering && session.cancelledEmpty
                    && session.released && standby != null && active.getAsBoolean()
                    && chosen.matches(find(usb)) && usb.hasPermission(chosen.device)) {
                standby.allowResetProbe(run, previous);
            }
            if (trial.reset) return trial.infoBudget < RESET_INFO_MS
                    ? "Reset reply window short" : "No model reply after reset";
        }
        if (DIRECT_TIMEOUT.equals(result)) {
            if (session.pending) return "Direct cancel pending";
            if (session.dataOnClose) return "Direct reply late";
        }
        if (session.stopSent && !session.released) trial.stage = "Release unconfirmed";
        if (!trial.reset && session.released && session.profile != null && active.getAsBoolean()
                && chosen.matches(find(usb)) && usb.hasPermission(chosen.device)) {
            long now = SystemClock.elapsedRealtime();
            if (session.stopSent && !session.tailFailed && COMPLETE.equals(result) && sink.displayed() > 0) {
                StopCheck observed = session.stopCheck;
                trial.stage += " · " + observed.label;
                recent = new RecentStream(new WeakReference<>(chosen), session.profile, now, false,
                        session.cleanStop() ? session.modelUntil : 0);
            } else if (session.shortProbe && previous != null && !previous.deferred
                    && now - previous.finished <= RESUME_WINDOW_MS) {
                // No command was written. Preserve the original selection and expiry for one new tap.
                recent = new RecentStream(previous.selection, previous.profile, previous.finished, true, 0);
            }
        }
        return session.earlyStop && COMPLETE.equals(result) ? STOPPED : result;
    }

    private DepstechTest(UsbManager usb, Device chosen, BooleanSupplier active, Frames sink,
                         UsbDeviceConnection connection, PreviewHistory.Trial trial) {
        this.usb = usb;
        this.chosen = chosen;
        this.active = active;
        this.sink = sink;
        this.trial = trial;
        trial.stage = "USB opened";
        this.connection = connection;
    }

    private static final class End extends Exception {
        End(String message) { super(message); }
    }

    private void check() throws End {
        if (!active.getAsBoolean()) throw new End(STOPPED);
        if (!chosen.matches(find(usb))) throw new End(CHANGED);
        if (!usb.hasPermission(chosen.device)) throw new End(NO_ACCESS);
        if (!active.getAsBoolean()) throw new End(STOPPED);
    }

    private int timeout() throws End {
        check();
        long left = deadline - SystemClock.elapsedRealtime();
        if (left <= 0) {
            if (!trial.reset && "Camera info".equals(stage) && trial.openInfoAt < 0)
                throw new End("Camera info not sent");
            throw new End(stage + " timed out");
        }
        return (int) Math.min(left, TIMEOUT_MS);
    }

    private void configuration(boolean initial) throws End {
        // Only the initial read-only GET_CONFIGURATION can retry. An actual
        // configuration value is authoritative, including zero (unconfigured).
        for (int attempt = 0; ; attempt++) {
            int count = connection.controlTransfer(0x80, 8, 0, 0, data, 1, timeout());
            check();
            if (count == 1) {
                if (data[0] == 1) return;
                if (data[0] == 0) throw new End("USB not configured");
                throw new End("Unexpected USB configuration");
            }
            if (initial && count <= 0 && attempt == 0 && !greetingClaim
                    && deadline - SystemClock.elapsedRealtime() > 100L) {
                SystemClock.sleep(80L);
                continue;
            }
            if (count < 0) throw new End("USB config read failed");
            if (count == 0) throw new End("Empty USB config reply");
            throw new End("Unexpected USB configuration");
        }
    }

    private void claim(boolean greeting) throws End {
        timeout();
        if (!connection.claimInterface(greeting ? chosen.accessory : chosen.idle, false))
            throw new End(BUSY);
        if (greeting) greetingClaim = true;
        else vendorClaim = true;
    }

    private void releaseGreeting() throws End {
        // A failed release is ambiguous. Close the handle instead of retrying it.
        greetingClaim = false;
        if (!connection.releaseInterface(chosen.accessory))
            throw new End("USB release failed");
    }

    /** Separate user action only. Both interfaces must be idle and claimable without force. */
    private void resetOnce() throws End {
        stage = "Camera reset";
        claim(true);
        claim(false);
        byte[] profile = connection.getRawDescriptors();
        if (profile == null || profile.length < 18) throw new End(CHANGED);
        int fd = connection.getFileDescriptor();
        if (fd < 0 || !UvcStream.load()) throw new End("Camera reset unavailable");
        timeout();
        // A reset may drop either claim. Once the call begins, only closing
        // this handle can safely dispose of any unverified pre-reset claims.
        greetingClaim = vendorClaim = false;
        // An in-flight kernel reset cannot be undone. Stop prevents every subsequent command.
        try {
            trial.resetState = "Reset uncertain";
            long began = SystemClock.elapsedRealtime();
            if (UvcStream.resetDevice(fd) != 0) {
                trial.resetState = "Reset failed";
                throw new End("Camera reset failed");
            }
            trial.resetMs = SystemClock.elapsedRealtime() - began;
            trial.resetState = "Reset OK";
        } catch (UnsatisfiedLinkError missing) {
            trial.resetState = "Reset unavailable";
            throw new End("Camera reset unavailable");
        }
        check();
        if (connection.getFileDescriptor() != fd || !Arrays.equals(profile, connection.getRawDescriptors()))
            throw new End(CHANGED);
        configuration(false);
        trial.stage = "Reset verified";
        // Verify both interfaces on this same handle without detaching a driver.
        // Keep the video interface idle until the fresh greeting is answered.
        claim(true);
        claim(false);
        timeout();
        if (connection.getFileDescriptor() != fd || !Arrays.equals(profile, connection.getRawDescriptors()))
            throw new End(CHANGED);
        trial.stage = "USB reclaimed";
    }

    private void send(UsbEndpoint endpoint, byte[] command) throws End {
        int limit = timeout();
        // On the reset fallback, reserve a full reply window even if the
        // model request write takes its entire allowance.
        if (trial.reset && restarting && command == INFO
                && deadline - SystemClock.elapsedRealtime() < 2_000L + TIMEOUT_MS)
            throw new End("Reset probe expired");
        if (command == START && direct) {
            long before = SystemClock.elapsedRealtime();
            if (before >= deadline) throw new End("Direct start expired");
            try { write(endpoint, command, limit); }
            finally { trial.writeMs = SystemClock.elapsedRealtime() - before; }
        } else {
            write(endpoint, command, limit);
        }
    }

    private void write(UsbEndpoint endpoint, byte[] command, int milliseconds) throws End {
        int written = transfer(endpoint, command, milliseconds);
        if (written != command.length) throw new End(stage + " write failed");
    }

    private int transfer(UsbEndpoint endpoint, byte[] command, int milliseconds) {
        return connection.bulkTransfer(endpoint, command, command.length, milliseconds);
    }

    private void reader(UsbEndpoint endpoint) throws End {
        timeout();
        request = new UsbRequest();
        if (!request.initialize(connection, endpoint)) throw new End(stage + " unavailable");
    }

    private boolean queueRead(int size) {
        if (pending) return false;
        buffer.clear();
        buffer.limit(size);
        if (!request.queue(buffer)) return false;
        pending = true;
        return true;
    }

    // One outstanding read. A short poll timeout leaves that same request queued.
    private int read(int size) throws End {
        return read(size, deadline);
    }

    private int read(int size, long waitUntil) throws End {
        return readInto(size, waitUntil, 0);
    }

    private int readInto(int size, long waitUntil, int offset) throws End {
        check();
        if (size == VIDEO_BYTES && sink.stopRequested()) return -1;
        if (SystemClock.elapsedRealtime() >= waitUntil) return -1;
        if (!queueRead(size)) throw new End(stage + " queue failed");
        if (readingTimedInfo) trial.infoQueued = true;
        while (true) {
            if (!active.getAsBoolean()) throw new End(STOPPED);
            if (size == VIDEO_BYTES && sink.stopRequested()) return -1;
            long left = waitUntil - SystemClock.elapsedRealtime();
            if (left <= 0) {
                if (size != VIDEO_BYTES || waitUntil != deadline || !extendVideo()) return -1;
                waitUntil = deadline;
                continue; // the original request is still pending
            }
            try {
                if (connection.requestWait(Math.min(left, 100L)) != request)
                    throw new End(stage + " read failed");
                pending = false;
                if (readingTimedInfo) {
                    trial.infoBytes = offset + buffer.position();
                    readingTimedInfo = false;
                }
                check();
                if (SystemClock.elapsedRealtime() > deadline && !(size == VIDEO_BYTES && extendVideo())) {
                    // A final video completion can cross the natural cutoff.
                    // Never deliver that buffer or turn it into a late control reply.
                    if (size == VIDEO_BYTES && (deadline == videoEnd()
                            || (ordinaryVideo() && trial.progress.shown >= 0))) return -1;
                    throw new End(stage + " arrived late");
                }
                int count = buffer.position();
                if (count <= 0 || count > size) throw new End(stage + " read failed");
                buffer.flip();
                buffer.get(data, offset, count);
                return count;
            } catch (TimeoutException poll) {
                check();
            }
        }
    }

    private boolean matches(int offset, byte[] expected) {
        for (int i = 0; i < expected.length; i++) if (data[offset + i] != expected[i]) return false;
        return true;
    }

    private byte[] profileDigest() {
        byte[] raw = connection.getRawDescriptors();
        if (raw == null || raw.length < 18) return null;
        try {
            return MessageDigest.getInstance("SHA-256").digest(raw);
        } catch (NoSuchAlgorithmException unavailable) {
            return null;
        }
    }

    private void prepareGreeting(boolean select) throws End {
        timeout();
        if (select && !connection.setInterface(chosen.accessory))
            throw new End("Greeting interface unavailable");
        reader(chosen.helloIn);
    }

    private String preview(boolean reset, RecentStream previous) throws End {
        configuration(true);
        trial.stage = !reset && releaseReason != null ? "USB configured · " + releaseReason : "USB configured";
        if (reset) resetOnce();
        stage = "Camera greeting";
        if (!greetingClaim) claim(true);
        // Interface 0 has only alternate 0. On a confirmed Pod release, check
        // the new handle before deciding whether to reselect that setting.
        boolean afterRelease = !reset && recovering;
        if (!afterRelease) prepareGreeting(true);
        if (!reset || recovering) profile = profileDigest();
        boolean probe = (!reset || recovering) && previous != null && previous.selection.get() == chosen
                && profile != null && Arrays.equals(previous.profile, profile)
                && start >= previous.finished && start - previous.finished <= RESUME_WINDOW_MS
                && (!afterRelease || SystemClock.elapsedRealtime() - previous.finished < RESUME_WINDOW_MS);
        recovering &= probe;
        // Always listen. A real greeting still takes the full handshake path.
        if (afterRelease) prepareGreeting(!recovering);
        // Reserve time for video, but accept a greeting returned by the last
        // poll while still inside the original first-picture deadline.
        long greeting = SystemClock.elapsedRealtime();
        int n;
        try {
            n = probe && !reset ? read(HELLO.length, deadline - RESUME_BUDGET_MS) : read(HELLO.length);
        } finally {
            if (reset) {
                trial.setupMs = greeting - start - trial.resetMs;
                trial.greetingMs = SystemClock.elapsedRealtime() - greeting;
            }
        }
        if (n < 0) {
            check();
            if (probe && pending && drainEmpty()) {
                if (reset) {
                    // Give a released, already initialized camera one chance to
                    // identify itself on video IN after a wholly silent greeting.
                    // No new reset, unsolicited data, cached START or write retry.
                    // Keep the original eligibility and write cutoff. Only the
                    // outstanding model read may use the extra two seconds.
                    long expires = previous.finished + RESUME_WINDOW_MS;
                    deadline = Math.min(start + 7_000L, expires);
                    resetInfoUntil = Math.min(start + 9_000L, expires);
                    if (deadline - SystemClock.elapsedRealtime() < 2_000L + TIMEOUT_MS)
                        return "Reset probe expired";
                    if (!Arrays.equals(profile, profileDigest())) return CHANGED;
                    trial.stage = "Reset probe";
                } else if (recovering) {
                    releaseUntil = previous.finished + RESUME_WINDOW_MS;
                    deadline = Math.min(deadline, releaseUntil);
                    trial.stage = "Checking released USB";
                }
                modelUntil = previous.modelUntil;
                return resumeVideo();
            }
            return reset ? "No greeting after reset" : NO_GREETING;
        }
        if (n != HELLO.length || !matches(0, HELLO)) return "Unexpected camera greeting";
        recovering = false;
        trial.stage = "Greeting read";
        if (!reset) {
            // Only a timely, validated greeting earns a setup allowance.
            // The greeting itself and all reset paths keep their deadlines.
            long now = SystemClock.elapsedRealtime();
            if (now > deadline) return "Camera greeting arrived late";
            trial.greetingAt = now - start;
            deadline = Math.min(start + 5_000L, Math.max(deadline, now + 1_000L));
        }
        request.close();
        request = null;
        send(chosen.helloOut, ANSWER);
        trial.stage = "Greeting answered";
        releaseGreeting();

        selectVideo();
        return startVideo();
    }

    private void selectVideo() throws End {
        stage = "Camera info";
        if (!vendorClaim) claim(false);
        timeout();
        if (!connection.setInterface(chosen.video)) throw new End("Video interface unavailable");
        streaming = true;
        reader(chosen.input);
    }

    // Only the confirmed-release probe can repeat INFO. It shares the
    // original read deadline. A fresh greeting still gets one request.
    private int readModelInfo(boolean opening) throws End {
        long sent = SystemClock.elapsedRealtime();
        if (opening) {
            trial.openInfoAt = sent - start;
            if (recovering) trial.stage = "Recovery info · No reselect";
            deadline = Math.min(Math.min(sent + OPEN_INFO_MS, start + 8_000L), releaseUntil);
            if (sent >= deadline) throw new End("Model request expired");
        } else {
            trial.stage = trial.reset ? "Model requested" : "Restart info sent at " + (sent - start) + " ms";
            check();
            if (sent >= deadline) throw new End("Restart request sent late");
            deadline = trial.reset ? Math.min(sent + RESET_INFO_MS, resetInfoUntil)
                    : Math.min(sent + 2_000L, start + 5_000L);
        }
        trial.infoBudget = deadline - sent;
        if (opening && recovering && trial.infoBudget < OPEN_INFO_MS)
            trial.stage = "Recovery info · Limited";
        readingTimedInfo = opening || trial.reset;
        try {
            if (trial.pod && (opening || (restarting && trial.reset && recovering))) {
                boolean retry = opening && recovering && restarting && !trial.reset
                        && trial.infoBudget == OPEN_INFO_MS;
                return readPodModel(retry ? sent + 1_000L : deadline);
            }
            return read(CONTROL_BYTES);
        } finally {
            trial.infoWait = SystemClock.elapsedRealtime() - sent;
        }
    }

    // A full packet can stay buffered on a larger read until cancellation.
    // The first packet and its six-byte tail share the same outer deadline.
    private int readPodModel(long firstWait) throws End {
        int first = read(MODEL_PACKET, firstWait);
        if (first < 0 && firstWait < deadline && pending) {
            // One silent, confirmed-release request only. A partial reply,
            // uncertain cancellation or changed attachment ends this attempt.
            if (!drainEmpty()) throw new End("Model cancel unconfirmed");
            closeReader();
            check();
            if (!Arrays.equals(profile, profileDigest())) throw new End(CHANGED);
            reader(chosen.input);
            if (deadline - SystemClock.elapsedRealtime() < 2_000L + TIMEOUT_MS)
                throw new End("Model window short");
            trial.infoQueued = false;
            trial.stage = "Recovery info · Retry";
            send(chosen.output, INFO);
            trial.repeatedInfo = true;
            first = read(MODEL_PACKET);
        }
        if (first != MODEL_PACKET || !modelIdentity(true)) return first;
        modelPrefixBytes = first;
        if (recovering && !trial.reset) {
            // Measure from the original INFO, including any retry. Never extend its deadline.
            trial.prefixMs = SystemClock.elapsedRealtime() - (deadline - trial.infoBudget);
        }
        stage = "Model tail";
        trial.stage = "Model 512 · Need 6 B";
        trial.infoQueued = false;
        readingTimedInfo = true;
        // Allow a whole packet so a longer reply is detected, never truncated to six.
        int tail = readInto(MODEL_PACKET, deadline, first);
        if (tail < 0) return -1;
        // The two reads form one model response. Its last six bytes can look
        // like a control message. Record the shape only, never use it as an
        // acknowledgement. START still needs its own subsequent read.
        if (tail == MODEL_REPLY - first) {
            if (matches(first, STARTED)) trial.modelTail = "06";
            else if (matches(first, HELLO)) trial.modelTail = "Hello";
            else if (matches(first, ANSWER)) trial.modelTail = "Reply";
            else if (matches(first, STOP) && data[first + STOP.length] == 0) trial.modelTail = "08";
        }
        return first + tail;
    }

    private boolean modelIdentity(boolean requireTerminators) {
        return matches(0, MODEL_HEADER) && matches(7, MODEL_VENDOR) && matches(23, MODEL_NAME)
                && (!requireTerminators || (data[15] == 0 && data[29] == 0));
    }

    private String startVideo() throws End {
        // Only a quiet manual repeat after a clean stop can use the paired
        // video connect command directly. Never fall through from an INFO timeout.
        direct = restarting && !recovering && modelUntil > SystemClock.elapsedRealtime();
        int n;
        // Never send a direct START on an expired identification. Only the
        // same claimed Pod handle may recheck INFO on a new manual tap.
        if (reused && !direct && !revalidate) return "Held USB expired";
        if (!direct) {
            stage = restarting ? "Restart info" : "Camera info";
            boolean opening = !trial.reset && (!restarting || recovering);
            send(chosen.output, INFO);
            n = opening || restarting ? readModelInfo(opening) : read(CONTROL_BYTES);
            if (n < 0) return restarting ? RESTART_TIMEOUT : "Camera info timed out";
            if (n != MODEL_REPLY || !modelIdentity(opening || (trial.reset && restarting)))
                return "Unexpected camera info";

            // Even a last-poll reply leaves a second for START and the first
            // picture. Diagnostics retain the original 20-second limit.
            if (opening) {
                long now = SystemClock.elapsedRealtime();
                if (now > deadline) return "Model reply expired";
                long original = start + (recovering ? 6_000L : 4_000L);
                deadline = Math.min(releaseUntil, Math.min(start + 9_000L, Math.max(original, now + 1_000L)));
                trial.openInfoVerified = true;
            } else if (restarting) {
                deadline = start + (trial.reset ? 8_000L : 6_000L);
                if (trial.reset) {
                    long now = SystemClock.elapsedRealtime();
                    if (now > resetInfoUntil) return "Model reply expired";
                    deadline = Math.min(start + 10_000L, Math.max(deadline, now + 1_000L));
                }
            }
            modelUntil = SystemClock.elapsedRealtime() + MODEL_WINDOW_MS;
            // Only trust lens metadata from a complete, identified UE130D reply.
            lens = !trial.reset && sink.supportsLens() && modelIdentity(true)
                    && data[80] == 2 && (data[100] & 2) != 0 && (data[81] == 0 || data[81] == 1)
                    ? data[81] : -1;
            trial.stage = "Info verified";
        }
        // Both queries can receive replies. Only an exact copy of this
        // verified model is skippable, once, before the independent START ACK.
        byte[] verifiedModel = trial.repeatedInfo ? Arrays.copyOf(data, MODEL_REPLY) : null;
        stage = direct ? "Direct start" : "Video start";
        if (direct) {
            trial.stage = "Direct start";
            deadline = Math.min(deadline, modelUntil);
        }
        sink.startingVideo();
        if (direct && idleStop()) return parkIdle();
        send(chosen.output, START);
        if (direct) {
            long sent = SystemClock.elapsedRealtime();
            trial.stage = reused ? "Held start sent" : "Direct start sent";
            check();
            if (sent >= deadline) throw new End("Direct start sent late");
            deadline = Math.min(sent + 2_000L, start + 5_000L);
            trial.replyBudget = deadline - sent;
            try { n = read(CONTROL_BYTES); }
            finally { trial.replyMs = SystemClock.elapsedRealtime() - sent; }
        } else {
            n = read(CONTROL_BYTES);
            if (verifiedModel != null && n == MODEL_REPLY && matches(0, verifiedModel)) {
                trial.duplicateInfo = true;
                n = read(CONTROL_BYTES);
            }
        }
        if (n < 0) return direct ? DIRECT_TIMEOUT : "Video start timed out";
        if (n != STARTED.length || !matches(0, STARTED)) return "Unexpected video reply";
        if (direct) deadline = start + 6_000L;
        trial.stage = reused ? "Held video started" : direct ? "Direct video started" : restarting ? "Video restarted" : "Video started";
        stage = "Video";
        return video(0);
    }

    // Only an empty completion of our own cancelled request is safe to
    // replace. Late bytes must never be consumed as a protocol reply.
    private boolean drainEmpty() throws End {
        drainAttempted = true;
        boolean cancelled = request.cancel();
        try {
            if (connection.requestWait(150) != request) return false;
            pending = false;
        } catch (TimeoutException ignored) {
            return false;
        }
        check();
        if (buffer.position() != 0) throw new End(stage + " arrived late");
        return cancelled;
    }

    private void closeReader() {
        request.close();
        request = null;
        drainAttempted = false;
    }

    private String restartHeld(Held held) throws End {
        vendorClaim = streaming = reused = true;
        trial.stage = "Checking held USB";
        deadline = Math.min(deadline, held.until);
        stage = "Held USB";
        timeout();
        profile = held.profile;
        modelUntil = held.modelUntil;
        lens = held.lens;
        uncertainLens = held.uncertainLens;
        revalidate = held.until == Long.MAX_VALUE;
        if (!Arrays.equals(profile, profileDigest())) return CHANGED;
        reader(chosen.input);
        return probeVideo();
    }

    private String resumeVideo() throws End {
        closeReader();
        releaseGreeting();
        selectVideo();
        return probeVideo();
    }

    private String probeVideo() throws End {
        stage = "Video resume";
        trial.stage = trial.reset ? "Reset probe" : recovering ? "Released USB probe" : "Checking for video";
        // Preserve the passive path if ANY bytes arrive. Do not issue a
        // command over a live or unrecognized stream.
        int first = read(VIDEO_BYTES, Math.min(deadline, SystemClock.elapsedRealtime() + 250L));
        // Data left on the retained pipe has no trustworthy new frame boundary.
        if ((reused || recovering) && first >= 0) return "Data before restart";
        if (first > 0) {
            resuming = true;
            return video(first);
        }
        if (trial.reset && !pending) return "Reset probe expired";
        // Before any command, a stopped Pod reopen can give back the still-idle connection.
        if (!pending && idleStop()) return parkIdle();
        if (!pending) return reused ? "Held USB expired" : NO_GREETING;
        // Keep observing IN during descriptor verification. A completion racing
        // this check must be reaped empty before either new command can be sent.
        check();
        if (!Arrays.equals(profile, profileDigest())) throw new End(CHANGED);
        if (!drainEmpty()) {
            if (trial.reset) return "Reset read unconfirmed";
            return reused ? "Held read unconfirmed" : NO_GREETING;
        }
        closeReader();
        check();
        if (idleStop()) return parkIdle();
        if (trial.reset && deadline - SystemClock.elapsedRealtime() < 2_000L + TIMEOUT_MS)
            return "Reset probe expired";
        if (deadline - SystemClock.elapsedRealtime() < 500L) return reused ? "Held USB expired" : NO_GREETING;
        reader(chosen.input);
        // A new manual request, never a retry of an uncertain write.
        // Both paths require the exact start reply on this connection.
        restarting = true;
        return startVideo();
    }

    private boolean parked, stoppedBeforePicture;

    private boolean idleStop() {
        return reused && trial.pod && !trial.reset && sink.continuous() && sink.stopRequested();
    }

    private String parkIdle() throws End {
        check();
        if (pending || !Arrays.equals(profile, profileDigest())) throw new End(CHANGED);
        if (request != null) closeReader();
        earlyStop = parked = true;
        return COMPLETE;
    }

    private boolean stalled;

    private boolean ordinaryVideo() {
        return trial.pod && sink.continuous() && !trial.reset && !resuming
                && streaming && vendorClaim && !greetingClaim && profile != null && !stopSent;
    }

    private boolean extendVideo() {
        if (!trial.progress.extend(SystemClock.elapsedRealtime(), deadline,
                ordinaryVideo() && !sink.stopRequested(), waitingForPicture)) return false;
        deadline += PreviewProgress.GRACE_MS;
        return true;
    }

    private String finishVideo() throws End {
        if (trial.reset || resuming) return COMPLETE;
        // Natural end or an explicit Stop while the acknowledged preview is still current.
        // The observed OUT stop can coexist with the final pending IN.
        // Never retry, even if the transport cannot confirm all five bytes.
        // No pictures are decoded or shown during teardown.
        stage = "Video stop";
        check();
        long now = SystemClock.elapsedRealtime();
        // A stall near the end can share the exact same deadline as a
        // healthy preview. Do not start a new write on stale evidence.
        if (now - 100L > videoEnd()) return "Video stalled";
        if (now - lastShownAt > 1_000L) {
            trial.progress.stalled(now);
            // No write to a silent or uncertain device. A freshly decoded
            // image proves activity even if presentation stopped advancing.
            if (!ordinaryVideo() || waitingForPicture || !trial.progress.liveImage(now))
                return "Video stalled";
        }
        write(chosen.output, STOP, 100);
        // Start the drain budget at write completion, even when the last frame ran late.
        long until = SystemClock.elapsedRealtime() + 100L;
        // From completion of STOP: 100 ms drain, 150 ms reap, one 100 ms
        // quiet check only for late data, and at most 150 ms for its reap.
        stopDeadline = until + 400L;
        stopSent = true;
        trial.stage = reused ? "Reuse stop sent" : direct ? "Direct stop sent" : restarting ? "Restarted, stop sent" : "Video stop sent";
        try {
            tailFailed = !discardStopTail(until);
        } catch (IllegalArgumentException | IllegalStateException unavailable) {
            tailFailed = true;
        }
        if (tailFailed) trial.stage = "Stop sent, check failed";
        return COMPLETE;
    }

    // A candidate type 08 control record is six bytes, at an exact packet
    // boundary after zero or more complete type 0A blocks from one picture.
    // Check framing only. Never scan image content or treat length as proof.
    private boolean matchesStopPattern(int count) {
        int end = count - 6;
        if (end < 0 || end % 512 != 0) return false;
        for (int i = 0; i < STOP.length; i++) {
            if (buffer.get(end + i) != STOP[i]) return false;
        }
        if (buffer.get(end + 5) != 0) return false;
        for (int i = 0; i < end; i += 512) {
            if (buffer.get(i) != (byte) 0xaa || buffer.get(i + 1) != (byte) 0xbb
                    || buffer.get(i + 2) != 10 || buffer.get(i + 3) != (byte) 0xfb
                    || buffer.get(i + 4) != 1 || buffer.get(i + 5) != buffer.get(5)
                    || buffer.get(i + 6) != buffer.get(6) || (buffer.get(i + 6) & 255) > 1
                    || buffer.get(i + 7) != 0) return false;
        }
        return true;
    }

    // A final transfer can follow the stop write. Reap the existing read first.
    // Discard at most three completions. A returned zero-length transfer is an
    // observation, not a quiet timeout. Leave a timeout for close() to cancel.
    private boolean discardStopTail(long until) throws End {
        boolean candidate = false;
        while (trial.stopReads < 3) {
            check();
            if (SystemClock.elapsedRealtime() >= until) return true;
            if (!pending && !queueRead(VIDEO_BYTES)) return false;
            long left = until - SystemClock.elapsedRealtime();
            if (left <= 0) return true;
            try {
                if (connection.requestWait(left) != request) return false;
                pending = false;
            } catch (TimeoutException empty) {
                // Require a full wait and a confirmed empty cancel in close().
                // With no record, reserve at least 75 of the 100 ms for the read.
                boolean waited = SystemClock.elapsedRealtime() >= until;
                if (trial.stopReads == 0) {
                    stopCheck = waited && left >= 75L ? StopCheck.QUIET : StopCheck.BRIEF;
                } else if (candidate) {
                    stopCheck = waited && left >= 25L ? StopCheck.MATCH : StopCheck.BRIEF;
                }
                return true;
            }
            check();
            int count = buffer.position();
            if (count < 0 || count > VIDEO_BYTES) return false;
            trial.stopReads++;
            trial.lastStopBytes = count;
            candidate = trial.stopReads == 1 && matchesStopPattern(count);
            stopCheck = candidate ? StopCheck.BRIEF : StopCheck.OTHER;
            if (count == 0) return true;
        }
        return true;
    }

    // Only normal, visible camera sessions opt in. Start, stall and stop deadlines stay bounded.
    private long videoEnd() {
        return !trial.reset && sink.continuous() ? Long.MAX_VALUE : start + DURATION_MS;
    }

    // Confined to the existing USB worker. Never infer a target from a tap, a timed-out
    // command, or a previous device. Only a clean hold carries the current index forward.
    private int lens = -1, requestedLens = -1, discardFrames;
    private long replyUntil, selectAt;
    private final byte[] reply = new byte[9];
    private int replyBytes, displayBaseline;
    private boolean offeredPicture;
    // After a full select write, lens is a return target reference until the camera confirms it.
    // It never proves which picture the user sees. Only another explicit tap can send a select.
    private boolean waitingForPicture, uncertainLens;

    private void switchLens(DepstechFrames packets) throws End {
        int limit = timeout(); // Revalidate session, device and USB grant immediately before OUT.
        if (sink.stopRequested()) return;
        requestedLens = 1 - lens;
        lens = -1;
        uncertainLens = true;
        trial.lensNote = " · Lens ?";
        trial.lensEvidence = "Switch to " + requestedLens + " · No verified reply";
        displayBaseline = sink.displayed();
        offeredPicture = false;
        replyBytes = 0;
        packets.discard();
        byte[] select = {(byte) 0xbb, (byte) 0xaa, 0x0b, 0, 2, (byte) requestedLens, 8, 0};
        int written;
        try { written = transfer(chosen.output, select, limit); }
        catch (RuntimeException uncertain) { written = -1; }
        // No retries after an uncertain OUT. Keep reading the same stream either way.
        long now = SystemClock.elapsedRealtime();
        deadline = Math.min(videoEnd(), now + 3_500L);
        if (written == select.length) {
            lens = requestedLens;
            selectAt = now;
            replyUntil = now + 850L;
        } else {
            requestedLens = -1;
            trial.lensNote = " · Write ?";
            trial.lensEvidence = "Switch write incomplete";
        }
        waitingForPicture = true;
    }

    // A control reply may follow complete 512-byte video packets, as with STOP.
    // Never scan inside a JPEG. Require every preceding packet to belong to the same frame.
    private int replyOffset(int size) {
        int start = size - size % 512;
        if (size - start < 3 || size - start > reply.length || data[start] != (byte) 0xbb
                || data[start + 1] != (byte) 0xaa || data[start + 2] != 11) return -1;
        for (int i = 0; i < start; i += 512) {
            if (data[i] != (byte) 0xaa || data[i + 1] != (byte) 0xbb || data[i + 2] != 10
                    || data[i + 3] != (byte) 0xfb || data[i + 4] != 1 || data[i + 5] != data[5]
                    || data[i + 6] != data[6] || (data[i + 6] & 255) > 1 || data[i + 7] != 0) return -1;
        }
        return start;
    }

    private boolean lensReply(int size, DepstechFrames packets) {
        if (requestedLens < 0) return false;
        long now = SystemClock.elapsedRealtime();
        int offset = replyOffset(size);
        boolean continuation = replyBytes > 0 && size > 0 && size <= reply.length - replyBytes;
        boolean control = offset >= 0 || continuation;
        boolean initial = control && replyBytes == 0;
        if (initial) {
            replyBytes = size - offset;
            System.arraycopy(data, offset, reply, 0, replyBytes);
        } else if (continuation && offset < 0) {
            System.arraycopy(data, 0, reply, replyBytes, size);
            replyBytes += size;
        }
        boolean timely = now < replyUntil;
        if (timely && replyBytes == 0) return false;
        if (timely && initial && replyBytes < reply.length)
            return true; // At most one continuation, within the original deadline.
        boolean complete = replyBytes == reply.length;
        boolean valid = complete && reply[3] == 3 && reply[4] == 0 && reply[5] == 0
                && reply[6] == requestedLens && reply[7] == 8 && reply[8] == 0;
        trial.lensEvidence = "Switch to " + requestedLens + " · " + replyBytes + " B · "
                + (now - selectAt) + " ms" + (timely ? "" : " · Late")
                + (complete ? " · Status " + (reply[5] & 255) + " · Index " + (reply[6] & 255)
                        + " · Size code " + ((reply[7] & 255) | ((reply[8] & 255) << 8)) : "");
        if (timely && valid) {
            uncertainLens = false;
            discardFrames = 15;
        } else {
            trial.lensNote = replyBytes > 0 ? " · Reply ?" : " · No ACK";
        }
        packets.discard();
        requestedLens = -1;
        return control;
    }

    private void checkPicture() {
        if (waitingForPicture && offeredPicture && sink.displayed() > displayBaseline) {
            waitingForPicture = false;
            if (!uncertainLens) trial.lensNote = " · Lens OK";
            sink.lensResult(!uncertainLens, lens >= 0);
        }
    }

    private String video(int first) throws End {
        DepstechFrames packets = new DepstechFrames();
        // Discard the initial burst. Require advancing frame counters and
        // arrivals spaced over time before decoding any resumed picture.
        SupercameraPackets.Sink target = resuming ? (bytes, size) -> {
            long arrived = SystemClock.elapsedRealtime();
            if (firstComplete < 0) firstComplete = arrived;
            if (packets.complete >= 3 && arrived - firstComplete >= 120L) {
                resumed = true;
                trial.stage = "Stream resumed";
                sink.frame(bytes, size);
            }
        } : sink;
        boolean dual = lens >= 0 && !trial.reset && sink.supportsLens() && !resuming;
        if (dual) {
            trial.lensNote = uncertainLens ? " · Dual ?" : " · Dual";
            sink.lensAvailable();
        }
        SupercameraPackets.Sink deliver = dual ? (bytes, size) -> {
            if (requestedLens >= 0) return;
            if (discardFrames > 0) { discardFrames--; return; }
            offeredPicture = true;
            target.frame(bytes, size);
            checkPicture();
        } : target;
        int shown = 0;
        while (true) {
            long now = SystemClock.elapsedRealtime();
            int visible = sink.displayed();
            if (visible != shown) {
                shown = visible;
                lastShownAt = sink.displayedAt();
                trial.progress.displayed(lastShownAt);
                deadline = Math.min(now + PreviewProgress.STALL_MS, videoEnd());
            }
            if (dual && waitingForPicture) checkPicture();
            if (dual && lens >= 0 && !waitingForPicture && shown > 0 && !pending && sink.takeLensRequest())
                switchLens(packets);
            if (first <= 0 && now >= deadline && !sink.stopRequested()) extendVideo();
            int n = first > 0 ? first : read(VIDEO_BYTES);
            first = 0;
            if (sink.stopRequested()) {
                // Discard even a completion racing the tap. Never decode on
                // the way out or promote a passive probe to a command.
                int displayed = sink.displayed();
                if (trial.reset || resuming) return STOPPED;
                // video(0) is reached only after the exact STARTED reply. Even with zero
                // displayed pictures a continuous Pod start needs the regular checked STOP.
                if (displayed == 0 && (!trial.pod || !sink.continuous())) return STOPPED;
                stoppedBeforePicture = displayed == 0;
                lastShownAt = stoppedBeforePicture ? now : sink.displayedAt();
                earlyStop = true;
                return finishVideo();
            }
            if (n < 0) {
                if (shown > 0) {
                    if (deadline == videoEnd()) return finishVideo();
                    if (extendVideo()) continue;
                    long stoppedAt = SystemClock.elapsedRealtime();
                    trial.progress.stalled(stoppedAt);
                    if (!ordinaryVideo() || waitingForPicture || !trial.progress.liveImage(stoppedAt))
                        return "Video stalled";
                    stalled = true;
                    return finishVideo();
                }
                if (resuming && trial.videoBytes == 0) return NO_GREETING;
                if (resuming && trial.videoBytes < 12 && packets.headers == 0) {
                    // Less than one UE130D header, even across multiple completions.
                    // Never interpret a six-byte length as an acknowledgment.
                    trial.stage = "Video probe · " + passiveReads + (passiveReads == 1 ? " read" : " reads");
                    shortProbe = pending && drainEmpty();
                    return "Short camera reply";
                }
                if (resuming && packets.complete > 0 && !resumed)
                    return "Video did not continue";
                String status = trial.videoBytes == 0 ? "No video data" : packets.headers == 0 ? "Unknown video format"
                        : packets.starts == 0 ? "No JPEG start found" : packets.complete == 0 ? "Incomplete JPEG"
                        : sink.decoded() == 0 ? "No image decoded" : DISPLAY_DELAY;
                if ("Incomplete JPEG".equals(status)) trial.stage = packets.incompleteStage();
                return status + "\n" + trial.videoBytes + " bytes · " + packets.complete + " complete";
            }
            long arrived = SystemClock.elapsedRealtime();
            trial.progress.usb = arrived;
            if (dual && lensReply(n, packets)) continue;
            if (resuming) passiveReads++;
            trial.videoBytes += n;
            int beforeDecode = sink.decoded();
            try {
                packets.accept(data, n, deliver);
            } finally {
                trial.headers = packets.headers;
                trial.starts = packets.starts;
                while (trial.complete < packets.complete) {
                    trial.progress.complete(arrived);
                    trial.complete++;
                }
                if (sink.decoded() > beforeDecode) trial.progress.decode = SystemClock.elapsedRealtime();
            }
        }
    }

    // The completed late buffer is discarded. Never feed it to the reply or video parser.
    private boolean quietAfterLate() throws End {
        check();
        if (pending || stopDeadline - SystemClock.elapsedRealtime() < 225L) return false;
        closeReader();
        request = new UsbRequest();
        if (!request.initialize(connection, chosen.input) || !queueRead(VIDEO_BYTES)) return false;
        boolean quiet = false;
        try {
            long since = SystemClock.elapsedRealtime();
            long wait = Math.min(100L, stopDeadline - since - 150L);
            if (wait < 75L) return false;
            try {
                if (connection.requestWait(wait) == request) pending = false;
                // Any completion, even a zero-length packet, vetoes reuse.
                return false;
            } catch (TimeoutException empty) {
                quiet = SystemClock.elapsedRealtime() - since >= wait;
            } finally {
                trial.quietWait = SystemClock.elapsedRealtime() - since;
            }
        } finally {
            if (pending) {
                boolean cancelled = request.cancel();
                long left = stopDeadline - SystemClock.elapsedRealtime();
                if (left > 0) {
                    try {
                        pending = connection.requestWait(Math.min(150L, left)) != request;
                    } catch (TimeoutException ignored) { /* Close the connection below. */ }
                }
                quiet = quiet && cancelled && !pending && buffer.position() == 0;
            }
        }
        check();
        return quiet && SystemClock.elapsedRealtime() <= stopDeadline;
    }

    private boolean cleanStop() {
        return ((stopCheck == StopCheck.QUIET || stopCheck == StopCheck.SETTLED)
                && trial.stopReads == 0) || (stopCheck == StopCheck.MATCH && trial.stopReads == 1);
    }

    private void keep(Standby standby) {
        if (trial.reset || pending || drainAttempted || !streaming || !vendorClaim || greetingClaim || profile == null) return;
        if (parked) {
            if (!standby.pod || !idleStop() || stopSent || trial.videoBytes != 0) return;
        } else if (!stopSent || tailFailed || !cleanStop() || (sink.displayed() == 0 && !stoppedBeforePicture)) return;
        try { check(); }
        catch (End changed) { return; }
        if (request != null) closeReader();
        long now = SystemClock.elapsedRealtime();
        // Pod standby belongs to this attachment until release, disconnect
        // or loss of authority. Settings keeps its bounded return window.
        long until = standby.pod ? Long.MAX_VALUE : Math.min(now + RESUME_WINDOW_MS, modelUntil);
        if ((!parked && now > stopDeadline) || until - now < 1_000L) return;
        kept = standby.offer(new Held(chosen, connection, profile, modelUntil, until, lens, uncertainLens));
        if (!kept) return;
        // An exit can race the transfer to the expiry worker.
        try {
            if (!active.getAsBoolean()) standby.clear("Stop cancelled");
        } catch (RuntimeException lost) {
            standby.clear("Guard failed");
            throw lost;
        }
        if (parked) {
            trial.stage = "No start · Held";
            return;
        }
        String stopped = recovering ? "Recover stop" : reused ? (direct ? "Reuse stop" : "Recheck stop") : "Stop sent";
        trial.stage = stopped + " · Held · " + stopCheck.label;
    }

    private void close(Standby standby) {
        // Never recycle a pending buffer. If cancellation cannot be reaped, closing the
        // connection relinquishes the claims and aborts I/O before the request is freed.
        try {
            if (pending && !drainAttempted) {
                long closing = readingTimedInfo ? SystemClock.elapsedRealtime() : 0;
                boolean cancelled = request.cancel();
                if (!cancelled && stopSent) stopCheck = StopCheck.CANCEL;
                try {
                    long left = stopSent ? stopDeadline - SystemClock.elapsedRealtime() : 150L;
                    if (left > 0) pending = connection.requestWait(Math.min(150L, left)) != request;
                    // Only our returned request owns a readable buffer. Never parse
                    // bytes recovered during cancellation as a protocol response.
                    dataOnClose = !pending && buffer.position() > 0;
                    if (readingTimedInfo && !pending) {
                        // USB may have buffered a partial transfer before cancel.
                        // Count it only. Never accept even 518 bytes as a reply here.
                        trial.infoBytes = modelPrefixBytes + buffer.position();
                        trial.infoCancelAccepted = cancelled;
                        // An on-time prefix with an empty tail cancellation is not late data.
                        trial.infoCloseMs = dataOnClose ? SystemClock.elapsedRealtime() - closing : -1;
                    }
                    cancelledEmpty = cancelled && !pending && !dataOnClose;
                    if (stopSent && dataOnClose) {
                        stopCheck = StopCheck.LATE;
                        if (!tailFailed && trial.stopReads == 0) {
                            // Even if cancel lost the race, our exact request has returned.
                            // Only an independent, empty read can establish quiet.
                            trial.lateBytes = buffer.position();
                            trial.stopCancelled = cancelled;
                            try {
                                if (quietAfterLate()) stopCheck = StopCheck.SETTLED;
                            } catch (End | IllegalArgumentException | IllegalStateException unavailable) {
                                tailFailed = true;
                                trial.stage = "Stop sent, check failed";
                            }
                        }
                    }
                } catch (TimeoutException ignored) { /* Close the connection below. */ }
            }
            if (standby != null) keep(standby);
            if (!pending && !kept) {
                boolean idle = !streaming || connection.setInterface(chosen.idle);
                if (vendorClaim) released = connection.releaseInterface(chosen.idle) && idle;
                if (greetingClaim) connection.releaseInterface(chosen.accessory);
            }
        } finally {
            if (!kept) {
                try { connection.close(); }
                finally { if (request != null) request.close(); }
            }
        }
    }
}
