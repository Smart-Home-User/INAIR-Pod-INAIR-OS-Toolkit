package app.inairos.toolkit;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;

import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** One visible, explicitly requested TV-code exchange. Only a verified pairing owns the new key. */
final class TvCodePairing implements AutoCloseable {
    interface Listener {
        void enterCode();
        void retryCode();
        void finished(String error);
    }

    static final long TIMEOUT_MS = 120_000;
    private static final ExecutorService WORK = new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>());
    private final Handler main = new Handler(Looper.getMainLooper());
    private final TvRemoteDevices.Found target;
    private final TvRemoteDevices.Device previous;
    private final BooleanSupplier allowed;
    private final Listener listener;
    private enum Decision { OPEN, COMMITTING, CANCELED }
    private final java.util.concurrent.atomic.AtomicReference<Decision> decision =
            new java.util.concurrent.atomic.AtomicReference<>(Decision.OPEN);
    private final Runnable timeout = () -> {
        if (decision.compareAndSet(Decision.OPEN, Decision.CANCELED))
            finish("Pairing expired. Request a new code.");
    };
    private long deadline;
    private volatile boolean closed;
    private boolean ready;
    private volatile boolean saved;
    private volatile TvRemoteWire wire;
    // Accessed only on WORK. On success the saved device takes ownership.
    private String temporaryAlias;

    TvCodePairing(TvRemoteDevices.Found target, TvRemoteDevices.Device previous,
            BooleanSupplier allowed, Listener listener) {
        this.target = target;
        this.previous = previous;
        this.allowed = allowed;
        this.listener = listener;
    }

    void start() {
        if (deadline != 0 || closed) return;
        deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        main.postDelayed(timeout, TIMEOUT_MS);
        WORK.execute(() -> {
            try {
                if (!active()) return;
                temporaryAlias = TvRemoteWire.newIdentity();
                if (!active()) return;
                wire = TvRemoteWire.forPairing(target.host, target.port + 1, temporaryAlias);
                if (!active()) return;
                wire.beginPairing();
                main.post(() -> {
                    if (active()) {
                        ready = true;
                        listener.enterCode();
                    }
                });
            } catch (Exception failure) {
                main.post(() -> finish("Couldn’t connect. Check the TV and Wi-Fi."));
            } finally {
                if (closed) release();
            }
        });
    }

    boolean submit(String code) {
        if (!ready || !active() || code == null || !code.matches("[0-9A-Fa-f]{6}")) return false;
        ready = false;
        WORK.execute(() -> {
            if (!active()) return;
            try {
                byte[] pin = wire.finishPairing(code);
                if (!active() || !decision.compareAndSet(Decision.OPEN, Decision.COMMITTING)) return;
                TvRemoteDevices.Device device = new TvRemoteDevices.Device(
                        previous == null ? UUID.randomUUID().toString() : previous.id,
                        previous == null ? target.name : previous.name, target.host, target.port,
                        temporaryAlias, Base64.encodeToString(pin, Base64.NO_WRAP), target.service);
                if (previous == null) TvRemoteDevices.saveNewPairing(device);
                else TvRemoteDevices.replacePairing(previous, device);
                temporaryAlias = null;
                saved = true;
                main.removeCallbacks(timeout);
                main.post(() -> finish(""));
            } catch (TvRemoteWire.CodeMismatch wrongCode) {
                main.post(() -> {
                    if (active()) { ready = true; listener.retryCode(); }
                });
            } catch (Exception failure) {
                saved = TvRemoteDevices.ownsIdentity(temporaryAlias);
                main.post(() -> finish("Pairing failed. Request a new code."));
            }
        });
        return true;
    }

    private boolean active() {
        return !closed && SystemClock.elapsedRealtime() < deadline && allowed.getAsBoolean();
    }

    private void finish(String error) {
        if (closed) return;
        close();
        listener.finished(saved ? "" : error);
    }

    @Override public void close() {
        if (closed) return;
        decision.compareAndSet(Decision.OPEN, Decision.CANCELED);
        closed = true;
        main.removeCallbacks(timeout);
        TvRemoteWire current = wire;
        if (current != null) current.close();
        WORK.execute(this::release);
    }

    private void release() {
        if (wire != null) { wire.close(); wire = null; }
        if (temporaryAlias != null) {
            if (!TvRemoteDevices.ownsIdentity(temporaryAlias)) TvRemoteWire.deleteIdentity(temporaryAlias);
            temporaryAlias = null;
        }
    }
}
