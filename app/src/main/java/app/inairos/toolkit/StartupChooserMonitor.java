package app.inairos.toolkit;

import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** Shared, filtered renderer/startup observations. Never owns input or changes vendor settings. */
final class StartupChooserMonitor {
    private static final String TAG = "INAIRStartupFeedback";
    // Plus INAIR's pin lines for Bottom center's re-pin (PinWatch); they go to the pin listener only.
    // INAIR's Top button pin is logged only as its usage event (tag DRServiceApp); only that event is read.
    private static final String EVENTS = "Config params :|Provision OnEnable Language:|Provision:|switchDisplayMode|onLauncherShow:windeep=|ExitApplication 3D/DoF|INAIR format barrier |onWindowSetup displayId|,euler=\\(|eventName.{1,8}toggle_pin_window";
    private static final long SNAPSHOT_MAX_AGE_MS = 2_000L;
    private static final long SETTINGS_TIMEOUT_MS = 1_000L;
    private final Handler main;
    private final Runnable changed;
    private StartupChooserPolicy policy;
    private final RendererClockEpoch rendererClock;
    private InairFeedbackLayout rendererLayout;
    private final FeedbackFormatDiagnostics diagnostics = new FeedbackFormatDiagnostics();
    private java.lang.Process process;
    private boolean active = true;
    private long generation;
    // Main-thread writes; worker-side AI3D operations only read this revocation token.
    private volatile long evidenceRevision;
    private final Runnable expire = this::invalidateStartup;
    private final Object snapshotLock = new Object();
    private final ArrayList<java.lang.Process> settingsProcesses = new ArrayList<>();
    private long snapshotGeneration;
    private boolean snapshotInFlight;
    private long lastSnapshotAttemptAt = -1;
    private long lastSnapshotStartedAt = -1;
    private long snapshotAt = -1;
    private int snapshotPhase = -1, snapshot3d = -1, snapshotVendorCategory = -1;
    // INAIR's display_identify, dp_support_xr_device and support_display_3d_mode, read only while no renderer Config is
    // known (MonoDisplayEvidence).
    private int snapshotIdentify = -1, snapshotXrDevice = -1, snapshotSupport3d = -1;
    // The physical output those reads belong to and when it appeared or last changed (elapsed ms, written on the main
    // thread); -1 unknown.
    private volatile int outputDisplayId = -1;
    private volatile long outputSince = -1;
    // A 2D/3D switch request was logged and INAIR's renderer hasn't confirmed a format since (nor a new output).
    private volatile boolean switchPending;
    private volatile boolean monoDisplayLogged;
    enum AutomaticStatus { NO_OBSERVER, INACTIVE, NO_CONFIGURATION, SNAPSHOT_UNKNOWN,
        SNAPSHOT_STALE, PHASE_UNCONFIRMED, CATEGORY_UNKNOWN, CONFIGURATION_MISMATCH,
        UNSUPPORTED_STEREO_GEOMETRY, READY, ROOT_FORMAT_PENDING, ROOT_FORMAT_READY, CLOCK_RECOVERY,
        MONO_DISPLAY }
    enum OutputChange { CHANGED, REMOVED }
    enum FreshSnapshot { READY, PENDING, UNAVAILABLE }
    private enum ResetReason { EXPLICIT, READER_ENDED, READER_IO_ERROR, READER_FAILED, SERVICE_STOP }
    private AutomaticStatus automaticStatus = AutomaticStatus.NO_OBSERVER;
    private long lastStreamStartAttemptAt = -1;
    private boolean reconnectWithoutConfiguration;
    // Helper-restart handoff (see InairFeedbackLayout.Handoff). Main thread only.
    // Progress is proven, not assumed: the helper logs its own barrier record and
    // vouches only for times before a barrier its reader has actually read back.
    // Every 30 s while active: the Pod keeps only about two minutes of main log, and a new helper accepts a vouch only
    // while the logs still reach back past it (InairFeedbackLayout.HANDOFF_COVERAGE_MARGIN_MS), so an older vouch is
    // mostly lost. In standby (no cards) every 5 minutes, and a new vouch right away when it becomes active again.
    private static final long HANDOFF_HEARTBEAT_MS = 30_000L, STANDBY_HEARTBEAT_MS = 300_000L, BARRIER_RETRY_MS = 5_000L;
    private static final int BARRIER_ATTEMPTS = 3;
    private static final String BARRIER_TAG = "INAIRFormatBarrier", BARRIER_TEXT = "INAIR format barrier ";
    private static final java.util.regex.Pattern BARRIER = java.util.regex.Pattern.compile(
            "^\\s*\\d+\\.\\d+\\s+(\\d+)\\s+\\d+\\s+I\\s+" + BARRIER_TAG + "\\s*:\\s*" + BARRIER_TEXT + "(\\d{1,19})$");
    private final java.security.SecureRandom barrierRandom = new java.security.SecureRandom();
    private long barrierNonce, barrierWallMillis = -1, vouchedThroughMillis = -1;
    private int barrierAttempts;
    private long lastBarrierAttemptAt = -1;
    private boolean caughtUp;
    private static final java.util.regex.Pattern EPOCH =
            java.util.regex.Pattern.compile("^\\s*(\\d{1,12})\\.(\\d{1,6})\\s");
    private java.util.function.Consumer<long[]> handoffListener;
    // Each accepted renderer Config's stereo flag, and whether it was seen live (after this observer caught up
    // with the retained history) rather than replayed. Main thread.
    private java.util.function.BiConsumer<Boolean, Boolean> stereoListener;
    private InairFeedbackLayout.Handoff pendingHandoff;
    private long coverageStartMicros = -1;
    private long handoffGeneration;
    private final Runnable handoffHeartbeat = this::emitBarrier;

