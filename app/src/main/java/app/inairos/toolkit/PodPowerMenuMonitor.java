package app.inairos.toolkit;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Physical Power edges arm bounded read-only observation, never a synthetic Power press. */
final class PodPowerMenuMonitor implements AutoCloseable {
    interface Host {
        boolean running();
        boolean hasWidgets();
        void reconcileRestore();
        boolean suspend();
        boolean resume();
        default void verifiedPresence() {}
        default void observationUnavailable() {}
        default void absentSnapshot() {}
    }
    private final Handler main;
    private final Host host;
    private final int systemUiUid;
    private final java.util.function.IntSupplier query;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Runnable check = this::check;
    private volatile java.lang.Process process;
    private volatile boolean closed;
    private boolean busy, suspended, parked;
    private int generation, failures, absent, checks;
    private long armedUntil;
    private long shownAt;
    private boolean absenceReported, deferredReported, unknownReported;

    PodPowerMenuMonitor(Context context, Handler main, Host host) {
        this.main = main;
        this.host = host;
        int uid = -1;
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo("com.android.systemui", 0);
            if ((info.flags & ApplicationInfo.FLAG_SYSTEM) != 0) uid = info.uid;
        } catch (Exception unavailable) { /* Unsupported ownership means no automatic action. */ }
        systemUiUid = uid;
        query = this::read;
    }

    /** Test seam: no command, package lookup or device input is needed for lifecycle tests. */
    PodPowerMenuMonitor(Handler main, Host host, java.util.function.IntSupplier query) {
        this.main = main;
        this.host = host;
        this.systemUiUid = -1;
        this.query = query;
    }

    void physicalPowerEdge() {
        if (closed || !host.running() || (!suspended && !host.hasWidgets())) return;
        armedUntil = SystemClock.uptimeMillis() + 6000L;
        failures = checks = absent = 0;
        parked = false;
        schedule(100L);
    }

    /** After uncertainty, another real release can request a new bounded observation. */
    void physicalRelease() {
        if (suspended && parked) physicalPowerEdge();
    }

    void reconcile() {
        host.reconcileRestore();
        if (!host.running()) cancel();
    }

    private void schedule(long delay) {
        main.removeCallbacks(check);
        if (!closed && !parked && !busy) main.postDelayed(check, delay);
    }

    private void check() {
        if (closed || busy || parked) return;
        if (!host.running()) { cancel(); return; }
        host.reconcileRestore();
        if (!suspended && (SystemClock.uptimeMillis() > armedUntil || !host.hasWidgets())) return;
        if (++checks > 180) { park(); return; }
        busy = true;
        int ticket = generation;
        worker.execute(() -> {
            int result;
            try { result = query.getAsInt(); }
            catch (RuntimeException unavailable) { result = PodPowerMenuSnapshot.UNKNOWN; }
            final int snapshot = result;
            main.post(() -> {
                busy = false;
                if (closed) return;
                if (ticket != generation) {
                    if (host.running() && SystemClock.uptimeMillis() <= armedUntil) schedule(100L);
                    return;
                }
                if (!host.running()) { cancel(); return; }
                host.reconcileRestore();
                if (snapshot == PodPowerMenuSnapshot.UNKNOWN) {
                    if (suspended && !unknownReported) {
                        unknownReported = true;
                        Log.i("INAIRPowerMenu", "Power menu metadata uncertain; not treating this as dismissal");
                    }
                    absent = 0;
                    if (++failures >= 3) { park(); return; }
                } else {
                    failures = 0;
                    if (snapshot == PodPowerMenuSnapshot.PRESENT) {
                        absent = 0;
                        if (!suspended && host.hasWidgets()) {
                            suspended = host.suspend();
                            if (suspended) shownAt = SystemClock.uptimeMillis();
                        }
                        if (suspended) host.verifiedPresence();
                    } else if (suspended) {
                        host.absentSnapshot();
                        if (!absenceReported) {
                            absenceReported = true;
                            Log.i("INAIRPowerMenu", "Native Power menu absent in complete metadata ageMs="
                                    + Math.max(0L, SystemClock.uptimeMillis() - shownAt));
                        }
                        if (++absent >= 2) {
                            if (host.resume()) {
                                suspended = false;
                                absenceReported = deferredReported = unknownReported = false;
                                Log.i("INAIRPowerMenu", "Verified Power menu dismissal; widget pause ended");
                                return;
                            }
                            if (!deferredReported) {
                                deferredReported = true;
                                Log.i("INAIRPowerMenu", "Confirmed absence; resume still waiting for lifecycle/input guards");
                            }
                        }
                    }
                }
                schedule(suspended ? 750L : 250L);
            });
        });
    }

    private int read() {
        if (systemUiUid < 1000 || closed) return PodPowerMenuSnapshot.UNKNOWN;
        java.lang.Process own = null;
        try {
            own = new ProcessBuilder("/system/bin/dumpsys", "-t", "1", "window", "windows")
                    .redirectErrorStream(true).start();
            process = own;
            try (InputStream input = own.getInputStream();
                    ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] bytes = new byte[2048];
                long until = SystemClock.elapsedRealtime() + 1800L;
                // Drain while the child runs; waiting for exit first can fill its pipe.
                while (!closed && SystemClock.elapsedRealtime() < until) {
                    int available;
                    while ((available = input.available()) > 0) {
                        int size = input.read(bytes, 0, Math.min(bytes.length, available));
                        if (size < 0) break;
                        if (output.size() + size > PodPowerMenuSnapshot.MAX_BYTES) return PodPowerMenuSnapshot.UNKNOWN;
                        output.write(bytes, 0, size);
                        if (SystemClock.elapsedRealtime() >= until) return PodPowerMenuSnapshot.UNKNOWN;
                    }
                    if (own.waitFor(25L, TimeUnit.MILLISECONDS) && input.available() == 0) {
                        if (own.exitValue() != 0) return PodPowerMenuSnapshot.UNKNOWN;
                        return PodPowerMenuSnapshot.parse(output.toString("UTF-8"), systemUiUid);
                    }
                }
                return PodPowerMenuSnapshot.UNKNOWN;
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return PodPowerMenuSnapshot.UNKNOWN;
        } catch (Exception unavailable) {
            return PodPowerMenuSnapshot.UNKNOWN;
        } finally {
            if (own != null) own.destroyForcibly();
            if (process == own) process = null;
        }
    }

    private void park() {
        parked = true;
        main.removeCallbacks(check);
        if (suspended) {
            host.observationUnavailable();
            Log.w("INAIRPowerMenu", "Menu observation uncertain; leaving native touch available until a real release retries");
        }
    }

    void cancel() {
        if (suspended) host.observationUnavailable();
        generation++;
        main.removeCallbacks(check);
        armedUntil = 0L;
        suspended = parked = false;
        failures = absent = checks = 0;
        absenceReported = deferredReported = unknownReported = false;
        java.lang.Process own = process;
        if (own != null) own.destroy();
    }

    @Override public void close() {
        closed = true;
        cancel();
        worker.shutdownNow();
    }
}
