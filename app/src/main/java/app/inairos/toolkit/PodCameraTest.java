package app.inairos.toolkit;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Surface;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** Pod-only, temporary preview. Polling offers the action but can never run it. */
final class PodCameraTest {
    private static final String RESET_WARNING = "\nReset interrupts camera use.\nClose other camera apps first.\nLeave this page to skip.";
    static String resetNotice(String message) { return message + RESET_WARNING; }
    private static final AtomicInteger NEXT = new AtomicInteger();
    private final DepstechTest.Standby standby = new DepstechTest.Standby(true);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context context;
    private final PodCameraController.Helper helper;
    private final PodCameraWidget.State state;
    private final Runnable publish;
    private final Executor worker;
    interface Output {
        boolean frame(byte[] data, int size, long now);
        Bitmap preview(BorescopeStream.Decoder decoder, byte[] data, int size);
        String configuration();
        default void applyPicture(Paint paint) {}
        default boolean beginSwitch() { return false; }
        default void endSwitch(boolean confirmed) {}
        default String input() { return ""; }
        void open();
        void close();
    }
    interface Factory { Output create(); }
    Factory output;
    BooleanSupplier openAllowed = () -> false;
    BooleanSupplier remembered = () -> false;
    Runnable rememberAccess = () -> {};
    // Access must not change during the entry dwell, even on return from stopped UVC.
    record Entry(DepstechTest.Device device, boolean needsUsb) {
        boolean matches(Entry current) {
            return current != null && needsUsb == current.needsUsb && device.matches(current.device);
        }
    }
    static final String ALLOW = "Allow camera and USB?\nVia Shizuku or Root for Toolkit"
            + "\nRemember this model and reconnect\nwhen you open USB Camera";
    private volatile Attempt running;
    private DepstechTest.Device shown;
    private Object session;
    private static final String HELD_MESSAGE = "USB held · Video off\nReady for preview";
    private boolean heldAtDisplay;
    private long readyAt, historyRevision, confirmUntil;
    private String[] entries;
    private int index, returnMode;
    private String returnDetail;

    PodCameraTest(Context context, PodCameraController.Helper helper, PodCameraWidget.State state,
                  Runnable publish, Executor worker) {
        this.context = context;
        this.helper = helper;
        this.state = state;
        this.publish = publish;
        this.worker = worker;
    }

    boolean busy() { return running != null; }