    StartupChooserMonitor(Handler main, Runnable changed) {
        this.main = main;
        this.changed = changed;
        rendererClock = new RendererClockEpoch(System.currentTimeMillis(), SystemClock.elapsedRealtime());
        long boot = rendererClock.bootEpochMillis();
        policy = new StartupChooserPolicy(boot);
        rendererLayout = new InairFeedbackLayout(boot);
    }

    private boolean chooser = true;

    /** INAIR's startup screen matters only while Toolkit runs; the format may also be read for a start or stop popup. */
    void setChooser(boolean value) {
        if (chooser == value) return;
        chooser = value;
        main.removeCallbacks(expire);
        policy.reset();
    }

    /** Standby retains only continuously observed format facts, not chooser state or queries. */
    void setActive(boolean value) {
        if (active == value) return;
        evidenceRevision++;
        active = value;
        main.removeCallbacks(expire);
        main.removeCallbacks(changed);
        cancelSnapshots();
        policy.reset();
        automaticStatus = value ? AutomaticStatus.NO_OBSERVER : AutomaticStatus.INACTIVE;
        // Back from standby: renew the vouch now rather than at the end of the standby interval.
        if (formatChanged != null) formatChanged.run();
        if (value && process != null && caughtUp && rendererLayout.hasFacts()) {
            main.removeCallbacks(handoffHeartbeat);
            main.post(handoffHeartbeat);
        }
    }

    void start() {
        checkRendererClock();
        if (process != null) return;
        long elapsed = SystemClock.elapsedRealtime();
        if (lastStreamStartAttemptAt >= 0 && elapsed >= lastStreamStartAttemptAt
                && elapsed - lastStreamStartAttemptAt < 5_000L) return;
        lastStreamStartAttemptAt = elapsed;
        evidenceRevision++;
        // A restarted observer can verify the still-running renderer again. The
        // startup policy's sealed visibility history remains independently intact.
        diagnostics.lifecycle(FeedbackFormatDiagnostics.Lifecycle.OBSERVER_START_RESET,rendererLayout.hasConfiguration());
        rendererLayout = new InairFeedbackLayout(rendererClock.bootEpochMillis());
        rendererClock.streamRestarted();
        resetHandoffObserver();
        logDiagnostics("OBSERVER_START_RESET");
        final long ticket = ++generation;
        // Current-boot, narrowly filtered history lets a later helper attachment find
        // the RUNNING renderer's configuration. PID + process-start validation is still
        // required; the startup chooser keeps its own short freshness requirement.
        // Never read prior-boot pstore, save logs or collect unrelated Unity messages.
        long history = SystemClock.elapsedRealtime();
        String since = String.format(Locale.US, "%.3f", (System.currentTimeMillis() - history) / 1000d);
        try {
            final java.lang.Process stream = new ProcessBuilder("/system/bin/logcat", "-b", "main", "-b", "system",
                    "-v", "epoch", "-T", since, "-e", EVENTS, "Unity:I",
                    "Unity-ServicesManager:I", "UnityStartParamsController:I", BARRIER_TAG + ":I", "DRServiceApp:I", "*:S")
                    .redirectErrorStream(true).start();
            process = stream;
            Thread reader = new Thread(() -> {
                boolean readFailed = false;
                try (BufferedReader input = new BufferedReader(new InputStreamReader(stream.getInputStream()))) {
                    String line;
                    while ((line = input.readLine()) != null) {
                        final String event = line;
                        main.post(() -> {
                            if (generation != ticket || process != stream) { diagnostics.staleEvent(); return; }
                            acceptEvent(event);
                        });
                    }
                } catch (IOException ignored) {
                    readFailed = true;
                    // Closing the service/privilege source closes this blocking reader.
                } finally {
                    final ResetReason ended = readFailed ? ResetReason.READER_IO_ERROR : ResetReason.READER_ENDED;
                    stream.destroy();
                    main.post(() -> {
                        if (generation != ticket || process != stream) return;
                        process = null;
                        invalidate(ended);
                        Log.w(TAG, "Startup observation ended; using normal feedback destination");
                    });
                }
            }, "ToolkitStartupEvents");
            reader.setDaemon(true);
            reader.start();
            diagnostics.lifecycle(FeedbackFormatDiagnostics.Lifecycle.OBSERVER_STARTED,false);
            logDiagnostics("OBSERVER_STARTED");
            Log.i(TAG, "Startup feedback observer active; filtered, read-only, no idle polling");
            emitBarrier();
            // Once, after the replayed history has had a moment: without a Config, INAIR's settings for the first card.
            main.removeCallbacks(settledRead);
            main.postDelayed(settledRead, MonoDisplayEvidence.SETTLE_MS + 50L);
        } catch (IOException failure) {
            invalidate(ResetReason.READER_FAILED);
            Log.w(TAG, "Startup observation unavailable; using normal feedback destination");
        }
    }

