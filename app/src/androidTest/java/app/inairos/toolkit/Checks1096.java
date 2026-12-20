package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 1096: glasses and monitor cards in 2D on a plain monitor when no renderer Config is known (identified by INAIR's own
 * live settings; a real Config still decides), and the format vouch renewed every 30 s (5 minutes in standby) with a
 * 10 s coverage margin. The actual monitor with a synthetic stream and synthetic settings values (the test app can't
 * read INAIR's).
 */
final class Checks1096 {
    private static final int OUTPUT = 7;
    private static int checks;

    private static void require(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        checks++;
    }

    /** For exact 1095: no 2D without a Config, even on a plain monitor. */
    static String previous(Instrumentation test) {
        Throwable[] failed = {null};
        PhysicalFeedbackPlacement.Layout[] layout = {null};
        test.runOnMainSync(() -> {
            StartupChooserMonitor monitor = new StartupChooserMonitor(new Handler(Looper.getMainLooper()), () -> { });
            try {
                set(monitor, "process", new FakeProcess(new AtomicInteger()));
                long now = SystemClock.elapsedRealtime();
                set(monitor, "lastSnapshotAttemptAt", now);
                set(monitor, "outputDisplayId", OUTPUT);
                set(monitor, "outputSince", now - 5_000L);
                plain(monitor, now);
                layout[0] = monitor.automaticLayout(42, now - 2_000L, OUTPUT, 1920, 1080, 2);
            } catch (Throwable error) { failed[0] = error; }
            finally { monitor.stop(); }
        });
        if (failed[0] != null || layout[0] != PhysicalFeedbackPlacement.Layout.TWO_D)
            throw new AssertionError("No 2D for a monitor without 3D");
        return "A plain monitor gets 2D cards";
    }

    static String run(Instrumentation test) throws Exception {
        checks = 0;
        rule();
        Throwable[] failed = {null};
        test.runOnMainSync(() -> {
            // The clock-recovery fixture too (its own suite stops earlier, at an older layout check).
            try { monitor(); handoff(); checks += RendererClockRecoveryFixture.run(); }
            catch (Throwable error) { failed[0] = error; }
        });
        if (failed[0] == null) {
            try { readFinishes(test); } catch (Throwable error) { failed[0] = error; }
        }
        if (failed[0] != null) throw new AssertionError("1096 format checks: " + failed[0], failed[0]);
        return checks + " checks: 2D cards on a plain monitor (INAIR's display ID 2, not an XR device, no 3D support, "
                + "3D off, wired output, the card's own output read a second after it appeared, held after a 2D/3D "
                + "switch request until the renderer confirms, dropped by any change, a real Config still decides, reads only while the "
                + "observer runs, the category read for Root too), the format vouch every 30 s (5 minutes in standby, "
                + "renewed on return) and a 10 s coverage margin";
    }

    private static boolean twoD(int type, int identify, int xr, int support, int mode, int phase,
            long sampled, long now, long since, boolean pending) {
        return MonoDisplayEvidence.twoD(false, true, type, identify, xr, support, mode, phase, sampled, now, since, pending);
    }

    /** The pure rule, every input on its own. */
    private static void rule() {
        long now = 200_000L, since = now - 5_000L, s = now - 100;
        require(twoD(2, 2, 0, 0, 0, 2, s, now, since, false), "Plain wired monitor, 3D off: 2D");
        require(twoD(2, 2, 0, 0, 0, 0, s, now, since, false), "Any guidance phase that was read");
        require(!MonoDisplayEvidence.twoD(true, true, 2, 2, 0, 0, 0, 2, s, now, since, false), "A real Config decides instead");
        require(!MonoDisplayEvidence.twoD(false, false, 2, 2, 0, 0, 0, 2, s, now, since, false), "Not another output");
        require(!twoD(3, 2, 0, 0, 0, 2, s, now, since, false), "Not a wireless output");
        require(!twoD(5, 2, 0, 0, 0, 2, s, now, since, false), "Not a virtual output");
        require(!twoD(2, 1, 0, 0, 0, 2, s, now, since, false), "Not INAIR's own glasses (display ID 1)");
        require(!twoD(2, 0, 0, 0, 0, 2, s, now, since, false), "Not before INAIR handled the connect (display ID 0)");
        require(!twoD(2, -1, 0, 0, 0, 2, s, now, since, false), "Not an unread or absent display ID");
        require(!twoD(2, 2, 1, 0, 0, 2, s, now, since, false), "Not XR glasses INAIR recognizes by name");
        require(!twoD(2, 2, -1, 0, 0, 2, s, now, since, false), "Not an unread XR flag");
        require(!twoD(2, 2, 0, 1, 0, 2, s, now, since, false), "Not a 3D monitor or a connected XR device");
        require(!twoD(2, 2, 0, -1, 0, 2, s, now, since, false), "Not an unread 3D support");
        require(!twoD(2, 2, 0, 0, 1, 2, s, now, since, false), "Not while 3D is chosen");
        require(!twoD(2, 2, 0, 0, -1, 2, s, now, since, false), "Not an unread 3D choice");
        require(!twoD(2, 2, 0, 0, 0, -1, s, now, since, false), "Not an unread phase");
        require(!twoD(2, 2, 0, 0, 0, 2, -1, now, since, false), "Not without a read");
        require(twoD(2, 2, 0, 0, 0, 2, now - 60_000, now, now - 120_000, false),
                "A read of this output a minute ago still counts (changes drop it instead)");
        require(!twoD(2, 2, 0, 0, 0, 2, now - 60_000, now, since, false), "Not a read from before this output");
        require(!twoD(2, 2, 0, 0, 0, 2, now + 1, now, since, false), "Not a read from the future");
        require(!twoD(2, 2, 0, 0, 0, 2, s, now, -1, false), "Not an output of unknown age");
        require(!twoD(2, 2, 0, 0, 0, 2, s, now, s - 999, false), "Not read within a second of the output appearing");
        require(twoD(2, 2, 0, 0, 0, 2, s, now, s - 1_000, false), "Read a second after it appeared");
        require(!twoD(2, 2, 0, 0, 0, 2, s, now, since, true), "Not while a 2D/3D switch waits for the renderer");
        require(MonoDisplayEvidence.exact("2") == 2 && MonoDisplayEvidence.exact(" 0 ") == 0
                && MonoDisplayEvidence.exact("null") == -1 && MonoDisplayEvidence.exact(null) == -1
                && MonoDisplayEvidence.exact("-1") == -1 && MonoDisplayEvidence.exact("2x") == -1
                && MonoDisplayEvidence.exact("1234567890") == -1, "Settings values must be plain numbers");
    }

    /** The real monitor: what it answers, when it reads, and that a Config still wins. */
    private static void monitor() throws Exception {
        Handler handler = new Handler(Looper.getMainLooper());
        AtomicInteger destroyed = new AtomicInteger();
        StartupChooserMonitor monitor = new StartupChooserMonitor(handler, () -> { });
        try {
            set(monitor, "process", new FakeProcess(destroyed));
            long now = SystemClock.elapsedRealtime();
            set(monitor, "lastSnapshotAttemptAt", now);  // No real read until asked for below
            set(monitor, "outputDisplayId", OUTPUT);
            set(monitor, "outputSince", now - 5_000L);
            plain(monitor, now);
            require(monitor.automaticLayout(42, now - 2_000L, OUTPUT, 1920, 1080, 2) == PhysicalFeedbackPlacement.Layout.TWO_D
                    && monitor.automaticStatus() == StartupChooserMonitor.AutomaticStatus.MONO_DISPLAY,
                    "No Config, a plain wired monitor with 3D off: 2D");
            require(monitor.automaticLayout(42, now - 2_000L, OUTPUT, 3840, 2160, 2) == PhysicalFeedbackPlacement.Layout.TWO_D,
                    "At 4K too");
            require(monitor.automaticLayout(42, now - 2_000L, OUTPUT + 1, 1920, 1080, 2) == null
                    && monitor.automaticStatus() == StartupChooserMonitor.AutomaticStatus.NO_CONFIGURATION,
                    "A card for another output (not yet seen by the listener) still needs a Config");
            require(monitor.automaticLayout(42, now - 2_000L, 1920, 1080, 2) == null,
                    "Without the output's display ID, a Config is needed");
            require(monitor.automaticLayout(42, now - 2_000L, OUTPUT, 1920, 1080, 3) == null
                    && monitor.automaticStatus() == StartupChooserMonitor.AutomaticStatus.NO_CONFIGURATION,
                    "Wireless outputs still need a Config");
            set(monitor, "snapshotIdentify", 1);
            require(monitor.automaticLayout(42, now - 2_000L, OUTPUT, 1920, 1080, 2) == null, "INAIR's own glasses need a Config");
            plain(monitor, now);
            set(monitor, "snapshotXrDevice", 1);
            require(monitor.automaticLayout(42, now - 2_000L, OUTPUT, 1920, 1080, 2) == null,
                    "XR glasses INAIR recognizes by name need a Config (even with 3D support read as 0)");
            plain(monitor, now);
            set(monitor, "snapshotSupport3d", 1);
            require(monitor.automaticLayout(42, now - 2_000L, OUTPUT, 1920, 1080, 2) == null, "A 3D monitor needs a Config");
            plain(monitor, now);
            set(monitor, "snapshot3d", 1);
            require(monitor.automaticLayout(42, now - 2_000L, OUTPUT, 1920, 1080, 2) == null, "Not while 3D is chosen");
            plain(monitor, now - 3_000L);
            require(monitor.automaticLayout(42, now - 2_000L, OUTPUT, 1920, 1080, 2) == PhysicalFeedbackPlacement.Layout.TWO_D,
                    "A read of this output a few seconds ago still counts");
            monitor.invalidate();
            require((Integer) get(monitor, "snapshotIdentify") == -1 && (Integer) get(monitor, "snapshotXrDevice") == -1
                    && (Integer) get(monitor, "snapshotSupport3d") == -1
                    && monitor.automaticLayout(42, now - 2_000L, OUTPUT, 1920, 1080, 2) == null, "A reset drops the read");
            set(monitor, "lastSnapshotAttemptAt", SystemClock.elapsedRealtime());
            set(monitor, "outputSince", now - 500L);
            plain(monitor, now);
            require(monitor.automaticLayout(42, now - 2_000L, OUTPUT, 1920, 1080, 2) == null, "Not right after the output changed");
            set(monitor, "outputSince", now - 5_000L);
            monitor.invalidateOutput(StartupChooserMonitor.OutputChange.CHANGED);
            require((Long) get(monitor, "outputSince") >= now && (Integer) get(monitor, "snapshotSupport3d") == -1
                    && (Integer) get(monitor, "outputDisplayId") == OUTPUT,
                    "A change of the same output restarts the settle time and drops the read");
            monitor.invalidateOutput(StartupChooserMonitor.OutputChange.REMOVED);
            require((Integer) get(monitor, "outputDisplayId") == -1, "A removed output forgets its display ID");

            // A 2D/3D switch request holds it until INAIR's renderer confirms a format (or a new output appears).
            set(monitor, "outputDisplayId", OUTPUT);
            set(monitor, "outputSince", now - 30_000L);
            event(monitor, line(System.currentTimeMillis() - 5_000L, "Unity", "switchDisplayMode is3d : False"));
            require((Boolean) get(monitor, "switchPending"), "A switch request is pending");
            now = SystemClock.elapsedRealtime();
            set(monitor, "lastSnapshotAttemptAt", now);
            plain(monitor, now);
            require(monitor.automaticLayout(42, now - 2_000L, OUTPUT, 1920, 1080, 2) == null,
                    "Not while a switch waits for the renderer (the saved choice changes first), however long");
            monitor.prefetchAfterOutputConnect(OUTPUT);
            require((Boolean) get(monitor, "switchPending"), "The same output doesn't end the wait");
            monitor.prefetchAfterOutputConnect(OUTPUT + 1);
            require(!(Boolean) get(monitor, "switchPending") && (Integer) get(monitor, "outputDisplayId") == OUTPUT + 1,
                    "A new output starts from INAIR's own settings");
            set(monitor, "switchPending", true);
            set(monitor, "outputDisplayId", OUTPUT);
            set(monitor, "outputSince", now - 30_000L);

            // A real Config decides even when the monitor reads as plain.
            plain(monitor, SystemClock.elapsedRealtime());
            Runnable heartbeat = (Runnable) get(monitor, "handoffHeartbeat");
            handler.removeCallbacks(heartbeat);
            set(monitor, "caughtUp", true);  // The first barrier came back before any Config
            event(monitor, line(System.currentTimeMillis() - 1_000L, "Unity",
                    "Config params : ScreenWidth=1920,ScreenHeight=1080,display_type=2,Is3dMode=True,"));
            InairFeedbackLayout evidence = (InairFeedbackLayout) get(monitor, "rendererLayout");
            require(evidence.hasConfiguration(), "Config accepted");
            require(!(Boolean) get(monitor, "switchPending"), "A Config from the renderer ends the switch wait");
            require(handler.hasCallbacks(heartbeat), "A Config after the first barrier starts the periodic vouch");
            require((Integer) get(monitor, "snapshotSupport3d") == -1, "A renderer record drops the read");
            now = SystemClock.elapsedRealtime();
            set(monitor, "lastSnapshotAttemptAt", now);
            plain(monitor, now);
            set(monitor, "snapshotVendorCategory", 2);
            require(monitor.automaticLayout(42, now - 2_000L, OUTPUT, 1920, 1080, 2) == null
                    && monitor.automaticStatus() == StartupChooserMonitor.AutomaticStatus.CONFIGURATION_MISMATCH,
                    "A stereo Config with 3D off disagrees; never drawn as 2D");
            set(monitor, "snapshot3d", 1);
            require(monitor.automaticLayout(42, now - 2_000L, OUTPUT, 1920, 1080, 2) == PhysicalFeedbackPlacement.Layout.HALF_SBS,
                    "The Config's own packing still draws");
        } finally { monitor.stop(); }

        // Reads: started without a Config only while the observer runs, and right after an output settles.
        StartupChooserMonitor reader = new StartupChooserMonitor(handler, () -> { });
        try {
            reader.requestSnapshot();
            require(!(Boolean) get(reader, "snapshotInFlight"), "No observer, no read");
            Runnable settled = (Runnable) get(reader, "settledRead");
            reader.prefetchAfterOutputConnect(OUTPUT);
            require(!handler.hasCallbacks(settled) && (Integer) get(reader, "outputDisplayId") == OUTPUT,
                    "No observer, no read after the output settles (the output is still recorded)");
            set(reader, "process", new FakeProcess(destroyed));
            reader.prefetchAfterOutputConnect(OUTPUT);
            require(handler.hasCallbacks(settled), "With the observer, one read after the output settles");
            handler.removeCallbacks(settled);
            reader.setActive(false);
            reader.requestSnapshot();
            require(!(Boolean) get(reader, "snapshotInFlight"), "Standby reads nothing");
            require(reader.automaticLayout(42, 0, OUTPUT, 1920, 1080, 2) == null
                    && reader.automaticStatus() == StartupChooserMonitor.AutomaticStatus.INACTIVE, "Standby draws nothing");
            reader.setActive(true);
            reader.requestSnapshot();
            require((Boolean) get(reader, "snapshotInFlight"), "Without a Config the observer asks INAIR's settings");
            reader.prefetchAfterOutputConnect(OUTPUT);
            require(handler.hasCallbacks((Runnable) get(reader, "settledRead")), "(a read is pending again)");
        } finally { reader.stop(); }
        require(!handler.hasCallbacks((Runnable) get(reader, "settledRead")), "Stopping drops a pending read");
        require(destroyed.get() >= 1, "Stopping ends the observer");
    }

    /** A real read without a Config: both parts finish (never left in flight), even when INAIR's keys are absent. */
    private static void readFinishes(Instrumentation test) throws Exception {
        StartupChooserMonitor[] monitor = {null};
        Throwable[] failed = {null};
        test.runOnMainSync(() -> {
            try {
                monitor[0] = new StartupChooserMonitor(new Handler(Looper.getMainLooper()), () -> { });
                set(monitor[0], "process", new FakeProcess(new AtomicInteger()));
                monitor[0].requestSnapshot();
                require((Boolean) get(monitor[0], "snapshotInFlight"), "A real read started");
            } catch (Throwable error) { failed[0] = error; }
        });
        if (failed[0] != null) throw new AssertionError(failed[0].toString(), failed[0]);
        boolean[] inFlight = {true};
        for (long end = SystemClock.elapsedRealtime() + 15_000L; inFlight[0] && SystemClock.elapsedRealtime() < end; ) {
            Thread.sleep(100);
            test.runOnMainSync(() -> {
                try { inFlight[0] = (Boolean) get(monitor[0], "snapshotInFlight"); } catch (Exception ignored) { }
            });
        }
        test.runOnMainSync(() -> monitor[0].stop());
        require(!inFlight[0], "The read finished (both parts)");
    }

    /** The vouch: every 30 s (5 minutes in standby); a new helper takes it when the logs reach 10 s past it. */
    private static void handoff() throws Exception {
        require((Long) constant("HANDOFF_HEARTBEAT_MS") == 30_000L, "Vouch every 30 s");
        require((Long) constant("STANDBY_HEARTBEAT_MS") == 300_000L, "Every 5 minutes in standby");
        require(InairFeedbackLayout.HANDOFF_COVERAGE_MARGIN_MS == 10_000L, "10 s coverage margin");
        StartupChooserMonitor monitor = new StartupChooserMonitor(new Handler(Looper.getMainLooper()), () -> { });
        Method heartbeat = StartupChooserMonitor.class.getDeclaredMethod("heartbeatMs");
        heartbeat.setAccessible(true);
        require((Long) heartbeat.invoke(monitor) == 30_000L, "Active: 30 s");
        monitor.setActive(false);
        require((Long) heartbeat.invoke(monitor) == 300_000L, "Standby: 5 minutes");
        monitor.stop();
        long epoch = System.currentTimeMillis(), boot = epoch - SystemClock.elapsedRealtime();
        InairFeedbackLayout.Configuration config = new InairFeedbackLayout.Configuration(
                (epoch - 120_000L) * 1000L, 42, 1920, 1080, 2, false);
        long through = (epoch - 40_000L) * 1000L;
        InairFeedbackLayout.Handoff seed = new InairFeedbackLayout.Handoff(boot, config, through);
        require(new InairFeedbackLayout(boot).acceptHandoff(seed, through - 11_000_000L, epoch)
                == InairFeedbackLayout.HandoffResult.ACCEPTED, "Logs reaching 11 s before the vouch: taken");
        require(new InairFeedbackLayout(boot).acceptHandoff(seed, through - 9_000_000L, epoch)
                == InairFeedbackLayout.HandoffResult.NOT_COVERED, "Only 9 s: refused");
        require(new InairFeedbackLayout(boot).acceptHandoff(seed, through + 1_000_000L, epoch)
                == InairFeedbackLayout.HandoffResult.NOT_COVERED, "Logs starting after it: refused");
    }

    /** A read of a plain monitor with 3D off. */
    private static void plain(StartupChooserMonitor monitor, long at) throws Exception {
        set(monitor, "snapshotPhase", 2);
        set(monitor, "snapshot3d", 0);
        set(monitor, "snapshotIdentify", 2);
        set(monitor, "snapshotXrDevice", 0);
        set(monitor, "snapshotSupport3d", 0);
        set(monitor, "snapshotAt", at);
    }

    private static String line(long at, String tag, String message) {
        return (at / 1000) + "." + String.format(java.util.Locale.ROOT, "%03d", at % 1000) + " 42 43 I " + tag + ": " + message;
    }

    private static void event(StartupChooserMonitor monitor, String line) throws Exception {
        Method method = StartupChooserMonitor.class.getDeclaredMethod("acceptEvent", String.class);
        method.setAccessible(true);
        method.invoke(monitor, line);
    }

    private static Object constant(String name) throws Exception {
        Field field = StartupChooserMonitor.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }

    private static Object get(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    /** Stands in for the logcat reader: nothing is read, only whether it was ended. */
    private static final class FakeProcess extends java.lang.Process {
        private final AtomicInteger destroyed;
        FakeProcess(AtomicInteger destroyed) { this.destroyed = destroyed; }
        @Override public java.io.OutputStream getOutputStream() { return new java.io.ByteArrayOutputStream(); }
        @Override public java.io.InputStream getInputStream() { return new java.io.ByteArrayInputStream(new byte[0]); }
        @Override public java.io.InputStream getErrorStream() { return new java.io.ByteArrayInputStream(new byte[0]); }
        @Override public int waitFor() { return 0; }
        @Override public int exitValue() { return 0; }
        @Override public void destroy() { destroyed.incrementAndGet(); }
    }
}