    private boolean cameraAllowed() {
        return context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean allowed(UsbManager usb, DepstechTest.Device device) {
        return cameraAllowed() && usb.hasPermission(device.device());
    }

    // Camera worker. Both the screen and the exact device must still match at tap time.
    boolean offer(UsbManager usb, BooleanSupplier current) {
        PrivilegeBridge bridge = helper.previewBridge();
        Object owner = bridge == null ? null : bridge.getConnectionIdentity();
        DepstechTest.Device device = owner == null ? null : DepstechTest.find(usb);
        if (device == null) {
            standby.clear("USB changed");
            return false;
        }
        boolean access = allowed(usb, device);
        if (!access) {
            standby.clear("Access lost");
            if (!cameraAllowed()) remembered.getAsBoolean(); // Invalidate consent on observed permission loss.
        }
        main.post(() -> {
            if (!current.getAsBoolean() || busy()) return;
            if (bridge.getConnectionIdentity() != owner) {
                standby.clear("Owner lost");
                return;
            }
            int mode = access ? PodCameraWidget.TEST_READY : PodCameraWidget.TEST_ALLOW;
            if (session == owner && device.matches(shown)) {
                int previous = state.mode == PodCameraWidget.TEST_HISTORY ? returnMode : state.mode;
                if (previous == mode || (access && previous == PodCameraWidget.TEST_RESET)) {
                    if (state.mode != PodCameraWidget.TEST_HISTORY) {
                        if (state.mode == PodCameraWidget.TEST_READY && heldAtDisplay
                                && !standby.held()) show(mode, "USB released\nTap to reconnect");
                        else if (confirming() && SystemClock.elapsedRealtime() >= confirmUntil) show(mode, HELD_MESSAGE);
                        else if (historyRevision != PreviewHistory.revision()) show(state.mode, confirming() ? HELD_MESSAGE : state.detail);
                    }
                    return;
                }
            }
            // Only the stopped connection can supply an old selection.
            // Always issue a fresh token, even if the same device returns.
            DepstechTest.Device prior = access && shown == null ? standby.podReturn(owner, device) : null;
            if (prior == null) standby.clear("USB changed");
            session = owner;
            shown = prior == null ? device : prior;
            show(mode, prior != null ? HELD_MESSAGE :
                    access ? "USB camera ready\nTap to start live video" :
                    ALLOW);
        });
        return true;
    }

    // A held probe can be drained without starting video. Once START is in flight,
    // wait for its reply and check STOP even if the first frame never reached the screen.
    void leave() {
        Attempt attempt = running;
        // The deck can report visible before reporting its new page.
        // If that briefly selects Camera but no poll has reclaimed it,
        // the previous exit already owns cleanup and the original deadline.
        if (session == null && shown == null && (attempt == null || attempt.leaving)) return;
        PrivilegeBridge bridge = helper.previewBridge();
        if (session == null || bridge == null || bridge.getConnectionIdentity() != session
                || shown == null || (attempt != null && (attempt.cancelled || attempt.grant
                || attempt.resetRequested || (!attempt.stopping && !attempt.canStopCleanly())))) {
            reset();
            return;
        }
        if (attempt != null) {
            attempt.leaving = true;
            attempt.requestStop();
        }
        standby.leavePod(guard(context, bridge, session, shown), session);
        session = null;
        shown = null;
        hide();
    }

    private static BooleanSupplier guard(Context app, PrivilegeBridge bridge, Object owner, DepstechTest.Device device) {
        java.lang.ref.WeakReference<PrivilegeBridge> ref = new java.lang.ref.WeakReference<>(bridge);
        java.lang.ref.WeakReference<Object> identity = new java.lang.ref.WeakReference<>(owner);
        java.lang.ref.WeakReference<DepstechTest.Device> selection = new java.lang.ref.WeakReference<>(device);
        return () -> {
            PrivilegeBridge current = ref.get();
            Object expected = identity.get();
            if (current == null || expected == null || current.getConnectionIdentity() != expected
                    || app.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return false;
            UsbManager usb = app.getSystemService(UsbManager.class);
            DepstechTest.Device selected = selection.get();
            return selected != null && selected.matches(DepstechTest.find(usb)) && usb.hasPermission(selected.device());
        };
    }

    void reset() {
        Attempt attempt = running;
        running = null;
        if (attempt != null) {
            attempt.stopSignal.countDown();
            attempt.closeOutput();
        }
        standby.clear("Page closed");
        shown = null;
        session = null;
        hide();
    }

    private void hide() {
        entries = null;
        returnDetail = "";
        if (PodCameraWidget.testMode(state.mode)) {
            state.mode = PodCameraWidget.NO_CAMERA;
            state.detail = "";
            state.previewToken = 0;
        }
    }

    private boolean confirming() {
        return (state.previewToken & PodCameraWidget.CONFIRM_RELEASE) != 0 && state.mode == PodCameraWidget.TEST_READY;
    }

    private void show(int mode, String message) {
        show(mode, message, false);
    }

    private void show(int mode, String message, boolean confirm) {
        if (mode != PodCameraWidget.TEST_HISTORY) entries = null;
        state.switchLens = mode == PodCameraWidget.TEST_VIDEO && running != null && running.dual;
        state.mode = mode;
        state.controls = true;
        state.recording = PodCameraWidget.REC_OFF;
        state.picture = false;
        state.detail = message;
        heldAtDisplay = mode == PodCameraWidget.TEST_READY && standby.held();
        historyRevision = PreviewHistory.revision();
        // Live widgets leave diagnostics to settings. The standalone timed test
        // protocol still understands its original history tokens.
        boolean secondary = output == null && (mode == PodCameraWidget.TEST_HISTORY ? entries.length > 1
                : PodCameraWidget.historySource(mode) && historyRevision != 0);
        state.previewToken = 0x57000000 | (NEXT.incrementAndGet() & PodCameraWidget.SEQUENCE)
                | (secondary ? PodCameraWidget.RECENT : 0)
                | (secondary && mode == PodCameraWidget.TEST_READY && standby.held() ? PodCameraWidget.HELD : 0);
        confirmUntil = 0;
        if (confirm && (state.previewToken & PodCameraWidget.HELD) != 0) {
            state.previewToken |= PodCameraWidget.CONFIRM_RELEASE;
            confirmUntil = SystemClock.elapsedRealtime() + 8_000L;
        } else if (confirm) {
            state.detail = "USB released\nTap to reconnect";
        }
        readyAt = SystemClock.uptimeMillis() + (confirm ? 750L : mode == PodCameraWidget.TEST_RESET ? 1_500L : 350L);
        if (mode == PodCameraWidget.TEST_VIDEO && running != null && running.live != null)
            running.live.open();
        publish.run();
    }

    static boolean accepted(int mode, int displayed, int tap, boolean sameSession, boolean busy, long elapsed) {
        if (!sameSession || !PodCameraWidget.testToken(tap) || displayed != tap) return false;
        if (busy) return mode == PodCameraWidget.TEST_RUNNING || mode == PodCameraWidget.TEST_VIDEO;
        return elapsed >= 0 && (mode == PodCameraWidget.TEST_READY || mode == PodCameraWidget.TEST_ALLOW
                || mode == PodCameraWidget.TEST_RESET);
    }

    // These callbacks only navigate immutable text. Never fall through to an access or USB action.
    private void historyTap(int token) {
        int current = state.previewToken;
        if (busy() || !PodCameraWidget.testToken(current) || SystemClock.uptimeMillis() < readyAt) return;
        if (state.mode == PodCameraWidget.TEST_HISTORY && token == current) {
            show(returnMode, returnDetail);
            return;
        }
        if (!PodCameraWidget.hasHistory(current) || token != (current | PodCameraWidget.SECONDARY)) return;
        if (state.mode == PodCameraWidget.TEST_HISTORY) {
            index = (index + 1) % entries.length;
        } else {
            if (!PodCameraWidget.historySource(state.mode)) return;
            entries = PreviewHistory.snapshot();
            if (entries.length == 0) return;
            index = 0;
            returnMode = state.mode;
            returnDetail = state.detail;
        }
        show(PodCameraWidget.TEST_HISTORY, entries[index]);
    }

    // Only the authenticated helper callback can enter here. No generic widget intent.
    // A one-shot gesture, never a pending request. Polls, hotplug and permission changes cannot arm it.
    Entry entryDevice(Object owner, long until, BooleanSupplier current) {
        PrivilegeBridge bridge = helper.previewBridge();
        if (owner == null || bridge == null || owner != bridge.getConnectionIdentity() || busy()
                || output == null || DepstechPreview.BUSY.get() || SystemClock.elapsedRealtime() > until) return null;
        try {
            if (!current.getAsBoolean()) return null;
            boolean reconnect = remembered.getAsBoolean();
            if (!cameraAllowed()) return null;
            // Descriptor and permission snapshot only. Opening and transfers stay on the worker.
            UsbManager usb = context.getSystemService(UsbManager.class);
            DepstechTest.Device device = DepstechTest.find(usb);
            if (device == null) return null;
            boolean needsUsb = !usb.hasPermission(device.device());
            return needsUsb && !reconnect ? null : new Entry(device, needsUsb);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    void enter(Object owner, Entry selection, long until, BooleanSupplier current) {
        PrivilegeBridge bridge = helper.previewBridge();
        if (bridge == null || owner != bridge.getConnectionIdentity() || busy() || DepstechPreview.BUSY.get()
                || SystemClock.elapsedRealtime() > until || !current.getAsBoolean()) return;
        DepstechTest.Device device = selection.device();
        boolean reconnect = selection.needsUsb();
        if (reconnect && (!remembered.getAsBoolean() || !cameraAllowed())) return;
        if (shown != null) {
            int expected = reconnect ? PodCameraWidget.TEST_ALLOW : PodCameraWidget.TEST_READY;
            if (session != owner || !device.matches(shown) || state.mode != expected || confirming()) return;
        } else {
            DepstechTest.Device prior = standby.podReturn(owner, device);
            if (prior == null) standby.clear("USB changed");
            shown = prior == null ? device : prior;
            session = owner;
        }
        Attempt attempt = new Attempt(bridge, owner, shown, reconnect, false);
        attempt.entry = current;
        attempt.issueUntil = until;
        start(attempt);
    }

    void tap(Object owner, int token) {
        PrivilegeBridge bridge = helper.previewBridge();
        if (bridge == null || shown == null || owner == null || owner != bridge.getConnectionIdentity()
                || owner != session) return;
        if ((token & PodCameraWidget.LENS) == PodCameraWidget.LENS) {
            Attempt current = running;
            if (state.mode == PodCameraWidget.TEST_VIDEO && state.controls && state.switchLens
                    && token == (state.previewToken | PodCameraWidget.LENS)
                    && state.recording == PodCameraWidget.REC_OFF && current != null
                    && current.live != null && !current.stopping && current.active() && cameraAllowed()) {
                state.switchLens = false;
                if (current.live.beginSwitch()) {
                    current.changeUntil = SystemClock.elapsedRealtime() + 500L;
                    current.changeRequested = true;
                }
                else state.switchLens = true;
                publish.run();
            }
            return;
        }
        if (output != null && (token & (PodCameraWidget.SECONDARY | PodCameraWidget.RELEASE)) != 0) return;
        if ((token & PodCameraWidget.RELEASE) != 0) {
            int current = state.previewToken;
            if (!busy() && state.mode == PodCameraWidget.TEST_READY && SystemClock.uptimeMillis() >= readyAt
                    && (current & PodCameraWidget.HELD) != 0 && token == (current | PodCameraWidget.RELEASE)
                    && standby.held()) {
                if (!confirming()) {
                    show(PodCameraWidget.TEST_READY, "Use in another app?\nYou may need to replug the camera", true);
                } else if (SystemClock.elapsedRealtime() >= confirmUntil) {
                    show(PodCameraWidget.TEST_READY, HELD_MESSAGE);
                } else if (standby.confirmRelease()) {
                    show(PodCameraWidget.TEST_READY, "USB release requested\nReplug if needed");
                }
            }
            return;
        }
        if (confirming()) {
            // Back is the only other action on USB options. Never start a preview from this panel.
            if (!busy() && token == state.previewToken && SystemClock.uptimeMillis() >= readyAt)
                show(PodCameraWidget.TEST_READY, HELD_MESSAGE);
            return;
        }
        if (state.mode == PodCameraWidget.TEST_HISTORY || (token & PodCameraWidget.SECONDARY) != 0) {
            historyTap(token);
            return;
        }
        if (!accepted(state.mode, state.previewToken, token, true, busy(), SystemClock.uptimeMillis() - readyAt)) return;
        if (running != null) {
            if (running.canStopCleanly())
                running.requestStop();
            else running.cancelled = true;
            show(PodCameraWidget.TEST_WAIT, "Stopping preview");
            return;
        }
        start(new Attempt(bridge, owner, shown, state.mode == PodCameraWidget.TEST_ALLOW,
                state.mode == PodCameraWidget.TEST_RESET));
    }

    private void start(Attempt attempt) {
        boolean grant = attempt.grant;
        running = attempt;
        show(grant ? PodCameraWidget.TEST_WAIT : PodCameraWidget.TEST_RUNNING,
                grant ? "Checking access" : "Waiting for video");
        worker.execute(attempt);
    }

    static String result(String text) {
        String[] parts = text.replace('\n', '·').split(" *· *");
        if (parts.length < 2) return text;
        StringBuilder s = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length; i++) s.append(i % 2 == 1 ? "\n" : " · ").append(parts[i]);
        return s.toString();
    }

    private final class Attempt implements Runnable, DepstechTest.Frames {
        final PrivilegeBridge bridge;
        final Object owner;
        final DepstechTest.Device device;
        final boolean grant, resetRequested, fromHeld;
        final long grantUntil;
        long issueUntil;
        volatile boolean startingVideo;
        final Output live;
        final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        final CountDownLatch stopSignal = new CountDownLatch(1);
        volatile boolean cancelled, stopping, leaving;
        Surface surface;
        private final BorescopeStream.Decoder decoder = new BorescopeStream.Decoder();
        private final RectF destination = new RectF();
        long lastDecode, displayedAt;
        int decoded, displayed;
        boolean displayFailed;
        BooleanSupplier entry;
        PreviewHistory.Trial trial;

        Attempt(PrivilegeBridge bridge, Object owner, DepstechTest.Device device, boolean grant, boolean resetRequested) {
            this.bridge = bridge;
            this.owner = owner;
            this.device = device;
            this.grant = grant;
            this.resetRequested = resetRequested;
            fromHeld = standby.held();
            grantUntil = grant && output != null && openAllowed.getAsBoolean()
                    ? SystemClock.elapsedRealtime() + 3_000L : 0L;
            live = grant || resetRequested || output == null ? null : output.create();
        }

        private volatile boolean changeRequested;
        private volatile boolean dual;
        private long changeUntil;
        @Override public void lensAvailable() { dual = true; }
        @Override public boolean takeLensRequest() {
            if (!changeRequested || stopping || !active()) return false;
            changeRequested = false;
            if (SystemClock.elapsedRealtime() > changeUntil) {
                lensResult(false, true);
                return false;
            }
            return true;
        }
        @Override public void lensResult(boolean confirmed, boolean available) {
            main.post(() -> {
                if (!active() || stopping || live == null || state.mode != PodCameraWidget.TEST_VIDEO) return;
                state.switchLens = available;
                state.previewToken = 0x57000000 | (NEXT.incrementAndGet() & PodCameraWidget.SEQUENCE);
                live.endSwitch(confirmed);
            });
        }
        @Override public boolean continuous() { return live != null; }

        void closeOutput() {
            if (live != null) live.close();
        }

        @Override public void startingVideo() { startingVideo = true; }

        boolean canStopCleanly() {
            return !resetRequested && !grant && (state.mode == PodCameraWidget.TEST_VIDEO
                    || (live != null && (fromHeld || startingVideo)));
        }

        void requestStop() {
            stopping = true;
            closeOutput();
            stopSignal.countDown();
        }

        // The helper can release the display just before its exit callback
        // reaches the app. Only an explicit Stop or leave for this attempt
        // can finish the normal USB stop. Display loss alone is not consent.
        private boolean confirmedStopAfterDisplayLoss() {
            if (displayed == 0 || resetRequested || !active()) return false;
            try {
                return stopSignal.await(250L, TimeUnit.MILLISECONDS) && stopping && active();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            }
        }

        boolean active() {
            return running == this && !cancelled && bridge.getConnectionIdentity() == owner;
        }

        boolean matches(UsbManager usb) {
            return active() && device.matches(DepstechTest.find(usb));
        }

        private boolean reconnectAllowed() {
            return cameraAllowed() && remembered.getAsBoolean() && entry.getAsBoolean();
        }
        private boolean grantCurrent() {
            return active() && (entry == null || reconnectAllowed()) && (output == null || (grantUntil > 0
                    && SystemClock.elapsedRealtime() <= grantUntil && openAllowed.getAsBoolean()));
        }

        @Override public void run() {
            String status;
            boolean access = false, grantedHere = false;
            try {
                UsbManager usb = context.getSystemService(UsbManager.class);
                if (!matches(usb)) status = "Camera disconnected";
                else if (stopping) status = DepstechTest.STOPPED;
                else if (entry != null && (SystemClock.elapsedRealtime() > issueUntil
                        || (grant ? !reconnectAllowed() : !entry.getAsBoolean() || !allowed(usb, device))))
                    status = "Tap Open camera to start";
                else if (!DepstechPreview.BUSY.compareAndSet(false, true)) status = "Camera already in use";
                else {
                    try {
                        if (grant) {
                            if (entry == null && !cameraAllowed() && matches(usb) && grantCurrent()) bridge.grantPreviewCamera(owner);
                            if (cameraAllowed() && matches(usb) && !usb.hasPermission(device.device())
                                    && grantCurrent() && (entry == null || SystemClock.elapsedRealtime() <= issueUntil))
                                bridge.grantPodPreviewUsb(owner, device.device().getDeviceName());
                            grantedHere = matches(usb) && allowed(usb, device) && grantCurrent();
                            status = "Access allowed\nTap Open camera to start";
                        } else {
                            trial = new PreviewHistory.Trial(true, resetRequested);
                            status = stream(usb);
                        }
                    } finally {
                        try { release(); } finally { DepstechPreview.BUSY.set(false); }
                    }
                }
                // Stop ends I/O but does not revoke grants. Read the final access state
                // independently so a stopped session can never turn into a grant action.
                access = running == this && owner == bridge.getConnectionIdentity()
                        && device.matches(DepstechTest.find(usb)) && allowed(usb, device);
                if (!access) status = "Camera or access changed\nCheck the USB connection";
            } catch (RuntimeException | UnsatisfiedLinkError failed) {
                status = "Preview unavailable\nCheck camera access";
            }
            if (!access || cancelled || grant || resetRequested)
                standby.clear(!access ? "Access lost" : cancelled ? "Cancelled" : grant ? "Grant" : "Reset");
            if (trial != null) {
                if (live != null) {
                    trial.input = live.input();
                    if (displayed > 0) trial.configuration = live.configuration();
                }
                trial.ended();
                trial.save(cancelled ? DepstechTest.STOPPED : status, decoded, displayed);
            }
            final boolean ready = access;
            final boolean open = grantedHere && ready && grantUntil > 0;
            final String message = status;
            main.post(() -> {
                if (running != this) return;
                closeOutput();
                running = null;
                if (leaving) {
                    if (ready && standby.held()) standby.leavePod(guard(context, bridge, owner, device), owner);
                    return;
                }
                if (owner != bridge.getConnectionIdentity()) { reset(); return; }
                // Only the completed Allow & open tap can continue. Treat the preview
                // as a separate ordinary start and check access and wakefulness again on its worker.
                if (open && !cancelled && session == owner && shown == device && output != null
                        && state.mode == PodCameraWidget.TEST_WAIT && helper.previewBridge() == bridge
                        && !DepstechPreview.BUSY.get() && SystemClock.elapsedRealtime() <= grantUntil
                        && openAllowed.getAsBoolean() && (entry == null || reconnectAllowed())) {
                    if (entry == null) rememberAccess.run();
                    Attempt next = new Attempt(bridge, owner, device, false, false);
                    next.issueUntil = grantUntil;
                    next.entry = () -> openAllowed.getAsBoolean()
                            && (entry == null || reconnectAllowed());
                    start(next);
                    return;
                }
                if (ready && !cancelled && !resetRequested && (DepstechTest.NO_GREETING.equals(message)
                        || DepstechTest.RESTART_TIMEOUT.equals(message))) {
                    show(PodCameraWidget.TEST_RESET, resetNotice(message));
                    return;
                }
                show(ready ? PodCameraWidget.TEST_READY : PodCameraWidget.TEST_ALLOW,
                        !ready && output != null ? ALLOW : cancelled ? DepstechTest.STOPPED : result(message));
            });
        }

        private String stream(UsbManager usb) {
            if (!allowed(usb, device)) return "Camera access needed";
            String message = DepstechTest.run(usb, device,
                    () -> active() && !displayFailed && cameraAllowed(), this, trial, standby);
            if (standby.held()) standby.monitor(guard(context, bridge, owner, device));
            if (displayFailed) return "Preview display unavailable";
            if (DepstechTest.STOPPED.equals(message)) return message;
            return displayed == 0 ? message : message + "\n" + displayed + " frames";
        }

        private void release() {
            decoder.close();
            if (surface == null) return;
            try { surface.release(); } finally { bridge.closePreviewSurface(owner); }
        }

        @Override public boolean stopRequested() { return stopping; }
        @Override public int displayed() { return displayed; }
        @Override public long displayedAt() { return displayedAt; }
        @Override public int decoded() { return decoded; }

        @Override public void frame(byte[] data, int size) {
            long now = SystemClock.elapsedRealtime();
            if (stopping || !active() || displayFailed) return;
            if (live != null && (!cameraAllowed() || !live.frame(data, size, now))) return;
            // Keep diagnostic previews inexpensive. Normal video can follow a 15–20 fps source.
            if (now - lastDecode < (live == null ? 80L : 40L)) return;
            lastDecode = now;
            Bitmap image = live == null ? SupercameraPackets.decode(data, size)
                    : live.preview(decoder, data, size);
            if (image == null) return;
            decoded++;
            try {
                if (stopping || !active() || !cameraAllowed()) return;
                if (surface == null) surface = bridge.openPreviewSurface(owner);
                if (surface == null || !surface.isValid()) { displayFailed = true; return; }
                Canvas canvas = surface.lockCanvas(null);
                try {
                    canvas.drawColor(Color.BLACK);
                    if (stopping || !active()) return;
                    float scale = live == null ? Math.min(416f / image.getWidth(), 416f / image.getHeight())
                            : Math.max(416f / image.getWidth(), 416f / image.getHeight());
                    float w = image.getWidth() * scale, h = image.getHeight() * scale;
                    if (live != null) live.applyPicture(paint);
                    destination.set(208f-w/2,208f-h/2,208f+w/2,208f+h/2);
                    canvas.drawBitmap(image, null, destination, paint);
                    if (stopping || cancelled || running != this) canvas.drawColor(Color.BLACK);
                } finally {
                    surface.unlockCanvasAndPost(canvas);
                }
                if (stopping || !active()) return;
                displayedAt = SystemClock.elapsedRealtime();
                if (++displayed == 1) main.post(() -> {
                    if (!stopping && active()) show(PodCameraWidget.TEST_VIDEO, "");
                });
            } catch (RuntimeException unavailable) {
                displayFailed = true;
            } finally {
                if (live == null) image.recycle();
                // Worker only. No canvas lock or USB read is pending here.
                if (displayFailed && confirmedStopAfterDisplayLoss()) displayFailed = false;
            }
        }
    }
}