    /** Runs only on the main thread after the reader's ownership/generation check. */
    private void acceptEvent(String event) {
        // INAIR's pin lines only matter to Bottom center's re-pin (and the pinned window), never to the format
        // evidence.
        if (PinWatch.relevant(event) || PinState.relevant(event)) {
            java.util.function.Consumer<String> pins = pinListener;
            if (pins != null) pins.accept(event);
            return;
        }
        if (!checkRendererClock()) return;
        if (barrierEvent(event)) return;
        if (!rendererClock.acceptsRecord(epochMicros(event))) return;
        long now = System.currentTimeMillis();
        diagnostics.readerStatus(event);
        boolean startupChanged = active && chooser && policy.accept(event, now);
        boolean hadEvidence = rendererLayout.hasConfiguration();
        boolean rendererChanged = rendererLayout.accept(event, now);
        if (rendererChanged && rendererLayout.acceptedKind() == InairFeedbackLayout.EventKind.CONFIGURATION) {
            Boolean stereo = rendererLayout.currentStereo();
            java.util.function.BiConsumer<Boolean, Boolean> listener = stereoListener;
            if (stereo != null && listener != null) listener.accept(stereo, caughtUp);
        }
        if (rendererLayout.hasConfiguration()) reconnectWithoutConfiguration = false;
        if (diagnostics.event(event != null && event.length() <= 4096 && event.contains("Config params :"),
                rendererLayout.receipt(),rendererLayout.configProblem(),hadEvidence != rendererLayout.hasConfiguration(),
                SystemClock.elapsedRealtime())) logDiagnostics("EVENT_RECEIPT");
        boolean transition = rendererLayout.acceptedKind() == InairFeedbackLayout.EventKind.TRANSITION;
        boolean revalidate = rendererLayout.acceptedKind() == InairFeedbackLayout.EventKind.MONO_REVALIDATION;
        // A 2D/3D switch request: the saved choice can change before the renderer has (MonoDisplayEvidence), so a
        // plain monitor's 2D waits until INAIR's renderer confirms a format with a Config.
        // (An unchanged mono request that keeps a Config isn't a switch.)
        if (transition) switchPending = true;
        else if (rendererChanged && rendererLayout.hasConfiguration()) switchPending = false;
        if (rendererChanged || transition || revalidate) evidenceRevision++;
        if (transition || revalidate) policy.reset();
        if (!startupChanged && !rendererChanged && !transition && !revalidate) return;
        if (rendererChanged || transition || revalidate) reportHandoff();
        // A Config that arrives after the first barrier (no facts then) still starts the periodic vouch.
        if (rendererChanged && rendererLayout.hasFacts() && process != null && caughtUp
                && !main.hasCallbacks(handoffHeartbeat)) main.postDelayed(handoffHeartbeat, heartbeatMs());
        if (rendererChanged || transition || revalidate) Log.i(TAG, "Renderer format evidence="
                + (rendererLayout.hasConfiguration() ? "AVAILABLE" : "REVOKED")
                + " reason=" + rendererLayout.acceptedKind().name()+" receipt="+rendererLayout.receipt().name());
        // Standby never acquires settings snapshots, expires chooser candidates, or
        // dispatches the active destination callback. New format evidence is still parsed.
        if (!active) return;
        // Even unchanged mono requests cannot inherit a delayed/previous snapshot.
        cancelSnapshots();
        main.removeCallbacks(expire);
        long expiry = policy.candidateExpiryEpochMillis();
        if (expiry > 0) main.postDelayed(expire, Math.max(1L, expiry - System.currentTimeMillis() + 1L));
        // A real renderer Config can arrive from retained current-boot history
        // after the output is already connected. Prefetch its fresh settings now
        // so Shizuku's first gesture need not wait for the next snapshot query.
        if (hasCandidate() || rendererChanged && rendererLayout.hasConfiguration()) requestSnapshot();
        notifyChanged();
    }

    boolean hasCandidate() { return active && process != null && rendererClock.ready() && policy.hasCandidate(); }
    AutomaticStatus automaticStatus() { return automaticStatus; }
    long evidenceRevision() { return evidenceRevision; }
    String diagnosticSummary() {
        return "observer="+(process!=null)+" evidence="+rendererLayout.hasConfiguration()+" active="+active
                +" reconnectNoConfig="+reconnectWithoutConfiguration
                +" lastStatus="+automaticStatus+" lastResolution="+rendererLayout.resolution()+" "+diagnostics.summary();
    }
    private void logDiagnostics(String cause) {
        // Only fixed internal causes, enum reasons, booleans and bounded counts.
        Log.i(TAG,"Graphic format diagnostic; cause="+cause+" "+diagnosticSummary());
    }

    /** Invalidates epoch-based facts; only records after our new stream barrier can reopen them. */
    private boolean checkRendererClock() {
        long before = SystemClock.elapsedRealtime();
        long wall = System.currentTimeMillis();
        RendererClockEpoch.Sample sample = rendererClock.sample(wall, before, SystemClock.elapsedRealtime());
        if (sample == RendererClockEpoch.Sample.UNAVAILABLE) return false;
        if (sample == RendererClockEpoch.Sample.REBASED) {
            evidenceRevision++;
            main.removeCallbacks(expire);
            cancelSnapshots();
            policy = new StartupChooserPolicy(rendererClock.bootEpochMillis());
            rendererLayout = new InairFeedbackLayout(rendererClock.bootEpochMillis());
            reconnectWithoutConfiguration = false;
            resetHandoffObserver();
            automaticStatus = AutomaticStatus.CLOCK_RECOVERY;
            Log.i(TAG, "Renderer clock epoch changed; old evidence revoked, awaiting fresh records");
            logDiagnostics("CLOCK_REBASED");
            emitBarrier();
            notifyChanged();
        }
        return true;
    }

    /** Without the output's display ID a monitor without 3D can't be recognized (a Config is needed). */
    PhysicalFeedbackPlacement.Layout automaticLayout(int pid, long processStartElapsed,
            int width, int height, int type) {
        return automaticLayout(pid, processStartElapsed, -1, width, height, type);
    }

