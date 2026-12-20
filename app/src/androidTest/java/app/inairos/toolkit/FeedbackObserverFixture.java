package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;

/** Actual monitor, synthetic stream only: never starts logcat, settings, input or a backend. */
final class FeedbackObserverFixture {
    static void run(Instrumentation test) {
        Throwable[] failed = {null};
        test.runOnMainSync(() -> {
            Handler handler = new Handler(Looper.getMainLooper());
            AtomicInteger changed = new AtomicInteger(), destroyed = new AtomicInteger();
            Runnable callback = changed::incrementAndGet;
            StartupChooserMonitor monitor = new StartupChooserMonitor(handler, callback);
            java.lang.Process process = new java.lang.Process() {
                public java.io.OutputStream getOutputStream() { return new java.io.ByteArrayOutputStream(); }
                public java.io.InputStream getInputStream() { return new java.io.ByteArrayInputStream(new byte[0]); }
                public java.io.InputStream getErrorStream() { return new java.io.ByteArrayInputStream(new byte[0]); }
                public int waitFor() { return 0; }
                public int exitValue() { return 0; }
                public void destroy() { destroyed.incrementAndGet(); }
            };
            try {
                set(monitor, "process", process);
                set(monitor, "lastSnapshotAttemptAt", SystemClock.elapsedRealtime());
                long epoch = System.currentTimeMillis(), elapsed = SystemClock.elapsedRealtime();
                String config = "Config params : ScreenWidth=1920,ScreenHeight=1080,display_type=2,Is3dMode=False,";
                event(monitor, line(epoch - 1000, config));
                InairFeedbackLayout evidence = (InairFeedbackLayout) get(monitor, "rendererLayout");
                check(evidence.hasConfiguration(), "Positive active configuration seed");
                set(monitor, "lastSnapshotAttemptAt", SystemClock.elapsedRealtime());
                event(monitor, line(epoch - 900, "Provision OnEnable Language:English"));
                check(monitor.hasCandidate(), "Positive active startup candidate seed");
                // Cancel a queued active callback and reject in-flight snapshots on standby entry.
                long generation = (Long) get(monitor, "snapshotGeneration");
                set(monitor, "snapshotInFlight", true);
                monitor.setActive(false);
                check(!handler.hasCallbacks(callback) && !(Boolean) get(monitor, "snapshotInFlight")
                        && (Long) get(monitor, "snapshotGeneration") > generation, "Standby cancels callbacks/snapshots");
                check(get(monitor, "process") == process && evidence.hasConfiguration(), "Continuous stream/evidence retained");
                Object diagnostics = get(monitor, "diagnostics");
                int snapshots = (Integer) get(diagnostics, "snapshots");
                event(monitor, line(epoch - 500, config));
                event(monitor, line(epoch - 400, "Provision OnEnable Language:English"));
                monitor.requestSnapshot();
                check(!monitor.hasCandidate() && !handler.hasCallbacks(callback)
                        && !(Boolean) get(monitor, "snapshotInFlight")
                        && snapshots == (Integer) get(diagnostics, "snapshots"), "Standby event/query entry points do no active work");
                check(monitor.automaticLayout(42, elapsed - 2000, 1920, 1080, 2) == null
                        && monitor.automaticStatus() == StartupChooserMonitor.AutomaticStatus.INACTIVE, "Standby cannot authorize drawing");
                for (int i = 0; i < 8; i++) {
                    monitor.setActive(true); monitor.start(); monitor.setActive(false); monitor.start();
                    check(get(monitor, "process") == process && get(monitor, "rendererLayout") == evidence
                            && evidence.hasConfiguration(), "Rapid mode changes never replace live stream/parser");
                }
                monitor.setActive(true);
                check(!monitor.hasCandidate() && !monitor.eligible(42, 1920, 1080)
                        && (Long) get(monitor, "snapshotAt") == -1, "Resume retains no old active/standby chooser or snapshot");
                set(monitor, "lastSnapshotAttemptAt", SystemClock.elapsedRealtime());
                check(monitor.automaticLayout(42, elapsed - 2000, 1920, 1080, 2) == null
                        && monitor.automaticStatus() == StartupChooserMonitor.AutomaticStatus.SNAPSHOT_UNKNOWN, "Resume still requires a new settings snapshot");
                set(monitor, "snapshotPhase", 2); set(monitor, "snapshot3d", 0);
                set(monitor, "snapshotVendorCategory", 2); set(monitor, "snapshotAt", SystemClock.elapsedRealtime());
                check(monitor.automaticLayout(42, elapsed - 2000, 1920, 1080, 2) == PhysicalFeedbackPlacement.Layout.TWO_D,
                        "Continuously observed mono can resolve with fresh matching snapshot");
                check(monitor.automaticLayout(43, elapsed - 2000, 1920, 1080, 2) == null, "Renderer identity still mandatory");
                set(monitor, "snapshot3d", 1);
                check(monitor.automaticLayout(42, elapsed - 2000, 1920, 1080, 2) == null, "Same-size Half SBS preference cannot authorize old mono");
                monitor.setActive(false);
                event(monitor, line(epoch, "switchDisplayMode is3d = True"));
                check(!evidence.hasConfiguration() && !handler.hasCallbacks(callback), "Standby transition revokes evidence without active callback");
                monitor.stop(); monitor.stop();
                check(destroyed.get() == 1 && get(monitor, "process") == null && !evidence.hasConfiguration(), "Full stop destroys one stream and clears evidence");
                monitor.setActive(true);
                check(monitor.automaticLayout(42, elapsed - 2000, 1920, 1080, 2) == null
                        && monitor.automaticStatus() == StartupChooserMonitor.AutomaticStatus.NO_OBSERVER, "No revival across a reader gap");
                check(snapshots == (Integer) get(diagnostics, "snapshots") && changed.get() == 0,
                        "Fixture spawned no settings and dispatched no active callback");
                PrivilegedUserService helper = new PrivilegedUserService();
                helper.configureStandbyShortcut(true);
                check(!(Boolean) get(helper, "standbyShortcutEnabled")
                        && !((Handler) get(helper, "main")).hasCallbacks((Runnable) get(helper, "standbyRefresh")),
                        "Unknown caller cannot enable the optional standby observer");
                StartupChooserMonitor helperMonitor = (StartupChooserMonitor) get(helper, "startupChooserMonitor");
                set(helperMonitor, "process", process);
                set(helper, "formatObserverMode", FeedbackObserverPolicy.Mode.ACTIVE);
                Method reconcile = PrivilegedUserService.class.getDeclaredMethod("reconcileFormatObserver");
                reconcile.setAccessible(true); reconcile.invoke(helper);
                long stoppedGeneration = (Long) get(helperMonitor, "generation");
                for (int i = 0; i < 20; i++) reconcile.invoke(helper);
                check((Long) get(helperMonitor, "generation") == stoppedGeneration
                        && get(helperMonitor, "process") == null && destroyed.get() == 2,
                        "Repeated unauthorized/off reconciliation is idempotent, no stop/reset churn");
            } catch (Throwable error) { failed[0] = error; }
            finally { monitor.stop(); handler.removeCallbacks(callback); }
        });
        if (failed[0] != null) throw new AssertionError("Format observer continuity fixture", failed[0]);
    }

    private static String line(long at, String message) {
        return (at / 1000) + "." + String.format(java.util.Locale.ROOT, "%03d", at % 1000)
                + " 42 43 I Unity: " + message;
    }
    private static void event(StartupChooserMonitor monitor, String line) throws Exception {
        Method method = StartupChooserMonitor.class.getDeclaredMethod("acceptEvent", String.class);
        method.setAccessible(true); method.invoke(monitor, line);
    }
    private static Object get(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target);
    }
    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
