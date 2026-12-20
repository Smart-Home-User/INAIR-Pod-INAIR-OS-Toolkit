package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;

import java.lang.reflect.Field;

/** Synthetic policy only: never accesses renderer memory or launches a backend. */
final class RootFormatRecoveryFixture {
    static void run(Instrumentation test) {
        Throwable[] failure = {null};
        test.runOnMainSync(() -> {
            StartupChooserMonitor monitor = new StartupChooserMonitor(new Handler(Looper.getMainLooper()), () -> {});
            try {
                check(Process.myUid() != 0 && RootRendererFormatProbe.read(12345, 100L) == null,
                        "Ordinary and Shizuku-style UID cannot read renderer format");
                check(GestureNoticePolicy.eligible("mode_dpad", "ROOT_FORMAT_PENDING", 800L, 1600L),
                        "A pending Root read preserves the compact gesture fallback");
                java.lang.Process fake = new java.lang.Process() {
                    public java.io.OutputStream getOutputStream() { return new java.io.ByteArrayOutputStream(); }
                    public java.io.InputStream getInputStream() { return new java.io.ByteArrayInputStream(new byte[0]); }
                    public java.io.InputStream getErrorStream() { return new java.io.ByteArrayInputStream(new byte[0]); }
                    public int waitFor() { return 0; }
                    public int exitValue() { return 0; }
                    public void destroy() { }
                };
                set(monitor, "process", fake);
                monitor.prefetchAfterOutputConnect();
                check(monitor.diagnosticSummary().contains("reconnectNoConfig=true"),
                        "Reconnect without applied Config remains explicit and untrusted");
                long now = SystemClock.elapsedRealtime();
                set(monitor, "lastSnapshotAttemptAt", now);
                set(monitor, "snapshotAt", now);
                set(monitor, "snapshotPhase", 2);
                set(monitor, "snapshot3d", 0);
                set(monitor, "snapshotVendorCategory", 2);
                RootRendererFormatProbe.Result mono = new RootRendererFormatProbe.Result(12345, 100L, now, 1920, 1080, 2, 2, false);
                check(monitor.appliedRootLayout(mono, 12345, 100L, 1920, 1080, 2)
                        == PhysicalFeedbackPlacement.Layout.TWO_D, "Fresh Root mono with matching output");
                check(monitor.appliedRootLayout(mono, 12346, 100L, 1920, 1080, 2) == null,
                        "Wrong renderer PID refused");
                check(monitor.appliedRootLayout(mono, 12345, 101L, 1920, 1080, 2) == null,
                        "Reused PID with new start refused");
                check(monitor.appliedRootLayout(mono, 12345, 100L, 1920, 1080, 3) == null,
                        "Unvalidated wireless transport refused");
                check(monitor.appliedRootLayout(mono, 12345, 100L, 3840, 1080, 2) == null,
                        "Output geometry mismatch refused");
                set(monitor, "snapshot3d", 1);
                check(monitor.appliedRootLayout(mono, 12345, 100L, 1920, 1080, 2) == null,
                        "Saved preference disagreement refuses mono");
                RootRendererFormatProbe.Result half = new RootRendererFormatProbe.Result(12345, 100L, now, 1920, 1080, 2, 2, true);
                check(monitor.appliedRootLayout(half, 12345, 100L, 1920, 1080, 2)
                        == PhysicalFeedbackPlacement.Layout.HALF_SBS, "Applied stereo distinguishes Half SBS at 1080p");
                RootRendererFormatProbe.Result full = new RootRendererFormatProbe.Result(12345, 100L, now, 3840, 1080, 2, 2, true);
                check(monitor.appliedRootLayout(full, 12345, 100L, 3840, 1080, 2)
                        == PhysicalFeedbackPlacement.Layout.FULL_SBS, "Wider applied stereo maps to Full SBS");
                RootRendererFormatProbe.Result stale = new RootRendererFormatProbe.Result(12345, 100L, now - 1300L, 1920, 1080, 2, 2, true);
                check(monitor.appliedRootLayout(stale, 12345, 100L, 1920, 1080, 2) == null,
                        "Stale native sample refused");
                set(monitor, "snapshotAt", now - 2500L);
                check(monitor.appliedRootLayout(half, 12345, 100L, 1920, 1080, 2) == null,
                        "Stale settings refused");
                monitor.setActive(false);
                check(monitor.appliedRootLayout(half, 12345, 100L, 1920, 1080, 2) == null,
                        "Stopped monitor refuses format");
            } catch (Throwable error) { failure[0] = error; }
            finally { monitor.stop(); }
        });
        if (failure[0] != null) throw new AssertionError("Root applied-format policy", failure[0]);
    }

    private static void set(Object instance, String name, Object value) throws Exception {
        Field field = instance.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(instance, value);
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