    PhysicalFeedbackPlacement.Layout automaticLayout(int pid, long processStartElapsed, int displayId,
            int width, int height, int type) {
        if (!active) { automaticStatus = AutomaticStatus.INACTIVE; return null; }
        if (process == null) { automaticStatus = AutomaticStatus.NO_OBSERVER; return null; }
        if (!checkRendererClock() || !rendererClock.ready()) {
            automaticStatus = AutomaticStatus.CLOCK_RECOVERY; return null;
        }
        if (!rendererLayout.hasConfiguration()) {
            // No renderer Config: a plain monitor with 3D off is still plainly 2D (INAIR's own live settings say so).
            requestSnapshot();
            boolean mono;
            synchronized (snapshotLock) {
                mono = MonoDisplayEvidence.twoD(false, displayId >= 0 && displayId == outputDisplayId, type,
                        snapshotIdentify, snapshotXrDevice, snapshotSupport3d, snapshot3d, snapshotPhase,
                        snapshotAt, SystemClock.elapsedRealtime(), outputSince, switchPending);
            }
            if (mono && !monoDisplayLogged) {  // Once per output, not per card
                monoDisplayLogged = true;
                Log.i(TAG, "Renderer format unknown; monitor without 3D, drawing 2D");
            }
            if (mono) { automaticStatus = AutomaticStatus.MONO_DISPLAY; return PhysicalFeedbackPlacement.Layout.TWO_D; }
            automaticStatus = AutomaticStatus.NO_CONFIGURATION; return null;
        }
        requestSnapshot();
        synchronized (snapshotLock) {
            long now = SystemClock.elapsedRealtime();
            if (snapshotAt < 0 || snapshotPhase < 0) {
                automaticStatus = AutomaticStatus.SNAPSHOT_UNKNOWN; return null;
            }
            if (now < snapshotAt || now - snapshotAt >= SNAPSHOT_MAX_AGE_MS) {
                automaticStatus = AutomaticStatus.SNAPSHOT_STALE; return null;
            }
            if (snapshotPhase == 0 && snapshot3d != 0) {
                automaticStatus = AutomaticStatus.PHASE_UNCONFIRMED;
                return null;
            }
            if (snapshotVendorCategory < 0) {
                automaticStatus = AutomaticStatus.CATEGORY_UNKNOWN;
                return null;
            }
            PhysicalFeedbackPlacement.Layout layout = rendererLayout.resolve(pid, processStartElapsed, now, System.currentTimeMillis(),
                    width, height, type, snapshotVendorCategory, snapshot3d);
            // All renderer/output/preference checks have passed before this specific
            // resolution is returned. The native notification host can compose its
            // own stereo output; a rich physical overlay still requires known packing.
            automaticStatus = layout != null ? AutomaticStatus.READY
                    : rendererLayout.resolution() == InairFeedbackLayout.Resolution.UNSUPPORTED_STEREO_GEOMETRY
                            ? AutomaticStatus.UNSUPPORTED_STEREO_GEOMETRY : AutomaticStatus.CONFIGURATION_MISMATCH;
            return layout;
        }
    }

    /** Root's independently read applied renderer state still needs fresh settings guards. */
    PhysicalFeedbackPlacement.Layout appliedRootLayout(RootRendererFormatProbe.Result applied,
            int pid, long started, int width, int height, int physicalType) {
        if (!checkRendererClock() || !rendererClock.ready()) return null;
        if (!active || process == null || rendererLayout.hasConfiguration() || applied == null) return null;
        requestAppliedSnapshot();
        synchronized (snapshotLock) {
            long now = SystemClock.elapsedRealtime();
            if (pid <= 0 || applied.pid() != pid || started < 0 || applied.startMillis() != started
                    || snapshotAt < 0 || now < snapshotAt || now - snapshotAt >= SNAPSHOT_MAX_AGE_MS
                    || Math.abs(snapshotAt - applied.sampledAt()) > 1_200L
                    || applied.sampledAt() > now || now - applied.sampledAt() > 1_200L
                    || snapshotPhase < 0 || snapshotVendorCategory != applied.category()
                    || snapshot3d != (applied.stereo() ? 1 : 0)
                    || snapshotPhase == 0 && snapshot3d != 0) return null;
            // This format reader was physically verified only for category 2 HDMI/XR,
            // not wireless displays or arbitrary vendor output shapes.
            if (physicalType != 2 || applied.physicalType() != 2 || applied.category() != 2
                    || applied.width() != width || applied.height() != height) return null;
            if (!applied.stereo()) return PhysicalFeedbackPlacement.Layout.TWO_D;
            if (width == 1920 && height == 1080) return PhysicalFeedbackPlacement.Layout.HALF_SBS;
            if (width == 3840 && height == 1080) return PhysicalFeedbackPlacement.Layout.FULL_SBS;
            if (width == 3840 && height == 2160) return PhysicalFeedbackPlacement.Layout.HALF_SBS;
            return null;
        }
    }

    /**
     * INAIR's settings read now (at most 2 s old) still say what this older root reading said: for keeping a card
     * that reading placed, never for placing a new one (that needs {@link #appliedRootLayout}).
     */
    boolean rootSettingsAgree(RootRendererFormatProbe.Result applied) {
        if (!checkRendererClock() || !rendererClock.ready()) return false;
        if (!active || process == null || rendererLayout.hasConfiguration() || applied == null) return false;
        requestAppliedSnapshot();
        synchronized (snapshotLock) {
            long now = SystemClock.elapsedRealtime();
            return snapshotAt >= 0 && now >= snapshotAt && now - snapshotAt < SNAPSHOT_MAX_AGE_MS
                    && snapshotPhase >= 0 && snapshotVendorCategory == applied.category()
                    && snapshot3d == (applied.stereo() ? 1 : 0) && !(snapshotPhase == 0 && snapshot3d != 0);
        }
    }

    void prefetchAfterOutputConnect() { prefetchAfterOutputConnect(-1); }

    /** Reconnect prefetch benefits both Shizuku and Root only when a real Config exists. */
    void prefetchAfterOutputConnect(int displayId) { prefetchAfterOutputConnect(displayId, -1); }

    void prefetchAfterOutputConnect(int displayId, int type) {
        shortcutOutputType = type;
        reconnectWithoutConfiguration = !rendererLayout.hasConfiguration();
        if (displayId != outputDisplayId) switchPending = false;  // A new output starts from INAIR's own settings
        outputDisplayId = displayId;
        outputSince = SystemClock.elapsedRealtime();
        monoDisplayLogged = false;
        if (active && process != null && rendererLayout.hasConfiguration()) requestSnapshot(true);
        // Without a Config, read INAIR's settings once the output has settled, so the first card can use them.
        main.removeCallbacks(settledRead);
        if (active && process != null && !rendererLayout.hasConfiguration())
            main.postDelayed(settledRead, MonoDisplayEvidence.SETTLE_MS + 50L);
    }

