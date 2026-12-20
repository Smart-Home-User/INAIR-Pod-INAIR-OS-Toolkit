package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Surface;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Runs the USB Camera page while it is on the Pod screen: finds a USB video camera, gets USB
 * access through the helper, streams it into the helper's video layer, takes photos and records
 * videos ({@link CameraRecorder}), follows the screen's zoom ({@link CameraZoom}) in what it saves
 * and adjusts the camera's picture controls ({@link UvcPicture}). Nothing runs while the page
 * isn't shown. {@link #state} and the public methods belong to the main
 * thread; USB work runs on one worker thread.
 */
final class PodCameraController {
    interface Helper {
        default PrivilegeBridge previewBridge() { return null; }
        default boolean allowPreviewNow() { return false; }
        /** A {@link PodCameraHost} GRANT_* code: positive means granted. */
        int grant(String deviceName);
        /** Turns on Toolkit's Camera permission; only after the user tapped Allow. */
        boolean grantCamera();
        Surface open(int width, int height);
        void close();
        /** A recording ended where the page can't show it: a fixed notice in the Pod's notice bubble. */
        default void notice(int kind) {}
        /** A zero-frame stream stopped after its one USB reset; main thread, current session only. */
        default void firstFrameTimeout(Surface failedSurface) {}
    }

    /** One stream at a time: the Pod page and the external-display preview share the camera. */
    private static final Object STREAMS = new Object();
    private static PodCameraController streaming;

    private static final String TAG = "INAIRPodCamera";
    private static final long POLL_MS = 1000L, CONTROLS_MS = 4000L, NOTICE_MS = 1600L;
    private static final int TIMEOUT_MS = 1000;
    /** Picture control requests are small; a camera that doesn't answer quickly doesn't have them. */
    private static final int PICTURE_TIMEOUT_MS = 300;
    /** Saved picture settings, per camera model; device-specific, so not part of settings backups. */
    static final String PICTURE_PREFS = "usb_camera_picture";
    /** Set by Widget Deck's Reset picture settings: the next camera to start goes back to its defaults. */
    private static final String PICTURE_RESET_PENDING = "reset_pending";
    /** Shown when the camera still sends nothing after its USB reset. */
    static final String NO_VIDEO_REPLUG = "No video · Unplug the camera and plug it in again";
    /** No complete frame this long after starting, or since the last one, counts as a failure. */
    private static final long FIRST_FRAME_MS = 8000L, STALL_MS = 5000L;
    /**
     * How long a running stream keeps going without its video layer after the page is left for another Widget
     * Deck page. Coming back within it shows the picture again without restarting the camera: on the Pod, a camera
     * that was stopped and started again sent no video (not even after a USB reset) until it was replugged.
     */
    static final long HOLD_MS = 60_000L;

