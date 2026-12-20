package app.inairos.toolkit;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Real monitor with synthetic clock offset/stream: never changes the system clock or vendor state. */
final class RendererClockRecoveryFixture {
    static int run() throws Exception {
        int checks = 0;
        for (long shift : new long[]{-60_000, 60_000}) {
            Handler handler = new Handler(Looper.getMainLooper());
            StartupChooserMonitor monitor = new StartupChooserMonitor(handler, () -> {});
            java.lang.Process fake = new java.lang.Process() {
                public java.io.OutputStream getOutputStream() { throw new AssertionError(); }
                public java.io.InputStream getInputStream() { throw new AssertionError(); }
                public java.io.InputStream getErrorStream() { throw new AssertionError(); }
                public int waitFor() { throw new AssertionError(); }
                public int exitValue() { throw new AssertionError(); }
                public void destroy() { }
            };
            try {
                set(monitor, "process", fake);
                long wall = System.currentTimeMillis(), elapsed = SystemClock.elapsedRealtime();
                set(monitor, "lastSnapshotAttemptAt", elapsed);
                event(monitor, config(wall - 1000));
                InairFeedbackLayout old = (InairFeedbackLayout) get(monitor, "rendererLayout");
                check(old.hasConfiguration(), "Initial real monitor evidence"); checks++;
                var handoff = old.handoff(wall);
                set(monitor, "pendingHandoff", handoff);
                set(monitor, "snapshotInFlight", true);
                set(monitor, "snapshotAt", elapsed);
                long revision = monitor.evidenceRevision(), generation = (Long) get(monitor, "snapshotGeneration");
                long coverage = (Long) get(monitor, "handoffGeneration");
                // Only this monitor's synthetic anchor changes; device clocks stay untouched.
                set(monitor, "rendererClock", new RendererClockEpoch(wall + shift, elapsed));
                check(monitor.automaticLayout(42, elapsed - 2000, 3840, 2160, 2) == null
                        && monitor.automaticStatus() == StartupChooserMonitor.AutomaticStatus.CLOCK_RECOVERY,
                        "Jump immediately refuses output"); checks++;
                check(monitor.evidenceRevision() > revision && (Long) get(monitor, "snapshotGeneration") > generation
                        && (Long) get(monitor, "handoffGeneration") > coverage
                        && !(Boolean) get(monitor, "snapshotInFlight") && monitor.snapshotSampledAt() == -1,
                        "Worker, snapshot and coverage authority revoked"); checks++;
                check(get(monitor, "pendingHandoff") == null && !monitor.hasCandidate()
                        && monitor.freshSnapshot(elapsed) == StartupChooserMonitor.FreshSnapshot.UNAVAILABLE,
                        "No cached handoff/chooser/snapshot recovery shortcut"); checks++;
                long at = (Long) get(monitor, "barrierWallMillis"), nonce = (Long) get(monitor, "barrierNonce");
                event(monitor, config(at + 1));
                InairFeedbackLayout fresh = (InairFeedbackLayout) get(monitor, "rendererLayout");
                check(!fresh.hasConfiguration(), "Queued pre-barrier config cannot grant format"); checks++;
                event(monitor, barrier(at, android.os.Process.myPid(), nonce ^ 1));
                event(monitor, barrier(at, android.os.Process.myPid() + 1, nonce));
                check(!((RendererClockEpoch) get(monitor, "rendererClock")).ready(), "Wrong nonce/PID cannot acknowledge"); checks++;
                Runnable heartbeat = (Runnable) get(monitor, "handoffHeartbeat");
                handler.removeCallbacks(heartbeat);
                set(monitor, "barrierAttempts", 3);
                set(monitor, "lastBarrierAttemptAt", SystemClock.elapsedRealtime() - 5001);
                check(monitor.freshSnapshot(elapsed) == StartupChooserMonitor.FreshSnapshot.UNAVAILABLE
                        && (Integer) get(monitor, "barrierAttempts") == 1 && handler.hasCallbacks(heartbeat),
                        "Next operation re-arms one bounded exhausted batch"); checks++;
                at = (Long) get(monitor, "barrierWallMillis"); nonce = (Long) get(monitor, "barrierNonce");
                // Coverage subprocess is outside this fixture: suppress only that unrelated first-echo branch.
                set(monitor, "caughtUp", true);
                event(monitor, barrier(at, android.os.Process.myPid(), nonce));
                check(((RendererClockEpoch) get(monitor, "rendererClock")).ready() && !fresh.hasConfiguration(),
                        "Correct echo alone grants no layout"); checks++;
                check((Integer) get(monitor, "barrierAttempts") == 0, "Echo resets retry counter"); checks++;
                event(monitor, config(at)); event(monitor, config(at - 100));
                monitor.offerHandoff(handoff.toArray());
                check(!fresh.hasConfiguration() && get(monitor, "pendingHandoff") == null,
                        "Tied/old record and imported seed cannot resurrect format"); checks++;
                set(monitor, "lastSnapshotAttemptAt", SystemClock.elapsedRealtime());
                event(monitor, config(at + 1));
                check(fresh.hasConfiguration(), "Post-barrier config accepted under current anchor"); checks++;
                set(monitor, "snapshotPhase", 2); set(monitor, "snapshot3d", 1);
                set(monitor, "snapshotVendorCategory", 2); set(monitor, "snapshotAt", SystemClock.elapsedRealtime());
                set(monitor, "lastSnapshotAttemptAt", SystemClock.elapsedRealtime());
                check(monitor.automaticLayout(42, elapsed - 2000, 3840, 2160, 2)
                        == PhysicalFeedbackPlacement.Layout.HALF_SBS, "Fresh 3D resumes automatically"); checks++;
                check(monitor.automaticLayout(43, elapsed - 2000, 3840, 2160, 2) == null,
                        "Renderer identity remains mandatory"); checks++;
                check(monitor.automaticLayout(42, elapsed + 2000, 3840, 2160, 2) == null,
                        "Process start remains mandatory"); checks++;
                set(monitor, "snapshot3d", 0);
                check(monitor.automaticLayout(42, elapsed - 2000, 3840, 2160, 2) == null,
                        "Preference agreement remains mandatory"); checks++;
                check(fresh.handoff(at + 5000) != null, "Only freshly reacquired facts can be exported"); checks++;
                for (int beat = 0; beat < 4; beat++) {
                    Method emit = StartupChooserMonitor.class.getDeclaredMethod("emitBarrier"); emit.setAccessible(true);
                    emit.invoke(monitor);
                    long stamp = (Long) get(monitor, "barrierWallMillis"), token = (Long) get(monitor, "barrierNonce");
                    check((Integer) get(monitor, "barrierAttempts") == 1, "Successful beats have independent retry budget"); checks++;
                    event(monitor, barrier(stamp, android.os.Process.myPid(), token));
                    check((Integer) get(monitor, "barrierAttempts") == 0 && handler.hasCallbacks(heartbeat),
                            "Four successful beats preserve next retry scheduling"); checks++;
                }
            } finally { monitor.stop(); }
        }
        return checks;
    }
    private static String line(long at, int pid, String tag, String text) {
        return (at / 1000) + "." + String.format(java.util.Locale.ROOT, "%03d", at % 1000)
                + " " + pid + " 43 I " + tag + ": " + text;
    }
    private static String config(long at) {
        return line(at, 42, "Unity", "Config params : ScreenWidth=3840,ScreenHeight=2160,display_type=2,Is3dMode=True,");
    }
    private static String barrier(long at, int pid, long nonce) {
        return line(at, pid, "INAIRFormatBarrier", "INAIR format barrier " + nonce);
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
    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
}