    private final Runnable settledRead = () -> {
        if (active && process != null && !rendererLayout.hasConfiguration()) requestSnapshot(true);
    };

    /** Root's live read is independent of Config; this snapshot grants no format itself. */
    void requestAppliedSnapshot() { requestSnapshot(false, true); }

    boolean eligible(int unityPid, int width, int height) {
        return checkRendererClock() && rendererClock.ready() && monoPhaseConfirmed()
                && policy.eligible(System.currentTimeMillis(), unityPid, 0, width, height);
    }

    /** A cached read is positive evidence only for this exact candidate and for two seconds. */
    boolean monoPhaseConfirmed() {
        if (!checkRendererClock() || !rendererClock.ready()) return false;
        if (!hasCandidate()) return false;
        synchronized (snapshotLock) {
            long now = SystemClock.elapsedRealtime();
            return snapshotPhase == 0 && snapshot3d == 0 && snapshotAt >= 0
                    && now >= snapshotAt && now - snapshotAt < SNAPSHOT_MAX_AGE_MS;
        }
    }

    /** Called on positive entry and user-driven destination checks; never schedules a retry. */
    void requestSnapshot() {
        requestSnapshot(false);
    }

    /** Visible held feedback renews from read-start time, not slow completion time. */
    void requestHeldFeedbackSnapshot() {
        if(!active||process==null||!rendererLayout.hasConfiguration())return;
        synchronized(snapshotLock) {
            if(!GestureNoticePolicy.renewHeldSnapshot(SystemClock.elapsedRealtime(),lastSnapshotStartedAt,
                    snapshotInFlight,SNAPSHOT_MAX_AGE_MS))return;
        }
        // Called only by visible-held feedback or its user-driven replacement.
        // Snapshot completion itself never calls this, so it cannot form a read loop.
        requestSnapshot(true);
    }

    /** Main-thread, operation-scoped fresh read; no retry of a failed new snapshot. */
    FreshSnapshot freshSnapshot(long notBefore) {
        if (!checkRendererClock()) return FreshSnapshot.UNAVAILABLE;
        if (!rendererClock.ready()) {
            // A new operation can re-arm an exhausted batch. No idle restart loop.
            long now = SystemClock.elapsedRealtime();
            if (active && process != null && barrierAttempts >= BARRIER_ATTEMPTS
                    && !main.hasCallbacks(handoffHeartbeat) && lastBarrierAttemptAt >= 0
                    && now >= lastBarrierAttemptAt && now - lastBarrierAttemptAt >= BARRIER_RETRY_MS) {
                barrierAttempts = 0;
                emitBarrier();
            }
            return FreshSnapshot.UNAVAILABLE;
        }
        if (!active || process == null || !rendererLayout.hasConfiguration()) return FreshSnapshot.UNAVAILABLE;
        synchronized (snapshotLock) {
            long now = SystemClock.elapsedRealtime();
            if (snapshotAt >= notBefore && now >= snapshotAt && now - snapshotAt < SNAPSHOT_MAX_AGE_MS)
                return FreshSnapshot.READY;
            if (snapshotInFlight) return FreshSnapshot.PENDING;
            if (lastSnapshotStartedAt >= notBefore) return FreshSnapshot.UNAVAILABLE;
        }
        requestSnapshot(true);
        return FreshSnapshot.PENDING;
    }

    long snapshotSampledAt() { synchronized (snapshotLock) { return snapshotAt; } }

    private void requestSnapshot(boolean forceFresh) {
        requestSnapshot(forceFresh, false);
    }