    final PodCameraWidget.State state = new PodCameraWidget.State();
    private final Context context;
    private final Helper helper;
    private final PodCameraTest previewTest;
    // Set once in the constructor; not final only so the field-initialised runnables below can use it.
    private Runnable publish;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "INAIRPodCamera");
        thread.setDaemon(true);
        return thread;
    });
    private boolean visible, closed;
    /** The page was left for another page and its stream is held (see {@link #HOLD_MS}). */
    private boolean held;
    private volatile int generation;
    /** The dragged bar's newest point (0..1000) waiting for the worker, or -1. */
    private final java.util.concurrent.atomic.AtomicInteger pendingBar = new java.util.concurrent.atomic.AtomicInteger(-1);
    /** The user chose Not now (or allowing failed) for Camera access; ask again only via Allow. */
    private volatile boolean declined;
    private volatile String declinedDetail = "";

    // Worker thread only.
    private UsbDeviceConnection connection;
    private UsbInterface control, stream0;
    private UvcDescriptors.Choice choice;
    private Surface surface;
    private long handle;
    private String deviceName;
    /** A camera that failed; not retried until it's replugged or the user taps Try again. */
    private String stuckOn;
    /** The stream is running without a video layer while the page is away (see {@link #HOLD_MS}). */
    private boolean holding;
    /** The last camera was unplugged while shown; say so until one is plugged in again. */
    private boolean unplugged;
    /** The camera {@link #start} is working on, so a crash in a step can mark it stuck. */
    private String attempting;
    private int lastFrames;
    private long lastFrameAt;
    /** The camera already reset once after sending no video; replugging or Try again clears it. */
    private String resetTried;
    private long resetAt;
    // Frame-rate measurement (worker): frames counted since fpsAt.
    private int fpsFrames;
    private long fpsAt;
    /** The streaming frame size and the frame rate it actually delivers; 0 while not streaming. */
    private volatile int streamWidth, streamHeight;
    private volatile float measuredFps;

    /** What the Pod screen shows of the picture (the helper reports it); 1x off the Pod page. */
    private volatile CameraZoom.View zoom = CameraZoom.View.NONE;
    // Worker thread: the camera's picture controls, and the one the panel shows.
    private final List<UvcPicture.Control> pictureControls = new ArrayList<>();
    private int pictureIndex;
    private String pictureCamera = "";
    private volatile CameraInfo.Camera activeUvc;
    private volatile int streamW, streamH;
    private final java.util.concurrent.atomic.AtomicBoolean uvcSaving = new java.util.concurrent.atomic.AtomicBoolean();

    private void resetView() {
        zoom = CameraZoom.View.NONE;
        state.turns = 0;
        state.zoomLevel = 1f;
        state.zoomOpen = false;
    }

    /** Use the same per-camera choices as Widget Deck. Never restart USB to apply a size. */
    private void sizeRow(boolean advance) {
        state.canCycle = false;
        if (state.borescope) {
            if (state.captureStyle != CameraStyle.FULL) {
                state.sizeLabel = state.captureStyle == CameraStyle.POD ? "Pod frame" : "Round";
                state.sizeValue = "Fixed size";
                return;
            }
            CameraInfo.Size selected = CameraInfo.scopeSize(context);
            if (advance) {
                int next = CameraInfo.SCOPE_SIZES.indexOf(selected) + 1;
                selected = CameraInfo.SCOPE_SIZES.get(next % CameraInfo.SCOPE_SIZES.size());
                CameraInfo.setVideoSize(context, CameraInfo.SCOPE_OUTPUT, selected.width(), selected.height());
            }
            state.sizeLabel = "Save size";
            state.sizeValue = selected.height() + "p";
            state.canCycle = true;
            return;
        }
        CameraInfo.Camera camera = activeUvc;
        state.sizeLabel = "";
        if (camera == null || camera.sizes().isEmpty()) return;
        List<CameraInfo.Size> sizes = camera.sizes();
        CameraInfo.Size selected = CameraInfo.defaultSize(sizes);
        int[] saved = CameraInfo.videoSize(context,camera.id());
        if (saved != null) for (CameraInfo.Size option : sizes)
            if (option.same(saved[0],saved[1])) { selected = option; break; }
        int index = sizes.indexOf(selected);
        for (int step=1; step<sizes.size(); step++) {
            CameraInfo.Size next = sizes.get((index+step)%sizes.size());
            if (selected.same(next.width(),next.height())) continue;
            state.canCycle = true;
            if (advance) {
                selected = next;
                CameraInfo.setVideoSize(context,camera.id(),selected.width(),selected.height());
            }
            break;
        }
        state.sizeLabel = selected.same(streamW,streamH) ? "Input size" : "Next open";
        state.sizeValue = selected.width() + " × " + selected.height();
    }

    private CameraZoom.View sensorZoom() { return CameraZoom.source(zoom,state.turns); }

    // Capture stays serialized on the existing worker. Publish completion only after
    // releasing its slot, even when the gallery can already see the finished file.
    private boolean submitMedia(int current, Scope input, Runnable task, Runnable done) {
        if (input != null && (!input.current() || input.switching)) return false;
        var busy = input == null ? uvcSaving : mediaBusy;
        if (!busy.compareAndSet(false, true)) return false;
        Runnable job = () -> {
            try { task.run(); }
            finally {
                busy.set(false);
                if (done != null) main.post(done);
            }
        };
        try {
            if (input == null) work(current, job);
            else media.execute(job);
            return true;
        } catch (java.util.concurrent.RejectedExecutionException closedWorker) {
            busy.set(false);
            return false;
        }
    }

    // Main thread. Only an explicit Record tap during this photo can request a
    // handoff. Never carry it across a stream change, page exit or slow save.
    private PhotoSave saving;
    private static final long PHOTO_HANDOFF_MS = 1200L;
    private volatile int streamRevision;
    private final class PhotoSave {
        final int page = generation, stream = streamRevision;
        final Scope input = scope;
        long recordUntil;

        boolean current() {
            return page == generation && stream == streamRevision && input == scope
                    && !streamStopped && !closed && visible && state.live()
                    && (input == null || input.current());
        }

        void toggleRecord() {
            if (recordUntil != 0) {
                recordUntil = 0;
                showNotice("Recording canceled", NOTICE_MS);
            } else {
                recordUntil = android.os.SystemClock.elapsedRealtime() + PHOTO_HANDOFF_MS;
                showNotice("Record after photo…", PHOTO_HANDOFF_MS);
            }
        }

        void finished() {
            if (saving != this) return;
            saving = null;
            if (recordUntil == 0 || !current() || state.picture || !state.controls || recorder != null) return;
            if (android.os.SystemClock.elapsedRealtime() >= recordUntil
                    || !submitMedia(page, input, this::beginVideo, null))
                showNotice("Tap Record again", NOTICE_MS);
        }

        private void beginVideo() {
            if (stream == streamRevision && !streamStopped
                    && android.os.SystemClock.elapsedRealtime() < recordUntil) {
                startRecording(page, input);
            } else main.post(() -> {
                if (current() && recorder == null) showNotice("Tap Record again", NOTICE_MS);
            });
        }
    }

    /** The camera stream was stopped (unplugged, failed, left); its page no longer shows video. */
    private volatile boolean streamStopped = true;

    /** The running recording; set on the worker, cleared on the main thread when it has ended. */
    private volatile CameraRecorder recorder;
    // Main thread: recorded time, not counting pauses.
    private long recordStartAt, recordPausedFor, recordPausedAt = -1;

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!visible || closed || state.mode == PodCameraWidget.CAMERA_OFF) return;
            int current = generation;
            if (!previewTest.busy()) work(current, () -> tick(current));
            main.postDelayed(this, POLL_MS);
        }
    };
    private final Runnable hideControls = () -> {
        // The picture panel stays until it's closed.
        if (state.live() && state.controls && !state.picture) { state.controls = false; state.zoomOpen = false; this.publish.run(); }
    };
    private final Runnable holdExpired = () -> {
        if (!held || visible || closed) return;
        held = false;
        work(generation, () -> endHold("off the page for a minute"));
    };
    private final Runnable clearNotice = () -> {
        if (!state.notice.isEmpty()) { state.notice = ""; this.publish.run(); }
    };
    private final Runnable recordTick = new Runnable() {
        @Override public void run() {
            if (state.recording == PodCameraWidget.REC_OFF) return;
            String time = recordedTime();
            if (!time.equals(state.timer)) { state.timer = time; publish.run(); }
            if (state.recording == PodCameraWidget.REC_ON) main.postDelayed(this, 250L);
        }
    };

    PodCameraController(Context context, Helper helper, Runnable publish) {
        this.context = context.getApplicationContext();
        CameraInfo.attachHistory(this.context);
        this.helper = helper;
        this.publish = publish;
        previewTest = new PodCameraTest(this.context, helper, state, publish, worker);
        previewTest.output = Scope::new;
        previewTest.openAllowed = helper::allowPreviewNow;
        previewTest.remembered = () -> CameraInfo.reconnect(this.context);
        previewTest.rememberAccess = () -> CameraInfo.reconnect(this.context, true);
    }

    /** {width, height, frames per second} of the running stream; zeros while it isn't streaming. */
    // The USB worker is occupied throughout a borescope session. Keep media work bounded
    // and independent so a slow photo or encoder cannot delay Stop or a USB read.
    private volatile Scope scope;
    private final ExecutorService media = Executors.newSingleThreadExecutor();
    private final java.util.concurrent.atomic.AtomicBoolean mediaBusy = new java.util.concurrent.atomic.AtomicBoolean();

    private final class Scope implements PodCameraTest.Output {
        final BorescopeStream feed = new BorescopeStream();
        private int brightness;
        @Override public void applyPicture(Paint paint) { feed.applyPicture(paint); }

        void adjust(int action) {
            if (!current() || switching) return;
            int level;
            if (PodCameraWidget.pictureSet(action)) level = Math.round((action - PodCameraWidget.PICTURE_SET) / 10f) - 50;
            else if (action == PodCameraWidget.PICTURE_UP) level = brightness + 5;
            else if (action == PodCameraWidget.PICTURE_DOWN) level = brightness - 5;
            else if (action == PodCameraWidget.PICTURE_RESET) level = 0;
            else return;
            level = Math.max(-50, Math.min(50, level));
            if (brightness == level) return;
            brightness = level;
            feed.brightness(level);
            state.pictureFraction = (level + 50) / 100f;
            state.pictureValue = level > 0 ? "+" + level : Integer.toString(level);
            publish.run();
        }

        private boolean switching;
        @Override public boolean beginSwitch() {
            if (!current() || switching || state.picture || mediaBusy.get() || recorder != null || closed || !visible) return false;
            switching = true;
            main.removeCallbacks(hideControls);
            showNotice("Switching lens…", 0L);
            return true;
        }
        @Override public void endSwitch(boolean confirmed) {
            if (!current() || !switching) return;
            switching = false;
            main.removeCallbacks(hideControls);
            main.postDelayed(hideControls, CONTROLS_MS);
            showNotice(confirmed ? "Lens switched" : "Lens change unconfirmed", NOTICE_MS);
        }
        final int owner = generation;
        @Override public String input() { return feed.input.measured(); }

        boolean current() { return scope == this && owner == generation && !feed.closed(); }

        @Override public boolean frame(byte[] data, int size, long now) {
            return feed.offer(data, size, now);
        }
        @Override public Bitmap preview(BorescopeStream.Decoder decoder, byte[] data, int size) {
            return feed.preview(decoder, data, size);
        }

        // Capture before closing resets the shared view. No identifiers, files or images.
        private volatile String finalView;
        @Override public synchronized String configuration() {
            String saved = finalView;
            if (saved != null) return saved;
            int style = CameraStyle.get(context);
            CameraInfo.Size selected = CameraInfo.scopeSize(context);
            String output = style == CameraStyle.FULL ? "Full save " + selected.width() + " × " + selected.height()
                    : style == CameraStyle.POD ? "Pod frame · Fixed size" : "Round · Fixed size";
            return output + " · " + CameraZoom.label(zoom.zoom()) + " · " + (state.turns & 3) * 90 + "° CCW";
        }

        @Override public void open() {
            if (owner != generation || feed.closed() || !visible || closed) return;
            scope = this;
            state.borescope = true;
            state.pictureAvailable = true;
            state.pictureFraction = .5f;
            state.pictureValue = "0";
            state.detail = "";
            streamStopped = false;
            resetView();
            main.removeCallbacks(hideControls);
            main.postDelayed(hideControls, CONTROLS_MS);
        }

        @Override public void close() {
            synchronized (this) {
                if (scope == this && finalView == null) finalView = configuration();
                feed.close();
                if (scope != this) return;
                scope = null;
                CameraRecorder running = recorder;
                if (running != null) running.finish();
            }
            streamStopped = true;
            state.borescope = false;
            state.picture = false;
            state.pictureAvailable = false;
            state.switchLens = false;
            state.notice = "";
            resetView();
            endRecordingState();
            main.removeCallbacks(hideControls);
        }

        Bitmap snapshot() {
            BorescopeStream.Frame frame = feed.next(0, 0);
            return frame == null ? null : frame.decode();
        }
    }

    float[] streamInfo() { return new float[]{streamWidth, streamHeight, measuredFps}; }

    void visible(boolean shown) { visible(shown, false); }

    /**
     * Shows or hides the page. {@code hold} means the page was left for another Widget Deck page: a running stream
     * keeps going without its video layer for {@link #HOLD_MS}, so coming back shows the picture without restarting the
     * camera. Otherwise (widgets closed, external display, helper gone, service stopping) the camera stops as before,
     * including a stream held a moment ago.
     */
    void visible(boolean shown, boolean hold) {
        if (closed) return;
        if (shown == visible) {
            if (!shown && !hold && held) {
                held = false;
                main.removeCallbacks(holdExpired);
                work(generation, () -> endHold("widgets closed"));
            }
            return;
        }
        visible = shown;
        saving = null;
        generation++;
        if (!shown) previewTest.leave();
        main.removeCallbacks(poll);
        main.removeCallbacks(hideControls);
        main.removeCallbacks(clearNotice);
        main.removeCallbacks(recordTick);
        main.removeCallbacks(holdExpired);
        state.notice = "";
        state.picture = false;
        resetView();
        if (state.mode == PodCameraWidget.CAMERA_OFF) {
            held = false;
            state.previewToken = nextOpenToken();
            return;
        }
        if (shown) {
            held = false;
            state.controls = true;
            // Reopening a page is an explicit new session, not the failed session's retry loop.
            int current = generation;
            work(current, () -> { if (current == generation) { stuckOn = null; resetTried = null; resumeHeld(); } });
            main.post(poll);
        } else if (hold) {
            held = true;
            main.postDelayed(holdExpired, HOLD_MS);
            work(generation, this::holdStream);
        } else {
            held = false;
            work(generation, () -> stopStream("page closed"));
        }
    }

    /** Fresh external-preview surface after a zero-frame timeout; retain the one-USB-reset limit. */
    boolean retryPreview() {
        if (closed || !visible || state.mode != PodCameraWidget.ERROR) return false;
        int current = generation;
        work(current, () -> { if (current == generation) stuckOn = null; });
        post(current, PodCameraWidget.STARTING, "Restarting the camera preview");
        main.removeCallbacks(poll);
        main.post(poll);
        return true;
    }

    private int entryHandled = -1;
    private int manualPage = -1;

    void entered(Object owner, long until, java.util.function.BooleanSupplier awake) {
        int page = generation;
        if (closed || !visible || entryHandled == page) return;
        entryHandled = page;
        // Snapshot access now. Never wait for a device or permission to appear during the dwell.
        PodCameraTest.Entry selected = previewTest.entryDevice(owner, until, awake);
        if (selected == null) return;
        main.postDelayed(() -> {
            if (closed || !visible || generation != page || manualPage == page) return;
            // A stopped UVC feed never resumes here. A newly selected, permitted
            // borescope can take its usual intentional-entry path after a swap.
            boolean stopped = state.mode == PodCameraWidget.CAMERA_OFF;
            PodCameraTest.Entry current = previewTest.entryDevice(owner, until, awake);
            if (!selected.matches(current)) return;
            previewTest.enter(owner, selected, until, () -> generation == page && awake.getAsBoolean());
            if (stopped && previewTest.busy()) main.post(poll);
        }, 250L);
    }

    private static final java.util.concurrent.atomic.AtomicInteger OPEN_SEQUENCE = new java.util.concurrent.atomic.AtomicInteger();

    private static int nextOpenToken() {
        return PodCameraWidget.OPEN_UVC | (OPEN_SEQUENCE.incrementAndGet() & PodCameraWidget.SEQUENCE);
    }

    void previewTap(Object owner, int token) {
        if (!visible || closed) return;
        if (PodCameraWidget.uvcPower(token)) {
            PrivilegeBridge bridge = helper.previewBridge();
            if (owner == null || bridge == null || owner != bridge.getConnectionIdentity()) return;
            if (token != PodCameraWidget.STOP_UVC && !helper.allowPreviewNow()) return;
            uvcPower(token);
            return;
        }
        manualPage = entryHandled = generation;
        if (state.mode != PodCameraWidget.CAMERA_OFF) previewTest.tap(owner, token);
    }

    // Only the current Pod session or the visible in-app preview can send these taps.
    void uvcPower(int token) {
        if (!visible || closed || previewTest.busy() || !PodCameraWidget.uvcPower(token)) return;
        if (token == PodCameraWidget.STOP_UVC) {
            if (state.mode != PodCameraWidget.LIVE || state.borescope || !state.controls) return;
            manualPage = entryHandled = ++generation;
            main.removeCallbacks(poll);
            main.removeCallbacks(hideControls);
            main.removeCallbacks(clearNotice);
            pendingBar.set(-1);
            resetView();
            endRecordingState();
            state.mode = PodCameraWidget.CAMERA_OFF;
            state.previewToken = nextOpenToken();
            state.notice = state.detail = "";
            state.picture = state.pictureAvailable = false;
            // Always drain the old stream before any subsequent open on the same worker.
            work(generation, () -> stopStream("Stop button"));
        } else {
            if (state.mode != PodCameraWidget.CAMERA_OFF || token != state.previewToken) return;
            manualPage = entryHandled = ++generation;
            state.mode = PodCameraWidget.STARTING;
            state.previewToken = 0;
            int current = generation;
            work(current, () -> { if (current == generation) stuckOn = null; });
            main.post(poll);
        }
        publish.run();
    }

    void action(int action) {
        if (closed || !visible || state.mode == PodCameraWidget.CAMERA_OFF) return;
        if (action == PodCameraWidget.ROTATE || action == PodCameraWidget.ZOOM || action == PodCameraWidget.SIZE) {
            if (!state.live() || !state.controls || state.picture != (action == PodCameraWidget.SIZE)
                    || (state.borescope && (scope == null || !scope.current() || scope.switching))) return;
            if (action == PodCameraWidget.ZOOM) {
                state.zoomOpen = !state.zoomOpen;
            } else {
                if (state.recording != PodCameraWidget.REC_OFF || recorder != null || mediaBusy.get() || uvcSaving.get()) return;
                if (action == PodCameraWidget.SIZE) {
                    if (!state.canCycle) return;
                    sizeRow(true);
                } else {
                    state.turns = (state.turns+1)&3;
                    if (!state.borescope && zoom.zoomed()) {
                        int current = generation;
                        work(current, () -> { if (current == generation) applyZoom(); });
                    }
                }
            }
            main.removeCallbacks(hideControls);
            if (!state.picture) main.postDelayed(hideControls, CONTROLS_MS);
            publish.run();
        } else if (action == PodCameraWidget.TOGGLE && state.live() && state.controls && state.picture) {
            // A tap on the picture closes the panel; the next one hides the controls.
            state.picture = false;
            main.removeCallbacks(hideControls);
            main.postDelayed(hideControls, CONTROLS_MS);
            publish.run();
        } else if (action == PodCameraWidget.PICTURE && state.live() && state.controls
                && (state.pictureAvailable || state.recording == PodCameraWidget.REC_OFF)) {
            if (state.borescope && (scope == null || scope.switching)) return;
            state.picture = !state.picture;
            state.zoomOpen = false;
            if (state.picture) {
                state.captureStyle = CameraStyle.get(context);
                sizeRow(false);
            }
            main.removeCallbacks(hideControls);
            if (!state.picture) main.postDelayed(hideControls, CONTROLS_MS);
            publish.run();
        } else if (action >= PodCameraWidget.STYLE_FULL && action <= PodCameraWidget.STYLE_POD) {
            if (!state.live() || !state.controls || !state.picture || mediaBusy.get() || recorder != null
                    || state.recording != PodCameraWidget.REC_OFF
                    || (state.borescope && (scope == null || scope.switching))) return;
            state.captureStyle = action - PodCameraWidget.STYLE_FULL;
            CameraStyle.set(context, state.captureStyle);
            sizeRow(false);
            publish.run();
        } else if (state.borescope && state.live() && state.controls && state.picture
                && (PodCameraWidget.pictureSet(action)
                    || action >= PodCameraWidget.PICTURE_PREV && action <= PodCameraWidget.PICTURE_RESET)) {
            if (scope != null) scope.adjust(action);
        } else if (action >= PodCameraWidget.PICTURE_PREV && action <= PodCameraWidget.PICTURE_RESET
                && state.live() && state.controls && state.picture) {
            int current = generation;
            work(current, () -> picture(current, action));
        } else if (PodCameraWidget.pictureSet(action) && state.live() && state.controls && state.picture) {
            // The dragged bar. Only the newest point is applied when the camera is still busy with the last.
            int current = generation;
            if (pendingBar.getAndSet(action - PodCameraWidget.PICTURE_SET) < 0) work(current, () -> pictureBar(current));
        } else if (action == PodCameraWidget.TOGGLE && state.live()) {
            state.controls = !state.controls;
            state.zoomOpen = false;
            main.removeCallbacks(hideControls);
            if (state.controls) main.postDelayed(hideControls, CONTROLS_MS);
            publish.run();
        } else if (action == PodCameraWidget.PHOTO && state.live() && state.controls) {
            main.removeCallbacks(hideControls);
            main.postDelayed(hideControls, CONTROLS_MS);
            PhotoSave shot = new PhotoSave();
            if (saving == null && submitMedia(shot.page, shot.input, () -> photo(shot.page, shot.input), shot::finished))
                saving = shot;
            else showNotice("Camera busy", NOTICE_MS);
        } else if (action == PodCameraWidget.RECORD && state.live() && state.controls) {
            main.removeCallbacks(hideControls);
            main.postDelayed(hideControls, CONTROLS_MS);
            CameraRecorder running = recorder;
            if (state.recording != PodCameraWidget.REC_OFF && running != null) {
                running.finish();
                endRecordingState();
                showNotice("Saving video…", 0L);
            } else if (running == null) {
                int current = generation;
                Scope input = scope;
                if (saving != null && saving.current()) saving.toggleRecord();
                else if (!submitMedia(current, input, () -> startRecording(current, input), null))
                    showNotice("Camera busy", NOTICE_MS);
            }
        } else if (action == PodCameraWidget.PAUSE && state.live() && state.controls
                && state.recording != PodCameraWidget.REC_OFF) {
            CameraRecorder running = recorder;
            if (running == null) return;
            main.removeCallbacks(hideControls);
            main.postDelayed(hideControls, CONTROLS_MS);
            long now = android.os.SystemClock.elapsedRealtime();
            boolean pausing = state.recording == PodCameraWidget.REC_ON;
            running.pause(pausing);
            if (pausing) {
                recordPausedAt = now;
            } else {
                if (recordPausedAt >= 0) recordPausedFor += now - recordPausedAt;
                recordPausedAt = -1;
            }
            state.recording = pausing ? PodCameraWidget.REC_PAUSED : PodCameraWidget.REC_ON;
            state.timer = recordedTime();
            main.removeCallbacks(recordTick);
            if (!pausing) main.postDelayed(recordTick, 250L);
            publish.run();
        } else if (action == PodCameraWidget.RETRY) {
            work(generation, () -> { stuckOn = null; resetTried = null; });
            main.removeCallbacks(poll);
            main.post(poll);
        } else if (action == PodCameraWidget.ALLOW
                && (state.mode == PodCameraWidget.CONSENT || state.mode == PodCameraWidget.DECLINED)) {
            declined = false;
            declinedDetail = "";
            int current = generation;
            work(current, () -> allow(current));
        } else if (action == PodCameraWidget.NOT_NOW && state.mode == PodCameraWidget.CONSENT) {
            declined = true;
            declinedDetail = "";
            state.mode = PodCameraWidget.DECLINED;
            state.detail = "";
            publish.run();
        }
    }

    void close() {
        previewTest.reset();
        visible(false);
        closed = true;
        worker.shutdown();
        media.shutdown();
    }

    /** The Pod screen's zoom changed (from the helper); photos, videos and screenshots follow it. */
    void zoom(float level, float centerX, float centerY) {
        if (closed || !visible) return;
        CameraZoom.View view = CameraZoom.clamp(level, centerX, centerY);
        if (view.equals(zoom)) return;
        zoom = view;
        // The numeric badge only changes at tenths. Always apply the exact transform.
        boolean changed = state.zoomOpen ? state.zoomLevel != view.zoom()
                : Math.round(state.zoomLevel * 10f) != Math.round(view.zoom() * 10f);
        state.zoomLevel = view.zoom();
        if (changed && state.controls && state.live() && !state.picture) {
            main.removeCallbacks(hideControls);
            main.postDelayed(hideControls, CONTROLS_MS);
            publish.run();
        }
        if (scope != null) return;
        int current = generation;
        work(current, () -> { if (current == generation) applyZoom(); });
    }

    /**
     * A widget screenshot of this page: the helper's frame has a clear middle (the video is its own
     * layer), so while live the latest camera frame goes underneath, scaled like the video layer.
     * {@code done} runs on the main thread with the picture to save (the original if anything fails).
     */
    void screenshot(byte[] pagePng, Consumer<byte[]> done) {
        if (closed || !visible || !state.live() || pagePng == null) { done.accept(pagePng); return; }
        try {
            Scope input = scope;
            Runnable capture = () -> {
                byte[] result = compose(pagePng, input);
                main.post(() -> done.accept(input == null || input.current() ? result : pagePng));
            };
            if (input == null) worker.execute(capture);
            else if (!submitMedia(generation, input, capture, null)) done.accept(pagePng);
        } catch (RuntimeException rejected) {
            done.accept(pagePng);
        }
    }

    // ---- worker thread ----

    /**
     * Runs one step on the worker. A step that throws (USB calls can, on odd devices) stops the
     * stream and shows the error instead of taking Toolkit down with it.
     */
    private void work(int current, Runnable step) {
        worker.execute(() -> {
            try {
                step.run();
            } catch (RuntimeException failure) {
                Log.w(TAG, "Camera step failed: " + failure.getClass().getSimpleName());
                String failed = attempting;
                try { stopStream(); } catch (RuntimeException ignored) { releaseStream(); }
                if (failed != null) stuckOn = failed;
                post(current, PodCameraWidget.ERROR, "Camera error (" + failure.getClass().getSimpleName() + ")");
            }
        });
    }

    private boolean claimStream() {
        synchronized (STREAMS) {
            if (streaming != null && streaming != this) return false;
            streaming = this;
            return true;
        }
    }

    private void releaseStream() {
        synchronized (STREAMS) { if (streaming == this) streaming = null; }
    }

    private void tick(int current) {
        if (current != generation || previewTest.busy()) return;
        UsbManager usb = context.getSystemService(UsbManager.class);
        CameraInput input = camera(usb);
        UsbDevice found = input.video();
        if (handle != 0) {
            int[] stats = UvcStream.stats(handle);
            boolean same = found != null && found.getDeviceName().equals(deviceName);
            long now = android.os.SystemClock.elapsedRealtime();
            if (stats[0] != lastFrames) { lastFrames = stats[0]; lastFrameAt = now; }
            if (now - fpsAt >= 2000L) {
                measuredFps = (stats[0] - fpsFrames) * 1000f / Math.max(1L, now - fpsAt);
                fpsFrames = stats[0];
                fpsAt = now;
            }
            boolean stalled = now - lastFrameAt > (lastFrames == 0 ? FIRST_FRAME_MS : STALL_MS);
            if (stalled && lastFrames == 0 && same && stats[1] == UvcStream.ERROR_NONE && !deviceName.equals(resetTried)) {
                // Some cameras occasionally send nothing after being plugged in; a USB reset is like
                // replugging it. Once per plug-in; the next tick starts the camera again.
                String name = deviceName;
                int fd = connection == null ? -1 : connection.getFileDescriptor();
                UvcStream.stop(handle);
                handle = 0;
                int result = fd < 0 ? -1 : UvcStream.resetDevice(fd);
                Log.w(TAG, "No video from the camera; USB reset " + (result == 0 ? "done" : "failed " + result));
                stopStream();
                resetTried = name;
                resetAt = now;
                post(current, PodCameraWidget.STARTING, "Restarting the camera");
                return;
            }
            if (stats[1] != UvcStream.ERROR_NONE || !same || stalled) {
                boolean gone = !same || stats[1] == UvcStream.ERROR_GONE;
                boolean firstFrameTimeout = same && stalled && lastFrames == 0 && stats[1] == UvcStream.ERROR_NONE;
                Surface failedSurface = surface;
                Log.w(TAG, "Camera stream ended: error " + stats[1] + "/" + stats[3] + " frames " + stats[0]
                        + (stalled ? " stalled" : "") + (same ? "" : " unplugged"));
                String failed = deviceName;
                stopStream();
                if (!gone) stuckOn = failed;
                unplugged = gone;
                post(current, gone ? PodCameraWidget.NO_CAMERA : PodCameraWidget.ERROR,
                        gone ? "Camera unplugged" : lastFrames == 0 ? NO_VIDEO_REPLUG
                                : "The camera stopped sending video");
                if (firstFrameTimeout) main.post(() -> {
                    if (current == generation && visible && !closed) helper.firstFrameTimeout(failedSurface);
                });
                return;
            }
            if (stats[2] != 0) {
                // The video layer went away (power menu, page rebuilt); ask for a new one.
                Surface replacement = helper.open(choice.frame.width(), choice.frame.height());
                if (replacement != null) {
                    UvcStream.setSurface(handle, replacement);
                    releaseSurface();
                    surface = replacement;
                }
            }
            if (stats[0] > 0) postLive(current);
            return;
        }
        if (found == null) {
            stuckOn = null;
            // A real replug allows another reset; the reset itself may hide the camera for a moment.
            if (android.os.SystemClock.elapsedRealtime() - resetAt > 4000L) resetTried = null;
            if (input.supercamera()) {
                unplugged = false;
                if (!previewTest.offer(usb, () -> current == generation && visible && !closed)) {
                    // External previews have no Pod surface bridge. Settings offers its own manual button.
                    boolean setup = helper.previewBridge() == null && DepstechTest.find(usb) != null;
                    post(current, PodCameraWidget.UNSUPPORTED, setup ? PodCameraWidget.SCOPE_SETUP : SUPERCAMERA_DETAIL);
                }
            } else post(current, PodCameraWidget.NO_CAMERA, unplugged ? "Camera unplugged" : "");
            return;
        }
        unplugged = false;
        if (!cameraPermission()) {
            // Android won't give any app USB access to a video device without its Camera permission.
            post(current, declined ? PodCameraWidget.DECLINED : PodCameraWidget.CONSENT, declined ? declinedDetail : "");
            return;
        }
        if (found.getDeviceName().equals(stuckOn)) return;
        start(usb, found, current);
    }

    /** After the user tapped Allow on the Pod screen: Shizuku or Root turns on the Camera permission. */
    private void allow(int current) {
        if (current != generation) return;
        post(current, PodCameraWidget.STARTING, "Turning on camera access");
        boolean granted = helper.grantCamera();
        if (!granted || !cameraPermission()) {
            declined = true;
            declinedDetail = granted ? "Android didn't allow it." : "Needs Shizuku or Root access.";
            post(current, PodCameraWidget.DECLINED, declinedDetail);
            return;
        }
        Log.i(TAG, "Camera permission turned on after Allow");
        stuckOn = null;
        tick(current);
    }

    private boolean cameraPermission() {
        return context.checkSelfPermission(android.Manifest.permission.CAMERA)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private void start(UsbManager usb, UsbDevice device, int current) {
        attempting = device.getDeviceName();
        if (!claimStream()) {
            // The other screen still has it (it lets go when it's hidden); try again next tick.
            post(current, PodCameraWidget.STARTING, "Camera in use on the other screen");
            return;
        }
        post(current, PodCameraWidget.STARTING, "");
        if (!usb.hasPermission(device)) {
            int granted = helper.grant(device.getDeviceName());
            boolean permitted = granted > 0 && permitted(usb, device);
            Log.i(TAG, "USB access: grant " + granted + ", permitted " + permitted);
            if (!permitted) {
                releaseStream();
                String problem = granted > 0 ? "Android didn't keep USB access" : PodCameraHost.grantProblem(granted);
                fail(current, device, PodCameraWidget.NO_ACCESS, problem + " · code " + granted);
                return;
            }
        }
        UsbDeviceConnection opened = usb.openDevice(device);
        if (opened == null) {
            releaseStream();
            fail(current, device, PodCameraWidget.ERROR, "Couldn't open the camera");
            return;
        }
        UvcDescriptors.Choice picked = UvcDescriptors.parse(opened.getRawDescriptors());
        if (!picked.usable()) {
            opened.close();
            releaseStream();
            fail(current, device, PodCameraWidget.UNSUPPORTED, picked.problem);
            return;
        }
        // The camera settings page shows what this camera offers and lets the user pick its size.
        String cameraId = CameraInfo.id(device.getVendorId(), device.getProductId());
        CameraInfo.remember(context, cameraId, device.getProductName(), picked.frames);
        int[] chosen = CameraInfo.videoSize(context, cameraId);
        if (chosen != null) picked.select(chosen[0], chosen[1]);
        activeUvc = CameraInfo.last(context);
        streamW = picked.frame.width();
        streamH = picked.frame.height();
        UsbInterface vc = find(device, picked.controlInterface, 0), vs = find(device, picked.streamInterface, 0);
        connection = opened; choice = picked; deviceName = device.getDeviceName();
        // Record each claim as it succeeds, so a half-finished claim is still handed back to the kernel.
        if (vc != null && opened.claimInterface(vc, true)) control = vc;
        if (control != null && vs != null && opened.claimInterface(vs, true)) stream0 = vs;
        if (control == null || stream0 == null) {
            stopStream();
            fail(current, device, PodCameraWidget.ERROR, "Couldn't claim the camera");
            return;
        }
        opened.setInterface(vs);
        int streamInterface = picked.streamInterface;
        byte[] probe = UvcDescriptors.probe(picked);
        byte[] agreed = new byte[probe.length];
        boolean negotiated = opened.controlTransfer(0x21, 0x01, 0x0100, streamInterface, probe, probe.length, TIMEOUT_MS) == probe.length
                && opened.controlTransfer(0xA1, 0x81, 0x0100, streamInterface, agreed, agreed.length, TIMEOUT_MS) >= 26
                && agreed[2] == probe[2] && agreed[3] == probe[3]
                && opened.controlTransfer(0x21, 0x01, 0x0200, streamInterface, agreed, agreed.length, TIMEOUT_MS) == agreed.length;
        if (!negotiated) {
            stopStream();
            fail(current, device, PodCameraWidget.ERROR, "Camera didn't accept the video mode");
            return;
        }
        int payload = UvcDescriptors.maxPayload(agreed);
        UvcDescriptors.Alt alt = picked.altFor(payload > 0 ? payload : Integer.MAX_VALUE);
        UsbInterface streaming = alt == null ? null : find(device, streamInterface, alt.setting());
        if (streaming == null || !opened.setInterface(streaming)) {
            stopStream();
            fail(current, device, PodCameraWidget.ERROR, "Camera bandwidth unavailable");
            return;
        }
        int width = picked.frame.width(), height = picked.frame.height();
        Surface video = current == generation ? helper.open(width, height) : null;
        if (video == null) {
            stopStream();
            if (current == generation) fail(current, device, PodCameraWidget.ERROR, "Couldn't show the video");
            return;
        }
        surface = video;
        if (!UvcStream.load()) {
            Log.w(TAG, "Camera library didn't load");
            stopStream();
            fail(current, device, PodCameraWidget.ERROR, "Camera support is missing");
            return;
        }
        lastFrames = 0;
        lastFrameAt = android.os.SystemClock.elapsedRealtime();
        handle = UvcStream.start(opened.getFileDescriptor(), picked.endpoint, alt.packetBytes(), width, height, video);
        int[] started = handle == 0 ? null : UvcStream.stats(handle);
        if (started == null || started[1] != UvcStream.ERROR_NONE) {
            String code = started == null ? "start " + UvcStream.lastStartProblem()
                    : "error " + started[1] + "/" + started[3];
            Log.w(TAG, "Camera stream didn't start: " + code + " endpoint 0x" + Integer.toHexString(picked.endpoint)
                    + " alt " + alt.setting() + " packet " + alt.packetBytes() + " " + width + "x" + height);
            stopStream();
            fail(current, device, PodCameraWidget.ERROR, "The camera didn't start · " + code);
            return;
        }
        Log.i(TAG, "Camera streaming " + width + "x" + height + " alt " + alt.setting() + " packet " + alt.packetBytes());
        streamStopped = false;
        streamWidth = width;
        streamHeight = height;
        measuredFps = 0;
        fpsFrames = 0;
        fpsAt = lastFrameAt;
        applyZoom();
        readPicture(current, device);
    }

    /** Android's answer right after the helper granted access; re-asked briefly in case it lags. */
    private static boolean permitted(UsbManager usb, UsbDevice device) {
        for (int attempt = 0; attempt < 3; attempt++) {
            if (usb.hasPermission(device)) return true;
            android.os.SystemClock.sleep(150);
        }
        return false;
    }

    // ---- Holding the stream while the page is away (worker thread) ----

    /** The page was left for another page: the stream keeps running without a video layer, or stops if there's none. */
    private void holdStream() {
        if (handle == 0) { stopStream("left the page"); return; }
        // Leaving the page ends a recording, as before; the stream itself keeps going.
        CameraRecorder running = recorder;
        if (running != null) running.finish();
        UvcStream.setSurface(handle, null);  // first, so nothing draws into the layer being closed
        if (surface != null) helper.close();
        releaseSurface();
        holding = true;
        Log.i(TAG, "Camera kept streaming off the page, frames " + frames());
    }

    /** Back on the page: a held stream carries on; the next tick sees it has no video layer and asks for one. */
    private void resumeHeld() {
        if (!holding) return;
        holding = false;
        if (handle == 0) return;
        lastFrameAt = android.os.SystemClock.elapsedRealtime();  // stall timing restarts from now
        applyZoom();  // the screen came back at 1x
        Log.i(TAG, "Camera back on the page without a restart, frames " + frames());
    }

    /** A held stream ends: the widgets closed, or the page stayed away for {@link #HOLD_MS}. */
    private void endHold(String why) {
        if (holding) stopStream(why);
    }

    private int frames() {
        int[] stats = handle == 0 ? null : UvcStream.stats(handle);
        return stats == null ? 0 : stats[0];
    }

    /** Stops the camera and says why in the log (a stop used to leave no line). */
    private void stopStream(String why) {
        if (connection != null || handle != 0) Log.i(TAG, "Camera stopped: " + why + ", frames " + frames());
        stopStream();
    }

    private void stopStream() {
        streamRevision++;
        holding = false;
        streamStopped = true;
        streamWidth = 0;
        streamHeight = 0;
        measuredFps = 0;
        // The recording saves what it has; it holds its own tap, so stopping the stream is safe.
        CameraRecorder running = recorder;
        if (running != null) running.finish();
        if (handle != 0) { UvcStream.stop(handle); handle = 0; }
        if (surface != null) helper.close();
        releaseSurface();
        UsbDeviceConnection opened = connection;
        connection = null;
        if (opened != null) {
            int fd = opened.getFileDescriptor();
            try { if (stream0 != null) opened.setInterface(stream0); } catch (RuntimeException ignored) {}
            if (stream0 != null) opened.releaseInterface(stream0);
            if (control != null) opened.releaseInterface(control);
            // Give the interfaces back to the kernel's video driver, as they were before.
            if (UvcStream.load()) {
                if (stream0 != null) UvcStream.reattach(fd, stream0.getId());
                if (control != null) UvcStream.reattach(fd, control.getId());
            }
            opened.close();
        }
        control = null; stream0 = null; choice = null; deviceName = null;
        if (!pictureControls.isEmpty()) {
            pictureControls.clear();
            main.post(() -> { if (!state.borescope) { state.pictureAvailable = false; state.picture = false; } });
        }
        releaseStream();
    }

    /** Tells the stream which part of each frame recordings keep. */
    private void applyZoom() {
        if (handle == 0 || choice == null) return;
        int[] crop = CameraZoom.crop(choice.frame.width(), choice.frame.height(), sensorZoom());
        UvcStream.zoom(handle, crop[0], crop[1], crop[2], crop[3]);
    }

    // ---- picture controls (worker thread) ----

    /** Reads the camera's picture controls and puts back what was saved for this camera model. */
    private void readPicture(int current, UsbDevice device) {
        pictureControls.clear();
        pictureCamera = String.format(Locale.ROOT, "%04x:%04x", device.getVendorId(), device.getProductId());
        if (choice != null && choice.processingUnit >= 0) {
            android.content.SharedPreferences saved = context.getSharedPreferences(PICTURE_PREFS, Context.MODE_PRIVATE);
            boolean reset = saved.getBoolean(PICTURE_RESET_PENDING, false);
            for (UvcPicture.Kind kind : UvcPicture.supported(choice.processingControls)) {
                Integer value = pictureGet(kind, UvcPicture.GET_CUR);
                Integer min = value == null ? null : pictureGet(kind, UvcPicture.GET_MIN);
                Integer max = min == null ? null : pictureGet(kind, UvcPicture.GET_MAX);
                if (max == null) continue;
                Integer resolution = pictureGet(kind, UvcPicture.GET_RES), def = pictureGet(kind, UvcPicture.GET_DEF);
                UvcPicture.Control control = UvcPicture.control(kind, min, max,
                        resolution == null ? 1 : resolution, def == null ? value : def, value);
                if (control == null) continue;
                String key = pictureKey(kind);
                int want = saved.contains(key) ? control.clamp(saved.getInt(key, control.value))
                        : reset ? control.def : control.value;
                if (want != control.value && pictureSet(kind, want)) control.value = readBack(control, want);
                pictureControls.add(control);
            }
            if (reset) saved.edit().remove(PICTURE_RESET_PENDING).apply();
        }
        pictureIndex = Math.max(0, Math.min(pictureIndex, pictureControls.size() - 1));
        Log.i(TAG, "Picture controls: " + pictureControls.size());
        publishPicture(current);
    }

    private void picture(int current, int action) {
        if (current != generation || handle == 0 || pictureControls.isEmpty()) return;
        UvcPicture.Control shown = pictureControls.get(pictureIndex);
        if (action == PodCameraWidget.PICTURE_PREV || action == PodCameraWidget.PICTURE_NEXT) {
            pictureIndex = Math.floorMod(pictureIndex + (action == PodCameraWidget.PICTURE_NEXT ? 1 : -1),
                    pictureControls.size());
        } else if (action == PodCameraWidget.PICTURE_DOWN || action == PodCameraWidget.PICTURE_UP) {
            int want = shown.stepped(action == PodCameraWidget.PICTURE_UP ? 1 : -1);
            if (want == shown.value) return;
            if (pictureSet(shown.kind, want)) {
                shown.value = readBack(shown, want);
                context.getSharedPreferences(PICTURE_PREFS, Context.MODE_PRIVATE).edit()
                        .putInt(pictureKey(shown.kind), shown.value).apply();
            }
        } else if (action == PodCameraWidget.PICTURE_RESET) {
            android.content.SharedPreferences.Editor editor =
                    context.getSharedPreferences(PICTURE_PREFS, Context.MODE_PRIVATE).edit();
            for (UvcPicture.Control control : pictureControls) {
                if (control.value != control.def && pictureSet(control.kind, control.def))
                    control.value = readBack(control, control.def);
                editor.remove(pictureKey(control.kind));
            }
            editor.apply();
        }
        publishPicture(current);
    }

    /** The shown control to the newest point of the dragged bar (0..1000). */
    private void pictureBar(int current) {
        int permille = pendingBar.getAndSet(-1);
        if (permille < 0 || current != generation || handle == 0 || pictureControls.isEmpty()) return;
        UvcPicture.Control shown = pictureControls.get(pictureIndex);
        int want = shown.at(permille / 1000f);
        if (want == shown.value || !pictureSet(shown.kind, want)) return;
        shown.value = readBack(shown, want);
        context.getSharedPreferences(PICTURE_PREFS, Context.MODE_PRIVATE).edit()
                .putInt(pictureKey(shown.kind), shown.value).apply();
        publishPicture(current);
    }

    private void publishPicture(int current) {
        boolean available = !pictureControls.isEmpty();
        UvcPicture.Control shown = available ? pictureControls.get(pictureIndex) : null;
        String label = shown == null ? "" : shown.kind.label(), value = shown == null ? "" : shown.text();
        float fraction = shown == null ? 0f : shown.fraction();
        main.post(() -> {
            if (current != generation || closed) return;
            state.pictureAvailable = available;
            if (!available && state.recording != PodCameraWidget.REC_OFF) state.picture = false;
            state.pictureLabel = label;
            state.pictureValue = value;
            state.pictureFraction = fraction;
            publish.run();
        });
    }

    /** Whether any camera has picture settings saved (Widget Deck's Reset picture settings). */
    static boolean hasSavedPicture(Context context) {
        for (String key : context.getSharedPreferences(PICTURE_PREFS, Context.MODE_PRIVATE).getAll().keySet())
            if (!key.equals(PICTURE_RESET_PENDING)) return true;
        return false;
    }

    /**
     * Forgets every camera's saved picture settings. A camera keeps its values while it stays
     * powered, so the next camera to start is also put back to its own defaults.
     */
    static void resetPictureSettings(Context context) {
        context.getSharedPreferences(PICTURE_PREFS, Context.MODE_PRIVATE).edit().clear()
                .putBoolean(PICTURE_RESET_PENDING, true).apply();
    }

    private String pictureKey(UvcPicture.Kind kind) {
        return pictureCamera + ":" + Integer.toHexString(kind.selector());
    }

    private Integer pictureGet(UvcPicture.Kind kind, int request) {
        UsbDeviceConnection opened = connection;
        if (opened == null || choice == null) return null;
        byte[] data = new byte[2];
        int read = opened.controlTransfer(0xA1, request, UvcPicture.value(kind),
                UvcPicture.index(choice.processingUnit, choice.controlInterface), data, 2, PICTURE_TIMEOUT_MS);
        return read == 2 ? UvcPicture.decode(kind, data) : null;
    }

    private boolean pictureSet(UvcPicture.Kind kind, int value) {
        UsbDeviceConnection opened = connection;
        if (opened == null || choice == null) return false;
        byte[] data = UvcPicture.encode(value);
        return opened.controlTransfer(0x21, UvcPicture.SET_CUR, UvcPicture.value(kind),
                UvcPicture.index(choice.processingUnit, choice.controlInterface), data, 2, PICTURE_TIMEOUT_MS) == 2;
    }

    /** What the camera now reports; the requested value if it doesn't say. */
    private int readBack(UvcPicture.Control control, int requested) {
        Integer now = pictureGet(control.kind, UvcPicture.GET_CUR);
        return now == null ? requested : control.clamp(now);
    }

    private void releaseSurface() {
        if (surface != null) { try { surface.release(); } catch (RuntimeException ignored) {} }
        surface = null;
    }

    static Bitmap rotatePhoto(Bitmap frame, int turns) {
        if ((turns & 3) == 0) return frame;
        Matrix rotation = new Matrix();
        rotation.setRotate(-90f * (turns & 3));
        return Bitmap.createBitmap(frame,0,0,frame.getWidth(),frame.getHeight(),rotation,false);
    }

    private void photo(int current, Scope input) {
        if (current != generation || (input == null ? handle == 0 || choice == null : !input.current())) return;
        CameraInfo.Size size = input == null ? null : CameraInfo.scopeSize(context);
        int width = input == null ? choice.frame.width() : size.width();
        int height = input == null ? choice.frame.height() : size.height();
        int style = CameraStyle.get(context);
        Bitmap frame = null, zoomed = null;
        String result;
        try {
            frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            if (input != null) {
                Bitmap source = input.snapshot();
                if (source == null) return;
                try { input.feed.draw(source, frame, sensorZoom()); }
                finally { source.recycle(); }
                if (!input.current()) return;
            }
            CameraZoom.View captureZoom = input == null ? zoom : CameraZoom.View.NONE;
            boolean captured = input != null || UvcStream.snapshot(handle, frame);
            if (captured && state.turns != 0) {
                Bitmap upright = rotatePhoto(frame, state.turns);
                if (upright != frame) frame.recycle();
                frame = upright;
                width = frame.getWidth();
                height = frame.getHeight();
            }
            if (!captured) {
                result = "Couldn't take photo";
            } else if (style != CameraStyle.FULL) {
                // Round: what the screen shows in its black glass, clear outside it.
                if (style == CameraStyle.POD) zoomed = CameraPodFrame.photo(context,frame,CameraZoom.crop(width,height,captureZoom));
                else {
                    Bitmap round = CameraStyle.roundPhoto(frame, CameraZoom.crop(width, height, captureZoom));
                    try { zoomed = ScreenGlass.round(round); } finally { round.recycle(); }
                }
                ByteArrayOutputStream png = new ByteArrayOutputStream(512 * 1024);
                if (!zoomed.compress(Bitmap.CompressFormat.PNG, 100, png)) throw new IOException("PNG");
                if (input != null && !input.current()) return;
                WidgetScreenshotStore.saveCameraPhoto(context, png.toByteArray());
                result = "Photo saved";
            } else {
                // A zoomed screen saves what it shows, at the camera's full frame size.
                CameraZoom.View view = captureZoom;
                if (view.zoomed()) {
                    int[] crop = CameraZoom.crop(width, height, view);
                    Bitmap part = Bitmap.createBitmap(frame, crop[0], crop[1], crop[2], crop[3]);
                    zoomed = Bitmap.createScaledBitmap(part, width, height, true);
                    if (part != zoomed && part != frame) part.recycle();
                }
                ByteArrayOutputStream jpeg = new ByteArrayOutputStream(256 * 1024);
                if (!(zoomed != null ? zoomed : frame).compress(Bitmap.CompressFormat.JPEG, input == null ? 92 : 100, jpeg))
                    throw new IOException("JPEG");
                if (input != null && !input.current()) return;
                WidgetScreenshotStore.saveCameraPhoto(context, jpeg.toByteArray());
                result = "Photo saved";
            }
        } catch (IOException | RuntimeException | OutOfMemoryError failure) {
            result = "Couldn't save photo";
        } finally {
            if (zoomed != null && zoomed != frame) zoomed.recycle();
            if (frame != null) frame.recycle();
        }
        String message = result;
        main.post(() -> { if (current == generation && (input == null || input.current())) showNotice(message, NOTICE_MS); });
    }

    private void startRecording(int current, Scope input) {
        if (current != generation || recorder != null
                || (input == null ? handle == 0 || choice == null : !input.current())) return;
        if (!CameraRecorder.roomToStart()) {
            main.post(() -> { if (current == generation) showNotice("Not enough storage to record", NOTICE_MS); });
            return;
        }
        CameraInfo.Size size = input == null ? null : CameraInfo.scopeSize(context);
        int width = input == null ? choice.frame.width() : size.width();
        int height = input == null ? choice.frame.height() : size.height();
        int style=CameraStyle.get(context), side=CameraStyle.roundSide(width,height);
        boolean pod=style==CameraStyle.POD;
        if (pod && side==0) {
            main.post(() -> { if (current==generation) showNotice("Camera image too small for this style",NOTICE_MS); });
            return;
        }
        boolean round = style != CameraStyle.FULL && side > 0;
        if (round) width = height = pod ? Math.min(CameraPodFrame.SCREEN_SIDE,side) : side;
        long tap = input == null ? UvcStream.tapAttach(handle, width, height, round) : 0;
        if (input == null && tap == 0) {
            main.post(() -> { if (current == generation) showNotice("Couldn't start recording", NOTICE_MS); });
            return;
        }
        CameraRecorder.Frames frames = input == null ? CameraRecorder.fromTap(tap)
                : new BorescopeVideoFrames(input.feed, width, height, round, this::sensorZoom);
        CameraRecorder started;
        try {
            if (pod) frames=new CameraPodVideoFrames(context,frames,width,state.turns);
            started = new CameraRecorder(context,frames,pod?CameraPodFrame.VIDEO_WIDTH:width,
                    pod?CameraPodFrame.VIDEO_HEIGHT:height, input == null ? 30 : size.fps(),
                    pod ? 0 : state.turns, input != null && style == CameraStyle.FULL, this::recordingEnded);
        } catch (RuntimeException | OutOfMemoryError failure) {
            frames.release();
            main.post(() -> { if (current==generation) showNotice("Couldn't start recording",NOTICE_MS); });
            return;
        }
        if (input == null) recorder = started;
        else synchronized (input) {
            if (!input.current() || recorder != null) { frames.release(); return; }
            recorder = started;
        }
        main.post(() -> { if (input == null || input.current()) recordingStarted(current, started); });
        try {
            started.start();
        } catch (RuntimeException | OutOfMemoryError failure) {
            frames.release();
            recordingEnded(started, false, "Couldn't start recording");
        }
    }

    private void recordingStarted(int current, CameraRecorder started) {
        if (recorder != started || current != generation || closed) return;
        recordStartAt = android.os.SystemClock.elapsedRealtime();
        recordPausedFor = 0;
        recordPausedAt = -1;
        state.recording = PodCameraWidget.REC_ON;
        state.timer = recordedTime();
        main.removeCallbacks(recordTick);
        main.postDelayed(recordTick, 250L);
        publish.run();
    }

    /** Any thread; once per recording. */
    private void recordingEnded(CameraRecorder ended, boolean saved, String message) {
        Log.i(TAG, "Recording ended: " + (saved ? "saved" : "not saved"));
        main.post(() -> {
            if (recorder != ended) return;
            recorder = null;
            boolean wasShowing = state.recording != PodCameraWidget.REC_OFF;
            endRecordingState();
            if (PodCameraWidget.noticeInBubble(visible && !closed, state.live(), streamStopped)) {
                // Left the page, closed the widgets or unplugged the camera: the page can't show it.
                helper.notice(PodCameraWidget.noticeFor(saved, message));
                if (!closed && visible) { state.notice = ""; publish.run(); }
                return;
            }
            if (wasShowing || saved || state.notice.startsWith("Saving")) showNotice(message, 2400L);
            else publish.run();
        });
    }

    private void endRecordingState() {
        main.removeCallbacks(recordTick);
        state.recording = PodCameraWidget.REC_OFF;
        state.timer = "";
    }

    /** Main thread. A duration of 0 keeps the notice until it's replaced. */
    private void showNotice(String text, long duration) {
        state.notice = text;
        main.removeCallbacks(clearNotice);
        if (duration > 0) main.postDelayed(clearNotice, duration);
        publish.run();
    }

    private String recordedTime() {
        long now = android.os.SystemClock.elapsedRealtime();
        long ms = Math.max(0L, (recordPausedAt >= 0 ? recordPausedAt : now) - recordStartAt - recordPausedFor);
        long seconds = ms / 1000L;
        return seconds >= 3600L
                ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", seconds / 3600L, seconds / 60L % 60L, seconds % 60L)
                : String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60L, seconds % 60L);
    }

    /** Worker thread: the latest frame under the page, cut to the round screen. */
    private byte[] compose(byte[] pagePng, Scope input) {
        if (input == null ? handle == 0 || choice == null : !input.current()) return pagePng;
        Bitmap frame = null, page = null, out = null;
        try {
            if (input != null) {
                frame = input.snapshot();
                if (frame == null) return pagePng;
            } else {
                frame = Bitmap.createBitmap(choice.frame.width(), choice.frame.height(), Bitmap.Config.ARGB_8888);
                if (!UvcStream.snapshot(handle, frame)) return pagePng;
            }
            int width = frame.getWidth(), height = frame.getHeight();
            page = BitmapFactory.decodeByteArray(pagePng, 0, pagePng.length);
            if (page == null || page.getWidth() != 416 || page.getHeight() != 416) return pagePng;
            out = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);
            // Placed like the video layer, zoom included.
            Matrix placement = new Matrix();
            placement.setValues(CameraZoom.transform(width,height,zoom,state.turns));
            BitmapShader video = new BitmapShader(frame, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            video.setLocalMatrix(placement);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            paint.setShader(video);
            if (input != null) input.feed.applyPicture(paint);
            canvas.drawCircle(208f, 208f, 208f, paint);
            canvas.drawBitmap(page, 0f, 0f, null);
            ByteArrayOutputStream png = new ByteArrayOutputStream(400_000);
            if (!out.compress(Bitmap.CompressFormat.PNG, 100, png)) return pagePng;
            byte[] result = png.toByteArray();
            return result.length <= WidgetScreenshotFrame.MAX_PNG_BYTES ? result : pagePng;
        } catch (RuntimeException | OutOfMemoryError failure) {
            return pagePng;
        } finally {
            if (frame != null) frame.recycle();
            if (page != null) page.recycle();
            if (out != null) out.recycle();
        }
    }

    private void fail(int current, UsbDevice device, int mode, String detail) {
        Log.w(TAG, "Camera step failed: " + detail);
        stuckOn = device.getDeviceName();
        post(current, mode, detail);
    }

    private void post(int current, int mode, String detail) {
        main.post(() -> {
            // A cleanup failure must not turn manual Stop into a retryable auto-start.
            if (current != generation || closed || state.mode == PodCameraWidget.CAMERA_OFF) return;
            if (state.mode == mode && state.detail.equals(detail)) return;
            previewTest.reset();
            state.mode = mode;
            state.detail = detail;
            state.controls = true;
            main.removeCallbacks(hideControls);
            publish.run();
        });
    }

    private void postLive(int current) {
        main.post(() -> {
            if (current != generation || closed || state.live()) return;
            state.mode = PodCameraWidget.LIVE;
            state.detail = "";
            state.controls = true;
            main.removeCallbacks(hideControls);
            main.postDelayed(hideControls, CONTROLS_MS);
            publish.run();
        });
    }

    static final String SUPERCAMERA_DETAIL = "DEPSTECH detected · Use DEPSTECHCAM";
    record CameraInput(UsbDevice video, boolean supercamera) {}

    // Only a video-class interface can reach the existing permission and streaming path.
    // The vendor-specific interface is a status hint, even if enumerated before a UVC camera.
    static CameraInput camera(UsbManager usb) {
        boolean supercamera = false;
        if (usb != null) for (UsbDevice device : usb.getDeviceList().values()) {
            if (PodCameraHost.videoDevice(device)) return new CameraInput(device, false);
            for (int i = 0; !supercamera && i < device.getInterfaceCount(); i++) {
                UsbInterface face = device.getInterface(i);
                supercamera = matchesSupercamera(device.getVendorId(), device.getProductId(),
                        face.getInterfaceClass(), face.getInterfaceSubclass(), face.getInterfaceProtocol());
            }
        }
        return new CameraInput(null, supercamera);
    }

    static boolean matchesSupercamera(int vendor, int product, int type, int subclass, int protocol) {
        return vendor == 0x3301 && product == 0x200a && type == 0xff && subclass == 0xf0 && protocol == 1;
    }

    private static UsbInterface find(UsbDevice device, int id, int alternate) {
        for (int index = 0; index < device.getInterfaceCount(); index++) {
            UsbInterface candidate = device.getInterface(index);
            if (candidate.getId() == id && candidate.getAlternateSetting() == alternate) return candidate;
        }
        return null;
    }
}
