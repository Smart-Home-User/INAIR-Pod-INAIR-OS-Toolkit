package app.inairos.toolkit;

import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Point;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Helper-owned INAIR centered host. Does not change density, eye packing, native
 * tracking, cursor style/visibility, controller state or the selected backend.
 * One owned modal at a time; callers retain and validate their actual task target.
 */
final class NativePopupHost {
    private enum CloseTrigger { OWNER, FOCUS, DISPLAY, HEALTH, HOVER_RECHECK, ATTACH, SURFACE, DESTROY, INPUT }
    /** Fixed codes only: never log window titles, task identities or exception text. */
    private enum OpenRefusal {
        NON_INTERACTIVE, SDK_UNSUPPORTED, DESTROYED, NOT_PERMITTED,
        SURFACE_PRESENT, NO_DISPLAY_MANAGER, NO_CONTENT, HELPER_UID,
        SNAPSHOT_UNAVAILABLE, HOST_INVENTORY_UNKNOWN, HOST_OCCUPIED,
        WORKER_INTERRUPTED, WORKER_EXCEPTION, REQUEST_SUPERSEDED,
        PREPARATION_STALE,
        ATTACH_INVENTORY_UNKNOWN, ATTACH_HOST_OCCUPIED, ATTACH_CURRENT_CHANGED,
        ATTACH_HOST_MISSING, ATTACH_WINDOW_MANAGER_MISSING, ATTACH_SOURCE_MISSING,
        ATTACH_PERMISSION, ATTACH_BAD_TOKEN, ATTACH_EXCEPTION
    }
    private enum MetadataStage { READERS, INVENTORY, HOST, OUTPUT, SOURCE, POWER, LOCK, FOCUS }
    private enum MetadataFailure {
        NO_MANAGER, MULTIPLE_HOSTS, HOST_OWNER_UNVERIFIED, MULTIPLE_OUTPUTS,
        SOURCE_OWNER_UNVERIFIED, REFLECTION_FAILURE, PACKAGE_UNAVAILABLE,
        SECURITY_FAILURE, RUNTIME_FAILURE
    }
    private static final class OwnerUnavailable extends Exception {
        final MetadataFailure failure;
        OwnerUnavailable(MetadataFailure failure) { this.failure = failure; }
    }
    private static final long PREPARATION_MAX_AGE_MS = 500;
    private static final long HOVER_FOCUS_RECHECK_MS = 650;
    private static final long HOVER_EVIDENCE_MAX_AGE_MS = 3000;
    /** How often the kept-open popup re-reads focus while another app window has it. */
    private static final long FOCUS_GRACE_RECHECK_MS = 1000;
    private final PopupFocusGrace focusGrace = new PopupFocusGrace();
    private record LiveObservation(NativePopupSession.Snapshot snapshot,
            LiveDisplayFocus.Observation focus, NativePopupTask.Observation task,
            NativePopupSession.OverlayFocus overlay) {}
    private final Context context;
    private final BooleanSupplier permitted;
    private final boolean traceInputs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService metadata = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "ToolkitPopupMetadata");
        thread.setDaemon(true);
        return thread;
    });
    private final DisplayManager displays;
    private WindowManager windows;
    private WindowManager shieldWindows;
    private View shield;
    private NativePopupOutsideInput outsideInput;
    private volatile NativePopupSession session;
    private NativePopupTaskScene taskScene;
    private NativePopupSurface surface;
    private volatile NativePopupInputTrace diagnosticTrace;
    private int diagnosticOpenings;
    private Runnable dismissed;
    private Runnable focusRecheck;
    private Runnable hoverFocusRecheck;
    private int generation;
    private int retainedOverlayFocus = -1;
    private boolean destroyed, listening, gainedFocus;
    /** The last open was refused because another popup already had the native popup layer. Main thread. */
    private boolean lastOpenHostBusy;

    NativePopupHost(Context context, BooleanSupplier permitted) {
        this(context, permitted, false);
    }

    NativePopupHost(Context context, BooleanSupplier permitted, boolean traceInputs) {
        this.context = context;
        this.permitted = permitted;
        this.traceInputs = traceInputs;
        displays = context.getSystemService(DisplayManager.class);
    }

    private void requireMain() {
        if (Looper.myLooper() != main.getLooper())
            throw new IllegalStateException("Popup ownership requires main thread");
    }

    private static void refuse(OpenRefusal reason, Consumer<Boolean> completion) {
        Log.w("INAIRNativePopup", "Open refused: " + reason.name());
        completion.accept(false);
    }

    /** Whether the last refused open found another popup on the native popup layer. Main thread. */
    boolean lastOpenFoundHostBusy() {
        return lastOpenHostBusy;
    }

    /** Metadata work is off the input/UI thread. False never attaches an app-plane fallback. */
    void open(int sourceDisplay, NativePopupSurface.Content content, boolean interactive,
            Runnable onDismissed, Consumer<Boolean> completion) {
        requireMain();
        lastOpenHostBusy = false;
        // Observed INAIR input interference despite NOT_TOUCHABLE/NOT_FOCUSABLE.
        // This route is modal-only; passive feedback must not create a native WM window.
        // Refuse before metadata/session work and leave any existing modal unchanged.
        if (!interactive) {
            refuse(OpenRefusal.NON_INTERACTIVE, completion);
            return;
        }
        if (android.os.Build.VERSION.SDK_INT < 30) { refuse(OpenRefusal.SDK_UNSUPPORTED, completion); return; }
        if (destroyed) { refuse(OpenRefusal.DESTROYED, completion); return; }
        if (!permitted.getAsBoolean()) { refuse(OpenRefusal.NOT_PERMITTED, completion); return; }
        if (surface != null) { refuse(OpenRefusal.SURFACE_PRESENT, completion); return; }
        if (displays == null) { refuse(OpenRefusal.NO_DISPLAY_MANAGER, completion); return; }
        if (content == null) { refuse(OpenRefusal.NO_CONTENT, completion); return; }
        if (!helperUid()) { refuse(OpenRefusal.HELPER_UID, completion); return; }
        final int expected = ++generation;
        metadata.execute(() -> {
            NativePopupSession.Snapshot prepared = null;
            NativePopupTask.Observation preparedTask = null;
            NativePopupTaskScene preparedScene = null;
            long preparedAt = 0;
            OpenRefusal workerRefusal = OpenRefusal.SNAPSHOT_UNAVAILABLE;
            try {
                NativePopupSession.Snapshot observed = acquisitionSnapshot(sourceDisplay, false);
                // Diagnostic-only baseline, off-main and before the existing vacancy/age
                // window. Its absence never changes acquisition or grants retention.
                if (observed != null && observed.source() != null) preparedScene = captureTaskScene();
                if (observed != null) {
                    // A missing host was already a refusal; keep it fail-closed while
                    // distinguishing it from a busy or unreadable host inventory.
                    if (observed.host() == null) {
                        workerRefusal = OpenRefusal.SNAPSHOT_UNAVAILABLE;
                    } else {
                        int occupied = nativeWindowCount(observed.host().id(), 1500);
                        if (occupied == 0) {
                            prepared = new NativePopupSession.Snapshot(observed.host(), observed.output(),
                                    observed.source(), observed.focused(), observed.awake(),
                                    observed.unlocked(), true);
                            preparedAt = SystemClock.uptimeMillis();
                            preparedTask = NativePopupTaskReader.read(sourceDisplay);
                        } else workerRefusal = occupied < 0 ? OpenRefusal.HOST_INVENTORY_UNKNOWN
                                : OpenRefusal.HOST_OCCUPIED;
                    }
                }
            } catch (Exception failure) {
                if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
                workerRefusal = failure instanceof InterruptedException
                        ? OpenRefusal.WORKER_INTERRUPTED : OpenRefusal.WORKER_EXCEPTION;
            }
            final NativePopupSession.Snapshot ready = prepared;
            final NativePopupTask.Observation readyTask = preparedTask;
            final NativePopupTaskScene readyScene = preparedScene;
            final long observedAt = preparedAt;
            final OpenRefusal unavailable = workerRefusal;
            main.post(() -> {
                if (expected != generation || destroyed) {
                    refuse(OpenRefusal.REQUEST_SUPERSEDED, completion);
                    return;
                }
                NativePopupSession.Snapshot current = acquisitionSnapshot(sourceDisplay, true);
                boolean stillPermitted = permitted.getAsBoolean();
                boolean surfaceAbsent = surface == null;
                boolean valid = stillPermitted && surfaceAbsent
                        && NativePopupSession.canOpen(ready)
                        && SystemClock.uptimeMillis() - observedAt <= PREPARATION_MAX_AGE_MS;
                NativePopupSession candidate = valid ? new NativePopupSession(ready,
                        readyTask == null ? null : readyTask.identity()) : null;
                if (candidate == null) {
                    if (!stillPermitted) refuse(OpenRefusal.NOT_PERMITTED, completion);
                    else if (!surfaceAbsent) refuse(OpenRefusal.SURFACE_PRESENT, completion);
                    else if (ready == null) {
                        lastOpenHostBusy = unavailable == OpenRefusal.HOST_OCCUPIED;
                        refuse(unavailable, completion);
                    }
                    else if (!NativePopupSession.canOpen(ready)) {
                        Log.w("INAIRNativePopup", "Open refused: SNAPSHOT_"
                                + NativePopupSession.openingFailure(ready).name());
                        completion.accept(false);
                    } else refuse(OpenRefusal.PREPARATION_STALE, completion);
                    return;
                }
                NativePopupSession.StopReason currentReason = acquisitionReason(candidate, current);
                if (currentReason != NativePopupSession.StopReason.NONE) {
                    Log.w("INAIRNativePopup", "Open refused: CURRENT_" + currentReason.name());
                    completion.accept(false);
                    return;
                }
                Log.i("INAIRNativePopup", "Popup original task capture: "
                        + (readyTask == null ? "NOT_READ" : readyTask.status()));
                attach(candidate, content, interactive, onDismissed, completion, readyScene);
            });
        });
    }

    @androidx.annotation.RequiresApi(30)
    private void attach(NativePopupSession candidate, NativePopupSurface.Content content,
            boolean interactive, Runnable onDismissed, Consumer<Boolean> completion,
            NativePopupTaskScene diagnosticScene) {
        OpenRefusal attachRefusal = OpenRefusal.ATTACH_EXCEPTION;
        try {
            // The worker result is not a permanent vacancy grant. Recheck directly
            // before attachment, with a strict short limit; unknown means refusal.
            int occupied = nativeWindowCount(candidate.hostDisplay(), 200);
            if (occupied != 0) {
                attachRefusal = occupied < 0 ? OpenRefusal.ATTACH_INVENTORY_UNKNOWN
                        : OpenRefusal.ATTACH_HOST_OCCUPIED;
                throw new IllegalStateException("Native popup layer occupied or unavailable");
            }
            if (!acquisitionCurrent(candidate, acquisitionSnapshot(candidate.sourceDisplay(), false))) {
                attachRefusal = OpenRefusal.ATTACH_CURRENT_CHANGED;
                throw new IllegalStateException("Popup source changed before attachment");
            }
            Display host = displays.getDisplay(candidate.hostDisplay());
            if (host == null) {
                attachRefusal = OpenRefusal.ATTACH_HOST_MISSING;
                throw new IllegalStateException("Popup display disappeared");
            }
            // This exact native host can be OFF until INAIR's normal WM integration
            // shows it. Do not relax PodWindowHost's general live-display guards.
            Context wc = context.createDisplayContext(host)
                    .createWindowContext(WindowManager.LayoutParams.TYPE_SYSTEM_DIALOG, null);
            windows = wc.getSystemService(WindowManager.class);
            if (windows == null) {
                attachRefusal = OpenRefusal.ATTACH_WINDOW_MANAGER_MISSING;
                throw new IllegalStateException("Popup WM unavailable");
            }
            session = candidate;
            taskScene = diagnosticScene;
            dismissed = onDismissed;
            gainedFocus = false;
            retainedOverlayFocus = -1;
            final int attachment = generation;
            NativePopupOutsideInput input = new NativePopupOutsideInput(main, content,
                    () -> session == candidate && generation == attachment, this::validateAction,
                    android.view.ViewConfiguration.get(wc).getScaledTouchSlop());
            outsideInput = input;
            if (interactive) {
                Display source = displays.getDisplay(candidate.sourceDisplay());
                if (source == null) {
                    attachRefusal = OpenRefusal.ATTACH_SOURCE_MISSING;
                    throw new IllegalStateException("Source disappeared");
                }
                AttachedShield attached = attachShield(source, candidate, attachment, input);
                shieldWindows = attached.manager();
                shield = attached.view();
            }
            NativePopupSurface.Content modal = new NativePopupSurface.Content() {
                public void draw(android.graphics.Canvas canvas, int width, int height) {
                    content.draw(canvas, width, height);
                }
                public boolean pointer(android.view.MotionEvent event) {
                    NativePopupSurface live = surface;
                    if (live == null) return true;
                    boolean outside = !content.containsPointer(event.getX(), event.getY(),
                            live.getWidth(), live.getHeight());
                    return input.pointer(event, outside, 0) || content.pointer(event);
                }
                public void cancelContact() { input.cancel(); content.cancelContact(); }
                public boolean handlesBack() { return content.handlesBack(); }
                public void back() { content.back(); }
            };
            NativePopupSurface.Content guarded = guardContent(modal,
                    () -> session == candidate && generation == attachment, this::validateAction);
            NativePopupSurface owned = new NativePopupSurface(wc, guarded, () -> {
                if (generation == attachment)
                    close(NativePopupSession.StopReason.SURFACE_UNAVAILABLE, CloseTrigger.SURFACE);
            });
            surface = owned;
            owned.getViewTreeObserver().addOnWindowFocusChangeListener(focused -> {
                if (surface != owned || session != candidate || generation != attachment) return;
                Log.i("INAIRNativePopup", "Popup local window focus: " + (focused ? "GAINED" : "LOST"));
                if (focused) gainedFocus = true;
                else if (gainedFocus) recheckAfterFocusLoss(owned, candidate, attachment);
            });
            int flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
            if (!interactive) flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(candidate.width(),
                    candidate.height(), WindowManager.LayoutParams.TYPE_SYSTEM_DIALOG,
                    flags, PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.START;
            params.setTitle("INAIR OS Centered Popup");
            displays.registerDisplayListener(listener, main);
            listening = true;
            if (BuildConfig.DIAGNOSTICS && traceInputs && diagnosticOpenings < 2) {
                diagnosticOpenings++;
                try {
                    NativePopupInputTrace trace = new NativePopupInputTrace(true,
                            SystemClock.uptimeMillis(), diagnosticOpenings,
                            candidate.sourceDisplay(), candidate.hostDisplay());
                    diagnosticTrace = trace;
                    surface.traceInput(trace);
                } catch (RuntimeException ignored) {
                    diagnosticTrace = null;
                }
            }
            windows.addView(surface, params);
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            if (attachRefusal == OpenRefusal.ATTACH_EXCEPTION) {
                if (failure instanceof SecurityException) attachRefusal = OpenRefusal.ATTACH_PERMISSION;
                else if (failure instanceof WindowManager.BadTokenException)
                    attachRefusal = OpenRefusal.ATTACH_BAD_TOKEN;
            }
            Log.w("INAIRNativePopup", "Open refused: " + attachRefusal.name());
            lastOpenHostBusy = attachRefusal == OpenRefusal.ATTACH_HOST_OCCUPIED;
            // Never report initialization as a user-dismiss or a successful popup.
            dismissed = null;
            close(NativePopupSession.StopReason.ATTACH_FAILED, CloseTrigger.ATTACH);
            completion.accept(false);
            return;
        }
        // Do not misinterpret a caller callback exception as a second result.
        completion.accept(true);
    }

    private static boolean helperUid() {
        int uid = Process.myUid();
        return uid == 0 || uid == 2000 || uid == 1000;
    }

    private void observeShieldPointer(android.view.MotionEvent event,
            NativePopupSession candidate, int attachment) {
        NativePopupSurface owned = surface;
        if (owned != null && session == candidate && generation == attachment && !destroyed)
            owned.observeDiagnosticPointer(event, NativePopupLocalEvidence.Origin.SOURCE_SHIELD);
    }

    private record AttachedShield(WindowManager manager, View view) {}
    private record Successor(NativePopupSession.Binding binding, AttachedShield guard) {}
    private record Transfer(NativePopupSession owner, java.util.List<Successor> successors, boolean homeOnly) {}
    private volatile Transfer transfer;
    private boolean closeAccepted;
    private long closeSequence;
    private volatile long awaitingCloseResult;
    private final Runnable recheckTransfer = () -> { if (transfer != null) checkTransfer(); };
    private final Runnable expireTransfer = () -> {
        if (awaitingCloseResult != 0 || transfer != null)
            close(NativePopupSession.StopReason.CLOSE_TRANSFER_TIMEOUT, CloseTrigger.OWNER);
    };

    @androidx.annotation.RequiresApi(30)
    private AttachedShield attachShield(Display source, NativePopupSession candidate, int attachment,
            NativePopupOutsideInput input) {
        Context sc = context.createDisplayContext(source)
                .createWindowContext(WindowManager.LayoutParams.TYPE_SYSTEM_DIALOG, null);
        WindowManager manager = sc.getSystemService(WindowManager.class);
        if (manager == null) {
            throw new IllegalStateException("Source WM unavailable");
        }
        View view = new View(sc) {
            @Override public boolean onTouchEvent(android.view.MotionEvent event) {
                if (shield != this || transfer != null) return true;
                observeShieldPointer(event, candidate, attachment);
                input.pointer(event, true, 1); return true;
            }
            @Override public boolean onGenericMotionEvent(android.view.MotionEvent event) {
                if (shield != this || transfer != null) return true;
                observeShieldPointer(event, candidate, attachment);
                input.pointer(event, true, 1); return true;
            }
            @Override public boolean onHoverEvent(android.view.MotionEvent event) {
                if (shield != this || transfer != null) return true;
                observeShieldPointer(event, candidate, attachment);
                input.pointer(event, true, 1); return true;
            }
        };
        view.setBackgroundColor(0x01000000);
        WindowManager.LayoutParams guard = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_SYSTEM_DIALOG,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        guard.setTitle("INAIR OS Centered Popup Shield");
        manager.addView(view, guard);
        return new AttachedShield(manager, view);
    }

    static NativePopupSurface.Content guardContent(NativePopupSurface.Content content,
            BooleanSupplier owned, BooleanSupplier actionAllowed) {
        return new NativePopupSurface.Content() {
            @Override public void draw(android.graphics.Canvas canvas, int width, int height) {
                content.draw(canvas, width, height);
            }
            @Override public boolean pointer(android.view.MotionEvent event) {
                int action = event.getActionMasked();
                boolean contact = action == android.view.MotionEvent.ACTION_DOWN
                        || action == android.view.MotionEvent.ACTION_UP
                        || action == android.view.MotionEvent.ACTION_BUTTON_PRESS
                        || action == android.view.MotionEvent.ACTION_BUTTON_RELEASE;
                if (!owned.getAsBoolean() || contact && !actionAllowed.getAsBoolean()) return true;
                return content.pointer(event);
            }
            @Override public void cancelContact() { content.cancelContact(); }
            @Override public boolean handlesBack() { return content.handlesBack(); }
            @Override public void back() {
                if (owned.getAsBoolean() && actionAllowed.getAsBoolean() && content.handlesBack()) content.back();
            }
        };
    }

    private NativePopupSession.StopReason acquisitionReason(NativePopupSession candidate,
            NativePopupSession.Snapshot snapshot) {
        NativePopupTask.Observation task = candidate.hasTaskIdentity() && snapshot != null
                ? NativePopupTaskReader.read(candidate.sourceDisplay()) : null;
        return candidate.stopReason(snapshot, task, null);
    }

    private boolean acquisitionCurrent(NativePopupSession candidate, NativePopupSession.Snapshot snapshot) {
        return acquisitionReason(candidate, snapshot) == NativePopupSession.StopReason.NONE;
    }

    private NativePopupTaskScene captureTaskScene() {
        try {
            java.util.Set<Integer> tracked = new java.util.HashSet<>();
            for (Display display : displays.getDisplays()) {
                String name = display.getName();
                if (NativeDisplayMetadata.type(display) != 5
                        || !(InairDisplaySurface.isApp(name) || InairDisplaySurface.isLauncher(name))
                        || !vendorOwned(display)) continue;
                tracked.add(display.getDisplayId());
                if (tracked.size() > 16) return null;
            }
            return NativePopupTaskSceneReader.read(tracked);
        } catch (Exception unavailable) { return null; }
    }

    /** Acquisition still requires unique verified host/output before we attach anything. */
    private NativePopupSession.Snapshot acquisitionSnapshot(int sourceId, boolean empty) {
        MetadataStage stage = MetadataStage.READERS;
        try {
            if (displays == null) return metadataUnavailable(stage, MetadataFailure.NO_MANAGER);
            NativeDisplayMetadata.prepare();
            stage = MetadataStage.INVENTORY;
            NativePopupSession.Surface host = null, output = null;
            for (Display d : displays.getDisplays()) {
                stage = MetadataStage.INVENTORY;
                int type = NativeDisplayMetadata.type(d);
                if (type == 5 && InairDisplaySurface.canonicalName(d.getName())
                        .equals("virtual_display_system_window")) {
                    stage = MetadataStage.HOST;
                    if (host != null) return metadataUnavailable(stage, MetadataFailure.MULTIPLE_HOSTS);
                    if (!vendorOwned(d)) return metadataUnavailable(stage, MetadataFailure.HOST_OWNER_UNVERIFIED);
                    host = description(d, type);
                }
                if ((type == 2 || type == 3) && d.getState() == Display.STATE_ON) {
                    stage = MetadataStage.OUTPUT;
                    if (output != null) return metadataUnavailable(stage, MetadataFailure.MULTIPLE_OUTPUTS);
                    output = description(d, type);
                }
            }
            stage = MetadataStage.SOURCE;
            Display source = displays.getDisplay(sourceId);
            if (source != null && !vendorOwned(source))
                return metadataUnavailable(stage, MetadataFailure.SOURCE_OWNER_UNVERIFIED);
            NativePopupSession.Surface from = source == null ? null
                    : description(source, NativeDisplayMetadata.type(source));
            stage = MetadataStage.POWER;
            PowerManager power = context.getSystemService(PowerManager.class);
            boolean awake = power != null && power.isInteractive();
            stage = MetadataStage.LOCK;
            KeyguardManager lock = context.getSystemService(KeyguardManager.class);
            boolean unlocked = lock != null && !lock.isKeyguardLocked();
            stage = MetadataStage.FOCUS;
            return new NativePopupSession.Snapshot(host, output, from, LiveDisplayFocus.read(),
                    awake, unlocked, empty);
        } catch (ReflectiveOperationException unavailable) {
            return metadataUnavailable(stage, MetadataFailure.REFLECTION_FAILURE);
        } catch (android.content.pm.PackageManager.NameNotFoundException unavailable) {
            return metadataUnavailable(stage, MetadataFailure.PACKAGE_UNAVAILABLE);
        } catch (SecurityException unavailable) {
            return metadataUnavailable(stage, MetadataFailure.SECURITY_FAILURE);
        } catch (RuntimeException unavailable) {
            return metadataUnavailable(stage, MetadataFailure.RUNTIME_FAILURE);
        }
    }

    private LiveObservation liveObservation(NativePopupSession current) {
        MetadataStage[] stage = {MetadataStage.READERS};
        try {
            if (displays == null) {
                metadataUnavailable(stage[0], MetadataFailure.NO_MANAGER);
                return null;
            }
            NativeDisplayMetadata.prepare();
            NativePopupSession.LiveSurfaces live = current.readPinned(id -> {
                stage[0] = id == current.hostDisplay() ? MetadataStage.HOST
                        : id == current.outputDisplay() ? MetadataStage.OUTPUT : MetadataStage.SOURCE;
                Display d = displays.getDisplay(id);
                if (d == null) return null; // Existing session classifies the missing original surface.
                if (id != current.outputDisplay() && !vendorOwned(d))
                    throw new OwnerUnavailable(id == current.hostDisplay()
                            ? MetadataFailure.HOST_OWNER_UNVERIFIED : MetadataFailure.SOURCE_OWNER_UNVERIFIED);
                return description(d, NativeDisplayMetadata.type(d));
            });
            if (live == null) return null; // A closed lease cannot revive or re-read another host.
            stage[0] = MetadataStage.POWER;
            PowerManager power = context.getSystemService(PowerManager.class);
            boolean awake = power != null && power.isInteractive();
            stage[0] = MetadataStage.LOCK;
            KeyguardManager lock = context.getSystemService(KeyguardManager.class);
            boolean unlocked = lock != null && !lock.isKeyguardLocked();
            stage[0] = MetadataStage.FOCUS;
            LiveDisplayFocus.Observation focus = LiveDisplayFocus.observe();
            NativePopupTask.Observation task = current.hasTaskIdentity()
                    ? NativePopupTaskReader.read(current.sourceDisplay()) : null;
            NativePopupSession.OverlayFocus overlay = null;
            if (focus.status() == LiveDisplayFocus.ReadStatus.READ
                    && NativePopupDiagnostics.relation(current, focus.display())
                            == NativePopupDiagnostics.FocusRelation.OTHER) {
                overlay = readOverlay(focus.display());
            }
            return new LiveObservation(new NativePopupSession.Snapshot(live.host(), live.output(),
                    live.source(), focus.display(), awake, unlocked, false), focus, task, overlay);
        } catch (Exception unavailable) {
            MetadataFailure failure = unavailable instanceof OwnerUnavailable owner ? owner.failure
                    : unavailable instanceof ReflectiveOperationException ? MetadataFailure.REFLECTION_FAILURE
                    : unavailable instanceof android.content.pm.PackageManager.NameNotFoundException
                            ? MetadataFailure.PACKAGE_UNAVAILABLE
                    : unavailable instanceof SecurityException ? MetadataFailure.SECURITY_FAILURE
                    : MetadataFailure.RUNTIME_FAILURE;
            metadataUnavailable(stage[0], failure);
            return null;
        }
    }

    private static NativePopupSession.Snapshot metadataUnavailable(MetadataStage stage,
            MetadataFailure failure) {
        Log.w("INAIRNativePopup", "Metadata unavailable: " + stage + " / " + failure);
        return null;
    }

    private static NativePopupSession.Surface description(Display d, int type) {
        Point size = new Point();
        d.getRealSize(size);
        return new NativePopupSession.Surface(d.getDisplayId(), d.getName(), type,
                size.x, size.y, d.getState());
    }

    private boolean vendorOwned(Display d) throws ReflectiveOperationException,
            android.content.pm.PackageManager.NameNotFoundException {
        String expected = "com.duoping.launcher";
        return expected.equals(NativeDisplayMetadata.ownerPackage(d))
                && NativeDisplayMetadata.ownerUid(d) == context.getPackageManager()
                        .getApplicationInfo(expected, 0).uid;
    }

    static int countWindows(String records, int hostDisplay) {
        return NativePopupWindowInventory.count(records, hostDisplay);
    }

    private static int nativeWindowCount(int hostDisplay, int timeoutMs) throws Exception {
        // Numeric window/display records only. Never read titles, text, Intents or keys.
        java.lang.Process process = new ProcessBuilder("/system/bin/sh", "-c",
                "dumpsys -t 1 window windows | grep mDisplayId=")
                .redirectErrorStream(true).start();
        try {
            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS) || process.exitValue() != 0)
                return -1;
            try (java.io.InputStream stream = process.getInputStream()) {
                return NativePopupWindowInventory.readCount(stream, hostDisplay);
            }
        } finally { process.destroy(); }
    }

    private final DisplayManager.DisplayListener listener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { checkCurrent(CloseTrigger.DISPLAY); }
        @Override public void onDisplayRemoved(int id) { checkCurrent(CloseTrigger.DISPLAY); }
        @Override public void onDisplayChanged(int id) { checkCurrent(CloseTrigger.DISPLAY); }
    };

    private void recheckAfterFocusLoss(NativePopupSurface owned,
            NativePopupSession candidate, int attachment) {
        // INAIR can return local window focus to the retained source during tracking.
        // A lost focus notification alone does not prove the source was replaced.
        // Cancel our contact immediately; a later UP must not execute an old press.
        if (focusRecheck != null) return;
        owned.cancelOwnedContact();
        if (surface != owned || session != candidate || generation != attachment || destroyed) return;
        focusRecheck = () -> {
            focusRecheck = null;
            if (surface != owned || session != candidate || generation != attachment || destroyed) return;
            checkCurrent(CloseTrigger.FOCUS);
            if (surface == owned)
                Log.i("INAIRNativePopup", "Focus loss retained verified source/host");
        };
        // One coalesced recheck, not an idle poll, focus force or foreign-focus grace.
        main.post(focusRecheck);
    }

    /** Call from the owner's existing health check too; no extra idle timer. */
    void checkCurrent() {
        checkCurrent(CloseTrigger.HEALTH);
    }

    private void checkCurrent(CloseTrigger trigger) {
        requireMain();
        NativePopupSession current = session;
        if (current == null) return;
        if (transfer != null) {
            checkTransfer();
            return;
        }
        boolean allowed = permitted.getAsBoolean();
        LiveObservation observed = allowed ? liveObservation(current) : null;
        NativePopupSession.StopReason reason = !allowed
                ? NativePopupSession.StopReason.PERMISSION_LOST
                : current.stopReason(observed == null ? null : observed.snapshot(),
                        observed == null ? null : observed.task(), observed == null ? null : observed.overlay());
        if (reason == NativePopupSession.StopReason.NONE) clearHoverFocusRecheck();
        if (reason == NativePopupSession.StopReason.FOCUS_CHANGED
                && deferTransientHoverFocus(current, observed, trigger)) return;
        if (reason == NativePopupSession.StopReason.FOCUS_CHANGED)
            logRejectedFocus(current, observed, trigger);
        if (reason == NativePopupSession.StopReason.SOURCE_TASK_CHANGED
                || reason == NativePopupSession.StopReason.SOURCE_TASK_UNAVAILABLE)
            Log.i("INAIRNativePopup", "Popup source task rejected: " + reason + " / "
                    + (observed == null || observed.task() == null ? "NOT_READ" : observed.task().status()));
        int handoffFocus = reason == NativePopupSession.StopReason.NONE && observed != null
                && observed.overlay() != null ? observed.focus().display() : -1;
        if (handoffFocus >= 0 && handoffFocus != retainedOverlayFocus)
            Log.i("INAIRNativePopup", NativePopupSession.isNavigationBar(observed.overlay().surface().name())
                    ? "Popup retained verified navigation-bar handoff with original task"
                    : "Popup retained verified Home handoff with original task");
        retainedOverlayFocus = handoffFocus;
        if (reason != NativePopupSession.StopReason.NONE) close(reason, trigger);
    }

    private boolean deferTransientHoverFocus(NativePopupSession current, LiveObservation observed,
            CloseTrigger trigger) {
        // Only the periodic check and this grace's own recheck may wait. Input, local focus loss, display changes,
        // task changes and all other invalidations keep their existing fail-closed path.
        long now = SystemClock.uptimeMillis();
        boolean starting = !focusGrace.active();
        if (starting ? trigger != CloseTrigger.HEALTH
                : trigger != CloseTrigger.HEALTH && trigger != CloseTrigger.HOVER_RECHECK) return false;
        if (!current.hasTaskIdentity() || observed == null
                || observed.focus() == null || observed.focus().status() != LiveDisplayFocus.ReadStatus.READ
                || NativePopupDiagnostics.relation(current, observed.focus().display())
                        != NativePopupDiagnostics.FocusRelation.OTHER
                || surface == null
                || starting && !surface.recentFocusedHover(now, HOVER_EVIDENCE_MAX_AGE_MS)) return false;
        try {
            Display other = displays.getDisplay(observed.focus().display());
            if (other == null || NativeDisplayMetadata.type(other) != 5
                    || !InairDisplaySurface.isApp(other.getName()) || !vendorOwned(other)) return false;
        } catch (Exception unavailable) { return false; }
        // An app window that has focus only because the cursor drifted off the card keeps the popup open
        // (PopupFocusGrace): until the Pod screen is touched there, or for at most PopupFocusGrace.GRACE_MS.
        if (!focusGrace.keep(now)) {
            Log.i("INAIRNativePopup", focusGrace.touched()
                    ? "Popup grace ended: Pod touched while another app had focus"
                    : "Popup grace ended: another app kept focus for " + PopupFocusGrace.GRACE_MS + " ms");
            return false;
        }
        if (hoverFocusRecheck == null) {
            int attachment = generation;
            hoverFocusRecheck = () -> {
                hoverFocusRecheck = null;
                if (session == current && generation == attachment && !destroyed)
                    checkCurrent(CloseTrigger.HOVER_RECHECK);
            };
            if (!main.postDelayed(hoverFocusRecheck, starting ? HOVER_FOCUS_RECHECK_MS : FOCUS_GRACE_RECHECK_MS)) {
                hoverFocusRecheck = null;
                focusGrace.reset();
                return false;
            }
            if (starting) Log.i("INAIRNativePopup",
                    "Popup kept open: cursor off the card, another app has focus (no click yet)");
        }
        return true;
    }

    private void clearHoverFocusRecheck() {
        if (hoverFocusRecheck != null) main.removeCallbacks(hoverFocusRecheck);
        hoverFocusRecheck = null;
        focusGrace.reset();
    }

    /**
     * The helper reports each new Pod-screen touch. While the popup is kept open with another app focused, a
     * touch is a click on that app, so the grace ends and the popup closes at once (its normal focus rejection).
     */
    void notePodTouch() {
        if (Looper.myLooper() != main.getLooper()) { main.post(this::notePodTouch); return; }
        if (destroyed || session == null || !focusGrace.active()) return;
        focusGrace.touch();
        if (hoverFocusRecheck != null) main.removeCallbacks(hoverFocusRecheck);
        hoverFocusRecheck = null;
        checkCurrent(CloseTrigger.HOVER_RECHECK);
    }

    boolean validateAction() {
        requireMain();
        if (shield == null || transfer != null) return false;
        checkCurrent(CloseTrigger.INPUT);
        return isOpen();
    }

    private void logRejectedFocus(NativePopupSession current, LiveObservation observed,
            CloseTrigger trigger) {
        LiveDisplayFocus.Observation focus = observed == null ? null : observed.focus();
        NativePopupDiagnostics.FocusRelation relation = NativePopupDiagnostics.relation(
                current, focus == null ? -1 : focus.display());
        NativePopupDiagnostics.FocusSurface kind = NativePopupDiagnostics.FocusSurface.NOT_QUERIED;
        NativePopupDiagnostics.DisplayKind typeKind = NativePopupDiagnostics.DisplayKind.UNKNOWN;
        NativePopupTask.Observation focusedTask = null;
        // Only once on rejection, never during idle checks. This read cannot retarget
        // or retain the popup; the original stop decision is already fixed above.
        if (relation == NativePopupDiagnostics.FocusRelation.OTHER) {
            try {
                Display other = displays.getDisplay(focus.display());
                if (other == null) kind = NativePopupDiagnostics.FocusSurface.MISSING;
                else {
                    int type = NativeDisplayMetadata.type(other);
                    boolean owned = vendorOwned(other);
                    typeKind = NativePopupDiagnostics.displayKind(type);
                    kind = NativePopupDiagnostics.surface(type,other.getName(),owned);
                    if (owned && type == 5 && (InairDisplaySurface.isApp(other.getName())
                            || InairDisplaySurface.isLauncher(other.getName())))
                        focusedTask = NativePopupTaskReader.read(focus.display());
                }
            } catch (Exception unavailable) {
                kind = NativePopupDiagnostics.FocusSurface.UNAVAILABLE;
            }
        }
        Log.i("INAIRNativePopup", "Popup focus rejected: relation=" + relation
                + " read=" + (focus == null ? LiveDisplayFocus.ReadStatus.NOT_READ : focus.status())
                + " surface=" + kind + " via=" + trigger);
        NativePopupTaskScene.Relation relationToBaseline = taskScene == null
                ? NativePopupTaskScene.Relation.UNAVAILABLE
                : taskScene.compare(focus == null ? -1 : focus.display(),focusedTask);
        Log.i("INAIRNativePopup", "Popup focus evidence: type=" + typeKind
                + " originalTaskCaptured=" + current.hasTaskIdentity()
                + " focusedTask=" + (focusedTask == null ? "NOT_READ" : focusedTask.status())
                + " taskSincePreparation=" + relationToBaseline);
    }

    int actionDisplay(int focused) {
        // A target hint, NOT permission to execute an action. Keep it immutable
        // across verified overlay handoffs; validateAction rechecks focus/task/surfaces before
        // a pointer/button action. Never run Binder task queries per hover/move.
        NativePopupSession current = session;
        if (current == null || awaitingCloseResult != 0 || transfer != null || !permitted.getAsBoolean()) return -1;
        return current.isClosed() ? -1 : current.hasTaskIdentity()
                ? current.sourceDisplay() : current.actionDisplay(focused);
    }

    int[] displayInfo() {
        // Panel capability polling also reads this immutable lease off main.
        NativePopupSession current = session;
        return current == null || current.isClosed() ? null
                : new int[]{current.hostDisplay(), current.width(), current.height()};
    }

    boolean isOpen() { return displayInfo() != null; }

    /** Numeric diagnostics only. Calls may originate on helper Binder threads. */
    void traceCursorRequest(boolean requested, int transition, boolean sent, boolean accepted,
            boolean showAccepted, boolean hideAccepted, int manualChoice) {
        if (!BuildConfig.DIAGNOSTICS) return;
        NativePopupSession owner = session;
        NativePopupInputTrace trace = diagnosticTrace;
        if (owner == null || trace == null || owner.isClosed() || session != owner) return;
        try {
            String line = trace.cursor(SystemClock.uptimeMillis(), requested, transition,
                    sent, accepted, showAccepted, hideAccepted, manualChoice);
            if (line != null && session == owner && diagnosticTrace == trace && !owner.isClosed())
                Log.i("INAIRPopupInput", line);
        } catch (RuntimeException ignored) {
            // Diagnostics cannot alter cursor requests or popup ownership.
        }
    }

    NativePopupSurface surface() { requireMain(); return surface; }

    @androidx.annotation.RequiresApi(30)
    private Transfer prepareTransfer(NativePopupSession owner) {
        if (displays == null || outsideInput == null || !permitted.getAsBoolean()) return null;
        java.util.List<Successor> guarded = new java.util.ArrayList<>();
        boolean complete = false;
        try {
            // The panel can omit a background slot. Capture actual vendor displays and root tokens
            // while the original task is still present. Later callbacks may only select from this set.
            Display home = null;
            java.util.Set<Integer> slots = new java.util.HashSet<>();
            for (Display d : displays.getDisplays()) {
                if (d.getDisplayId() == owner.sourceDisplay()) continue;
                int slot = InairDisplaySurface.appSlot(d.getName());
                if (slot == 0 && !InairDisplaySurface.isLauncher(d.getName())) continue;
                if (NativeDisplayMetadata.type(d) != 5 || !vendorOwned(d)) continue;
                if (slot == 0) {
                    if (home != null) return null;
                    home = d;
                    continue;
                }
                var task = NativePopupTaskReader.read(d.getDisplayId());
                if (task.status() == NativePopupTask.ReadStatus.NO_ROOT) continue;
                if (!slots.add(slot)) return null;
                if (!guardSuccessor(owner, d, task, guarded)) return null;
            }
            if (guarded.isEmpty() && (home == null || !guardSuccessor(owner, home,
                    NativePopupTaskReader.read(home.getDisplayId()), guarded))) return null;
            complete = true;
            return new Transfer(owner, java.util.List.copyOf(guarded), false);
        } catch (ReflectiveOperationException | android.content.pm.PackageManager.NameNotFoundException
                | RuntimeException unavailable) {
            return null;
        } finally {
            if (!complete) for (Successor successor : guarded) removeGuard(successor.guard());
        }
    }

    @androidx.annotation.RequiresApi(30)
    private Transfer prepareCloseTransfer(NativePopupSession owner) {
        Transfer full = prepareTransfer(owner);
        if (full != null || displays == null || outsideInput == null || !permitted.getAsBoolean()) return full;
        // An inconclusive app inventory must never nominate an app. Pre-arm the unique vendor
        // Home surface instead. Only direct focus on its verified stock task may activate it.
        try {
            Display home = null;
            for (Display display : displays.getDisplays()) {
                if (!InairDisplaySurface.isLauncher(display.getName())) continue;
                if (home != null || NativeDisplayMetadata.type(display) != 5 || !vendorOwned(display))
                    return homeUnavailable(HomeRefusal.INVENTORY);
                home = display;
            }
            if (home == null) return homeUnavailable(HomeRefusal.INVENTORY);
            var snapshot = acquisitionSnapshot(home.getDisplayId(), false);
            if (snapshot == null) return homeUnavailable(HomeRefusal.SURFACES);
            var observed = NativePopupTaskReader.read(home.getDisplayId());
            if (observed.status() != NativePopupTask.ReadStatus.NO_ROOT
                    && observed.status() != NativePopupTask.ReadStatus.INVALID_TASK
                    && !stockHome(observed)) return homeUnavailable(HomeRefusal.TASK);
            var binding = new NativePopupSession.Binding(snapshot.source(), observed.identity());
            if (!owner.guardSurfacesCurrent(snapshot, binding)) return homeUnavailable(HomeRefusal.SURFACES);
            AttachedShield guard = attachShield(home, owner, generation, outsideInput);
            return new Transfer(owner, java.util.List.of(new Successor(binding, guard)), true);
        } catch (ReflectiveOperationException | android.content.pm.PackageManager.NameNotFoundException
                | RuntimeException unavailable) {
            return homeUnavailable(HomeRefusal.PLATFORM);
        }
    }

    private enum HomeRefusal { INVENTORY, SURFACES, TASK, PLATFORM }

    private static Transfer homeUnavailable(HomeRefusal reason) {
        Log.i("INAIRNativePopup", "Home close handoff unavailable: " + reason);
        return null;
    }

    private boolean stockHome(NativePopupTask.Observation observation) {
        String pkg = observation.identity() == null ? null : observation.identity().homePackage();
        if (pkg == null) return false;
        try {
            int flags = context.getPackageManager().getApplicationInfo(pkg, 0).flags;
            return (flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (android.content.pm.PackageManager.NameNotFoundException missing) {
            return false;
        }
    }

    @androidx.annotation.RequiresApi(30)
    private boolean guardSuccessor(NativePopupSession owner, Display d, NativePopupTask.Observation task,
            java.util.List<Successor> guarded) {
        var snapshot = acquisitionSnapshot(d.getDisplayId(), false);
        if (snapshot == null || snapshot.source() == null) return false;
        var binding = new NativePopupSession.Binding(snapshot.source(), task.identity());
        if (!owner.canGuard(snapshot, binding, task)) return false;
        guarded.add(new Successor(binding, attachShield(d, owner, generation, outsideInput)));
        return true;
    }

    // When several apps survive, only the one Android actually focused may take over.
    static int successorIndex(int focused, int host, int[] candidates) {
        for (int i = 0; i < candidates.length; i++) if (candidates[i] == focused) return i;
        return focused == host && candidates.length == 1 ? 0 : -1;
    }

    private void checkTransfer() {
        Transfer pending = transfer;
        if (!permitted.getAsBoolean()) {
            close(NativePopupSession.StopReason.PERMISSION_LOST, CloseTrigger.OWNER);
            return;
        }
        NativePopupSession owner = pending.owner();
        var candidates = pending.successors();
        int[] ids = new int[candidates.size()];
        for (int i = 0; i < ids.length; i++) ids[i] = candidates.get(i).binding().source().id();
        var snapshot = acquisitionSnapshot(ids[0], false);
        if (snapshot == null) {
            close(NativePopupSession.StopReason.METADATA_UNAVAILABLE, CloseTrigger.OWNER);
            return;
        }
        int focused = snapshot.focused();
        int index = successorIndex(focused, owner.hostDisplay(), ids);
        var chosen = candidates.get(index < 0 ? 0 : index);
        if (index > 0) snapshot = acquisitionSnapshot(ids[index], false);
        var observed = NativePopupTaskReader.read(chosen.binding().source().id());
        if (!owner.guardSurfacesCurrent(snapshot, chosen.binding())) {
            close(NativePopupSession.StopReason.SOURCE_CHANGED, CloseTrigger.OWNER);
            return;
        }
        // Focus may move between the two reads. Never commit from an earlier focus sample.
        if (snapshot.focused() != focused) {
            scheduleTransferCheck();
            return;
        }
        if (index < 0 && focused != owner.sourceDisplay() && focused != owner.hostDisplay()
                && !owner.passiveOverlay(snapshot, readOverlay(focused))) {
            close(NativePopupSession.StopReason.FOCUS_CHANGED, CloseTrigger.OWNER);
            return;
        }
        NativePopupSession.Binding binding = chosen.binding();
        if (pending.homeOnly() || binding.task() == null && observed.identity() != null
                && InairDisplaySurface.isLauncher(binding.source().name())) {
            if (observed.status() == NativePopupTask.ReadStatus.INVALID_TASK
                    || observed.status() == NativePopupTask.ReadStatus.NO_ROOT) {
                scheduleTransferCheck();
                return;
            }
            if (focused != binding.source().id()) {
                scheduleTransferCheck();
                return;
            }
            binding = owner.confirmedHome(snapshot, binding, observed, stockHome(observed));
            if (binding == null) {
                close(NativePopupSession.StopReason.SOURCE_TASK_CHANGED, CloseTrigger.OWNER);
                return;
            }
        }
        if (!owner.canGuard(snapshot, binding, observed)) {
            // A promoted task may briefly have no top activity. Keep the guard inert until the
            // same token and package reappear. Positive mismatches and unreadable APIs end the handoff.
            if (closeAccepted && chosen.binding().task() != null
                    && (observed.status() == NativePopupTask.ReadStatus.NO_ROOT
                            || observed.status() == NativePopupTask.ReadStatus.INVALID_TASK)) {
                scheduleTransferCheck();
                return;
            }
            close(NativePopupSession.StopReason.SOURCE_TASK_CHANGED, CloseTrigger.OWNER);
            return;
        }
        if (index >= 0 && closeAccepted && originalTaskGone(owner)) {
            // Re-read task identity and ownership after the original-task check. In particular,
            // a late Home binding must prove continuity across two independent task observations.
            var fresh = acquisitionSnapshot(binding.source().id(), false);
            var finalTask = NativePopupTaskReader.read(binding.source().id());
            if (!permitted.getAsBoolean() || fresh == null || fresh.focused() != focused
                    || LiveDisplayFocus.read() != focused || !owner.transfer(fresh, binding, finalTask)) {
                close(NativePopupSession.StopReason.SOURCE_CHANGED, CloseTrigger.OWNER);
                return;
            }
            shieldWindows = chosen.guard().manager();
            shield = chosen.guard().view();
            transfer = null;
            for (Successor other : candidates) if (other != chosen) removeGuard(other.guard());
            retainedOverlayFocus = -1;
            taskScene = null;
            main.removeCallbacks(expireTransfer);
            main.removeCallbacks(recheckTransfer);
            clearHoverFocusRecheck();
        } else {
            scheduleTransferCheck();
        }
    }

    private void scheduleTransferCheck() {
        if (closeAccepted && !main.hasCallbacks(recheckTransfer)) main.postDelayed(recheckTransfer, 120L);
    }

    private NativePopupSession.OverlayFocus readOverlay(int id) {
        try {
            Display d = displays.getDisplay(id);
            if (d != null && NativeDisplayMetadata.type(d) == 5 && (InairDisplaySurface.isLauncher(d.getName())
                    || NativePopupSession.isNavigationBar(d.getName())))
                return new NativePopupSession.OverlayFocus(description(d, 5), vendorOwned(d));
        } catch (ReflectiveOperationException | android.content.pm.PackageManager.NameNotFoundException
                | RuntimeException unavailable) { return null; }
        return null;
    }

    private boolean originalTaskGone(NativePopupSession owner) {
        if (displays.getDisplay(owner.sourceDisplay()) == null) return true;
        var observed = NativePopupTaskReader.read(owner.sourceDisplay());
        return observed.status() == NativePopupTask.ReadStatus.NO_ROOT;
    }

    int closePriority(int display, int taskId) {
        requireMain();
        NativePopupSession owner = session;
        if (owner == null || owner.isClosed() || owner.sourceDisplay() != display) return 0;
        return owner.closingSourceTask(display, taskId) ? 2 : 1;
    }

    java.util.function.Consumer<Boolean> releaseShieldForClose(int display, int taskId) {
        requireMain();
        NativePopupSession owner = session;
        if (owner != null && (owner.isClosed() || !permitted.getAsBoolean()
                || awaitingCloseResult != 0 || transfer != null))
            throw new IllegalStateException("Popup input is unavailable");
        if (owner == null || !owner.closingSourceTask(display, taskId) || shield == null)
            return accepted -> {};
        View original = shield;
        WindowManager manager = shieldWindows;
        android.view.ViewGroup.LayoutParams layout = original.getLayoutParams();
        if (!permitted.getAsBoolean() || outsideInput != null && !validateAction())
            throw new IllegalStateException("Popup owner changed before close");
        Transfer prepared = android.os.Build.VERSION.SDK_INT >= 30
                ? prepareCloseTransfer(owner) : null;
        transfer = prepared;
        closeAccepted = false;
        final long request = ++closeSequence;
        awaitingCloseResult = request;
        try {
            if (surface != null) surface.cancelOwnedContact();
            if (outsideInput != null) outsideInput.resetForTransfer();
            manager.removeViewImmediate(original);
        } catch (RuntimeException lost) {
            close(NativePopupSession.StopReason.SURFACE_UNAVAILABLE, CloseTrigger.SURFACE);
            throw lost;
        }
        shield = null;
        main.postDelayed(expireTransfer, 1800L);
        return accepted -> {
            requireMain();
            if (session != owner || owner.isClosed() || awaitingCloseResult != request) return;
            awaitingCloseResult = 0;
            if (!permitted.getAsBoolean()) {
                close(NativePopupSession.StopReason.PERMISSION_LOST, CloseTrigger.OWNER);
                return;
            }
            if (accepted && prepared != null) {
                closeAccepted = true;
                // Firmware can keep the finished root for several seconds after promoting its neighbour.
                main.removeCallbacks(expireTransfer);
                main.postDelayed(expireTransfer, 6500L);
                checkTransfer();
                return;
            }
            if (accepted) {
                close(NativePopupSession.StopReason.CLOSE_NO_VERIFIED_SUCCESSOR, CloseTrigger.OWNER);
                return;
            }
            if (outsideInput != null && !acquisitionCurrent(owner, acquisitionSnapshot(display, false))) {
                close(NativePopupSession.StopReason.SOURCE_CHANGED, CloseTrigger.OWNER);
                return;
            }
            try {
                manager.addView(original, layout);
                shield = original;
                discardTransfer();
            } catch (RuntimeException unavailable) {
                close(NativePopupSession.StopReason.SURFACE_UNAVAILABLE, CloseTrigger.SURFACE);
            }
        };
    }

    private void discardTransfer() {
        Transfer abandoned = transfer;
        transfer = null;
        awaitingCloseResult = 0;
        main.removeCallbacks(expireTransfer);
        main.removeCallbacks(recheckTransfer);
        if (abandoned != null) for (Successor successor : abandoned.successors()) removeGuard(successor.guard());
    }

    private static void removeGuard(AttachedShield attached) {
        try { attached.manager().removeViewImmediate(attached.view()); }
        catch (RuntimeException detached) {
            Log.w("INAIRNativePopup", "Successor shield removal could not be confirmed");
        }
    }

    void close() {
        close(NativePopupDiagnostics.CloseRequest.UNSPECIFIED);
    }

    void close(NativePopupDiagnostics.CloseRequest request) {
        requireMain();
        if (session != null)
            Log.i("INAIRNativePopup", "Popup owner close request: "
                    + (request == null ? NativePopupDiagnostics.CloseRequest.UNSPECIFIED : request));
        close(NativePopupSession.StopReason.REQUESTED, CloseTrigger.OWNER);
    }

    private void close(NativePopupSession.StopReason reason, CloseTrigger trigger) {
        requireMain();
        generation++;
        discardTransfer();
        if (focusRecheck != null) main.removeCallbacks(focusRecheck);
        focusRecheck = null;
        clearHoverFocusRecheck();
        NativePopupSession oldSession = session;
        NativePopupSurface oldSurface = surface;
        if (oldSession != null && oldSurface != null)
            Log.i("INAIRNativePopup", "Popup local state at close: " + oldSurface.diagnosticState());
        Runnable oldDismissed = dismissed;
        diagnosticTrace = null;
        session = null;
        NativePopupOutsideInput oldInput = outsideInput;
        outsideInput = null;
        if (oldInput != null) oldInput.close();
        taskScene = null;
        surface = null;
        dismissed = null;
        if (oldSession != null) oldSession.close();
        if (listening) displays.unregisterDisplayListener(listener);
        listening = false;
        View oldShield = shield;
        shield = null;
        WindowManager oldWindows = windows, oldShieldWindows = shieldWindows;
        int cleanupFailures = PopupOwnedCleanup.remove(() -> {
            if (oldSurface == null) return;
            oldSurface.closeSurface();
            try { oldWindows.removeViewImmediate(oldSurface); }
            catch (IllegalArgumentException alreadyRemoved) { /* Own window only. */ }
        }, () -> {
            if (oldShield == null) return;
            try { oldShieldWindows.removeViewImmediate(oldShield); }
            catch (IllegalArgumentException alreadyRemoved) { /* Own window only. */ }
        });
        if (cleanupFailures != 0)
            Log.w("INAIRNativePopup", "Owned popup window cleanup unavailable");
        shieldWindows = null;
        windows = null;
        gainedFocus = false;
        retainedOverlayFocus = -1;
        if (oldSession != null)
            Log.i("INAIRNativePopup", "Centered popup closed: " + reason + " via " + trigger);
        // No guessed focus/cursor broadcast. Normal WM removal returns ownership.
        if (oldDismissed != null) oldDismissed.run();
    }

    void destroy() {
        requireMain();
        if (destroyed) return;
        destroyed = true;
        close(NativePopupSession.StopReason.DESTROYED, CloseTrigger.DESTROY);
        metadata.shutdownNow();
        main.removeCallbacksAndMessages(null);
    }
}