    private void requestSnapshot(boolean forceFresh, boolean applied) {
        if (!checkRendererClock() || !rendererClock.ready()) return;
        if (!active) return;
        // Without a renderer Config the read also asks whether the connected monitor can show 3D at all.
        final boolean readDisplay3d = process != null && !rendererLayout.hasConfiguration();
        if (!hasCandidate() && !rendererLayout.hasConfiguration() && !applied && !readDisplay3d) return;
        // Without a Config the category is read too (Root's applied-format check uses it from the same read).
        final boolean verifyRendererCategory = rendererLayout.hasConfiguration() || applied || readDisplay3d;
        final long ticket, streamTicket = generation;
        synchronized (snapshotLock) {
            long now = SystemClock.elapsedRealtime();
            if (snapshotInFlight || !forceFresh && lastSnapshotAttemptAt >= 0 && now >= lastSnapshotAttemptAt
                    && now - lastSnapshotAttemptAt < SNAPSHOT_MAX_AGE_MS / 2) return;
            snapshotInFlight = true;
            diagnostics.snapshotStarted();
            lastSnapshotAttemptAt = now;
            lastSnapshotStartedAt = now;
            ticket = snapshotGeneration;
        }
        Thread worker = new Thread(() -> {
            // Count all query latency against freshness; main-thread backlog cannot renew it.
            long sampledAt = SystemClock.elapsedRealtime();
            int phase = readGlobalInt("dp_preferred_3d_guidance_phase", ticket);
            int mode3d = readGlobalInt("dp_preferred_3d_mode", ticket);
            String identifyValue = verifyRendererCategory ? readGlobalSetting("display_identify", ticket) : null;
            int category = verifyRendererCategory ? InairFeedbackLayout.vendorCategorySetting(identifyValue) : -1;
            // Publish one coherent monitor sample. A partial refresh used to erase the monitor fields
            // and briefly turn a measured 2D route into a fallback during an active drawing.
            final int identify = readDisplay3d ? MonoDisplayEvidence.exact(identifyValue) : -1;
            final boolean checkMonitor = readDisplay3d && identify == MonoDisplayEvidence.OTHER_DISPLAY
                    && mode3d == 0 && phase >= 0;
            final int support3d = checkMonitor ? readGlobalInt("support_display_3d_mode", ticket) : -1;
            final int xrDevice = checkMonitor ? readGlobalInt("dp_support_xr_device", ticket) : -1;
            main.post(() -> {
                synchronized (snapshotLock) {
                    if (ticket != snapshotGeneration || streamTicket != generation || !snapshotInFlight
                            || !hasCandidate() && !rendererLayout.hasConfiguration() && !applied && !readDisplay3d) {
                        if(diagnostics.snapshotFinished(FeedbackFormatDiagnostics.Snapshot.STALE_COMPLETION,
                                SystemClock.elapsedRealtime()))logDiagnostics("SNAPSHOT_RESULT");
                        return;
                    }
                    snapshotInFlight = false;
                    // Throttle from completion too: this notification's refresh must not turn
                    // a slow/failed query into an endless request -> refresh -> request loop.
                    lastSnapshotAttemptAt = SystemClock.elapsedRealtime();
                    snapshotPhase = phase;
                    snapshot3d = mode3d;
                    snapshotVendorCategory = category;
                    snapshotIdentify = identify;
                    snapshotXrDevice = xrDevice;
                    snapshotSupport3d = support3d;
                    snapshotAt = phase >= 0 && (mode3d == 0 || mode3d == 1) ? sampledAt : -1;
                    FeedbackFormatDiagnostics.Snapshot result = phase < 0 ? FeedbackFormatDiagnostics.Snapshot.PHASE_UNAVAILABLE
                            : mode3d != 0 && mode3d != 1 ? FeedbackFormatDiagnostics.Snapshot.MODE_UNAVAILABLE
                            : verifyRendererCategory && category < 0 ? FeedbackFormatDiagnostics.Snapshot.CATEGORY_UNAVAILABLE
                            : FeedbackFormatDiagnostics.Snapshot.FIELDS_AVAILABLE;
                    if(diagnostics.snapshotFinished(result,SystemClock.elapsedRealtime()))logDiagnostics("SNAPSHOT_RESULT");
                }
                if (phase > 0 || mode3d > 0) invalidateStartup();
                else notifyChanged(); // Unknown retains candidate, but cannot authorize output.
            });
        }, "ToolkitStartupSettings");
        worker.setDaemon(true);
        worker.start();
    }

    private int readGlobalInt(String key, long ticket) {
        String value = readGlobalSetting(key, ticket);
        if (value == null || !value.matches("[0-9]+")) return -1;
        try { return Integer.parseInt(value); }
        catch (NumberFormatException invalid) { return -1; }
    }

    /** Null is a failed read; the literal "null" is a successful absent-setting read. */
    private String readGlobalSetting(String key, long ticket) {
        java.lang.Process query = null;
        try {
            synchronized (snapshotLock) {
                if (ticket != snapshotGeneration || !snapshotInFlight) return null;
            }
            // The privileged helper's system Context can fail Settings provider UID/package
            // validation. These exact read-only shell commands use its real shell/root UID.
            query = new ProcessBuilder("/system/bin/settings", "get", "global", key)
                    .redirectErrorStream(true).start();
            synchronized (snapshotLock) {
                // stop()/new Config may race the actual process creation; publish only while
                // still owned, otherwise finally immediately terminates the unregistered child.
                if (ticket != snapshotGeneration || !snapshotInFlight) return null;
                settingsProcesses.add(query);
            }
            if (!query.waitFor(SETTINGS_TIMEOUT_MS, TimeUnit.MILLISECONDS) || query.exitValue() != 0)
                return null;
            // Read only after bounded process completion, and only bytes already available.
            // This cannot block on a descendant unexpectedly keeping the stdout pipe open.
            try (InputStream input = query.getInputStream()) {
                int available = input.available();
                if (available <= 0 || available > 64) return null;
                byte[] bytes = new byte[available];
                int offset = 0;
                while (offset < bytes.length) {
                    int count = input.read(bytes, offset, bytes.length - offset);
                    if (count <= 0) return null;
                    offset += count;
                }
                return new String(bytes, StandardCharsets.UTF_8).trim();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } catch (IOException | RuntimeException unavailable) {
            return null;
        } finally {
            if (query != null) {
                synchronized (snapshotLock) { settingsProcesses.remove(query); }
                terminateSettingsProcess(query);
            }
        }
    }

    private void cancelSnapshots() {
        diagnostics.snapshotsCancelled();
        ArrayList<java.lang.Process> owned;
        synchronized (snapshotLock) {
            ++snapshotGeneration;
            snapshotInFlight = false;
            snapshotAt = -1;
            snapshotPhase = snapshot3d = snapshotVendorCategory = -1;
            snapshotIdentify = snapshotXrDevice = snapshotSupport3d = -1;
            owned = new ArrayList<>(settingsProcesses);
            settingsProcesses.clear();
        }
        for (java.lang.Process query : owned) terminateSettingsProcess(query);
    }

    private static void terminateSettingsProcess(java.lang.Process query) {
        try {
            query.destroy();
            if (query.isAlive()) query.destroyForcibly();
        } catch (RuntimeException ignored) { }
    }

    void invalidate() { invalidate(ResetReason.EXPLICIT); }

    private void invalidate(ResetReason reason) {
        evidenceRevision++;
        diagnostics.lifecycle(switch(reason){
            case EXPLICIT -> FeedbackFormatDiagnostics.Lifecycle.EXPLICIT_RESET;
            case READER_ENDED -> FeedbackFormatDiagnostics.Lifecycle.READER_EOF;
            case READER_IO_ERROR -> FeedbackFormatDiagnostics.Lifecycle.READER_IO_ERROR;
            case READER_FAILED -> FeedbackFormatDiagnostics.Lifecycle.START_FAILED;
            case SERVICE_STOP -> FeedbackFormatDiagnostics.Lifecycle.SERVICE_STOP;
        },rendererLayout.hasConfiguration());
        main.removeCallbacks(expire);
        cancelSnapshots();
        policy.reset();
        rendererLayout.reset();
        reconnectWithoutConfiguration = false;
        reportHandoff();
        Log.i(TAG, "Renderer format evidence reset; reason=" + reason.name());
        logDiagnostics("CACHE_RESET");
        notifyChanged();
    }

    /**
     * Losing an output revokes its drawing lease, not facts about a still-running
     * renderer. Keep those facts in memory only; PID/start/clock, current geometry,
     * physical transport, fresh category/mode/phase and output ownership must ALL
     * be revalidated before reuse. No old output IDs or snapshots are authorized.
     * Explicit format transitions and reader/service loss still seal old replay.
     */
    void invalidateOutput(OutputChange reason) {
        if (reason == null) throw new IllegalArgumentException("Output change required");
        evidenceRevision++;
        outputSince = SystemClock.elapsedRealtime();  // A new output settles before INAIR's settings describe it
        if (reason == OutputChange.REMOVED) outputDisplayId = -1;
        monoDisplayLogged = false;
        diagnostics.lifecycle(reason==OutputChange.CHANGED?FeedbackFormatDiagnostics.Lifecycle.OUTPUT_CHANGED
                :FeedbackFormatDiagnostics.Lifecycle.OUTPUT_REMOVED,rendererLayout.hasConfiguration());
        main.removeCallbacks(expire);
        cancelSnapshots();
        policy.reset();
        Log.i(TAG, "Feedback output invalidated; reason=" + reason.name()
                + " rendererEvidence=" + rendererLayout.hasConfiguration());
        logDiagnostics("OUTPUT_INVALIDATED");
        notifyChanged();
    }

    /** App/Home changes can dismiss the startup chooser without losing renderer mode. */
    void invalidateStartup() {
        main.removeCallbacks(expire);
        policy.reset();
        notifyChanged();
    }

    private Runnable formatChanged;
    void onShortcutFormat(Runnable changed) { formatChanged = changed; }
    private void notifyChanged() {
        if (formatChanged != null) formatChanged.run();
        main.removeCallbacks(changed);
        if (!active) return;
        main.post(changed);
    }

    void stop() {
        setActive(false);
        ++generation;
        lastStreamStartAttemptAt = -1;
        automaticStatus = AutomaticStatus.NO_OBSERVER;
        java.lang.Process previous = process;
        process = null;
        main.removeCallbacks(settledRead);
        resetHandoffObserver();
        if (previous != null) previous.destroy();
        invalidate(ResetReason.SERVICE_STOP);
    }

    /** Main thread. Receives what this observer can vouch for (never withdrawn: a later
     *  switch is itself in the logs, so an older vouch stays true and is re-checked). */
    /** A renderer Config takes priority. Reuse the existing verified plain-monitor exception. */
    private int shortcutOutputType = -1;
    Boolean shortcutStereo() {
        if (!active || !caughtUp || process == null || switchPending) return null;
        if (rendererLayout.hasConfiguration()) return rendererLayout.currentStereo();
        synchronized (snapshotLock) {
            if (MonoDisplayEvidence.twoD(false, outputDisplayId >= 0, shortcutOutputType,
                    snapshotIdentify, snapshotXrDevice, snapshotSupport3d, snapshot3d, snapshotPhase,
                    snapshotAt, SystemClock.elapsedRealtime(), outputSince, switchPending)) return Boolean.FALSE;
        }
        return null;
    }
    Boolean observedStereo() { return rendererLayout.currentStereo(); }

    /** Main thread. See {@link #stereoListener}. Returns the current Config's stereo flag (null: none yet). */
    Boolean setStereoListener(java.util.function.BiConsumer<Boolean, Boolean> listener) {
        stereoListener = listener;
        return rendererLayout.currentStereo();
    }

    /** INAIR's pin lines (PinWatch.relevant), on the main thread. */
    private java.util.function.Consumer<String> pinListener;

    void setPinListener(java.util.function.Consumer<String> listener) { pinListener = listener; }

    void setHandoffListener(java.util.function.Consumer<long[]> listener) {
        handoffListener = listener;
        reportHandoff();
    }

    /** Main thread. A previous helper's format, offered once to the current observer. */
    void offerHandoff(long[] values) {
        if (!checkRendererClock() || !rendererClock.allowsHandoffImport()) return;
        InairFeedbackLayout.Handoff seed = InairFeedbackLayout.Handoff.fromArray(values);
        if (seed == null) return;
        pendingHandoff = seed;
        tryHandoff();
    }

    private void resetHandoffObserver() {
        handoffGeneration++;
        main.removeCallbacks(handoffHeartbeat);
        pendingHandoff = null;
        coverageStartMicros = -1;
        barrierWallMillis = -1;
        vouchedThroughMillis = -1;
        barrierAttempts = 0;
        lastBarrierAttemptAt = -1;
        caughtUp = false;
    }

    private long heartbeatMs() { return active ? HANDOFF_HEARTBEAT_MS : STANDBY_HEARTBEAT_MS; }

    private void emitBarrier() {
        main.removeCallbacks(handoffHeartbeat);
        if (process == null) return;
        lastBarrierAttemptAt = SystemClock.elapsedRealtime();
        // A rebase emits its own new barrier; do not emit a second one on this stack.
        long revision = evidenceRevision;
        if (!checkRendererClock()) {
            // A descheduled sampler must not consume the only recovery wakeup.
            // Count uncertain samples too, preserving the bounded retry budget.
            if (++barrierAttempts < BARRIER_ATTEMPTS)
                main.postDelayed(handoffHeartbeat, BARRIER_RETRY_MS);
            return;
        }
        if (revision != evidenceRevision) return;
        if (!caughtUp && barrierAttempts >= BARRIER_ATTEMPTS) return; // Reader never echoes: no handoff.
        barrierAttempts++;
        barrierNonce = barrierRandom.nextLong() & Long.MAX_VALUE;
        barrierWallMillis = System.currentTimeMillis();
        Log.i(BARRIER_TAG, BARRIER_TEXT + barrierNonce);
        main.postDelayed(handoffHeartbeat, caughtUp ? heartbeatMs() : BARRIER_RETRY_MS);
    }

    /** True for any barrier-tagged record; only this helper's current one counts. */
    private boolean barrierEvent(String event) {
        if (event == null || !event.contains(BARRIER_TAG)) return false;
        java.util.regex.Matcher match = BARRIER.matcher(event);
        if (barrierWallMillis < 0 || !match.matches()) return true;
        try {
            if (Integer.parseInt(match.group(1)) != android.os.Process.myPid()
                    || Long.parseLong(match.group(2)) != barrierNonce) return true;
        } catch (NumberFormatException invalid) { return true; }
        long atMicros = epochMicros(event);
        if (atMicros < 0 || Math.abs(atMicros / 1000 - barrierWallMillis) > 1000
                || !rendererClock.barrierProcessed(atMicros)) return true;
        // Everything logged before the barrier has now been read and processed in order.
        vouchedThroughMillis = barrierWallMillis;
        barrierWallMillis = -1;
        boolean first = !caughtUp;
        caughtUp = true;
        barrierAttempts = 0;
        main.removeCallbacks(handoffHeartbeat);
        if (rendererLayout.hasFacts()) main.postDelayed(handoffHeartbeat, heartbeatMs());
        if (first) { measureCoverage(); notifyChanged(); }
        reportHandoff();
        return true;
    }

    /** After catch-up: if the oldest retained record is STILL before a moment, every later
     *  record existed throughout, so the stream (which reads oldest first) has seen it. */
    private void measureCoverage() {
        final long ticket = generation;
        final long clockTicket = handoffGeneration;
        final java.lang.Process stream = process;
        Thread worker = new Thread(() -> {
            long coverage = oldestRetainedMicros();
            main.post(() -> {
                if (generation != ticket || clockTicket != handoffGeneration || process != stream) return;
                coverageStartMicros = coverage;
                tryHandoff();
            });
        }, "ToolkitFormatCoverage");
        worker.setDaemon(true);
        worker.start();
    }

    private void tryHandoff() {
        if (!checkRendererClock() || !rendererClock.ready() || !rendererClock.allowsHandoffImport()) return;
        InairFeedbackLayout.Handoff seed = pendingHandoff;
        if (seed == null || process == null || !caughtUp || coverageStartMicros < 0) return;
        pendingHandoff = null;
        long now = System.currentTimeMillis();
        InairFeedbackLayout.HandoffResult result = rendererLayout.acceptHandoff(seed, coverageStartMicros, now);
        Log.i(TAG, "Renderer format handoff " + result.name() + " logsReachBackS="
                + (now - coverageStartMicros / 1000) / 1000 + " vouchedAgoS="
                + (now - seed.validThroughMicros() / 1000) / 1000);
        if (result != InairFeedbackLayout.HandoffResult.ACCEPTED) return;
        evidenceRevision++;
        Log.i(TAG, "Renderer format evidence=AVAILABLE reason=HANDOFF");
        logDiagnostics("HANDOFF");
        main.removeCallbacks(handoffHeartbeat);
        main.postDelayed(handoffHeartbeat, heartbeatMs());
        reportHandoff();
        if (!active) return;
        cancelSnapshots();
        requestSnapshot();
        notifyChanged();
    }

    private void reportHandoff() {
        if (!checkRendererClock() || !rendererClock.ready()) return;
        if (process == null || !caughtUp || vouchedThroughMillis < 0 || !rendererLayout.hasFacts()) return;
        InairFeedbackLayout.Handoff value = rendererLayout.handoff(vouchedThroughMillis);
        if (value == null) {
            // A request is still being correlated: vouch again after a fresh barrier.
            main.removeCallbacks(handoffHeartbeat);
            main.postDelayed(handoffHeartbeat, BARRIER_RETRY_MS);
            return;
        }
        java.util.function.Consumer<long[]> listener = handoffListener;
        if (listener != null) listener.accept(value.toArray());
    }

    /** Newest of the oldest retained main/system records, in epoch microseconds; -1 if unknown. */
    private static long oldestRetainedMicros() {
        long newest = -1;
        for (String buffer : new String[] {"main", "system"}) {
            long oldest = oldestRetainedMicros(buffer);
            if (oldest < 0) return -1;
            newest = Math.max(newest, oldest);
        }
        return newest;
    }

    private static long oldestRetainedMicros(String buffer) {
        java.lang.Process query = null;
        try {
            query = new ProcessBuilder("/system/bin/logcat", "-b", buffer, "-d", "-m", "1", "-v", "epoch")
                    .redirectErrorStream(true).start();
            long found = -1;
            try (BufferedReader input = new BufferedReader(new InputStreamReader(
                    query.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                for (int i = 0; i < 4 && found < 0 && (line = input.readLine()) != null; i++)
                    found = epochMicros(line);
            }
            if (!query.waitFor(2, TimeUnit.SECONDS)) return -1;
            return found;
        } catch (IOException | RuntimeException failure) {
            return -1;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return -1;
        } finally {
            if (query != null && query.isAlive()) query.destroyForcibly();
        }
    }

    static long epochMicros(String line) {
        if (line == null || line.length() > 4096) return -1;
        java.util.regex.Matcher match = EPOCH.matcher(line);
        if (!match.find()) return -1;
        try {
            String fraction = match.group(2);
            long micros = Long.parseLong(fraction);
            for (int i = fraction.length(); i < 6; i++) micros *= 10;
            return Math.addExact(Math.multiplyExact(Long.parseLong(match.group(1)), 1_000_000L), micros);
        } catch (ArithmeticException | NumberFormatException invalid) { return -1; }
    }
}
